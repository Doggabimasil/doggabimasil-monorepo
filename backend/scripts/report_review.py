"""Local operator review queue. Uses OS access to the live SQLite DB; exposes no HTTP endpoint."""
import argparse
from contextlib import closing
import datetime as dt
import json
import pathlib
import re
import sqlite3

OUTCOMES = ('content_fix_required', 'source_fix_required', 'safety_fix_required', 'no_action')


def timestamp(now):
    if now.tzinfo is None:
        raise ValueError('Timezone required')
    return now.astimezone(dt.timezone.utc).isoformat().replace('+00:00', 'Z')


def connect(path, writable=False):
    # mode=rw avoids accidentally creating an empty DB after a path typo.
    conn = sqlite3.connect(pathlib.Path(path).resolve().as_uri() + ('?mode=rw' if writable else '?mode=ro'), uri=True, timeout=5)
    conn.row_factory = sqlite3.Row
    conn.execute('PRAGMA foreign_keys=ON')
    return conn


def queue(path, now=None):
    now = now or dt.datetime.now(dt.timezone.utc)
    with closing(connect(path)) as conn:
        # Queue contains metadata only. Evidence is inspected explicitly for one report.
        rows = conn.execute("""SELECT report_id,site_id,reason,status,created_at,purge_at,
            strftime('%Y-%m-%dT%H:%M:%SZ',created_at,'+3 days') AS review_due_at,
            julianday(created_at,'+3 days')<=julianday(?) AS overdue
            FROM reports WHERE status!='resolved' AND julianday(purge_at)>julianday(?)
            ORDER BY julianday(created_at),report_id""", (timestamp(now), timestamp(now)))
        return [dict(row) for row in rows]


def inspect(path, report_id, now=None):
    now = now or dt.datetime.now(dt.timezone.utc)
    with closing(connect(path)) as conn:
        row = conn.execute("""SELECT report_id,site_id,story_id,answer_text,sources_json,reason,detail,
            status,created_at,handled_at,purge_at FROM reports
            WHERE report_id=? AND julianday(purge_at)>julianday(?)""", (report_id, timestamp(now))).fetchone()
        if row is None:
            raise ValueError('Report missing or expired')
        result = dict(row)
        result['events'] = [dict(event) for event in conn.execute(
            'SELECT from_status,to_status,reviewer,outcome,finding,created_at FROM report_review_events WHERE report_id=? ORDER BY event_id', (report_id,))]
        return result


def transition(path, report_id, expected_status, status, reviewer, outcome=None, now=None, *, finding=None):
    now = now or dt.datetime.now(dt.timezone.utc)
    if not re.fullmatch(r'[a-zA-Z0-9_-]{1,64}', reviewer):
        raise ValueError('Use a reviewer alias (letters, digits, underscore, hyphen)')
    if (expected_status, status) not in {('received', 'reviewing'), ('reviewing', 'resolved')}:
        raise ValueError('Allowed transitions: received -> reviewing -> resolved')
    if (status == 'resolved' and outcome not in OUTCOMES) or (status == 'reviewing' and outcome is not None):
        raise ValueError('Resolution requires a supported outcome; start takes no outcome')
    if status == 'resolved':
        if (not isinstance(finding, str) or not 1 <= len(finding.strip()) <= 1000
                or any(ord(char) < 32 or ord(char) == 127 for char in finding)):
            raise ValueError('Resolution requires a single-line finding of 1..1000 characters')
        finding = finding.strip()
    elif finding is not None:
        raise ValueError('Start takes no finding')
    with closing(connect(path, writable=True)) as conn:
        try:
            # Serialize against API inserts, purge and account-deletion writes.
            conn.execute('BEGIN IMMEDIATE')
            row = conn.execute('SELECT status,purge_at FROM reports WHERE report_id=?', (report_id,)).fetchone()
            if row is None or dt.datetime.fromisoformat(row['purge_at'].replace('Z', '+00:00')) <= now:
                raise ValueError('Report missing or expired')
            if row['status'] != expected_status:
                raise ValueError('Status changed; inspect before retrying')
            conn.execute('INSERT INTO report_review_events(report_id,from_status,to_status,reviewer,outcome,finding,created_at) VALUES(?,?,?,?,?,?,?)',
                         (report_id, expected_status, status, reviewer, outcome, finding, timestamp(now)))
            conn.execute('UPDATE reports SET status=?,handled_at=? WHERE report_id=?',
                         (status, timestamp(now) if status == 'resolved' else None, report_id))
            conn.commit()
        except BaseException:
            conn.rollback()
            raise
    return {'report_id': report_id, 'status': status}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--db', required=True)
    commands = parser.add_subparsers(dest='command', required=True)
    commands.add_parser('queue')
    detail = commands.add_parser('inspect')
    detail.add_argument('report_id', type=int)
    for name in ('start', 'resolve'):
        command = commands.add_parser(name)
        command.add_argument('report_id', type=int)
        command.add_argument('--reviewer', required=True, help='Operator alias; never an email or UID')
        if name == 'resolve':
            command.add_argument('--outcome', choices=OUTCOMES, required=True)
            command.add_argument('--finding', required=True, help='What was verified; no personal data or copied answer/source snapshots')
    args = parser.parse_args()
    try:
        if args.command == 'queue':
            result = queue(args.db)
        elif args.command == 'inspect':
            result = inspect(args.db, args.report_id)
        else:
            result = transition(args.db, args.report_id, 'received' if args.command == 'start' else 'reviewing',
                                'reviewing' if args.command == 'start' else 'resolved', args.reviewer, getattr(args, 'outcome', None),
                                finding=getattr(args, 'finding', None))
        print(json.dumps(result, ensure_ascii=False))
    except (ValueError, sqlite3.Error) as error:
        parser.exit(1, f'Review failed: {error}\n')


if __name__ == '__main__':
    main()
