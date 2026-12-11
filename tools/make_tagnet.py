#!/usr/bin/env python3
"""Converts the tag reader's model.json into res/raw/tagnet.bin for the app.

Layout (big-endian, read by TagReader.Net.load):
  s1, s2 (float64), n1, n2 (int32), b1[n1], b2[n2] (float64),
  w1 (int8, n1 rows x 560), w2 (int8, n2 rows x n1)
"""
import base64, json, struct, sys

src = sys.argv[1] if len(sys.argv) > 1 else "third_party/tagreader/model.json"
dst = sys.argv[2] if len(sys.argv) > 2 else "res/raw/tagnet.bin"
m = json.load(open(src))
w1, w2 = base64.b64decode(m["w1"]), base64.b64decode(m["w2"])
n1, n2 = len(m["b1"]), len(m["b2"])
assert len(w1) == n1 * 20 * 28 and len(w2) == n2 * n1, (len(w1), len(w2))
with open(dst, "wb") as f:
    f.write(struct.pack(">ddii", m["s1"], m["s2"], n1, n2))
    f.write(struct.pack(">%dd" % n1, *m["b1"]))
    f.write(struct.pack(">%dd" % n2, *m["b2"]))
    f.write(w1)
    f.write(w2)
print("wrote", dst, n1, n2, len(w1), len(w2))
