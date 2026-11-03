"""Offline Android connection checks; no device, credentials or model calls."""

import importlib.util
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch


spec = importlib.util.spec_from_file_location(
    "connect_android", Path(__file__).resolve().parents[1] / "scripts/connect_android.py")
connection = importlib.util.module_from_spec(spec)
spec.loader.exec_module(connection)


class AndroidConnectionTests(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.path = Path(self.folder.name) / "app-development.json"
        self.config = {"scope": "internal_integration_only", "port": 8080,
                       "baseUrl": "http://127.0.0.1:8080", "siteId": "JEONGNEUNG",
                       "storyId": "internal-story", "presence": {"synthetic": True},
                       "auth": {"mode": "developmentToken", "developmentToken": "synthetic-private-token-for-unit-tests"}}
        self.write()

    def write(self):
        self.path.write_text(json.dumps(self.config))
        self.path.chmod(0o600)

    def test_accepts_launcher_config_without_rewriting_it(self):
        raw, port, token = connection.read_config(self.path)
        self.assertEqual(raw, self.path.read_bytes())
        self.assertEqual(port, 8080)
        self.assertEqual(token, self.config["auth"]["developmentToken"])

    def test_non_loopback_redirect_and_port_mismatch_rejected(self):
        for url in ("https://example.org:8080", "http://127.0.0.1:9090",
                    "http://127.0.0.1:8080?token=secret", "http://user:secret@127.0.0.1:8080"):
            with self.subTest(url=url):
                self.config["baseUrl"] = url
                self.write()
                with self.assertRaises(connection.AndroidConnectionError):
                    connection.read_config(self.path)

    def test_production_or_non_synthetic_config_rejected(self):
        self.config["scope"] = "production"
        self.write()
        with self.assertRaises(connection.AndroidConnectionError):
            connection.read_config(self.path)
        self.config["scope"] = "internal_integration_only"
        self.config["presence"]["synthetic"] = False
        self.write()
        with self.assertRaises(connection.AndroidConnectionError):
            connection.read_config(self.path)

    @unittest.skipUnless(os.name == "posix", "POSIX private file modes")
    def test_public_file_and_symlink_rejected(self):
        self.path.chmod(0o644)
        with self.assertRaises(connection.AndroidConnectionError):
            connection.read_config(self.path)
        self.path.chmod(0o600)
        link = self.path.with_name("link.json")
        link.symlink_to(self.path)
        with self.assertRaises(connection.AndroidConnectionError):
            connection.read_config(link)

    @patch.object(connection.subprocess, "run")
    def test_secret_only_on_stdin_and_relay_preserves_device_port(self, run):
        run.return_value = subprocess.CompletedProcess([], 0, b"", b"")
        raw = self.path.read_bytes()
        connection.connect("adb", "device-1", "kr.doggabi.masil", raw, 8080, 18081)
        calls = run.call_args_list
        self.assertEqual(len(calls), 5)
        self.assertIn(["adb", "-s", "device-1", "reverse", "tcp:8080", "tcp:18081"],
                      [c.args[0] for c in calls])
        self.assertEqual([c.kwargs["input"] for c in calls if c.kwargs["input"] is not None], [raw])
        self.assertNotIn(self.config["auth"]["developmentToken"], repr([c.args for c in calls]))
        self.assertIn("app-development.json.tmp", calls[3].args[0][-1])

    @patch.object(connection.subprocess, "run")
    def test_invalid_package_never_reaches_adb(self, run):
        with self.assertRaises(connection.AndroidConnectionError):
            connection.connect("adb", "", "app;echo secret", b"{}", 8080, 8080)
        run.assert_not_called()

    @patch.object(connection.subprocess, "run")
    def test_non_debug_app_failure_does_not_write_config(self, run):
        run.return_value = subprocess.CompletedProcess([], 1, b"", b"private details")
        with self.assertRaises(connection.AndroidConnectionError) as error:
            connection.connect("adb", "", "kr.doggabi.masil", b"{}", 8080, 8080)
        self.assertEqual(run.call_count, 1)
        self.assertNotIn("private details", str(error.exception))


if __name__ == "__main__":
    unittest.main()
