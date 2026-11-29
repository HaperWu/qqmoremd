#!/usr/bin/env python3
"""Extract one class's authoritative disassembly from a dex using Android SDK dexdump.

Usage:
  python3 tools/listbg/ddump.py <dexfile> <ClassDescriptor>      # e.g. Lcom/tencent/Foo;
  python3 tools/listbg/ddump.py <dexfile> --grep <substring>      # list classes whose descriptor matches
"""
import os, subprocess, sys, tempfile

DEXDUMP = "/home/haper/android-sdk/build-tools/36.1.0/dexdump"
CACHE = "/tmp/qqwork/ddump_cache"

def dump(dex):
    os.makedirs(CACHE, exist_ok=True)
    base = os.path.basename(dex)
    out = os.path.join(CACHE, base + ".txt")
    if not os.path.exists(out) or os.path.getmtime(out) < os.path.getmtime(dex):
        with open(out, "w") as f:
            subprocess.run([DEXDUMP, "-d", dex], stdout=f, stderr=subprocess.DEVNULL, check=True)
    return out

def iter_classes(path):
    """Yield (descriptor, [lines]) blocks from a dexdump text file."""
    cur = None
    buf = []
    with open(path, errors="replace") as f:
        for line in f:
            s = line.rstrip("\n")
            t = s.strip()
            if t.startswith("Class descriptor  :"):
                if cur is not None:
                    yield cur, buf
                cur = t.split(":", 1)[1].strip().strip("'")
                buf = []
            elif cur is not None:
                buf.append(s)
    if cur is not None:
        yield cur, buf

def main():
    dex = sys.argv[1]
    path = dump(dex)
    if sys.argv[2] == "--grep":
        pat = sys.argv[3]
        for desc, buf in iter_classes(path):
            if pat in desc:
                print(desc)
        return
    want = sys.argv[2]
    found = False
    for desc, buf in iter_classes(path):
        if desc == want:
            print("\n".join(buf))
            found = True
    if not found:
        print("NOT FOUND in %s" % dex, file=sys.stderr)

if __name__ == "__main__":
    main()
