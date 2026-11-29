# qqmoremd 常见问题（FAQ）

本文覆盖使用者最常问的问题。设置项本身的详细说明见
[`docs/使用说明.md`](使用说明.md)；模块内部原理见 [`README.md`](../README.md)。

---

## 一、安装与启用

### Q1. 安装了模块，但 QQ 完全没变化？

按顺序检查：

1. **LSPosed 里模块是否已启用**。模块只有被 LSPosed 加载才会生效。
2. **作用域是否勾选了 QQ**（`com.tencent.mobileqq`）。
   模块自带的作用域声明文件是 `app/src/main/resources/META-INF/xposed/scope.list`，
   内容就是 `com.tencent.mobileqq`，但 LSPosed 里仍需确认勾选状态。
3. **QQ 是否完全退出过**。QQ 进程必须重启才能装上 hook：
   ```bash
   adb shell am force-stop com.tencent.mobileqq
   ```
   只切页面是不够的。
4. **模块设置里「模块总开关」是否打开**（默认是打开的）。

### Q2. 一定要用 `tools/install_and_enable.sh` 吗？

不是必须，但推荐。

这个脚本做的是：安装 APK → 拉取 LSPosed 的 `modules_config.db` → 用
`tools/lspd_enable.py` 直接写库启用模块并写入作用域 → 把数据库推回去 → 重启手机。

如果你更习惯手动操作，等价步骤是：

1. 安装 APK（`adb install -r app/build/outputs/apk/release/app-release.apk`）；
2. 打开 LSPosed 管理器 → 模块 → 启用 qqmoremd → 作用域勾选 QQ → 重启手机。

`tools/lspd_enable.py` 的写库方式**只能绕过 LSPosed UI 的启用勾选**，
作用域最终仍以 LSPosed 管理器里保存的状态为准，两种方式可以混用。

### Q3. 脚本提示找不到 `modules_config.db`？

LSPosed 的配置目录在不同版本、不同 root 方案下位置不同。
脚本默认按 `/data/adb/lspd/config/modules_config.db` 查找，
若你的环境路径不同，请自行调整脚本里的路径后再执行。

### Q4. 脚本需要什么权限？

需要 **root**（脚本里用 `su` 读写 `/data/adb/lspd/config/`）以及可用的 `adb`。
设备序列号默认取 `3B157N001GB00000`，可以用环境变量覆盖：

```bash
ANDROID_SERIAL=<你的设备序列号> ./tools/install_and_enable.sh
```

---

## 二、效果问题

### Q5. 改了配色但 QQ 没变？

**必须重启 QQ 进程。** 原因有两个：

1. Hook 是在 QQ 进程启动时安装的，运行中的进程不会凭空多出 hook；
2. QQ 自己会把解析好的颜色缓存进静态字段，即使配置已经同步到进程，
   不重启也读不到新值。

```bash
adb shell am force-stop com.tencent.mobileqq
```

> ⚠️ **唯一的例外**：在 **QQ 内的悬浮面板**（`mq_overlay_enabled`）里改配色，
> 是**当场生效**、不需要重启 QQ 的 —— 因为它能在 QQ 进程内部直接重建色板。
> 详见 Q35。

### Q6. 某些颜色没被换掉，正常吗？

正常，这是当前实现的已知边界。模块一共拦了**七条取色链路**，
每条链路管不同区域 —— 某个区域没变色，多半是它走的链路没被覆盖到。
原因有以下几类：

1. **颜色不经过被 hook 的取色链路。**
   模块拦的是 `Resources.getColor` / `getColorStateList` / `getValue`、
   `TypedArray.getColor`、`Paint.setColor`、`Canvas.drawColor`、
   `TextView.setTextColor`、`View.setBackgroundColor`、`Drawable.setTint` 等。
   完全写死、不走这些 API 的颜色拦不到。
2. **QQ 的自绘 token 体系。**
   QQ 9.x 有一部分颜色来自自己的 token 配置（`qui_common_*` 那一套，
   见 [`docs/qq_internals.md`](qq_internals.md) §2、§3）。
   模块为这条链路做了单独覆盖（`core/MqQuiHook.kt`），但它有硬边界：
   只覆盖收录在 `assets/qq_token_roles.json` 里的 token（映射表共 **194** 条；
   运行期 token 表 181 个 key 里实际改写 **160** 个，
   `qui_common_bg_mask_safearea_00/_25/_35` 故意不映射）、只改 value 不新增 key，
   任何异常都被吞掉、失败时返回原 map。
   **最关键的一条**：真正由 token 表驱动的只有**聊天气泡**
   （气泡底色 / 气泡内引用块 / 气泡文字）—— 顶栏、底部标签栏、会话列表、搜索框
   **都不读这张表**，详见 Q7。
3. **按值兜底有保护条件。**
   资源 ID 命中失败后，只有 `id == 0` 或属于 QQ 自己包的 `color` 类型资源，
   才会退化成"按颜色原值反查角色"。这是为了避免误伤第三方 SDK 的配色。
4. **图片类背景（尤其是顶栏）。**
   QQ 的顶栏背景不是颜色资源，而是 **9-patch 图片**
   `r/k/qui_bg_nav_primary.9.png`（100×12，首像素 `#EFF4FE`），
   由 QQ **自己的资源加载器**读取 APK 里的 `r/` 树（**39253 个**编译后的 token drawable），
   **完全不经过 `android.content.res.Resources.getDrawable`**，
   `View.setBackground(Drawable)` 也不是它的入口。
   会话列表的白底同理 —— 颜色资源 `color/qui_common_fill_light_primary`
   （resId `0x7f0612f8`，值 `#FFFFFFFF`）也走 QQ 自有的 `r/` 资源树。
   > **真机旁证**：我们 hook 的 `Resources.getDrawable` 在真机上**一次都没有被调用过** ——
   > 不是"调了没命中"，而是**根本没进这条链路**。
   模块为此新增了 `core/MqResHook.kt`，直接 hook QQ 自己的加载器：
   `com.tencent.theme.SkinEngine` 的 `getColor` / `loadColorStateList` / `loadDrawable`
   以及 `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint`。
   **顶栏已经换色成功**（真机实测 `#EFF4FE` 9.49% → `#FFF8F5` 9.50%），
   底栏背景图（`qui_tab_bottom_nav_bg.xml` / `skin_bottom_bar_background_theme_version2.png`）同理。
   > ⚠️ 但这条路径依赖 **QQ 私有类名与方法名**，QQ 一升级就可能失效。
   > **`loadColorStateList` 必须就地改色**：它返回的是 QQ 自己的
   > `SkinnableColorStateList`，换成普通 `ColorStateList` 会在调用方强转时失败，
   > 所以模块用 `core/MqColorStateList.kt` 的 `mapInPlace` 直接改 `mColors`。
   > 同理，hook 回调的**返回值类型必须与被 hook 方法完全一致**
   > （`int` / `ColorStateList` / `Drawable` 都不能返回 `null`），否则会抛
   > `ClassCastException` —— 见 Q20。
5. **QQ 的 v2 主题引擎走的是另一条链路。**
   QQ 的 v2 主题有一套自己的门面与属性应用器，模块在 `core/MqResHook.kt` 里
   单独接管（`hookV2Theme`）：

   | hook id | 目标 | 签名 |
   | --- | --- | --- |
   | `mq.res.v2.getColor` | `com.tencent.theme.v2.loader.b` | `d(Context, int): int` |
   | `mq.res.v2.getDrawable` | `com.tencent.theme.v2.loader.b` | `f(Context, int): Drawable` |
   | `mq.res.v2.getCsl` | `com.tencent.theme.v2.loader.b` | `e(Context, int): ColorStateList` |
   | `mq.res.v2.attrColor` | `com.tencent.theme.v2.attr.b` | `c(): int` |
   | `mq.res.v2.attrDrawable` | `com.tencent.theme.v2.attr.b` | `e(): Drawable` |
   | `mq.res.v2.attrCsl` | `com.tencent.theme.v2.attr.b` | `d(): ColorStateList` |

   `com.tencent.theme.v2.attr.b` 是布局属性应用器（`BackgroundAttr` / `SrcAttr` /
   `TextColorAttr` 一族），布局里的 `?attr/xxx` 走它取色，不走 `getColor`。
   分析过程见 [`docs/skin_loader.md`](skin_loader.md) §2.4 / §2.5。
6. **主题属性（`android:textColorPrimary` 之类）不走 `getColor`。**
   `android.content.res.Resources$Theme.resolveAttribute(int, TypedValue, boolean)`
   是很多控件文字颜色的真正来源，**不 hook 它，深色模式下文字就还是浅色版的深色**。
   模块在 `core/MqSkinHook.kt` 里单独拦了这一层
   （hook id `mq.skin.theme.resolveAttribute`，先 `proceed()` 再按
   `TYPE_FIRST_COLOR_INT..TYPE_LAST_COLOR_INT` 改 `TypedValue.data`）。
7. **会话列表的白底已经解决并通过真机验证。**
   会话列表每一行的底色走 `com.tencent.qqnt.chats.utils.ChatsColorCache.m(Context, int)`
   这个「颜色总闸」（实测白底对应 token `fill_light_primary` = `#FFFFFFFF`）。
   模块 hook 了它和行背景设置点（`core/MqChatsListBgHook.kt`），
   **纯白底像素占比从 35.93% 降到 0.99%** —— 见 Q14。

### Q7. 为什么只有气泡变色，别的界面没反应？

这是目前最容易被误解的一点。结论来自**真机哨兵实测**：
`setprop qqmoremd.flag.qui_sentinel 1`，把所有命中的 token 强制改成洋红 `#FF00FF`，
看每个页面有多少像素变成洋红。

| 界面 | 变洋红的像素占比 | 结论 |
| --- | --- | --- |
| 聊天页（气泡底色 / 气泡内引用块 / 气泡文字） | **15.86%** | ✅ 由 QUI token 表驱动 |
| 消息列表页 | **0.0000%** | ❌ 不读 token 表 |
| 频道页 | **0.0000%** | ❌ 不读 token 表 |

也就是说，QQ 的 `QUIUtil` token 表（`core/MqQuiHook.kt` 覆盖的那条链路）
**真正驱动的只有聊天气泡**。顶栏、底部标签栏、会话列表、搜索框**都不读这张表**：

- 顶栏背景是 **9-patch 图片** `r/k/qui_bg_nav_primary.9.png`（100×12，首像素 `#EFF4FE`），
  由 QQ 自己的资源加载器读 `r/` 树，绕过 `android.content.res.Resources.getDrawable`，
  `View.setBackground(Drawable)` 也不是它的入口；
- 会话列表白底是 `color/qui_common_fill_light_primary`（resId `0x7f0612f8`，`#FFFFFFFF`），同理；
- 底栏走 `r/…/qui_tab_bottom_nav_bg.xml` 与皮肤图 `skin_bottom_bar_background_theme_version2.png`；
- 这些区域要靠 **drawable / 资源级换肤**那条链路，也就是 Q6 里说的第 1 类和第 4 类原因。

**所以**：想看 token 换色的效果，得**进聊天页**才看得出来；
消息列表页没变色，**不代表模块没生效**。

> ⚠️ **别把「能换色」和「由 token 表驱动」混为一谈。**
> 顶栏、底部标签栏、搜索框现在**确实会换色**，但那是 `core/MqResHook.kt`
> 在 `SkinEngine` 那一层接管的结果（见 Q14），**不是 token 层的功劳** ——
> 哨兵实验里它们 0.0000% 变洋红，就是这个原因。

另外注意 **token 表是静态缓存**：`QUIUtil` 里的 `defaultThemeTokenMap` 在进程启动时读一次，
模块把它原地改写。运行中改配色**不会**重新刷这张表 —— 改完必须重启 QQ 进程才生效。

### Q8. 气泡的圆角改不了？

对，**气泡的圆角确实改不了**，但要说清楚是哪一环改不了：

- 模块设置里的「**圆角半径**」**已经实现**了（`core/MqSkinHook.kt` 的 `applyCornerRadius`），
  能统一改掉 QQ 里**圆角矩形 / 胶囊形状**背景的圆角（`GradientDrawable`，
  `LayerDrawable` 逐层递归），规则不依赖资源名，真机实测**命中 15 处**；
- 但 **聊天气泡不是 `GradientDrawable`** —— 它的圆角是 **shape drawable 的 XML**
  （`<corners android:radius="8px"/>`，自己侧 13px）写死的，
  既不能通过换色改，也不能通过 QQ 的主题机制改
  （全库 `com/tencent/**` 下 `Canvas.drawRoundRect` 零命中 —— 气泡不是 Canvas 自绘的）。

所以：**「圆角半径」能改卡片和胶囊按钮，改不了气泡，视觉变化很小是预期内的。**

> 注意：**气泡的底色与文字色是可以换的**（由 QUI token 表驱动，见 Q7），
> 改不了的只是**圆角**。

### Q9. 「系统动态取色」没起作用？

- 需要 **Android 12（API 31）及以上**。低于 12 的系统取不到系统色，会自动回落到「手动种子色」。
- 确认「使用系统动态取色」是开启状态。
- 系统取色读的是 `android.R.color.system_accent1_500`（浅色）/
  `system_accent3_500`（深色），由系统壁纸决定，用户没换过壁纸时颜色可能比较"中性"。

### Q10. 设置页和 QQ 里的颜色对不上？

- 设置页用的是**设置页自己的**配色逻辑：
  Material 3 风格会跟随系统动态取色，Miuix 风格**始终**用「手动种子色」推导。
  两种风格下看到的颜色可能不同，这是设计如此。
- QQ 里用的是「配色模式 + 动态取色 + 种子色 + 调色板风格 + 换肤强度」共同推导的结果。
- 设置页预览**不等于** QQ 的最终效果：QQ 里还有大量颜色命中不了映射表，保持原样。

### Q11. 状态栏 / 导航栏设置没反应？

- 「保持原样」时模块完全不介入，这是预期行为。
- 透明导航栏在 **Android 10+** 才彻底透明（模块会关掉系统的对比度底色）；
  Android 9 及以下导航栏本身就是不透明的。
- 模块**只改颜色和图标明暗，不改布局**。QQ 自绘的顶栏自己算 padding，
  强行开启 edge-to-edge 会导致标题被状态栏盖住，所以模块刻意没这么做。
- 配置同步有几秒延迟，切一下页面让 `onResume` 重新触发即可。

### Q12. 深色模式怎么切？

「配色模式」选「深色」，然后重启 QQ。
选「跟随系统」时，跟随的是**手机的深色模式开关**（读 `Configuration.UI_MODE_NIGHT_MASK`），
跟 QQ 自己的夜间模式设置无关。

**实测色值**（深色模式截图的像素直方图）：

| 位置 | 实测色值 | 截图中的像素占比 |
| --- | --- | --- |
| 界面背景 | `#0E1513` | 69.42%（`qq_dark04.png`）/ 78.92%（`qq_dark06.png`）/ 79.12%（`qq_v2hook02.png`） |
| 界面文字 | `#FAF8FF` | 9.52%（`qq_dark04.png`） |

> 这两个值是 **material-color-utilities 由种子色推导出来的实测色值**，
> 换种子色 / 换调色板风格后会跟着变，**不是写死在代码里的常量**
> （全部源码里搜 `0E1513` / `FAF8FF` 零命中）。

深色模式下文字能看清，靠的是**主题属性层**：`android:textColorPrimary` 一类主题属性
不走 `getColor`，不单独拦 `Resources.Theme.resolveAttribute` 就会「深底深字」（见 Q6 第 6 条）。

实机截图：[`screenshots/qq_dark04.png`](screenshots/qq_dark04.png)、
[`screenshots/qq_dark06.png`](screenshots/qq_dark06.png)、
[`screenshots/qq_v2hook02.png`](screenshots/qq_v2hook02.png)。

### Q13. 怎么恢复到原版？

三种方式，从轻到重：

| 方式 | 操作 | 效果 |
| --- | --- | --- |
| 关总开关 | 模块设置 → 基础 → 把「**模块总开关**」关掉，然后重启 QQ | QQ 立刻恢复原生外观，模块的所有取色替换都失效 |
| 换回默认配色 | 「手动种子色」改回 `#6750A4`、「调色板风格」改回「TonalSpot」、「换肤强度」改回「完整」 | 回到模块出厂时的效果 |
| 卸载模块 | 在 LSPosed 里停用并卸载模块（顺带卸载模块 App） | QQ 彻底不受影响 |

> 只是临时不想看换肤的话，**关总开关**就够 —— 它不动 QQ 的任何文件，也不用重装。

### Q14. 顶栏和会话列表到底换没换色？（当前实测状态）

这是最近变化最大的两块，实测结论（棕色种子 `#8E4E00`）：

| 区域 | 状态 | 靠哪一层换的 |
| --- | --- | --- |
| 频道页整体 | ✅ 已换色 | Android 资源 / 绘制层 |
| 消息页顶栏 | ✅ 已换色（`#EFF4FE` 9.49% → `#FFF8F5` 9.50%） | **`SkinEngine` 层**（`core/MqResHook.kt`） |
| 搜索框 | ✅ 已换色 | Android 资源层（半透明品牌色保留 alpha） |
| 底部标签栏 | ✅ 已换色 | `SkinEngine` 层 |
| 聊天气泡（自己 / 对方） | ✅ 已换色 | QUI token 层 |
| Tab 文字与图标 | ✅ 已换色 | Android 资源 / 绘制层 |
| **会话列表白底**（约占屏幕 36%） | ✅ **已换色**（白底 35.93% → 0.99%） | `ChatsColorCache` 层（`core/MqChatsListBgHook.kt`） |

**顶栏**之前换不掉，是因为它不是颜色资源，而是 QQ 自有资源树（`r/`）里的 9-patch 图片
`r/k/qui_bg_nav_primary.9.png`，由 QQ 自己的加载器读，绕开了 `android.content.res.Resources`。
现在模块直接在 `com.tencent.theme.SkinEngine` 这一层接管，所以能换掉。
详见 [`README.md`](../README.md) §3.10 与 [`docs/skin_loader.md`](skin_loader.md)。

**会话列表白底**走的是 `ChatsColorCache.m(Context, int)` 这个「颜色总闸」，
模块 hook 了它和行背景的设置点（`core/MqChatsListBgHook.kt`），
logcat 里能看到 `hook ok: mq.chats.bg.color` / `hook ok: mq.chats.bg.row`；
**已在真机上验证通过** —— 纯白底像素占比从 **35.93% 降到 0.99%**，
行底色是 `surface`（`#FFF8F5`）、页面底色是 `surface_container_low`（`#FFF1E8`）。
详见 [`docs/list_background.md`](list_background.md)。

这个颜色到底该换成什么色，走的是一条**固定的优先级**（`core/MqChatsListBgHook.kt` 的 `mapChatsColor`）：

| 优先级 | 来源 |
| --- | --- |
| ① | 本地覆盖表 `ROLE_OVERRIDES`（当前：`fill_light_primary` → `surface`，`fill_light_primary_pressed` → `surface_variant`） |
| ② | 映射表 `id_roles`（`assets/qq_skin_map.json`，按**同一个 QQ 版本**生成） |
| ③ | QUI token 表 `assets/qq_token_roles.json` |

三处都空才回落到通用的三级命中。
资源名也**优先查映射表**里的 `idNames` / `idRoles` ——
QQ 用的是自有 `r/` 资源树，`Resources.getResourceEntryName()` 在宿主进程里未必给得出标准名字。

> ⚠️ 这两层 hook 的是 **QQ 私有类名与方法名**，QQ 一升级就可能失效 ——
> 表现是顶栏 / 会话列表又悄悄变回原色。

---

## 三、调试

### Q15. 怎么确认模块到底生效了？

打开模块设置里的「调试日志」，然后重启 QQ，看 logcat：

```bash
adb logcat -s qqmoremd
```

应该能看到类似：

```
qqmoremd  hook ok: mq.skin.resources.getColor
qqmoremd  palette rebuilt: seed=#FF6750A4 style=0 dark=false
qqmoremd  settings refreshed from remote: 12 keys
```

如果一条 `hook ok:` 都没有，说明 hook 没装上，回到 Q1 逐项排查。

### Q16. 怎么知道是哪个 hook 点在起作用？

模块自带一个**颜色普查**（`MqCensus`），在 QQ 启动后约 25 秒汇总一次：

```
qqmoremd  ---- color census ----
qqmoremd  census mq.skin.resources.getColor: #FFFFFFFF×120, #FF1A1C1E×88, ...
qqmoremd  census maps: 7F0A0123 FF1A1C1E->FF6750A4 x14, ...
qqmoremd  ---- census end ----
```

- `census <站点>: ...` 列出该取色点实际流过的颜色与出现次数；
- `census maps: ...` 列出「资源 ID / 原色 → 新色」的替换明细。

用它可以判断"还有哪些颜色没被换掉"。

### Q17. 能临时关掉某些 hook 吗？

可以。模块有**两套**诊断开关：

### 换肤层（`core/MqSkinHook.kt`）—— 4 个

| 开关名 | 作用范围 |
| --- | --- |
| `no_res` | 资源层 hook（`Resources.getColor` / `getColorStateList` / `getValue` / `TypedArray`） |
| `no_paint` | 绘制层 hook（`Paint.setColor` / `setTextColor` / `Canvas.drawColor`） |
| `no_view` | View 层 hook（`TextView.setTextColor` / `View.setBackgroundColor` / `setBackgroundTintList` / `GradientDrawable` / `ColorDrawable`） |
| `no_drawable` | Drawable 层 hook（`Resources.getDrawable` / `View.setBackground`） |

两种开启方式：

```bash
# 方式一：系统属性（推荐）
adb shell su -c 'setprop qqmoremd.flag.no_res 1'
adb shell su -c 'setprop qqmoremd.flag.no_paint 1'
```

```bash
# 方式二：白名单文件，每行一个开关名（# 开头为注释）
adb shell "echo no_res > /data/local/tmp/qqmoremd.flags"
```

> 方式二的兜底文件是 `/data/local/tmp/qqmoremd.flags` —— **每行一个开关名**，
> `#` 开头的行当注释忽略。属性读不到时用它。

> ⚠️ **必须用 `getprop` 读，不能用 `System.getProperty`。**
> Android 的 Java 属性表是在 **zygote 启动时固化**下来的，之后 `setprop` 写进去的值
> **对 fork 出来的应用进程不可见** —— `System.getProperty("qqmoremd.flag.no_res")`
> 永远读不到你刚 `setprop` 的东西。
> `getprop` 走的是另一条路（直接读 property service），能读到。
> 模块代码用的是 `Runtime.getRuntime().exec(arrayOf("getprop"))` 逐行正则匹配
> `^\[(qqmoremd\.flag\.[A-Za-z0-9_]+)\]: \[(\d)\]$`，实测可用。

**这四个开关在 QQ 启动时一次性读取，所以设置后必须重启 QQ 进程。**
启动时 logcat 会打印当前生效的开关集合：`qqmoremd  hook flags: [no_res]`。

关掉开关后颜色变回原样，就说明那个 hook 点是"元凶"，可以据此定位问题。

#### QUI token 层（`core/MqQuiHook.kt`）—— 2 个

| 开关名 | 作用 |
| --- | --- |
| `qqmoremd.flag.no_qui=1` | **整张 token 表都不覆盖**，用于 A/B 对比 |
| `qqmoremd.flag.qui_sentinel=1` | **哨兵模式**：所有命中映射的 token 强制改成洋红 `#FF00FF`。<br>凡是「由 token 表驱动」的区域都会变洋红；**没有任何区域变洋红，就说明那些区域根本不读 token 表** |

```bash
adb shell su -c 'setprop qqmoremd.flag.qui_sentinel 1'
adb shell su -c 'setprop qqmoremd.flag.no_qui 1'
```

> **这两个是运行时热读的**（`refreshFlags()` 最多每 2 秒刷新一次，
> 每次 `getCurrentTokenMap` 返回时都会重新判断），
> 所以**改完属性不用重启 QQ** —— 这和上面那四个不一样。
> 启动时 logcat 会打印 `qui flag no_qui=false raw=`。

> 顶栏 / 底栏 / 会话列表 / 搜索框本来就不读 token 表（见 Q7），
> 它们走的是 drawable / 资源级那条链路，用**上面那四个**开关去管。

### 另外两层没有独立开关

`core/MqResHook.kt`（QQ 自有资源树 / `SkinEngine` 层）与
`core/MqChatsListBgHook.kt`（会话列表层）**没有自己的 `qqmoremd.flag.*` 开关** ——
这两个文件里没有读属性的代码。所以：

| 想排查 | 怎么排查 |
| --- | --- |
| `SkinEngine` 层（顶栏 / 底栏 / 搜索框） | 用「换肤强度」分档二分：调成「关闭」时只剩 token 层；调成「基础 / 完整」时才轮到资源层与 `SkinEngine` 层 |
| 会话列表行底色 | 看 logcat 有没有 `hook ok: mq.chats.bg.color` / `hook ok: mq.chats.bg.row`；没有就说明这层没装上（QQ 升级后类名 / 方法名变了） |
| `SkinEngine` 层到底有没有生效 | 看 logcat 有没有 `nine patch tinted: qui_bg_nav_primary.9.png -> bg_nav_primary` 这类行 |

其它排查手段见 [`README.md`](../README.md) §6.2。

---

### Q18. 排查换肤问题，第一个该看什么日志？

看**颜色普查**（`core/MqCensus.kt`），它在 QQ 启动约 25 秒后打印一次，
**不受「调试日志」开关影响**，始终输出：

```
---- color census ----
census mq.skin.resources.getColor: #FFFFFFFF×120, #FF1A1C1E×88, ...
census maps: 7F0612DD FF1A1C1E->FF6750A4 x42, ...
---- census end ----
```

- `census <取色点>: #AARRGGBB×次数` —— 每个**取色点**实际流过了哪些颜色、各多少次。
  某个点一次都没出现 → 这条链路压根没被走到；
  出现了却还是原色 → 映射表里没收录这个颜色。
- `census maps: 资源ID 原色->新色 次数` —— 每个**资源**被换成什么色、换了多少次。
  判断「某个界面元素为什么没变色」的直接依据。

接着再用 Q17 的开关二分定位是哪个 hook 干的。

---

### Q19. QQ 里右下角那个小卡片是什么？

是「**Compose 覆盖层**」（`mq_overlay_enabled`），一个 Material You 悬浮控制面板，
**默认关闭**（`MqConfig.DEFAULTS` 里 `mq_overlay_enabled = 0`）。
在模块设置页打开后重启 QQ，**每个 QQ Activity** 的 decorView **右下角**会出现一个
28dp 圆角的小卡片（底部留 `96dp` 边距避开 QQ 的底部标签栏）：

- 收起时显示一个用主色画的小圆点 + 「qqmoremd」+ 一个「配色 / 收起」按钮；
- 展开后可以切**配色模式**（跟随系统 / 浅色 / 深色）、**调色板风格**（6 种）、
  选**种子色**（6 个预设色圆点）、开关**换肤**。

面板里的改动**当场生效**（会重建当前 QQ 进程的色板，logcat 出现
`palette rebuilt: seed=#FF0B57D0 …`），同时通过**显式广播**
`io.github.haperwu.qqmoremd.action.PUSH_SETTINGS` 回写模块 App 落库，
**下次启动继续生效**。

> ⚠️ 面板里的开关与选项是**自绘**的（`MqSwitch` / `Chip`，只用 `Modifier.clickable`），
> **不能**换成 Material 3 的 `Switch` / `FilterChip` —— 无障碍一读就会
> `Resources$NotFoundException: String resource ID #0x7f090098` 把 QQ 搞崩。详见 Q33。
>
> 「当场生效」的完整链路见 Q35；为什么不能用 `Activity.recreate()` 见 Q34。

> 如果开了却看不到面板，看 logcat 有没有
> `overlay owner attach failed, skip overlay` ——
> 这是**挂载 Compose 所需的 owner 失败**（见下）。
>
> QQ 的 Activity（例如 `SplashActivity`）**既不是 `LifecycleOwner`，也没有
> `ViewTreeLifecycleOwner`**，而 Compose 的 `WindowRecomposer` 强制要求
> `decorView` 上挂着 `ViewTreeLifecycleOwner`，否则会抛
> `IllegalStateException: ViewTreeLifecycleOwner not found` 直接把 QQ 搞崩。
> 所以模块**自己造了一套 owner**（`HostOwner`，同时实现 `LifecycleOwner` /
> `ViewModelStoreOwner` / `SavedStateRegistryOwner`），再用**反射**把它挂到
> `decorView` 的 ViewTree 上 ——
> `ViewTreeLifecycleOwner.set` / `ViewTreeViewModelStoreOwner.set` /
> `ViewTreeSavedStateRegistryOwner.set` 在不同库里可能是顶层函数也可能是静态方法，
> 编译期看不见 `-android` 变体，只能反射调用。
>
> > **自造 owner 有两条顺序上的硬要求**（顺序反了会抛异常）：
> > 一是 `SavedStateRegistry` 要**先 `performAttach()` 再 `performRestore(null)`**；
> >    二是 `Lifecycle` 必须**先推到 `CREATED` 再推到 `RESUMED`**，
> >    顺序反了会抛
> >    `You can 'consumeRestoredStateForKey' only after ... 'CREATED' state`。

**为什么回写只能走广播？** 另外两条路在宿主（QQ）进程里都被堵死了：

| 通道 | 结果 |
| --- | --- |
| 框架托管的远端偏好 `getRemotePreferences(...)` | 宿主侧是**只读**的，写会抛 `java.lang.UnsupportedOperationException: Read only implementation` |
| 模块 App 的 ContentProvider | QQ 的 manifest 没有 `<queries>` 声明，访问会抛 `java.lang.IllegalArgumentException: Unknown authority` |

广播是唯一**不需要改 QQ manifest** 的通道。

---

### Q20. 开发这个模块时踩过哪些坑？

三个会直接把功能打废的坑，记在这里省得重蹈：

1. **hook 回调的返回值类型必须与被 hook 方法的返回类型一致。**
   不一致会直接抛
   `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`。
   具体来说：
   - `View.setBackground(Drawable)` / `setTextColor(int)` 这类 **void** 方法，回调里只能 `return null`；
   - `ChatsColorCache.m(Context, int)` 这种返回 **原始 int** 的方法，回调里必须 `return` 一个 `Int` ——
     返回 `null` 会在拆箱时直接 NPE；
   - `Resources.getDrawable(int)` 必须 `return` 一个 **`Drawable` 实例**，
     返回 `null` 等于把背景设成空；
   - `SkinEngine.loadColorStateList(int)` 的返回类型是 QQ 自己的 `SkinnableColorStateList`，
     **不能**替换成普通 `ColorStateList`（会强转失败），只能**就地改色**再返回原对象。
2. **`View.setBackground` 回调漏掉 `call.proceed()` 会让整块界面变成纯黑** ——
   背景没被设置，容器就是空的。改背景色时是"`proceedWith` 换参数"，不是"直接拦住"。
3. **在宿主（QQ）进程里用带 Selected / ToggleableState 语义的 Compose 组件会搞崩 QQ。**
   M3 的 `Switch` / `FilterChip` / `Modifier.selectable` 会让 compose-ui 的无障碍委托去
   `resources.getString(R.string.selected)` 解析**它自己模块的**资源 ID（合并进宿主后是 `0x7f090098`），
   而宿主进程只有 **QQ 的 `Resources`** → 抛
   `android.content.res.Resources$NotFoundException: String resource ID #0x7f090098`，
   无障碍服务一读就崩。解法是**自绘**开关（只用 `Modifier.clickable`）—— 详见 Q33。

还有一个不致命但很容易卡住人的坑：

4. **`System.getProperty` 读不到 `setprop` 写的值。**
   Android 的 Java 属性表在 zygote 启动时固化，之后 `setprop` 对 fork 出来的应用进程不可见。
   诊断开关因此改用 `Runtime.exec(arrayOf("getprop"))` 读（见 Q17）。

---

### Q21. 有真机上的效果数据吗？

有，分两组。

**当前状态（棕色种子 `#8E4E00`，棕色调）**：换色已覆盖频道页整体、消息页顶栏、搜索框、底部标签栏、
聊天气泡（自己 / 对方）、Tab 文字与图标，**以及会话列表白底**
（纯白像素占比 **35.93% → 0.99%**，见 Q14）。
顶栏的像素从 `#EFF4FE`（9.49%）变成 `#FFF8F5`（9.50%），也就是当前色板的 `surface`。

**最新像素分布**（棕色种子 `#8E4E00`，棕色调）：

消息列表页 [`docs/screenshots/qq_final01.png`](../docs/screenshots/qq_final01.png)：

| 颜色 | 占比 | 对应角色 / 区域 |
| --- | --- | --- |
| `#FFF8F5` | **51.73%** | `surface` —— 顶栏 + 搜索框 + 会话列表行底色 |
| `#FFF1E8` | **19.65%** | `surface_container_low` —— 页面底色 |
| `#F5E5DB` | **8.47%** | 搜索框 / 卡片 |
| `#FFF6F2` | **7.51%** | 底部标签栏 |
| `#F0DFD3` | 3.66% | 描边 / 次级容器 |
| `#FFFFFF` | **1.00%** | 纯白**已基本消失**（换色前是 35.93%） |

频道页 [`docs/screenshots/qq_final_channel.png`](../docs/screenshots/qq_final_channel.png)：
`#FFF8F5` 占 **55.15%**。

**早期对照（红色种子 `#B3261E`）**：种子色设为 `#B3261E`（预设色块第 4 个）、重启 QQ 后抓主界面截图统计像素分布：

| 颜色 | 占比 | 对应 MD3 角色 |
| --- | --- | --- |
| `#FFF0EE` | **33.70%** | `surfaceContainerLow`（主背景） |
| `#F3DEDB` | 3.66% | `surfaceContainer`（搜索框 / 卡片底） |
| `#F7E4E1` | 3.10% | `surfaceContainerHigh` |
| `#904A42` | 3.74% | `primary`（强调色） |
| `#534341` | 1.00% | `onSurfaceVariant` |
| `#231918` | 0.76% | `onSurface`（正文） |

原本占 **39.10%** 的 `#FFFFFF` 基本消失，说明底色确实换掉了。
**当时仍未换色的**：顶栏 `#EFF4FE`，占 9.49%（9-patch 图片）——
这一条后来已经解决，见 Q14 与 Q6 第 4 条。

> 顺带一提：搜索框一度因为「品牌蓝 → `primary`」的映射变成深红 `#904A42`，
> 原因是换色时把 alpha 也换成了不透明。已修 —— `colorFor(role, original)` 现在**保留原色 alpha**，
> 半透明品牌色 `#330099FF` 换完仍是半透明，搜索框因此回到浅粉 `#F3DEDB`。
> 保留 alpha 的写法是只换 RGB：
>
> ```
> (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
> ```
>
> 会话列表层（`core/MqChatsListBgHook.kt`）也遵守同一条规则。

**聊天气泡的 A/B 对照**（把 QUI token 覆盖打开 / 关闭各抓一次聊天页）：

| 颜色 | 关掉 token 覆盖 | 打开 token 覆盖 | 角色 |
| --- | --- | --- | --- |
| `#F7E4E1` | 5.37% | **48.00%** | `chat_bubble_other`（对方气泡） |
| `#FFDAD5` | — | **1.43%** | `chat_bubble_self`（自己的气泡，新增） |

**深色模式的像素分布**（配色模式选「深色」）：

| 截图 | 背景色 `#0E1513` | 文字色 `#FAF8FF` |
| --- | --- | --- |
| [`qq_dark04.png`](../docs/screenshots/qq_dark04.png) | 69.42% | 9.52% |
| [`qq_dark06.png`](../docs/screenshots/qq_dark06.png) | 78.92% | — |
| [`qq_v2hook02.png`](../docs/screenshots/qq_v2hook02.png) | 79.12% | — |

> 深色下这两个值是**色板推导**出来的实测色值，不是代码里的常量（见 Q12）。

**悬浮面板的实时换肤与回写**（在 QQ 的面板里点一个蓝色种子色），logcat 依次出现：

```
palette rebuilt: seed=#FF0B57D0 style=0 dark=false   ← 当前 QQ 进程立刻换肤
host setting pushed: mq_seed_color=#8E4E00           ← 面板把改动发回模块 App
host settings pushed: 1 keys                         ← 模块 App 落库
remote settings published: 12 keys                   ← 模块 App 重新发布给 QQ
```

模块 App 的设置界面会**立即显示新种子色**并跟随换肤。

---

## 四、配置与数据

### Q22. 配置存在哪里？能不能手动改？

| 用途 | SharedPreferences 名 | 键 |
| --- | --- | --- |
| 换肤与全部功能设置 | `qqmoremd_settings` | 见 [`使用说明.md`](使用说明.md) 速查表 |
| 设置页界面风格 | `qqmoremd_ui` | `mq_ui_theme` |

模块还提供一个**只读**的 ContentProvider，可以直接查：

```bash
adb shell content query --uri content://io.github.haperwu.qqmoremd.settings/__all__
adb shell content query --uri content://io.github.haperwu.qqmoremd.settings/mq_skin_level
```

返回列为 `k`（键）、`v`（数值型）、`s`（字符串型）。
写入请求（`insert`/`update`/`delete`）会被拒绝 —— 改配置请用模块设置页，
或用 QQ 内的悬浮面板（Q19）。

> Provider 另外保留了写入口 `call("set", key, bundleOf("v" to value))`，
> 但**QQ 进程里用不了它** —— QQ 的 manifest 没有 `<queries>` 声明，
> 访问会抛 `java.lang.IllegalArgumentException: Unknown authority`。
> 悬浮面板的回写实际走的是显式广播，见 Q19 与 Q24。

> ⚠️ **模块 App 的 prefs 被卸载清掉后，用 root 手工写回必须先停进程、再补属主、权限与 SELinux 标签**：
> ```bash
> # 1) 写之前先 force-stop，否则它会用内存里的旧值把文件覆盖回去
> adb shell am force-stop io.github.haperwu.qqmoremd
>
> # 2) 取 uid
> adb shell pm list packages -U | grep qqmoremd
>
> # 3) 写文件后补属主、权限与 SELinux 标签
> adb shell su -c "chown -R <uid>:<uid> /data/data/io.github.haperwu.qqmoremd/shared_prefs"
> adb shell su -c "chmod 660 /data/data/io.github.haperwu.qqmoremd/shared_prefs/qqmoremd_settings.xml"
> adb shell su -c "restorecon -R /data/data/io.github.haperwu.qqmoremd"
> ```
> `<uid>` 用 `adb shell pm list packages -U | grep qqmoremd` 取
> （输出形如 `package:io.github.haperwu.qqmoremd uid:10123`）。
> 少了这些步骤，文件属主会变成 root、权限与标签不对，**模块 App 会读不到**，
> 表现为「配置写进去了但设置页没反应」。

### Q23. 配置是怎么送到 QQ 里的？

三条通道，任何一条可用即可：

1. **框架远端配置** `RemotePreferences`（group = `qqmoremd_settings`）—— 最可靠；
2. **显式广播** `io.github.haperwu.qqmoremd.action.CONFIG_CHANGED` —— 立即送达；
3. **只读 ContentProvider** —— QQ 侧每 5 秒轮询 + `ContentObserver` 监听。

三条都拿不到时，QQ 使用内置默认值（与设置界面显示的默认值一致）。

### Q24. 在 QQ 的悬浮面板里改了颜色，模块 App 的设置界面却没同步？

十有八九是**模块 App 处于 stopped 状态**。

回写走的是显式广播 `io.github.haperwu.qqmoremd.action.PUSH_SETTINGS`
→ 模块 App 的 manifest receiver `core/MqSettingsReceiver.kt`。
Android 对处于 stopped 状态的 App **不再投送它的 manifest receiver**，
于是 QQ 那边看起来"改不动"，其实是**广播没人收**。

会进入 stopped 状态的典型场景有两个：

| 场景 | 说明 |
| --- | --- |
| `am force-stop com.tencent.mobileqq` 之外，对模块 App 执行过 `am force-stop io.github.haperwu.qqmoremd` | 系统把整个包标记为 stopped |
| **刚被 `adb install -r` 重装**（或全新安装） | 系统会给新装的包打上 stopped 标记，直到第一次启动 |

**解决办法**：把模块 App 打开一次（进一次设置界面），之后广播就能正常收到。

对照 logcat 判断卡在哪一环：

| logcat 现象 | 含义 |
| --- | --- |
| 有 `host setting pushed: mq_seed_color=…`，**没有** `host settings pushed: …` | 广播没人收 —— 模块 App 被 force-stop / 从未启动 |
| 有 `host settings pushed: N keys`，**没有** `remote settings published: N keys` | 模块 App 收下了但没发布，检查模块 App 是否崩溃 |
| 有 `remote settings published: N keys` | 链路正常，模块 App 设置界面会立即显示新值 |

模块 App 侧在 Xposed 服务绑定时的顺序是**先吸收远端、再发布本地**
（`remote settings adopted: N keys` → `remote settings published: N keys`），
避免本地旧值把宿主侧的修改盖掉；同时监听远端偏好变化，宿主侧一改就实时吸收。

### Q25. 删掉模块 App 会怎样？

QQ 会退回使用内置默认值继续换肤（远端配置由框架托管，不随 App 卸载消失），
但你再也打不开设置页调整配置了。重新安装即可恢复。

> 卸载会**连同私有目录一起删掉** `shared_prefs/qqmoremd_settings.xml`。
> 如果你想用 root 手工把它写回来，记得先 `chown <uid>:<uid>` 再 `restorecon -R`（见 Q22），
> 否则模块 App 读不到那个文件。

---

## 五、版本与兼容

### Q26. 支持哪些 QQ 版本？

当前映射表是针对 **QQ 9.3.85**（versionCode 16920）离线生成的。

**QQ 升级后资源 ID 可能被打乱**，映射表会失效 —— 见
[`docs/qq_skin_map.md`](qq_skin_map.md)。此时按值兜底仍会提供部分换色效果，
但准确度下降。需要重新生成映射表：

```bash
python3 tools/build_skin_map.py
```

该脚本需要 `.apk/qq-9.3.85.apk`、`.apk/qq_resources.txt`（`aapt2 dump` 的输出）
和 `.apk/dex/` 目录，产物写入 `app/src/main/assets/qq_skin_map.json`。

### Q27. 系统版本要求？

- **Android 8.0（API 26）及以上**（`minSdk 26`）。
- 编译需要 **compileSdk 37 / compileSdkMinor 2**。
- 系统动态取色需要 **Android 12（API 31）及以上**。
- 导航栏"彻底透明"需要 **Android 10（API 29）及以上**。

### Q28. LSPosed / Xposed 版本要求？

模块基于 **LibXposed API 102**（`minApiVersion=102` / `targetApiVersion=102`），
需要支持 API 102 的 LSPosed（例如 LSPosed 的 modern 分支或 Zygisk 版）。
老版本 LSPosed（API 93 那套）不满足要求。

---

## 六、构建

### Q29. 构建报 `compileSdk` 相关错误？

`app/build.gradle` 里配的是 `compileSdk 37` + `compileSdkMinor 2`。
LibXposed `api`/`service` 102.0.0 的 AAR 要求 `compileSdk >= 37`，
Miuix 0.9.5-rc01 要求 37.2。

### Q30. 构建报 Kotlin 元数据版本错误？

Miuix 0.9.5-rc01 / Compose Multiplatform 1.13.0-rc01 是用 **Kotlin 2.4.21** 编译的，
用 2.2.x 读它的元数据会失败。本项目根 `build.gradle` 已锁定 Kotlin 2.4.21，
请确认 Gradle 用的 JDK 是完整的 **JDK**（不是 JRE）。

### Q31. 发布版 APK 没有正式签名？

`app/build.gradle` 从 `signing.properties` 读取签名配置
（也可以用环境变量 `ANDROID_SIGNING_PROPERTIES` 指定路径）。
只有 `storeFile` / `storePassword` / `keyAlias` / `keyPassword` **四项齐全**
才会启用正式签名，否则 Gradle 会打印警告并回退到 AGP 的 debug 签名。

参考 `signing.properties.example`：

```properties
storeFile=qqmoremd-release.jks
storePassword=CHANGE_ME
keyAlias=qqmoremd
keyPassword=CHANGE_ME
```

> `signing.properties` 与 keystore 都在 `.gitignore` 里，不要提交。

### Q32. 日常调试怎么快速迭代？

LSPosed 注册过模块之后，**不需要每次都重启手机**：

```bash
# 1) 构建
cd /home/haper/Documents/deepseek-harness/qqmoremd && \
JAVA_HOME=/home/haper/jdk/jdk-25 ANDROID_HOME=/home/haper/android-sdk \
./gradlew :app:assembleRelease --console=plain

# 2) 覆盖安装（不重启手机）
adb -s 3B157N001GB00000 install -r app/build/outputs/apk/release/app-release.apk

# 3) 重启 QQ 进程（必须！QQ 会缓存已解析的颜色）
adb -s 3B157N001GB00000 shell am force-stop com.tencent.mobileqq

# 4) 重新拉起 QQ
adb -s 3B157N001GB00000 shell am start -n com.tencent.mobileqq/.activity.SplashActivity

# 5) 看日志
adb -s 3B157N001GB00000 logcat -d -s qqmoremd
```

> 覆盖安装**不会**让 LSPosed 里的模块失效（模块 id 没变）。
> 但**改完配色一定要重启 QQ 进程**，否则看不到效果 —— QQ 会把解析好的颜色缓存进静态字段。

> ⚠️ **构建必须用完整 JDK，不能用只有 JRE 的运行时** —— release 和 debug 打包都一样。
> 本机 `/usr/lib/jvm/java-25-openjdk` 只有 JRE（没有 `javac`），
> 用它跑 Gradle 会报 `does not provide the required capabilities: [JAVA_COMPILER]`，
> 所以命令行里要显式带上 `JAVA_HOME=/home/haper/jdk/jdk-25`。
> 调试打包用 `:app:assembleDebug`（或 `./tools/build.sh debug`），同样要带上这个 `JAVA_HOME`。

首次安装 / 需要在 LSPosed 里注册并启用模块时，用 `./tools/install_and_enable.sh`
（它会拉 `/data/adb/lspd/config/modules_config.db` 改写 `modules` / `modules_state` / `scope`
三张表，然后重启手机）。

---

## 七、宿主进程崩溃与实时换肤

这一节收的是**「把 QQ 搞崩了」**和**「能不能不重启 QQ」**两类问题。

### Q33. QQ 无故崩溃，日志里有 `Resources$NotFoundException: String resource ID #0x7f090098`？

这是本模块踩过的**最严重的一个坑**，成因是 **Compose 无障碍语义 + 宿主资源 ID 冲突**：

| 环节 | 发生了什么 |
| --- | --- |
| 1 | 模块在 QQ 进程里挂了一个 Compose 面板，里面用了 **Material 3 的 `Switch` / `FilterChip`**（或任何写了 `Modifier.selectable` 的组件） |
| 2 | 这些组件会写 `SemanticsProperties.ToggleableState` / `Selected` 语义 |
| 3 | compose-ui 的**无障碍委托**随后要用 `resources.getString(R.string.selected)` / `R.string.indeterminate` 取文案 |
| 4 | 这两个字符串是 **compose-ui 自己模块**的资源 ID；合并进宿主 APK 后是 `0x7f090098` |
| 5 | 在 QQ 进程里，这些 ID 被交给了 **QQ 的 `Resources`** 解析 → 抛 `android.content.res.Resources$NotFoundException: String resource ID #0x7f090098` |
| 6 | 无障碍服务一读，**QQ 进程直接崩** |

关键点是：**这不是「取色取错了」，而是「在宿主进程里用了宿主不认识的资源 ID」**。
只要宿主 APK 里没有那个 ID，Compose 的无障碍代理就会崩。

**模块的解法**：`ui/overlay/MqOverlayPanel.kt` 里的开关与选项**全部自绘**，**只用 `Modifier.clickable`**，
不写任何 Selected / ToggleableState 语义：

| 组件 | 尺寸 / 样式 | 语义 |
| --- | --- | --- |
| `MqSwitch`（自绘） | 52×32dp，track = `primary` / `surfaceVariant`，thumb = `onPrimary` / `outline` | 只用 `Modifier.clickable` |
| `Chip`（自绘） | `RoundedCornerShape(8.dp)`，选中态用 `secondaryContainer` | 只用 `Modifier.clickable` |

> ⚠️ **这两处不能改回 M3 的 `Switch` / `FilterChip`**，一改回去无障碍一读就崩。

修复后的实机截图：[`screenshots/qq_chipfix03.png`](screenshots/qq_chipfix03.png)。

排查建议：先关掉「Compose 覆盖层」再开无障碍服务，如果不再崩，就确定是这一条。

### Q34. 能不能用 `Activity.recreate()` 让 QQ 立刻换肤？

**不能，实测会把 QQ 顶回登录页。**

`recreate()` 会销毁并重建宿主 Activity，而 QQ 的登录态检查在 Activity 重建时先跑，
原 Activity 的返回栈复现不出来，于是 QQ 看起来像「被登出了」。

模块现在走的是「**清缓存 + 清颜色总闸 + 列表重绑 + 通知主题引擎**」这条路
（`core/MqOverlay.kt` 的 `refreshHostUi()`）：

```
MqResHook.invalidate()                 ← 清换肤层缓存，重新给 tintedPaints / tintedDrawables 套色
MqChatsListBgHook.invalidate()         ← 清 ChatsColorCache + 让会话列表 RecyclerView 重绑
MqResHook.notifyUiChanged(activity)   ← 反射调用 com.tencent.theme.SkinEngine.getInstances().notifyUIChanged(Context)
```

全程**不碰 Activity 生命周期**。详见 [`README.md`](../README.md) §3.14。

### Q35. 在 QQ 里的悬浮面板改了颜色，QQ 能当场变色吗？

**能，不需要重启 QQ。**

前提是打开「Compose 覆盖层」（`mq_overlay_enabled`，默认关闭）。面板在 QQ 界面右下角，
改种子色 / 配色模式 / 调色板风格之后：

1. 面板先通过**显式广播** `io.github.haperwu.qqmoremd.action.PUSH_SETTINGS`
   把新值写回模块 App（模块 App 侧 `core/MqSettingsReceiver.kt` 接收并落盘）；
2. 再调 `MqSkin.setLocalOverride(seed, style, dark)` 重建**当前 QQ 进程**的色板
   （logcat 会打 `palette rebuilt: seed=#FF0B57D0 style=... dark=...`）；
3. 最后调 `refreshHostUi()` 让宿主界面重刷（见 Q34）。

实机截图：[`screenshots/qq_live_teal.png`](screenshots/qq_live_teal.png)。

> ⚠️ **面板的改动要能落盘，前提是模块 App 处在可接收广播的状态。**
> 模块 App 被 `am force-stop` 过、或刚被 `adb install -r` 重装（系统会标记为 stopped）时，
> 面板里的改动**只在当前 QQ 进程内有效**，模块 App 里看不到 —— 先手动打开一次模块 App 即可恢复（见 Q24）。

> ⚠️ **通过模块设置页改配色仍然需要重启 QQ**（Q5）。
> 「当场生效」只覆盖**悬浮面板**这条路径，因为只有它能在 QQ 进程内部直接重建色板。

---

## 八、反馈问题

反馈时请附上：

1. 手机型号与 Android 版本；
2. QQ 版本（`adb shell dumpsys package com.tencent.mobileqq | grep versionName`）；
3. LSPosed 版本；
4. 「调试日志」开启后的完整 logcat：
   ```bash
   adb logcat -c && adb shell am force-stop com.tencent.mobileqq
   adb shell am start -n com.tencent.mobileqq/.activity.SplashActivity
   sleep 30 && adb logcat -d -s qqmoremd:* LSPosed:* > qqmoremd-log.txt
   ```
5. 你期望的效果截图与实际效果截图。
