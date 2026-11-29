#!/usr/bin/env python3
"""Slice a class (and its inner classes) out of a dexdump text dump into a standalone file.

Usage:  extract_class.py <dexdump.txt> <ClassDescriptor> [-i] [-o outfile]

The dexdump text format from `dexdump -d` prints one block per class, starting with
"  Class descriptor  : 'L...;'" and ending right before the next
"  Class descriptor  :" line (or EOF).  We preserve the byte-exact dexdump text.
"""
import sys, os, re, argparse

DESC_RE = re.compile(r"^  Class descriptor\s+: '(.+)'")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dump")
    ap.add_argument("descriptor")
    ap.add_argument("-i", "--inner", action="store_true", help="also include inner classes")
    ap.add_argument("-o", "--out")
    args = ap.parse_args()

    with open(args.dump, "r", encoding="utf-8", errors="replace") as f:
        lines = f.read().split("\n")

    starts = []
    for i, ln in enumerate(lines):
        m = DESC_RE.match(ln)
        if m:
            starts.append((i, m.group(1)))

    out = []
    for idx, (i, desc) in enumerate(starts):
        end = starts[idx + 1][0] if idx + 1 < len(starts) else len(lines)
        target = desc == args.descriptor
        if args.inner and desc.startswith(args.descriptor + "$"):
            target = True
        if target:
            out.append("\n".join(lines[i:end]))

    if not out:
        print(f"NOT FOUND: {args.descriptor} in {args.dump}", file=sys.stderr)
        sys.exit(2)

    text = "\n".join(out)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as fh:
            fh.write(text)
        print(f"wrote {args.out} ({len(text)} bytes, {text.count(chr(10))} lines)")
    else:
        sys.stdout.write(text)

if __name__ == "__main__":
    main()
