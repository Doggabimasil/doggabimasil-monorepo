#!/usr/bin/env python3
"""Connect an installed debug Android app to the guarded local RAG server.

No provider request is made. Development credentials travel on stdin only and
are kept in the app's private files directory, never an APK or shared storage.
"""

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import urllib.error
import urllib.request
from urllib.parse import urlsplit
import uuid


DEFAULT_CONFIG = Path(__file__).resolve().parents[1] / "data/handoff/app-development.json"
DEFAULT_PACKAGE = "kr.doggabi.masil"
MAX_CONFIG_BYTES = 16 * 1024
WRITE_CONFIG = ("umask 077; mkdir -p files && "
                "cat > files/app-development.json.tmp && "
                "chmod 600 files/app-development.json.tmp && "
                "mv files/app-development.json.tmp files/app-development.json")


class AndroidConnectionError(RuntimeError):
    """Only fixed, credential-free messages may reach the console."""


def read_config(path):
    if path.is_symlink() or not path.is_file():
        raise AndroidConnectionError("Start the handoff server first; its app-development.json is required.")
    info = path.stat()
    if os.name == "posix" and (info.st_uid != os.getuid() or stat.S_IMODE(info.st_mode) != 0o600):
        raise AndroidConnectionError("The server config must be owner-owned with mode 0600.")
    with path.open("rb") as stream:
        raw = stream.read(MAX_CONFIG_BYTES + 1)
    try:
        if len(raw) > MAX_CONFIG_BYTES:
            raise ValueError()
        config = json.loads(raw.decode("utf-8"))
        url = urlsplit(config["baseUrl"])
        port = config["port"]
        auth = config["auth"]
        token = auth["developmentToken"]
        if (config["scope"] != "internal_integration_only"
                or type(port) is not int or not 1 <= port <= 65535
                or url.scheme != "http" or url.hostname not in ("127.0.0.1", "localhost")
                or url.port != port or url.username or url.password or url.path not in ("", "/")
                or url.query or url.fragment or auth["mode"] != "developmentToken"
                or not isinstance(token, str) or not re.fullmatch(r"[A-Za-z0-9_-]{24,256}", token)
                or config["presence"]["synthetic"] is not True):
            raise ValueError()
        return raw, port, token
    except (KeyError, TypeError, ValueError, UnicodeError):
        raise AndroidConnectionError("Invalid internal handoff configuration; regenerate it with the server launcher.") from None


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, newurl):
        return None


def check_server(port, token):
    """Check token/server pairing without starting a generation."""
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
    request = urllib.request.Request(
        f"http://127.0.0.1:{port}/api/v1/ai/questions/{uuid.uuid4()}",
        headers={"Authorization": "Bearer " + token})
    try:
        opener.open(request, timeout=3).close()
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return
    except OSError:
        pass
    raise AndroidConnectionError("The local server/token check failed; keep the server running and check the host port.")


def find_adb(explicit):
    if explicit:
        found = shutil.which(explicit)
        if found:
            return found
    else:
        found = shutil.which("adb")
        if found:
            return found
        for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
            if os.environ.get(variable):
                path = Path(os.environ[variable]) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
                if path.is_file():
                    return str(path)
    raise AndroidConnectionError("adb was not found; set ANDROID_HOME or pass --adb with the platform-tools executable.")


def run_adb(prefix, arguments, data=None):
    try:
        result = subprocess.run([*prefix, *arguments], input=data,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=15)
    except (OSError, subprocess.SubprocessError):
        raise AndroidConnectionError("adb could not complete the connection step.") from None
    if result.returncode:
        raise AndroidConnectionError("adb failed; unlock one connected device, install the debug app and check its package.")


def connect(adb, device, package, raw, device_port, host_port):
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", package):
        raise AndroidConnectionError("Invalid Android application package.")
    prefix = [adb, *(["-s", device] if device else [])]
    # run-as rejects release/non-debuggable apps before configuration is written.
    run_adb(prefix, ["shell", "run-as", package, "id"])
    run_adb(prefix, ["reverse", f"tcp:{device_port}", f"tcp:{host_port}"])
    run_adb(prefix, ["shell", "am", "force-stop", package])
    run_adb(prefix, ["shell", "-T", f"run-as {package} sh -c '{WRITE_CONFIG}'"], raw)
    # Android's launcher entry is resolved rather than assuming an Activity class.
    run_adb(prefix, ["shell", "monkey", "-p", package,
                     "-c", "android.intent.category.LAUNCHER", "1"])


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--package", default=DEFAULT_PACKAGE)
    parser.add_argument("--device", default="", help="adb serial when more than one device is connected")
    parser.add_argument("--adb", default="", help="adb executable, otherwise PATH/Android SDK environment")
    parser.add_argument("--host-port", type=int, help="PC relay port; the Android-side URL is unchanged")
    args = parser.parse_args(argv)
    if args.host_port is not None and not 1 <= args.host_port <= 65535:
        parser.error("--host-port must be 1..65535")
    try:
        raw, device_port, token = read_config(args.config)
        host_port = args.host_port if args.host_port is not None else device_port
        check_server(host_port, token)
        connect(find_adb(args.adb), args.device, args.package, raw, device_port, host_port)
        print("Connected the debug app to the real RAG server. Keep that server running.")
        print("Development authentication and location are synthetic; Firebase/member integration is separate.")
        return 0
    except AndroidConnectionError as error:
        print("Android connection failed: " + str(error), file=sys.stderr)
        return 1
    except (OSError, ValueError):
        print("Android connection failed; check local tools and the private server config.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
