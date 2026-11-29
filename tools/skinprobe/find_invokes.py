#!/usr/bin/env python3
"""READ-ONLY: find every call site of a method signature across all QQ dex files.

Usage
  python3 find_invokes.py --name tint --param '(Landroid/graphics/Paint;Ljava/lang/String;)V'
  python3 find_invokes.py --owner 'Lcom/tencent/theme/SkinEngine;' --name loadDrawable

Prints one line per call site:
  <dex>  <caller class>.<method>(<desc>)   -> <target owner>-><name><proto>  [xN]
"""
import argparse
import os
import sys

sys.path.insert(0, "/tmp/qqwork")
import refscan  # noqa: E402
from refscan import Dex  # noqa: E402

DEXDIR = os.environ.get(
    "QQ_DEXDIR",
    "/home/haper/Documents/deepseek-harness/ModernQQ/.apk/dex",
)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dex-dir", default=DEXDIR)
    ap.add_argument("--name", default=None)
    ap.add_argument("--owner", default=None)
    ap.add_argument("--param", default=None, help="exact param list, e.g. (Landroid/graphics/Paint;)")
    ap.add_argument("--max", type=int, default=400)
    a = ap.parse_args()

    files = sorted(
        (f for f in os.listdir(a.dex_dir) if f.endswith(".dex")),
        key=lambda f: (len(f), f),
    )
    total = 0
    for fn in files:
        path = os.path.join(a.dex_dir, fn)
        try:
            d = Dex(path)
        except Exception as exc:  # pragma: no cover
            print("skip %s: %r" % (fn, exc))
            continue
        mids = d.method_ids()
        targets = {}
        for idx, (owner, name, ret, params) in enumerate(mids):
            if a.name and name != a.name:
                continue
            if a.owner and owner != a.owner:
                continue
            if a.param is not None:
                want = a.param
                got = "(" + "".join(params) + ")"
                if got != want:
                    continue
            targets[idx] = (owner, name, ret, params)
        if not targets:
            continue
        for cname, _super, _src, methods in d.class_defs():
            for midx, acc, code_off in methods:
                if not code_off:
                    continue
                try:
                    calls = refscan.code_item_calls(d, code_off, None)
                except Exception:
                    continue
                hits = [c for c in calls if c in targets]
                if not hits:
                    continue
                owner, name, ret, params = mids[midx]
                for h in hits:
                    total += 1
                    if total > a.max:
                        print("... (truncated at --max)")
                        return
                    t = targets[h]
                    print("%-10s %s.%s(%s)%s  ->  %s->%s(%s)%s" % (
                        fn, cname, name, "".join(params), ret,
                        t[0], t[1], "".join(t[2]), t[3]))
    print("total call sites:", total)


if __name__ == "__main__":
    main()
