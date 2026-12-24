#!/usr/bin/env python3
"""SHA-256 of the signing certificate(s) of an APK (v2/v3 signature block), without keytool.
Usage: tools/analysis/apk_cert.py MapaSenal.apk. Official releases are signed with:
54:16:C5:65:43:24:4F:EB:EB:0C:BE:B6:58:50:0A:33:A3:D8:D3:0A:87:AD:B4:20:47:D3:0E:B6:C4:79:A4:6C"""
import sys, struct, hashlib
b = open(sys.argv[1], 'rb').read()
i = b.rfind(b'APK Sig Block 42')
size = struct.unpack('<Q', b[i-8:i])[0]
blk = b[i+16-size-8:i]
seen = set(); j = 0
while True:
    j = blk.find(b'\x30\x82', j)
    if j < 0: break
    L = struct.unpack('>H', blk[j+2:j+4])[0] + 4
    der = blk[j:j+L]
    # an X.509 cert: SEQUENCE(SEQUENCE ...) containing a CN attribute
    if b'\x06\x03\x55\x04\x03' in der and der[4:6] == b'\x30\x82' and L > 300:
        h = hashlib.sha256(der).hexdigest().upper()
        if h not in seen:
            seen.add(h); print(':'.join(h[k:k+2] for k in range(0, 64, 2)))
    j += 2
