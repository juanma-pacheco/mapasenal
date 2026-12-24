# voxels.bin reader (needs numpy). Usage: VOX=<export>/voxels.bin; exec(open('tools/analysis/vox.py').read())
# Gives vs (voxel size), A (n x 4 int: ix, iy, iz, count), X/Y/Z (m, voxel centres), C (counts).
import numpy as np, struct, os
def load_vox(path):
    b = open(path, 'rb').read()
    magic, vs, n = struct.unpack('>ifi', b[:12])          # magic "MSN1"
    a = np.frombuffer(b[12:12+16*n], '>i4').reshape(n, 4)
    return vs, a
vs, A = load_vox(os.environ['VOX'])
X = (A[:, 0] + 0.5) * vs; Y = (A[:, 1] + 0.5) * vs; Z = (A[:, 2] + 0.5) * vs; C = A[:, 3]
