#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生成 app/src/main/assets/qq_token_roles.json —— QQ QUI token -> ModernQQ 角色 映射表。

用法:
    python3 tools/build_token_roles.py                 # 用仓库内的 qq_skin_map.json 生成
    python3 tools/build_token_roles.py --qq-apk path.apk   # 额外用 APK 统计覆盖率(可选)

数据来源(两层):
  1. 基线层: app/src/main/assets/qq_skin_map.json 的 id_roles —— 取资源名以 qui_ 开头
     且 role 有效的条目(剥离 "color/" 前缀), 映射到 QQ 运行期 token 名。
  2. 覆盖层: 下面 OVERRIDE_RULES —— 人工校准过的 token -> 角色 对应关系,
     优先级高于基线层(QQ 自绘层的颜色语义比资源表更明确)。

键名统一做 prefix 归一化, 规则与 QQ 的 QUIUtil.filterQUIPrefix 完全一致:
    含 "qui_common_" -> 去掉全部 "qui_common_"
    否则含 "qui_button_" -> 去掉全部 "qui_"
    最后去掉 ".xml"
所以 "qui_common_brand_standard" -> "brand_standard",
   "qui_button_text_primary_default" -> "button_text_primary_default"。

脚本可重复执行, 输出幂等(键排序 + UTF-8 不转义)。
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SKIN_MAP = os.path.join(ROOT, "app", "src", "main", "assets", "qq_skin_map.json")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "qq_token_roles.json")

QQ_VERSION = "9.3.85"

# --------------------------------------------------------------------------
# QQ 9.3.85 assets/qui_token_config.json  mode 1001 的 181 个 token 名
# --------------------------------------------------------------------------
QQ_TOKENS = [
    "qui_button_bg_error_default",
    "qui_button_bg_error_disable",
    "qui_button_bg_error_pressed",
    "qui_button_bg_ghost_default",
    "qui_button_bg_ghost_disable",
    "qui_button_bg_ghost_pressed",
    "qui_button_bg_primary_default",
    "qui_button_bg_primary_disable",
    "qui_button_bg_primary_outline_default",
    "qui_button_bg_primary_outline_disable",
    "qui_button_bg_primary_outline_pressed",
    "qui_button_bg_primary_pressed",
    "qui_button_bg_secondary_default",
    "qui_button_bg_secondary_disable",
    "qui_button_bg_secondary_pressed",
    "qui_button_border_error_default",
    "qui_button_border_error_disable",
    "qui_button_border_error_pressed",
    "qui_button_border_ghost_default",
    "qui_button_border_ghost_disable",
    "qui_button_border_ghost_pressed",
    "qui_button_border_primary_default",
    "qui_button_border_primary_disable",
    "qui_button_border_primary_outline_default",
    "qui_button_border_primary_outline_disable",
    "qui_button_border_primary_outline_pressed",
    "qui_button_border_primary_pressed",
    "qui_button_border_secondary_default",
    "qui_button_border_secondary_disable",
    "qui_button_border_secondary_pressed",
    "qui_button_text_error",
    "qui_button_text_error_default",
    "qui_button_text_error_disable",
    "qui_button_text_error_pressed",
    "qui_button_text_ghost",
    "qui_button_text_ghost_default",
    "qui_button_text_ghost_disable",
    "qui_button_text_ghost_pressed",
    "qui_button_text_primary",
    "qui_button_text_primary_default",
    "qui_button_text_primary_disable",
    "qui_button_text_primary_outline",
    "qui_button_text_primary_outline_default",
    "qui_button_text_primary_outline_disable",
    "qui_button_text_primary_outline_pressed",
    "qui_button_text_primary_pressed",
    "qui_button_text_secondary",
    "qui_button_text_secondary_default",
    "qui_button_text_secondary_disable",
    "qui_button_text_secondary_pressed",
    "qui_common_bg_aio_01",
    "qui_common_bg_aio_02",
    "qui_common_bg_aio_03",
    "qui_common_bg_aio_04",
    "qui_common_bg_bottom_brand",
    "qui_common_bg_bottom_dark",
    "qui_common_bg_bottom_light",
    "qui_common_bg_bottom_standard",
    "qui_common_bg_mask_safearea_00",
    "qui_common_bg_mask_safearea_25",
    "qui_common_bg_mask_safearea_35",
    "qui_common_bg_middle_light",
    "qui_common_bg_middle_standard",
    "qui_common_bg_nav_aio",
    "qui_common_bg_nav_bottom",
    "qui_common_bg_nav_bottom_aio",
    "qui_common_bg_nav_primary",
    "qui_common_bg_nav_secondary",
    "qui_common_bg_toast_nonopaque",
    "qui_common_bg_toast_opacity",
    "qui_common_bg_top_dark",
    "qui_common_bg_top_light",
    "qui_common_bg_top_light_pressed",
    "qui_common_border_allwhite_strong",
    "qui_common_border_allwhite_weak",
    "qui_common_border_light",
    "qui_common_border_standard",
    "qui_common_border_superlight",
    "qui_common_brand_light",
    "qui_common_brand_standard",
    "qui_common_bubble_guest",
    "qui_common_bubble_guest_secondary",
    "qui_common_bubble_guest_text_primary",
    "qui_common_bubble_guest_text_secondary",
    "qui_common_bubble_host_bottom",
    "qui_common_bubble_host_text_link",
    "qui_common_bubble_host_text_primary",
    "qui_common_bubble_host_text_secondary",
    "qui_common_bubble_host_top",
    "qui_common_feedback_error",
    "qui_common_feedback_error_disabled",
    "qui_common_feedback_error_pressed",
    "qui_common_feedback_error_selector",
    "qui_common_feedback_normal",
    "qui_common_feedback_success",
    "qui_common_feedback_warning",
    "qui_common_fill_allblack_medium",
    "qui_common_fill_allblack_strong",
    "qui_common_fill_allblack_veryweak",
    "qui_common_fill_allblack_weak",
    "qui_common_fill_allwhite_medium",
    "qui_common_fill_allwhite_strong",
    "qui_common_fill_allwhite_weak",
    "qui_common_fill_light_primary",
    "qui_common_fill_light_primary_pressed",
    "qui_common_fill_light_primary_stick",
    "qui_common_fill_light_secondary",
    "qui_common_fill_light_secondary_pressed",
    "qui_common_fill_light_tertiary",
    "qui_common_fill_standard_brand",
    "qui_common_fill_standard_extra",
    "qui_common_fill_standard_primary",
    "qui_common_fill_standard_quaternary",
    "qui_common_fill_standard_secondary",
    "qui_common_icon_aio_nav_active",
    "qui_common_icon_aio_toolbar_active",
    "qui_common_icon_aio_toolbar_normal",
    "qui_common_icon_allwhite_primary",
    "qui_common_icon_nav_primary",
    "qui_common_icon_nav_primary_disabled",
    "qui_common_icon_nav_primary_pressed",
    "qui_common_icon_nav_primary_selector",
    "qui_common_icon_nav_secondary",
    "qui_common_icon_primary",
    "qui_common_icon_primary_light",
    "qui_common_icon_secondary",
    "qui_common_icon_tabbar_primary",
    "qui_common_icon_tertiary",
    "qui_common_icon_white",
    "qui_common_on_brand_primary",
    "qui_common_overlay_dark",
    "qui_common_overlay_light",
    "qui_common_overlay_standard_primary",
    "qui_common_overlay_standard_secondary",
    "qui_common_overlay_standard_tertiary",
    "qui_common_overlay_surface_bg",
    "qui_common_overlay_surface_fg",
    "qui_common_progressbar_bg",
    "qui_common_progressbar_dot",
    "qui_common_progressbar_played",
    "qui_common_progressbar_rate",
    "qui_common_text_allwhite_primary",
    "qui_common_text_allwhite_primary_disabled",
    "qui_common_text_allwhite_primary_pressed",
    "qui_common_text_allwhite_primary_selector",
    "qui_common_text_allwhite_secondary",
    "qui_common_text_allwhite_tertiary",
    "qui_common_text_link",
    "qui_common_text_link_disabled",
    "qui_common_text_link_pressed",
    "qui_common_text_link_qzone",
    "qui_common_text_link_qzone_disabled",
    "qui_common_text_link_qzone_pressed",
    "qui_common_text_link_qzone_selector",
    "qui_common_text_link_selector",
    "qui_common_text_nav_primary",
    "qui_common_text_nav_primary_disabled",
    "qui_common_text_nav_primary_pressed",
    "qui_common_text_nav_primary_selector",
    "qui_common_text_nav_secondary",
    "qui_common_text_nav_secondary_disabled",
    "qui_common_text_nav_secondary_pressed",
    "qui_common_text_nav_secondary_selector",
    "qui_common_text_primary",
    "qui_common_text_primary_disabled",
    "qui_common_text_primary_light",
    "qui_common_text_primary_light_disabled",
    "qui_common_text_primary_light_pressed",
    "qui_common_text_primary_light_selector",
    "qui_common_text_primary_pressed",
    "qui_common_text_primary_selector",
    "qui_common_text_secondary",
    "qui_common_text_secondary_disabled",
    "qui_common_text_secondary_light",
    "qui_common_text_secondary_pressed",
    "qui_common_text_secondary_selector",
    "qui_common_text_tabbar_primary",
    "qui_common_text_tertiary",
    "qui_common_text_tertiary_disabled",
    "qui_common_text_tertiary_pressed",
    "qui_common_text_tertiary_selector",
]

# --------------------------------------------------------------------------
# 覆盖层: (token 前缀, role), 顺序敏感 —— 先匹配到的先赢。
# 角色名必须是 MqPalette 支持的角色集合。
# --------------------------------------------------------------------------
OVERRIDE_RULES: list[tuple[str, str]] = [
    # ---- 品牌色 ----
    ("qui_common_brand_standard", "primary"),
    ("qui_common_brand_light", "primary"),
    ("qui_common_on_brand_primary", "on_primary"),
    # ---- 文字 ----
    ("qui_common_text_primary_light", "on_surface_variant"),
    ("qui_common_text_primary", "on_surface"),
    ("qui_common_text_secondary", "text_secondary"),
    ("qui_common_text_tertiary", "text_disabled"),
    ("qui_common_text_allwhite", "on_primary"),
    ("qui_common_text_nav_primary", "on_surface"),
    ("qui_common_text_nav_secondary", "on_surface_variant"),
    ("qui_common_text_tabbar_primary", "on_surface"),
    ("qui_common_text_link_qzone", "tertiary"),
    ("qui_common_text_link", "primary"),
    # ---- 图标 ----
    ("qui_common_icon_primary_light", "on_surface_variant"),
    ("qui_common_icon_primary", "on_surface"),
    ("qui_common_icon_secondary", "on_surface_variant"),
    ("qui_common_icon_tertiary", "outline_variant"),
    ("qui_common_icon_nav_primary", "on_surface"),
    ("qui_common_icon_nav_secondary", "on_surface_variant"),
    ("qui_common_icon_tabbar_primary", "on_surface"),
    ("qui_common_icon_allwhite_primary", "on_primary"),
    ("qui_common_icon_white", "on_primary"),
    ("qui_common_icon_aio_toolbar_normal", "on_surface"),
    ("qui_common_icon_aio_toolbar_active", "primary"),
    ("qui_common_icon_aio_nav_active", "primary"),
    # ---- 背景 ----
    ("qui_common_bg_nav_primary", "surface"),
    ("qui_common_bg_nav_secondary", "surface"),
    ("qui_common_bg_nav_bottom_aio", "surface_container"),
    ("qui_common_bg_nav_bottom", "surface_container"),
    ("qui_common_bg_nav_aio", "surface_container"),
    ("qui_common_bg_bottom_light", "surface"),
    ("qui_common_bg_bottom_standard", "surface_container"),
    ("qui_common_bg_bottom_brand", "surface"),
    ("qui_common_bg_bottom_dark", "surface_container_lowest"),
    ("qui_common_bg_middle_light", "surface"),
    ("qui_common_bg_middle_standard", "surface"),
    ("qui_common_bg_top_light_pressed", "surface_variant"),
    ("qui_common_bg_top_light", "surface"),
    ("qui_common_bg_top_dark", "surface_container_high"),
    ("qui_common_bg_aio_", "surface_container"),
    ("qui_common_bg_toast_opacity", "inverse_surface"),
    ("qui_common_bg_toast_nonopaque", "inverse_surface"),
    # 遮罩类保持原样, 故意不映射:
    #   qui_common_bg_mask_safearea_00 / _25 / _35
    # ---- 填充 / 遮罩 ----
    ("qui_common_fill_light_primary", "surface"),
    ("qui_common_fill_light_secondary", "surface"),
    ("qui_common_fill_light_tertiary", "surface_variant"),
    ("qui_common_fill_standard_", "surface_variant"),
    ("qui_common_fill_allwhite_", "on_primary"),
    ("qui_common_fill_allblack_", "on_surface"),
    ("qui_common_overlay_", "on_surface"),
    # ---- 描边 ----
    ("qui_common_border_allwhite_", "on_primary"),
    ("qui_common_border_superlight", "surface"),
    ("qui_common_border_standard", "outline_variant"),
    ("qui_common_border_light", "outline_variant"),
    ("qui_common_border_", "outline_variant"),
    # ---- 气泡 ----
    ("qui_common_bubble_host_text_primary", "chat_bubble_self_text"),
    ("qui_common_bubble_host_text_secondary", "chat_bubble_self_text"),
    ("qui_common_bubble_host_text_link", "chat_bubble_self_text"),
    ("qui_common_bubble_host_top", "chat_bubble_self"),
    ("qui_common_bubble_host_bottom", "chat_bubble_self"),
    ("qui_common_bubble_guest_text_primary", "chat_bubble_other_text"),
    ("qui_common_bubble_guest_text_secondary", "text_secondary"),
    ("qui_common_bubble_guest_secondary", "chat_bubble_other"),
    ("qui_common_bubble_guest", "chat_bubble_other"),
    # ---- 按钮 ----
    ("qui_button_text_primary_outline", "primary"),
    ("qui_button_text_primary", "on_primary"),
    ("qui_button_text_secondary", "on_surface"),
    ("qui_button_text_error", "error"),
    ("qui_button_text_ghost", "on_surface"),
    ("qui_button_bg_primary", "primary"),
    ("qui_button_bg_secondary", "surface"),
    ("qui_button_bg_error", "surface"),
    ("qui_button_bg_ghost", "surface"),
    ("qui_button_border_primary_outline", "primary"),
    ("qui_button_border_primary", "primary"),
    ("qui_button_border_secondary", "outline_variant"),
    ("qui_button_border_error", "error"),
    ("qui_button_border_ghost", "outline_variant"),
    # ---- 反馈 ----
    ("qui_common_feedback_normal", "primary"),
    ("qui_common_feedback_success", "tertiary"),
    ("qui_common_feedback_warning", "tertiary"),
    ("qui_common_feedback_error", "error"),
    # ---- 进度条 ----
    ("qui_common_progressbar_", "primary"),
]


def normalize(name: str) -> str:
    """与 QQ 的 QUIUtil.filterQUIPrefix 同规则的前缀归一化。"""
    out = name
    if "qui_common_" in out:
        out = out.replace("qui_common_", "")
    elif "qui_button_" in out:
        out = out.replace("qui_", "")
    return out.replace(".xml", "")


def build_overrides() -> dict[str, str]:
    """把覆盖规则展开到 QQ 的 181 个具体 token 上。"""
    out: dict[str, str] = {}
    for token in QQ_TOKENS:
        for prefix, role in OVERRIDE_RULES:
            if token.startswith(prefix):
                out[token] = role
                break
    return out


def load_base() -> dict[str, str]:
    """基线层: qq_skin_map.json 的 id_roles -> {token: role}。"""
    with open(SKIN_MAP, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    id_roles = data.get("id_roles") or {}
    out: dict[str, str] = {}
    for entry in id_roles.values():
        if not isinstance(entry, dict):
            continue
        name = str(entry.get("name") or "")
        role = str(entry.get("role") or "")
        if not name or not role or role == "unknown":
            continue
        if name.startswith("color/"):
            name = name[len("color/"):]
        if not name.startswith("qui_"):
            continue
        out[name] = role
    return out


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--qq-apk", default=None, help="可选: QQ APK, 用于统计覆盖率")
    args = parser.parse_args()

    base = load_base()
    overrides = build_overrides()

    merged: dict[str, str] = {}
    for token, role in base.items():
        merged[normalize(token)] = role
    # 覆盖层优先
    for token, role in overrides.items():
        merged[normalize(token)] = role

    payload = json.dumps(merged, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    with open(OUT, "w", encoding="utf-8") as fh:
        fh.write(payload)

    print("[token_roles] base=%d overrides=%d merged=%d -> %s"
          % (len(base), len(overrides), len(merged), os.path.relpath(OUT, ROOT)))

    # 冲突提示(同一个归一化短名被不同 token 占用)
    seen: dict[str, set[str]] = {}
    for token in set(list(base.keys()) + list(overrides.keys())):
        seen.setdefault(normalize(token), set()).add(token)
    for short, tokens in sorted(seen.items()):
        if len(tokens) > 1:
            roles = {merged.get(short, "?")}
            print("[token_roles] WARN collision %s <- %s (role=%s)" % (short, sorted(tokens), roles))

    if args.qq_apk:
        report_coverage(args.qq_apk, merged)
    return 0


def report_coverage(apk_path: str, merged: dict[str, str]) -> None:
    import zipfile

    try:
        with zipfile.ZipFile(apk_path) as zf:
            raw = zf.read("assets/qui_token_config.json")
    except Exception as exc:  # noqa: BLE001
        print("[token_roles] apk read failed: %s" % exc)
        return
    cfg = json.loads(raw.decode("utf-8"))
    default = (cfg.get("1001") or {}).get("color") or {}
    hit = miss = 0
    misses = []
    for token in default:
        if normalize(token) in merged:
            hit += 1
        else:
            miss += 1
            misses.append(token)
    print("[token_roles] coverage mode1001: %d/%d (miss=%d)" % (hit, len(default), miss))
    for token in sorted(misses):
        print("    MISS %s" % token)


if __name__ == "__main__":
    sys.exit(main())
