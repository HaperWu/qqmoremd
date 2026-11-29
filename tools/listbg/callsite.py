#!/usr/bin/env python3
"""Find call sites of a method pattern inside a dexdump text dump and report the enclosing method.

Usage: python3 tools/listbg/callsite.py <dexdump.txt> <regex-of-called-method> [class-filter-regex]
"""
import re, sys

path = sys.argv[1]
pat = re.compile(sys.argv[2])
clsfilter = re.compile(sys.argv[3]) if len(sys.argv) > 3 else None

cur = None
curline = 0
with open(path, errors="replace") as f:
    for i, line in enumerate(f, 1):
        m = re.match(r"^([0-9a-f]+):\s+\|\[[0-9a-f]+\]\s+(\S+)", line)
        if m:
            cur = (m.group(2), i)
            continue
        if pat.search(line) and cur:
            if clsfilter and not clsfilter.search(cur[0]):
                continue
            print("%s:%d  %s\n     %s" % (path, i, cur[0], line.rstrip()))
