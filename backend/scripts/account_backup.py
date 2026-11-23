"""SQLite online backup and isolated restore with deletion replay. Never operates on a running restore target."""
from contextlib import closing
import argparse
import datetime as dt
import os
import pathlib
import sqlite3
import tempfile

PERSONAL_TABLES = ("reports", "chat_summaries", "collection", "users")


def connect_readonly(path):
    return sqlite3.connect(pathlib.Path(path).resolve().as_uri() + "?mode=ro", uri=True)


def snapshot(source, target, ledger=None):
    target = pathlib.Path(target).absolute()
    if os.path.lexists(target):
        raise ValueError("Target must be a new isolated path")
    target.parent.mkdir(parents=True, exist_ok=True)
    # Same filesystem: publish only a closed, fully verified copy. link() also
    # refuses to overwrite a target created while verification was running.
    with tempfile.TemporaryDirectory(prefix=".account-backup-", dir=target.parent) as staging:
        candidate = pathlib.Path(staging) / "verified.db"
        _snapshot(source, candidate, ledger)
        candidate.chmod(0o600)
        os.link(candidate, target)


def _snapshot(source, target, ledger=None):
    target = pathlib.Path(target).resolve()
    if target.exists():
        raise ValueError("Target must be a new isolated path")
    target.parent.mkdir(parents=True, exist_ok=True)
    with closing(connect_readonly(source)) as src, closing(sqlite3.connect(target)) as out:
        src.backup(out)
        with closing(connect_readonly(ledger or source)) as current:
            deletions = current.execute("SELECT uid, requested_at, active_deadline, backup_deadline, completed_at, attempts FROM account_deletions").fetchall()
        out.execute("PRAGMA foreign_keys=ON")
        # Backups created before V14 can still contain identifiable visits.
        has_legacy_visits = out.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='visits'"
        ).fetchone() is not None
        has_signup_challenges = out.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='signup_email_challenges'"
        ).fetchone() is not None
        with out:
            for job in deletions:
                if job[4] is None:
                    continue  # Grace-period records must remain recoverable.
                uid = job[0]
                if has_legacy_visits:
                    out.execute("DELETE FROM visits WHERE uid=?", (uid,))
                if has_signup_challenges:
                    out.execute("DELETE FROM signup_email_challenges WHERE claimed_uid=?", (uid,))
                for table in PERSONAL_TABLES:
                    out.execute(f"DELETE FROM {table} WHERE uid=?", (uid,))
            # Request ledger is operational state; backups must not prolong its UID retention.
            out.execute("DELETE FROM account_deletions")
            if ledger:
                out.execute("UPDATE users SET status='active', deletion_requested_at=NULL WHERE status='deletion_pending'")
                out.executemany(
                    "UPDATE users SET status='deletion_pending', deletion_requested_at=? WHERE uid=?",
                    ((job[1], job[0]) for job in deletions if job[4] is None),
                )
                out.executemany("INSERT INTO account_deletions(uid,requested_at,active_deadline,backup_deadline,completed_at,attempts) VALUES (?,?,?,?,?,?)", deletions)
        if out.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise RuntimeError("Backup integrity check failed")
        if out.execute("PRAGMA foreign_key_check").fetchone():
            raise RuntimeError("Backup foreign-key check failed")
        out.execute("VACUUM")


def backup(source, directory, now=None):
    now = now or dt.datetime.now(dt.timezone.utc)
    directory = pathlib.Path(directory).resolve()
    directory.mkdir(parents=True, exist_ok=True)
    target = directory / ("doggabi-" + now.strftime("%Y%m%dT%H%M%S%fZ") + ".db")
    snapshot(source, target)
    for path in directory.glob("doggabi-*.db"):
        if path.is_symlink() or path.resolve().parent != directory:
            continue
        try:
            stamp = dt.datetime.strptime(path.stem[8:], "%Y%m%dT%H%M%S%fZ").replace(tzinfo=dt.timezone.utc)
        except ValueError:
            continue
        if now - stamp >= dt.timedelta(days=7):
            path.unlink()
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    create = commands.add_parser("backup")
    create.add_argument("--source", required=True)
    create.add_argument("--directory", required=True)
    restore = commands.add_parser("restore")
    restore.add_argument("--source", required=True)
    restore.add_argument("--target", required=True)
    restore.add_argument("--ledger", required=True, help="Current live DB with all accepted deletion requests")
    args = parser.parse_args()
    if args.command == "backup":
        backup(args.source, args.directory)
    else:
        snapshot(args.source, args.target, args.ledger)


if __name__ == "__main__":
    main()

