"""Re-embed a reviewed package without changing evidence, identity or approvals.

Run: python -m doggabi_rag.reembed /absolute/package/directory
Requires an external OPENAI_API_KEY_FILE (or injected OPENAI_API_KEY).
"""
from contextlib import closing
import hashlib
import json
from pathlib import Path
import shutil
import sqlite3
import tempfile
import time

from . import _openai, provider
from ._index import pack_vector


def rebuild(directory):
    directory = Path(directory).resolve()
    info_path = directory / 'content-info.json'
    info = json.loads(info_path.read_text())
    for name, expected in info['sha256'].items():
        if hashlib.sha256((directory / name).read_bytes()).hexdigest() != expected:
            raise ValueError('Package hash mismatch before re-embedding')
    corpus = json.loads((directory / info['files']['corpus']).read_text())
    documents = {d['document_id']: d for d in corpus['documents']}
    index = directory / info['files']['index']
    if any(Path(str(index) + suffix).exists() for suffix in ('-wal', '-shm')):
        raise ValueError('Close SQLite readers before rebuilding')
    with closing(sqlite3.connect(index.as_uri() + '?mode=ro', uri=True)) as db:
        rows = db.execute('SELECT c.chunk_id,c.content,m.document_id FROM rag_chunks c '
                          'JOIN experiment_chunk_documents m USING(chunk_id) ORDER BY c.chunk_id').fetchall()
    inputs = []
    for _, text, identity in rows:
        doc = documents[identity]
        if text != doc['text']:
            raise ValueError('Chunk/corpus mismatch')
        inputs.append('title: ' + doc['embedding_title'] + ' | text: ' + text)
    body = json.dumps({'model': _openai.EMBED_MODEL, 'dimensions': 768,
                       'encoding_format': 'float', 'input': inputs}, ensure_ascii=False).encode()
    if not inputs or len(body) > provider.MAX_PAYLOAD_BYTES:
        raise ValueError('Embedding batch exceeds bounds')
    key = provider._load_credential('OPENAI_API_KEY', r'sk-[A-Za-z0-9_-]{30,4000}')
    try:
        status, raw, _ = _openai.exchange(body, key, time.monotonic() + 15, provider._connect,
                                         endpoint='/v1/embeddings')
    finally:
        _openai.reset()
    if status != 200:
        raise RuntimeError('Embedding batch failed with HTTP ' + str(status))
    data = json.loads(raw)
    embeddings = data.get('data', [])
    if data.get('model') != _openai.EMBED_MODEL or len(embeddings) != len(rows):
        raise ValueError('Embedding batch shape/model mismatch')
    by_index = {row['index']: pack_vector(row['embedding']) for row in embeddings}
    if set(by_index) != set(range(len(rows))):
        raise ValueError('Embedding indexes mismatch')
    with tempfile.TemporaryDirectory(prefix='.reembed-', dir=directory) as temporary:
        target = Path(temporary) / index.name
        shutil.copyfile(index, target)
        with closing(sqlite3.connect(target)) as db, db:
            db.executemany('UPDATE rag_chunks SET embedding=?,embed_model=? WHERE chunk_id=?',
                           [(by_index[i], _openai.EMBED_MODEL, row[0]) for i, row in enumerate(rows)])
            db.execute("UPDATE experiment_settings SET value=? WHERE key='embedding_model'", (_openai.EMBED_MODEL,))
            if db.execute('PRAGMA integrity_check').fetchone()[0] != 'ok' or db.execute('PRAGMA foreign_key_check').fetchall():
                raise ValueError('Rebuilt index failed integrity check')
        # All API and database validation finishes before replacing the package.
        target.replace(index)
    info['runtime']['embeddingModel'] = _openai.EMBED_MODEL
    info['sha256'][index.name] = hashlib.sha256(index.read_bytes()).hexdigest()
    info['bytes'][index.name] = index.stat().st_size
    info['derivation']['preserved'] = [s for s in info['derivation']['preserved'] if s != 'all vector bytes']
    change = 'OpenAI 768-dimensional document vectors and embedding model'
    if change not in info['derivation']['changed']:
        info['derivation']['changed'].append(change)
    info['verification']['sourceSemanticRecordsAndVectorsUnchanged'] = False
    info['verification']['documentVectorsRebuilt'] = len(rows)
    info['verification']['liveModelCalls'] = 1
    info['verification']['credentialsAccessed'] = True
    staged = info_path.with_suffix('.json.tmp')
    staged.write_text(json.dumps(info, ensure_ascii=False, indent=2) + '\n')
    staged.replace(info_path)
    return {'documents': len(rows), 'model': _openai.EMBED_MODEL, 'dimensions': 768,
            'totalTokens': data.get('usage', {}).get('total_tokens')}


if __name__ == '__main__':
    import sys
    print(json.dumps(rebuild(sys.argv[1]), ensure_ascii=False))
