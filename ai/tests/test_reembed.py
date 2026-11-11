"""Rebuild failures cannot publish partial vectors or alter reviewed source text."""
import json
from pathlib import Path
import shutil
import sqlite3
import tempfile
import unittest
from unittest.mock import patch
from doggabi_rag import reembed


class ReembedTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.folder = Path(self.temp.name) / 'content'
        shutil.copytree(Path(__file__).resolve().parents[1] / 'content/jeongneung', self.folder)
        self.before = {p.name: p.read_bytes() for p in self.folder.iterdir() if p.is_file()}

    def rebuild(self, status=200, data=None):
        if data is None:
            data = {'model': reembed._openai.EMBED_MODEL,
                    'data': [{'index': i, 'embedding': [0.2] * 768} for i in range(37)]}
        with patch.object(reembed.provider, '_load_credential', return_value='private'), \
             patch.object(reembed._openai, 'exchange', return_value=(status, json.dumps(data).encode(), False)):
            return reembed.rebuild(self.folder)

    def test_success_preserves_source_identity_and_approval_and_updates_hash(self):
        result = self.rebuild()
        self.assertEqual(result['documents'], 37)
        info = json.loads((self.folder/'content-info.json').read_text())
        self.assertEqual(info['runtime']['embeddingModel'], 'text-embedding-3-small')
        self.assertFalse(info['approvedForProduction'])
        for name in ('corpus.json', 'catalog.json', 'manifest.json'):
            self.assertEqual((self.folder/name).read_bytes(), self.before[name])
        self.assertEqual(reembed.hashlib.sha256((self.folder/'index.sqlite3').read_bytes()).hexdigest(), info['sha256']['index.sqlite3'])
        with sqlite3.connect(self.folder/'index.sqlite3') as db:
            self.assertEqual(db.execute('SELECT DISTINCT embed_model FROM rag_chunks').fetchall(), [('text-embedding-3-small',)])

    def test_provider_and_malformed_batch_failures_preserve_package(self):
        for status, data in ((429, {}), (200, {'model': 'wrong', 'data': []}),
                             (200, {'model': reembed._openai.EMBED_MODEL,
                                    'data': [{'index': 0, 'embedding': [0.2]*768}]*37})):
            with self.assertRaises((ValueError, RuntimeError)):
                self.rebuild(status, data)
            for name, value in self.before.items():
                self.assertEqual((self.folder/name).read_bytes(), value)

    def test_tampered_source_rejected_before_any_provider_call(self):
        (self.folder/'corpus.json').write_text('{}')
        with patch.object(reembed._openai, 'exchange') as call, self.assertRaises(ValueError):
            reembed.rebuild(self.folder)
        call.assert_not_called()
