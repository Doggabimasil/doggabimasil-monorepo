from contextlib import closing
import copy
import hashlib
import sqlite3
import struct
import tempfile
import unittest
from pathlib import Path
from content_package import build


class PackageTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        self.db = Path(self.tmp.name)/'index.db'
        text = '검수된 합성 역사 자료예요.'
        digest = hashlib.sha256(text.encode()).hexdigest()
        self.corpus = {'version': 'synthetic-v1', 'documents': [{'document_id': 'doc', 'site_id': 'JEONGNEUNG',
            'text': text, 'text_sha256': digest}], 'sources': [{'source_id': 'src', 'title': '합성 자료',
            'publisher': '합성 기관', 'url': 'https://example.org/source'}]}
        self.catalog = {'documents': {'doc': {'site_id': 'JEONGNEUNG', 'body_sha256': digest,
            'anchors': [{'anchor_id': 'a', 'text': text, 'source_ids': ['src'], 'anchor_kind': 'summary'}]}}}
        self.catalog['source_checks']={'src':{'access':'opened','url':'https://example.org/source'}}
        self.mapping = {'JEONGNEUNG': 'explicit-story'}
        with closing(sqlite3.connect(self.db)) as c:
            c.executescript('CREATE TABLE experiment_settings(key TEXT,value TEXT);'
                'CREATE TABLE experiment_sources(source_id TEXT,title TEXT,publisher TEXT,url TEXT);'
                'CREATE TABLE experiment_chunk_documents(chunk_id TEXT,document_id TEXT);'
                'CREATE TABLE rag_chunks(chunk_id TEXT,site_id TEXT,content TEXT,reviewed_at TEXT,'
                'embedding BLOB,embed_model TEXT,embed_version TEXT);')
            c.execute('INSERT INTO experiment_settings VALUES(?,?)', ('index_version','synthetic-v1'))
            c.execute('INSERT INTO experiment_sources VALUES(?,?,?,?)', ('src','합성 자료','합성 기관','https://example.org/source'))
            c.execute('INSERT INTO experiment_chunk_documents VALUES(?,?)', ('chunk','doc'))
            c.execute('INSERT INTO rag_chunks VALUES(?,?,?,?,?,?,?)',
                ('chunk','JEONGNEUNG',text,'2026-11-03',struct.pack('<768f',*([.1]*768)),'test-model','v1'))
            c.commit()

    def run_build(self):
        return build(self.corpus,self.catalog,self.db,self.mapping)

    def test_preserves_ids_and_never_approves_or_modifies_index(self):
        before = self.db.read_bytes()
        manifest, report = self.run_build()
        self.assertFalse(manifest['approvedForProduction'])
        self.assertEqual(manifest['chunks']['chunk']['anchors']['a']['sourceIds'], ['src'])
        self.assertEqual(report['storyMap'], self.mapping)
        self.assertEqual(before, self.db.read_bytes())

    def test_rejects_digest_site_version_dimension_and_source_drift(self):
        for sql in ["UPDATE experiment_settings SET value='changed'",
                    "UPDATE rag_chunks SET site_id='UIREUNG'",
                    "UPDATE rag_chunks SET embedding=x'00'",
                    "UPDATE experiment_sources SET url='https://example.org/changed'"]:
            original = self.db.read_bytes()
            with closing(sqlite3.connect(self.db)) as c:c.execute(sql);c.commit()
            with self.assertRaises((ValueError,KeyError)):self.run_build()
            self.db.write_bytes(original)
        self.catalog['source_checks']['src']['access']='unreachable'
        with self.assertRaises(ValueError):self.run_build()
        self.catalog['source_checks']['src']['access']='opened'
        self.corpus['documents'][0]['text'] += '변경'
        with self.assertRaises(ValueError):self.run_build()

    def test_missing_mapping_duplicate_ids_and_unknown_anchor_source_fail(self):
        self.mapping['UIREUNG']='other'
        with self.assertRaises(ValueError):self.run_build()
        del self.mapping['UIREUNG']
        self.corpus['documents'].append(copy.deepcopy(self.corpus['documents'][0]))
        with self.assertRaises(ValueError):self.run_build()
        self.corpus['documents'].pop()
        self.catalog['documents']['doc']['anchors'][0]['source_ids']=['missing']
        with self.assertRaises(KeyError):self.run_build()
