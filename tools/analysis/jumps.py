# Tracking timeline, map_jump events and ARCore-yaw minus gyro-heading offset every STEP s.
# A real ARCore map jump is a step in the offset; the app's detector should fire at each one.
# Usage: DBG=<export>/debug python3 tools/analysis/jumps.py [STEP]
import os, sys
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'load.py')).read())
STEP = float(sys.argv[1]) if len(sys.argv) > 1 else 2.0
ev = table('events.csv')
prev = None
for i in range(len(fr.t)):
    s = fr.tracking[i] + '/' + fr.failure[i]
    if s != prev: print('%.2f %s' % (fr.t[i], s)); prev = s
print('--- events')
for i in range(len(ev.t)):
    if ev.event[i] in ('map_jump', 'anchor_failed'): print('%.2f %s %s' % (ev.t[i], ev.event[i], ev.detail[i]))
ok = fr.tracking == 'TRACKING'
q = np.stack([fr.cam_qx, fr.cam_qy, fr.cam_qz, fr.cam_qw], 1)
yaw = np.array([cam_yaw(x) for x in q]); gyr = gyro_heading(fr.t_ns)
d1, d2 = np.degrees(wrap(yaw + gyr)), np.degrees(wrap(yaw - gyr))
m = ok & (fr.t > fr.t[ok][0] + 1) & (fr.t < fr.t[ok][0] + 8)   # pick the sign that is steady at the start
off = d1 if np.std(d1[m]) < np.std(d2[m]) else d2
off = np.degrees(np.unwrap(np.radians(off)))
print('--- offset (deg), position, features')
for tt in np.arange(fr.t[ok][0], fr.t[-1], STEP):
    i = np.searchsorted(fr.t, tt)
    if i >= len(fr.t): break
    print('%6.1f %-9s off=%7.1f pos=(%.2f,%.2f,%.2f) feat=%d' % (fr.t[i], fr.tracking[i], off[i], fr.cam_tx[i], fr.cam_ty[i], fr.cam_tz[i], fr.features[i]))
