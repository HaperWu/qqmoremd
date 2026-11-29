#!/usr/bin/env python3
"""dxdis -- self-contained DEX reader + Dalvik disassembler (read-only).

Designed for QQ 9.3.85 static analysis.  Parses the real dex bytes; nothing is
executed and nothing is modified.

The Format 35c / 3rc register encoding used here was derived empirically from
`dexdump` ground truth (see tools/listbg/calib_35c.py), not from memory:

  35c  unit0: byte0 = op, byte1 = (count << 4) | G
               unit1: method index (16-bit LE)
               unit2: 16-bit LE, C = bits 0-3, D = 4-7, E = 8-11, F = 12-15
               used registers = first `count` of (C, D, E, F, G)
  3rc  unit0: byte0 = op, byte1 = AA (count)
               unit1: method index (16-bit LE)
               unit2: first register (16-bit LE)

Sub-commands
------------
  classes  <dexdir|dexfile> <regex|->      list class descriptors (optionally filtered)
  class    <dexfile> <descriptor>           full dump of one class: fields + methods + bytecode
  sigs     <dexfile> <descriptor>           method signatures only (no bytecode)
  xref     <dexdir|dexfile> <regex>         invoke sites whose target matches regex
  strings  <dexdir|dexfile> <regex>         string pool entries matching regex
  consts   <dexdir|dexfile> <regex>        const-string operands matching regex, per method
  impls    <dexdir|dexfile> <regex>         classes that implement/extend a matching class
"""
import argparse
import os
import re
import struct
import sys

# --------------------------------------------------------------------------
# Dalvik opcode table: op -> (mnemonic, format)
# --------------------------------------------------------------------------
OPCODES = {
    0x00: ("nop", "10x"), 0x01: ("move", "12x"), 0x02: ("move/from16", "22x"),
    0x03: ("move/16", "32x"), 0x04: ("move-wide", "12x"),
    0x05: ("move-wide/from16", "22x"), 0x06: ("move-wide/16", "32x"),
    0x07: ("move-object", "12x"), 0x08: ("move-object/from16", "22x"),
    0x09: ("move-object/16", "32x"), 0x0a: ("move-result", "11x"),
    0x0b: ("move-result-wide", "11x"), 0x0c: ("move-result-object", "11x"),
    0x0d: ("move-exception", "11x"), 0x0e: ("return-void", "10x"),
    0x0f: ("return", "11x"), 0x10: ("return-wide", "11x"),
    0x11: ("return-object", "11x"), 0x12: ("const/4", "11n"),
    0x13: ("const/16", "21s"), 0x14: ("const", "31i"), 0x15: ("const/high16", "21h"),
    0x16: ("const-wide/16", "21s"), 0x17: ("const-wide/32", "31i"),
    0x18: ("const-wide", "51l"), 0x19: ("const-wide/high16", "21h"),
    0x1a: ("const-string", "21c"), 0x1b: ("const-string/jumbo", "31c"),
    0x1c: ("const-class", "21c"), 0x1d: ("monitor-enter", "11x"),
    0x1e: ("monitor-exit", "11x"), 0x1f: ("check-cast", "21c"),
    0x20: ("instance-of", "22c"), 0x21: ("array-length", "12x"),
    0x22: ("new-instance", "21c"), 0x23: ("new-array", "22c"),
    0x24: ("filled-new-array", "35c"), 0x25: ("filled-new-array/range", "3rc"),
    0x26: ("fill-array-data", "31t"), 0x27: ("throw", "11x"),
    0x28: ("goto", "10t"), 0x29: ("goto/16", "20t"), 0x2a: ("goto/32", "30t"),
    0x2b: ("packed-switch", "31t"), 0x2c: ("sparse-switch", "31t"),
    0x2d: ("cmpl-float", "23x"), 0x2e: ("cmpg-float", "23x"),
    0x2f: ("cmpl-double", "23x"), 0x30: ("cmpg-double", "23x"),
    0x31: ("cmp-long", "23x"), 0x32: ("if-eq", "22t"), 0x33: ("if-ne", "22t"),
    0x34: ("if-lt", "22t"), 0x35: ("if-ge", "22t"), 0x36: ("if-gt", "22t"),
    0x37: ("if-le", "22t"), 0x38: ("if-eqz", "21t"), 0x39: ("if-nez", "21t"),
    0x3a: ("if-ltz", "21t"), 0x3b: ("if-gez", "21t"), 0x3c: ("if-gtz", "21t"),
    0x3d: ("if-lez", "21t"),
    0x44: ("aget", "23x"), 0x45: ("aget-wide", "23x"), 0x46: ("aget-object", "23x"),
    0x47: ("aget-boolean", "23x"), 0x48: ("aget-byte", "23x"),
    0x49: ("aget-char", "23x"), 0x4a: ("aget-short", "23x"),
    0x4b: ("aput", "23x"), 0x4c: ("aput-wide", "23x"), 0x4d: ("aput-object", "23x"),
    0x4e: ("aput-boolean", "23x"), 0x4f: ("aput-byte", "23x"),
    0x50: ("aput-char", "23x"), 0x51: ("aput-short", "23x"),
    0x52: ("iget", "22c"), 0x53: ("iget-wide", "22c"), 0x54: ("iget-object", "22c"),
    0x55: ("iget-boolean", "22c"), 0x56: ("iget-byte", "22c"),
    0x57: ("iget-char", "22c"), 0x58: ("iget-short", "22c"),
    0x59: ("iput", "22c"), 0x5a: ("iput-wide", "22c"), 0x5b: ("iput-object", "22c"),
    0x5c: ("iput-boolean", "22c"), 0x5d: ("iput-byte", "22c"),
    0x5e: ("iput-char", "22c"), 0x5f: ("iput-short", "22c"),
    0x60: ("sget", "21c"), 0x61: ("sget-wide", "21c"), 0x62: ("sget-object", "21c"),
    0x63: ("sget-boolean", "21c"), 0x64: ("sget-byte", "21c"),
    0x65: ("sget-char", "21c"), 0x66: ("sget-short", "21c"),
    0x67: ("sput", "21c"), 0x68: ("sput-wide", "21c"), 0x69: ("sput-object", "21c"),
    0x6a: ("sput-boolean", "21c"), 0x6b: ("sput-byte", "21c"),
    0x6c: ("sput-char", "21c"), 0x6d: ("sput-short", "21c"),
    0x6e: ("invoke-virtual", "35c"), 0x6f: ("invoke-super", "35c"),
    0x70: ("invoke-direct", "35c"), 0x71: ("invoke-static", "35c"),
    0x72: ("invoke-interface", "35c"),
    0x74: ("invoke-virtual/range", "3rc"), 0x75: ("invoke-super/range", "3rc"),
    0x76: ("invoke-direct/range", "3rc"), 0x77: ("invoke-static/range", "3rc"),
    0x78: ("invoke-interface/range", "3rc"),
    0x7b: ("neg-int", "12x"), 0x7c: ("not-int", "12x"), 0x7d: ("neg-long", "12x"),
    0x7e: ("not-long", "12x"), 0x7f: ("neg-float", "12x"), 0x80: ("neg-double", "12x"),
    0x81: ("int-to-long", "12x"), 0x82: ("int-to-float", "12x"),
    0x83: ("int-to-double", "12x"), 0x84: ("long-to-int", "12x"),
    0x85: ("long-to-float", "12x"), 0x86: ("long-to-double", "12x"),
    0x87: ("float-to-int", "12x"), 0x88: ("float-to-long", "12x"),
    0x89: ("float-to-double", "12x"), 0x8a: ("double-to-int", "12x"),
    0x8b: ("double-to-long", "12x"), 0x8c: ("double-to-float", "12x"),
    0x8d: ("int-to-byte", "12x"), 0x8e: ("int-to-char", "12x"),
    0x8f: ("int-to-short", "12x"),
    0x90: ("add-int", "23x"), 0x91: ("sub-int", "23x"), 0x92: ("mul-int", "23x"),
    0x93: ("div-int", "23x"), 0x94: ("rem-int", "23x"), 0x95: ("and-int", "23x"),
    0x96: ("or-int", "23x"), 0x97: ("xor-int", "23x"), 0x98: ("shl-int", "23x"),
    0x99: ("shr-int", "23x"), 0x9a: ("ushr-int", "23x"),
    0x9b: ("add-long", "23x"), 0x9c: ("sub-long", "23x"), 0x9d: ("mul-long", "23x"),
    0x9e: ("div-long", "23x"), 0x9f: ("rem-long", "23x"), 0xa0: ("and-long", "23x"),
    0xa1: ("or-long", "23x"), 0xa2: ("xor-long", "23x"), 0xa3: ("shl-long", "23x"),
    0xa4: ("shr-long", "23x"), 0xa5: ("ushr-long", "23x"),
    0xa6: ("add-float", "23x"), 0xa7: ("sub-float", "23x"), 0xa8: ("mul-float", "23x"),
    0xa9: ("div-float", "23x"), 0xaa: ("rem-float", "23x"),
    0xab: ("add-double", "23x"), 0xac: ("sub-double", "23x"),
    0xad: ("mul-double", "23x"), 0xae: ("div-double", "23x"),
    0xaf: ("rem-double", "23x"),
    0xb0: ("add-int/2addr", "12x"), 0xb1: ("sub-int/2addr", "12x"),
    0xb2: ("mul-int/2addr", "12x"), 0xb3: ("div-int/2addr", "12x"),
    0xb4: ("rem-int/2addr", "12x"), 0xb5: ("and-int/2addr", "12x"),
    0xb6: ("or-int/2addr", "12x"), 0xb7: ("xor-int/2addr", "12x"),
    0xb8: ("shl-int/2addr", "12x"), 0xb9: ("shr-int/2addr", "12x"),
    0xba: ("ushr-int/2addr", "12x"), 0xbb: ("add-long/2addr", "12x"),
    0xbc: ("sub-long/2addr", "12x"), 0xbd: ("mul-long/2addr", "12x"),
    0xbe: ("div-long/2addr", "12x"), 0xbf: ("rem-long/2addr", "12x"),
    0xc0: ("and-long/2addr", "12x"), 0xc1: ("or-long/2addr", "12x"),
    0xc2: ("xor-long/2addr", "12x"), 0xc3: ("shl-long/2addr", "12x"),
    0xc4: ("shr-long/2addr", "12x"), 0xc5: ("ushr-long/2addr", "12x"),
    0xc6: ("add-float/2addr", "12x"), 0xc7: ("sub-float/2addr", "12x"),
    0xc8: ("mul-float/2addr", "12x"), 0xc9: ("div-float/2addr", "12x"),
    0xca: ("rem-float/2addr", "12x"), 0xcb: ("add-double/2addr", "12x"),
    0xcc: ("sub-double/2addr", "12x"), 0xcd: ("mul-double/2addr", "12x"),
    0xce: ("div-double/2addr", "12x"), 0xcf: ("rem-double/2addr", "12x"),
    # lit16 组 0xd0..0xd7（无 shl/shr/ushr 的 lit16 形式）
    0xd0: ("add-int/lit16", "22s"), 0xd1: ("rsub-int", "22s"),
    0xd2: ("mul-int/lit16", "22s"), 0xd3: ("div-int/lit16", "22s"),
    0xd4: ("rem-int/lit16", "22s"), 0xd5: ("and-int/lit16", "22s"),
    0xd6: ("or-int/lit16", "22s"), 0xd7: ("xor-int/lit16", "22s"),
    # lit8 组 0xd8..0xe2（官方 dexdump 实测：0xdb=div, 0xdc=rem, 0xdd=and, 0xde=or,
    # 0xdf=xor, 0xe0=shl, 0xe1=shr, 0xe2=ushr）
    0xd8: ("add-int/lit8", "22b"), 0xd9: ("rsub-int", "22b"),
    0xda: ("mul-int/lit8", "22b"), 0xdb: ("div-int/lit8", "22b"),
    0xdc: ("rem-int/lit8", "22b"), 0xdd: ("and-int/lit8", "22b"),
    0xde: ("or-int/lit8", "22b"), 0xdf: ("xor-int/lit8", "22b"),
    0xe0: ("shl-int/lit8", "22b"), 0xe1: ("shr-int/lit8", "22b"),
    0xe2: ("ushr-int/lit8", "22b"),
    0xe6: ("add-double/lit8", "22b"), 0xe7: ("rsub-double", "22b"),
    0xe8: ("mul-double/lit8", "22b"), 0xe9: ("div-double/lit8", "22b"),
    0xea: ("rem-double/lit8", "22b"),
    0xeb: ("add-float/lit8", "22b"), 0xec: ("rsub-float", "22b"),
    0xed: ("mul-float/lit8", "22b"), 0xee: ("div-float/lit8", "22b"),
    0xef: ("rem-float/lit8", "22b"),
    0xfa: ("invoke-polymorphic", "45cc"), 0xfb: ("invoke-polymorphic/range", "4rcc"),
    0xfc: ("invoke-custom", "35c"), 0xfd: ("invoke-custom/range", "3rc"),
    0xfe: ("const-method-handle", "21c"), 0xff: ("const-method-type", "21c"),
}

ACC = {0x1: "public", 0x2: "private", 0x4: "protected", 0x8: "static",
       0x10: "final", 0x20: "synchronized", 0x40: "bridge", 0x80: "varargs",
       0x100: "native", 0x200: "interface", 0x400: "abstract", 0x800: "strictfp",
       0x1000: "synthetic", 0x2000: "annotation", 0x4000: "enum"}


def accs(a):
    return " ".join(v for k, v in sorted(ACC.items()) if a & k)


class Dex:
    def __init__(self, path):
        self.path = path
        with open(path, "rb") as f:
            self.d = f.read()
        d = self.d
        if d[:4] != b"dex\n":
            raise ValueError("not a dex: " + path)
        self.string_ids_size, self.string_ids_off = struct.unpack_from("<II", d, 0x38)
        self.type_ids_size, self.type_ids_off = struct.unpack_from("<II", d, 0x40)
        self.proto_ids_size, self.proto_ids_off = struct.unpack_from("<II", d, 0x48)
        self.field_ids_size, self.field_ids_off = struct.unpack_from("<II", d, 0x50)
        self.method_ids_size, self.method_ids_off = struct.unpack_from("<II", d, 0x58)
        self.class_defs_size, self.class_defs_off = struct.unpack_from("<II", d, 0x60)
        self._s = self._t = self._p = self._m = self._f = None

    # ---- pools -----------------------------------------------------------
    def strings(self):
        if self._s is not None:
            return self._s
        d = self.d
        out = []
        for i in range(self.string_ids_size):
            off = struct.unpack_from("<I", d, self.string_ids_off + 4 * i)[0]
            p = off
            size = 0
            shift = 0
            while True:
                b = d[p]; p += 1
                size |= (b & 0x7F) << shift
                if not (b & 0x80):
                    break
                shift += 7
            end = d.index(b"\x00", p)
            out.append(d[p:end].decode("utf-8", "replace"))
        self._s = out
        return out

    def types(self):
        if self._t is not None:
            return self._t
        st = self.strings()
        d = self.d
        out = []
        for i in range(self.type_ids_size):
            idx = struct.unpack_from("<I", d, self.type_ids_off + 4 * i)[0]
            out.append(st[idx])
        self._t = out
        return out

    def protos(self):
        if self._p is not None:
            return self._p
        d, tps, st = self.d, self.types(), self.strings()
        out = []
        for i in range(self.proto_ids_size):
            shorty_idx, ret_idx, params_off = struct.unpack_from("<III", d, self.proto_ids_off + 12 * i)
            params = []
            if params_off:
                size = struct.unpack_from("<I", d, params_off)[0]
                for k in range(size):
                    t = struct.unpack_from("<H", d, params_off + 4 + 2 * k)[0]
                    params.append(tps[t])
            out.append((st[shorty_idx], tps[ret_idx], params))
        self._p = out
        return out

    def fields(self):
        if self._f is not None:
            return self._f
        d, tps, st = self.d, self.types(), self.strings()
        out = []
        for i in range(self.field_ids_size):
            cidx, tidx, nidx = struct.unpack_from("<HHI", d, self.field_ids_off + 8 * i)
            out.append((tps[cidx], tps[tidx], st[nidx]))
        self._f = out
        return out

    def methods(self):
        if self._m is not None:
            return self._m
        d, tps, st = self.d, self.types(), self.strings()
        protos = self.protos()
        out = []
        for i in range(self.method_ids_size):
            cidx, pidx, nidx = struct.unpack_from("<HHI", d, self.method_ids_off + 8 * i)
            _, ret, params = protos[pidx]
            out.append((tps[cidx], ret, params, st[nidx]))
        self._m = out
        return out

    def mdesc(self, i):
        c, ret, params, name = self.methods()[i]
        return f"{c}->{name}({''.join(params)}){ret}"

    def fdesc(self, i):
        c, t, n = self.fields()[i]
        return f"{c}->{n}:{t}"

    # ---- helpers ---------------------------------------------------------
    @staticmethod
    def uleb(d, p):
        r = 0
        s = 0
        while True:
            b = d[p]; p += 1
            r |= (b & 0x7F) << s
            if not (b & 0x80):
                return r, p
            s += 7

    def class_defs(self):
        d, tps, st = self.d, self.types(), self.strings()
        for i in range(self.class_defs_size):
            base = self.class_defs_off + 32 * i
            (class_idx, access, super_idx, iface_off, src_idx,
             anno_off, class_data_off, static_off) = struct.unpack_from("<IIIIIIII", d, base)
            ifaces = []
            if iface_off:
                n = struct.unpack_from("<I", d, iface_off)[0]
                for k in range(n):
                    ifaces.append(tps[struct.unpack_from("<H", d, iface_off + 4 + 2 * k)[0]])
            yield {"name": tps[class_idx], "access": access,
                   "super": tps[super_idx] if super_idx != 0xFFFFFFFF else None,
                   "interfaces": ifaces,
                   "source": st[src_idx] if src_idx != 0xFFFFFFFF else None,
                   "class_data_off": class_data_off}

    def class_data(self, class_data_off):
        d = self.d
        p = class_data_off
        sf, p = self.uleb(d, p)
        inf, p = self.uleb(d, p)
        dm, p = self.uleb(d, p)
        vm, p = self.uleb(d, p)
        sfields, ifields = [], []
        sidx = 0
        for _ in range(sf):
            diff, p = self.uleb(d, p); acc, p = self.uleb(d, p)
            sidx += diff
            sfields.append((sidx, acc))
        iidx = 0
        for _ in range(inf):
            diff, p = self.uleb(d, p); acc, p = self.uleb(d, p)
            iidx += diff
            ifields.append((iidx, acc))
        dms, vmeths = [], []
        for target, count in ((dms, dm), (vmeths, vm)):
            midx = 0
            for _ in range(count):
                diff, p = self.uleb(d, p)
                acc, p = self.uleb(d, p)
                code_off, p = self.uleb(d, p)
                midx += diff
                target.append((midx, acc, code_off))
        return sfields, ifields, dms, vmeths

    def code_info(self, code_off):
        if not code_off:
            return None
        d = self.d
        regs, ins, outs, tries = struct.unpack_from("<HHHH", d, code_off)
        debug_off, insns_size = struct.unpack_from("<II", d, code_off + 8)
        insns = d[code_off + 16: code_off + 16 + insns_size * 2]
        return {"registers": regs, "ins": ins, "outs": outs, "tries": tries,
                "insns_size": insns_size, "insns": insns}

    # ---- disassembly -----------------------------------------------------
    def disasm(self, ci):
        ins = ci["insns"]
        n = ci["insns_size"]
        p = 0
        out = []
        while p < n:
            off = p
            op = ins[2 * p]
            if op == 0x00 and p + 1 < n:
                sub = ins[2 * p + 1]
                if sub == 0x01:      # packed-switch payload
                    size = struct.unpack_from("<H", ins, 2 * p + 2)[0]
                    p += 2 + size * 2
                    out.append((off, "nop/payload packed-switch (%d entries)" % size))
                    continue
                if sub == 0x02:      # sparse-switch payload
                    size = struct.unpack_from("<H", ins, 2 * p + 2)[0]
                    p += 2 + size * 4
                    out.append((off, "nop/payload sparse-switch (%d entries)" % size))
                    continue
                if sub == 0x03:      # fill-array-data payload
                    ew = struct.unpack_from("<H", ins, 2 * p + 2)[0]
                    size = struct.unpack_from("<I", ins, 2 * p + 4)[0]
                    p += 4 + (size * ew + 1) // 2
                    out.append((off, "nop/payload fill-array-data"))
                    continue
                p += 1
                out.append((off, "nop"))
                continue
            entry = OPCODES.get(op)
            if entry is None:
                out.append((off, f"unknown-op 0x{op:02x}"))
                p += 1
                continue
            name, fmt = entry
            try:
                txt, consumed = self._fmt(name, fmt, ins, p)
            except Exception as exc:            # 截断/未知格式：降级，别中断整轮扫描
                txt, consumed = f"{name} <err {type(exc).__name__}>", 1
            out.append((off, txt))
            p += consumed
        return out

    def _str(self, i):
        s = self.strings()
        return s[i] if 0 <= i < len(s) else "?"

    def _typ(self, i):
        t = self.types()
        return t[i] if 0 <= i < len(t) else "?"

    def _fmt(self, name, fmt, ins, p):
        base = 2 * p
        b = ins[base: base + 16]

        def u16(o):
            if base + o + 2 > len(ins):
                return 0
            return struct.unpack_from("<H", ins, base + o)[0]

        def s16(o):
            if base + o + 2 > len(ins):
                return 0
            return struct.unpack_from("<h", ins, base + o)[0]

        def u32(o):
            if base + o + 4 > len(ins):
                return 0
            return struct.unpack_from("<I", ins, base + o)[0]

        def s32(o):
            if base + o + 4 > len(ins):
                return 0
            return struct.unpack_from("<i", ins, base + o)[0]

        if fmt == "10x":
            return name, 1
        if fmt == "12x":
            x = b[1]
            return f"{name} v{x & 0xF}, v{(x >> 4) & 0xF}", 1
        if fmt == "11n":
            x = b[1]
            lit = (x >> 4) & 0xF
            if lit & 0x8:
                lit -= 16
            return f"{name} v{x & 0xF}, #{lit}", 1
        if fmt == "11x":
            return f"{name} v{b[1]}", 1
        if fmt == "10t":
            off = b[1] if b[1] < 0x80 else b[1] - 0x100
            return f"{name} {off:+d}", 1
        if fmt == "20t":
            return f"{name} {s16(2):+d}", 2
        if fmt == "22x":
            return f"{name} v{b[1]}, v{u16(2)}", 2
        if fmt == "21t":
            return f"{name} v{b[1]}, {s16(2):+d}", 2
        if fmt == "21s":
            return f"{name} v{b[1]}, #{s16(2)}", 2
        if fmt == "21h":
            return f"{name} v{b[1]}, #{u16(2) << 48:#x}", 2
        if fmt == "21c":
            idx = u16(2)
            aa = b[1]
            if name == "const-string":
                return f"{name} v{aa}, string@{idx} \"{self._str(idx)}\"", 2
            if name == "const-string/jumbo":
                idx = u32(2)
                return f"{name} v{aa}, string@{idx} \"{self._str(idx)}\"", 3
            if name in ("const-class", "check-cast", "new-instance"):
                return f"{name} v{aa}, type@{idx} {self._typ(idx)}", 2
            if name == "const-method-type":
                sc, ret, params = self.protos()[idx]
                return f"{name} v{aa}, proto@{idx} ({''.join(params)}){ret}", 2
            if name.startswith(("sget", "sput", "iget", "iput")):
                return f"{name} v{aa}, field@{idx} {self.fdesc(idx)}", 2
            return f"{name} v{aa}, kind@{idx}", 2
        if fmt == "31c":
            idx = u32(2)
            aa = b[1]
            if name.startswith("const-string"):
                return f"{name} v{aa}, string@{idx} \"{self._str(idx)}\"", 3
            return f"{name} v{aa}, kind@{idx}", 3
        if fmt == "31i":
            val = s32(2)
            return f"{name} v{b[1]}, #0x{val & 0xFFFFFFFF:08x}", 3
        if fmt == "31t":
            return f"{name} v{b[1]}, {s32(2):+d}", 3
        if fmt == "32x":
            return f"{name} v{u16(2)}, v{u16(4)}", 3
        if fmt == "51l":
            if base + 10 > len(ins):
                return f"{name} <truncated>", 1
            val = struct.unpack_from("<q", ins, base + 2)[0]
            return f"{name} v{b[1]}, #{val}", 5
        if fmt == "23x":
            # bytewise: A=byte1, B=byte2, C=byte3 (verified against dexdump + array-index semantics)
            return f"{name} v{b[1]}, v{b[2]}, v{b[3]}", 2
        if fmt == "22b":
            # A=byte1(low nibble), B=byte2, literal=byte3 signed
            lit = b[3] if b[3] < 0x80 else b[3] - 0x100
            return f"{name} v{b[1] & 0xF}, v{b[2]}, #{lit}", 2
        if fmt == "22t":
            x = b[1]
            return f"{name} v{x & 0xF}, v{(x >> 4) & 0xF}, {s16(2):+d}", 2
        if fmt == "22s":
            x = b[1]
            return f"{name} v{x & 0xF}, v{(x >> 4) & 0xF}, #{s16(2)}", 2
        if fmt == "22c":
            x = b[1]
            idx = u16(2)
            if name in ("instance-of", "new-array"):
                return f"{name} v{x & 0xF}, v{(x >> 4) & 0xF}, type@{idx} {self._typ(idx)}", 2
            return f"{name} v{x & 0xF}, v{(x >> 4) & 0xF}, field@{idx} {self.fdesc(idx)}", 2
        if fmt in ("35c", "3rc"):
            if fmt == "35c":
                count = (b[1] >> 4) & 0xF
                G = b[1] & 0xF
                u2 = u16(4)
                regs = [u2 & 0xF, (u2 >> 4) & 0xF, (u2 >> 8) & 0xF, (u2 >> 12) & 0xF, G][:count]
                idx = u16(2)
            else:
                count = b[1]
                first = u16(4)
                regs = [first + i for i in range(count)]
                idx = u16(2)
            rs = ", ".join(f"v{r}" for r in regs)
            if name.startswith("filled-new-array"):
                return f"{name} {{{rs}}}, type@{idx} {self.types()[idx]}", 3
            if name.startswith("invoke-custom"):
                return f"{name} {{{rs}}}, call_site@{idx}", 3
            if name.startswith("invoke-polymorphic"):
                sc, ret, params = self.protos()[idx]
                return f"{name} {{{rs}}}, proto@{idx} ({''.join(params)}){ret}", 3
            return f"{name} {{{rs}}}, meth@{idx} {self.mdesc(idx)}", 3
        if fmt == "45cc":
            count = (b[1] >> 4) & 0xF
            G = b[1] & 0xF
            u2 = u16(4)
            regs = [u2 & 0xF, (u2 >> 4) & 0xF, (u2 >> 8) & 0xF, (u2 >> 12) & 0xF, G][:count]
            rs = ", ".join(f"v{r}" for r in regs)
            sc, ret, params = self.protos()[u16(2)]
            return f"{name} {{{rs}}}, proto@{u16(2)}, meth@{u16(6)} {self.mdesc(u16(6))}", 4
        if fmt == "30t":
            # goto/32: op + 32-bit signed branch offset (3 code units)
            return f"{name} {s32(2):+d}", 3
        if fmt == "4rcc":
            count = b[1]
            first = u16(4)
            regs = [first + i for i in range(count)]
            rs = ", ".join(f"v{r}" for r in regs)
            sc, ret, params = self.protos()[u16(2)]
            return f"{name} {{{rs}}}, proto@{u16(2)}, meth@{u16(6)} {self.mdesc(u16(6))}", 4
        return f"{name} ??fmt {fmt}", 1


# --------------------------------------------------------------------------
# commands
# --------------------------------------------------------------------------
def iter_dexes(path, all_dex=False):
    if os.path.isdir(path):
        files = [os.path.join(path, f) for f in sorted(os.listdir(path)) if f.endswith(".dex")]
        if not all_dex:
            files = files[:1]
        return files
    return [path]


def cmd_classes(args):
    rx = re.compile(args.pattern) if args.pattern != "-" else None
    for fp in iter_dexes(args.dexpath, args.all_dex):
        dx = Dex(fp)
        base = os.path.basename(fp)
        for cd in dx.class_defs():
            if rx and not rx.search(cd["name"]):
                continue
            print(f"{base}\t{cd['name']}\textends {cd['super']}\t"
                  f"impl={','.join(cd['interfaces'])}\tsrc={cd['source']}")


def dump_class(dx, cdesc, bytecode=True):
    out = []
    for cd in dx.class_defs():
        if cd["name"] != cdesc:
            continue
        out.append(f"CLASS {cd['name']}")
        out.append(f"  access  : {accs(cd['access'])}")
        out.append(f"  extends : {cd['super']}")
        out.append(f"  impl    : {', '.join(cd['interfaces']) or '-'}")
        out.append(f"  source  : {cd['source']}")
        sfields, ifields, dms, vms = dx.class_data(cd["class_data_off"])
        for tag, fl in (("static", sfields), ("instance", ifields)):
            for idx, acc in fl:
                c, t, n = dx.fields()[idx]
                out.append(f"  FIELD {tag} {accs(acc)} {t} {n}")
        for tag, ml in (("direct", dms), ("virtual", vms)):
            for idx, acc, code_off in ml:
                mcls, ret, params, mname = dx.methods()[idx]
                sig = f"({''.join(params)}){ret}"
                out.append("")
                out.append(f"  METHOD {tag} {accs(acc)} {mname}{sig}   // {mcls}")
                if bytecode and code_off:
                    ci = dx.code_info(code_off)
                    out.append(f"    registers={ci['registers']} ins={ci['ins']} outs={ci['outs']} "
                               f"insns={ci['insns_size']}")
                    for off, txt in dx.disasm(ci):
                        out.append(f"    {off:04x}: {txt}")
        return "\n".join(out)
    return None


def cmd_class(args):
    dx = Dex(args.dexfile)
    txt = dump_class(dx, args.descriptor, bytecode=not args.no_bytecode)
    if txt is None:
        print(f"NOT FOUND: {args.descriptor}", file=sys.stderr)
        sys.exit(2)
    print(txt)


def cmd_sigs(args):
    dx = Dex(args.dexfile)
    for cd in dx.class_defs():
        if cd["name"] != args.descriptor:
            continue
        sfields, ifields, dms, vms = dx.class_data(cd["class_data_off"])
        for idx, acc in sfields:
            c, t, n = dx.fields()[idx]
            print(f"FIELD static {accs(acc)} {t} {n}")
        for idx, acc in ifields:
            c, t, n = dx.fields()[idx]
            print(f"FIELD instance {accs(acc)} {t} {n}")
        for tag, ml in (("direct", dms), ("virtual", vms)):
            for idx, acc, co in ml:
                mcls, ret, params, mname = dx.methods()[idx]
                print(f"METHOD {tag} {accs(acc)} {mname}({''.join(params)}){ret}")


def cmd_xref(args):
    rx = re.compile(args.pattern)
    for fp in iter_dexes(args.dexpath, args.all_dex):
        dx = Dex(fp)
        base = os.path.basename(fp)
        for cd in dx.class_defs():
            if not cd["class_data_off"]:
                continue
            sfields, ifields, dms, vms = dx.class_data(cd["class_data_off"])
            for tag, ml in (("direct", dms), ("virtual", vms)):
                for idx, acc, code_off in ml:
                    if not code_off:
                        continue
                    ci = dx.code_info(code_off)
                    if ci is None:
                        continue
                    owner = dx.methods()[idx]
                    own_sig = f"{cd['name']}->{owner[3]}({''.join(owner[2])}){owner[1]}"
                    for off, txt in dx.disasm(ci):
                        m = re.search(r"meth@(\d+) ", txt)
                        if not m:
                            continue
                        tgt = dx.mdesc(int(m.group(1)))
                        if rx.search(tgt):
                            print(f"{base} {own_sig}\n    {off:04x}: {txt}")


def cmd_strings(args):
    rx = re.compile(args.pattern)
    for fp in iter_dexes(args.dexpath, args.all_dex):
        dx = Dex(fp)
        for i, s in enumerate(dx.strings()):
            if rx.search(s):
                print(f"{os.path.basename(fp)}\tstring@{i}\t{s}")


def cmd_consts(args):
    rx = re.compile(args.pattern)
    for fp in iter_dexes(args.dexpath, args.all_dex):
        dx = Dex(fp)
        base = os.path.basename(fp)
        for cd in dx.class_defs():
            if not cd["class_data_off"]:
                continue
            sfields, ifields, dms, vms = dx.class_data(cd["class_data_off"])
            for tag, ml in (("direct", dms), ("virtual", vms)):
                for idx, acc, code_off in ml:
                    if not code_off:
                        continue
                    ci = dx.code_info(code_off)
                    if ci is None:
                        continue
                    owner = dx.methods()[idx]
                    own_sig = f"{cd['name']}->{owner[3]}({''.join(owner[2])}){owner[1]}"
                    for off, txt in dx.disasm(ci):
                        m = re.search(r'string@(\d+) "(.*)"$', txt)
                        if m and rx.search(m.group(2)):
                            print(f"{base}\t{own_sig}\t{off:04x}\t\"{m.group(2)}\"")


def cmd_impls(args):
    """Classes whose superclass or interface list matches the regex."""
    rx = re.compile(args.pattern)
    for fp in iter_dexes(args.dexpath, args.all_dex):
        dx = Dex(fp)
        base = os.path.basename(fp)
        for cd in dx.class_defs():
            sup = cd["super"] or ""
            if rx.search(sup) or any(rx.search(i) for i in cd["interfaces"]):
                print(f"{base}\t{cd['name']}\textends {sup}\timpl={','.join(cd['interfaces'])}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out")
    ap.add_argument("--all-dex", action="store_true")
    ap.add_argument("--no-bytecode", action="store_true")
    sub = ap.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("classes"); p.add_argument("dexpath"); p.add_argument("pattern")
    p = sub.add_parser("class"); p.add_argument("dexfile"); p.add_argument("descriptor")
    p = sub.add_parser("sigs"); p.add_argument("dexfile"); p.add_argument("descriptor")
    p = sub.add_parser("xref"); p.add_argument("dexpath"); p.add_argument("pattern")
    p = sub.add_parser("strings"); p.add_argument("dexpath"); p.add_argument("pattern")
    p = sub.add_parser("consts"); p.add_argument("dexpath"); p.add_argument("pattern")
    p = sub.add_parser("impls"); p.add_argument("dexpath"); p.add_argument("pattern")

    args = ap.parse_args()
    fn = {"classes": cmd_classes, "class": cmd_class, "sigs": cmd_sigs,
          "xref": cmd_xref, "strings": cmd_strings, "consts": cmd_consts,
          "impls": cmd_impls}[args.cmd]
    if args.out:
        with open(args.out, "w", encoding="utf-8") as fh:
            old = sys.stdout
            sys.stdout = fh
            try:
                fn(args)
            finally:
                sys.stdout = old
        print(f"wrote {args.out}")
    else:
        fn(args)


if __name__ == "__main__":
    main()
