# Loader for an export's debug/ folder (needs numpy).
#   DBG=<export>/debug python3 -c "exec(open('tools/analysis/load.py').read()); ..."
# Gives: fr (frames), an (anchors), dc (depth.csv), im (images.csv) as dict-of-arrays with .t in s,
# depths() -> [(index, depth_mm[h,w], confidence[h,w])], qmat, cam_yaw, gyro_heading(t_ns), wrap, stats.
import gzip, json, numpy as np, struct, csv, os
D = os.environ['DBG']
info = json.load(open(D + '/info.json')); T0 = info['startElapsedRealtimeNs']
class Tab(dict):
    def __getattr__(s, k): return s[k]
def table(name):
    op = gzip.open if name.endswith('.gz') else open
    with op(D + '/' + name, 'rt') as f: rows = list(csv.reader(f))
    h = rows[0]; t = Tab()
    for j, k in enumerate(h):
        col = [r[j] if j < len(r) else '' for r in rows[1:]]
        try: t[k] = np.array(col, dtype=float)
        except ValueError: t[k] = np.array(col)
    if 't_ns' in t: t['t'] = (t['t_ns'] - T0) / 1e9
    return t
fr = table('frames.csv.gz'); an = table('anchors.csv.gz'); dc = table('depth.csv'); im = table('images.csv')
def depths():
    out = []
    with gzip.open(D + '/depth.bin.gz', 'rb') as f:
        while True:
            h = f.read(12)
            if len(h) < 12: break
            i, w, hh = struct.unpack('>iii', h)
            d = np.frombuffer(f.read(2*w*hh), '>u2').reshape(hh, w).astype(np.int32)
            cw, ch = struct.unpack('>ii', f.read(8))
            c = np.frombuffer(f.read(cw*ch), np.uint8).reshape(ch, cw)
            out.append((i, d, c))
    return out
def qmat(qx, qy, qz, qw):
    return np.array([[1-2*(qy*qy+qz*qz), 2*(qx*qy-qz*qw), 2*(qx*qz+qy*qw)],
                     [2*(qx*qy+qz*qw), 1-2*(qx*qx+qz*qz), 2*(qy*qz-qx*qw)],
                     [2*(qx*qz-qy*qw), 2*(qy*qz+qx*qw), 1-2*(qx*qx+qy*qy)]])
def stats(a):
    a = np.asarray(a, float)
    return 'n=%d med=%.1f p10=%.1f p90=%.1f max=%.1f' % (len(a), np.median(a), np.percentile(a, 10), np.percentile(a, 90), a.max()) if len(a) else 'n=0'
g = []
with gzip.open(D + '/sensors.csv.gz', 'rt') as f:
    next(f)
    for line in f:
        p = line.split(',')
        if p[1] == 'grot': g.append([float(x) for x in [p[0]] + p[3:7]])
g = np.array(g); gt = g[:, 0]
gh = np.unwrap(np.array([np.arctan2(*(qmat(*r) @ [0, 0, -1.0])[:2]) for r in g[:, 1:5]]))
def gyro_heading(tns): return np.interp(tns, gt, gh)
def cam_yaw(q):
    f = qmat(*q) @ np.array([0, 0, -1.0]); return np.arctan2(f[0], -f[2])
wrap = lambda a: (a + np.pi) % (2*np.pi) - np.pi
def Ry(a): c, s = np.cos(a), np.sin(a); return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
