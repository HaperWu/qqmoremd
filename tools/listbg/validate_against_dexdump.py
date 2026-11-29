#!/usr/bin/env python3
"""Validate tools/listbg/dxdis.py against `dexdump` ground truth.

For one class present in a dexdump text dump, compare the instruction stream
produced by dxdis with the one printed by dexdump, after normalising the
purely cosmetic differences (branch target rendering, literal rendering,
method-reference separator).

Usage:
  python3 validate_against_dexdump.py <dexdump.txt> <dexfile> <class-descriptor>
"""
import re
import struct
import sys
from collections import Counter

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import dxdis as X  # noqa: E402


def dexdump_block(path, target):
    cur = None
    buf = []
    with open(path, errors="replace") as f:
        for line in f:
            s = line.strip()
            if s.startswith("Class descriptor"):
                if cur == target:
                    break
                cur = s.split(":", 1)[1].strip().strip("'")
                buf = []
            else:
                buf.append(line.rstrip())
    return buf


BRANCH = {"goto", "goto/16", "goto/32", "if-eq", "if-ne", "if-lt", "if-ge", "if-gt",
          "if-le", "if-eqz", "if-nez", "if-ltz", "if-gez", "if-gtz", "if-lez"}


def norm(t, off):
    t = re.sub(r"\s+", " ", t)
    rawhex = None
    m = re.search(r"// #([0-9a-f]{1,16})\b", t)
    if m:
        rawhex = m.group(1)
    t = re.sub(r"//.*$", "", t).strip()
    t = t.replace("->", ".")
    # canonical method reference: Lowner;.name:(args)ret
    t = re.sub(r"L([^;]+);\.([A-Za-z0-9_$<>]+)\(([^)]*)\)(.*)$",
               r"L\1;.\2:(\3)\4", t)
    for pat in (r"meth@\d+ ", r"kind@\d+ ", r"string@\d+ ", r"type@\d+ ", r"field@\d+ ",
                r"proto@\d+ "):
        t = re.sub(pat, "", t)
    # literal normalisation: keep only the raw hex / decimal
    t = re.sub(r"#int ", "#", t)
    t = re.sub(r"#float ", "#", t)
    t = re.sub(r"#double ", "#", t)
    t = re.sub(r"^const v(\d+), #(-?\d+\.\d+e[+-]?\d+)$",
               lambda m: "const v%s, #%s" % (m.group(1), m.group(2)), t)
    t = re.sub(r"^const v(\d+), #(-?\d+)$",
               lambda m: "const v%s, #%d" % (m.group(1), int(m.group(2))), t)
    # const literal: canonicalise to the raw 32-bit hex on both sides.
    # dexdump renders some 32-bit constants as float ("#5.80053e-41"), dxdis as hex.
    m = re.match(r"^const v(\d+), #(.*)$", t)
    if m:
        lit = m.group(2)
        if re.fullmatch(r"-?\d+\.\d+e[+-]?\d+", lit):
            if rawhex:                 # dexdump 的 float 打印会丢低位，用注释里的原始 hex
                lit = rawhex.rjust(8, "0")
            else:
                bits = struct.unpack("<i", struct.pack("<f", float(lit)))[0]
                lit = "%08x" % (bits & 0xFFFFFFFF)
        elif re.fullmatch(r"(?:0x)?[0-9a-f]{1,8}", lit):
            lit = "%08x" % int(lit, 16)
        elif re.fullmatch(r"-?\d+", lit):
            lit = "%08x" % (int(lit) & 0xFFFFFFFF)
        t = "const v%s, #%s" % (m.group(1), lit)
    # const/high16: dexdump 打印 32 位部分，dxdis 打印左移 48 位后的 64 位值
    m = re.match(r"^const/high16 v(\d+), #(.*)$", t)
    if m:
        lit = m.group(2)
        try:
            if re.fullmatch(r"\d+", lit):
                v = int(lit)
            elif re.fullmatch(r"(?:0x)?[0-9a-fA-F]{1,16}", lit):
                v = int(lit, 16) >> 32
            else:
                v = 0
        except ValueError:
            v = 0
        t = "const/high16 v%s, #%08x" % (m.group(1), v & 0xFFFFFFFF)
    # branch targets: dxdis prints relative decimal, dexdump absolute hex
    m = re.match(r"^(\S+) (.*?), ([+-][0-9]+)$", t)
    if m and m.group(1) in BRANCH:
        t = "%s %s, %04x" % (m.group(1), m.group(2), off + int(m.group(3)))
    m = re.match(r"^(\S+) ([0-9a-f]{4})$", t)
    if m and m.group(1) in BRANCH:
        t = "%s %04x" % (m.group(1), int(m.group(2), 16))
    m = re.match(r"^(goto|goto/16|goto/32) ([+-][0-9]+)$", t)
    if m:
        t = "%s %04x" % (m.group(1), off + int(m.group(2)))
    return t


def main():
    ddx, dexfile, target = sys.argv[1], sys.argv[2], sys.argv[3]
    block = dexdump_block(ddx, target)
    ddins = []
    for line in block:
        m = re.search(r"\|([0-9a-f]{4}): (.*)$", line)
        if m:
            ddins.append((int(m.group(1), 16), m.group(2).strip()))
    dx = X.Dex(dexfile)
    mine = []
    for cd in dx.class_defs():
        if cd["name"] != target:
            continue
        _, _, dms, vms = dx.class_data(cd["class_data_off"])
        for ml in (dms, vms):
            for idx, acc, co in ml:
                if not co:
                    continue
                ci = dx.code_info(co)
                for off, txt in dx.disasm(ci):
                    mine.append((off, txt))
    a = Counter(norm(t, o) for o, t in ddins)
    b = Counter(norm(t, o) for o, t in mine)
    diff = (a - b) + (b - a)
    print(f"class      : {target}")
    print(f"dexdump    : {len(ddins)} instructions")
    print(f"dxdis      : {len(mine)} instructions")
    print(f"differences: {len(diff)}")
    for k, v in list(diff.items())[:40]:
        print(f"   {v:3d}  {k}")
    return 0 if not diff else 1


if __name__ == "__main__":
    sys.exit(main())
