"""Packaged collection identity and read-only integrity; no credentials or model calls."""
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import shutil
import sqlite3
import tempfile
import unittest
from unittest.mock import patch

from doggabi_rag.settings import load_settings
from doggabi_rag import _index


class CollectionContentIdentityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.content = Path(__file__).resolve().parents[1] / 'content' / 'jeongneung'
        cls.info = json.loads((cls.content / 'content-info.json').read_text())

    def environment(self):
        info, root = self.info, self.content
        return {'RAG_INDEX_PATH': str(root/'index.sqlite3'), 'RAG_CORPUS_PATH': str(root/'corpus.json'),
                'RAG_CATALOG_PATH': str(root/'catalog.json'), 'RAG_MANIFEST_PATH': str(root/'manifest.json'),
                'RAG_CONTENT_VERSION': info['contentVersion'], 'RAG_SITE_ID': info['siteId'],
                'RAG_STORY_ID': info['storyId'], 'RAG_ALLOW_UNAPPROVED_CONTENT': 'true'}

    def test_all_packaged_artifact_hashes_and_collection_identity_agree(self):
        self.assertEqual(self.info['storyId'], 'JEONGNEUNG-01')
        for name, digest in self.info['sha256'].items():
            value=(self.content/name).read_bytes()
            self.assertEqual(hashlib.sha256(value).hexdigest(), digest, name)
            self.assertEqual(len(value), self.info['bytes'][name], name)
        with patch.dict(os.environ, self.environment(), clear=True):
            settings=load_settings()
            self.assertEqual(settings.story_id, self.info['storyId'])
        with closing(sqlite3.connect(self.content/'index.sqlite3')) as db:
            self.assertEqual(db.execute('PRAGMA integrity_check').fetchone()[0], 'ok')
            self.assertEqual(db.execute('PRAGMA foreign_key_check').fetchall(), [])
            for table in ('users','visits','collection','chat_summaries','reports'):
                self.assertEqual(db.execute('SELECT COUNT(*) FROM '+table).fetchone()[0],0)

    def test_unchanged_reviewed_vectors_are_retrievable_with_new_version(self):
        with closing(sqlite3.connect(self.content/'index.sqlite3')) as db:
            vector=db.execute('SELECT embedding FROM rag_chunks ORDER BY chunk_id LIMIT 1').fetchone()[0]
        with patch.dict(os.environ, self.environment(), clear=True):
            self.assertEqual(_index.eligible_chunk_count(self.content/'index.sqlite3','JEONGNEUNG'),37)
            matches=_index.search_database(self.content/'index.sqlite3','JEONGNEUNG',vector)
            self.assertEqual(len(matches),4)
            self.assertTrue(all(m['site_id']=='JEONGNEUNG' and m['sources'] for m in matches))

    def test_wrong_story_or_index_version_fails_closed_without_network(self):
        env=self.environment();env['RAG_STORY_ID']='integration-jeongneung-01'
        with patch.dict(os.environ,env,clear=True),self.assertRaises(ValueError):load_settings()
        with tempfile.TemporaryDirectory() as directory:
            index=Path(directory)/'index.sqlite3';shutil.copyfile(self.content/'index.sqlite3',index)
            with closing(sqlite3.connect(index)) as db:
                db.execute("UPDATE experiment_settings SET value='stale-version' WHERE key='index_version'");db.commit()
            env=self.environment();env['RAG_INDEX_PATH']=str(index)
            with patch.dict(os.environ,env,clear=True),self.assertRaises(ValueError):
                _index.eligible_chunk_count(index,'JEONGNEUNG')

    def test_canonical_story_identity_does_not_grant_publication_or_rights(self):
        self.assertIs(self.info['approvedForProduction'],False)
        self.assertIs(self.info['rights']['clearedForProduction'],False)
        env=self.environment();env['RAG_ALLOW_UNAPPROVED_CONTENT']='false'
        with patch.dict(os.environ,env,clear=True),self.assertRaises(ValueError):load_settings()

if __name__=='__main__':unittest.main()
