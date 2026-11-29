#!/usr/bin/env python3
"""READ-ONLY scan of QQ dex files for references to Android resource IDs.

Why: QQ's own resource tree (r/) is addressed through compile-time resource
constants.  The constants are inlined by the compiler as `const` instructions,
so a precise instruction-level scan tells us *which class/method* touches a
given R.color.* / R.drawable.* id.  That is how we locate the loader that
feeds `r/l/*.xml` (color state lists) and `r/k/*.9.png` (9-patch drawables).

Modes
  instr  : decode every code_item and report const/const-wide instructions
           whose value is one of the requested ids (high precision)
  raw    : byte-level search for the little-endian id inside each dex
           (catches ids stored in static arrays / fill-array-data, no
           method attribution)

Usage
  python3 resid_scan.py --instr 0x7f0612d4 0x7f083d97
  python3 resid_scan.py --raw   0x7f0612d4
  python3 resid_scan.py --instr --from-res <resources.txt> --prefix color/qui_

Nothing is written outside stdout.  No APK modification, no device access.
"""
import argparse
import os
import struct
import sys

DEXDIR = os.environ.get(
    "QQ_DEXDIR",
    "/home/haper/Documents/deepseek-harness/ModernQQ/.apk/dex",
)
sys.path.insert(0, "/tmp/qqwork")
try:
    from refscan import Dex  # reuse the vetted minimal dex reader
except Exception:  # pragma: no cover - fallback to a local copy
    raise SystemExit("refscan.py (Dex class) not found in /tmp/qqwork")

# instruction widths in 16-bit code units
WIDTH = [1] * 256
for op in range(0x00, 0x100):
    WIDTH[op] = 1
for op in (0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
           0x22, 0x23, 0x29):
    WIDTH[op] = 2
for op in (0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c):
    WIDTH[op] = 3
WIDTH[0x18] = 5
for op in list(range(0x2d, 0x32)) + list(range(0x32, 0x44)) + list(range(0x44, 0x52)) + \
        list(range(0x52, 0x6e)) + list(range(0x6e, 0x73)):
    WIDTH[op] = 2
for op in range(0x74, 0x79):
    WIDTH[op] = 3
for op in range(0x90, 0xb0):
    WIDTH[op] = 2
for op in range(0xd0, 0xe3):
    WIDTH[op] = 2
for op in range(0xfa, 0x100):
    WIDTH[op] = 4
WIDTH[0x00] = 1  # payload/array-data: handled specially below


def code_consts(d, code_off):
    """Yield (value, opcode) for every const* instruction in a code_item."""
    regs, ins, outs, tries, dbg, n = struct.unpack_from("<HHHHII", d, code_off)
    base = code_off + 16
    u = 0
    while u < n:
        op = d[base + 2 * u]
        if op == 0x00:
            ident = d[base + 2 * u + 1]
            if ident == 0x01:      # packed-switch payload
                size = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                u += size * 2 + 4
                continue
            if ident == 0x02:      # sparse-switch payload
                size = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                u += size * 4 + 2
                continue
            if ident == 0x03:      # fill-array-data payload
                ew = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                size = struct.unpack_from("<I", d, base + 2 * u + 4)[0]
                u += (8 + size * ew + 1) // 2
                continue
        if op == 0x12:      # const/4
            yield struct.unpack_from("<b", d, base + 2 * u + 1)[0], op
        elif op == 0x13:    # const/16
            yield struct.unpack_from("<h", d, base + 2 * u + 2)[0], op
        elif op == 0x14:    # const
            yield struct.unpack_from("<i", d, base + 2 * u + 2)[0], op
        elif op == 0x15:    # const/high16
            yield struct.unpack_from("<H", d, base + 2 * u + 2)[0] << 16, op
        elif op == 0x16:    # const-wide/16
            yield struct.unpack_from("<h", d, base + 2 * u + 2)[0], op
        elif op == 0x17:    # const-wide/32
            yield struct.unpack_from("<i", d, base + 2 * u + 2)[0], op
        elif op == 0x18:    # const-wide
            yield struct.unpack_from("<q", d, base + 2 * u + 2)[0], op
        elif op == 0x19:    # const-wide/high16
            yield struct.unpack_from("<H", d, base + 2 * u + 2)[0] << 48, op
        w = WIDTH[op]
        if w == 0:
            w = 1
        u += w


def proto_of(params):
    return "(" + "".join(params) + ")"


def scan_instr(targets):
    hits = {}
    files = sorted(
        [os.path.join(DEXDIR, f) for f in os.listdir(DEXDIR) if f.endswith(".dex")],
        key=lambda p: (len(os.path.basename(p)), os.path.basename(p)),
    )
    for fp in files:
        base = os.path.basename(fp).replace(".dex", "")
        dx = Dex(fp)
        mids = dx.method_ids()
        for cname, _sname, _src, methods in dx.class_defs():
            for (midx, _acc, co) in methods:
                if not co:
                    continue
                try:
                    consts = list(code_consts(dx.d, co))
                except Exception:
                    continue
                for (val, op) in consts:
                    if val in targets:
                        owner, mname, ret, params = mids[midx]
                        key = (base, cname, mname, proto_of(params) + ret)
                        hits.setdefault(key, set()).add(val)
        del dx
    for key in sorted(hits):
        base, cname, mname, desc = key
        vals = ",".join("0x%08x" % v for v in sorted(hits[key]))
        print("%-10s %s.%s%s   ids=%s" % (base, cname, mname, desc, vals))


def scan_raw(targets):
    files = sorted(
        [os.path.join(DEXDIR, f) for f in os.listdir(DEXDIR) if f.endswith(".dex")],
        key=lambda p: (len(os.path.basename(p)), os.path.basename(p)),
    )
    for fp in files:
        base = os.path.basename(fp).replace(".dex", "")
        with open(fp, "rb") as fh:
            data = fh.read()
        for t in sorted(targets):
            pat = struct.pack("<i", t)
            off = data.find(pat)
            while off != -1:
                print("%-10s 0x%08x @0x%x" % (base, t, off))
                off = data.find(pat, off + 1)


def ids_from_resources(path, prefixes):
    out = []
    with open(path, "r", encoding="utf-8", errors="replace") as fh:
        for line in fh:
            m = line.strip()
            if not m.startswith("resource 0x"):
                continue
            parts = m.split()
            if len(parts) < 3:
                continue
            name = parts[2]
            if any(name.startswith(p) for p in prefixes):
                out.append(int(parts[1], 16))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ids", nargs="*", help="decimal or 0x-hex resource ids")
    ap.add_argument("--instr", action="store_true")
    ap.add_argument("--raw", action="store_true")
    ap.add_argument("--from-res", default=None,
                    help="resource dump to harvest ids from")
    ap.add_argument("--prefix", action="append", default=[],
                    help="resource-name prefix filter for --from-res")
    ap.add_argument("--limit", type=int, default=0)
    args = ap.parse_args()

    targets = set()
    for t in args.ids:
        targets.add(int(t, 0) & 0xFFFFFFFF)
    if args.from_res:
        targets.update(ids_from_resources(args.from_res, args.prefix))
    if not targets:
        ap.error("no ids given")

    if args.raw:
        scan_raw(targets)
    else:
        scan_instr(targets)


if __name__ == "__main__":
    main()
