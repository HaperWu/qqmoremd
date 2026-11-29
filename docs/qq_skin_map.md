# QQ 9.3.85 换肤映射表分析报告

| 项目 | 值 |
| --- | --- |
| 目标宿主 | QQ `com.tencent.mobileqq` 9.3.85（versionCode 16920） |
| 运行时产物 | `app/src/main/assets/qq_skin_map.json` |
| 生成脚本 | `tools/build_skin_map.py`（Python 3，仅标准库，可重复执行） |
| 数据源 | `.apk/qq_resources.txt`（`aapt2 dump resources` 全量输出，279585 行）<br>`.apk/qq-9.3.85.apk`（只读解析 `res/` 下的 ColorStateList XML）<br>`.apk/dex/`（`classes*.dex`，用于交叉验证语义） |
| 模块 | `io.github.haperwu.qqmoremd`（LSPosed / libxposed API 102） |

---

## 0. 结论速览

| 指标 | 数值 | 说明 |
| --- | --- | --- |
| 收集到的不同 ARGB 值 | **1890** | QQ 全部 color 资源日间值 + 夜间值去重后的结果 |
| 已判定角色 | **224**（11.9%） | `value_roles[...].role != "unknown"` |
| 未判定（`unknown`） | **1666**（88.1%） | 保守策略下的刻意留白，见 §4 |
| 收录 `id_roles` 的资源 ID | **3182** | 精确匹配通道，`0x7f06xxxx` |

### 为什么按「值」查表而不是按「资源 ID」查表

QQ 每次升级都会重新混淆资源 ID——9.3.85 的主界面颜色已经被打散成 `color/0`…`color/N`（4096 个不同名字里 3543 个长度 ≤ 3）。按 ID 建表升级即失效；按 ARGB 值建表则跨版本稳定，只要颜色本身没被改。

### 运行时用法（两条通道）

```
Resources.getColor(id, theme) ──┐
Resources.getColor(id) ─────────┴─→ ARGB(int)
                                     │
              value_roles[str(0xFFRRGGBB)]  ──→ { role, hits, samples }   ← 主通道（跨版本）
              id_roles["0x" + hex(id)]      ──→ { role, name, value, night } ← 补充通道（精确）
                                     │
                                     └─→ role ──→ MD3 色板取色
```

`value_roles` 的 key 是**无符号十进制 ARGB**（`#fff5f6fa` → `4294309626`），运行时拿到的 `int` 直接 `String.valueOf(colorInt)` 即可命中，无需再做符号位处理。

---

## 1. 资源总览

### 1.1 各类型资源数量（`aapt2 dump resources` 全表 20 个 type 段）

| type | 数量 | type | 数量 |
| --- | ---: | --- | ---: |
| id | 39694 | raw | 276 |
| string | 36506 | array | 131 |
| drawable | 24799 | integer | 107 |
| layout | 10694 | xml | 51 |
| **color** | **6751** | animator | 39 |
| dimen | 6300 | interpolator | 16 |
| attr | 3577 | mipmap | 13 |
| **style** | **2776** | bool | 8 |
| anim | 888 | menu | 8 |
| | | fraction | 6 |
| | | plurals | 1 |

package = `com.tencent.mobileqq`。

### 1.2 night 限定符

全表 `night` 相关限定符条目共 **55** 条：

| type | night 条目数 | 说明 |
| --- | ---: | --- |
| style | 40 | 多数是 `night` / `night-v29` 的整套派生 style |
| drawable | 9 | 夜间态的 drawable（多为 selector / 图片目录） |
| **color** | **6** | 3 条 `(night-v29)` 字面色 + 3 条 `(night)` selector xml |

color 段的 6 条 night 限定符：

| 资源 ID | 名称 | 值 | 说明 |
| --- | --- | --- | --- |
| `0x7f0606ad` | `color/cyz` | `#ff262626` | 夜间深灰底（`(night-v29)`） |
| `0x7f0606ae` | `color/cz0` | `#ffe6e6e6` | 夜间分割线（`(night-v29)`） |
| `0x7f0606af` | `color/cz1` | `#ff808080` | 夜间次级文字（`(night-v29)`） |
| `0x7f0606b0/1/2` | `color/bv8`、`color/bv_`、`color/bva` | selector XML | `(night)` 限定的状态列表 |

**结论：QQ 的深色模式绝大部分不是靠 `night` 限定符实现的**，而是靠「资源名内嵌 day/night 双色值」的写法。共发现 **34 个** `guild_skin_color_<dayhex>_<nighthex>` 与 `guild_api_color_<dayhex>_<nighthex>` 形态的资源，例如：

| 资源 | 日间 | 夜间 |
| --- | --- | --- |
| `color/guild_api_color_ffffff_313138` | `#ffffffff` | `#ff313138`（QQ 夜间主底色） |
| `color/guild_api_color_999999_5d6064` | `#ff999999` | `#ff5d6064`（夜间次级文字） |
| `color/guild_api_color_f0f2f6_788196` | `#fff0f2f6` | `#ff788196` |

脚本对这些资源做了特殊处理：只有当**名字里写的 day hex 与实际日间值一致**时才认定夜间色，从而把夜间色写进 `id_roles[...].night`，同时该夜间值也进入 `value_roles`（这样深色模式下 hook 拿到夜间 ARGB 同样能被映射）。

### 1.3 color 资源的取值构成

6751 个 color 资源的默认条目：

| 取值形态 | 数量 | 解析情况 |
| --- | ---: | --- |
| hex 字面量 | 4164（1648 个不同 hex 值） | 直接可读 |
| selector XML | 1856 | 解析 `res/` 下的 ColorStateList，取默认态 item 的 `android:color`（支持 `@color/xxx` 引用，递归深度 ≤ 8） |
| `@color/xxx` 别名 | 654 | 递归解析别名指向的最终 hex |
| 其它引用 | 77 | 其中 347 个 color 资源的默认态指向 **Android framework 颜色**（`@0x0106xxxx`），**刻意不解析** |

> **为什么不解 framework 颜色**：`android.R.color.*` 是系统色，不属于 QQ 主题色；且离线环境无法可靠获得 `id → 值` 映射，猜错会直接污染映射表。它们解析出的 `#ffffffff` / `#ff000000` 本来就已通过 QQ 自己的资源进入映射表，不影响覆盖。

### 1.4 资源名可读性（决定了判定策略）

| type | 总数 | 名字可读（含 ≥4 个连续字母） | 比例 |
| --- | ---: | ---: | ---: |
| color | 6751 | 1192 | 17.6% |
| style | 2776 | 35 | 1.3% |
| attr | 3577 | 5 | 0.1% |

可读的 style 名只有 `AppTheme`、`action_sheet_content_style`、`action_sheet_btn_style`、`action_sheet_title_style`、`TitleText`、`TitleBtn`、`midas_tx`、`midas_tx.price`、`C6_Font`、`DialogNoBackground`、`qZoneInputDialog` 等少数几个；可读 attr 只有 `content`、`icon`、`qw_frcolor`、`tabbar_bg`、`title`。

**结论：style 名这一路证据非常弱，角色判定主要依靠「color 资源名」+「framework 属性语义」+「`qui_` 设计 token 体系」三条主线。**

---

## 2. 样式 → 颜色关联（角色判定的主要证据）

### 2.1 可读 style 名 → color → ARGB → role

| style | 引用的 color | ARGB | 判定 role | 判定依据 |
| --- | --- | --- | --- | --- |
| `TitleText` | `color/skin_bar_text` | `#ffffffff` | text_primary | style 名含 `Title` → 标题文字；且被大量 style 当 `android:textColor` |
| `TitleBtn` | `color/skin_bar_btn` | `#ffffffff` | text_primary | 标题栏按钮文字 |
| `action_sheet_btn_style` | `color/skin_action_sheet_item` | `#ff000000` | surface | style 名含 `action_sheet` → 弹层容器底色 |
| `action_sheet_title_style` | `color/skin_action_sheet_title` | `#ff777777` | surface | 同上（灰字但色值同族） |
| `action_sheet_secondary_title_style` | `color/skin_action_sheet_title` | `#ff777777` | surface | 同上 |
| `DialogNoBackground` | `color/ajr` | `#00ffffff` | surface | style 名含 `Dialog` → 对话框底色 |
| `qZoneInputDialog` | `color/abu` / `color/a7l` | `#00ffffff` / `#fffdcb42` | surface / error | 对话框底 + 输入框高亮 |
| `midas_tx` | `color/n8` | `#ff000000` | text_primary | `tx` = text 缩写 |
| `midas_tx.price` | `color/n_` | `#ffff8444` | text_primary | 价格文字（橙色） |
| `C6_Font` | `color/skin_gray3` | `#ffa6a6a6` | text_secondary | 字体样式 + 灰色值 |
| `AppTheme` | （父 style） | — | — | 全局主题，仅作为父级引用 |

### 2.2 framework 属性引用统计（`android:textColor` / `android:background`）

这是**量最大**的样式侧证据。脚本统计了全部 2776 个 style 对 color 资源的引用：

| ARGB | 被当作 `android:textColor` | 被当作 `android:background` | 最终 role |
| --- | ---: | ---: | --- |
| `#ffffffff` | 110 | 5 | surface |
| `#ff000000` | 37 | 0 | text_primary |
| `#e6000000` | 28 | 0 | text_primary |
| `#ffb0b3bf` | 27 | 0 | text_secondary |
| `#8f3c3c43` | 12 | 0 | text_secondary |
| `#ff808080` | 12 | 0 | text_secondary |
| `#ff214ca5` | 1 | 0 | primary |
| `#ff0079ff` | 1 | 0 | primary |

> **注意**：`android:textColor` 只说明「这个值被当成文字色用」，并不说明它是 primary / secondary / body 文字中的哪一级。所以脚本把 framework 属性证据降级为**角色族提示**（"这个值属于文字族"），不直接钉死具体角色——否则 `#ff808080`（灰）会被误判成 `text_primary`，`#ff214ca5`（链接紫）会被误判成 `text_primary`。这在开发过程中实测到过，已用 `USE_ATTR_ROLE_EVIDENCE = False` 开关关闭该路径。

### 2.3 `qui_` 设计 token（QDesign 体系）—— 最高价值证据

QQ 9.3.85 内置了一套自己的设计 token，命名为 `qui_{scope}_{group}_{variant}[_{state}]`。共 **202 个**，全部有语义，且**不参与混淆**。这是全表最强的一路证据。

scope：`common` / `button` / `cardlist` / `header`
group：`text` / `icon` / `bg` / `border` / `brand` / `on` / `overlay` / `bubble` / `fill` / `feedback` / `progressbar`
state：`default` / `pressed` / `disable` / `selector` / `active` / `normal` / `stick`

节选（完整 202 条由脚本自动生成）：

| 资源 | ARGB | role |
| --- | --- | --- |
| `color/qui_common_brand_standard` | `#ff0099ff` | primary |
| `color/qui_common_on_brand_primary` | `#ffffffff` | on_primary |
| `color/qui_common_text_primary` | `#e6000000` | text_primary |
| `color/qui_common_text_secondary` | `#8f3c3c43` | text_secondary |
| `color/qui_common_text_tertiary` | `#423c3c43` | on_surface_variant |
| `color/qui_common_text_allwhite_primary` | `#ffffffff` | on_primary |
| `color/qui_common_text_link` | `#ff214ca5` | primary |
| `color/qui_common_icon_primary` | `#ff1a1a1a` | on_surface |
| `color/qui_common_icon_secondary` | `#ff929296` | on_surface_variant |
| `color/qui_common_icon_nav_primary` | `#ff1a1a1a` | on_surface |
| `color/qui_common_bg_middle_standard` | `#fff5f6fa` | background |
| `color/qui_common_bg_middle_light` | `#ffffffff` | background |
| `color/qui_common_bg_nav_primary` | `#ffeff4ff` | surface |
| `color/qui_common_bg_bottom_standard` | `#fff0f0f2` | surface |
| `color/qui_common_bg_aio_01…04` | `#fff0f0f2` | background |
| `color/qui_common_bg_bottom_brand` | `#ffeff4ff` | primary_container |
| `color/qui_common_bg_top_light_pressed` | `#ffe4e4e4` | pressed |
| `color/qui_common_bubble_guest` | `#ffffffff` | chat_bubble_other |
| `color/qui_common_bubble_guest_text_primary` | `#ff1a1c1e` | chat_bubble_other_text |
| `color/qui_common_bubble_guest_text_secondary` | `#ff909094` | chat_bubble_other_text |
| `color/qui_common_bubble_host_top` / `_bottom` | `#ff0099ff` | chat_bubble_self |
| `color/qui_common_bubble_host_text_primary` | `#ffffffff` | chat_bubble_self_text |
| `color/qui_common_border_standard` | `#1a000000` | outline |
| `color/qui_common_border_light` | `#0d000000` | divider |
| `color/qui_common_fill_standard_primary` | `#0a0d1031` | selected |
| `color/qui_common_fill_light_primary` | `#80ffffff` | surface_variant |
| `color/qui_common_overlay_surface_fg` | `#66000000` | unknown（遮罩） |
| `color/qui_common_feedback_error` | `#fff74c30` | error |
| `color/qui_common_feedback_warning` | `#fff0a800` | error |
| `color/qui_button_bg_primary_default` | `#ff0099ff` | primary |
| `color/qui_button_bg_primary_pressed` | `#ff008ae5` | pressed |
| `color/qui_button_bg_primary_disable` | `#800099ff` | surface_variant |
| `color/qui_button_text_primary` | `#ffffffff` | on_primary |
| `color/qui_button_text_error` | `#fff74c30` | error |
| `color/qui_cardlist_card_bg` | `#ffffffff` | surface |
| `color/qui_header_tab_item_color` | `#e6000000` | unknown（选中态文字，未定级） |

### 2.4 dex 交叉验证

在 `.apk/dex/`（`classes.dex` + `classes2..41.dex`）里检索颜色相关关键字，发现 QQ 运行时主题 JSON 的形如：

```json
{ "textColor": "bubble_guest_text_primary", "backgroundColor": "bubble_guest" }
```

统计到的 token 引用（去重 18 个）：

| dex 中的主题字段 | 出现次数 | 对应 qui token | 与 §2.3 语义是否一致 |
| --- | ---: | --- | --- |
| `"textColor": "bubble_guest_text_primary"` | 71 | `qui_common_bubble_guest_text_primary` | ✅ 对方气泡文字 |
| `"backgroundColor": "bubble_guest"` | 22 | `qui_common_bubble_guest` | ✅ 对方气泡底色 |
| `"backgroundColor": "fill_standard_primary"` | 31 | `qui_common_fill_standard_primary` | ✅ 列表填充层 |
| `"backgroundColor": "border_standard"` | 26 | `qui_common_border_standard` | ✅ 标准描边 |
| `"textColor": "bubble_host_text_primary"` | 3 | `qui_common_bubble_host_text_primary` | ✅ 自己气泡文字 |
| `"backgroundColor": "button_bg_primary_default"` | 1 | `qui_button_bg_primary_default` | ✅ 主按钮底色 |
| `"textColor": "button_text_primary_default"` | 1 | `qui_button_text_primary_default` | ✅ 主按钮文字 |
| `"textColor": "brand_standard"` | 1 | `qui_common_brand_standard` | ✅ 品牌色 |
| `"backgroundColor": "bg_mask_safearea_35"` | 1 | `qui_common_bg_mask_safearea_35` | ✅ 安全区遮罩 |
| `"backgroundColor": "overlay_dark"` | 1 | `qui_common_overlay_dark` | ✅ 遮罩层 |

**18 个 token 全部与 §2.3 的 qui 语义一致**，独立验证了这套 token 体系的角色划分正确。

dex 中另外命中的颜色/会话相关类名与方法名（供后续 hook 时定位）：

| 关键字 | 命中数 | 典型命中 |
| --- | ---: | --- |
| `AIO` | 9523 | `AIOMarkdownContentComponentVM`、AIO 消息列表相关类 |
| `bubble` | 1894 | `BubbleMsgItemVBArgs`（气泡消息参数） |
| `MsgItem` | 1541 | 消息 item 渲染 |
| `ConversationList` | 34 | 会话列表页 |
| `chat_bubble` | 5 | 聊天气泡资源名常量 |
| — | — | `GuildMsgItemContentViewClickEvent` |

> dex 中**不含** `common_background_white` 这类 color 资源名——QQ 在代码里用的是 `qui_` token 名与混淆后的 ID，因此 dex 只能交叉验证 token 语义，无法直接反查混淆资源的角色。

---

## 3. 判定规则表

### 3.1 证据强度分级

| tier | 含义 | 例子 |
| --- | --- | --- |
| `TIER_STRONG = 3` | 名称唯一指向该角色，几乎不会错 | `common_background_white` → surface；`on_surface` → on_surface |
| `TIER_NORMAL = 2` | 名称强烈暗示该角色 | `*_divider` → divider；`*_gray` → text_secondary |
| `TIER_WEAK = 1` | 可能有歧义，仅作辅助票 | `*_line` → divider；`bubble*_text` → chat_bubble_other_text |

只有 **tier ≥ 2** 的证据才允许独立决定角色（`MIN_TIER = 2`）。

### 3.2 color 资源名正则规则（`RULES` 表，脚本第 807–916 行）

| 匹配模式 | role | tier | 说明 |
| --- | --- | --- | --- |
| `bubble.*(self\|mine\|own\|right\|out_sent\|sent)` | chat_bubble_self | 3 | 自己的气泡 |
| `(self\|mine\|own)_msg_bg` | chat_bubble_self | 3 | 自己的消息底色 |
| `self_blue_link` | chat_bubble_self | 3 | 自己气泡里的链接蓝 |
| `bubble.*(friend\|other\|peer\|left\|unself\|opponent)` | chat_bubble_other | 3 | 对方气泡 |
| `(friend\|other)_msg_bg` | chat_bubble_other | 3 | 对方消息底色 |
| `(self\|mine).*bubble.*(text\|txt\|font)` | chat_bubble_self_text | 3 | 自己气泡文字 |
| `(friend\|other).*bubble.*(text\|txt\|font)` | chat_bubble_other_text | 3 | 对方气泡文字 |
| `bubble.*(text\|txt\|font)` | chat_bubble_other_text | 1 | 歧义，仅辅助 |
| `^(divider\|divide\|split_line\|splite_line\|separator)` | divider | 3 | 列表分割线 |
| `_(divider\|divide_line\|split_line\|separator)(_\|$)` | divider | 3 | 同上 |
| `(_line)(_\|$)` | divider | 2 | 泛化的 `_line` |
| `outline` | outline | 3 | 描边 |
| `(stroke\|border)` | outline_variant | 2 | 弱描边 |
| `(qq_)?blue_button` / `btn_blue\|blue_btn` / `action_sheet_button_blue` | primary | 3 | 蓝色按钮 |
| `(blue_tips\|tips_blue\|blue_bg\|blue_container)` | primary_container | 3 | 蓝色提示底 |
| `(theme_color\|brand\|accent\|qq_blue)` | primary | 3 | 主题色 |
| `default_circle_indicator_fill_color` | primary | 3 | 选中圆点填充 |
| `^(red\|error\|danger\|delete\|del_color\|warn)` | error | 3 | 错误/危险色 |
| `_(red\|error\|danger)(_\|$)` | error | 2 | 同上 |
| `(tab.*(indicator\|dot\|underline\|mark))\|((indicator\|dot).*tab)` | tab_indicator | 3 | Tab 指示点 |
| `(indicator\|dot)(_color\|_cl)?$` | tab_indicator | 2 | 泛化指示点 |
| `(ripple\|water_ripple\|touch_effect)` | ripple | 3 | 水波纹 |
| `(bg\|background\|fill\|surface\|item\|cell\|tab\|button\|btn)…(press\|pressed)` | pressed | 2 | **要求同时带底色语义** |
| `(_selected\|_select_color\|_checked)(_\|$)` | selected | 2 | 选中态 |
| `(avatar\|head_img\|headimg\|placeholder…)` | avatar_placeholder | 2/3 | 头像占位 |
| `common_background_white` | surface | 3 | 白色容器底 |
| `(page_bg\|main_bg\|window_bg\|root_bg\|list_bg)$` | background | 3 | 页面底 |
| `(_bg\|background\|bg_color\|bg_cl)$` | surface | 2 | 底色 |
| `(card_bg\|panel_bg\|dialog_bg\|bottom_dialog\|menu_bg)` | surface | 2 | 卡片/弹层底 |
| `(search_box\|input_bg\|edit_bg\|text_field\|toolbar_bg\|title_bar_bg)` | surface_variant | 2 | 输入框/工具栏底 |
| `(gray_bg\|f5f5f5\|f7f7f7\|f0f0f0)` | surface_variant | 2 | 浅灰底 |
| `(mask\|scrim\|shadow\|overlay\|dim_)` | unknown | 1 | 遮罩，不映射 |
| `(disable\|disabled)` | text_disabled | 2 | 禁用态文字 |
| `(gray\|grey\|secondary\|muted\|minor\|caption\|hint\|sub_text\|desc)` | text_secondary | 2 | 次级文字 |
| `(white_)?(text\|txt\|font\|title\|label\|content\|name\|nick).*(on_\|over_)` / `(btn_text\|button_text\|on_button)` | on_primary | 2 | 强调色上的文字 |
| `(primary\|main\|body\|title\|content\|label\|nickname\|name)_text` / `(black\|dark)_text` | text_primary | 2 | 主文字 |
| `(text\|txt\|font)(_color\|_cl)?$` | on_surface | 2 | 底色上的文字 |
| `variant` | on_surface_variant | 2 | 次级容器上的文字 |
| `on_surface` / `on_surface_variant` / `on_primary` | 同名 | 3 | 精确匹配 |

**收紧记录**：早期 `pressed` / `selected` 规则只要名字里出现 press/selected 就命中，结果把 `qqgame_strategy_article_tab_unselected_text_color`（未选中的**文字**色）判成「选中底色」。现规则要求名字**同时**具备底色语义（bg/background/fill/surface/item/cell/tab/button/btn）才算状态色。

### 3.3 `qui_` token 专用规则引擎（`qui_token_role()`）

命中 `qui_` 前缀的资源**只走这套引擎**，不再走通用正则。引擎按 `scope / group / variant / state` 四段拆解：

| group | variant 关键字 | role |
| --- | --- | --- |
| `text` | `allwhite` | on_primary |
| | `link` | primary |
| | `nav` / `tabbar` | text_primary |
| | `primary` | text_primary |
| | `secondary` | text_secondary |
| | `tertiary` | on_surface_variant |
| `icon` | `allwhite` | on_primary |
| | `nav` / `tabbar` | on_surface |
| | `primary` | on_surface |
| | `secondary` | on_surface_variant |
| | `tertiary` | on_surface_variant |
| | `aio_nav_active` | tab_indicator |
| | `aio_toolbar_active` | selected |
| `bg` | `top` / `bottom` / `nav` | surface |
| | `middle` / `aio` | background |
| | `toast` | surface_variant |
| | `band` | primary_container |
| | `mask` | unknown |
| `bubble` | `host` | chat_bubble_self（`_text*` → chat_bubble_self_text） |
| | `guest` | chat_bubble_other（`_text*` → chat_bubble_other_text） |
| `border` | `standard` | outline |
| | `light` / `superlight` | outline_variant |
| `brand` | — | primary |
| `on_brand` | — | on_primary |
| `overlay` | — | unknown |
| `fill` | `brand` | primary |
| | `standard_primary` | surface |
| | `light_*` | surface_variant |
| | `allblack` / `allwhite` | unknown |
| `feedback` | `error` / `warning` | error |
| | `normal` / `success` | primary |
| `progressbar` | `played` / `rate` | primary |
| `button`（bg） | `primary` | primary |
| | `secondary` | surface_variant |
| | `error` | error |
| | `ghost` | unknown |
| | `oncolor` | primary_container |
| `button`（border） | `primary` | outline |
| | `secondary` | outline_variant |
| | `error` | error |
| `button`（text） | `primary` | on_primary |
| | `secondary` | text_primary |
| | `error` | error |
| | `ghost` | on_surface |
| | `oncolor` | primary |
| `cardlist` | `card_bg` | surface |
| `header` | `tab_item_color` | tab_indicator |

state 后缀：`bg` 类 + `_pressed` → **pressed**；`text` 类 + `_disabled` → **text_disabled**；`bg` 类 + `_disable` → **surface_variant**。

### 3.4 一个 ARGB 只能有一个 role —— 角色族消解

同一个值经常同时承担多种语义（纯白 `#ffffffff` 既是卡片底色、又是气泡底色、又是按钮文字）。脚本的做法是先把角色划分到 6 个**角色族**，再按族消解：

| 族 | 成员 |
| --- | --- |
| semantic | primary、error、tab_indicator |
| container | surface、background、surface_variant、primary_container、avatar_placeholder |
| bubble | chat_bubble_self、chat_bubble_other |
| text | on_primary、on_surface、on_surface_variant、text_primary、text_secondary、text_disabled、chat_bubble_self_text、chat_bubble_other_text |
| state | selected、pressed、ripple |
| line | divider、outline、outline_variant |

`RoleEvidence.best(value)` 的消解顺序：

1. 剔除 tier < 2 的候选；
2. `role_sanity(role, value)` 语义自洽过滤（见 §3.5）；
3. 极亮/极暗二选一：`lum ≥ 0.90` 时剔除 text 族；`lum ≤ 0.15` 时剔除 container 族（仅当两族同时在场）；
4. 按族聚合支持度（族内各角色的支持名字数之和），framework 属性证据给 text / container 族各 +5 票（**只对真实在场的族生效**）；
5. 族内选具体角色：container 族优先「支持名字多」的，其余族优先「证据 tier 高」的；
6. 同分时按「对美化价值」排序（`ROLE_PRIORITY`：primary → error → surface → background → … → outline_variant）。

> **实现教训**：`max()` 取的是**最大**元组，所以「越多越好」的量必须保持正数。初版把支持数写成 `-len(...)`、把优先级写成 `+ROLE_RANK`，结果 `#ffffff` → avatar_placeholder、`#000000` → text_secondary、`#fff74c30` → tab_indicator。现已统一为「支持数/tier 用正数，优先级用负数」。

### 3.5 语义自洽性过滤（`role_sanity`）

| 约束 | 目的 |
| --- | --- |
| `alpha == 0` 一律拒绝 | 完全透明不是颜色 |
| 容器角色要求 `alpha ≥ 0x80` | 避免把半透明叠层当成卡片底 |
| primary 要求 `sat ≥ 0.30` 且 `0.08 ≤ lum ≤ 0.95` | 主题色必须是饱和且可见的颜色 |
| error 要求 `sat ≥ 0.30` | 错误色必须醒目 |
| on_primary 要求 `lum ≥ 0.45` | 强调色上的文字要足够亮 |
| 文字类要求 `lum ≤ 0.93` | 极亮的「文字」通常是底色 |

### 3.6 人工强证据（`manual_overrides()`）

| ARGB | role | 依据 |
| --- | --- | --- |
| `#ff0079ff` | primary | QQ 经典蓝（`action_sheet_button_blue`） |
| `#ff017aff` | primary | QQ 蓝变体 |
| `#ff0099ff` | primary | QDesign `brand_standard` |
| `#ff12b7f5` | primary | QQ 主题蓝 |
| `#ff00cafc` | primary | QQ 青蓝 |
| `#ff3e86de` | primary | QQ 蓝系 |
| `#fffd472b` | error | `action_sheet_button_red` |
| `#ffff5722` | error | 经典错误红 |
| `#ffff7043` | error | 错误橙红 |

### 3.7 `id_roles` 的判定优先级

`id_roles`（精确 ID 通道）与 `value_roles`（值通道）**分开判定**：

1. 优先用该资源 ID 自身的语义证据（资源名 + 该资源在 style 中的用法）；
2. 证据不足时才退化到值级角色。

这解决了一个典型冲突：`qui_common_bg_middle_standard`（页面主底色）自身语义是 `background`，但它的值 `#fff5f6fa` 被 43 个资源共用、整体更像 `surface`。于是：

* `id_roles["0x7f0612cb"]` = `{role: "background", name: "color/qui_common_bg_middle_standard", value: "#fff5f6fa"}`
* `value_roles["4294309626"]` = `{role: "surface", hits: 43, samples: [...]}`

运行时按 ID 命中就用更精确的 `background`，按值命中就用覆盖面更广的 `surface`。

---

## 4. 未映射值清单与原因

1666 个值保留 `unknown`，构成：

| 原因 | 数量 | 说明 |
| --- | ---: | --- |
| 不透明但无可读名证据 | 1229 | 资源名被混淆成 `color/0`…`color/N`，没有任何可推断的语义 |
| 低透明遮罩 `alpha < 0x80` | 227 | 多为遮罩层/渐变/水波纹基色，换色风险大 |
| 半透明叠层 `alpha ≥ 0x80` | 198 | 填充层、玻璃拟态背景等，改色容易破坏层次 |
| 完全透明 `alpha = 0` | 12 | 不是颜色 |

未映射值中**只有 27 个带可读名**，且绝大多数本来就是应当保留 unknown 的遮罩/填充/进度条：

| ARGB | 代表资源 | 保留 unknown 的原因 |
| --- | --- | --- |
| `#8c000000` | `qui_cardlist_fullscreen_mask_bg` | 全屏遮罩 |
| `#66000000` | `qui_common_overlay_surface_fg` | 遮罩前景 |
| `#0a000000` | `qui_common_overlay_surface_bg` | 遮罩底 |
| `#140f0f33` | `qui_common_overlay_standard_tertiary` | 遮罩第三层 |
| `#0f004dff` | `qui_common_overlay_light` | 遮罩浅层 |
| `#26000000` | `qui_common_fill_standard_quaternary` | 填充第四层 |
| `#05000000` | `qui_common_fill_standard_extra` | 额外填充层 |
| `#0a0d1031` | `qui_common_fill_standard_primary` | 列表填充层（值级判为 selected，见下） |
| `#1affffff` | `qui_common_progressbar_bg` | 进度条底 |
| `#4dffffff` | `qui_button_text_ghost_disable` / `fill_allwhite_strong` / `progressbar_played` | 禁用态文字 / 白填充 / 进度 |
| `#26ffffff` | `qui_common_fill_allwhite_weak` | 弱白填充 |
| `#40000000` | `qui_common_bg_mask_safearea_35` | 安全区遮罩 |
| `#59000000` | `qui_common_bg_mask_safearea_35` / `fill_allblack_medium` | 安全区遮罩 / 黑填充 |
| `#33666666` / `#59666666` | `qui_common_fill_allblack_*` | 黑填充层 |
| `#21000000` | `skin_color_aio_zplan_at_bar_bg_color` | 半透明叠层 |
| `#0a485560` | `guild_skin_at_panel_searchbar_bg_color` | 半透明叠层 |
| `#0f485560` | `guild_aio_emoji_unself_bg` | 表情底 |
| `#0a030303` | `guild_skin_capsule_bg_color` | 半透明叠层 |
| `#260099ff` | `qvideo_skin_color_tag_recom_bg` | 标签底 |
| `#26ff3b65` / `#26ff7c23` | `qvideo_skin_color_tag_bg` | 标签底 |
| `#1000cafc` | `qzone_publish_mood_loc_label_bg_color` | 标签底 |
| `#537b7f8c` | `qzone_skin_font_panel_effect_btn_unable_bg_color` | 禁用按钮底 |
| `#fffafafa` | `skin_color_light_gray` | 灰底（与 surface 冲突，取舍后留白） |
| `#fff3f3f7` | `qwallet_gray_devide_fit_night_mode_color` | 夜间灰底 |
| `#7ff5f5f5` | `guild_skin_color_7ff5f5f5_7f26262b` | 自定义皮肤配对色（不可推断角色） |

另有 3 个值被刻意保留 unknown，作为「宁可少映射」的具体体现：

| ARGB | 理由 |
| --- | --- |
| `#ff262626` | 唯一的 `(night-v29)` 字面色，但资源名 `color/cyz` 已被混淆，无语义可依据 |
| `#ffededed` | 与大量 surface 候选撞色且无专属命名证据 |
| `#ff07c160` | 微信绿风格的绿色，QQ 主题里没有对应语义 |

---

## 5. 完整推导实例

### 例 1：`#fff5f6fa` → `surface`

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/qui_common_bg_middle_standard`（ID `0x7f0612cb`）= `#fff5f6fa` |
| 证据 1 | 资源名命中 qui 引擎 `bg` group + `middle` variant → `background`（tier 3） |
| 证据 2 | 同值还出现在 `color/guild_announce_dialog_bg`、`color/guild_welcome_notice_novice_dialog_bg_color`、`color/guild_direct_msg_divider_skin` 等 43 个资源——dialog_bg 属于卡片/弹层底 |
| 证据 3 | 规则表里的 `common_background_white` → surface（tier 3）说明 QQ 把「白色容器底」这一族交给 `surface` 角色，与本值同族 |
| 冲突消解 | `background` 与 `surface` 同属 **container 族**；container 族内按「支持名字数」取胜 → `surface`（支持名字更多，覆盖 43 个资源） |
| 自洽性 | alpha=0xff ≥ 0x80 ✅；lum≈0.96 属亮色 → 剔除 text 族候选 ✅ |
| **结论** | `value_roles["4294309626"] = {role: "surface", hits: 43}`；同时 `id_roles["0x7f0612cb"] = {role: "background"}`（ID 通道保留更精确的判定） |

### 例 2：`#ffffffff` → `surface`（而不是 `on_surface` / `avatar_placeholder`）

| 步骤 | 内容 |
| --- | --- |
| 输入 | 619 个 color 资源的取值都是 `#ffffffff`，包括 `color/common_background_white`、`color/qui_cardlist_card_bg`、`color/qui_common_bg_middle_light` 等 |
| 候选 | `surface`（card_bg / middle_light 底色）、`background`（bg middle）、`on_primary`（按钮文字）、`on_surface`（白字）、`avatar_placeholder`（头像占位） |
| 族划分 | surface/background/avatar_placeholder → **container 族**；on_primary/on_surface → **text 族** |
| 自洽性 | alpha=0xff ✅；`lum(#ffffff) ≈ 1.0 ≥ 0.90` → **剔除全部 text 族候选**（白底上的文字不可能也是纯白） |
| 族内 | container 族中 surface 的支持名字数最多（card_bg、bottom_light、top_light、nav_secondary…） |
| **结论** | `value_roles["4294967295"] = {role: "surface", hits: 619}`；`id_roles["0x7f0605f0"] = {role: "surface", name: "color/common_background_white", value: "#ffffffff"}` |

### 例 3：`#ff1a1c1e` → `chat_bubble_other_text`

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/qui_common_bubble_guest_text_primary`（ID `0x7f0612e0`）= `#ff1a1c1e` |
| 证据 1 | qui 引擎：`bubble` group + `guest` variant + `_text` → `chat_bubble_other_text`（tier 3） |
| 证据 2 | 同值出现在混淆名资源 `color/ayf`、`color/ayq`、`color/b1a`、`color/b8q`（4 个）——都是 AIO 会话气泡里的字色资源 |
| 证据 3 | dex 交叉验证：主题 JSON 中 `"textColor": "bubble_guest_text_primary"` 出现 71 次 |
| 族划分 | `chat_bubble_other_text` → **text 族**；同值无 container 族候选 |
| 自洽性 | alpha=0xff ✅；文字类要求 lum ≤ 0.93，`#ff1a1c1e` 的 lum≈0.10 ✅（深色文字） |
| **结论** | `value_roles["4279901214"] = {role: "chat_bubble_other_text", hits: 8}` |

### 例 4：`#ff008ae5` → `pressed`

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/qui_button_bg_primary_pressed`（ID `0x7f06128f`）= `#ff008ae5` |
| 证据 1 | qui 引擎：`button` group + `bg` + `primary` → `primary`；但 state 后缀 `_pressed` 命中「bg 类 + pressed → pressed」规则，覆盖 group 判定 |
| 证据 2 | 同值出现在混淆名 `color/bb7`、`color/bi9`、`color/c3h`、`color/c53`（4 个），是按钮按压态底色系列 |
| 族划分 | `pressed` → **state 族**；同值无其它族候选 |
| 自洽性 | alpha=0xff ✅；`#ff008ae5` 是 `#ff0099ff`（primary）的按压加深版，色相一致，符合「按压态」直觉 |
| **结论** | `value_roles["4278225637"] = {role: "pressed", hits: 6}` |

### 例 5：`#1a000000` → `outline`

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/qui_common_border_standard`（ID `0x7f0612d9`）= `#1a000000`（10% 黑） |
| 证据 1 | qui 引擎：`border` group + `standard` variant → `outline`（tier 3） |
| 证据 2 | 同值还出现在 `qui_common_fill_standard_secondary`、`qui_common_overlay_standard_primary`（都是 10% 黑的细描边/分层线） |
| 族划分 | `outline` → **line 族**（与 `divider`、`outline_variant` 同族） |
| 消解 | line 族内 `outline`（standard）与 `outline_variant`（light/superlight）竞争；`standard` 的证据 tier 更高 → `outline` |
| 对比 | `#0d000000`（`qui_common_border_light`）→ `divider`；`#0d000000` 证据 tier 更高（`border`+`light` 组合） |
| **结论** | `value_roles["436207616"] = {role: "outline", hits: 62}` |

### 例 6：`#8f3c3c43` → `text_secondary`

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/qui_common_text_secondary`（ID `0x7f06133d`）= `#8f3c3c43`（56% 透明的深灰） |
| 证据 1 | qui 引擎：`text` group + `secondary` variant → `text_secondary`（tier 3） |
| 证据 2 | framework 属性：被 12 个 style 当作 `android:textColor` 使用 → 佐证「文字色」 |
| 证据 3 | 同值出现在 `color/guild_aio_chosen_text_color`、`color/guild_aio_mute_text_color`、`color/guild_aio_slow_text`（AIO 列表的次要说明文字） |
| 族划分 | `text_secondary` → **text 族**；无 container 族竞争 |
| 自洽性 | alpha=0x8f < 0x80 → 只是「文字类」要求（lum ≤ 0.93），容器类不适用；`#8f3c3c43` 的 lum≈0.23 ✅ |
| **结论** | `value_roles["2403089475"] = {role: "text_secondary", hits: 13}` |

### 例 7：`#ff808080` → `text_secondary`（night 限定符资源）

| 步骤 | 内容 |
| --- | --- |
| 输入 | `color/cz1`（ID `0x7f0606af`）= `#ff808080`，且带 `(night-v29)` 限定符 |
| 证据 1 | 资源名 `cz1` 被混淆，**没有任何名称级证据** |
| 证据 2 | framework 属性：被 12 个 style 当作 `android:textColor` → 仅能得出「属于 text 族」 |
| 证据 3 | 同值出现在 `color/skin_gray2_item`、`color/skin_gray4_item` → 灰色语义（`skin_gray*` → text_secondary，tier 2） |
| 族划分 | text 族内只有 `text_secondary` 与 `on_surface` 竞争；`skin_gray*` 证据指向 `text_secondary` |
| **结论** | `value_roles["4286611584"] = {role: "text_secondary", hits: 30}`；`id_roles["0x7f0606af"] = {role: "text_secondary", name: "color/cz1", value: "#ff808080", night: "#ff808080"}` |

---

## 6. 复现方式与实现说明

### 6.1 运行

```bash
cd /home/haper/Documents/deepseek-harness/qqmoremd

# 仅用 aapt2 dump 文本（不解析 APK，产出不含 selector 的深层解析）
python3 tools/build_skin_map.py \
    --resources .apk/qq_resources.txt \
    --out app/src/main/assets/qq_skin_map.json

# 完整模式（推荐：解析 selector XML / @color 别名 / dex 交叉验证）
python3 tools/build_skin_map.py \
    --resources .apk/qq_resources.txt \
    --apk .apk/qq-9.3.85.apk \
    --dex .apk/dex \
    --out app/src/main/assets/qq_skin_map.json
```

可选参数：`--apk-version` / `--apk-version-code`（默认 `9.3.85` / `16920`）。

脚本**只读** `.apk/`，只写 `--out` 指定的一个文件；仅使用 Python 标准库（`re` / `json` / `zipfile` / `argparse` / `collections` / `datetime` 等）。

### 6.2 幂等性

除 `generated_at`（ISO8601 时间戳）外，重新运行脚本产出的 `value_roles` / `id_roles` / `stats` 完全一致：所有排序均使用稳定键，字典按插入顺序输出。

### 6.3 关键实现点

| 模块 | 作用 |
| --- | --- |
| `parse_resources()` | 解析 `aapt2 dump resources` 的 20 个 type 段；区分 `resource <id> <type>/<name>` 与缩进的限定符值行；style 属性行需分别匹配 `0x01010098=@color/x`（framework attr，无括号）与 `au(0x7f0400ef)=?attr/x`（自定义 attr，带括号） |
| `_parse_string_pool()` / `parse_axml()` | 极简 Android Binary XML 解析：字符串池 + 资源 ID 块 + 命名空间；解析 `res/drawable*/**/*.xml` 中的 ColorStateList |
| `csl_default_color()` / `csl_default_ref()` | 取 selector 中「无 `state_` 属性」的默认 item 的 `android:color`；字面值（type 0x1c/0x1d）或引用值（type 0x01）分别处理 |
| `ColorValueResolver` | hex / `@color/x` 别名递归 / selector XML 三路求值；`night_of()` 取 `(night)`/`(night-v29)` 限定符；`embedded_night()` 从 `guild_skin_color_<day>_<night>` 名字里取夜间色（要求 day hex 与实际值一致） |
| `RoleEvidence` | 汇总「资源名 → role」的证据矩阵（role → {资源名: (tier, 备注)}），实现 §3.4 的族消解与 §3.5 的自洽过滤 |
| `qui_token_role()` | §3.3 的 qui token 规则引擎 |
| `build()` / `build_json()` | 主流程：求值 → 收证据 → 出 `value_roles` / `id_roles` / `stats` |
| `scan_dex()` | 扫描 `.apk/dex/*.dex` 中的可打印 ASCII 字符串，按关键字（`bubble` / `ConversationList` / `AIO` / `MsgItem` / `chat_bubble` / 主题 JSON 字段）归类，供报告交叉验证 |

### 6.4 运行时接入建议

```kotlin
// 伪代码：hook android.content.res.Resources#getColor
override fun hook(target: Any, method: Method, args: Array<Any?>) {
    val origin = method.invoke(target, *args) as Int
    val key = origin.toString()                 // 无符号十进制 ARGB
    val role = skinMap.valueRoles[key]?.role
    if (role != null && role != "unknown") {
        return md3Palette.colorOf(role)         // 查 MD3 色板
    }
    return origin                               // 未映射的值原样返回
}
```

* `value_roles` 的 key 是**无符号十进制**，直接 `Int.toString()` 即可（不要用 `Integer.toHexString`）。
* `id_roles` 作为补充通道：若能拿到 `id`（`getColor(int id, Theme)` 的第一个参数），优先用 `id_roles["0x" + id.toString(16)]`。
* 深色模式下 hook 拿到的是**夜间值**（如 `#ff313138`），这些夜间值也已进入 `value_roles`，映射同样生效。

---

## 7. 角色分布统计

| role | 值数量 | role | 值数量 |
| --- | ---: | --- | ---: |
| surface | 45 | text_disabled | 12 |
| on_surface | 33 | error | 9 |
| text_secondary | 22 | outline_variant | 7 |
| divider | 20 | text_primary | 7 |
| surface_variant | 19 | on_surface_variant | 4 |
| primary | 16 | tab_indicator | 3 |
| pressed | 13 | selected | 3 |
| background | 3 | outline | 2 |
| chat_bubble_other_text | 2 | chat_bubble_self | 1 |
| avatar_placeholder | 1 | on_primary | 1 |
| primary_container | 1 | **unknown** | **1666** |

合计 1890 个不同 ARGB 值，其中 224 个已判定角色。

### 最关键的 5 条映射（原始 ARGB → role）

| # | ARGB | 十进制 key | role | 依据 |
| --- | --- | ---: | --- | --- |
| 1 | `#fff5f6fa` | 4294309626 | **surface** | `qui_common_bg_middle_standard` + 43 个同值资源；任务示例值 |
| 2 | `#ffffffff` | 4294967295 | **surface** | 619 个资源共用；纯白必为容器底，text 族被亮度规则剔除 |
| 3 | `#ff0099ff` | 4278229503 | **primary** | `qui_common_brand_standard`（QDesign 品牌色），159 个资源 |
| 4 | `#ff1a1c1e` | 4279901214 | **chat_bubble_other_text** | `qui_common_bubble_guest_text_primary`，dex 中出现 71 次 |
| 5 | `#1a000000` | 436207616 | **outline** | `qui_common_border_standard`（10% 黑描边），62 个资源 |

补充两条同等重要：

| # | ARGB | role | 依据 |
| --- | --- | --- | --- |
| 6 | `#ffe6e6e6` | **divider** | 47 个资源（`*_splite_line`、`actionsheet_bg_bottom_divider` 等）；`color/cz0` 只在 `night-v29` 下存在，取的就是这个值 |
| 7 | `#ff008ae5` | **pressed** | `qui_button_bg_primary_pressed`，主按钮按压态 |
