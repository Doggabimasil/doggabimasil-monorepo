"""Offline launcher safety tests; no JVM, model, real credentials or network."""

from contextlib import redirect_stderr, redirect_stdout, closing
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import sqlite3
import stat
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

SPEC = importlib.util.spec_from_file_location("handoff_launcher", Path(__file__).resolve().parents[1] / "scripts/start_ai_handoff.py")
launcher = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(launcher)


OPENAI = 'sk-' + 'synthetic' * 6

class HandoffLauncherTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "checkout"
        self.root.mkdir()
        narration = self.root / "backend/src/main/resources/narration/jeongneung_01.txt"
        narration.parent.mkdir(parents=True)
        narration.write_text("검수된 정릉 대본", encoding="utf-8")
        (self.root / ".git").write_text("gitdir: fixture")
        folder = self.root / "ai/content/jeongneung"
        folder.mkdir(parents=True)
        names = {"index": "index.sqlite3", "corpus": "corpus.json", "catalog": "catalog.json", "manifest": "manifest.json"}
        for kind, name in names.items():
            (folder / name).write_text(json.dumps({"approvedForProduction": False, "version":"fixture-v1",
                    "stories":{launcher.STORY:launcher.SITE},
                    "chunks":{"fixture-chunk":{"siteId":launcher.SITE,"storyId":launcher.STORY}}})
                    if kind == "manifest" else "fixture", encoding="utf-8")
        self.info = {"contentVersion": "fixture-v1", "siteId": launcher.SITE, "storyId": launcher.STORY,
                     "scope": launcher.SCOPE, "approvedForProduction": False, "files": names,
                     "sha256": {name: hashlib.sha256((folder / name).read_bytes()).hexdigest() for name in names.values()}}
        self.info_path = folder / "content-info.json"
        self.info_path.write_text(json.dumps(self.info), encoding="utf-8")
        self.files = {kind: folder / name for kind, name in names.items()}
        self.fake_key = "AIza" + "validation-only-not-a-real-key-123456"

    def test_old_ai_only_v3_is_rejected_without_mutating_database(self):
        state = self.root / "legacy"
        state.mkdir()
        database = state / "handoff.db"
        with closing(sqlite3.connect(database)) as connection:
            connection.execute("CREATE TABLE flyway_schema_history(version TEXT,script TEXT,success INTEGER)")
            connection.execute("INSERT INTO flyway_schema_history VALUES('3','V3__ai_question_requests.sql',1)")
            connection.commit()
        before = database.read_bytes()
        with self.assertRaisesRegex(launcher.HandoffError, "Legacy AI-only V3"):
            launcher.check_migration_history(state)
        self.assertEqual(database.read_bytes(), before)

    def test_content_hashes_and_internal_scope_are_required(self):
        self.assertEqual(launcher.content(self.root)[0]["storyId"], launcher.STORY)
        self.files["corpus"].write_text("tampered")
        with self.assertRaises(launcher.HandoffError):
            launcher.content(self.root)

    def use_story(self, story):
        self.info["storyId"] = story
        manifest = {"approvedForProduction":False,"version":self.info["contentVersion"],
                    "stories":{story:launcher.SITE},
                    "chunks":{"fixture-chunk":{"siteId":launcher.SITE,"storyId":story}}}
        self.files["manifest"].write_text(json.dumps(manifest))
        self.info["sha256"][self.files["manifest"].name] = hashlib.sha256(self.files["manifest"].read_bytes()).hexdigest()
        self.info_path.write_text(json.dumps(self.info))

    def test_canonical_identity_is_derived_for_runtime_state_and_app(self):
        self.use_story(launcher.CANONICAL_STORY)
        info, files = launcher.content(self.root)
        runtime = launcher.runtime_environment({},self.root,info,files,self.root / "state","t"*64,"h"*64,8080,self.root/"python")
        self.assertEqual(runtime["RAG_STORY_ID"],launcher.CANONICAL_STORY)
        self.assertEqual(launcher.client_configuration(info,8080,"t"*64)["storyId"],launcher.CANONICAL_STORY)
        with launcher.private_state(self.root,info) as (state,_):
            self.assertEqual(json.loads((state/"state.json").read_text())["storyId"],launcher.CANONICAL_STORY)
        with patch.object(launcher.subprocess,"run",return_value=SimpleNamespace(returncode=0)) as run:
            launcher.validate_settings(self.root,info,files,{})
        self.assertEqual(run.call_args.kwargs["env"]["RAG_STORY_ID"],launcher.CANONICAL_STORY)

    def test_manifest_version_story_and_chunk_identity_must_match_even_with_valid_hash(self):
        self.use_story(launcher.CANONICAL_STORY)
        original=json.loads(self.files["manifest"].read_text())
        for change in ("version","stories","chunk"):
            manifest=json.loads(json.dumps(original))
            if change=="version":manifest["version"]="another-version"
            elif change=="stories":manifest["stories"]={launcher.STORY:launcher.SITE}
            else:manifest["chunks"]["fixture-chunk"]["storyId"]=launcher.STORY
            self.files["manifest"].write_text(json.dumps(manifest))
            self.info["sha256"]["manifest.json"]=hashlib.sha256(self.files["manifest"].read_bytes()).hexdigest()
            self.info_path.write_text(json.dumps(self.info))
            with self.subTest(change=change),self.assertRaises(launcher.HandoffError):launcher.content(self.root)

    def test_existing_legacy_state_is_not_silently_relabelled_as_canonical(self):
        with launcher.private_state(self.root,self.info):pass
        self.use_story(launcher.CANONICAL_STORY)
        with self.assertRaisesRegex(launcher.HandoffError,"different content"):
            with launcher.private_state(self.root,self.info):pass

    def test_canonical_story_is_visible_and_matching_local_seed_is_preserved(self):
        self.use_story(launcher.CANONICAL_STORY)
        with launcher.private_state(self.root,self.info) as (state,_):
            database=state/"handoff.db"
            with closing(sqlite3.connect(database)) as conn, conn:
                conn.execute("CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,title TEXT,script TEXT,UNIQUE(site_id,seq))")
                conn.execute("INSERT INTO stories VALUES(?,?,?,?,?)",(launcher.CANONICAL_STORY,launcher.SITE,1,"existing title","existing script"))
            database.chmod(0o600)
            launcher.prepare_story(state,self.info,self.root)
            with closing(sqlite3.connect(database)) as conn, conn:
                row=conn.execute("SELECT story_id,site_id,seq,title,script FROM stories").fetchone()
                self.assertEqual(row,(launcher.CANONICAL_STORY,launcher.SITE,1,"existing title","existing script"))
                self.assertEqual(conn.execute("SELECT count(*) FROM stories WHERE seq=1").fetchone()[0],1)

    def test_canonical_story_is_inserted_at_first_release_sequence_and_conflicts_fail_closed(self):
        self.use_story(launcher.CANONICAL_STORY)
        with launcher.private_state(self.root,self.info) as (state,_):
            database=state/"handoff.db"
            with closing(sqlite3.connect(database)) as conn, conn:
                conn.execute("CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,title TEXT,script TEXT,UNIQUE(site_id,seq))")
            database.chmod(0o600)
            launcher.prepare_story(state,self.info,self.root)
            with closing(sqlite3.connect(database)) as conn, conn:
                self.assertEqual(conn.execute("SELECT story_id,site_id,seq FROM stories").fetchone(),(launcher.CANONICAL_STORY,launcher.SITE,1))
                self.assertEqual(conn.execute("SELECT script FROM stories").fetchone()[0], "검수된 정릉 대본")
                conn.execute("UPDATE stories SET script='대본 준비 중 (로컬 임시)'")
            launcher.prepare_story(state,self.info,self.root)
            with closing(sqlite3.connect(database)) as conn, conn:
                self.assertEqual(conn.execute("SELECT script FROM stories").fetchone()[0], "검수된 정릉 대본")
                conn.execute("UPDATE stories SET site_id='UIREUNG'")
            before=database.read_bytes()
            with self.assertRaises(launcher.HandoffError):launcher.prepare_story(state,self.info,self.root)
            self.assertEqual(database.read_bytes(),before)
            with closing(sqlite3.connect(database)) as conn, conn:
                conn.execute("DELETE FROM stories")
                conn.execute("INSERT INTO stories VALUES('existing-first-release','JEONGNEUNG',1,'owned title','owned script')")
            before=database.read_bytes()
            with self.assertRaisesRegex(launcher.HandoffError,"sequence is already occupied"):
                launcher.prepare_story(state,self.info,self.root)
            self.assertEqual(database.read_bytes(),before)

    def test_missing_or_empty_reviewed_narration_does_not_mutate_database(self):
        self.use_story(launcher.CANONICAL_STORY)
        with launcher.private_state(self.root,self.info) as (state,_):
            database=state/"handoff.db"
            with closing(sqlite3.connect(database)) as conn, conn:
                conn.execute("CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,title TEXT,script TEXT,UNIQUE(site_id,seq))")
            database.chmod(0o600)
            narration=self.root/"backend/src/main/resources/narration/jeongneung_01.txt"
            before=database.read_bytes()
            for contents in ("", None):
                if contents is None:narration.unlink()
                else:narration.write_text(contents,encoding="utf-8")
                with self.subTest(contents=contents),self.assertRaises(launcher.HandoffError):
                    launcher.prepare_story(state,self.info,self.root)
                self.assertEqual(database.read_bytes(),before)

    def test_content_escape_and_symlinks_are_rejected(self):
        self.info["files"]["index"] = "../index.sqlite3"
        self.info_path.write_text(json.dumps(self.info))
        with self.assertRaises(launcher.HandoffError):
            launcher.content(self.root)
        self.info["files"]["index"] = "index.sqlite3"
        self.info_path.write_text(json.dumps(self.info))
        self.files["index"].unlink()
        self.files["index"].symlink_to(self.files["corpus"])
        with self.assertRaises(launcher.HandoffError):
            launcher.content(self.root)

    def test_missing_or_duplicate_credentials_fail_without_echo(self):
        for env in ({}, {"OPENAI_API_KEY": OPENAI, "OPENAI_API_KEY_FILE": "/unused"}):
            with self.assertRaises(launcher.HandoffError) as caught:
                launcher.credentials(env)
            self.assertNotIn(self.fake_key, str(caught.exception))
        launcher.credentials({"OPENAI_API_KEY": OPENAI})

    def test_openai_is_the_default_generator_and_gemini_only_is_explicit(self):
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"GEMINI_API_KEY": self.fake_key})
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"GEMINI_API_KEY": self.fake_key, "RAG_GENERATION_PROVIDER": "gemini"})
        launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key,
                              "RAG_GENERATION_PROVIDER": "gemini"})
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini"})
        launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key,
                              "RAG_GENERATION_FALLBACK": "gemini"})
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"GEMINI_API_KEY": self.fake_key, "OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "openai"})

    def test_compact_mode_and_model_are_explicit_and_bounded(self):
        launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key,
                              "RAG_PIPELINE": "compact-hybrid-v1", "RAG_OPENAI_MODEL": "gpt-6-sol"})
        for name in ("RAG_PIPELINE", "RAG_OPENAI_MODEL"):
            with self.assertRaises(launcher.HandoffError):
                launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key, name: "unsupported"})

    def test_low_reasoning_requires_explicit_sol_model(self):
        launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key,
                              "RAG_OPENAI_MODEL": "gpt-6-sol", "RAG_OPENAI_REASONING": "low"})
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "GEMINI_API_KEY": self.fake_key, "RAG_OPENAI_REASONING": "low"})

    def test_key_file_is_never_read_and_permissions_and_location_are_checked(self):
        key = Path(self.temp.name) / "fixture.key"
        key.write_text("not read by launcher")
        key.chmod(0o600)
        with patch.object(Path, "read_text", side_effect=AssertionError("key contents must not be read")):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini", "GEMINI_API_KEY_FILE": str(key)})
        key.chmod(0o644)
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini", "GEMINI_API_KEY_FILE": str(key)})
        key.chmod(0o600)
        with patch.object(launcher.os, "getuid", return_value=os.getuid() + 1):
            with self.assertRaises(launcher.HandoffError):
                launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini", "GEMINI_API_KEY_FILE": str(key)})
        alias = Path(self.temp.name) / "key-link"
        alias.symlink_to(key)
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini", "GEMINI_API_KEY_FILE": str(alias)})
        key_in_repo = self.root / "fixture.key"
        key_in_repo.write_text("fixture");key_in_repo.chmod(0o600)
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({"OPENAI_API_KEY": OPENAI, "RAG_GENERATION_FALLBACK": "gemini", "GEMINI_API_KEY_FILE": str(key_in_repo)})

    def test_openai_file_is_required_and_checked_without_reading_contents(self):
        key = Path(self.temp.name) / "openai.env"
        key.write_text("not read by launcher")
        key.chmod(0o600)
        env = {"OPENAI_API_KEY_FILE": str(key)}
        with patch.object(Path, "read_text", side_effect=AssertionError("must not read credentials")):
            launcher.credentials(env)
        key.chmod(0o644)
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials(env)

    def test_saved_token_and_hmac_are_reused_with_owner_only_permissions(self):
        with launcher.private_state(self.root, self.info) as (state, first):
            self.assertEqual(stat.S_IMODE(state.stat().st_mode), 0o700)
            self.assertEqual(stat.S_IMODE((state / "server-secrets.json").stat().st_mode), 0o600)
        with launcher.private_state(self.root, self.info) as (_, second):
            self.assertEqual(first, second)

    def test_existing_database_without_handoff_marker_is_not_opened(self):
        state = self.root / "backend/data/handoff"
        state.mkdir(parents=True, mode=0o700)
        database = state / "handoff.db";database.write_bytes(b"existing database sentinel");database.chmod(0o600)
        with patch.object(launcher.sqlite3, "connect") as connect:
            with self.assertRaises(launcher.HandoffError):
                with launcher.private_state(self.root, self.info):
                    pass
            connect.assert_not_called()
        self.assertEqual(database.read_bytes(), b"existing database sentinel")

    def test_private_state_rejects_open_permissions_symlinks_and_concurrent_launcher(self):
        with launcher.private_state(self.root, self.info) as (state, _):
            with self.assertRaises(launcher.HandoffError):
                with launcher.private_state(self.root, self.info):
                    pass
        saved = state / "server-secrets.json"
        saved.chmod(0o644)
        with self.assertRaises(launcher.HandoffError):
            with launcher.private_state(self.root, self.info):pass
        saved.chmod(0o600)
        saved.unlink();saved.symlink_to(self.info_path)
        with self.assertRaises(launcher.HandoffError):
            with launcher.private_state(self.root, self.info):pass

    def test_real_presence_policy_reaches_runtime_and_selects_device_location(self):
        policy = str(self.root / "presence.json")
        env = {"AI_PRESENCE_CONFIG": policy}
        runtime = launcher.runtime_environment(env, self.root, self.info, self.files,
                    self.root / "state", "t" * 64, "h" * 64, 8080, self.root / "python")
        self.assertEqual(runtime["AI_PRESENCE_CONFIG"], policy)
        with patch.dict(os.environ, env, clear=True):
            self.assertEqual(launcher.client_configuration(self.info,8080,"t"*64)["presenceMode"], "device")
        with patch.dict(os.environ, {}, clear=True):
            self.assertEqual(launcher.client_configuration(self.info,8080,"t"*64)["presenceMode"], "synthetic")

    def test_runtime_environment_is_guarded_and_builds_get_no_secrets(self):
        env = {"PATH": "/fixture", "GEMINI_API_KEY": self.fake_key, "AI_DEMO_TOKEN": "old",
               "AI_REQUEST_HMAC_KEY": "old", "SPRING_APPLICATION_JSON": "unsafe", "JAVA_TOOL_OPTIONS": "unsafe",
               "SPRING_DATASOURCE_URL": "jdbc:sqlite:unrelated.db", "DOGGABI_DB_PATH": "/unrelated.db",
               "DOGGABI_AI_RAG_PYTHON": "/other/python", "DOGGABI_AI_RAG_WORKER": "/other/worker",
               "SERVER_ADDRESS": "0.0.0.0", "PYTHONPATH": "/other/package", "PYTHONHOME": "/other/python"}
        runtime = launcher.runtime_environment(env, self.root, self.info, self.files, self.root / "state", "t" * 64, "h" * 64, 8080, self.root / "python")
        self.assertEqual(runtime["AI_RAG_MODE"], "process")
        self.assertEqual(runtime["AI_RAG_SUPPORTS_CONTEXT"], "false")
        self.assertEqual(runtime["RAG_ALLOW_UNAPPROVED_CONTENT"], "true")
        self.assertEqual(runtime["RAG_STORY_ID"], launcher.STORY)
        self.assertEqual(runtime["AI_CONTENT_MANIFEST"], runtime["RAG_MANIFEST_PATH"])
        self.assertNotIn("SPRING_APPLICATION_JSON", runtime)
        self.assertNotIn("JAVA_TOOL_OPTIONS", runtime)
        for key in ("SPRING_DATASOURCE_URL", "DOGGABI_DB_PATH", "DOGGABI_AI_RAG_PYTHON", "DOGGABI_AI_RAG_WORKER",
                    "SERVER_ADDRESS", "PYTHONPATH", "PYTHONHOME"):
            self.assertNotIn(key, runtime)
        built = launcher.build_environment(env, Path("/fixture/jdk/bin/java"))
        self.assertNotIn("GEMINI_API_KEY", built)
        self.assertNotIn("AI_DEMO_TOKEN", built)
        self.assertNotIn("AI_REQUEST_HMAC_KEY", built)

    def test_app_configuration_has_no_provider_key_or_fixed_timestamp_or_uuid(self):
        config = launcher.client_configuration(self.info, 8080, "t" * 64)
        text = json.dumps(config)
        self.assertNotIn(self.fake_key, text)
        self.assertNotIn("GEMINI", text)
        self.assertTrue(config["presence"]["synthetic"])
        self.assertEqual(config["presence"]["measuredAtMode"], "current_utc_at_send")
        self.assertNotIn("measuredAt", config["presence"])
        self.assertNotIn("requestId", config)
        self.assertEqual(config["scope"], launcher.SCOPE)

    def test_story_is_idempotent_and_conflicting_row_is_not_overwritten(self):
        with launcher.private_state(self.root, self.info) as (state, _):
            database = state / "handoff.db"
            with closing(sqlite3.connect(database)) as conn, conn:
                conn.execute("CREATE TABLE stories(story_id TEXT PRIMARY KEY,site_id TEXT,seq INTEGER,title TEXT,script TEXT)")
            database.chmod(0o600)
            launcher.prepare_story(state, self.info, self.root);launcher.prepare_story(state, self.info, self.root)
            with closing(sqlite3.connect(database)) as conn, conn:
                self.assertEqual(conn.execute("SELECT COUNT(*) FROM stories").fetchone()[0], 1)
                conn.execute("UPDATE stories SET title='existing conflicting title'")
            with self.assertRaises(launcher.HandoffError):
                launcher.prepare_story(state, self.info, self.root)
            with closing(sqlite3.connect(database)) as conn, conn:
                self.assertEqual(conn.execute("SELECT title FROM stories").fetchone()[0], "existing conflicting title")

    def test_check_only_has_no_install_server_state_or_key_access(self):
        output, errors = io.StringIO(), io.StringIO()
        with patch.object(launcher, "ROOT", self.root), patch.object(launcher, "tools", return_value=Path("/java")), \
                patch.object(launcher, "validate_settings") as validate, patch.object(launcher, "credentials") as credential, \
                patch.object(launcher, "private_state") as state, patch.object(launcher, "install_and_build") as install, \
                patch.object(launcher.subprocess, "Popen") as process, redirect_stdout(output), redirect_stderr(errors):
            self.assertEqual(launcher.main(["--check-only"]), 0)
        validate.assert_called_once();credential.assert_not_called();state.assert_not_called();install.assert_not_called();process.assert_not_called()
        self.assertEqual(output.getvalue(), "")
        self.assertIn("model", errors.getvalue())
        self.assertFalse((self.root / "backend/data").exists())

    def test_offline_validation_only_imports_settings_and_strips_credentials(self):
        with patch.object(launcher.subprocess, "run", return_value=SimpleNamespace(returncode=0)) as run:
            launcher.validate_settings(self.root, self.info, self.files, {"GEMINI_API_KEY": self.fake_key})
        arguments = run.call_args.args[0]
        self.assertIn("-I", arguments)
        self.assertIn("load_settings", arguments[-2])
        self.assertNotIn("_planner", arguments[-2])
        self.assertNotIn("GEMINI_API_KEY", run.call_args.kwargs["env"])

    def test_opt_in_generation_config_and_secrets_reach_only_runtime(self):
        env={'GEMINI_API_KEY':self.fake_key,'OPENAI_API_KEY':'sk-'+'synthetic'*6,
             'RAG_GENERATION_PROVIDER':'openai','RAG_GENERATION_FALLBACK':'gemini'}
        launcher.credentials(env)
        runtime=launcher.runtime_environment(env,self.root,self.info,self.files,self.root/'state',
                                             't'*64,'h'*64,8080,self.root/'python')
        self.assertEqual(runtime['RAG_GENERATION_PROVIDER'],'openai')
        self.assertEqual(runtime['RAG_GENERATION_FALLBACK'],'gemini')
        self.assertEqual(runtime['OPENAI_API_KEY'],env['OPENAI_API_KEY'])
        built=launcher.build_environment(env,Path('/fixture/jdk/bin/java'))
        self.assertNotIn('OPENAI_API_KEY',built)
        with patch.object(launcher.subprocess,'run',return_value=SimpleNamespace(returncode=0)) as run:
            launcher.validate_settings(self.root,self.info,self.files,env)
        self.assertNotIn('OPENAI_API_KEY',run.call_args.kwargs['env'])

    def test_openai_credentials_cannot_be_missing_duplicated_or_inside_checkout(self):
        base={'GEMINI_API_KEY':self.fake_key,'RAG_GENERATION_PROVIDER':'openai'}
        for extra in ({},{'OPENAI_API_KEY':'invalid'},
                      {'OPENAI_API_KEY':'sk-'+'synthetic'*6,'OPENAI_API_KEY_FILE':'/unused'}):
            with self.assertRaises(launcher.HandoffError):launcher.credentials({**base,**extra})
        key=self.root/'private.env';key.write_text('fixture');key.chmod(0o600)
        with self.assertRaises(launcher.HandoffError):
            launcher.credentials({**base,'OPENAI_API_KEY_FILE':str(key)})

    def test_invalid_generation_flags_fail_before_launch(self):
        for extra in ({'RAG_GENERATION_PROVIDER':'other'}, {'RAG_GENERATION_FALLBACK':'yes'},
                      {'RAG_GENERATION_FALLBACK':'gemini'}, {'RAG_GENERATION_FALLBACK':'openai'}):
            with self.assertRaises(launcher.HandoffError):
                launcher.credentials({'GEMINI_API_KEY':self.fake_key,**extra})

    def test_shutdown_terminates_server_group(self):
        process = Mock(pid=12345)
        process.poll.return_value = None
        with patch.object(launcher.os, "killpg") as kill:
            launcher.stop_server(process)
        kill.assert_called_once_with(12345, launcher.signal.SIGTERM)
        process.wait.assert_called_once_with(timeout=10)

    def test_java_home_is_resolved_from_the_checked_jdk_and_wrong_major_is_rejected(self):
        home = Path(self.temp.name) / "jdk"
        (home / "bin").mkdir(parents=True)
        for name in ("java", "javac"):
            path = home / "bin" / name;path.write_text("fixture");path.chmod(0o700)
        env = {"JAVA_HOME": str(home), "PATH": "/fixture", "GEMINI_API_KEY": self.fake_key}
        result = SimpleNamespace(returncode=0, stdout="", stderr=f'    java.home = {home}\n    java.specification.version = 17\nopenjdk version "17.0.21"\n')
        with patch.object(launcher.shutil, "which", return_value="/fixture/curl"), \
                patch.object(launcher.subprocess, "run", return_value=result) as run:
            self.assertEqual(launcher.tools(env), home.resolve() / "bin/java")
            self.assertNotIn("GEMINI_API_KEY", run.call_args.kwargs["env"])
            result.stderr = f'    java.home = {home}\n    java.specification.version = 11\nopenjdk version "11.0.1"\n'
            with self.assertRaises(launcher.HandoffError):launcher.tools(env)

    def test_full_jdk_properties_do_not_confuse_vm_bitness_with_java_major(self):
        home = Path(self.temp.name) / "jdk-properties"
        (home / "bin").mkdir(parents=True)
        for name in ("java", "javac"):
            path = home / "bin" / name;path.write_text("fixture");path.chmod(0o700)
        properties = (f"Property settings:\n    java.home = {home}\n"
                      "    java.runtime.version = 17.0.21+9\n"
                      "    java.vm.name = OpenJDK 64-Bit Server VM\n"
                      "    java.vm.specification.version = 17\n"
                      "    java.specification.version = 17\n"
                      "    sun.arch.data.model = 64\n"
                      'openjdk version "17.0.21" 2026-10-20\n'
                      "OpenJDK 64-Bit Server VM Temurin-17.0.21+9\n")
        result = SimpleNamespace(returncode=0, stdout=properties, stderr="")
        with patch.object(launcher.shutil, "which", return_value="/fixture/curl"), \
                patch.object(launcher.subprocess, "run", return_value=result):
            self.assertEqual(launcher.tools({"JAVA_HOME": str(home), "PATH": "/fixture"}), home.resolve() / "bin/java")

    def test_missing_credentials_stop_startup_before_state_install_or_process(self):
        with patch.object(launcher, "ROOT", self.root), patch.dict(os.environ, {}, clear=True), \
                patch.object(launcher, "tools", return_value=Path("/java")), patch.object(launcher, "validate_settings"), \
                patch.object(launcher, "private_state") as state, patch.object(launcher, "install_and_build") as install, \
                patch.object(launcher.subprocess, "Popen") as process, redirect_stderr(io.StringIO()):
            self.assertEqual(launcher.main([]), 1)
        state.assert_not_called();install.assert_not_called();process.assert_not_called()

    def test_server_start_is_fixed_and_console_prints_only_private_config_path(self):
        process = Mock(pid=12345)
        process.wait.return_value = 0
        output, errors = io.StringIO(), io.StringIO()
        with patch.object(launcher, "ROOT", self.root), patch.dict(os.environ, {"GEMINI_API_KEY": self.fake_key, "OPENAI_API_KEY": OPENAI}, clear=True), \
                patch.object(launcher, "tools", return_value=Path("/fixture/jdk/bin/java")), \
                patch.object(launcher, "validate_settings"), patch.object(launcher, "install_and_build", return_value=(self.root / "python", self.root / "server.jar")), \
                patch.object(launcher, "wait_ready") as ready, patch.object(launcher, "prepare_story") as story, \
                patch.object(launcher.subprocess, "Popen", return_value=process) as start, \
                patch.object(launcher, "stop_server"), patch.object(launcher.signal, "signal"), \
                patch.object(launcher.socket, "socket") as sock, redirect_stdout(output), redirect_stderr(errors):
            sock.return_value.__enter__.return_value.getsockname.return_value = ("127.0.0.1", 8080)
            self.assertEqual(launcher.main([]), 0)
        state = self.root / "backend/data/handoff"
        config = state / "app-development.json"
        self.assertEqual(output.getvalue(), str(config) + "\n")
        self.assertEqual(errors.getvalue(), "")
        self.assertEqual(stat.S_IMODE(config.stat().st_mode), 0o600)
        value = json.loads(config.read_text())
        self.assertNotIn(value["auth"]["developmentToken"], output.getvalue())
        self.assertNotIn(self.fake_key, config.read_text())
        argv = start.call_args.args[0]
        self.assertIn("--server.address=127.0.0.1", argv)
        self.assertIn("--spring.profiles.active=local,ai-demo", argv)
        self.assertIn("--doggabi.ai.rag.context-supported=false", argv)
        self.assertTrue(any(x.startswith("--spring.datasource.url=jdbc:sqlite:" + str(state / "handoff.db")) for x in argv))
        self.assertNotIn(self.fake_key, " ".join(argv))
        self.assertEqual(start.call_args.kwargs["env"]["GEMINI_API_KEY"], self.fake_key)
        ready.assert_called_once();story.assert_called_once()

    def test_readiness_failure_never_publishes_config_and_stops_before_lock_release(self):
        process = Mock(pid=12345)
        output = io.StringIO()
        def stop(owned):
            if owned is not None:
                with self.assertRaises(launcher.HandoffError):
                    with launcher.private_state(self.root, self.info):pass
        with patch.object(launcher, "ROOT", self.root), patch.dict(os.environ, {"GEMINI_API_KEY": self.fake_key, "OPENAI_API_KEY": OPENAI}, clear=True), \
                patch.object(launcher, "tools", return_value=Path("/java")), patch.object(launcher, "validate_settings"), \
                patch.object(launcher, "install_and_build", return_value=(self.root / "python", self.root / "server.jar")), \
                patch.object(launcher, "wait_ready", side_effect=launcher.HandoffError("readiness failed")), \
                patch.object(launcher.subprocess, "Popen", return_value=process), patch.object(launcher, "stop_server", side_effect=stop), \
                patch.object(launcher.signal, "signal"), patch.object(launcher.socket, "socket") as sock, \
                redirect_stdout(output), redirect_stderr(io.StringIO()):
            sock.return_value.__enter__.return_value.getsockname.return_value = ("127.0.0.1", 8080)
            self.assertEqual(launcher.main([]), 1)
        self.assertEqual(output.getvalue(), "")
        self.assertFalse((self.root / "backend/data/handoff/app-development.json").exists())

    def test_existing_database_never_gets_a_replacement_hmac(self):
        with launcher.private_state(self.root, self.info) as (state, _):pass
        (state / "server-secrets.json").unlink()
        db = state / "handoff.db";db.write_bytes(b"existing");db.chmod(0o600)
        with self.assertRaises(launcher.HandoffError):
            with launcher.private_state(self.root, self.info):pass
        self.assertFalse((state / "server-secrets.json").exists())


if __name__ == "__main__":
    unittest.main()
