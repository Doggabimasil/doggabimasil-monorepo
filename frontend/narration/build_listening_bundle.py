"""Regenerate/check the shared Jeongneung listening timeline from packaged audio. No API calls."""
import argparse
import hashlib
import json
from pathlib import Path
import wave


def generate(root):
    assets = root / 'frontend/app/src/main/assets'
    catalog = json.loads((assets / 'narration/topics/catalog.json').read_text(encoding='utf-8'))
    topics = next(value for value in catalog.values() if isinstance(value, list))
    topics = sorted((t for t in topics if t['siteId'] == 'JEONGNEUNG'), key=lambda t: t['displayOrder'])
    files = [('JEONGNEUNG-01', 'narration/jeongneung_01.wav')]
    files += [(t['narrationId'], t['audioAsset']) for t in topics]
    tracks, offset = [], 0
    for track_id, asset in files:
        path = assets / asset
        with wave.open(str(path)) as audio:
            duration = audio.getnframes() * 1000 // audio.getframerate()
        tracks.append(dict(trackId=track_id, audioAsset=asset, durationMs=duration,
                           offsetMs=offset, audioSha256=hashlib.sha256(path.read_bytes()).hexdigest()))
        offset += duration
    version = 'jeongneung-listening-' + hashlib.sha256(json.dumps(tracks, sort_keys=True).encode()).hexdigest()[:16]
    return dict(storyId='JEONGNEUNG-01', version=version, totalDurationMs=offset, tracks=tracks)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument('--write', action='store_true')
    modes.add_argument('--check', action='store_true')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    bundle = generate(root)
    outputs = ['frontend/app/src/main/assets/collection/jeongneung-listening-bundle.json',
               'backend/src/main/resources/collection/jeongneung-listening-bundle.json']
    for relative in outputs:
        path = root / relative
        if args.write:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(bundle, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        elif not path.exists() or json.loads(path.read_text(encoding='utf-8')) != bundle:
            raise SystemExit('Listening bundle must be regenerated: ' + relative)
    print(f"Listening bundle OK: {len(bundle['tracks'])} tracks, {bundle['totalDurationMs']} ms")


if __name__ == '__main__':
    main()
