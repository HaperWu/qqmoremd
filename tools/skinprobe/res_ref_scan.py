#!/usr/bin/env python3
"""READ-ONLY: scan the obfuscated `r/` resource tree of an unpacked APK for
resource-ID references (binary XML attribute values) and for resource names.

Resource references inside Android binary XML are stored as int32 attribute
values, NOT as text, so a plain `grep` for the hex id finds nothing.
This script decodes every XML and looks for both forms.

Usage:
  python3 res_ref_scan.py --root /tmp/qqwork/apkx/r --id 0x7f083d97 --id 0x7f0612d4
  python3 res_ref_scan.py --root /tmp/qqwork/apkx/r --name qui_bg_nav_primary
"""
import argparse
import os
import sys

sys.path.insert(0, "/tmp/qqwork")
import axml  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", required=True)
    ap.add_argument("--id", action="append", default=[],
                    help="hex resource id, e.g. 0x7f083d97")
    ap.add_argument("--name", action="append", default=[],
                    help="resource file name fragment")
    ap.add_argument("--max-hits", type=int, default=60)
    a = ap.parse_args()

    ids = [int(x, 16) for x in a.id]
    idmap = {v: k for k, v in zip(a.id, ids)}
    hits = {i: [] for i in ids}
    namehits = {n: [] for n in a.name}
    scanned = 0
    failed = 0

    for dirpath, _dirs, files in os.walk(a.root):
        for fn in files:
            if not fn.endswith(".xml"):
                continue
            p = os.path.join(dirpath, fn)
            rel = os.path.relpath(p, a.root)
            try:
                with open(p, "rb") as f:
                    data = f.read()
                text = "\n".join(axml.decode(data))
            except Exception:
                failed += 1
                continue
            scanned += 1
            low = text.lower()
            for i in ids:
                dec = str(i)
                hexs = ("0x%08x" % i)
                # references are printed as @0x7F0612D4 by axml.fmt_value
                if hexs in low or (">%s<" % dec) in text:
                    hits[i].append(rel)
            for n in a.name:
                if n in text:
                    namehits[n].append(rel)

    print("scanned xml files:", scanned, "failed:", failed)
    for i in ids:
        print("id %s -> %d hits" % (idmap[i], len(hits[i])))
        for h in hits[i][:a.max_hits]:
            print("   ", h)
    for n, lst in namehits.items():
        print("name %r -> %d hits" % (n, len(lst)))
        for h in lst[:a.max_hits]:
            print("   ", h)


if __name__ == "__main__":
    main()
