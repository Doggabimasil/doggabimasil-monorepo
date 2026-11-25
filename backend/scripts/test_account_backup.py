from contextlib import closing
import datetime as dt
import pathlib
import sqlite3
import tempfile
import unittest
from account_backup import backup, snapshot

class BackupTest(unittest.TestCase):
    def test_failed_restore_does_not_publish_target(self):
        with tempfile.TemporaryDirectory() as temp:
            root = pathlib.Path(temp)
            source, target = root / 'source.db', root / 'restored.db'
            with closing(sqlite3.connect(source)) as db, db:
                db.execute('CREATE TABLE marker(value TEXT)')
                db.execute("INSERT INTO marker VALUES ('original')")
            # Missing deletion ledger fails after SQLite has copied the source.
            with self.assertRaises(sqlite3.OperationalError):
                snapshot(source, target)
            self.assertFalse(target.exists())
            self.assertEqual(sorted(p.name for p in root.iterdir()), ['source.db'])
            with closing(sqlite3.connect(source)) as db:
                self.assertEqual(db.execute('SELECT value FROM marker').fetchone()[0], 'original')

    def test_backup_restore_replays_requests_and_expires_old_copies(self):
        self.check_backup_restore(drop_legacy_visits=False)

    def test_backup_restore_without_legacy_visits_table(self):
        self.check_backup_restore(drop_legacy_visits=True)

    def check_backup_restore(self, drop_legacy_visits):
        build = pathlib.Path(__file__).parents[1] / "build"
        build.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=build) as temp:
            root = pathlib.Path(temp)
            source = root / "live.db"
            with closing(sqlite3.connect(source)) as db, db:
                migrations = pathlib.Path(__file__).parents[1] / "src/main/resources/db/migration"
                # Apply the fixtures in Flyway version order (V2 before V10).
                for migration in sorted(migrations.glob("V*.sql"), key=lambda path: int(path.name.split("__", 1)[0][1:])):
                    db.executescript(migration.read_text(encoding="utf-8"))
                if drop_legacy_visits:
                    db.execute("DROP TABLE IF EXISTS visits")
                db.execute("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at) VALUES ('a','A','email','v1','now'),('b','B','email','v1','now')")
            now = dt.datetime(2026,11,6,tzinfo=dt.timezone.utc)
            old = backup(source, root / "backups", now)
            with closing(sqlite3.connect(source)) as db, db:
                db.execute("INSERT INTO account_deletions(uid,requested_at,active_deadline,backup_deadline) VALUES ('a','now','7days','30days')")
                db.execute("UPDATE account_deletions SET completed_at='done' WHERE uid='a'")
            target = root / "restored.db"
            snapshot(old, target, source)
            with closing(sqlite3.connect(target)) as db:
                self.assertEqual(db.execute("SELECT uid FROM users").fetchall(), [('b',)])
                self.assertEqual(db.execute("SELECT count(*) FROM sites").fetchone()[0], 3)
            fresh = backup(source,root / "backups",now + dt.timedelta(days=7))
            self.assertFalse(old.exists())
            with closing(sqlite3.connect(fresh)) as db:
                self.assertEqual(db.execute("SELECT uid FROM users").fetchall(), [('b',)])
            with self.assertRaises(ValueError):
                snapshot(source, target)

if __name__ == '__main__':
    unittest.main()

