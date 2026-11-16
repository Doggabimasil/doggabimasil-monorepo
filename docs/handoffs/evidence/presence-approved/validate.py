"""Offline policy-data checks. Run with python3; no network/server/GPS test."""
import json
import math
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
BASE = ROOT / 'docs/handoffs'
old = json.loads((BASE / 'fixtures/presence.unapproved.template.json').read_text())
new = json.loads((BASE / 'fixtures/presence.json').read_text())
assert new['approved'] is True
assert set(new) == {'approved', 'maxAccuracyMeters', 'maxAgeSeconds', 'maxFutureSkewSeconds', 'sites'}
assert set(new['sites']) == {'JEONGNEUNG', 'UIREUNG', 'SIMWOOJANG'}
for key in ('maxAccuracyMeters', 'maxAgeSeconds', 'maxFutureSkewSeconds'):
    assert type(new[key]) is int and new[key] > 0 and new[key] == old[key]
for site, circles in new['sites'].items():
    assert circles
    for c in circles:
        assert set(c) == {'latitude', 'longitude', 'radiusMeters'}
        assert all(type(v) in (int, float) and math.isfinite(v) for v in c.values())
        assert -90 <= c['latitude'] <= 90 and -180 <= c['longitude'] <= 180
        assert c['radiusMeters'] > 0
for site in new['sites']:
    assert len(new['sites'][site]) == len(old['sites'][site])
    for a, b in zip(old['sites'][site], new['sites'][site]):
        assert (a['latitude'], a['longitude']) == (b['latitude'], b['longitude'])
        assert b['radiusMeters'] == a['radiusMeters'] + 1000


def distance(a, b):
    la, lo, lb, ln = map(math.radians, (*a, *b))
    h = math.sin((la-lb)/2)**2 + math.cos(la)*math.cos(lb)*math.sin((lo-ln)/2)**2
    return 12742000 * math.asin(min(1, math.sqrt(h)))


def inside(site, point):
    return any(distance(point, (c['latitude'], c['longitude'])) <= c['radiusMeters']
               for c in new['sites'][site])


report = {'approvalBasis': 'User approved candidate service area; All three site approximations expanded by 1000m',
          'approved': True, 'schema': 'PASS', 'jeongneungExpansion': 'PASS: each radius 200m -> 1200m',
          'allSitesExpansionMeters': 1000,
          'radiiMeters': {site: [c['radiusMeters'] for c in circles] for site, circles in new['sites'].items()}, 'qualityLimitsUnchanged': True,
          'method': 'Offline Haversine 6371000m; reference segments sampled at <=5m intervals. No physical or live API test.',
          'referenceLineSamples': {}, 'circleCentersIncluded': True, 'distantPointsExcluded': True}
geometry = json.loads((BASE / 'evidence/presence/reference-geometry.geojson').read_text())
for site, circles in new['sites'].items():
    count = 0
    for f in geometry['features']:
        if f['properties']['siteId'] != site or f['geometry']['type'] != 'LineString':
            continue
        points = f['geometry']['coordinates']
        for a, b in zip(points, points[1:]):
            steps = max(1, math.ceil(distance(a[::-1], b[::-1])/5))
            for i in range(steps+1):
                p = (a[1]+(b[1]-a[1])*i/steps, a[0]+(b[0]-a[0])*i/steps)
                assert inside(site, p), (site, p)
                count += 1
    report['referenceLineSamples'][site] = count
    for c in circles:
        assert inside(site, (c['latitude'], c['longitude']))
    c = circles[0]
    for dy, dx in ((.05, 0), (-.05, 0), (0, .05), (0, -.05)):
        assert not inside(site, (c['latitude']+dy, c['longitude']+dx))
sim = new['sites']['SIMWOOJANG'][0]
point = sim['latitude'], sim['longitude']
report['simwoojangCenterWithinJeongneung'] = inside('JEONGNEUNG', point)
report['nearestJeongneungCenterToSimwoojangMeters'] = round(min(
    distance(point, (c['latitude'], c['longitude'])) for c in new['sites']['JEONGNEUNG']), 1)
report['operationalDeploymentPerformed'] = False
report['physicalBoundaryOrGpsVerified'] = False
Path(__file__).with_name('validation.json').write_text(json.dumps(report, ensure_ascii=False, indent=2)+'\n')
print(json.dumps(report, ensure_ascii=False, indent=2))
