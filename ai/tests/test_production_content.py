"""Production approval and index scope must agree without a development override."""
from contextlib import closing
import copy
import json
import os
from pathlib import Path
import shutil
import sqlite3
import tempfile
import unittest
from unittest.mock import patch

from doggabi_rag import _index
from doggabi_rag.settings import load_settings


class ProductionContentTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name) / 'content'
        # Approval changes apply only to the temporary test copy.
        source = Path(__file__).resolve().parents[1] / 'content' / 'jeongneung'
        shutil.copytree(source, self.root)
        self.info = self.read('content-info.json')
        self.corpus = self.read('corpus.json')
        self.catalog = self.read('catalog.json')
        self.manifest = self.read('manifest.json')
        self.corpus['scope'] = 'production'
        self.corpus['provenance']['production_approved'] = True
        for document in self.corpus['documents']:
            document['production_index_ready'] = True
        self.catalog.update(execution_scope='production', production_approved=True,
                            legal_clearance=True, index_into_rag=True)
        for review in self.catalog['documents'].values():
            review['production_approved'] = True
        self.manifest['approvedForProduction'] = True
        self.save()
        with closing(sqlite3.connect(self.root / 'index.sqlite3')) as db, db:
            db.execute("UPDATE experiment_settings SET value='production' WHERE key='execution_scope'")
            db.execute('UPDATE experiment_documents SET production_index_ready=1')
        self.environment = {
            'RAG_CONTENT_VERSION': self.info['contentVersion'], 'RAG_SITE_ID': 'JEONGNEUNG',
            'RAG_STORY_ID': 'JEONGNEUNG-01',
            **{'RAG_' + kind.upper() + '_PATH': str(self.root / filename)
               for kind, filename in self.info['files'].items()},
        }

    def read(self, name):
        return json.loads((self.root / name).read_text())

    def save(self):
        for name, data in [('corpus.json', self.corpus), ('catalog.json', self.catalog),
                           ('manifest.json', self.manifest)]:
            (self.root / name).write_text(json.dumps(data, ensure_ascii=False))

    def test_approved_package_is_retrievable_with_default_override_disabled(self):
        before = (self.root / 'index.sqlite3').read_bytes()
        with closing(sqlite3.connect(self.root / 'index.sqlite3')) as db:
            vector = db.execute('SELECT embedding FROM rag_chunks ORDER BY chunk_id LIMIT 1').fetchone()[0]
        with patch.dict(os.environ, self.environment, clear=True):
            self.assertFalse(load_settings().allow_unapproved_content)
            self.assertEqual(_index.eligible_chunk_count(self.root / 'index.sqlite3', 'JEONGNEUNG'), 37)
            matches = _index.search_database(self.root / 'index.sqlite3', 'JEONGNEUNG', vector)
            self.assertEqual(len(matches), 4)
            self.assertTrue(all(row['production_index_ready'] and row['sources'] for row in matches))
        self.assertEqual((self.root / 'index.sqlite3').read_bytes(), before)

    def test_missing_approval_rejects_production_even_with_internal_override(self):
        original = copy.deepcopy((self.corpus, self.catalog, self.manifest))
        for override in ('false', 'true'):
            for field in ('manifest', 'catalog', 'rights', 'indexing', 'provenance', 'document', 'review'):
                with self.subTest(override=override, missing=field):
                    self.corpus, self.catalog, self.manifest = copy.deepcopy(original)
                    if field == 'manifest': self.manifest['approvedForProduction'] = False
                    elif field == 'catalog': self.catalog['production_approved'] = False
                    elif field == 'rights': self.catalog['legal_clearance'] = False
                    elif field == 'indexing': self.catalog['index_into_rag'] = False
                    elif field == 'provenance': self.corpus['provenance']['production_approved'] = False
                    elif field == 'document': self.corpus['documents'][0]['production_index_ready'] = False
                    else: next(iter(self.catalog['documents'].values()))['production_approved'] = False
                    self.save()
                    with patch.dict(os.environ, {**self.environment, 'RAG_ALLOW_UNAPPROVED_CONTENT': override}, clear=True):
                        with self.assertRaises(ValueError): load_settings()

    def test_scope_drift_and_unknown_scope_reject_before_retrieval(self):
        for scope in ('local_experiment_only', 'unknown'):
            with self.subTest(index_scope=scope):
                with closing(sqlite3.connect(self.root / 'index.sqlite3')) as db, db:
                    db.execute("UPDATE experiment_settings SET value=? WHERE key='execution_scope'", (scope,))
                with patch.dict(os.environ, self.environment, clear=True), self.assertRaises(ValueError):
                    _index.eligible_chunk_count(self.root / 'index.sqlite3', 'JEONGNEUNG')
        self.catalog['execution_scope'] = 'local_experiment_only'
        self.save()
        with patch.dict(os.environ, self.environment, clear=True), self.assertRaises(ValueError):
            load_settings()

    def test_production_index_must_preserve_document_approval_and_body(self):
        index = self.root / 'index.sqlite3'
        original = index.read_bytes()
        for update in ('UPDATE experiment_documents SET production_index_ready=0',
                       "UPDATE rag_chunks SET content='tampered'"):
            with self.subTest(drift=update):
                with closing(sqlite3.connect(index)) as db, db:
                    db.execute(update)
                try:
                    with patch.dict(os.environ, self.environment, clear=True), self.assertRaises(ValueError):
                        _index.eligible_chunk_count(index, 'JEONGNEUNG')
                finally:
                    index.write_bytes(original)


if __name__ == '__main__':
    unittest.main()
