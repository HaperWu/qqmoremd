#!/usr/bin/env python3
"""calib_35c -- derive the exact Format 35c / 3rc register encoding from dexdump text.

The dexdump text is ground truth: it prints the raw 16-bit code units (in file
byte order) together with the human-readable register list and the method index.
This script solves for the bit layout instead of relying on memory.

Outputs:
  * the (unit0 bits 8-11, unit0 bits 12-15, unit2 nibble) -> printed-register
    relation for a large sample of real instructions
  * a verdict that tools/listbg/dxdis.py can be checked against
"""
import re
import struct
import sys
from collections import Counter

LINE = re.compile(
    r"^(?P<addr>[0-9a-f]+): (?P<words>(?:[0-9a-f]{4} )+?)\s*\|(?P<off>[0-9a-f]+): "
    r"(?P<insn>invoke-[a-z/]+) \{(?P<regs>[^}]*)\}, .*?method@(?P<mi>[0-9a-f]+)")


def words_to_units(ws):
    """'7220 8288 2100' -> [(0x72,0x20), (0x82,0x88), (0x21,0x00)]  (file byte order)"""
    out = []
    for w in ws.split():
        b = bytes.fromhex(w)
        out.append((b[0], b[1]))
    return out


def main(path, limit=400000):
    stats = Counter()
    bad = 0
    n = 0
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            m = LINE.match(line)
            if not m:
                continue
            units = words_to_units(m.group("words"))
            if len(units) != 3:
                continue
            u0, u1, u2 = units
            op = u0[0]
            u0val = u0[1] | (u0[0] << 8)          # little-endian 16-bit value
            mid = u1[1] | (u1[0] << 8)            # method index
            u2val = u2[1] | (u2[0] << 8)
            regs = [r.strip() for r in m.group("regs").split(",") if r.strip()]
            if mid != int(m.group("mi"), 16):
                bad += 1
                continue
            n += 1
            # candidate layouts
            cnt_hi = (u0val >> 12) & 0xF           # unit0 bits 12-15
            g_lo = (u0val >> 8) & 0xF              # unit0 bits 8-11
            C = u2val & 0xF
            D = (u2val >> 4) & 0xF
            E = (u2val >> 8) & 0xF
            F = (u2val >> 12) & 0xF
            print_regs = [int(r[1:]) for r in regs]
            for label, cand in (
                ("count=u0[12:15],first", [C, D, E, F, g_lo][:cnt_hi]),
                ("count=u0[12:15],last", [C, D, E, F, g_lo][-cnt_hi:] if cnt_hi else []),
                ("count=len,first", [C, D, E, F, g_lo][:len(print_regs)]),
                ("count=len,last", [C, D, E, F, g_lo][-len(print_regs):] if print_regs else []),
            ):
                if cand == print_regs:
                    stats[label] += 1
            stats["total"] += 1
            stats["nregs=%d" % len(print_regs)] += 1
            if n >= limit:
                break
    print("matched:", n, " method-index mismatches:", bad)
    for k, v in stats.most_common():
        print(f"  {k:32s} {v}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "/tmp/qqwork/dexdump_classes3.txt")
