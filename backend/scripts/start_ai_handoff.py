#!/usr/bin/env python3
"""Start the private loopback handoff server; never an authentication/production setup."""

import argparse
from contextlib import contextmanager, closing
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import secrets
import shutil
import signal
import socket
import sqlite3
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[2]
# Kept only for legacy internal-package compatibility; runtime identity comes from content-info.
STORY = "integration-jeongneung-01"
CANONICAL_STORY = "JEONGNEUNG-01"
SITE = "JEONGNEUNG"
SCOPE = "internal_integration_only"
STORY_ROW = (STORY, SITE, 998, "내부 연동 검증 전용", "실제 운영 이야기나 완성 해설이 아닌 내부 연동 검증용 매핑")


class HandoffError(RuntimeError):
    """Only fixed, credential-free preparation messages may reach the console."""


def _json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def _digest(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            digest.update(block)
    return digest.hexdigest()


def story_identity(info):
    site, story = info.get("siteId"), info.get("storyId")
    if (site != SITE or not isinstance(story, str)
            or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,127}", story)):
        raise HandoffError("The handoff content has an unsupported site/story identity.")
    return site, story


def content(root):
    folder = root / "ai/content/jeongneung"
    info_path = folder / "content-info.json"
    if (any(path.is_symlink() for path in (root / "ai", root / "ai/content", folder))
            or not folder.is_dir() or info_path.is_symlink() or not info_path.is_file()):
        raise HandoffError("The bundled Jeongneung content-info.json is missing or unsafe.")
    try:
        info = _json(info_path)
        if not isinstance(info, dict):
            raise ValueError()
        site, story = story_identity(info)
        if (info.get("scope") != SCOPE or info.get("approvedForProduction") is not False
                or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,199}", info.get("contentVersion", ""))):
            raise ValueError()
        files = {}
        for kind in ("index", "corpus", "catalog", "manifest"):
            name = info["files"][kind]
            if not isinstance(name, str) or name in ("", ".", "..") or Path(name).name != name:
                raise ValueError()
            path = folder / name
            if path.is_symlink() or not path.is_file() or path.resolve().parent != folder.resolve():
                raise ValueError()
            expected = info["sha256"][name]
            if not isinstance(expected, str) or not re.fullmatch(r"[a-f0-9]{64}", expected) or _digest(path) != expected:
                raise ValueError()
            files[kind] = path.resolve()
        manifest = _json(files["manifest"])
        if (len(set(files.values())) != 4 or not isinstance(manifest, dict)
                or manifest.get("approvedForProduction") is not False
                or manifest.get("version") != info["contentVersion"]
                or manifest.get("stories") != {story: site}
                or not isinstance(manifest.get("chunks"), dict) or not manifest["chunks"]
                or any(not isinstance(chunk, dict) or chunk.get("siteId") != site or chunk.get("storyId") != story
                       for chunk in manifest["chunks"].values())):
            raise ValueError()
        return info, files
    except (KeyError, TypeError, ValueError, OSError):
        raise HandoffError("Bundled content identity, file paths or SHA-256 checks failed.") from None


def tools(environ):
    if os.name != "posix" or platform.system() not in ("Darwin", "Linux") or sys.version_info < (3, 11):
        raise HandoffError("Use Python 3.11 or later on macOS/Linux.")
    java = Path(environ["JAVA_HOME"]) / "bin/java" if environ.get("JAVA_HOME") else shutil.which("java")
    if not java or not Path(java).is_file() or not os.access(java, os.X_OK):
        raise HandoffError("Install JDK 17 and configure JAVA_HOME/PATH.")
    java = Path(java).resolve()
    try:
        probe_env = _base_environment(environ)
        if environ.get("JAVA_HOME"):
            probe_env["JAVA_HOME"] = environ["JAVA_HOME"]
        checked = subprocess.run([str(java), "-XshowSettings:properties", "-version"],
                                 capture_output=True, text=True, timeout=10, env=probe_env)
    except (OSError, subprocess.SubprocessError):
        raise HandoffError("JDK 17 could not be checked.") from None
    output = checked.stdout + checked.stderr
    version = re.search(r"^\s*java\.specification\.version\s*=\s*(\d+)\s*$", output, re.M)
    if checked.returncode or version is None or version.group(1) != "17":
        raise HandoffError("JDK 17 is required; select it with JAVA_HOME.")
    home = re.search(r"^\s*java\.home\s*=\s*(.+)$", output, re.M)
    if home is None:
        raise HandoffError("The JDK 17 home could not be determined.")
    java = Path(home.group(1).strip()).resolve() / "bin/java"
    if (not java.is_file() or not os.access(java, os.X_OK)
            or not (java.parent / "javac").is_file() or not os.access(java.parent / "javac", os.X_OK)):
        raise HandoffError("A JDK 17 installation, including javac, is required.")
    return java


def _base_environment(environ):
    return {key: environ[key] for key in ("PATH", "HOME", "LANG", "LC_ALL", "TMPDIR") if key in environ}


def build_environment(environ, java):
    # Do not expose provider/test credentials to installers or Gradle.
    selected = _base_environment(environ)
    return {**selected, "JAVA_HOME": str(java.parent.parent), "PYTHONDONTWRITEBYTECODE": "1"}


def runtime_environment(environ, root, info, files, state, token, hmac, port, python):
    # An inherited SPRING_DATASOURCE_URL, DOGGABI_DB_PATH, SERVER_* or direct
    # DOGGABI_AI_* property must never redirect this launcher to another DB/worker.
    site, story = story_identity(info)
    env = _base_environment(environ)
    for key in ("GEMINI_API_KEY", "GEMINI_API_KEY_FILE", "OPENAI_API_KEY", "OPENAI_API_KEY_FILE",
                "RAG_GENERATION_PROVIDER", "RAG_GENERATION_FALLBACK", "RAG_PIPELINE", "RAG_OPENAI_MODEL", "RAG_OPENAI_REASONING", "AI_PRESENCE_CONFIG"):
        if environ.get(key):
            env[key] = environ[key]
    env.update({"AI_DEMO_ENABLED": "true", "AI_DEMO_TOKEN": token, "AI_REQUEST_HMAC_KEY": hmac,
                "AI_DEMO_DB_PATH": str(state / "handoff.db"), "AI_RAG_MODE": "process",
                "AI_RAG_PYTHON": str(python), "AI_RAG_WORKER": str(root / "ai/worker_entry.py"),
                "AI_RAG_SUPPORTS_CONTEXT": "false", "AI_CONTENT_MANIFEST": str(files["manifest"]),
                "RAG_MANIFEST_PATH": str(files["manifest"]), "RAG_INDEX_PATH": str(files["index"]),
                "RAG_CORPUS_PATH": str(files["corpus"]), "RAG_CATALOG_PATH": str(files["catalog"]),
                "RAG_SITE_ID": site, "RAG_STORY_ID": story, "RAG_CONTENT_VERSION": info["contentVersion"],
                "RAG_ALLOW_UNAPPROVED_CONTENT": "true", "PYTHONDONTWRITEBYTECODE": "1"})
    return env


def _private_file(path):
    if path.is_symlink():
        raise HandoffError("A handoff/key file is a symbolic link; refusing it.")
    details = path.stat()
    if not stat.S_ISREG(details.st_mode) or details.st_uid != os.getuid() or stat.S_IMODE(details.st_mode) != 0o600:
        raise HandoffError("Handoff/key files must be regular owner-owned files with mode 0600.")


def credentials(environ):
    if environ.get('RAG_PIPELINE', 'planned-v4') not in ('planned-v4', 'compact-hybrid-v1'):
        raise HandoffError('Unsupported RAG pipeline.')
    if environ.get('RAG_OPENAI_MODEL', 'gpt-6-luna') not in ('gpt-6-luna', 'gpt-6-sol'):
        raise HandoffError('Unsupported OpenAI model.')
    if environ.get('RAG_OPENAI_REASONING', 'none') not in ('none', 'low') or (environ.get('RAG_OPENAI_REASONING') == 'low' and environ.get('RAG_OPENAI_MODEL') != 'gpt-6-sol'):
        raise HandoffError('Unsupported reasoning configuration.')
    provider = environ.get('RAG_GENERATION_PROVIDER', 'openai')
    if provider not in ('gemini', 'openai'):
        raise HandoffError('Unsupported generation provider.')
    fallback = environ.get('RAG_GENERATION_FALLBACK', 'none')
    if fallback not in ('none', 'gemini', 'openai') or fallback == provider:
        raise HandoffError('The generation fallback must be none or a different provider.')
    # Query/document embeddings always use OpenAI, even with a Gemini generator.
    _credential(environ, 'OPENAI_API_KEY', r'sk-[A-Za-z0-9_-]{30,4000}')
    if 'gemini' in (provider, fallback):
        _credential(environ, 'GEMINI_API_KEY', r'(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}')


def _credential(environ, name, pattern):
    direct, filename = environ.get(name), environ.get(name + '_FILE')
    if bool(direct) == bool(filename):
        raise HandoffError('Set exactly one credential source: ' + name + ' or ' + name + '_FILE.')
    if direct and not re.fullmatch(pattern, direct):
        raise HandoffError('Invalid ' + name + ' format.')
    if filename:
        path = Path(filename)
        if not path.is_absolute() or not path.exists():
            raise HandoffError(name + '_FILE must identify an existing absolute file.')
        _private_file(path)
        if any((parent / '.git').exists() for parent in path.resolve().parents):
            raise HandoffError(name + '_FILE must be outside every Git checkout.')
        # Only the provider reads the file contents on an actual model request.


def validate_settings(root, info, files, environ):
    site, story = story_identity(info)
    env = {key: value for key, value in environ.items() if key not in
           ("GEMINI_API_KEY", "GEMINI_API_KEY_FILE", "OPENAI_API_KEY", "OPENAI_API_KEY_FILE",
            "AI_DEMO_TOKEN", "AI_REQUEST_HMAC_KEY")}
    env.update({"RAG_INDEX_PATH": str(files["index"]), "RAG_CORPUS_PATH": str(files["corpus"]),
                "RAG_CATALOG_PATH": str(files["catalog"]), "RAG_MANIFEST_PATH": str(files["manifest"]),
                "RAG_CONTENT_VERSION": info["contentVersion"], "RAG_SITE_ID": site, "RAG_STORY_ID": story,
                "RAG_ALLOW_UNAPPROVED_CONTENT": "true", "PYTHONDONTWRITEBYTECODE": "1"})
    code = ("import sys; sys.path.insert(0, sys.argv[1]); "
            "from doggabi_rag.settings import load_settings; load_settings()")
    result = subprocess.run([sys.executable, "-I", "-B", "-c", code, str(root / "ai/src")],
                            env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=20)
    if result.returncode:
        raise HandoffError("Offline RAG settings validation failed; no provider was called.")


def _write_private(path, value):
    if path.exists() or path.is_symlink():
        _private_file(path)
    fd, name = tempfile.mkstemp(prefix=".writing-", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            json.dump(value, stream, ensure_ascii=False, indent=2)
            stream.write("\n")
        os.replace(name, path)
    finally:
        Path(name).unlink(missing_ok=True)


@contextmanager
def private_state(root, info):
    import fcntl
    site, story = story_identity(info)
    state = root / "backend/data/handoff"
    for path in (root / "backend/data", state):
        if path.is_symlink():
            raise HandoffError("The dedicated handoff directory cannot be a symbolic link.")
    state.mkdir(parents=True, exist_ok=True, mode=0o700)
    details = state.stat()
    if details.st_uid != os.getuid() or stat.S_IMODE(details.st_mode) != 0o700:
        raise HandoffError("The dedicated handoff directory must be owned by this user with mode 0700.")
    lock_path = state / ".launcher.lock"
    if lock_path.exists() or lock_path.is_symlink():
        _private_file(lock_path)
    fd = os.open(lock_path, os.O_RDWR | os.O_CREAT | getattr(os, "O_NOFOLLOW", 0), 0o600)
    with os.fdopen(fd, "a+") as lock:
        try:
            fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise HandoffError("A handoff launcher is already using this dedicated directory.") from None
        marker = state / "state.json"
        expected = {"formatVersion": 1, "scope": SCOPE, "siteId": site, "storyId": story,
                    "contentVersion": info["contentVersion"], "contentSha256": info["sha256"], "database": "handoff.db"}
        if marker.exists() or marker.is_symlink():
            _private_file(marker)
            if _json(marker) != expected:
                raise HandoffError("Existing handoff state belongs to different content; it was not changed.")
        elif any(path.name not in (".launcher.lock",) for path in state.iterdir()):
            raise HandoffError("Unrecognised existing handoff files/database; refusing to read or modify them.")
        else:
            _write_private(marker, expected)
        for path in state.iterdir():
            if path.is_symlink():
                raise HandoffError("Symbolic links are not permitted in dedicated handoff state.")
            if path.is_file():
                _private_file(path)
        secret_path = state / "server-secrets.json"
        if secret_path.exists():
            saved = _json(secret_path)
            if set(saved) != {"developmentToken", "requestHmacKey"} or any(
                    not isinstance(value, str) or not re.fullmatch(r"[a-f0-9]{64}", value) for value in saved.values()):
                raise HandoffError("Saved handoff credentials are invalid; refusing to replace them.")
        elif (state / "handoff.db").exists():
            raise HandoffError("Existing handoff database has no matching secrets; refusing to regenerate its HMAC.")
        else:
            saved = {"developmentToken": secrets.token_hex(32), "requestHmacKey": secrets.token_hex(32)}
            _write_private(secret_path, saved)
        yield state, saved


def _checked_command(arguments, cwd, env, log):
    if subprocess.run(arguments, cwd=cwd, env=env, stdout=log, stderr=subprocess.STDOUT).returncode:
        raise HandoffError("Package installation or bootJar failed; inspect the private bootstrap.log.")


def install_and_build(root, state, java, environ):
    env = build_environment(environ, java)
    venv = root / "ai/.venv"
    if venv.is_symlink():
        raise HandoffError("The handoff virtual environment cannot be a symbolic link.")
    python = venv / "bin/python"
    inputs = [root / "ai/pyproject.toml", *sorted((root / "ai/src").rglob("*.py"))]
    fingerprint = {str(path.relative_to(root / "ai")): _digest(path) for path in inputs}
    record = venv / ".handoff-package.json"
    if record.exists() or record.is_symlink():
        _private_file(record)
    log_path = state / "bootstrap.log"
    if log_path.exists():
        _private_file(log_path)
    with log_path.open("ab") as log:
        log_path.chmod(0o600)
        if not python.is_file():
            _checked_command([sys.executable, "-m", "venv", str(venv)], root, env, log)
        if not record.is_file() or _json(record) != fingerprint:
            with tempfile.TemporaryDirectory(prefix="package-", dir=state) as name:
                copy = Path(name)
                shutil.copyfile(root / "ai/pyproject.toml", copy / "pyproject.toml")
                shutil.copytree(root / "ai/src", copy / "src", ignore=shutil.ignore_patterns("__pycache__", "*.pyc", "*.egg-info"))
                _checked_command([str(python), "-m", "pip", "install", "--no-deps", "--upgrade", str(copy)], root, env, log)
            _write_private(record, fingerprint)
        jar = root / "backend/build/libs/server-0.0.1-SNAPSHOT.jar"
        backend_inputs = [root / "backend/build.gradle", root / "backend/settings.gradle",
                          *[path for path in (root / "backend/src").rglob("*") if path.is_file()]]
        if not jar.is_file() or any(path.stat().st_mtime > jar.stat().st_mtime for path in backend_inputs):
            _checked_command([str(root / "backend/gradlew"), "--no-daemon", "bootJar"], root / "backend", env, log)
        if not python.is_file() or not jar.is_file():
            raise HandoffError("The installed Python or built server jar is missing.")
    return python, jar


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def wait_ready(process, port, token, timeout=45):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), _NoRedirect())
    base = f"http://127.0.0.1:{port}"
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        if process.poll() is not None:
            raise HandoffError("The loopback server stopped during startup; inspect private server.log.")
        try:
            with opener.open(base + "/openapi/ai-api.json", timeout=1) as response:
                document = json.loads(response.read(262145))
                if response.status != 200 or "/api/v1/ai/questions" not in document.get("paths", {}):
                    raise ValueError()
            request = urllib.request.Request(base + "/api/v1/ai/questions/" + str(uuid.uuid4()),
                                             headers={"Authorization": "Bearer " + token})
            try:
                opener.open(request, timeout=1).close()
            except urllib.error.HTTPError as response:
                if response.code == 404:
                    return
        except (OSError, ValueError):
            pass
        time.sleep(0.1)
    raise HandoffError("Loopback server readiness timed out; inspect private server.log.")


def prepare_story(state, info, root=ROOT):
    """Prepare only the package's identity in its private DB; never rename/overwrite stories."""
    site, story = story_identity(info)
    canonical = story == CANONICAL_STORY
    script = ""
    if canonical:
        try:
            script = (root / "backend/src/main/resources/narration/jeongneung_01.txt").read_text(encoding="utf-8").strip()
        except (OSError, UnicodeError):
            raise HandoffError("The reviewed Jeongneung narration resource could not be read.") from None
        if not script:
            raise HandoffError("The reviewed Jeongneung narration resource is empty.")
    expected = ((story, site, 1, "도성 밖으로 옮겨진 능", script)
                if canonical else (story, site, 998, STORY_ROW[3], STORY_ROW[4]))
    database = state / "handoff.db"
    _private_file(database)
    try:
        with closing(sqlite3.connect(database.as_uri() + "?mode=rw", uri=True, timeout=5)) as connection, connection:
            connection.execute("PRAGMA foreign_keys=ON")
            found = connection.execute("SELECT story_id,site_id,seq,title,script FROM stories WHERE story_id=?", (story,)).fetchone()
            if found is not None:
                # local profile may already have seeded the canonical first-release story. Its title/script
                # belong to the content owner, so matching site/sequence is enough and no fields are changed.
                compatible = found[:3] == expected[:3] if canonical else found == expected
                if not compatible:
                    raise HandoffError("The package story conflicts with an existing row; nothing was overwritten.")
                # Only the exact old local seed is ours to migrate; preserve authored content.
                if canonical and found[3:] == (expected[3], "대본 준비 중 (로컬 임시)"):
                    connection.execute("UPDATE stories SET script=? WHERE story_id=?", (script, story))
                return
            occupied = connection.execute("SELECT story_id FROM stories WHERE site_id=? AND seq=?", expected[1:3]).fetchone()
            if occupied is not None:
                raise HandoffError("The package story sequence is already occupied; nothing was overwritten.")
            connection.execute("INSERT INTO stories(story_id,site_id,seq,title,script) VALUES(?,?,?,?,?)", expected)
    except sqlite3.Error:
        raise HandoffError("The package story could not be prepared; no other database was opened.") from None


def check_migration_history(state):
    """Reject the old AI-only V3 database without changing its contents or history."""
    database = state / "handoff.db"
    if not database.exists():
        return
    try:
        with closing(sqlite3.connect(database.as_uri() + "?mode=ro", uri=True)) as connection:
            found = connection.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name='flyway_schema_history'").fetchone()
            legacy = found and connection.execute("SELECT 1 FROM flyway_schema_history WHERE version='3' AND script='V3__ai_question_requests.sql' AND success=1").fetchone()
        if legacy:
            raise HandoffError("Legacy AI-only V3 database detected. Stop the old launcher, back up backend/data/handoff outside the active directory, then start with an empty handoff directory. Never delete data or repair Flyway history in place.")
    except sqlite3.Error:
        raise HandoffError("Cannot validate the dedicated database migration history; no history was changed.") from None


def client_configuration(info, port, token):
    site, story = story_identity(info)
    return {"scope": SCOPE, "baseUrl": f"http://127.0.0.1:{port}", "port": port, "siteId": site,
            "presenceMode": "device" if os.environ.get("AI_PRESENCE_CONFIG", "").strip() else "synthetic",
            "storyId": story, "auth": {"mode": "developmentToken", "developmentToken": token},
            "presence": {"synthetic": True, "latitude": 37.0, "longitude": 127.0, "accuracyMeters": 10,
                         "measuredAtMode": "current_utc_at_send"}}


def stop_server(process):
    if process is not None and process.poll() is None:
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            return
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait(timeout=3)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8080, help="Loopback port; 0 selects an available port")
    parser.add_argument("--check-only", action="store_true", help="Offline content/tool/settings checks; no install, server or key-file reads")
    args = parser.parse_args(argv)
    if not 0 <= args.port <= 65535:
        parser.error("port must be between 0 and 65535")
    process, old_umask = None, os.umask(0o077)
    old_handlers = {}
    try:
        info, files = content(ROOT)
        java = tools(os.environ)
        validate_settings(ROOT, info, files, os.environ)
        if args.check_only:
            print("Offline checks passed; credentials, model and Android connection were not checked.", file=sys.stderr)
            return 0
        credentials(os.environ)
        with socket.socket() as probe:
            try:
                probe.bind(("127.0.0.1", args.port))
            except OSError:
                raise HandoffError("The requested loopback port is already in use.") from None
            port = probe.getsockname()[1]
        with private_state(ROOT, info) as (state, saved):
            check_migration_history(state)
            python, jar = install_and_build(ROOT, state, java, os.environ)
            env = runtime_environment(os.environ, ROOT, info, files, state, saved["developmentToken"], saved["requestHmacKey"], port, python)
            log_path = state / "server.log"
            if log_path.exists():
                _private_file(log_path)
            try:
                with log_path.open("ab") as log:
                    log_path.chmod(0o600)
                    def interrupt(_signum, _frame):
                        raise KeyboardInterrupt()
                    for signum in (signal.SIGINT, signal.SIGTERM):
                        old_handlers[signum] = signal.signal(signum, interrupt)
                    database = state / "handoff.db"
                    process = subprocess.Popen([str(java), "-jar", str(jar), "--spring.profiles.active=local,ai-demo",
                                                "--server.address=127.0.0.1", f"--server.port={port}",
                                                "--doggabi.ai.rag.mode=process", "--doggabi.ai.rag.context-supported=false",
                                                f"--doggabi.db.path={database}",
                                                f"--spring.datasource.url=jdbc:sqlite:{database}?foreign_keys=on&journal_mode=WAL&busy_timeout=5000"],
                                               cwd=ROOT / "backend", env=env,
                                               stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
                    wait_ready(process, port, saved["developmentToken"])
                    prepare_story(state, info)
                    config = state / "app-development.json"
                    _write_private(config, client_configuration(info, port, saved["developmentToken"]))
                    print(str(config), flush=True)  # Location only: never print the token or HMAC.
                    code = process.wait()
                    if code:
                        raise HandoffError("The loopback server stopped; inspect private server.log.")
            finally:
                # Retain the launcher lock until the server/worker group has stopped.
                stop_server(process)
                process = None
        return 0
    except KeyboardInterrupt:
        return 0
    except HandoffError as error:
        print("Handoff setup failed: " + str(error), file=sys.stderr)
        return 1
    except (OSError, ValueError, subprocess.SubprocessError):
        print("Handoff setup failed; check tool/content setup and private logs. No credentials were printed.", file=sys.stderr)
        return 1
    finally:
        stop_server(process)
        for signum, handler in old_handlers.items():
            signal.signal(signum, handler)
        os.umask(old_umask)


if __name__ == "__main__":
    raise SystemExit(main())
