#!/usr/bin/env python3
"""Build an unapproved API manifest from a normalized corpus, evidence catalog and read-only index."""
from contextlib import closing
import argparse
import hashlib
import json
from pathlib import Path
import sqlite3
import struct
from urllib.parse import urlparse
import math

SITES = {'JEONGNEUNG', 'UIREUNG', 'SIMWOOJANG'}


def unique(items, key):
    result = {}
    for item in items:
        identity = item[key]
        if not isinstance(identity, str) or not identity or identity in result:
            raise ValueError('Missing or duplicate ID')
        result[identity] = item
    return result


def build(corpus, catalog, database, story_map):
    """Read only. Approval is deliberately never inferred from experimental review flags."""
    documents = unique(corpus['documents'], 'document_id')
    sources = unique(corpus['sources'], 'source_id')
    if not documents or not story_map or not set(story_map) <= SITES:
        raise ValueError('Unsupported or empty site mapping')
    if any(not isinstance(v, str) or not v.strip() for v in story_map.values()):
        raise ValueError('Each selected site requires an explicit story ID')
    if len(set(story_map.values())) != len(story_map):
        raise ValueError('Story IDs must be unique across sites')
    version = corpus['version']
    if not isinstance(version, str) or not version:
        raise ValueError('Missing content version')
    selected = {k: d for k, d in documents.items() if d['site_id'] in story_map}
    if set(story_map) != {d['site_id'] for d in selected.values()}:
        raise ValueError('Mapped site has no corpus documents')
    path = Path(database).resolve()
    if not path.is_file():
        raise ValueError('Index file does not exist')
    manifest = {'version': version, 'approvedForProduction': False,
                'stories': {v: k for k, v in story_map.items()}, 'sources': {}, 'chunks': {}}
    used_documents, models, embed_versions = set(), set(), set()
    with closing(sqlite3.connect(path.as_uri() + '?mode=ro', uri=True)) as conn:
        conn.row_factory = sqlite3.Row
        settings = dict(conn.execute('SELECT key,value FROM experiment_settings').fetchall())
        if settings.get('index_version') != version:
            raise ValueError('Index/corpus version mismatch')
        index_sources = {r['source_id']: dict(r) for r in conn.execute('SELECT * FROM experiment_sources')}
        rows = conn.execute('SELECT c.*,m.document_id FROM rag_chunks c '
                            'JOIN experiment_chunk_documents m USING(chunk_id)').fetchall()
        total_chunks = conn.execute('SELECT count(*) FROM rag_chunks').fetchone()[0]
        if len(rows) != total_chunks:
            raise ValueError('Index has unmapped chunks')
        for row in rows:
            identity = row['document_id']
            if identity not in documents:
                raise ValueError('Unknown index document')
            if identity not in selected:
                continue
            document = selected[identity]
            reviewed = catalog['documents'][identity]
            digest = hashlib.sha256(document['text'].encode()).hexdigest()
            if digest != document['text_sha256'] or digest != reviewed['body_sha256']:
                raise ValueError('Document/catalog digest mismatch')
            if reviewed['site_id'] != document['site_id'] or row['site_id'] != document['site_id']:
                raise ValueError('Site mismatch')
            if not row['reviewed_at'] or not row['content'] or row['content'] not in document['text']:
                raise ValueError('Unreviewed or modified chunk')
            vector = row['embedding']
            if not isinstance(vector, bytes) or len(vector) != 768 * 4:
                raise ValueError('Expected 768 float32 embedding')
            values = struct.unpack('<768f', vector)
            if not all(math.isfinite(v) for v in values) or not any(values):
                raise ValueError('Invalid embedding values')
            models.add(row['embed_model']); embed_versions.add(row['embed_version'])
            anchors = unique(reviewed['anchors'], 'anchor_id')
            if not anchors:
                raise ValueError('No reviewed anchors')
            mapped_anchors = {}
            for aid, anchor in anchors.items():
                # Locator anchors carry independently reviewed context and may not be literal body substrings.
                if anchor['text'] not in row['content'] and anchor.get('anchor_kind') != 'locator':
                    continue
                refs = anchor['source_ids']
                if not refs or len(refs) != len(set(refs)) or not anchor['text'].strip():
                    raise ValueError('Invalid anchor')
                for sid in refs:
                    source = sources[sid]
                    indexed = index_sources[sid]
                    check = catalog['source_checks'][sid]
                    if check.get('access') != 'opened' or check.get('url') != source['url']:
                        raise ValueError('Source was not directly verified at this URL')
                    for key in ('title', 'publisher', 'url'):
                        if not source[key] or indexed[key] != source[key]:
                            raise ValueError('Source metadata mismatch')
                    url = urlparse(source['url'])
                    if url.scheme != 'https' or not url.hostname or url.username or url.password:
                        raise ValueError('Invalid public source URL')
                    manifest['sources'][sid] = {k: source[k] for k in ('title', 'publisher', 'url')}
                mapped_anchors[aid] = {'text': anchor['text'], 'sourceIds': list(refs)}
            if not mapped_anchors:
                raise ValueError('Chunk has no applicable reviewed anchors')
            manifest['chunks'][row['chunk_id']] = {'siteId': row['site_id'],
                'storyId': story_map[row['site_id']], 'anchors': mapped_anchors}
            used_documents.add(identity)
    if used_documents != set(selected) or len(models) != 1 or len(embed_versions) != 1 or None in models | embed_versions:
        raise ValueError('Missing documents or mixed embedding model/version')
    report = {'contentVersion': version, 'approvedForProduction': False,
              'documentIds': sorted(used_documents), 'chunkCount': len(manifest['chunks']),
              'sourceCount': len(manifest['sources']), 'embeddingModel': next(iter(models)),
              'embeddingVersion': next(iter(embed_versions)), 'embeddingDimensions': 768,
              'storyMap': story_map, 'indexModified': False,
              'pending': ['Production content/use approval', 'Real stories rows and site relation',
                          'Approved presence points', 'RAG recent-turn capability', 'Shared authentication']}
    return manifest, report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for flag in ('corpus', 'catalog', 'index', 'story-map', 'output-dir'):
        parser.add_argument('--' + flag, required=True)
    args = parser.parse_args()
    try:
        read = lambda p: json.loads(Path(p).read_text())
        manifest, report = build(read(args.corpus), read(args.catalog), args.index, read(args.story_map))
        output = Path(args.output_dir)
        output.mkdir(parents=True, exist_ok=False)
        for name, value in [('evidence.json', manifest), ('validation.json', report)]:
            (output / name).write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')
        print(json.dumps({'status': 'validated_unapproved', 'chunkCount': report['chunkCount'],
                          'sourceCount': report['sourceCount']}))
    except (ValueError, KeyError, TypeError, sqlite3.Error, OSError):
        parser.exit(1, 'Content package validation failed; inputs were not modified.\n')


if __name__ == '__main__':
    main()
