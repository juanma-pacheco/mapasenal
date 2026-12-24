#!/usr/bin/env python3
"""Turn an exported measurement into an anonymised test fixture.

Usage: tools/analysis/anonymise.py <export-folder> <out-dir>
Writes <out-dir>/session.json and voxels.bin.gz for app/src/test/resources/sessions/<name>/.
Keeps only relative time, positions, signal values and voxels: drops device, operator, anchors,
dates, Wi-Fi BSSIDs and cell identities (everything under "extra"). The gzip has mtime 0 so the
fixture is reproducible. Photos and the debug folder are never part of a fixture.
"""
import gzip, json, os, sys
src, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
j = json.load(open(os.path.join(src, 'session.json')))
t0 = j['samples'][0]['t'] if j['samples'] else 0
keep = {k: j[k] for k in ['version', 'voxel', 'durationS', 'depth', 'floorHint'] if k in j}
keep['path'] = [round(v, 3) for v in j['path']]
keep['samples'] = [dict({'t': s['t'] - t0, 'x': round(s['x'], 3), 'y': round(s['y'], 3), 'z': round(s['z'], 3)},
                        **{k: v for k, v in s.items() if k not in ('t', 'x', 'y', 'z', 'extra')})
                   for s in j['samples']]
json.dump(keep, open(os.path.join(out, 'session.json'), 'w'), separators=(',', ':'))
with open(os.path.join(out, 'voxels.bin.gz'), 'wb') as f:
    with gzip.GzipFile(filename='', mode='wb', fileobj=f, mtime=0, compresslevel=9) as g:
        g.write(open(os.path.join(src, 'voxels.bin'), 'rb').read())
print('fixture written to', out, '-', len(keep['samples']), 'samples')
