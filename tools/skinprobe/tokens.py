#!/usr/bin/env python3
"""导出 QQ QUI token 短名表，并标出模块 qq_token_roles.json 的覆盖情况。

用途：
  1) 确认「运行期 token map 的 key 形态」（短名：去掉 qui_common_/qui_button_/qui_ 前缀与 .xml 后缀）；
  2) 检查模块的 qq_token_roles.json 是否覆盖了某个 token（没覆盖 = 该 token 不会被换肤）；
  3) 找出「颜色被烘焙进 r/ 树资源」的高风险 token（如 bg_nav_primary -> 9-patch）。

用法：
  python3 tools/skinprobe/tokens.py [--apk .apk/qq-9.3.85.apk]
                                   [--roles app/src/main/assets/qq_token_roles.json]
                                   [--theme 1001]
                                   [--only-missing]
"""
import argparse
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))


def strip_prefix(key: str) -> str:
    """复刻 com.tencent.mobileqq.vas.theme.api.QUIUtil.filterQUIPrefix 的语义。"""
    if key.endswith(".xml"):
        key = key[:-4]
    if key.startswith("qui_common_"):
        return key[len("qui_common_"):]
    if key.startswith("qui_button_"):
        return key[len("qui_button_"):]
    if key.startswith("qui_"):
        return key[len("qui_"):]
    return key


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", default=os.path.join(ROOT, ".apk"), help="解压后的 APK 根目录（含 assets/ res/）")
    ap.add_argument("--roles", default=os.path.join(ROOT, "app", "src", "main", "assets", "qq_token_roles.json"))
    ap.add_argument("--theme", default="1001", help="qui_token_config.json 的主题键，默认 1001（默认模式）")
    ap.add_argument("--only-missing", action="store_true", help="只打印模块没覆盖的 token")
    args = ap.parse_args()

    cfg_path = os.path.join(args.apk, "assets", "qui_token_config.json")
    if not os.path.isfile(cfg_path):
        print("找不到 %s" % cfg_path, file=sys.stderr)
        return 2
    cfg = json.load(open(cfg_path, encoding="utf-8"))

    roles = {}
    if os.path.isfile(args.roles):
        roles = json.load(open(args.roles, encoding="utf-8"))

    theme = cfg.get(args.theme)
    if theme is None:
        print("主题 %s 不存在，可选：%s" % (args.theme, ", ".join(cfg.keys())), file=sys.stderr)
        return 2
    colors = theme.get("color", {})

    missing = []
    print("# theme %s (%s) — %d tokens" % (args.theme, theme.get("desc", ""), len(colors)))
    print("%-46s %-10s %-22s" % ("short-name", "value", "role"))
    for raw, val in colors.items():
        short = strip_prefix(raw)
        role = roles.get(short)
        if role is None:
            missing.append((short, raw, val))
            if not args.only_missing:
                print("%-46s %-10s %-22s" % (short, val, "-"))
        else:
            if args.only_missing:
                continue
            print("%-46s %-10s %-22s" % (short, val, role))

    print("")
    print("总 token: %d / 模块已覆盖: %d / 缺失: %d"
          % (len(colors), len(colors) - len(missing), len(missing)))
    if missing:
        print("缺失清单（这些 token 不会被模块换肤）：")
        for short, raw, val in missing:
            print("  %-44s raw=%-44s %s" % (short, raw, val))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
