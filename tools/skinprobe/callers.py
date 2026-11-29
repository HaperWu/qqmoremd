#!/usr/bin/env python3
"""READ-ONLY caller/callee finder for QQ's dex files.

Purpose
-------
Locate the exact code path that turns an Android resource id into a colour int
or a Drawable in QQ 9.3.85.  We need three different views:

  --list   "Lcom/tencent/theme/SkinEngine;"     every method *reference* of a
                                                   class (owner+name+descriptor)
  --callee "Lcom/tencent/theme/SkinEngine;->getColor(I)I"
                                                   every call *site* of a method
                                                   (which class.method invokes it)
  --out    "Lcom/tencent/mobileqq/qui/util/c;"  every method a class calls
                                                   (callee census of one class)

Usage
  python3 callers.py --callee 'Lcom/tencent/theme/SkinEngine;->getColor(I)I'
  python3 callers.py --owner 'Lcom/tencent/theme/SkinEngine;' --name getColor
  python3 callers.py --out 'Lcom/tencent/mobileqq/qui/util/c;'

Everything is read-only: the dex files under .apk/dex are opened for reading
only, nothing is written outside stdout.
"""
import argparse
import collections
import os
import struct
import sys

DEXDIR = os.environ.get(
    "QQ_DEXDIR",
    "/home/haper/Documents/deepseek-harness/ModernQQ/.apk/dex",
)
sys.path.insert(0, "/tmp/qqwork")
try:
    from refscan import Dex
except Exception:
    raise SystemExit("refscan.py (Dex class) not found in /tmp/qqwork")

# instruction widths in 16-bit code units (dalvik)
WIDTH = [1] * 256
for op in (0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
           0x22, 0x23, 0x29):
    WIDTH[op] = 2
for op in (0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c):
    WIDTH[op] = 3
WIDTH[0x18] = 5
for op in list(range(0x2d, 0x44)) + list(range(0x44, 0x52)) + \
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

INVOKE_OPS = set(list(range(0x6e, 0x73)) + list(range(0x74, 0x79)) +
                 [0xfa, 0xfb, 0xfc, 0xfd])


def code_invokes(d, code_off):
    """-> list of (method_idx, insn_index) for every invoke-* in a code_item."""
    regs, ins, outs, tries, dbg, n = struct.unpack_from("<HHHHII", d, code_off)
    base = code_off + 16
    out = []
    u = 0
    while u < n:
        op = d[base + 2 * u]
        if op == 0x00:
            ident = d[base + 2 * u + 1]
            if ident == 0x01:
                size = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                u += size * 2 + 4
                continue
            if ident == 0x02:
                size = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                u += size * 4 + 2
                continue
            if ident == 0x03:
                ew = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
                size = struct.unpack_from("<I", d, base + 2 * u + 4)[0]
                u += (8 + size * ew + 1) // 2
                continue
        if op in INVOKE_OPS:
            midx = struct.unpack_from("<H", d, base + 2 * u + 2)[0]
            out.append((midx, u))
        w = WIDTH[op] or 1
        u += w
    return out


def desc(owner, name, ret, params):
    return "%s->%s(%s)%s" % (owner, name, "".join(params), ret)


def dex_files():
    return sorted(
        [os.path.join(DEXDIR, f) for f in os.listdir(DEXDIR) if f.endswith(".dex")],
        key=lambda p: (len(os.path.basename(p)), os.path.basename(p)),
    )


def load_dexes():
    out = []
    for fp in dex_files():
        dx = Dex(fp)
        out.append((os.path.basename(fp).replace(".dex", ""), dx,
                    dx.method_ids(), dx.class_defs()))
    return out


def cmd_list(owner):
    """every method reference of a class, per dex"""
    for base, dx, mids, cdefs in load_dexes():
        seen = set()
        for (owner_t, name, ret, params) in mids:
            if owner_t == owner:
                seen.add(desc(owner_t, name, ret, params))
        for s in sorted(seen):
            print("%-10s %s" % (base, s))
        if seen:
            print("# %s: %d distinct refs in %s" % (owner, len(seen), base))


def cmd_callee(owner, name, descr):
    """call sites of a method"""
    for base, dx, mids, cdefs in load_dexes():
        want = set()
        for i, (o, n, ret, params) in enumerate(mids):
            if o != owner:
                continue
            if name and n != name:
                continue
            if descr and desc(o, n, ret, params) != descr:
                continue
            want.add(i)
        if not want:
            continue
        hits = []
        for cname, _s, _src, methods in cdefs:
            for (midx, _acc, co) in methods:
                if not co:
                    continue
                try:
                    invs = code_invokes(dx.d, co)
                except Exception:
                    continue
                n = sum(1 for (m, _u) in invs if m in want)
                if not n:
                    continue
                o, mn, ret, params = mids[midx]
                hits.append((cname, mn, "(%s)%s" % ("".join(params), ret), n))
        if hits:
            print("### %s  -> %s->%s%s   (%d call sites in %s)" %
                  (base, owner, name, descr or "(any overload)", sum(h[3] for h in hits), base))
            for (cname, mn, dd, n) in sorted(hits):
                print("    %-70s x%d" % ("%s.%s%s" % (cname, mn, dd), n))


def cmd_out(owner):
    """callee census of every method of a class"""
    for base, dx, mids, cdefs in load_dexes():
        classes = [c for c in cdefs if c[0] == owner]
        if not classes:
            continue
        for cname, _s, _src, methods in classes:
            for (midx, _acc, co) in methods:
                if not co:
                    continue
                try:
                    invs = code_invokes(dx.d, co)
                except Exception:
                    continue
                counter = collections.Counter()
                for (m, _u) in invs:
                    counter[desc(*mids[m])] += 1
                o, mn, ret, params = mids[midx]
                print("### %s.%s(%s)%s" % (cname, mn, "".join(params), ret))
                for k, v in sorted(counter.items()):
                    print("      %-72s x%d" % (k, v))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--list", dest="lst", help="owner descriptor, e.g. Lcom/x/Y;")
    ap.add_argument("--callee", help="owner;->name(desc)ret")
    ap.add_argument("--owner", help="owner descriptor")
    ap.add_argument("--name", help="method name")
    ap.add_argument("--out", help="owner descriptor: callee census of that class")
    args = ap.parse_args()

    if args.lst:
        cmd_list(args.lst)
        return
    if args.out:
        cmd_out(args.out)
        return
    if args.callee:
        s = args.callee
        if "->" in s:
            owner, rest = s.split("->", 1)
            mname = rest.split("(", 1)[0]
        else:
            owner, mname = s, args.name
        cmd_callee(owner, mname, None)
        return
    if args.owner:
        cmd_callee(args.owner, args.name, None)
        return
    ap.error("need --list / --callee / --owner / --out")


if __name__ == "__main__":
    main()
