import datetime as dt
import pathlib
import sqlite3
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
import report_review as review

NOW = dt.datetime(2026, 11, 10, tzinfo=dt.timezone.utc)


class ReportReviewTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = pathlib.Path(self.temp.name) / 'test.db'
        with closing(sqlite3.connect(self.path)) as conn, conn:
            for migration in sorted((pathlib.Path(__file__).parents[1] / 'src/main/resources/db/migration').glob('V*.sql'), key=lambda path: int(path.name.split('__', 1)[0][1:])):
                conn.executescript(migration.read_text())
            conn.execute("INSERT INTO users(uid,nickname,provider,terms_version,agreed_at) VALUES('owner','test','email','v1','2026-11-01T00:00:00Z')")
            for report_id, created, expiry in [(1,'2026-11-06T00:00:00Z','2027-02-04T00:00:00Z'),
                                               (2,'2026-11-09T00:00:00Z','2027-02-07T00:00:00Z'),
                                               (3,'2026-08-01T00:00:00Z','2026-10-30T00:00:00Z')]:
                conn.execute("INSERT INTO reports(report_id,uid,site_id,answer_text,sources_json,reason,created_at,purge_at) VALUES(?,'owner','JEONGNEUNG','private answer','[]','wrong_fact',?,?)", (report_id,created,expiry))

    def test_queue_due_boundary_and_minimal_evidence(self):
        rows = review.queue(self.path, NOW)
        self.assertEqual([1,2], [row['report_id'] for row in rows])
        self.assertEqual([1,0], [row['overdue'] for row in rows])
        self.assertNotIn('answer_text', rows[0])
        self.assertNotIn('uid', rows[0])
        self.assertEqual(1, review.queue(self.path, dt.datetime(2026,11,9,tzinfo=dt.timezone.utc))[0]['overdue'])
        self.assertEqual('private answer', review.inspect(self.path,1,NOW)['answer_text'])
        self.assertNotIn('uid', review.inspect(self.path,1,NOW))

    def test_lifecycle_preserves_expiry_and_requires_fresh_status(self):
        review.transition(self.path,1,'received','reviewing','minseop',now=NOW)
        with self.assertRaises(ValueError):
            review.transition(self.path,1,'received','reviewing','minseop',now=NOW)
        review.transition(self.path,1,'reviewing','resolved','minseop','content_fix_required',NOW,
                          finding='Reviewed chronology; date correction needed')
        row = review.inspect(self.path,1,NOW)
        self.assertEqual('resolved',row['status'])
        self.assertEqual(review.timestamp(NOW),row['handled_at'])
        self.assertEqual('2027-02-04T00:00:00Z',row['purge_at'])
        self.assertEqual(2,len(row['events']))
        self.assertEqual('Reviewed chronology; date correction needed', row['events'][-1]['finding'])
        self.assertEqual([2],[item['report_id'] for item in review.queue(self.path,NOW)])

    def test_reject_invalid_or_expired_without_writes(self):
        for args in [(1,'received','resolved','alias','no_action'),
                     (1,'received','reviewing','alias','no_action'),
                     (1,'received','reviewing','email@example.com',None),
                     (3,'received','reviewing','alias',None),
                     (99,'received','reviewing','alias',None)]:
            with self.assertRaises(ValueError):
                review.transition(self.path,*args,now=NOW)
        with closing(sqlite3.connect(self.path)) as conn, conn:
            self.assertEqual(0,conn.execute('SELECT count(*) FROM report_review_events').fetchone()[0])
        with self.assertRaises(ValueError):
            review.inspect(self.path,3,NOW)

    def test_record_failure_rolls_back_status(self):
        with closing(sqlite3.connect(self.path)) as conn, conn:
            conn.execute("CREATE TRIGGER reject_update BEFORE UPDATE ON reports BEGIN SELECT RAISE(ABORT,'fixture failure'); END")
        with self.assertRaises(sqlite3.Error):
            review.transition(self.path,1,'received','reviewing','alias',now=NOW)
        self.assertEqual('received',review.inspect(self.path,1,NOW)['status'])
        self.assertEqual([],review.inspect(self.path,1,NOW)['events'])

    def test_resolve_requires_bounded_finding_without_changing_status(self):
        review.transition(self.path,1,'received','reviewing','alias',now=NOW)
        for finding in (None, '', '  ', 'a' * 1001, 'line\nline', 'text\x00'):
            with self.subTest(finding=repr(finding)), self.assertRaises(ValueError):
                review.transition(self.path,1,'reviewing','resolved','alias','no_action',NOW,finding=finding)
        self.assertEqual('reviewing',review.inspect(self.path,1,NOW)['status'])
        self.assertEqual(1,len(review.inspect(self.path,1,NOW)['events']))

    def test_database_rejects_resolved_event_without_finding(self):
        with closing(sqlite3.connect(self.path)) as conn, conn:
            with self.assertRaises(sqlite3.IntegrityError):
                conn.execute("INSERT INTO report_review_events(report_id,from_status,to_status,reviewer,outcome,created_at) VALUES(1,'reviewing','resolved','alias','no_action',?)", (review.timestamp(NOW),))

    def test_concurrent_start_only_records_once(self):
        def start():
            try:
                review.transition(self.path,1,'received','reviewing','alias',now=NOW)
                return True
            except ValueError:
                return False
        with ThreadPoolExecutor(max_workers=2) as pool:
            self.assertEqual(1,sum(pool.map(lambda _: start(),range(2))))
        self.assertEqual(1,len(review.inspect(self.path,1,NOW)['events']))

    def test_purge_and_account_delete_cascade_processing_records(self):
        for report_id in (1,2):
            review.transition(self.path,report_id,'received','reviewing','alias',now=NOW)
        with closing(sqlite3.connect(self.path)) as conn, conn:
            conn.execute('PRAGMA foreign_keys=ON')
            conn.execute('DELETE FROM reports WHERE report_id=1')
            self.assertEqual(1,conn.execute('SELECT count(*) FROM report_review_events').fetchone()[0])
            conn.execute("DELETE FROM users WHERE uid='owner'")
            self.assertEqual(0,conn.execute('SELECT count(*) FROM report_review_events').fetchone()[0])

    def test_missing_database_never_created(self):
        path = pathlib.Path(self.temp.name) / 'typo.db'
        with self.assertRaises(sqlite3.Error):
            review.transition(path,1,'received','reviewing','alias',now=NOW)
        self.assertFalse(path.exists())


if __name__ == '__main__':
    unittest.main()
