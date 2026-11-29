#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
ModernQQ —— QQ 换肤映射表生成器（skin map builder）
===================================================

输入
----
  --resources   aapt2 dump resources 的完整输出（QQ 9.3.85，qq_resources.txt，8.6MB）
  --apk         原始 APK（可选，只读）。用于解析 ColorStateList / selector 类型的颜色资源
                （aapt2 dump 里这些资源只给出 "r/l/xxx.xml" 这样的路径，真实颜色在 xml 里）。
  --dex         已解出的 classes*.dex 目录（可选，只读）。用于补充角色证据 + 报告素材。
  --out         输出的 qq_skin_map.json 路径。

输出
----
  app/src/main/assets/qq_skin_map.json，schema：

  {
    "qq_version": "9.3.85",
    "qq_version_code": 16920,
    "generated_at": "<ISO8601>",
    "value_roles": { "<无符号十进制 ARGB>": {"role": "...", "hits": N, "samples": [...]} },
    "id_roles":    { "0x7f06xxxx": {"role": "...", "name": "color/xxx", "value": "#aarrggbb", "night": "#aarrggbb"} },
    "stats": {"distinct_values": N, "mapped_values": N, "unmapped_values": N}
  }

核心思路
--------
* QQ 每次升级都会重新混淆资源 ID（主界面颜色被改成 color/0 … color/N），
  按 ID 查表一升级就失效；按 **原始 ARGB 值** 查表则跨版本稳定，
  所以这张「值 → MD3 语义角色」表是模块的核心资产。
* 角色判定的主要证据是 **可读资源名**（color/common_background_white、
  color/action_sheet_button_blue …），辅证是 **style → 颜色关联**
  以及 dex 中出现的颜色相关类名 / 方法名。
* 同一个 ARGB 值只允许一个 role。多个角色同时命中时，取「证据等级最高」的角色，
  同级时取「对美化最有价值」的角色（surface 优先于 on_surface）。
* 判定必须保守：证据不足一律 unknown。错映射会让 QQ 界面出现不该有的颜色，
  比不映射糟糕得多。

只依赖 Python 3 标准库。
"""

import argparse
import collections
import datetime
import json
import os
import re
import struct
import sys
import zipfile

# --------------------------------------------------------------------------
# 常量
# --------------------------------------------------------------------------

QQ_VERSION = "9.3.85"
QQ_VERSION_CODE = 16920

# 运行时固定的 role 词表（运行时代码按这些名字查 MD3 色板，不允许自造）
ROLES = (
    "primary",
    "on_primary",
    "primary_container",
    "background",
    "surface",
    "surface_variant",
    "on_surface",
    "on_surface_variant",
    "outline",
    "outline_variant",
    "error",
    "text_primary",
    "text_secondary",
    "text_disabled",
    "avatar_placeholder",
    "divider",
    "chat_bubble_self",
    "chat_bubble_other",
    "chat_bubble_self_text",
    "chat_bubble_other_text",
    "tab_indicator",
    "ripple",
    "selected",
    "pressed",
    "unknown",
)

# 同分时的取舍顺序（越靠前越优先），按「对美化的价值」排：
#   品牌/错误色 → 容器底色（改动面积最大）→ 气泡 → 文字 → 语义色 → 线条。
# 关键约定：surface 排在 on_surface / 文字类之前（纯白优先判成 surface），
# 线条类（divider/outline）排最后（同一个值若同时是大面积底色，
# 改底色比改线条更划算）。
ROLE_PRIORITY = (
    "primary",
    "error",
    "surface",
    "background",
    "primary_container",
    "surface_variant",
    "chat_bubble_self",
    "chat_bubble_other",
    "on_primary",
    "on_surface",
    "on_surface_variant",
    "text_primary",
    "text_secondary",
    "text_disabled",
    "chat_bubble_self_text",
    "chat_bubble_other_text",
    "avatar_placeholder",
    "tab_indicator",
    "selected",
    "pressed",
    "ripple",
    "divider",
    "outline",
    "outline_variant",
)
ROLE_RANK = {r: i for i, r in enumerate(ROLE_PRIORITY)}

# 容器类角色（底色）与文字类角色，用于「同一个值既是底色又是文字」时按亮度取舍
CONTAINER_ROLES = frozenset((
    "surface", "background", "surface_variant", "primary_container",
))
TEXT_ROLES = frozenset((
    "on_surface", "on_surface_variant", "on_primary",
    "text_primary", "text_secondary", "text_disabled",
    "chat_bubble_self_text", "chat_bubble_other_text",
))

# 证据等级：3 = 明确语义名；2 = 通用关键字组合；1 = 弱线索（单独出现不映射）
TIER_STRONG = 3
TIER_NORMAL = 2
TIER_WEAK = 1

# 判定所需最低证据等级：只有 tier>=2 的证据才允许把一个值映射成具体 role
MIN_TIER = TIER_NORMAL


# --------------------------------------------------------------------------
# 一、解析 aapt2 dump resources 的输出
# --------------------------------------------------------------------------

RES_LINE = re.compile(r"^    resource 0x([0-9a-fA-F]+) (\w+)/(.*)$")
# 颜色条目的值行：  "() #ff0079ff"  /  "(night) #ff1b1b1f"  /  "() @color/2w"  /  '() "r/l/x.xml"'
COLOR_VALUE = re.compile(r"^\(([^)]*)\)\s+(.*)$")
# style 条目的属性行，两种写法：
#   0x01010098=@color/al3           （framework attr）
#   au(0x7f0400ef)=?attr/2i         （应用自定义 attr，带可读名）
STYLE_ITEM_HEX = re.compile(r"^(0x[0-9a-fA-F]+)=(.*)$")
STYLE_ITEM_NAMED = re.compile(r"^([A-Za-z0-9_.]+)\((0x[0-9a-fA-F]+)\)=(.*)$")
STYLE_HEADER = re.compile(r"^\(([^)]*)\)\s+\(style\)\s+size=(\d+)(?:\s+parent=(\S+))?")


class ResourceTable(object):
    """aapt2 dump 的解析结果。"""

    def __init__(self):
        self.colors = {}        # id -> {name, entries:[(qualifier, raw)], }
        self.styles = {}        # id -> {name, parent, items:[(attr_id, attr_name, value)]}
        self.attrs = {}         # id -> name
        self.type_counts = collections.Counter()   # 类型 -> 条目数
        self.package = ""
        self.package_id = ""


def parse_resources(path):
    """把 aapt2 dump resources 的输出读进 ResourceTable。"""
    table = ResourceTable()
    cur_type = None
    cur_id = None
    cur_kind = None

    with open(path, "r", encoding="utf-8", errors="replace") as fh:
        for raw in fh:
            line = raw.rstrip("\n")
            if not line:
                continue
            if line.startswith("Package name="):
                m = re.match(r"Package name=(\S+)(?: id=(\S+))?", line)
                if m:
                    table.package = m.group(1)
                    table.package_id = m.group(2) or ""
                continue
            if line.startswith("  type "):
                m = re.match(r"^  type (\w+) id=(\S+) entryCount=(\d+)", line)
                if m:
                    cur_type = m.group(1)
                    table.type_counts[cur_type] = int(m.group(3))
                cur_id = None
                continue

            m = RES_LINE.match(line)
            if m:
                rid = int(m.group(1), 16)
                typ = m.group(2)
                name = m.group(3)
                cur_id = rid
                cur_kind = typ
                if typ == "color":
                    table.colors[rid] = {"name": name, "entries": []}
                elif typ == "style":
                    table.styles[rid] = {"name": name, "parent": None,
                                         "qualifier": "", "items": []}
                elif typ == "attr":
                    table.attrs[rid] = name
                continue

            stripped = line.strip()
            if not stripped or cur_id is None:
                continue

            if cur_kind == "color":
                mv = COLOR_VALUE.match(stripped)
                if mv:
                    table.colors[cur_id]["entries"].append((mv.group(1), mv.group(2)))
                else:
                    table.colors[cur_id]["entries"].append(("", stripped))
            elif cur_kind == "style":
                ms = STYLE_HEADER.match(stripped)
                if ms:
                    st = table.styles[cur_id]
                    st["qualifier"] = ms.group(1)
                    st["parent"] = ms.group(3)
                    continue
                mn = STYLE_ITEM_NAMED.match(stripped)
                if mn:
                    table.styles[cur_id]["items"].append(
                        (int(mn.group(2), 16), mn.group(1), mn.group(3)))
                    continue
                mh = STYLE_ITEM_HEX.match(stripped)
                if mh:
                    table.styles[cur_id]["items"].append(
                        (int(mh.group(1), 16), None, mh.group(2)))
                    continue
    return table


# --------------------------------------------------------------------------
# 二、极简 AXML 解析：把 ColorStateList / selector 里的颜色抠出来
# --------------------------------------------------------------------------
# QQ 里相当一部分颜色资源是 selector xml（aapt2 dump 只给路径），
# 要拿到它们的真实 ARGB 必须读二进制 xml。Android 的 AXML 结构：
#   RES_XML_TYPE(0x0003) -> RES_STRING_POOL(0x0001) -> RES_XML_START_ELEMENT(0x0102) ...
# 这里只实现「取到 <item>/<color> 的 android:color 属性」这一件事。

AXML_STRING_POOL = 0x0001
AXML_START_ELEMENT = 0x0102
AXML_END_ELEMENT = 0x0103
TYPE_INT_COLOR = 0x1C
TYPE_INT_COLOR_ARGB8 = 0x1D
TYPE_REFERENCE = 0x01        # android:color="@color/xxx" 这种资源引用


def _parse_string_pool(data, off):
    """解析 AXML 的字符串池，返回字符串列表。"""
    _t, _hs, _cs = struct.unpack_from("<HHI", data, off)
    count, _style_count, flags, str_start, _st_start = struct.unpack_from("<IIIII", data, off + 8)
    utf8 = bool(flags & 0x100)
    offsets = struct.unpack_from("<%dI" % count, data, off + _hs)
    base = off + str_start
    out = []
    for o in offsets:
        p = base + o
        if utf8:
            n = data[p]; p += 1
            if n & 0x80:
                n = ((n & 0x7F) << 8) | data[p]; p += 1
            m = data[p]; p += 1
            if m & 0x80:
                m = ((m & 0x7F) << 8) | data[p]; p += 1
            out.append(data[p:p + m].decode("utf-8", "replace"))
        else:
            n = struct.unpack_from("<H", data, p)[0]
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", data, p + 2)[0]; p += 4
            else:
                p += 2
            out.append(data[p:p + n * 2].decode("utf-16-le", "replace"))
    return out


def parse_axml(data):
    """返回 AXML 中的元素列表 [(元素名, [(属性名, 类型, 值)])]。"""
    _t, head_size, _cs = struct.unpack_from("<HHI", data, 0)
    off = head_size
    pool = None
    stack = []
    result = []
    end = len(data)
    while off + 8 <= end:
        ctype, chsize, csize = struct.unpack_from("<HHI", data, off)
        if csize < 8:
            break
        if ctype == AXML_STRING_POOL:
            pool = _parse_string_pool(data, off)
        elif ctype == AXML_START_ELEMENT:
            _ns, name_idx, attr_start, attr_size, attr_count = struct.unpack_from(
                "<IIHHH", data, off + 16)
            p = off + 16 + attr_start
            attrs = []
            for i in range(attr_count):
                _ans, a_name, _araw, _sz, _r0, dtype, dval = struct.unpack_from(
                    "<IIIHBBI", data, p + i * attr_size)
                aname = pool[a_name] if pool and 0 <= a_name < len(pool) else ""
                attrs.append((aname, dtype, dval))
            ename = pool[name_idx] if pool and 0 <= name_idx < len(pool) else ""
            result.append((ename, attrs))
            stack.append(ename)
        elif ctype == AXML_END_ELEMENT:
            if stack:
                stack.pop()
        off += csize
    return result


def csl_default_color(xml_bytes):
    """从 selector / color xml 中取「默认态」颜色；取不到就返回最常见的颜色。"""
    default = None
    seen = []
    for name, attrs in parse_axml(xml_bytes):
        if name not in ("item", "color"):
            continue
        color_attr = None
        for aname, dtype, dval in attrs:
            if aname == "color":
                color_attr = (dtype, dval)
        if color_attr is None:
            continue
        dtype, dval = color_attr
        has_state = any(a.startswith("state_") for a, _t, _v in attrs)
        if dtype in (TYPE_INT_COLOR, TYPE_INT_COLOR_ARGB8):
            argb = dval & 0xFFFFFFFF
            seen.append(argb)
            if not has_state and default is None:
                default = argb
    if default is None and seen:
        default = max(set(seen), key=seen.count)
    return default


def csl_default_ref(xml_bytes):
    """从 selector / color xml 中取「默认态」颜色所引用的资源 id（没有则 None）。

    aapt2 里 selector 的 android:color 常常写成 @color/xxx（属性类型 0x01 引用），
    解析出引用 id 后再回到资源表里取真正的 ARGB。
    """
    default = None
    seen = []
    for name, attrs in parse_axml(xml_bytes):
        if name not in ("item", "color"):
            continue
        color_attr = None
        for aname, dtype, dval in attrs:
            if aname == "color":
                color_attr = (dtype, dval)
        if color_attr is None:
            continue
        dtype, dval = color_attr
        has_state = any(a.startswith("state_") for a, _t, _v in attrs)
        if dtype == TYPE_REFERENCE:
            seen.append(dval)
            if not has_state and default is None:
                default = dval
    if default is None and seen:
        default = max(set(seen), key=seen.count)
    return default


class ApkColorReader(object):
    """从 APK 里按路径读取 selector xml 的颜色（只读，不解压整个包）。"""

    def __init__(self, apk_path):
        self.zip = None
        self.cache = {}
        if apk_path and os.path.isfile(apk_path):
            try:
                self.zip = zipfile.ZipFile(apk_path)
            except Exception:
                self.zip = None

    def close(self):
        if self.zip is not None:
            try:
                self.zip.close()
            except Exception:
                pass
            self.zip = None

    def color_of(self, apk_path_in_zip):
        """apk_path_in_zip 形如 r/l/common_background_white.xml。"""
        if not apk_path_in_zip:
            return None
        if apk_path_in_zip in self.cache:
            return self.cache[apk_path_in_zip]
        value = None
        if self.zip is not None:
            try:
                blob = self.zip.read(apk_path_in_zip)
                value = csl_default_color(blob)
            except KeyError:
                value = None
            except Exception:
                value = None
        self.cache[apk_path_in_zip] = value
        return value

    def ref_of(self, apk_path_in_zip):
        """取 selector 默认态所引用的 color 资源 id（android:color=@color/xxx）。"""
        if not apk_path_in_zip:
            return None
        key = ("ref", apk_path_in_zip)
        if key in self.cache:
            return self.cache[key]
        value = None
        if self.zip is not None:
            try:
                blob = self.zip.read(apk_path_in_zip)
                value = csl_default_ref(blob)
            except KeyError:
                value = None
            except Exception:
                value = None
        self.cache[key] = value
        return value


# --------------------------------------------------------------------------
# 三、把颜色资源解析成具体 ARGB 值
# --------------------------------------------------------------------------

HEX_COLOR = re.compile(r"^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
ALIAS_COLOR = re.compile(r"^@color/(\S+)$")
XML_COLOR = re.compile(r'^"([^"]+\.xml)"$')
# 名字里直接编码了 hex 的资源，例如 guild_skin_color_f5f5f5_171718
EMBEDDED_HEX_PAIR = re.compile(r"_([0-9a-fA-F]{6,8})_([0-9a-fA-F]{6,8})$")
EMBEDDED_HEX_ONE = re.compile(r"_([0-9a-fA-F]{6,8})$")

# 名字里含有 >=4 个连续字母，才认为是「可读名」（QQ 混淆名一般只有 1-3 个字符）
READABLE = re.compile(r"[A-Za-z]{4,}")


def norm_name(name):
    """把资源名规整成便于正则匹配的形态：小写、非字母数字换成 _。"""
    return re.sub(r"[^a-z0-9]+", "_", name.lower())


class ColorValueResolver(object):
    """把 color 资源 id 解析为 (日间 ARGB, 夜间 ARGB)。"""

    def __init__(self, table, apk_reader):
        self.table = table
        self.apk = apk_reader
        self.by_name = {}
        for rid, info in table.colors.items():
            self.by_name.setdefault(info["name"], rid)
        self._cache = {}

    def _raw_to_argb(self, raw, depth=0):
        """把 aapt2 dump 里的原始值转成 ARGB int；无法解析返回 None。"""
        if raw is None:
            return None
        raw = raw.strip()
        m = HEX_COLOR.match(raw)
        if m:
            h = m.group(1)
            if len(h) == 6:
                return int("ff" + h, 16)
            return int(h, 16)
        m = ALIAS_COLOR.match(raw)
        if m and depth < 8:
            target = self.by_name.get(m.group(1))
            if target is not None:
                return self.value_of(target, depth + 1)
            return None
        m = XML_COLOR.match(raw)
        if m:
            path = m.group(1)
            if self.apk:
                val = self.apk.color_of(path)
                if val is not None:
                    return val
                # selector 里写的是 @color/xxx 引用：回到资源表继续解析
                if depth < 8:
                    ref = self.apk.ref_of(path)
                    if ref is not None and ref in self.table.colors:
                        return self.value_of(ref, depth + 1)
            return None
        return None

    def value_of(self, rid, depth=0):
        """取某个 color 资源的「默认（日间）」ARGB。"""
        if rid in self._cache:
            return self._cache[rid]
        self._cache[rid] = None  # 环保护
        info = self.table.colors.get(rid)
        if info is None:
            return None
        value = None
        entries = info["entries"]
        default_raw = None
        for qual, raw in entries:
            if qual == "":
                default_raw = raw
                break
        if default_raw is None and entries:
            default_raw = entries[0][1]
        value = self._raw_to_argb(default_raw, depth)
        self._cache[rid] = value
        return value

    def night_of(self, rid):
        """取某个 color 资源的夜间限定符 ARGB（没有则 None）。"""
        info = self.table.colors.get(rid)
        if info is None:
            return None
        for qual, raw in info["entries"]:
            if qual.split("-")[0] == "night":
                val = self._raw_to_argb(raw)
                if val is not None:
                    return val
        return None

    def embedded_night(self, rid, day_argb):
        """从资源名里内嵌的 hex 推断夜间色。

        QQ 的频道皮肤大量使用 guild_skin_color_f5f5f5_171718 这类命名：
        前面是日间色，后面是夜间色。"""
        name = self.table.colors[rid]["name"]
        m = EMBEDDED_HEX_PAIR.search(name)
        if not m:
            return None
        day_hex, night_hex = m.group(1), m.group(2)
        if len(day_hex) != 6 or len(night_hex) != 6:
            return None
        day_int = int(day_hex, 16)
        night_int = int(night_hex, 16)
        if day_argb is not None:
            # 名字里的日间色必须和实际值对得上，否则不采信
            if (day_argb & 0x00FFFFFF) != day_int:
                return None
        return 0xFF000000 | night_int


# --------------------------------------------------------------------------
# 四、角色判定规则
# --------------------------------------------------------------------------
# 每条规则 = (正则, role, 证据等级, 人类可读的说明)
# 正则作用在「规整后的资源名」上（见 norm_name）。
# 判定顺序无关（同一资源可能命中多条，取证据等级最高的一条）。

# --------------------------------------------------------------------------
# 4.0 QUI 设计 token 引擎（最高置信度的证据来源）
# --------------------------------------------------------------------------
# QQ 9.3.85 引入了自有设计 token 体系，资源名统一以 qui_ 开头，命名规则：
#     qui_{scope}_{group}_{variant...}[_{state}]
#   scope : common / button / cardlist / header
#   group : bg / text / icon / border / brand / on / overlay / bubble /
#           fill / feedback / progressbar / button(子组 bg|border|text)
#   state : default / pressed / disable / selector / active / normal / stick
# token 名本身就是设计语义，比通用关键字可靠得多；命中 qui_ 命名的资源
# 只走这套规则，不再走下面的通用关键字规则，避免互相打架。

QUI_STATE_WORDS = {
    "default": "base",
    "selector": "base",
    "normal": "base",
    "stick": "base",
    "pressed": "pressed",
    "press": "pressed",
    "disable": "disabled",
    "disabled": "disabled",
    "active": "active",
    "selected": "active",
    "checked": "active",
}


def qui_token_role(norm):
    """解析一个 qui_ token 名，返回 (role, tier, 说明)；不是 qui token 返回 None。"""
    parts = norm.split("_")
    if not parts or parts[0] != "qui":
        return None
    # 1) 剥掉结尾的状态词（default/pressed/disable/...）
    state = None
    while len(parts) > 3:
        st = QUI_STATE_WORDS.get(parts[-1])
        if st is None:
            break
        if state is None:
            state = st
        parts.pop()
    scope = parts[1] if len(parts) > 1 else ""
    group = parts[2] if len(parts) > 2 else ""
    tok = set(parts[3:])
    rest = "_".join(parts[3:])

    def ret(role, why):
        tier = TIER_STRONG if role != "unknown" else TIER_WEAK
        return (role, tier, "qui %s → %s（%s）" % (rest, role, why))

    # ---- 卡片列表 / 头部栏 ------------------------------------------------
    if scope == "cardlist":
        if "mask" in tok:
            return ret("unknown", "全屏遮罩底色")
        if "card" in tok:
            return ret("surface", "卡片底色")
    if scope == "header":
        if "tab" in tok:
            return ret("tab_indicator", "头部 Tab 项颜色")

    # ---- 按钮：qui_button_* 与 qui_common_button_* -------------------------
    if scope == "button" or group == "button":
        if scope == "button":
            sub = group                       # bg / border / text
            variant = tok
        else:
            sub = None
            for cand in ("bg", "border", "text"):
                if cand in tok:
                    sub = cand
                    break
            variant = (tok - {sub}) if sub else tok
        if sub is None:
            return None
        if sub == "bg":
            if "primary" in variant and "outline" not in variant:
                role = "primary"
            elif "secondary" in variant:
                role = "surface_variant"
            elif "error" in variant:
                role = "error"
            elif "oncolor" in variant:
                role = "primary_container"
            else:
                role = "unknown"             # ghost = 透明底
        elif sub == "border":
            if "error" in variant:
                role = "error"
            elif "primary" in variant:
                role = "outline"
            elif "secondary" in variant or "oncolor" in variant:
                role = "outline_variant"
            else:
                role = "unknown"             # ghost 描边
        else:                                 # 按钮文字
            if "primary" in variant and "outline" not in variant:
                role = "on_primary"
            elif "primary" in variant and "outline" in variant:
                role = "primary"
            elif "secondary" in variant:
                role = "text_primary"
            elif "error" in variant:
                role = "error"
            elif "ghost" in variant:
                role = "on_surface"
            elif "oncolor" in variant:
                role = "primary"
            else:
                role = "unknown"
        if state == "pressed" and sub == "bg":
            role = "pressed"
        elif state == "disabled" and sub == "text":
            role = "text_disabled"
        elif state == "disabled" and sub == "bg":
            role = "surface_variant"
        return ret(role, "按钮 %s" % sub)

    # ---- 文字 -------------------------------------------------------------
    if group == "text":
        if "allwhite" in tok:
            role = "on_primary"
        elif "link" in tok:
            role = "primary"
        elif "nav" in tok:
            role = ("text_primary" if "primary" in tok else
                    "text_secondary" if "secondary" in tok else "on_surface_variant")
        elif "tabbar" in tok:
            role = "text_primary"
        elif "primary" in tok:
            role = "text_primary"
        elif "secondary" in tok:
            role = "text_secondary"
        elif "tertiary" in tok:
            role = "on_surface_variant"
        elif "white" in tok:
            role = "on_primary"
        else:
            role = "text_primary"
        if state == "disabled":
            role = "text_disabled"
        return ret(role, "文字 token")

    # ---- 图标 -------------------------------------------------------------
    if group == "icon":
        if "allwhite" in tok:
            role = "on_primary"
        elif "aio" in tok:
            if "nav" in tok:
                role = "tab_indicator" if state == "active" else "on_surface_variant"
            elif "toolbar" in tok:
                role = "selected" if state == "active" else "on_surface_variant"
            else:
                role = "on_surface"
        elif "nav" in tok or "tabbar" in tok:
            # 导航栏 / 底部 Tab 的图标色：MD3 里属于「底色上的图标」，按 on_surface 归类
            role = "on_surface"
        elif "primary" in tok:
            role = "on_surface"
        elif "secondary" in tok or "tertiary" in tok:
            role = "on_surface_variant"
        elif "white" in tok:
            role = "on_primary"
        else:
            role = "on_surface"
        if state == "disabled":
            role = "text_disabled"
        return ret(role, "图标 token")

    # ---- 背景 -------------------------------------------------------------
    if group == "bg":
        if "mask" in tok:
            role = "unknown"                 # 安全区遮罩，不映射
        elif "toast" in tok:
            role = "surface_variant"
        elif "brand" in tok:
            role = "primary_container"
        elif "nav" in tok:
            role = "surface"
        elif "top" in tok or "bottom" in tok:
            role = "surface"
        elif "middle" in tok or "aio" in tok:
            role = "background"
        else:
            role = "surface"
        if state == "pressed":
            role = "pressed"
        return ret(role, "背景 token")

    # ---- 聊天气泡 ---------------------------------------------------------
    if group == "bubble":
        if "host" in tok:
            role = "chat_bubble_self_text" if "text" in tok else "chat_bubble_self"
        elif "guest" in tok:
            role = "chat_bubble_other_text" if "text" in tok else "chat_bubble_other"
        else:
            role = "unknown"
        return ret(role, "气泡 token（host=自己 / guest=对方）")

    # ---- 描边 -------------------------------------------------------------
    if group == "border":
        if "error" in tok:
            role = "error"
        elif "standard" in tok:
            role = "outline"
        else:
            role = "outline_variant"
        return ret(role, "描边 token")

    # ---- 品牌 / 反色 / 遮罩 ----------------------------------------------
    if group == "brand":
        return ret("primary", "品牌色 token")
    if group == "on":
        return ret("on_primary", "品牌色之上的文字")
    if group == "overlay":
        return ret("unknown", "遮罩层")
    if group == "feedback":
        if "error" in tok or "warning" in tok:
            role = "error"
        elif "normal" in tok or "success" in tok:
            role = "primary"
        else:
            role = "unknown"
        return ret(role, "反馈色 token")

    # ---- 填充 -------------------------------------------------------------
    if group == "fill":
        if "brand" in tok:
            role = "primary"
        elif "allblack" in tok or "allwhite" in tok:
            role = "unknown"                 # 单色图标填充，不能当容器色
        elif "standard" in tok and "primary" in tok:
            role = "surface"
        elif "light" in tok or "standard" in tok:
            role = "surface_variant"
        else:
            role = "unknown"
        return ret(role, "填充 token")

    # ---- 进度条 -----------------------------------------------------------
    if group == "progressbar":
        if "played" in tok or "rate" in tok:
            role = "primary"
        elif "bg" in tok:
            role = "surface_variant"
        else:
            role = "outline"
        return ret(role, "进度条 token")

    return None


RULES = [
    # ---- 4.1 聊天气泡（QQ 消息气泡） ------------------------------------
    (r"bubble.*(self|mine|own|right|out_sent|sent)", "chat_bubble_self", TIER_STRONG,
     "气泡 + 自己/右侧 → 自己的气泡底色"),
    (r"(self|mine|own)_msg_bg", "chat_bubble_self", TIER_STRONG,
     "self_msg_bg → 自己的气泡底色"),
    (r"self_blue_link", "chat_bubble_self", TIER_STRONG,
     "self_blue_link → 自己气泡里的蓝色链接"),
    (r"bubble.*(friend|other|peer|left|unself|opponent)", "chat_bubble_other", TIER_STRONG,
     "气泡 + 好友/对方 → 对方气泡底色"),
    (r"(friend|other)_msg_bg", "chat_bubble_other", TIER_STRONG,
     "friend_msg_bg → 对方气泡底色"),
    (r"(self|mine).*bubble.*(text|txt|font)", "chat_bubble_self_text", TIER_STRONG,
     "自己气泡里的文字色"),
    (r"(friend|other).*bubble.*(text|txt|font)", "chat_bubble_other_text", TIER_STRONG,
     "对方气泡里的文字色"),
    (r"bubble.*(text|txt|font)", "chat_bubble_other_text", TIER_WEAK,
     "气泡文字色（未区分敌我）→ 弱证据"),

    # ---- 4.2 分割线 / 描边 ---------------------------------------------
    (r"^(divider|divide|split_line|splite_line|separator)", "divider", TIER_STRONG,
     "名字以 divider/divide/split_line 开头 → 列表分割线"),
    (r"_(divider|divide_line|divided_line|split_line|splite_line|separator)(_|$)", "divider", TIER_STRONG,
     "名字含 divider/split_line → 列表分割线"),
    (r"(_line)(_|$)", "divider", TIER_NORMAL,
     "名字以 _line 结尾（如 bottom_line）→ 分割线"),
    (r"outline", "outline", TIER_STRONG,
     "outline → 描边色"),
    (r"(stroke|border)", "outline_variant", TIER_NORMAL,
     "stroke/border → 弱描边/边框色"),

    # ---- 4.3 强调色 / 品牌色 -------------------------------------------
    (r"(qq_)?blue_button", "primary", TIER_STRONG, "蓝色按钮 → primary"),
    (r"btn_blue|blue_btn", "primary", TIER_STRONG, "蓝色按钮 → primary"),
    (r"action_sheet_button_blue", "primary", TIER_STRONG,
     "action_sheet_button_blue（#ff0079ff，QQ 蓝）→ primary"),
    (r"(blue_tips|tips_blue|blue_bg|blue_container)", "primary_container", TIER_STRONG,
     "蓝色提示底 → primary_container"),
    (r"(theme_color|brand|accent|qq_blue)", "primary", TIER_STRONG,
     "theme/brand/accent → primary"),
    (r"default_circle_indicator_fill_color", "primary", TIER_STRONG,
     "默认圆形指示器填充（#ff017aff）→ primary"),
    (r"selected_color|tab_selected|selected_cl", "primary", TIER_NORMAL,
     "选中态强调色 → primary"),
    (r"^(red|error|danger|delete|del_color|warn)", "error", TIER_STRONG,
     "红/错误/危险色 → error"),
    (r"_(red|error|danger)(_|$)", "error", TIER_NORMAL, "含 red/error → error"),
    (r"btn_red|button_red", "error", TIER_STRONG, "红色按钮 → error"),

    # ---- 4.4 Tab 指示器 ------------------------------------------------
    (r"(tab.*(indicator|dot|underline|mark))|((indicator|dot).*tab)", "tab_indicator", TIER_STRONG,
     "tab + indicator/dot → 底部 Tab 选中指示"),
    (r"(indicator|dot)(_color|_cl)?$", "tab_indicator", TIER_NORMAL,
     "indicator/dot → 指示器颜色"),

    # ---- 4.5 水波纹 / 按压 / 选中 ---------------------------------------
    # 注意：press / selected 这类「状态词」只有在名字同时带底色语义时才成立，
    # 否则 *_unselected_text_color（未选中文字色）之类的名字会被误判成「选中底色」。
    (r"(ripple|water_ripple|touch_effect)", "ripple", TIER_STRONG, "ripple → 按压水波纹"),
    (r"(bg|background|fill|surface|item|cell|tab|button|btn)[a-z0-9_]*"
     r"(press|pressed)\b|(press|pressed)[a-z0-9_]*(bg|background|fill|color|cl)\b",
     "pressed", TIER_NORMAL, "底色 + press → 按压态底色"),
    (r"(_with_press|_press_bg|_press_color)", "pressed", TIER_NORMAL,
     "带 press 的底色 → 按压态"),
    (r"(bg|background|fill|surface|item|cell|tab|button|btn)[a-z0-9_]*"
     r"(selected|checked|select)\b|(selected|checked|select)[a-z0-9_]*"
     r"(bg|background|fill|color|cl)\b",
     "selected", TIER_NORMAL, "底色 + selected/checked → 选中态底色"),
    (r"(_selected|_select_color|_checked)(_|$)", "selected", TIER_NORMAL,
     "selected/checked 结尾 → 选中态底色"),

    # ---- 4.6 头像占位 ---------------------------------------------------
    (r"(avatar_placeholder|placeholder|default_avatar|avatar_bg|head_img_bg|"
     r"default_circle_avatar|member_place_holder|profile_card_bg)", "avatar_placeholder", TIER_STRONG,
     "头像 / 占位图底色 → avatar_placeholder"),
    (r"(avatar|head_img|headimg)", "avatar_placeholder", TIER_NORMAL, "头像相关底色"),

    # ---- 4.7 容器 / 背景 / 表面 -----------------------------------------
    (r"common_background_white", "surface", TIER_STRONG,
     "common_background_white（卡片/列表底）→ surface"),
    (r"(page_bg|main_bg|window_bg|root_bg|setting_page_bg|list_bg)$", "background", TIER_STRONG,
     "页面级底色 → background"),
    (r"(_bg|background|bg_color|bg_cl)$", "surface", TIER_NORMAL, "以 bg 结尾 → surface"),
    (r"(card_bg|panel_bg|dialog_bg|bottom_dialog|pop_menu_bg|menu_bg)", "surface", TIER_NORMAL,
     "卡片/面板/对话框底色 → surface"),
    (r"(search_box|searchbox|input_bg|edit_bg|text_field|toolbar_bg|title_bar_bg)", "surface_variant", TIER_NORMAL,
     "输入框/搜索框/标题栏底 → surface_variant"),
    (r"(gray_bg|grey_bg|f5f5f5|f7f7f7|f0f0f0)", "surface_variant", TIER_NORMAL,
     "浅灰底色 → surface_variant"),
    (r"(mask|scrim|shadow|overlay|dim_)", "unknown", TIER_WEAK,
     "遮罩/阴影类 → 暂不映射（避免把蒙层改成实色）"),

    # ---- 4.8 文字色 -----------------------------------------------------
    (r"(disable|disabled)", "text_disabled", TIER_NORMAL, "disable → 禁用态"),
    (r"(gray|grey|secondary|muted|minor|caption|hint|sub_text|subtext|desc)", "text_secondary", TIER_NORMAL,
     "gray/secondary/hint/desc → 次级文字"),
    (r"(white_)?(text|txt|font|title|label|content|name|nick).*(on_|over_)", "on_primary", TIER_NORMAL,
     "on_xxx 文字 → 强调色上的文字"),
    (r"(btn_text|button_text|on_button|btn_label)", "on_primary", TIER_NORMAL,
     "按钮文字 → on_primary"),
    (r"(primary|main|body|title|content|label|nickname|name)_text", "text_primary", TIER_NORMAL,
     "主标题/正文 → text_primary"),
    (r"(black|dark)_text|text_black", "text_primary", TIER_NORMAL, "黑色正文 → text_primary"),
    (r"(text|txt|font)(_color|_cl)?$", "on_surface", TIER_NORMAL,
     "泛指文字色 → on_surface（底色上的主文字）"),
    (r"(text|txt|font)_color", "on_surface", TIER_NORMAL, "文字颜色 → on_surface"),
    (r"variant", "on_surface_variant", TIER_NORMAL, "variant → on_surface_variant"),

    # ---- 4.9 容器上的文字（on_xxx）---------------------------------------
    (r"on_surface", "on_surface", TIER_STRONG, "on_surface"),
    (r"on_surface_variant", "on_surface_variant", TIER_STRONG, "on_surface_variant"),
    (r"on_primary", "on_primary", TIER_STRONG, "on_primary"),
]

COMPILED_RULES = [(re.compile(pat), role, tier, note) for pat, role, tier, note in RULES]


def rule_roles_for_name(norm):
    """对一个规整后的资源名，返回 [(role, tier, 规则说明)]。"""
    hits = []
    for rx, role, tier, note in COMPILED_RULES:
        if rx.search(norm):
            hits.append((role, tier, note))
    return hits


# ---- style 名 → role（style 名可读时的辅助证据）-------------------------
STYLE_NAME_RULES = [
    (r"chat_?bubble|message_bubble", "chat_bubble_self"),
    (r"tab_bar|tabbar|bottom_tab", "surface"),
    (r"dialog", "surface"),
    (r"action_sheet", "surface"),
    (r"title", "text_primary"),
    (r"button", "primary"),
    (r"edit", "surface_variant"),
]

COMPILED_STYLE_RULES = [(re.compile(p), r) for p, r in STYLE_NAME_RULES]

# framework attr id：android:textColor / android:background
ANDROID_TEXT_COLOR_ATTR = 0x01010098
ANDROID_BACKGROUND_ATTR = 0x010100D4

# android:textColor / android:background 这类 framework 属性语义是否直接给出具体角色。
# 默认关闭：同一个 android:textColor 既可能是主文字也可能是次级说明文字，
# 直接钉死 role 容易错映射；只把它们当作「族别提示」更保守。
USE_ATTR_ROLE_EVIDENCE = False


# --------------------------------------------------------------------------
# 五、值级别投票：一个 ARGB 值最终是什么 role
# --------------------------------------------------------------------------

# 角色族：用来消解「同一个值同时承担多种语义」的冲突。
# 族优先级（数字越小越优先）只用于「支持度完全相同」时兜底；
# 真正的主排序键是「该族下所有角色的支持名字数之和」。
ROLE_FAMILY = {
    "primary": "semantic",          # 品牌 / 强调色
    "error": "semantic",            # 错误色
    "tab_indicator": "semantic",    # 选中指示
    "surface": "container",         # 卡片 / 列表底
    "background": "container",      # 页面底
    "surface_variant": "container", # 次级容器底
    "primary_container": "container",
    "avatar_placeholder": "container",
    "chat_bubble_self": "bubble",
    "chat_bubble_other": "bubble",
    "on_primary": "text",
    "on_surface": "text",
    "on_surface_variant": "text",
    "text_primary": "text",
    "text_secondary": "text",
    "text_disabled": "text",
    "chat_bubble_self_text": "text",
    "chat_bubble_other_text": "text",
    "selected": "state",            # 选中态 / 按压态（由底色派生，优先级最低）
    "pressed": "state",
    "ripple": "state",
    "divider": "line",              # 线条（最容易被大底色覆盖）
    "outline": "line",
    "outline_variant": "line",
}
FAMILY_RANK = {
    "semantic": 0,
    "container": 1,
    "bubble": 2,
    "text": 3,
    "state": 4,
    "line": 5,
}
# 「framework attr 证据」给对应族加的等价支持票数
# （某个颜色被 style 当作 android:textColor / android:background 使用过，
#   是很强的族归属证据）
FAMILY_FLAG_BONUS = 5


class RoleEvidence(object):
    """某个 ARGB 值上的角色证据。"""

    def __init__(self):
        self.roles = collections.defaultdict(dict)   # role -> {name: (tier, note)}
        self.names = set()                           # 出现过的资源名
        self.readable_names = set()
        self.text_color = False                      # 是否被当作文字色使用
        self.background = False                      # 是否被当作底色使用
        self.night_of_day = collections.defaultdict(set)  # role -> {夜间值}

    def add(self, role, tier, note, name):
        if role == "unknown":
            return
        slot = self.roles[role]
        prev = slot.get(name)
        if prev is None or tier > prev[0]:
            slot[name] = (tier, note)

    def score(self, role):
        """得分 = 最高证据等级 * 10 + 支持该角色的不同名字数（最多 5）。"""
        if role not in self.roles:
            return 0
        best = max(t for (t, _n) in self.roles[role].values())
        support = len(self.roles[role])
        return best * 10 + min(support, 5)

    # -- 家族统计 ---------------------------------------------------------
    def family_support(self, cands):
        """返回 {族名: (最高证据等级, 支持度)}。

        支持度 = 该族下各角色支持名字数之和（外加 framework attr 证据的加成票，
        只对候选里真实出现的族生效）；最高证据等级用于同族/跨族比较时
        让「强证据的族」压过「只靠弱证据堆出来的族」。
        """
        fam = collections.defaultdict(lambda: [0, 0])
        present = set()
        for role in cands:
            f = ROLE_FAMILY.get(role, "state")
            fam[f][0] = max(fam[f][0], max(t for (t, _n) in self.roles[role].values()))
            fam[f][1] += len(self.roles[role])
            present.add(f)
        if self.text_color and "text" in present:
            fam["text"][1] += FAMILY_FLAG_BONUS
        if self.background and "container" in present:
            fam["container"][1] += FAMILY_FLAG_BONUS
        return {k: (v[0], v[1]) for k, v in fam.items()}

    def best(self, value=None):
        """返回 (role, tier, 支撑理由列表)。证据不足返回 ('unknown', 0, [])。

        消解顺序：
          1) 剔除证据等级低于 MIN_TIER 的候选；
          2) 语义自洽性过滤（半透明不当底色、灰色不当品牌色……）；
          3) 极亮 / 极暗的值在「容器族」与「文字族」之间二选一
             （近白优先当底色，近黑优先当文字色）；
          4) 按「族」聚合支持度，取支持度最高的族
             （framework attr 的 textColor/background 证据计入加成）；
          5) 族内选角色：容器族按「被当作底色的广度」优先
             （surface 比 background 更贴近 MD3 通用底色），
             其余族按「证据等级」优先；
          6) 再按支持度、ROLE_PRIORITY 兜底。
        """
        if not self.roles:
            return "unknown", 0, []
        # 1) 证据等级
        tiers = {}
        for role, slot in self.roles.items():
            tiers[role] = max(t for (t, _n) in slot.values())
        max_tier = max(tiers.values())
        if max_tier < MIN_TIER:
            return "unknown", max_tier, []
        cands = {r: t for (r, t) in tiers.items() if t >= MIN_TIER}
        # 2) 语义自洽性过滤
        if value is not None:
            cands = {r: t for (r, t) in cands.items() if role_sanity(r, value)}
        if not cands:
            return "unknown", max_tier, []
        # 3) 极亮 / 极暗：容器 vs 文字二选一
        cont = {r for r in cands if ROLE_FAMILY.get(r) == "container"}
        txt = {r for r in cands if ROLE_FAMILY.get(r) == "text"}
        if cont and txt and value is not None:
            lum = luminance(value)
            if lum >= 0.90:
                cands = {r: t for (r, t) in cands.items() if r not in txt}
            elif lum <= 0.15:
                cands = {r: t for (r, t) in cands.items() if r not in cont}
        if not cands:
            return "unknown", max_tier, []
        # 4) 选族：先比族内最高证据等级，再比支持度
        fam = self.family_support(cands)
        best_fam = max(fam.items(),
                       key=lambda kv: (kv[1][0], kv[1][1], -FAMILY_RANK.get(kv[0], 9)))[0]
        cands = {r: t for (r, t) in cands.items()
                 if ROLE_FAMILY.get(r, "state") == best_fam}
        # 5) 族内选角色（max() 取最大元组，所以「越多越好」的项保持正数）
        if best_fam == "container":
            key = lambda r: (len(self.roles[r]), tiers[r], -ROLE_RANK.get(r, 99))
        else:
            key = lambda r: (tiers[r], len(self.roles[r]), -ROLE_RANK.get(r, 99))
        winner = max(cands, key=key)
        reasons = sorted(self.roles[winner].items(), key=lambda kv: -kv[1][0])
        return winner, tiers[winner], [(n, t, note) for (n, (t, note)) in reasons]


# --------------------------------------------------------------------------
# 六、主流程
# --------------------------------------------------------------------------

def luminance(argb):
    """感知亮度（0..1），用于文字色 / 底色的细分判定。"""
    r = (argb >> 16) & 0xFF
    g = (argb >> 8) & 0xFF
    b = argb & 0xFF
    return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0


def saturation(argb):
    r = (argb >> 16) & 0xFF
    g = (argb >> 8) & 0xFF
    b = argb & 0xFF
    mx, mn = max(r, g, b), min(r, g, b)
    if mx == 0:
        return 0.0
    return (mx - mn) / float(mx)


def role_sanity(role, value):
    """角色与颜色值是否自洽；不自洽的组合一律剔除（宁可少映射）。"""
    if value is None:
        return True
    alpha = (value >> 24) & 0xFF
    if alpha == 0:
        # 全透明色不能映射：换成不透明色会把本该透明的控件画出实色
        return False
    lum = luminance(value)
    sat = saturation(value)
    if role in CONTAINER_ROLES and alpha < 0x80:
        # 半透明色几乎都是遮罩/蒙层，不能当容器底色
        return False
    if role == "primary":
        # 品牌色必须是有彩度的颜色，排除黑/白/灰
        return sat >= 0.30 and 0.08 <= lum <= 0.95
    if role == "error":
        # 错误色必须偏红（有色度），灰色描边不算
        return sat >= 0.30
    if role == "on_primary":
        # 强调色上的文字应当是亮色
        return lum >= 0.45
    if role in ("on_surface", "on_surface_variant", "text_primary",
                "text_secondary", "text_disabled"):
        # 文字色不应是接近纯白（那是「强调色上的文字」on_primary 的事）
        return lum <= 0.93
    if role in ("chat_bubble_self_text", "chat_bubble_other_text"):
        return True
    return True


def build(table, resolver, apk_reader):
    """主流程：解析资源 -> 收集证据 -> 产出映射表。"""
    evidence = {}          # ARGB -> RoleEvidence（值级：跨资源聚合）
    id_evidence = {}       # color id -> RoleEvidence（id 级：精确到某个资源）
    resource_info = {}     # color id -> 解析结果
    value_names = collections.defaultdict(collections.Counter)  # ARGB -> Counter(语义可读资源名)
    value_names_all = collections.defaultdict(collections.Counter)  # ARGB -> Counter(全部资源名)

    def ev_for(value):
        e = evidence.get(value)
        if e is None:
            e = RoleEvidence()
            evidence[value] = e
        return e

    def id_ev_for(rid):
        e = id_evidence.get(rid)
        if e is None:
            e = RoleEvidence()
            id_evidence[rid] = e
        return e

    # ---- 6.1 逐个 color 资源解析出日间 / 夜间 ARGB ----------------------
    for rid, info in table.colors.items():
        day = resolver.value_of(rid)
        night = resolver.night_of(rid)
        if night is None:
            night = resolver.embedded_night(rid, day)
        name = info["name"]
        resource_info[rid] = {"name": name, "day": day, "night": night}
        # 记录「值 → 全部资源名」，供 JSON 的 samples 字段使用（即使最终 unknown）
        for v in (day, night):
            if v is not None:
                value_names_all[v][name] += 1

    # ---- 6.2 收集「资源名 → role」证据 ---------------------------------
    for rid, info in table.colors.items():
        day = resource_info[rid]["day"]
        night = resource_info[rid]["night"]
        raw_entries = table.colors[rid]["entries"]
        # 语义名：优先 color 资源名；资源名被混淆时退回 selector xml 的文件名
        sem_names = []
        if READABLE.search(info["name"]):
            sem_names.append(info["name"])
        for qual, raw in raw_entries:
            m = XML_COLOR.match(raw.strip())
            if m:
                base = os.path.basename(m.group(1))[:-4]
                if READABLE.search(base):
                    sem_names.append(base)
        if not sem_names:
            continue
        for sem in sem_names:
            norm = norm_name(sem)
            # qui_ 前缀是 QQ 自有设计 token，语义最明确，优先且只用它
            quiet = qui_token_role(norm)
            hits = [quiet] if quiet is not None else rule_roles_for_name(norm)
            for role, tier, note in hits:
                for value in (day, night):
                    if value is None:
                        continue
                    # 全透明色（alpha=0）不参与映射：运行时若替换成不透明色
                    # 会把“本来透明”的控件画出实色，属于明显破坏
                    if (value >> 24) == 0:
                        continue
                    ev_for(value).add(role, tier, note, sem)
                    id_ev_for(rid).add(role, tier, note, sem)
                    value_names[value][sem] += 1
            # 文字 / 底色族的后代细分（仅在有名字证据时才做）
            roles_here = {r for (r, _t, _n) in hits}
            for value in (day, night):
                if value is None:
                    continue
                if (value >> 24) == 0:
                    continue
                ev = ev_for(value)
                if any(r.startswith("text_") or r.startswith("on_") for r in roles_here):
                    ev.text_color = True
                if any(r in ("surface", "background", "surface_variant") for r in roles_here):
                    ev.background = True

    # ---- 6.3 style → 颜色关联 ------------------------------------------
    #   证据来源有两种：
    #   a) style 名可读时，按 style 名关键字推断角色（如 ChatBubble* → chat_bubble_*）
    #   b) framework 属性语义：android:textColor → 文字色，android:background → 底色
    #      （属性语义与 style 名是否被混淆无关，因此对所有 style 都采信）
    name_to_ids = collections.defaultdict(list)
    for rid2, info in table.colors.items():
        name_to_ids[info["name"]].append(rid2)
    for rid, st in table.styles.items():
        style_role = None
        if READABLE.search(st["name"]):
            norm = norm_name(st["name"])
            for rx, role in COMPILED_STYLE_RULES:
                if rx.search(norm):
                    style_role = role
                    break
        for attr_id, attr_name, value in st["items"]:
            if not value.startswith("@color/"):
                continue
            cname = value[len("@color/"):]
            # 属性语义证据：textColor=文字，background=底色。
            # 只作为「族别提示」（text_color / background 标记）参与消解，
            # 不直接给出具体角色——因为同一个 android:textColor 既可能是主文字
            # 也可能是次级说明文字，直接钉死 role 容易错映射。
            attr_role = None
            if attr_id == ANDROID_TEXT_COLOR_ATTR:
                attr_role = "text_primary"
            elif attr_id == ANDROID_BACKGROUND_ATTR:
                attr_role = "surface"
            if style_role is None and attr_role is None:
                continue
            for rid2 in name_to_ids.get(cname, ()):
                for value2 in (resource_info[rid2]["day"], resource_info[rid2]["night"]):
                    if value2 is None or (value2 >> 24) == 0:
                        continue
                    if style_role:
                        ev_for(value2).add(style_role, TIER_NORMAL,
                                           "style %s → %s" % (st["name"], style_role),
                                           cname)
                        id_ev_for(rid2).add(style_role, TIER_NORMAL,
                                            "style %s → %s" % (st["name"], style_role),
                                            cname)
                    if attr_role and USE_ATTR_ROLE_EVIDENCE:
                        note = "android:%s" % ("textColor" if attr_role == "text_primary"
                                               else "background")
                        ev_for(value2).add(attr_role, TIER_NORMAL,
                                           "style %s %s" % (st["name"], note), cname)
                        id_ev_for(rid2).add(attr_role, TIER_NORMAL,
                                            "style %s %s" % (st["name"], note), cname)
                    if attr_id == ANDROID_TEXT_COLOR_ATTR:
                        ev_for(value2).text_color = True
                        id_ev_for(rid2).text_color = True
                    elif attr_id == ANDROID_BACKGROUND_ATTR:
                        ev_for(value2).background = True
                        id_ev_for(rid2).background = True

    # ---- 6.4 同值聚类补强：一个值被多个同类语义名字引用 ------------------
    #   （例如 #ffffffff 同时是 common_background_white / xxx_card_bg，
    #     证据等级相同则靠支持名字数量 + 美化价值排序决定）
    #   RoleEvidence.best() 已经包含支持名字数与 ROLE_PRIORITY 排序。

    # ---- 6.5 补齐没有名字证据的值（它们会落到 role = unknown）-----------
    for rid, ri in resource_info.items():
        for value in (ri["day"], ri["night"]):
            if value is not None:
                ev_for(value)

    return evidence, id_evidence, resource_info, value_names, value_names_all


def manual_overrides():
    """人工指定的强证据（少量、明确无歧义的经典 QQ 色）。"""
    return {
        # QQ 品牌蓝
        0xFF0079FF: ("primary", "QQ 品牌蓝 #ff0079ff（action_sheet_button_blue）"),
        0xFF017AFF: ("primary", "QQ 通用强调蓝 #ff017aff"),
        0xFF0099FF: ("primary", "QQ 蓝 #ff0099ff"),
        0xFF12B7F5: ("primary", "QQ 主题蓝 #ff12b7f5"),
        0xFF00CAFC: ("primary", "QQ 蓝 #ff00cafc"),
        0xFF3E86DE: ("primary", "QQ 蓝 #ff3e86de"),
        # 经典错误红
        0xFFFD472B: ("error", "action_sheet_button_red"),
        0xFFFF5722: ("error", "QQ 橙红 #ffff5722"),
        0xFFFF7043: ("error", "QQ 橙红 #ffff7043"),
    }


def build_json(table, evidence, id_evidence, resource_info, value_names,
               value_names_all, overrides, apk_path):
    """组装最终 JSON。"""
    # 值 → role
    value_roles = {}
    role_dist = collections.Counter()
    # 预先统计每个值出现在多少个 color 资源条目里（同一资源的 day/night 各算一条）
    hits_counter = collections.Counter()
    for rid, info in table.colors.items():
        ri = resource_info[rid]
        if ri["day"] is not None:
            hits_counter[ri["day"]] += 1
        if ri["night"] is not None:
            hits_counter[ri["night"]] += 1

    def samples_of(value):
        """samples：语义可读名优先，但至少保留 1 个混淆名（便于对照 aapt2 资源表定位），最多 5 条。"""
        readable = sorted(value_names.get(value, collections.Counter()).items(),
                          key=lambda kv: (-kv[1], kv[0]))
        all_names = sorted(value_names_all.get(value, collections.Counter()).items(),
                           key=lambda kv: (-kv[1], kv[0]))
        readable_set = set(n for (n, _c) in readable)
        out = ["color/" + n for (n, _c) in readable[:4]]
        # 混入混淆名，保证样例里能看到被混淆后的真实资源名
        for n, _c in all_names:
            if len(out) >= 5:
                break
            if n in readable_set:
                continue
            out.append("color/" + n)
        # 仍不足 5 条时用剩余可读名补齐
        for n, _c in readable:
            if len(out) >= 5:
                break
            if "color/" + n not in out:
                out.append("color/" + n)
        return out[:5]

    for value, ev in evidence.items():
        role, tier, reasons = ev.best(value)
        if value in overrides:
            role, note = overrides[value]
            reasons = [(note, TIER_STRONG, "manual")]
        # hits：该值在多少个 color 资源条目里出现
        hits = hits_counter.get(value, 0)
        samples = samples_of(value)
        if role == "unknown":
            # 证据不足：保留条目但标成 unknown，运行时跳过即可
            role_dist["unknown"] += 1
            value_roles[str(value)] = {"role": "unknown",
                                       "hits": hits,
                                       "samples": samples}
            continue
        value_roles[str(value)] = {"role": role, "hits": hits, "samples": samples}
        role_dist[role] += 1

    # id → role：优先用「这个资源自己的」语义证据，退化时才用值级角色
    id_roles = {}
    for rid, ri in resource_info.items():
        day = ri["day"]
        night = ri["night"]
        role = None
        iev = id_evidence.get(rid)
        if iev is not None:
            r_day, _t, _rs = iev.best(day)
            if r_day != "unknown":
                role = r_day
        if role is None:
            for v in (day, night):
                if v is None:
                    continue
                vr = value_roles.get(str(v))
                if vr and vr["role"] != "unknown":
                    role = vr["role"]
                    break
        if role is None:
            continue
        entry = {"role": role, "name": "color/" + ri["name"]}
        if day is not None:
            entry["value"] = "#%08x" % day
        if night is not None:
            entry["night"] = "#%08x" % night
        id_roles["0x%08x" % rid] = entry

    distinct = len(value_roles)
    mapped = sum(1 for v in value_roles.values() if v["role"] != "unknown")
    unmapped = distinct - mapped

    doc = {
        "qq_version": QQ_VERSION,
        "qq_version_code": QQ_VERSION_CODE,
        "generated_at": datetime.datetime.now(datetime.timezone.utc)
                                 .replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "value_roles": {k: value_roles[k] for k in sorted(value_roles, key=int)},
        "id_roles": {k: id_roles[k] for k in sorted(id_roles)},
        "stats": {
            "distinct_values": distinct,
            "mapped_values": mapped,
            "unmapped_values": unmapped,
        },
    }
    return doc, role_dist


# --------------------------------------------------------------------------
# 七、dex 关键字扫描（补充证据 + 报告素材）
# --------------------------------------------------------------------------

DEX_KEYWORDS = (
    "bubble", "Bubble", "ChatBubble", "chat_bubble",
    "ConversationList", "Conversation", "AIO", "MsgItem", "MessageItem",
    "TabBar", "BottomTab", "TabIndicator", "MainTab",
    "Divider", "divider", "分割线", "气泡", "消息", "聊天",
    "ColorStateList", "getColor", "setTextColor", "setBackgroundColor",
)


def scan_dex(dex_dir):
    """在 dex 里扫关键字，返回 {关键字: [命中的类名/方法名]}。"""
    hits = collections.defaultdict(set)
    if not dex_dir or not os.path.isdir(dex_dir):
        return hits
    # dex 里的字符串以 MUTF-8 存放，可打印 ASCII 直接按字节匹配
    pattern = re.compile(rb"[\x20-\x7e]{4,120}")
    for fn in sorted(os.listdir(dex_dir)):
        if not fn.endswith(".dex"):
            continue
        path = os.path.join(dex_dir, fn)
        try:
            with open(path, "rb") as fh:
                blob = fh.read()
        except OSError:
            continue
        for m in pattern.finditer(blob):
            try:
                s = m.group(0).decode("ascii")
            except Exception:
                continue
            for kw in DEX_KEYWORDS:
                if kw in s:
                    hits[kw].add(s)
    return hits


# --------------------------------------------------------------------------
# 八、命令行
# --------------------------------------------------------------------------

def main(argv=None):
    ap = argparse.ArgumentParser(
        description="生成 ModernQQ 的 QQ 换肤映射表 qq_skin_map.json")
    ap.add_argument("--resources", required=True,
                    help="aapt2 dump resources 的输出（qq_resources.txt）")
    ap.add_argument("--apk", default=None,
                    help="原始 APK（可选，用于解析 selector xml 里的真实颜色）")
    ap.add_argument("--dex", default=None,
                    help="已解出的 dex 目录（可选）")
    ap.add_argument("--out", required=True, help="输出的 json 路径")
    ap.add_argument("--apk-version", default=QQ_VERSION, help="QQ 版本号")
    ap.add_argument("--apk-version-code", type=int, default=QQ_VERSION_CODE,
                    help="QQ versionCode")
    args = ap.parse_args(argv)

    if not os.path.isfile(args.resources):
        sys.stderr.write("找不到 resources 文件：%s\n" % args.resources)
        return 2

    print("[1/5] 解析 %s ..." % args.resources)
    table = parse_resources(args.resources)
    print("      color=%d style=%d attr=%d drawable=%d" % (
        len(table.colors), len(table.styles), len(table.attrs),
        table.type_counts.get("drawable", 0)))

    apk_reader = ApkColorReader(args.apk)
    resolver = ColorValueResolver(table, apk_reader)

    print("[2/5] 解析颜色值（含 selector xml）...")
    evidence, id_evidence, resource_info, value_names, value_names_all = build(
        table, resolver, apk_reader)
    print("      distinct ARGB = %d" % len(evidence))

    print("[3/5] 应用人工强证据覆盖 ...")
    overrides = manual_overrides()

    print("[4/5] 组装 json ...")
    doc, role_dist = build_json(table, evidence, id_evidence, resource_info,
                                 value_names, value_names_all, overrides, args.apk)

    out_dir = os.path.dirname(os.path.abspath(args.out))
    if out_dir and not os.path.isdir(out_dir):
        os.makedirs(out_dir, exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as fh:
        json.dump(doc, fh, ensure_ascii=False, indent=2, sort_keys=False)
        fh.write("\n")

    print("[5/5] 写入 %s" % args.out)
    st = doc["stats"]
    print("      distinct=%d mapped=%d unmapped=%d id_roles=%d" % (
        st["distinct_values"], st["mapped_values"], st["unmapped_values"],
        len(doc["id_roles"])))
    for role, cnt in role_dist.most_common():
        print("        %-22s %d" % (role, cnt))

    if args.dex:
        print("      dex 关键字扫描: %s" % args.dex)
        scan_dex(args.dex)

    apk_reader.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
