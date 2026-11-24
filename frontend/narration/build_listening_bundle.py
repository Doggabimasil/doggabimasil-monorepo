"""Regenerate/check the shared listening timelines (basic narration + topic narrations) per site.

Uses only packaged audio. No API calls. One bundle per site whose basic and topic audio are all packaged.
Audio is OGG/Opus (encode_ogg_assets.py). Durations come from the packaged metadata (ambience.json for the basic
narration, catalog.json for topics), which keep the original timeline that speech segments and cues use.
"""
import argparse
import hashlib
import json
from pathlib import Path

# siteId -> (storyId, basic narration asset). The bundle file name is the lower-case siteId.
SITES = {
    'JEONGNEUNG': ('JEONGNEUNG-01', 'narration/jeongneung_01.ogg'),
    'UIREUNG': ('UIREUNG-01', 'narration/uireung_01.ogg'),
    'SIMWOOJANG': ('SIMWOOJANG-01', 'narration/simwoojang_01.ogg'),
}
TOPICS_PER_SITE = 6


def generate(root, site):
    assets = root / 'frontend/app/src/main/assets'
    catalog = json.loads((assets / 'narration/topics/catalog.json').read_text(encoding='utf-8'))
    topics = next(value for value in catalog.values() if isinstance(value, list))
    topics = sorted((t for t in topics if t['siteId'] == site), key=lambda t: t['displayOrder'])
    if len(topics) != TOPICS_PER_SITE:
        raise SystemExit(f'{site}: expected {TOPICS_PER_SITE} topic narrations, found {len(topics)}')
    story_id, basic = SITES[site]
    ambience = json.loads((assets / (basic[:-4] + '.ambience.json')).read_text(encoding='utf-8'))
    files = [(story_id, basic, ambience['durationMs'])] + [
        (t['narrationId'], t['audioAsset'], t['durationMs']) for t in topics]
    tracks, offset = [], 0
    for track_id, asset, duration in files:
        path = assets / asset
        tracks.append(dict(trackId=track_id, audioAsset=asset, durationMs=duration,
                           offsetMs=offset, audioSha256=hashlib.sha256(path.read_bytes()).hexdigest()))
        offset += duration
    version = site.lower() + '-listening-' + hashlib.sha256(
        json.dumps(tracks, sort_keys=True).encode()).hexdigest()[:16]
    return dict(storyId=story_id, version=version, totalDurationMs=offset, tracks=tracks)


def outputs(site):
    name = site.lower() + '-listening-bundle.json'
    return ['frontend/app/src/main/assets/collection/' + name,
            'backend/src/main/resources/collection/' + name]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument('--write', action='store_true')
    modes.add_argument('--check', action='store_true')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    for site in SITES:
        bundle = generate(root, site)
        for relative in outputs(site):
            path = root / relative
            if args.write:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(json.dumps(bundle, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
            elif not path.exists() or json.loads(path.read_text(encoding='utf-8')) != bundle:
                raise SystemExit('Listening bundle must be regenerated: ' + relative)
        print(f"{site} listening bundle OK: {len(bundle['tracks'])} tracks, {bundle['totalDurationMs']} ms")


if __name__ == '__main__':
    main()
