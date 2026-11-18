#!/usr/bin/env python3
"""AI 런타임 운영 사전 점검. 네트워크·공급자 호출·키 값 읽기 없이 설정만 검사한다.

사용 예:
  check_runtime.py --python /srv/doggabi/ai/venv/bin/python --worker /srv/doggabi/ai/worker_entry.py \
      --sites /srv/doggabi/ai/ai-sites.json --approval /srv/doggabi/ai/content/approval.json
  check_runtime.py --env-file /etc/doggabi/ai-runtime.env --presence /etc/doggabi/presence.json

종료 코드 0은 설정이 서버 시작 조건을 만족한다는 뜻이다. 답변 품질·앱 표시·현장 GPS·공개 승인은 별도 검증이다.
"""
import argparse
import hashlib
import json
import os
import re
import stat
import subprocess
import sys
from pathlib import Path

SITES = ("JEONGNEUNG", "UIREUNG", "SIMWOOJANG")
FILES = ("index", "corpus", "catalog", "manifest")
REQUIRED_ENV = {
    "AI_RAG_MODE": "process",
    "RAG_PIPELINE": "grounded-hybrid-v1",
    "RAG_GENERATION_PROVIDER": "openai",
    "RAG_GENERATION_FALLBACK": "none",
    "RAG_ALLOW_UNAPPROVED_CONTENT": "false",
}
failures, notes = [], []


def fail(message):
    failures.append(message)


def note(message):
    notes.append(message)


def read_env_file(path):
    values = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[7:]
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def check_private_file(path, label):
    p = Path(path)
    if not p.is_absolute():
        fail(f"{label}: 절대 경로가 아님")
        return
    if p.is_symlink():
        fail(f"{label}: 심볼릭 링크는 허용하지 않음")
        return
    if not p.is_file():
        fail(f"{label}: 파일이 없음")
        return
    mode = stat.S_IMODE(p.stat().st_mode)
    if mode & 0o077:
        fail(f"{label}: 권한 {oct(mode)} — 0600이어야 함")
    if any((parent / ".git").exists() for parent in p.resolve().parents):
        fail(f"{label}: Git 체크아웃 안에 있음")


def check_interpreter(python, worker):
    p = Path(python)
    if not p.is_absolute() or not os.access(p, os.X_OK):
        fail("AI_RAG_PYTHON: 실행 가능한 절대 경로가 아님")
        return False
    if p.resolve() != p and not (p.parent / "pyvenv.cfg").exists() and not (p.parent.parent / "pyvenv.cfg").exists():
        note("AI_RAG_PYTHON가 가상환경 안의 경로가 아닌 것으로 보임")
    try:
        out = subprocess.run([str(p), "-I", "-c",
                              "import importlib.metadata as m, doggabi_rag.worker, doggabi_rag.settings; print(m.version('doggabi-rag'))"],
                             capture_output=True, text=True, timeout=30)
    except (OSError, subprocess.SubprocessError) as error:
        fail(f"AI_RAG_PYTHON 실행 실패: {type(error).__name__}")
        return False
    if out.returncode != 0:
        fail("AI_RAG_PYTHON에서 doggabi_rag를 import할 수 없음 — venv의 bin/python 경로를 그대로 지정했는지 확인"
             + (" (" + out.stderr.strip().splitlines()[-1] + ")" if out.stderr.strip() else ""))
        return False
    version = out.stdout.strip()
    if version != "0.3.1":
        fail(f"설치된 doggabi-rag 버전 {version} — 0.3.1이 필요함")
    w = Path(worker)
    if not w.is_absolute() or not w.is_file():
        fail("AI_RAG_WORKER: 존재하는 절대 경로가 아님")
    elif "doggabi_rag.worker" not in w.read_text(encoding="utf-8"):
        fail("AI_RAG_WORKER: worker_entry.py가 아님")
    return True


def check_sites(sites_file, approval_file, python):
    p = Path(sites_file)
    if not p.is_absolute() or not p.is_file():
        fail("AI_RAG_SITES: 존재하는 절대 경로가 아님")
        return
    sites = json.loads(p.read_text(encoding="utf-8"))
    if set(sites) != set(SITES):
        fail(f"AI_RAG_SITES: 장소 집합이 {sorted(sites)} — 3곳 모두 있어야 함")
    approval = None
    if approval_file:
        approval = json.loads(Path(approval_file).read_text(encoding="utf-8"))
        if approval.get("productionUseApproved") is not True:
            fail("approval.json: productionUseApproved가 true가 아님")
        expected = {pkg["siteId"]: pkg for pkg in approval.get("packages", [])}
    for site, directory in sites.items():
        d = Path(directory)
        if not d.is_absolute() or not d.is_dir():
            fail(f"{site}: 콘텐츠 디렉터리가 없음")
            continue
        info_path = d / "content-info.json"
        if not info_path.is_file():
            fail(f"{site}: content-info.json 없음")
            continue
        info = json.loads(info_path.read_text(encoding="utf-8"))
        if info.get("siteId") != site or info.get("approvedForProduction") is not True or info.get("scope") != "production":
            fail(f"{site}: content-info의 siteId/approvedForProduction/scope가 운영 조건과 다름")
        for kind in FILES:
            name = info.get("files", {}).get(kind)
            f = d / name if name else None
            if not f or not f.is_file():
                fail(f"{site}: {kind} 파일 없음")
                continue
            digest = hashlib.sha256(f.read_bytes()).hexdigest()
            if info.get("sha256", {}).get(name) != digest:
                fail(f"{site}: {name} 해시가 content-info와 다름")
            if approval is not None:
                released = expected.get(site, {}).get("releasedArtifactSha256", {}).get(name)
                if released != digest:
                    fail(f"{site}: {name} 해시가 approval.json과 다름")
        if approval is not None and expected.get(site, {}).get("contentVersion") != info.get("contentVersion"):
            fail(f"{site}: contentVersion이 approval.json과 다름")
        if python:
            env = {k: os.environ[k] for k in ("PATH", "HOME", "LANG", "LC_ALL", "TMPDIR") if k in os.environ}
            env.update({f"RAG_{k.upper()}_PATH": str(d / v) for k, v in info.get("files", {}).items()})
            env.update(RAG_CONTENT_VERSION=str(info.get("contentVersion", "")), RAG_SITE_ID=site,
                       RAG_STORY_ID=str(info.get("storyId", "")), RAG_ALLOW_UNAPPROVED_CONTENT="false",
                       PYTHONDONTWRITEBYTECODE="1")
            out = subprocess.run([python, "-I", "-c", "import doggabi_rag.settings as s; s.load_settings(); print('ok')"],
                                 env=env, capture_output=True, text=True, timeout=120)
            if out.returncode != 0 or out.stdout.strip() != "ok":
                tail = out.stderr.strip().splitlines()[-1] if out.stderr.strip() else "unknown"
                fail(f"{site}: 설치본이 콘텐츠를 승인 상태로 읽지 못함 ({tail})")


def check_presence(path):
    p = Path(path)
    if not p.is_absolute() or not p.is_file():
        fail("AI_PRESENCE_CONFIG: 존재하는 절대 경로가 아님")
        return
    cfg = json.loads(p.read_text(encoding="utf-8"))
    if cfg.get("approved") is not True:
        fail("presence: approved가 true가 아님 — 좌표 검수 후 확정해야 서버가 질문을 받음")
    for site in SITES:
        points = cfg.get("sites", {}).get(site)
        if not isinstance(points, list) or not points:
            fail(f"presence: {site} 허용 지점이 없음")
            continue
        for point in points:
            if not all(isinstance(point.get(k), (int, float)) for k in ("latitude", "longitude", "radiusMeters")) \
                    or not -90 <= point["latitude"] <= 90 or not -180 <= point["longitude"] <= 180 or point["radiusMeters"] <= 0:
                fail(f"presence: {site} 지점 값이 잘못됨")
    for key, default in (("maxAgeSeconds", 30), ("maxAccuracyMeters", 50)):
        if cfg.get(key, default) > default:
            note(f"presence: {key}={cfg.get(key)} — D10 초기 설정안({default})보다 느슨함")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--env-file", help="서버에 주입할 환경 변수 파일(값은 읽되 키 값은 출력하지 않음)")
    ap.add_argument("--python"); ap.add_argument("--worker"); ap.add_argument("--sites")
    ap.add_argument("--approval", help="콘텐츠 묶음의 approval.json")
    ap.add_argument("--presence")
    args = ap.parse_args()
    env = dict(os.environ)
    if args.env_file:
        env.update(read_env_file(args.env_file))
    python = args.python or env.get("AI_RAG_PYTHON")
    worker = args.worker or env.get("AI_RAG_WORKER")
    sites = args.sites or env.get("AI_RAG_SITES")
    presence = args.presence or env.get("AI_PRESENCE_CONFIG")
    if args.env_file:
        for key, expected in REQUIRED_ENV.items():
            if env.get(key) != expected:
                fail(f"{key}={env.get(key)!r} — {expected!r}이어야 함")
        if env.get("AI_RAG_SUPPORTS_CONTEXT") != "true":
            note("AI_RAG_SUPPORTS_CONTEXT가 true가 아니라 후속 질문 문맥이 비활성임")
        if bool(env.get("OPENAI_API_KEY")) == bool(env.get("OPENAI_API_KEY_FILE")):
            fail("OPENAI_API_KEY 또는 OPENAI_API_KEY_FILE 중 정확히 하나만 설정")
        elif env.get("OPENAI_API_KEY_FILE"):
            check_private_file(env["OPENAI_API_KEY_FILE"], "OPENAI_API_KEY_FILE")
        elif not re.fullmatch(r"sk-[A-Za-z0-9_-]{30,4000}", env["OPENAI_API_KEY"]):
            fail("OPENAI_API_KEY 형식이 아님")
        if env.get("AI_RAG_MODE") == "process" and not env.get("AI_RAG_SITES") and not env.get("AI_CONTENT_MANIFEST"):
            fail("AI_RAG_SITES(3곳) 또는 AI_CONTENT_MANIFEST(단일) 중 하나가 필요")
        for key in ("DB_PATH", "FIREBASE_CREDENTIALS", "AI_REQUEST_HMAC_KEY"):
            if not env.get(key):
                note(f"{key} 미설정 — 서버 담당 설정과 함께 주입해야 서버가 시작됨")
    ok = True
    if python and worker:
        ok = check_interpreter(python, worker)
    elif args.env_file or args.python or args.worker:
        fail("AI_RAG_PYTHON과 AI_RAG_WORKER가 모두 필요")
    if sites:
        check_sites(sites, args.approval, python if ok else None)
    if presence:
        check_presence(presence)
    for message in notes:
        print("NOTE  " + message)
    for message in failures:
        print("FAIL  " + message)
    print("RESULT", "PASS" if not failures else f"FAIL ({len(failures)})")
    return 0 if not failures else 1


if __name__ == "__main__":
    sys.exit(main())
