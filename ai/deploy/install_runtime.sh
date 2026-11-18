#!/usr/bin/env bash
# AI 런타임 0.3.1 운영 설치: 가상환경 + wheel + 승인 콘텐츠 묶음 + 사이트 맵 생성 + 사전 점검.
# 사용: install_runtime.sh --prefix /srv/doggabi/ai --wheel doggabi_rag-0.3.1-py3-none-any.whl \
#        --content approved-content-78.tar.gz [--python python3]
# 서버 환경 변수·키·presence 설정·DB 이야기 행은 이 스크립트가 만들지 않는다(README 참조).
set -euo pipefail

PREFIX="" WHEEL="" CONTENT="" PYTHON="python3"
while [ $# -gt 0 ]; do
  case "$1" in
    --prefix) PREFIX="$2"; shift 2 ;;
    --wheel) WHEEL="$2"; shift 2 ;;
    --content) CONTENT="$2"; shift 2 ;;
    --python) PYTHON="$2"; shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
[ -n "$PREFIX" ] && [ -n "$WHEEL" ] && [ -n "$CONTENT" ] || { echo "--prefix, --wheel, --content are required" >&2; exit 2; }
case "$PREFIX" in /*) ;; *) echo "--prefix must be absolute" >&2; exit 2 ;; esac
[ -f "$WHEEL" ] || { echo "wheel not found: $WHEEL" >&2; exit 2; }
[ -f "$CONTENT" ] || { echo "content archive not found: $CONTENT" >&2; exit 2; }

HERE="$(cd "$(dirname "$0")" && pwd)"
umask 027
mkdir -p "$PREFIX"

echo "[1/5] virtual environment"
"$PYTHON" -c 'import sys; assert sys.version_info >= (3, 11), sys.version' || { echo "Python 3.11+ required" >&2; exit 1; }
[ -x "$PREFIX/venv/bin/python" ] || "$PYTHON" -m venv "$PREFIX/venv"
"$PREFIX/venv/bin/python" -m pip install --quiet --upgrade pip
"$PREFIX/venv/bin/python" -m pip install --quiet --force-reinstall --no-deps "$WHEEL"
"$PREFIX/venv/bin/python" -c 'import doggabi_rag.worker, doggabi_rag.settings; print("doggabi_rag import ok")'

echo "[2/5] worker entry"
cp "$HERE/../worker_entry.py" "$PREFIX/worker_entry.py"
chmod 0640 "$PREFIX/worker_entry.py"

echo "[3/5] approved content"
mkdir -p "$PREFIX/content"
tar -xzf "$CONTENT" -C "$PREFIX/content"
# The archive contains either the site directories directly or one top-level directory holding them.
CONTENT_ROOT="$PREFIX/content"
if [ ! -f "$CONTENT_ROOT/approval.json" ]; then
  for d in "$CONTENT_ROOT"/*/; do [ -f "$d/approval.json" ] && CONTENT_ROOT="${d%/}" && break; done
fi
[ -f "$CONTENT_ROOT/approval.json" ] && [ -f "$CONTENT_ROOT/sites-relative.json" ] || { echo "approval.json / sites-relative.json missing in archive" >&2; exit 1; }
chmod -R go-w "$CONTENT_ROOT"

echo "[4/5] site map"
"$PREFIX/venv/bin/python" - "$CONTENT_ROOT" "$PREFIX/ai-sites.json" <<'PY'
import json, pathlib, sys
root, out = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2])
rel = json.loads((root / "sites-relative.json").read_text())
sites = {site: str((root / d).resolve()) for site, d in rel.items()}
out.write_text(json.dumps(sites, indent=1) + "\n")
out.chmod(0o640)
print(json.dumps(sites, indent=1))
PY

echo "[5/5] preflight (content hashes, approvals, interpreter)"
"$PYTHON" "$HERE/check_runtime.py" --python "$PREFIX/venv/bin/python" --worker "$PREFIX/worker_entry.py" \
  --sites "$PREFIX/ai-sites.json" --approval "$CONTENT_ROOT/approval.json"

cat <<EOF

Installed. Next:
  AI_RAG_PYTHON=$PREFIX/venv/bin/python   (use this symlink path as is; never its realpath)
  AI_RAG_WORKER=$PREFIX/worker_entry.py
  AI_RAG_SITES=$PREFIX/ai-sites.json
Then set the remaining variables from ai-runtime.env.example, the presence config, and run
  check_runtime.py --env-file <your env file> --presence <presence.json>
before starting the server.
EOF
