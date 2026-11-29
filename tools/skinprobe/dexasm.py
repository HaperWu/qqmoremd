#!/usr/bin/env python3
"""READ-ONLY mini disassembler for QQ's dex files.

Prints the instruction stream of a method with resolved references
(const-string, const resource ids, field refs, invoke targets) so that a
report can quote *exact* dex excerpts instead of guesses.

Usage
  python3 dexdasm.py --class 'Lcom/tencent/theme/v2/loader/b;' --method f
  python3 dexdasm.py --class 'Lcom/tencent/mobileqq/vas/theme/api/QUIUtil;'
  python3 dexdasm.py --class 'Lcom/tencent/theme/SkinEngine;' --method loadDrawable --dex classes

Nothing is written outside stdout; dex files are opened read-only.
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
    from refscan import Dex
except Exception:
    raise SystemExit("refscan.py (Dex class) not found in /tmp/qqwork")

WIDTH = [1] * 256
for op in (0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
           0x22, 0x23, 0x29, 0x38, 0x39, 0x3a, 0x3b, 0x3c, 0x3d):
    WIDTH[op] = 2
for op in (0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c):
    WIDTH[op] = 3
WIDTH[0x18] = 5
for op in list(range(0x2d, 0x38)):
    WIDTH[op] = 2
for op in range(0x44, 0x60):
    WIDTH[op] = 2
for op in range(0x60, 0x6e):
    WIDTH[op] = 2
for op in range(0x6e, 0x73):
    WIDTH[op] = 3
for op in range(0x74, 0x79):
    WIDTH[op] = 3
for op in range(0x90, 0xb0):
    WIDTH[op] = 2
for op in range(0xd0, 0xe3):
    WIDTH[op] = 2
for op in (0xfa, 0xfb):
    WIDTH[op] = 4
for op in (0xfc, 0xfd):
    WIDTH[op] = 3
for op in (0xfe, 0xff):
    WIDTH[op] = 2

INVOKE_35C = set(range(0x6e, 0x73))
INVOKE_3RC = set(range(0x74, 0x79))
FIELD_OPS = set(range(0x52, 0x6e))
ARRAY_OPS = set((0x44, 0x45, 0x46, 0x4b, 0x4c, 0x4d, 0x4e, 0x4f, 0x50, 0x51))
BRANCH_22T = set(list(range(0x32, 0x38)) + [0x29, 0x2a, 0x2b, 0x2c])
BRANCH_21T = set(list(range(0x38, 0x3e)))
BRANCH_10T = {0x27}


def uleb(d, p):
    r = 0
    s = 0
    while True:
        b = d[p]
        p += 1
        r |= (b & 0x7F) << s
        if not (b & 0x80):
            break
        s += 7
    return r, p


class DexFull(Dex):
    def __init__(self, path):
        super().__init__(path)
        d = self.d
        self.field_ids_size, self.field_ids_off = struct.unpack_from('<II', d, 0x50)
        self._fields = None
        self._method_list = None

    def fields(self):
        if self._fields is not None:
            return self._fields
        d = self.d
        tps = self.types()
        st = self.strings()
        out = []
        for i in range(self.field_ids_size):
            cidx, tidx, nidx = struct.unpack_from('<HHI', d, self.field_ids_off + 8 * i)
            out.append((tps[cidx], tps[tidx], st[nidx]))
        self._fields = out
        return out

    def method_list(self):
        """-> list of (owner, name, ret, params)"""
        if self._method_list is not None:
            return self._method_list
        self._method_list = self.method_ids()
        return self._method_list


def proto_str(params, ret):
    return "(%s)%s" % ("".join(params), ret)


def disasm(dx, mids, code_off, cname, mname, mdesc, params=None, is_static=False):
    d = dx.d
    regs, ins, outs, tries, dbg, n = struct.unpack_from('<HHHHII', d, code_off)
    base = code_off + 16
    regname = {}
    if params:
        first = regs - ins + (0 if is_static else 1)
        for i, ty in enumerate(params):
            r = first + i
            regname[r] = "p%d(%s)" % (i, ty.rsplit('/', 1)[-1].rstrip(';'))
        if not is_static:
            regname[regs - ins] = "this"
    strings = dx.strings()
    fields = dx.fields()
    lines = []
    u = 0
    while u < n:
        op = d[base + 2 * u]
        raw = d[base + 2 * u:base + 2 * u + 2 * WIDTH[op]]
        txt = ""
        skip = WIDTH[op] or 1
        if op == 0x12:
            txt = "const/4 v%d, #%d" % (raw[1] & 0x0F, (raw[1] >> 4))
        elif op == 0x13:
            txt = "const/16 v%d, #%d" % (raw[1], struct.unpack_from('<h', raw, 2)[0])
        elif op == 0x14:
            txt = "const v%d, #0x%08x" % (raw[1], struct.unpack_from('<i', raw, 2)[0])
        elif op == 0x15:
            txt = "const/high16 v%d, #0x%08x" % (raw[1], struct.unpack_from('<H', raw, 2)[0] << 16)
        elif op == 0x16:
            txt = "const-wide/16 v%d, #%d" % (raw[1], struct.unpack_from('<h', raw, 2)[0])
        elif op == 0x17:
            txt = "const-wide/32 v%d, #0x%08x" % (raw[1], struct.unpack_from('<i', raw, 2)[0])
        elif op == 0x18:
            txt = "const-wide v%d, #0x%016x" % (raw[1], struct.unpack_from('<q', raw, 2)[0])
        elif op == 0x19:
            txt = "const-wide/high16 v%d, #0x%016x" % (raw[1], struct.unpack_from('<H', raw, 2)[0] << 48)
        elif op == 0x1a:
            txt = 'const-string v%d, "%s"' % (raw[1], strings[struct.unpack_from('<H', raw, 2)[0]])
        elif op == 0x1b:
            txt = 'const-string/jumbo v%d, "%s"' % (raw[1], strings[struct.unpack_from('<I', raw, 2)[0]])
        elif op == 0x1c:
            txt = "const-class v%d, %s" % (raw[1], dx.types()[struct.unpack_from('<H', raw, 2)[0]])
        elif op in INVOKE_35C:
            midx = struct.unpack_from('<H', raw, 2)[0]
            o, nm, ret, params = mids[midx]
            cnt = raw[1] >> 4
            # verified empirically: byte4 = C(low)|D(high), byte5 = E(low)|F(high)
            C = raw[4] & 0x0F
            D = raw[4] >> 4
            E = raw[5] & 0x0F
            F = raw[5] >> 4
            G = raw[1] & 0x0F
            order = [C, D, E, F, G][:cnt]
            txt = "invoke {%s} %s->%s%s" % (
                ",".join(regname.get(r, "v%d" % r) for r in order),
                o, nm, proto_str(params, ret))
        elif op in INVOKE_3RC:
            midx = struct.unpack_from('<H', raw, 2)[0]
            o, nm, ret, params = mids[midx]
            cnt = raw[1] >> 4
            start = struct.unpack_from('<H', raw, 4)[0]
            names = [regname.get(start + k, "v%d" % (start + k)) for k in range(cnt)]
            txt = "invoke/range {%s} %s->%s%s" % (",".join(names),
                                                   o, nm, proto_str(params, ret))
        elif op in FIELD_OPS:
            fidx = struct.unpack_from('<H', raw, 2)[0]
            c, t, nm = fields[fidx]
            kind = ("iget" if op < 0x59 else "iput" if op < 0x60 else
                    "sget" if op < 0x67 else "sput")
            txt = "%s %s.%s : %s" % (kind, c, nm, t)
        elif op == 0x22:
            txt = "new-instance v%d, %s" % (raw[1], dx.types()[struct.unpack_from('<H', raw, 2)[0]])
        elif op == 0x23:
            txt = "new-array v%d, %s" % (raw[1], dx.types()[struct.unpack_from('<H', raw, 2)[0]])
        elif op == 0x1f:
            txt = "check-cast v%d, %s" % (raw[1], dx.types()[struct.unpack_from('<H', raw, 2)[0]])
        elif op == 0x20:
            txt = "instance-of v%d, %s" % (raw[1], dx.types()[struct.unpack_from('<H', raw, 2)[0]])
        elif op == 0x0d:
            txt = "move-exception v%d" % raw[1]
        elif op == 0x21:
            txt = "array-length v%d, v%d" % (raw[1], raw[2])
        elif op == 0x1e:
            txt = "monitor-enter v%d" % raw[1]
        elif op == 0x1f:
            txt = "monitor-exit v%d" % raw[1]
        elif op == 0x0e:
            txt = "return-void"
        elif op == 0x0f:
            txt = "return v%d" % raw[1]
        elif op == 0x10:
            txt = "return-wide v%d" % raw[1]
        elif op == 0x11:
            txt = "return-object v%d" % raw[1]
        elif op == 0x0c:
            txt = "move-result-object v%d" % raw[1]
        elif op == 0x0a:
            txt = "move-result v%d" % raw[1]
        elif op == 0x0b:
            txt = "move-result-wide v%d" % raw[1]
        elif op in BRANCH_22T:
            txt = "goto/if %+d" % struct.unpack_from('<h', raw, 2)[0]
        elif op in BRANCH_21T:
            txt = "if %+d" % struct.unpack_from('<h', raw, 2)[0]
        elif op in BRANCH_10T:
            txt = "throw"
        elif op == 0x28:
            txt = "goto %+d" % struct.unpack_from('<b', raw, 1)[0]
        elif op == 0x29:
            txt = "goto/16 %+d" % struct.unpack_from('<h', raw, 2)[0]
        elif op in ARRAY_OPS:
            txt = "arr-op"
        elif op == 0x00:
            ident = raw[1]
            if ident == 0x01:
                size = struct.unpack_from('<H', raw, 2)[0]
                txt = "packed-switch payload (%d)" % size
                skip = size * 2 + 4
            elif ident == 0x02:
                size = struct.unpack_from('<H', raw, 2)[0]
                txt = "sparse-switch payload (%d)" % size
                skip = size * 4 + 2
            elif ident == 0x03:
                ew = struct.unpack_from('<H', raw, 2)[0]
                size = struct.unpack_from('<I', raw, 4)[0]
                txt = "fill-array-data payload (%d elems)" % size
                skip = (8 + size * ew + 1) // 2
            else:
                txt = "nop"
                skip = 1
        else:
            txt = "op-0x%02x" % op
        lines.append("  %04x: %-28s | %s" % (u, raw.hex(), txt))
        u += skip
    return lines


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--class", dest="cls", required=True)
    ap.add_argument("--method", default=None)
    ap.add_argument("--dex", default=None, help="limit to one dex (e.g. classes4)")
    ap.add_argument("--grep", default=None, help="only print lines containing this")
    args = ap.parse_args()

    files = sorted([os.path.join(DEXDIR, f) for f in os.listdir(DEXDIR) if f.endswith(".dex")],
                   key=lambda p: (len(os.path.basename(p)), os.path.basename(p)))
    for fp in files:
        base = os.path.basename(fp).replace(".dex", "")
        if args.dex and base != args.dex:
            continue
        dx = DexFull(fp)
        mids = dx.method_list()
        for cname, _s, _src, methods in dx.class_defs():
            if cname != args.cls:
                continue
            for (midx, _acc, co) in methods:
                if not co:
                    continue
                o, nm, ret, params = mids[midx]
                if args.method and nm != args.method:
                    continue
                is_static = bool(_acc & 0x8)
                _rg, _in = struct.unpack_from('<HH', dx.d, co)
                _first = _rg - _in + (0 if is_static else 1)
                _pmap = ", ".join("v%d=p%d(%s)" % (_first + i, i, t.rsplit('/', 1)[-1].rstrip(';'))
                                  for i, t in enumerate(params))
                if not is_static:
                    _pmap = ("v%d=this, " % (_rg - _in)) + _pmap
                print("### [%s] %s.%s%s  [%s]  regs=%d ins=%d  %s" % (
                    base, cname, nm, proto_str(params, ret),
                    "static" if is_static else "instance", _rg, _in, _pmap))
                try:
                    for ln in disasm(dx, mids, co, cname, nm, None, params, is_static):
                        if args.grep and args.grep not in ln:
                            continue
                        print(ln)
                except Exception as e:
                    print("  <decode error: %r>" % (e,))
                print()


if __name__ == "__main__":
    main()
