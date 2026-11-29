# qqmoremd

[![Release](https://img.shields.io/github/v/release/HaperWu/qqmoremd?display_name=tag&color=7E57C2)](https://github.com/HaperWu/qqmoremd/releases/latest)
[![Target](https://img.shields.io/badge/QQ-9.3.85-07C160)](https://github.com/HaperWu/qqmoremd)
[![API](https://img.shields.io/badge/Xposed%20API-102-3DDC84)](https://github.com/HaperWu/qqmoremd)

> 一个基于 **LSPosed / libxposed API 102** 的 QQ 换肤与 Material You 主题模块。
> 目标宿主：`com.tencent.mobileqq` **9.3.85**。模块包名：`io.github.haperwu.qqmoremd`。
>
> 📦 **已收录于 LSPosed 模块仓库**：<https://modules.lsposed.org/module/io.github.haperwu.qqmoremd/>

### 下载

| 版本 | 安装包 | 说明 |
|---|---|---|
| [v0.1.0](https://github.com/HaperWu/qqmoremd/releases/tag/v0.1.0) | [`app-release.apk`](https://github.com/HaperWu/qqmoremd/releases/download/v0.1.0/app-release.apk) | 首个可用版本，已附 sha256 校验值 |

安装后需在 **LSPosed → 模块 → qqmoremd → 作用域**勾选 **QQ**，再重启 QQ。
详细步骤见 [docs/使用说明.md](docs/使用说明.md)。

---

## 一、项目定位

qqmoremd 想解决的问题是：**QQ 自带的夜间模式/主题包都不是 Material Design 3（Material You）那一套**，想要一套跟随系统壁纸取色、能自由选色板风格的浅色/深色配色，只能靠改主题包或者换图标包。

本模块走的是另一条路：**不碰 QQ 的 APK、不装主题包、不改 QQ 自身设置**，而是作为一个 Xposed 模块，在 QQ 进程里拦截「取色」这一动作，把 QQ 原本要用的颜色翻译成 Material You 色板里的对应角色色。

因此它的定位是：

- **纯运行时换肤**：不写 QQ 的 data 分区，不下载任何东西，不需要 Root 之外的特殊权限（仅需要 LSPosed 给模块授予 QQ 的作用域）。
- **Material You 优先**：配色由 Material Color Utilities 从种子色推导，跟随系统动态取色（Android 12+），并提供 6 种官方色板风格。
- **克制可控**：换肤强度分档（关闭 / 基础 / 完整），系统栏样式独立开关，随时可以整体退回 QQ 原貌。
- **自绘设置页**：模块自带一个 Compose 设置页，可选 Material 3 或 Miuix 两种界面风格。

> 本模块不是 QQ 主题包，不是图标包，也不修改 QQ 的任何资源文件。它只在运行期改变 QQ 读到的颜色值。

---

## 二、核心能力

| 能力 | 说明 | 实现位置 |
| --- | --- | --- |
| MD3 动态配色 | 从系统壁纸取色作种子色，生成整套 Material 3 角色色并套用到 QQ | `core/MqPalette.kt`、`core/MqSkin.kt` |
| 手动种子色 | 关闭动态取色后，用 `#RRGGBB` 指定种子色 | `ui/UiThemeState.kt` |
| 6 种调色板风格 | TonalSpot / Vibrant / Expressive / Content / FruitSalad / Neutral | `core/MqPalette.kt` |
| 三级换肤命中 | 资源 ID 命中 → 颜色原值命中 → 运行时色调归类 | `core/MqSkin.kt`、`core/MqSkinMap.kt` |
| 换肤强度分档 | 关闭 / 基础（只换强调色系）/ 完整（额外做运行时色调归类） | `core/MqSkin.kt` |
| 沉浸式系统栏 | 状态栏、导航栏透明化与图标明暗控制 | `core/MqSystemBarHook.kt` |
| 圆角统一 | 按 `mq_corner_radius` 统一圆角矩形 / 胶囊形状的圆角 | `core/MqSkinHook.kt` |
| 强制深色文字 | 浅色模式下把过浅的文字色压成 on_surface | `core/MqSkin.kt` |
| QQ 内悬浮控制面板 | 在 QQ 里直接改配色，改完当场生效，改动还能回写模块 App | `core/MqOverlay.kt`、`ui/overlay/MqOverlayPanel.kt` |
| 跨进程配置同步 | 设置项从模块 App 推送到 QQ 进程（三条通道互为兜底） | `core/MqRemoteSettings.kt`、`core/MqSettingsClient.kt` |
| 宿主侧回写通道 | QQ 里改的配色通过显式广播回写模块 App 并持久化 | `core/MqSettingsReceiver.kt` |
| QUI token 覆盖 | 改写 QQ 的设计 token 表（**聊天气泡**底色 / 引用块 / 文字） | `core/MqQuiHook.kt` |
| QQ 自有资源树接管 | 接管 `SkinEngine` / `QUITintHelper`，把 QQ 自己 `r/` 树里的颜色与 9-patch 图片换成色板色（**顶栏已实测换色成功**） | `core/MqResHook.kt` |
| v2 主题引擎接管 | 接管 `com.tencent.theme.v2.loader.b`（v2 主题门面）与 `com.tencent.theme.v2.attr.b`（布局属性应用器），把 v2 主题的取色 / 取图换成色板色（**已实测换色成功**，见 §3.10 与截图 [`qq_v2hook02.png`](docs/screenshots/qq_v2hook02.png)） | `core/MqResHook.kt` |
| 主题属性接管 | 拦 `Resources.Theme.resolveAttribute`，改写 `android:textColorPrimary` 一类主题属性（**深色模式下文字色的来源**） | `core/MqSkinHook.kt` |
| 会话列表换色 | 拦会话列表颜色的唯一出口 + 行背景装配，把白底换成色板底色（**已实测换色成功**，白底 35.93% → 0.99%） | `core/MqChatsListBgHook.kt` |
| 宿主底色兜底扫描 | 扫描 QQ 视图树里的纯白 / 淡蓝纯色背景并按色板替换，同时打印命中情况 | `core/MqSystemBarHook.kt` |
| 颜色普查诊断 | 统计每个取色点实际流过的颜色，定位"没换掉的颜色" | `core/MqCensus.kt` |
| 换肤分组诊断开关 | 可在真机上单独关掉某一组 hook，用于二分定位 | `core/MqSkinHook.kt` |
| QUI token 诊断开关 | 整表关闭 / 洋红哨兵，用来定位哪些区域真的读 token 表 | `core/MqQuiHook.kt` |
| 深色模式 | 配色模式三档「跟随系统 / 浅色 / 深色」，深色下整套 MD3 色板反相 | `core/MqSkin.kt`、`core/MqPalette.kt` |
| 实时换肤 | 在 QQ 内悬浮面板改种子色，QQ 界面**当场**变色，不用重启 QQ | `core/MqOverlay.kt`、`ui/overlay/MqOverlayPanel.kt` |

### 2.1 设置项一览（13 项）

前 12 项存放在宿主共享的 `SharedPreferences`（`qqmoremd_settings`），第 13 项 `mq_ui_theme`
存放在模块 App 自己的 `qqmoremd_ui`（见 `core/MqConfig.kt` 与 `ui/UiThemeState.kt`）。

| # | 键名 | 含义 | 默认值 | 作用范围 | 需要重启 QQ？ |
| --- | --- | --- | --- | --- | --- |
| 1 | `mq_enabled` | 换肤总开关 | `1`（开） | 全部换肤管线（系统栏不受影响） | 是 |
| 2 | `mq_ui_theme` | 模块 App 设置页风格 | `material`（Material 3） | **仅模块 App**，不影响 QQ | 否 |
| 3 | `mq_color_mode` | 配色模式：跟随系统 / 浅色 / 深色 | `0`（跟随系统） | 色板明暗 + 系统栏图标明暗 | 是 |
| 4 | `mq_dynamic_color` | 是否从系统壁纸取色作种子色 | `1`（开） | 种子色来源 | 是 |
| 5 | `mq_palette_style` | 调色板风格 | `0`（TonalSpot） | 色板生成算法 | 是 |
| 6 | `mq_seed_color` | 手动种子色 | `#6750A4` | 色板生成的唯一输入色 | 是 |
| 7 | `mq_skin_level` | 换肤强度：关闭 / 基础 / 完整 | `2`（完整） | 换肤管线覆盖范围 | 是 |
| 8 | `mq_corner_radius` | 圆角半径（dp） | `16` | 圆角矩形 / 胶囊背景 | 是 |
| 9 | `mq_status_bar` | 状态栏样式 | `1`（透明） | 状态栏背景与图标明暗 | 否（切页面即生效） |
| 10 | `mq_nav_bar` | 导航栏样式 | `1`（透明） | 导航栏背景与图标明暗 | 否（切页面即生效） |
| 11 | `mq_force_dark_text` | 浅色模式下强制把过浅文字压成 on_surface | `0`（关） | 文字色 | 是 |
| 12 | `mq_overlay_enabled` | QQ 内悬浮控制面板 | `0`（关） | QQ 内浮层 UI | 是（面板**内部**改动当场生效） |
| 13 | `mq_log` | 调试日志 | `0`（关） | logcat 输出 | 否 |

> 表中 1–13 的编号与 [docs/使用说明.md](docs/使用说明.md) 的「设置项速查表」一致。
> `mq_color_mode` / `mq_palette_style` / `mq_skin_level` / `mq_status_bar` / `mq_nav_bar`
> 的取值含义见 [docs/使用说明.md](docs/使用说明.md)。

---

## 三、实现原理

### 3.1 模块框架：libxposed API 102

模块入口类是 `app/src/main/java/io/github/haperwu/qqmoremd/QqMoreMdModule.kt`，由
`app/src/main/resources/META-INF/xposed/java_init.list` 以字符串形式反射加载：

```
io.github.haperwu.qqmoremd.QqMoreMdModule
```

模块元数据在 `app/src/main/resources/META-INF/xposed/module.prop`：

| 字段 | 值 |
| --- | --- |
| `id` | `io.github.haperwu.qqmoremd` |
| `name` | qqmoremd |
| `version` / `versionCode` | `0.1.0` / `1` |
| `author` | haperwu |
| `minApiVersion` / `targetApiVersion` | `102` / `102` |
| `staticScope` | `true` |
| `autoHotReload` | `false` |

作用域声明在 `app/src/main/resources/META-INF/xposed/scope.list`（单行 `com.tencent.mobileqq`）。

`QqMoreMdModule` 的关键行为：

- `onPackageLoaded()` —— 在**包刚被加载、QQ 的 `Application.onCreate()` 还没跑**时就安装
  **资源 / 绘制层**的 Hook。
  原因见 `docs/qq_internals.md`：QQ 会把解析好的颜色缓存进静态字段，等 `Application.onCreate` 之后就晚了。
- `onPackageReady()` —— 兜底再装一次；并在这里安装**必须拿到 QQ ClassLoader 才能装**的三层
  （`MqQuiHook` / `MqResHook` / `MqChatsListBgHook`），最后启动 `MqSettingsClient`（配置读取）。
- 只处理 `com.tencent.mobileqq`，且**只在 QQ 主进程**生效（跳过 `:tools` / `:msdk` / `:sandbox` 等子进程）。
- 安装顺序：`MqSkin.init()` → `MqSkinHook.install()` → `MqSystemBarHook.install()` →
  `MqOverlay.install()` → 注册配置变化回调（回调里会 `MqSkin.refresh()` +
  `MqResHook.invalidate()` + `MqChatsListBgHook.invalidate()`）→ `MqCensus.start()`。
- `MqQuiHook.install(param.classLoader)` / `MqResHook.install(param.classLoader)` /
  `MqChatsListBgHook.install(param.classLoader)` 单独放在 `onPackageReady()`：
  它们要反射加载 QQ 自己的类（`com.tencent.mobileqq.vas.theme.api.QUIUtil`、
  `com.tencent.theme.SkinEngine`、`com.tencent.qqnt.chats.utils.ChatsColorCache`），
  **只有 `PackageReadyParam.getClassLoader()` 能拿到 QQ 的 ClassLoader，而且每包只有一次**。

Hook 封装在 `core/MqHook.kt`，基于 `XposedInterface.hook(...).intercept(...)`，
异常模式为 `PROTECTIVE`：hook 处理器抛异常时自动兜底调用原方法，避免把 QQ 搞崩。

> **API 102 的三条硬约束**（都实测踩过）：
>
> 1. **没有 `XResources`，也没有 `@BeforeInvocation` / `@AfterInvocation`**，
>    所有回调都只能在 `XposedInterface.Chain` 上完成 —— 也就是只能"在方法调用前后插一脚"，
>    拿不到框架内部的资源对象；
> 2. **hook 回调的返回值类型必须与被 hook 方法的返回类型严格一致**，
>    否则直接抛 `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`；
> 3. **hook 回调里必须记得 `call.proceed()`** —— 漏掉会让视图拿不到背景，
>    表现为主界面**整块纯黑**。
>
> 详见 `docs/LibXposed_API102_模块开发指南.md`。

### 3.2 为什么不能直接换资源

**Xposed API 102 没有资源替换 API（没有 `XResources` / `XModuleResources`）。**
老版 Xposed 框架的 `XModuleResources.replace()`、`hookResValue()` 这类能力在 API 102 里不存在，
因此本模块**无法把 QQ 的某个 `color/xxx` 资源整体换掉**。

取而代之的做法是：拦截「取色」这个动作。QQ 最终要拿到一个 ARGB 整数，
无论它是来自资源表、来自 JSON token 表、还是写死在代码里的常量，
最终都会经过某条取色链路。模块就在这些链路上把返回的颜色值翻译掉。

整个模块一共装了 **55 个 hook**（源码里是 **51 处** hook 调用点，
其中 `RecordingCanvas` 的 4 个 `drawBitmap` 重载由 1 处调用点循环展开，
`BitmapDrawable.draw` / `NinePatchDrawable.draw` 由 1 处工厂展开），
按**实现文件**分六层，每层管一件事：

| 层 | 文件 | hook 数 | 装在哪个时机 | 管什么 |
| --- | --- | --- | --- | --- |
| 资源 / 绘制层 | `core/MqSkinHook.kt` | **36** | `onPackageLoaded`（越早越好） | Android 标准资源与绘制 API |
| QUI token 层 | `core/MqQuiHook.kt` | **4** | `onPackageReady` | QQ 自绘层的设计 token 表（聊天气泡） |
| QQ 自有资源树层 | `core/MqResHook.kt` | **10** | `onPackageReady` | `SkinEngine` / `QUITintHelper` / v2 主题引擎（顶栏 9-patch 等） |
| 会话列表配色层 | `core/MqChatsListBgHook.kt` | **2** | `onPackageReady` | 会话列表行底色 |
| 系统栏层 | `core/MqSystemBarHook.kt` | **2** | `onPackageLoaded` | 状态栏 / 导航栏颜色与图标明暗 |
| 悬浮面板层 | `core/MqOverlay.kt` | **1** | `onPackageLoaded` | QQ 内悬浮控制面板 |

按**换肤能力**划分，模块实际覆盖七层（不同区域走的是完全不同的取色链路，
这也是为什么有的地方要换专门的 hook）：

| 层 | 拦的是什么 | 实现位置 |
| --- | --- | --- |
| **framework 资源层** | `Resources.getColor` / `getColorStateList` / `getValue`、`TypedArray.getColor` / `getColorStateList` | `core/MqSkinHook.kt` |
| **Paint / Canvas 层** | `Paint.setColor`、`Canvas.drawColor`、6 个 `Canvas.drawBitmap` 重载、`View.setBackground` / `setBackgroundColor`、`TextView.setTextColor`、`Drawable.setTint`、`View.setBackgroundTintList` | `core/MqSkinHook.kt` |
| **QUI token 表层** | `com.tencent.mobileqq.vas.theme.api.QUIUtil` 的 `getCurrentTokenMap` / `overrideTokenMap` / `getDefaultThemeTokenMap` / `filterQUIPrefix`（映射表 `assets/qq_token_roles.json`，共 **194** 条） | `core/MqQuiHook.kt` |
| **SkinEngine（`r/` 资源树）层** | `com.tencent.theme.SkinEngine` 的 `getColor` / `loadColorStateList` / `loadDrawable`，加 `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint` —— 这一层负责顶栏 9-patch 与 `r/` 资源树 | `core/MqResHook.kt` |
| **v2 主题引擎层** | `com.tencent.theme.v2.loader.b` 的 `d(Context,int)` / `e(Context,int)` / `f(Context,int)`（v2 主题门面），与 `com.tencent.theme.v2.attr.b` 的 `c()` / `d()` / `e()`（布局属性应用器） | `core/MqResHook.kt` |
| **会话列表 ChatsColorCache 颜色总闸层** | `com.tencent.qqnt.chats.utils.ChatsColorCache.m(Context,int)` 总闸 + `com.tencent.qqnt.chats.core.itempart.background.b.a(itemdata.j, View)` 行背景装配 | `core/MqChatsListBgHook.kt` |
| **主题属性层（Theme.resolveAttribute）** | `android.content.res.Resources$Theme.resolveAttribute(int, TypedValue, boolean)` —— `android:textColorPrimary` 一类主题属性的来源，**不走 `getColor`**，深色模式文字色靠它换 | `core/MqSkinHook.kt` |

`core/MqSkinHook.kt` 这 36 个分八组：

| 组 | hook 数 | Hook 点 |
| --- | --- | --- |
| 资源层 | 8 | `Resources.getColor(int)`、`Resources.getColor(int,Theme)`、`Resources.getColorStateList(int)`、`Resources.getColorStateList(int,Theme)`、`TypedArray.getColor(int,int)`、`TypedArray.getColorStateList(int)`、`Resources.getValue(int,TypedValue,boolean)`（总漏斗）、`Resources.Theme.resolveAttribute(int,TypedValue,boolean)`（主题属性） |
| 绘制层 | 3 | `Paint.setColor`、`Paint.setTextColor`、`Canvas.drawColor` |
| 自绘矩形层 | 4 | `Canvas.drawRect` 的 3 个重载（`Rect` / `RectF` / `float×4`）+ `Canvas.drawRoundRect` —— QQ 很多整块底色是**自绘矩形**，颜色写在 Paint 里，`setColor` 那一层拦不到 |
| View 层 | 6 | `TextView.setTextColor`、`View.setBackgroundColor`、`GradientDrawable.setColor`、`ColorDrawable.setColor`、`Drawable.setTint`、`View.setBackgroundTintList` |
| Drawable 层 | 3 | `Resources.getDrawable(int)`、`Resources.getDrawable(int,Theme)`、`View.setBackground(Drawable)` |
| Bitmap 层 | 6 | `Canvas.drawBitmap` 的 6 个重载（`Bitmap,Rect,Rect,Paint` / `Bitmap,float,float,Paint` / `Bitmap,Matrix,Paint` / `Bitmap,RectF,RectF,Paint` / `Bitmap,Rect,RectF,Paint` / `Bitmap,RectF,Rect,Paint`） |
| 位图专项 | 2 | `BitmapDrawable.draw(Canvas)`、`NinePatchDrawable.draw(Canvas)`（**顶栏 9-patch 就是后者**） |
| 硬件加速专项 | 4 | 隐藏类 `android.graphics.RecordingCanvas` 的 4 个 `drawBitmap` 重载（`rect` / `rectf` / `matrix` / `xy`） |

其中 `View.setBackground` 必须继续 `proceed()`（只替换背景色，不替换 drawable 本身），
否则会出现黑屏。

> **`RecordingCanvas` 为什么值得单独 hook？**
> 硬件加速渲染时，系统用 `RecordingCanvas` 记录绘制指令，它的 `drawBitmap`
> 会**直接把指令写进 DisplayList**，**不会回调 `Canvas.drawBitmap`** ——
> 所以常规的 Canvas hook 看不到任何位图绘制（census 里 `drawbmp` 只有十几条，
> 而顶栏 9-patch 的颜色一次都没出现）。模块用反射拿到这个隐藏类并挂同样的滤镜逻辑，
> 访问不到就安静跳过（logcat 会打 `RecordingCanvas unavailable:`）。
> `Drawable.draw(Canvas)` 本身是抽象方法，hook 抽象方法拦不到子类实现，
> 所以直接 hook `BitmapDrawable` / `NinePatchDrawable` 两个具体子类。

> 这 36 个 hook 覆盖的是 **Android 资源 / 绘制 API** 这条链路。
> **QQ 自有资源树（`r/`）** 里的颜色与图片**根本不走这条链路**，由 §3.10 单独处理；
> **QQ 的 v2 主题引擎**（`com.tencent.theme.v2.loader.b` / `attr.b`）是另一条链路，
> 由 §3.10.1 单独处理；
> **聊天气泡**走的是 **QUI token** 机制，由 `core/MqQuiHook.kt` 处理，见 §3.8；
> **会话列表行底色**另有一层，见 §3.11。

**踩过的坑（写在这里以免重蹈）**：

- **hook 回调的返回值类型必须与被 hook 方法的返回类型一致。**
  不一致会直接抛 `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`。
  例如 `View.setBackground(Drawable)` 返回 `void`，回调里就不能 `return` 一个值。
- **`View.setBackground` 回调漏掉 `call.proceed()` 会让整块界面变成纯黑**——
  背景没被设置，容器就是空的。

### 3.3 换肤管线：三级命中

`core/MqSkin.kt` 的 `resolve(id, original, resources)` 是唯一的翻译入口，
按精确度从高到低依次尝试：

```
① 资源 ID 命中    m.hasId(id) && m.valueMatches(id, original)
                 → 取 idRoles[id] 里的角色 → colorFor(role, original)
② 颜色原值命中    m.roleOfValue(original)
                 → 取 value_roles[original] 里的角色 → colorFor(role, original)
③ 运行时色调归类   仅「完整」强度下启用
                 → MqTone.roleOf(original, isDark()) → colorFor(...)
```

几个关键设计：

- **`valueFallbackAllowed(id)`** —— 只有 `id == 0`，或者资源属于 QQ 自己的包且类型是 `color` 时，
  才允许按「颜色值」兜底匹配。这样做是为了避免两个坑：
  一是避免读到 `android.R.color.system_accent*_500` 形成"取系统色→替换成系统色"的反馈环；
  二是避免动到第三方 SDK 自带的配色。
- **保留原 alpha** —— 替换时只换 RGB，alpha 原样保留：

  ```
  (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
  ```

  这条规则不是可有可无的：QQ 的品牌色本身是**半透明**的（搜索框用的就是 `#330099FF`），
  如果换色时把 alpha 一起换成不透明的主色，搜索框会变成一块深色重色块。
  同样地，会话列表层（`core/MqChatsListBgHook.kt`）也遵守同一条规则。
- **模块自身资源保护** —— `ownResources` 记录模块自己的 `Resources` 实例（`markOwn` / `isOwn`），
  模块设置页画自己的界面时不会被自己的换肤逻辑改掉；另有 `moduleUi` 线程局部标记做二次保护。
- **高频缓存** —— `cachedFrom` / `cachedTo` / `cachedId` 三元组缓存最近一次翻译，
  避免在每帧数千次的取色路径上重复查表。

### 3.4 映射表：为什么按「颜色值」查表

映射表是 `app/src/main/assets/qq_skin_map.json`，由 `tools/build_skin_map.py` 对
QQ 9.3.85 的 APK 做**离线** `aapt2 dump resources` 分析生成（详见 `docs/qq_skin_map.md`）。

表里有三张索引：

| 索引 | 结构 | 用途 |
| --- | --- | --- |
| `id_roles` | 资源 ID → `{role, name, value, night}` | 精确通道，但 QQ 每次升级都会重新混淆资源 ID，**只在版本完全对应时可靠** |
| `id_values` / `id_names` | 资源 ID → 原始值 / 资源名 | 用于 `valueMatches()` 校验，避免资源 ID 撞号导致误换 |
| `value_roles` | 颜色原值（无符号十进制 ARGB） → `{role, hits, samples}` | **跨版本主通道**，只要 QQ 没改这个颜色的具体色值就仍然有效 |

统计（`docs/qq_skin_map.md` §0）：收集到 1890 个不同 ARGB 值，224 个（11.9%）判定出角色，
收录 3182 个资源 ID。

### 3.5 色板生成

`core/MqPalette.kt` 基于 `com.materialkolor:material-color-utilities-android:6.0.0`：

- 种子色 → 6 种 `Scheme`（`SchemeTonalSpot` / `SchemeVibrant` / `SchemeExpressive` /
  `SchemeContent` / `SchemeFruitSalad` / `SchemeNeutral`）→ 38 个 MD3 角色色。
- 规格版本固定为 `SPEC_2021`：产出社区通行的 MD3 基线色阶，且 `Content` / `FruitSalad`
  只在 `SPEC_2021` 下可用；`SPEC_2025` 的对比度感知色阶反而不利于「按原值查表」。
- 在 38 个标准角色之外额外派生了一批语义角色，例如：
  `text_primary` / `text_secondary` / `text_disabled` / `avatar_placeholder` / `divider` /
  `chat_bubble_self` / `chat_bubble_other` / `chat_bubble_self_text` / `chat_bubble_other_text` /
  `tab_indicator` / `ripple` / `selected` / `pressed`。
- 系统取色：`MqPalette.systemSeed(context, dark)` 在 Android 12+ 读
  `android.R.color.system_accent1_500`（浅色）/ `system_accent3_500`（深色），取不到返回 `null`。

`core/MqTone.kt` 是第三级兜底：把**写死在 QQ 代码里、根本不在资源表里**的中性色
（如主界面顶栏底色 `#EFF4FE`、搜索框占位文字 `#A9AAAF`）按 HSL 明度映射到 MD3 角色。
饱和度高于 `0.12` 的彩色不参与（避免把品牌色也按明度归类），并且保留原 alpha。

### 3.6 配置如何跨进程传到 QQ

QQ 进程读不到模块 App 的 data 分区，所以配置必须由模块 App 主动推送。
工程里做了三条互为兜底的通道（`core/MqRemoteSettings.kt` ↔ `core/MqSettingsClient.kt`）：

| 通道 | 方向 | 可靠性 |
| --- | --- | --- |
| 框架远端配置 `RemotePreferences`（group = `qqmoremd_settings`） | 模块 App → 框架托管 → QQ | **最可靠**：不依赖模块 App 进程存活 |
| 显式广播 `io.github.haperwu.qqmoremd.action.CONFIG_CHANGED` | 模块 App → QQ | 立即到达（限定包名，不唤醒其它应用） |
| 只读 `ContentProvider` `content://io.github.haperwu.qqmoremd.settings/__all__` | QQ → 模块 App | 模块 App 进程存活时可用；QQ 侧每 5 秒轮询 + `ContentObserver` |

三条通道都拿不到时，使用内置默认值（与设置界面里的默认值完全一致，见 `core/MqConfig.kt` 的 `DEFAULTS`）。

**还有一条反方向的通道**：QQ 里改的配色要回写到模块 App，走的是显式广播
`io.github.haperwu.qqmoremd.action.PUSH_SETTINGS` → 模块 App 的
`core/MqSettingsReceiver.kt`。为什么只能走广播，见 §3.14。

**链路上两个必须知道的坑**（都踩过，代码里改不掉，只能绕）：

| # | 坑 | 现象 | 结论 |
| --- | --- | --- | --- |
| ① | **宿主侧的 `getRemotePreferences()` 是只读的** | QQ 进程里往框架托管的远端偏好写值会抛 `java.lang.UnsupportedOperationException: Read only implementation` | 宿主 → 模块 App **只能**走显式广播 `ACTION_SETTINGS_PUSH` |
| ② | **QQ 的 manifest 没有 `<queries>` 声明** | QQ 进程解析模块 App 的 ContentProvider 会抛 `java.lang.IllegalArgumentException: Unknown authority` | 宿主 → 模块 App **不能**走 ContentProvider |

配置存储：模块 App 侧 SharedPreferences 名为 `qqmoremd_settings`；
设置页界面风格另存一份独立的 `qqmoremd_ui`（键 `mq_ui_theme`），见 `ui/UiThemeState.kt`。

> ⚠️ **模块 App 处于 stopped 状态时收不到 manifest 广播。**
> `am force-stop` 之后，或刚被 `adb install -r` 重装（系统把新装的包标记为 stopped），
> 系统不再投送它的 manifest receiver —— 面板里的改动就回写不进来。
> **手动打开一次模块 App**（进一次设置界面）即可恢复。


### 3.7 系统栏

`core/MqSystemBarHook.kt` hook 了 `Activity.onResume` 和 `Activity.onPostResume`。

**只改颜色与图标明暗，不动布局** —— 强行 `setDecorFitsSystemWindows(false)` 会让 QQ 自绘的顶部栏
钻到状态栏下面，而 QQ 9.x 的顶栏是自己算 padding 的，模块没法补偿，容易出现「标题被状态栏盖住」。

由于 QQ 自己会重置窗口属性，模块在 `decorView` 上挂了一个 `addOnLayoutChangeListener` 反复兜底。
Android 10+ 还会额外设 `isNavigationBarContrastEnforced = false`，去掉导航栏默认的对比度底色。

### 3.8 QUI token 覆盖（聊天气泡）

QQ 9.x 有一套自己的设计 token 表 `assets/qui_token_config.json`，
由 `com.tencent.mobileqq.vas.theme.api.QUIUtil`（QQ 9.3.85 `classes3.dex`，dexdump 实测）
负责维护。`core/MqQuiHook.kt` hook 了它**四个**方法：

| 方法 | 签名（QQ 9.3.85） | 作用 |
| --- | --- | --- |
| `getCurrentTokenMap()` | `public static Map` → `()Ljava/util/Map;` | 返回「默认主题表 + 当前主题 tint 表」合并后的 token 表 |
| `overrideTokenMap(Map, Map)` | `private static void` → `(Ljava/util/Map;Ljava/util/Map;)V` | 把 tint 表里**已存在于 base** 的 key 覆盖回 base（原地合并）。注意是 **private static** |
| `getDefaultThemeTokenMap()` | `public static Map` | 返回默认主题 token 表（`QUIUtil` 内部会**静态缓存**它） |
| `filterQUIPrefix(Map)` | `public static Map` | 裁掉 key 的 `qui_common_` / `qui_button_` 前缀 |

hook id 规则是 `mq.qui.<方法名>`，与 `mq.skin.*` 同一风格：
`mq.qui.getCurrentTokenMap` / `mq.qui.overrideTokenMap` /
`mq.qui.getDefaultThemeTokenMap` / `mq.qui.filterQUIPrefix`。

在它们返回之后，模块把命中映射表的 token 颜色换成当前色板里对应角色的颜色：

- **token → 角色映射**：`app/src/main/assets/qq_token_roles.json`（**194 条**），
  由 `tools/build_token_roles.py` 生成 —— 基线取 `qq_skin_map.json` 的 `id_roles`
  （同名的 `color/qui_common_xxx` 资源与 QUI token 一一对应，去掉 `color/` 前缀即 token 名），
  再叠加人工映射表。
- **前缀归一化**与 QQ 自己的 `QUIUtil.filterQUIPrefix` **完全一致**：
  key 含 `qui_common_` → 去掉**全部** `qui_common_`；否则含 `qui_button_` → 去掉全部 `qui_`；
  最后去掉 `.xml`。所以运行期 token key 是**短名**
  （`brand_standard` / `bg_bottom_standard` / `button_text_primary_default`），
  映射表存的也是短名，**键名完全对齐**。
- **只改 value，不新增 / 不删除 key** —— QQ 按 key 取值，多余 key 可能引发异常。
- **保留原 alpha**：原值是 `#RRGGBB` 就仍输出 6 位，`#AARRGGBB` 就仍输出 8 位。
- **多状态值逐段替换**：逗号分隔的多值字符串（`#AARRGGBB,#AARRGGBB`）**会被逐段替换**，
  每段各自保留自己的 alpha（不是整条跳过）。
- **纯 alpha 遮罩不映射**：`bg_mask_safearea_00` / `_25` / `_35` 三项故意保持原样
  （它们是遮罩层，换色反而会破坏安全区）。
- 任何异常都被吞掉并返回原 map，绝不让 QQ 崩溃。

日志里可以看到它的状态：

```
qui token roles loaded: 194 entries
qui hook installed: entries=194 tokenMap=true override=true default=true filter=true
qui token map patched: 160/181 keys
```

> **需要重启 QQ。** token 表是 `QUIUtil` 里的**静态缓存**（`defaultThemeTokenMap`），
> 进程启动时读一次并被模块**原地改写**；运行中改配色**不会**重刷 token 表，
> 必须重启 QQ 进程才生效 —— 这与其他「换配色类设置」的行为一致。

> 该 hook 只受**模块总开关**（`mq_enabled`）与「换肤强度 = 关闭」约束，
> **不区分「基础」与「完整」两档** —— 见 §7.2 的限制说明。
> 模块**没有为它新增任何设置项**（不新增 `MqConfig.KEY_*`），开关复用现有的「模块总开关 / 换肤」。

#### ⚠️ 它到底能换哪些界面？（真机哨兵实测）

**只有聊天气泡真正由 token 表驱动。** 用「洋红哨兵」实测 ——
`setprop qqmoremd.flag.qui_sentinel 1`，把所有命中映射表的 token 强制改成洋红 `#FF00FF`，
看各页面有多少像素变洋红：

| 页面 | 变洋红的像素占比 | 结论 |
| --- | --- | --- |
| **聊天页** | **15.86%** | ✅ 气泡底色、气泡内引用块、气泡文字**确实**由 token 表驱动 |
| 消息列表页 | **0.0000%** | ❌ 不读 token 表 |
| 频道页 | **0.0000%** | ❌ 不读 token 表 |

也就是说：**顶栏、底部标签栏、会话列表、搜索框都不读 token 表**，
token 覆盖对它们**无效**。顶栏背景是 9-patch 图片 `r/k/qui_bg_nav_primary.9.png`（见 §3.9），
这些区域要走 **QQ 自有资源树**（`SkinEngine`）那条路径，见 §3.10。

> ⚠️ **别把"能换色"和"由 token 表驱动"混为一谈。**
> 现在底栏、搜索框、顶栏**确实都能换色了**，但它们的颜色**不是** token 表给的，
> 而是 §3.10 的 `SkinEngine` 层从 QQ 自有资源树里接管过来的。
> 哨兵实测里它们 0.0000% 变洋红，正好证明"换色成功"与"读 token 表"是两件事。

映射覆盖度有两组数字，别混：

| 数字 | 含义 |
| --- | --- |
| **194** | 模块映射表 `assets/qq_token_roles.json` 里的 **token → 角色** 条目数（`qui token roles loaded: 194 entries`） |
| **181 / 160** | 运行期 QQ token 表（mode 1001）里的 **key** 总数，以及其中被模块改写成功的个数（`qui token map patched: 160/181 keys`） |

未覆盖的 token 里，`bg_mask_safearea_00` / `_25` / `_35` 三个是**故意不映射**的（纯 alpha 遮罩层）。

> **气泡换色的 A/B 数据**（真机，红色种子 `#B3261E`）：
> 对方气泡底色 `#F7E4E1`（`chat_bubble_other`）从 **5.37% 涨到 48.00%**，
> 同时新增 `#FFDAD5`（`chat_bubble_self`，自己的气泡）占 **1.43%** ——
> 说明 token 覆盖确实把气泡换成了当前色板的 `chat_bubble_other` / `chat_bubble_self`。
> （`chat_bubble_other` 与模块悬浮面板底色同属 `surface_container_high` 一档，
> 因此这个色值里也包含面板自身的面积。）

### 3.9 顶栏为什么难换：QQ 用的是 9-patch 图片，不是颜色资源

这是整个模块最难啃的一块，结论值得单独写一节：

**QQ 的顶栏背景不是颜色资源，而是一张 9-patch 图片** ——
`r/k/qui_bg_nav_primary.9.png`（100×12，首像素 `#EFF4FE`，
与真机顶栏像素完全一致）。aapt2 dump 里那个 `color/qui_common_bg_nav_primary`
只是**配套的 token 色**，并不是顶栏真正使用的东西。

更麻烦的是**资源加载器也是 QQ 自己的**：

- QQ 用自己的加载器读 APK 里的 `r/` 树（**39253 个**编译后的 token drawable），
  **完全不经过 `android.content.res.Resources.getDrawable`**；
- `View.setBackground(Drawable)` 也不是它的入口。

> **真机旁证**：我们 hook 的 `Resources.getDrawable` 在真机上**一次都没有被调用过**
> —— 不是「调了但没命中」，而是**根本没进这条链路**。
> 这直接解释了为什么 §3.2 里那批常规取色 hook 覆盖不到顶栏。

会话列表的**白底**也来自 QQ 自有的 `r/` 资源树：颜色资源
`color/qui_common_fill_light_primary`（resId `0x7f0612f8`，值 `#FFFFFFFF`），
被 QQ 装配成行背景的 `default` 态 —— 详见 §3.11。

所以前面 §3.2 里那些**常规取色 hook 一个都碰不到顶栏**。
底栏同理：走的是 `r/…/qui_tab_bottom_nav_bg.xml` 与皮肤图
`skin_bottom_bar_background_theme_version2.png`。

顺带一提：§3.8 的 **QUI token 表也管不到顶栏** —— 哨兵实测里顶栏 0.0000% 变洋红，
说明顶栏压根不读那张表。这两件事是同一个问题的两面：
**顶栏既不是颜色资源，也不是 token 驱动的，它是图片。**

`core/MqSkinHook.kt` 里仍然保留了三层针对位图的兜底（按资源名 / 按位图像素 / 直接 hook Drawable 的 draw），
但**它们是"扫射式"的**（只认已知的几个文件名与一个已知色值 `#EFF4FE`）：

| 层 | 手段 | 覆盖 |
| --- | --- | --- |
| 按资源名 | `applySkinImageTint(id, dr, res)`：取资源名最后一段，查 `SKIN_IMAGE_ROLES` 表，命中就整体套 `PorterDuff.Mode.SRC_ATOP` 滤镜 | `qui_bg_nav_primary`、`qui_bg_nav_secondary`、`qui_tab_bottom_nav_bg`、`qui_common_bg_primary_bg`、`qui_common_bg_chat_bg`、`qui_common_bg_bottom_standard_bg`、`qui_common_bg_bottom_brand_bg`、`qui_common_bg_nav_bottom_aio_bg` |
| 按像素 · 画之前 | `tintForBitmap(bitmap)`：取位图**中心像素**，在 `SKIN_PIXEL_ROLES` 表里反查角色，命中就刷成对应角色色；配合 `Canvas.drawBitmap` 的 6 个重载 hook，在**真正画 bitmap 的那一刻**套滤镜 | 当前只认 `#EFF4FE`（顶栏 `qui_bg_nav_primary`） |
| 按像素 · 画的时候 | 直接 hook 具体 Drawable 子类的 `draw(Canvas)` —— `NinePatchDrawable.draw`（**顶栏 9-patch 就是它**）与 `BitmapDrawable.draw`：在位图里采样**角点 + 多个内部点**，任一点命中 `SKIN_PIXEL_ROLES` 就给整个 Drawable 套滤镜 | 同上，只认 `#EFF4FE` |

另外还有专门为**硬件加速**准备的一层：`android.graphics.RecordingCanvas` 的 4 个
`drawBitmap` 重载（`rect` / `rectf` / `matrix` / `xy`，见 §3.2）——
加速渲染时位图指令写进 DisplayList，**不会回调 `Canvas.drawBitmap`**，
不单独 hook 这一层就完全看不到位图绘制。

**现在的结论：这层"扫射式"兜底已经不够用了，真正解决问题的是 §3.10 的 `SkinEngine` 层。**
顶栏已在真机上**成功换色**（见 §3.10 与 §6.4）。

### 3.10 QQ 自有资源树（`r/`）：在 `SkinEngine` 与 v2 主题引擎这两层接管 —— 顶栏已换色成功

**为什么必须在这一层接管**

QQ 9.3.85 把主题资源编译进 APK 里的 `r/` 树（**39253 个**编译后的 token drawable），
用自己的加载器解析（`com.tencent.theme.SkinEngine` 及其 v2 子系统），
**完全绕开 `android.content.res.Resources`**。
所以 §3.2 那 36 个常规 hook 对 `r/` 里的东西**完全无效**。

**模块的做法**（`core/MqResHook.kt`，435 行，10 个 hook = SkinEngine 层 4 个 + v2 主题引擎层 6 个）：

SkinEngine 层（4 个）：

| hook id | 目标 | 做法 |
| --- | --- | --- |
| `mq.res.skin.getColor` | `com.tencent.theme.SkinEngine.getColor(int) : int` | 先算出模块侧的新色，非 0 就替换返回；算不出就 `proceed()` 返回原值 |
| `mq.res.skin.loadColorStateList` | `com.tencent.theme.SkinEngine.loadColorStateList(int)` | **先 `proceed()` 拿到原对象，再就地改色**。返回类型是 QQ 自己的 `SkinnableColorStateList`，换成普通 `ColorStateList` 会强转失败，所以用 `MqColorStateList.mapInPlace()` 改内部颜色数组，最后**仍然返回原对象** |
| `mq.res.skin.loadDrawable` | `com.tencent.theme.SkinEngine.loadDrawable(int)` | `proceed()` 拿到 Drawable 后，如果它是 9-patch，按文件名套 `SRC_IN` 滤镜 |
| `mq.res.tint` | `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint(Paint, String, String) : boolean` | QQ 给图片染色时在这里拦，按 token 取色并 `paint.colorFilter = PorterDuffColorFilter(color, SRC_IN)`，返回 `true` 表示已染色 |

v2 主题引擎层（6 个）：

| hook id | 目标 | 做法 |
| --- | --- | --- |
| `mq.res.v2.getColor` | `com.tencent.theme.v2.loader.b.d(Context, int) : int` | v2 主题门面取色；算出新色就返回新色，算不出返回原值 |
| `mq.res.v2.getCsl` | `com.tencent.theme.v2.loader.b.e(Context, int) : ColorStateList` | v2 主题门面取 ColorStateList；同样**就地改色**后返回原对象 |
| `mq.res.v2.getDrawable` | `com.tencent.theme.v2.loader.b.f(Context, int) : Drawable` | v2 主题门面取 Drawable；命中已知资源名时套滤镜 |
| `mq.res.v2.attrColor` | `com.tencent.theme.v2.attr.b.c() : int` | v2 **布局属性**取色（`BackgroundAttr` / `SrcAttr` / `TextColorAttr` 的公共基类） |
| `mq.res.v2.attrCsl` | `com.tencent.theme.v2.attr.b.d() : ColorStateList` | v2 布局属性取 ColorStateList |
| `mq.res.v2.attrDrawable` | `com.tencent.theme.v2.attr.b.e() : Drawable` | v2 布局属性取 Drawable |

> **v2 层的返回值类型必须严格匹配**：`int` / `ColorStateList` / `Drawable` 三种返回类型
> **都不能返回 `null`**，否则 hook 回调会抛
> `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`。
> v2 主题链路的分析过程见 [`docs/skin_loader.md`](docs/skin_loader.md) §2.4 / §2.5。

**取色口径**

- 只处理**资源名以 `qui_` 开头**的颜色资源（QQ 自己的 token 资源）；
- 用 `resources.getResourceEntryName(id)` 反查真实资源名 → 去掉 `color/` 前缀 →
  走 `MqQuiHook.roleForToken(token)` 换算成 MD3 角色 → `MqSkin.previewColor(role)` 取色；
  **不写死资源 ID**，因为 QQ 每次升级都会重新混淆 ID；
- 9-patch 用 `Drawable.constantState` 反射取 `mFileName`（沿 superclass 最多 6 层）来识别，
  命中 `qui_bg_nav_primary.9.png` / `qui_bg_nav_secondary.9.png` / `qui_common_bg_nav_aio_bg.9.png`
  三个已知文件时套滤镜，日志打 `nine patch tinted: <file> -> <token>`；
- 色板变化时 `MqResHook.invalidate()` 清自己的缓存。

**实测成果**

顶栏**已经换色成功**：消息页顶栏像素从 `#EFF4FE`（占 9.49%）变成 `#FFF8F5`（占 9.50%），
也就是当前色板的 `surface`。

> 这一层的分析过程见 [`docs/skin_loader.md`](docs/skin_loader.md)（QQ 自有资源树 `r/` 的加载链与 hook 点）。

### 3.10.1 主题属性层：`Resources.Theme.resolveAttribute` —— 深色模式文字色的来源

**为什么需要这一层**

`android:textColorPrimary` / `android:colorAccent` 这类**主题属性**不走 `getColor`，
它们由 `android.content.res.Resources$Theme.resolveAttribute(int, TypedValue, boolean)`
解析出来。QQ 大量控件的文字色就是从这个方法拿到的，
**只拦 `Resources.getColor` 完全拦不到它们**。

结果就是：浅色模式下换色正常，**深色模式下文字仍然是浅色版的深色**（深底深字，看不清）。

**模块的做法**（`core/MqSkinHook.kt`）：

| hook id | 目标 | 做法 |
| --- | --- | --- |
| `mq.skin.theme.resolveAttribute` | `android.content.res.Resources$Theme.resolveAttribute(int, TypedValue, boolean)` | 先 `proceed()` 让框架把属性解析进 `TypedValue`，再在属性类型落在 `TYPE_FIRST_COLOR_INT`..`TYPE_LAST_COLOR_INT` 区间时，用 `remapByValue` 把 `tv.data` 换成色板色 |

它归在 §3.2 的「资源层」组里（`no_res` kill switch 一组，8 个 hook），
和 `Resources.getValue` 是同一个「总漏斗」家族 —— `getValue` 负责资源 ID，
`resolveAttribute` 负责主题属性。

**实测效果**：深色模式下 QQ 的顶栏标题、列表标题、设置项文字全部由浅色版的深色
变为色板的 `on_surface`，见 §6.4 的深色模式截图。

### 3.10.2 深色模式（配色模式 = 深色）

`mq_color_mode` 三档：**跟随系统（0）/ 浅色（1）/ 深色（2）**。

- `MqSkin.isDark()` 按 `mq_color_mode` 决定当前是不是深色；
  「跟随系统」时读 `UiModeManager` 的 `UI_MODE_NIGHT_YES`。
- 深色下 `MqPalette` 用同一颗种子色生成 **dark 版 Scheme**，
  38 个 MD3 角色整体反相，`surface` 变成深色、`on_surface` 变成浅色。
- 深色下 `MqSkin.forceTextColor` 不生效（那是浅色模式专用的「压深过浅文字」补偿）。

**实测色值**（深色模式实测截图的像素直方图）：

| 位置 | 实测色值 | 截图中的像素占比 | 说明 |
| --- | --- | --- | --- |
| 界面背景 | `#0E1513` | 69.42%（`qq_dark04.png`）/ 78.92%（`qq_dark06.png`）/ 79.12%（`qq_v2hook02.png`） | 由色板推导（`surface` 家族的深色档），**不是代码里的硬编码常量** |
| 界面文字 | `#FAF8FF` | 9.52%（`qq_dark04.png`） | 由色板推导（`on_surface` 家族的深色档） |

> 这两个值是 **material-color-utilities 由种子色推导出来的实测色值**，
> 换种子色 / 换调色板风格后数值会随之变化，**不是写死在代码里的常量**。
> 全工程源码里搜索 `0E1513` / `FAF8FF` **零命中**，可确认它们只来自色板计算。

截图：[`docs/screenshots/qq_dark04.png`](docs/screenshots/qq_dark04.png)、
[`docs/screenshots/qq_dark06.png`](docs/screenshots/qq_dark06.png)、
[`docs/screenshots/qq_v2hook02.png`](docs/screenshots/qq_v2hook02.png)。

### 3.11 会话列表行底色：`ChatsColorCache` 是所有颜色的唯一出口

会话列表那一大片**白底**（约占屏幕 36%）曾经是最后一块没换掉的区域，
**现已解决并通过真机验证**（见本节末尾）。分析结论见 [`docs/list_background.md`](docs/list_background.md)：

```
ChatRecentContactItemLayout.m(Context)          // 只搭 UI，不设背景
  └─ com.tencent.qqnt.chats.core.itempart.background.b.a(itemdata.j, View)   // 仅最近联系人行生效
       ├─ item.E() ? ChatsColorCache.c(ctx) : ChatsColorCache.b(ctx)
       │     └─ com.tencent.qqnt.util.c.b(i(ctx), j(ctx))
       │          └─ new StateListDrawable()
       │               ├─ pressed → new ColorDrawable(按下色)
       │               └─ default → new ColorDrawable(普通色)   ← 白底在这
       └─ view.setBackground(drawable)

i(ctx) = m(ctx, 0x7f0612f8)
       = Resources.getColorStateList(0x7f0612f8, null).getDefaultColor()   // = 0xFFFFFFFF
0x7f0612f8 = color/qui_common_fill_light_primary  →  QUI token 短名 "fill_light_primary"
```

**白底的根因是 QUI token `fill_light_primary`**：资源 `color/qui_common_fill_light_primary`
（resId `0x7f0612f8`）的值就是 `#FFFFFFFF`，它被 QQ 装配成行背景的 `default` 态。

**之前为什么没换掉**：①白底走 `new ColorDrawable(int)` **构造函数**，不经过任何 `setColor`；
②取色点 `ChatsColorCache.m(Context,int)` 内部走 `Resources.getColorStateList(int, Theme)`
的 **2 参**重载，而 `r/` 树由 `SkinEngine` 解析；
③承载者是 `StateListDrawable` 而不是 `ColorDrawable`。

**模块的做法**（`core/MqChatsListBgHook.kt`，446 行，2 个 hook）：

| hook id | 目标 | 说明 |
| --- | --- | --- |
| `mq.chats.bg.color` | `com.tencent.qqnt.chats.utils.ChatsColorCache.m(Context, int) : int` | **主闸**：会话列表所有颜色（行底色 / 按下色 / 置顶色 / 标题色 / 摘要色）的唯一出口。返回类型是原始 `int`，handler **必须返回 `Int`**，返回 `null` 会在拆箱时 NPE |
| `mq.chats.bg.row` | `com.tencent.qqnt.chats.core.itempart.background.b.a(itemdata.j, View) : void` | **旁路**：chats 包内唯一的 `View.setBackground` 调用点。先 `proceed()` 让 QQ 按原逻辑设背景，再记下行 View 并兜底换色。返回类型 `void`，**必须返回 `null`** |

#### 角色解析优先级

`mapChatsColor` 按下面的顺序找角色，命中即停：

| 优先级 | 来源 | 说明 |
| --- | --- | --- |
| ① | 本地覆盖表 `ROLE_OVERRIDES` | 人工指定的行底色映射（见下表） |
| ② | 映射表 `id_roles`（`assets/qq_skin_map.json`） | 按**同一个 QQ 版本**生成，语义最贴近 QQ 原本的配色意图 |
| ③ | QUI token 表 `assets/qq_token_roles.json` | 按命名约定推断，映射表没收录时的兜底 |

三处都空才回落 `MqSkin.resolve(id, original, resources)`（§3.3 的三级命中）。

> **为什么资源名也优先查映射表？**
> QQ 用的是自有 `r/` 资源树，`Resources.getResourceEntryName()` 在宿主进程里
> **未必给得出 `color/xxx` 这种标准形式**。所以模块先查映射表里记录的
> `idNames`（资源名）与 `idRoles`（角色），拿不到才退回 framework 的
> `getResourceEntryName()`。

角色覆盖表（`ROLE_OVERRIDES`，键是去掉 `qui_common_` 前缀后的短名）：

| token 短名 | MD3 角色 | 原因 |
| --- | --- | --- |
| `fill_light_primary` | `surface` | 行底色用最亮的一档（接近白但带色调），保证行与页面底色分得开 |
| `fill_light_primary_pressed` | `surface_variant` | 按下态压深一档，让按下反馈可见 |

最终效果：**行底色 = `surface`（`#FFF8F5`）**，按下态 = `surface_variant`，
页面底色 = `surface_container_low`（`#FFF1E8`）—— 层次分明，不糊成一片。

换色同样**保留原色 alpha**，只换 RGB：

```
(color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
```

换色板后要清 QQ 的颜色缓存，否则它会一直用旧色：优先调官方入口 `p()V`
（日志 `mq.chats.bg: ChatsColorCache cache cleared via p()`），
找不到就退回反射把 static 的 `Integer` / `ColorStateList` 字段置 `null`；
然后 `post` 一次 `RecyclerView.notifyDataSetChanged()` 让列表重绑（日志 `mq.chats.bg: chat list rebound`）。

真机日志：

```
hook ok: mq.chats.bg.color
hook ok: mq.chats.bg.row
mq.chats.bg: ChatsColorCache cache cleared via p()
mq.chats.bg installed: color=true row=true
```

> **这一层已在真机上验证通过**：会话列表的**纯白底像素占比从 35.93% 降到 0.99%**
> （截图 [`docs/screenshots/qq_chats_hook01.png`](docs/screenshots/qq_chats_hook01.png)、
> [`docs/screenshots/qq_final01.png`](docs/screenshots/qq_final01.png)），
> 详见 §6.4。

### 3.12 圆角统一（`mq_corner_radius`）

`core/MqSkinHook.kt` 的 `applyCornerRadius(id, dr, res)` 会对**所有经过取色 hook 的 Drawable** 生效
（在 `remapDrawable()` 的入口处调用，所以 `getDrawable` / `setBackground` 拿到的背景都会走一遍）：

- 读 `mq_corner_radius`（单位 dp），`≤ 0` 直接跳过；
- **GradientDrawable**：要求 `shape == RECTANGLE` 且当前 `cornerRadius > 0` 且 **小于目标值**，
  才 `setCornerRadius(目标 dp × density 换算出的 px)`；
- **LayerDrawable**：逐层递归处理；
- 规则**不再依赖资源名**（早期版本靠名字里带 `bubble` / `card` 才动手，现已废弃）。

实测命中 15 处，但**视觉变化很小**：QQ 的聊天气泡背景是 **shape drawable**
（`<corners android:radius="8px"/>` 直接写在 XML 里，见 §7.2），
圆角根本不在 `GradientDrawable` 上，改不动；
能改到的主要是卡片、胶囊按钮一类圆角矩形背景。

### 3.13 强制深色文字（`mq_force_dark_text`）

`core/MqSkin.kt` 的 `forceTextColor(original)`：

1. 模块总开关打开、且 `mq_force_dark_text` 为真；
2. **当前是浅色模式**（`!isDark()`）；
3. 原色 **RGB ≥ `0xF0F0F0`**（足够浅）且**完全不透明**（alpha == `0xFF`）；

满足以上条件，就把文字色换成当前色板的 **`on_surface`**。
调用点在 `core/MqSkinHook.kt` 的 ⑪ `TextView.setTextColor`：
**先试** `forceTextColor()`，试不到再走原来的按值换色逻辑。

### 3.14 QQ 内悬浮控制面板（`mq_overlay_enabled`）

`core/MqOverlay.kt` + `ui/overlay/MqOverlayPanel.kt` 提供一个**跑在 QQ 进程里**的
Material You 悬浮控制面板：

- hook `Activity.onPostResume`（id `mq.overlay.activity.onPostResume`），
  在原方法之后检查 `mq_overlay_enabled`，开启就挂一个 `ComposeView` 到宿主
  Activity 的 `decorView` **右下角**（`bottomMargin = 96dp` 让开底部标签栏，
  `rightMargin = 12dp`）；
- 收起时是个胶囊：**一个用当前主色画的圆点 + 「qqmoremd」+ 可点的「配色 / 收起」**；
  展开后是四组控件：**配色模式**（跟随系统 / 浅色 / 深色）、**调色板风格**（6 种）、
  **种子色**（6 个预设色圆点）、**换肤开关**；
- 宿主 Activity **不是** `LifecycleOwner` 时，模块**自己造一套 owner**：
  `HostOwner` 同时实现 `LifecycleOwner` / `ViewModelStoreOwner` / `SavedStateRegistryOwner`，
  再用**反射**把它挂到 `decorView` 的 ViewTree 上
  （`ViewTreeLifecycleOwner.set` / `ViewTreeViewModelStoreOwner.set` /
  `ViewTreeSavedStateRegistryOwner.set` 在不同库里可能是顶层函数也可能是静态方法，
  编译期看不见 `-android` 变体，只能反射调用）——
  因为 Compose 的 `WindowRecomposer` 强制要求 `decorView` 上挂着 `ViewTreeLifecycleOwner`，
  否则会抛 `IllegalStateException: ViewTreeLifecycleOwner not found` 直接把 QQ 搞崩；
  挂载失败会打 `overlay owner attach failed, skip overlay` 并放弃挂面板；
  **自造 owner 有两步顺序上的硬要求**：
  一是 `SavedStateRegistry` 要先 `performAttach()` 再 `performRestore(null)`，
  否则恢复状态时拿不到容器；
  二是 `Lifecycle` 必须**先推到 `CREATED` 再推到 `RESUMED`**，
  顺序反了会抛
  `You can 'consumeRestoredStateForKey' only after ... 'CREATED' state`；
- 面板复用的是 QQ 进程里已经算好的色板（`MqSkin.roles()` + `MqSkin.isDark()`），
  所以"面板长什么样"和"QQ 被换成什么颜色"永远是同一套颜色；
- **改完立刻生效**：`MqSkin.setLocalOverride(seed, style, dark)` 重建当前进程的色板，
  QQ 界面当场变色（logcat：`palette rebuilt: seed=#FF0B57D0 style=… dark=…`）；
- **持久化走显式广播**：宿主进程把新值用 action
  `io.github.haperwu.qqmoremd.action.PUSH_SETTINGS` 发回模块 App，
  模块 App 的 `core/MqSettingsReceiver.kt`（manifest receiver，`exported=true`、
  `directBootAware=true`）收到后写入本地 SharedPreferences，再发布到所有通道。

#### 实时换肤：改完当场生效，不用重启 QQ

在 QQ 内右下角的 qqmoremd 胶囊里改种子色，QQ 界面**当场**变色 ——
不需要杀进程、不需要重启 QQ。截图：
[`docs/screenshots/qq_live_teal.png`](docs/screenshots/qq_live_teal.png)。

实现分两段：

**① 面板侧**（`ui/overlay/MqOverlayPanel.kt` 的 `apply()`）：

```
persist(键, 值)                       ← 广播写回模块 App（ACTION_SETTINGS_PUSH）
MqSkin.setLocalOverride(seed, style, dark)   ← 重建当前进程的色板
MqOverlay.refreshHostUi()              ← 让 QQ 界面重刷
```

**② 宿主侧重刷**（`core/MqOverlay.kt` 的 `refreshHostUi()`）：

```
MqResHook.invalidate()                 ← 清换肤层的 colorCache / tokenCache，重新给 tintedPaints / tintedDrawables 套色
MqChatsListBgHook.invalidate()         ← 清 ChatsColorCache + 让会话列表 RecyclerView 重绑
MqResHook.notifyUiChanged(activity)   ← 反射调用 com.tencent.theme.SkinEngine.getInstances().notifyUIChanged(Context)
```

> ⚠️ **`refreshHostUi()` 里不能用 `Activity.recreate()`。**
> 实测 `recreate()` 会把 QQ **顶回登录页**（Activity 重建时 QQ 的登录态检查先跑，
> 复现不了原 Activity 的返回栈）。现在改成「清缓存 + 清颜色总闸 + 列表重绑 +
> `SkinEngine.notifyUIChanged(Context)`」，既当场生效又不动 Activity 生命周期。

**③ 模块 App 侧改设置**走的是另一条路：配置变化回调里
`if (MqSkin.refresh()) MqOverlay.refreshHostUi()`，同样不需要重启 QQ。
但**QUI token 表**是 `QUIUtil` 里的静态缓存，运行期改不会重刷，
那一层仍然需要重启（见 §3.8）。

#### 为什么面板里的开关是自绘的？（无障碍崩溃坑）

面板里的「换肤开关」与调色板风格选项**不是** Material 3 的 `Switch` / `FilterChip`，
而是**自绘**的 `MqSwitch`（52×32dp）与 `Chip`（`RoundedCornerShape(8.dp)`），
**只用了 `Modifier.clickable`**。

原因：M3 的 `Switch` / `FilterChip` 会写 `SemanticsProperties.ToggleableState` /
`SemanticsProperties.Selected`，而 compose-ui 的无障碍委托要用
`resources.getString(R.string.indeterminate)` / `resources.getString(R.string.selected)`
去解析**它自己模块的**资源 ID（合并进宿主后是 `0x7f090098`）。
在 QQ 进程里这些 ID 被交给 **QQ 的 `Resources`** 解析，于是抛：

```
android.content.res.Resources$NotFoundException: String resource ID #0x7f090098
```

**这会把 QQ 进程直接搞崩**（无障碍服务一读就崩），所以宿主进程里
**任何写入 Selected / ToggleableState 语义的 Compose 组件都不能用**，
包括 `Modifier.selectable`、M3 `FilterChip`、M3 `Switch`。

自绘版本不写任何这类语义，只保留 `clickable`，从根上绕开这个坑。
修复后的实机截图：[`docs/screenshots/qq_chipfix03.png`](docs/screenshots/qq_chipfix03.png)。

#### 为什么回写只能走广播？

宿主进程（QQ）里另外两条路都堵死了，而且都堵在**框架/宿主**那一侧，改不了：

| 通道 | 结果 |
| --- | --- |
| 框架托管的远端偏好 `getRemotePreferences(...)` | **宿主侧是只读的**，写会抛 `java.lang.UnsupportedOperationException: Read only implementation` |
| 模块 App 的 ContentProvider | QQ 的 manifest 没有 `<queries>` 声明，`content://io.github.haperwu.qqmoremd.settings` 会抛 `java.lang.IllegalArgumentException: Unknown authority` |

广播是唯一**不需要改 QQ manifest** 的通道。一次完整的回写在 logcat 里长这样：

```
host setting pushed: mq_seed_color=#8E4E00      ← QQ 侧：面板发出
host settings pushed: 1 keys                    ← 模块 App 侧：接收并落库
remote settings published: 12 keys              ← 模块 App 侧：重新发布给 QQ
```

模块 App 的设置界面会**立即显示新种子色**并跟随换肤。

模块 App 侧在 Xposed 服务绑定时的顺序是**先吸收远端、再发布本地**
（`MqRemoteSettings.adoptRemote` → `publishToRemote`），
避免本地旧值把宿主侧的修改盖掉；同时监听远端偏好变化，宿主侧一改就实时吸收
（logcat：`remote settings adopted: N keys`）。

> ⚠️ **模块 App 被 `am force-stop` 之后会收不到广播** —— 系统对处于 stopped 状态的 App
> 不再投送它的 manifest receiver。**打开一次模块 App**（进一次设置界面）即可恢复。
>
> 这是一个**实验性**功能，代码里的默认值是**关闭**
> （`MqConfig.DEFAULTS` 里 `mq_overlay_enabled = 0`）。
> 它验证了「Compose UI 可以在宿主进程里跑」，
> 但它**不是**把 QQ 界面整个换成 Compose —— 那是 Material3TIM 的做法，
> 需要 QQNT kernel 级别的反射桥，工程量远大于本模块的定位。

---

## 四、目录结构

```
qqmoremd/
├── app/
│   ├── build.gradle                       # AGP 配置、依赖、显式签名
│   └── src/main/
│       ├── AndroidManifest.xml            # 设置页 Activity / Launcher 别名 / 配置 Provider
│       ├── assets/
│       │   ├── qq_skin_map.json           # QQ 9.3.85 换肤映射表（由 tools/build_skin_map.py 生成）
│       │   └── qq_token_roles.json        # QUI token → 语义角色映射（由 tools/build_token_roles.py 生成）
│       ├── java/io/github/haperwu/qqmoremd/
│       │   ├── QqMoreMdModule.kt          # Xposed 模块入口（onModuleLoaded / onPackageLoaded / onPackageReady）
│       │   ├── QqMoreMdApplication.kt     # 模块 App 进程入口，落盘默认配置
│       │   ├── core/
│       │   │   ├── MqConfig.kt             # ★ 所有设置键、枚举常量与默认值的权威定义
│       │   │   ├── MqHook.kt               # libxposed API 102 的 Hook 封装
│       │   │   ├── MqSkin.kt               # ★ 换肤核心：三级命中、强度分档、种子色解析
│       │   │   ├── MqSkinHook.kt           # ★ 36 个取色 hook 与诊断开关（含主题属性层 resolveAttribute）
│       │   │   ├── MqSkinMap.kt            # 映射表加载与查询
│       │   │   ├── MqQuiHook.kt            # QUI token 表覆盖（自绘层换肤）
│       │   │   ├── MqResHook.kt            # ★ QQ 自有资源树 r/：SkinEngine / QUITintHelper / v2 主题引擎（10 个 hook）
│       │   │   ├── MqChatsListBgHook.kt    # 会话列表行底色（ChatsColorCache 颜色总闸）
│       │   │   ├── MqPalette.kt            # ★ Material You 色板生成
│       │   │   ├── MqTone.kt               # 运行时色调归类兜底
│       │   │   ├── MqSystemBarHook.kt      # 状态栏 / 导航栏 + 宿主视图树底色兜底扫描
│       │   │   ├── MqOverlay.kt            # QQ 内悬浮控制面板（挂载与生命周期）
│       │   │   ├── MqSettingsClient.kt     # QQ 侧配置读取（三通道）
│       │   │   ├── MqSettingsProvider.kt   # 模块 App 侧配置 Provider（query 只读 + call 写入口）
│       │   │   ├── MqSettingsReceiver.kt   # 模块 App 侧回写接收器（PUSH_SETTINGS 广播）
│       │   │   ├── MqRemoteSettings.kt     # 模块 App 侧配置下发
│       │   │   ├── MqColorStateList.kt     # ColorStateList 相关处理
│       │   │   ├── MqReflect.kt            # 反射工具
│       │   │   ├── MqCensus.kt             # 颜色普查（诊断）
│       │   │   ├── MqLog.kt                # 日志出口（TAG = qqmoremd）
│       │   │   ├── MqApp.kt                # 取宿主进程 Application
│       │   │   └── MqAssets.kt             # 读模块自身 assets
│       │   └── ui/
│       │       ├── ConfigActivity.kt       # 设置页 Activity + 主题装配
│       │       ├── UiThemeState.kt         # 设置页界面风格（Material 3 / Miuix）+ 种子色预设
│       │       ├── MqSettingsState.kt      # 设置状态 StateFlow
│       │       ├── md3/Md3SettingsScreen.kt    # Material 3 版设置界面
│       │       ├── miuix/MiuixSettingsScreen.kt # Miuix 版设置界面
│       │       └── overlay/MqOverlayPanel.kt   # QQ 内悬浮控制面板（Compose）
│       ├── res/values/                    # strings.xml（全部界面文案）/ colors.xml / themes.xml
│       └── resources/META-INF/xposed/     # module.prop / scope.list / java_init.list
├── tools/
│   ├── build.sh                           # 构建脚本（release / debug）
│   ├── install_and_enable.sh              # 安装 + 在 LSPosed 里注册启用 + 重启
│   ├── lspd_enable.py                     # 直接改写 LSPosed 的 modules_config.db
│   ├── build_skin_map.py                  # 生成 assets/qq_skin_map.json 的 aapt2 离线分析脚本
│   ├── build_token_roles.py              # 生成 assets/qq_token_roles.json 的 token 角色映射脚本
│   ├── skinprobe/                        # r/ 资源树扫描工具（调用点 / 常量 / 资源引用）
│   └── listbg/                           # 会话列表白底溯源工具（dexdump / 调用点提取）
├── docs/
│   ├── LibXposed_API102_模块开发指南.md     # API 102 逆向与开发指南
│   ├── qq_internals.md                    # QQ 内部结构侦察报告（QUIUtil / SkinEngine / Tab 栏 / 主题机制）
│   ├── qq_skin_map.md                     # QQ 颜色资源映射表分析报告
│   ├── skin_loader.md                     # QQ 自有资源树 r/ 的加载链与 hook 点分析
│   ├── list_background.md                 # 会话列表行白底来源分析
│   ├── list_background_snippet.kt         # 上面那份分析的 dexdump 摘录
│   ├── FAQ.md                            # 常见问题排查
│   ├── screenshots/                       # 真机截图素材
│   └── 使用说明.md                         # 面向使用者的设置项逐条说明
├── gradle/wrapper/gradle-wrapper.properties  # Gradle 9.3.1
├── build.gradle / settings.gradle / gradle.properties
├── signing.properties(.example)           # 正式签名配置（不入库）
├── keystore/                              # 签名密钥
└── local.properties                       # sdk.dir（不入库）
```

> 注意：仓库根的 `.gitignore` 里包含 `docs/`，因此 `docs/` 下的文档在纳入版本管理时默认被忽略。
> 另：当前目录还不是 Git 仓库（`git status` 报"不是 Git 仓库"），所以本次文档产出没有产生任何提交。

---

## 五、构建与安装

### 5.1 环境要求

| 项 | 要求 | 来源 |
| --- | --- | --- |
| JDK | 完整 JDK（本机 `/home/haper/jdk/jdk-25`；系统默认 `java` 只有 JRE，没有 `javac`） | `gradle.properties` 的 `org.gradle.java.installations.paths` |
| Android SDK | `compileSdk 37` / `compileSdkMinor 2` | `app/build.gradle` |
| Gradle | 9.3.1（wrapper 自动下载） | `gradle/wrapper/gradle-wrapper.properties` |
| AGP | 9.1.0 | 根 `build.gradle` |
| Kotlin | 2.4.21 | 根 `build.gradle` |
| minSdk / targetSdk | 26 / 37 | `app/build.gradle` |
| Java 字节码级别 | 17 | `app/build.gradle` 的 `compileOptions` |

> `compileSdkMinor 2` 不是随手写的：libxposed `api` / `service` 102.0.0 的 AAR 要求 `compileSdk >= 37`，
> 而 Miuix `0.9.5-rc01` 要求 `37.2`。
> 根 `build.gradle` 里有注释说明 Miuix 0.9.5-rc01 / Compose MP 1.13.0-rc01 是用 Kotlin 2.4.21 编译的，
> 用 2.2.x 读它的元数据会失败。

### 5.2 构建

```bash
cd /home/haper/Documents/deepseek-harness/qqmoremd && \
JAVA_HOME=/home/haper/jdk/jdk-25 ANDROID_HOME=/home/haper/android-sdk \
./gradlew :app:assembleRelease --console=plain
```

或者用封装脚本（它自己会设置 `JAVA_HOME` 与 `ANDROID_HOME`，并切到仓库根目录执行）：

```bash
./tools/build.sh          # release
./tools/build.sh debug    # debug
```

产物：`app/build/outputs/apk/release/app-release.apk`

`tools/build.sh` 会优先用 `MODERNQQ_JAVA_HOME`（默认 `/home/haper/jdk/jdk-25`），
如果该目录下没有 `bin/javac` 会打印警告并回落到系统默认 `java`；
`ANDROID_HOME` 默认 `/home/haper/android-sdk`，也可以被环境变量覆盖。

> ⚠️ **必须用完整 JDK，不能用只有 JRE 的运行时 —— release 和 debug 打包都一样。**
> 本机 `/usr/lib/jvm/java-25-openjdk` 只有 JRE（没有 `javac`），
> 用它跑 Gradle 会报
> `does not provide the required capabilities: [JAVA_COMPILER]`。
> 所以命令行里请显式带上 `JAVA_HOME=/home/haper/jdk/jdk-25`，
> 调试打包（`:app:assembleDebug` / `./tools/build.sh debug`）也一样。

### 5.3 正式签名

`app/build.gradle` 使用**显式签名配置**：从 `signing.properties` 读取
`storeFile` / `storePassword` / `keyAlias` / `keyPassword`，
四项齐全才启用正式签名；任一缺失就 `logger.warn` 并**回退到 AGP 的 debug 签名**。

`signing.properties` 不入库，模板见 `signing.properties.example`：

```properties
storeFile=qqmoremd-release.jks
storePassword=CHANGE_ME
keyAlias=qqmoremd
keyPassword=CHANGE_ME
```

也可以用环境变量 `ANDROID_SIGNING_PROPERTIES` 指定另一个路径。

### 5.4 免重启迭代（真机实测流程）

日常调色时**不需要每次都重启手机**，只要 LSPosed 已经注册过模块即可：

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

> 覆盖安装**不会**让 LSPosed 里的模块失效（模块 id 没变），
> 但**改完配色一定要重启 QQ 进程**，否则看不到效果。

### 5.5 安装并启用（首次）

```bash
./tools/install_and_enable.sh              # 默认设备 3B157N001GB00000
./tools/install_and_enable.sh <serial>     # 指定设备
```

脚本做六件事（见 `tools/install_and_enable.sh`）：

1. 检查 `app/build/outputs/apk/release/app-release.apk` 是否存在；
2. `adb install -r` 安装模块；
3. 用 `pm path` 取回设备上模块 APK 的真实路径；
4. 把 LSPosed 的 `modules_config.db`（连同 `-wal` / `-shm`）从设备拉回本机；
5. 用 `tools/lspd_enable.py` 在本地改写数据库（注册模块 + 置为启用 + 写作用域），并把 WAL checkpoint 回主库；
6. 把单个 db 推回设备、删掉设备上残留的 `-wal` / `-shm`，然后 `adb reboot` 并等开机完成。

之所以要"拉回来再改写"：LSPosed v2.x 把「模块是否启用 / 作用域」记在
`/data/adb/lspd/config/modules_config.db`，而**设备上没有 `sqlite3` 命令行**。

`tools/lspd_enable.py` 改写的三张表（幂等）：

| 表 | 写入内容 |
| --- | --- |
| `modules` | `module_pkg_name` = `io.github.haperwu.qqmoremd`，`apk_path` = 设备上的 APK 路径 |
| `modules_state` | `user_id` = 0，`enabled` = 1，`scope_request_blocked` = 0 |
| `scope` | `module_pkg_name` = 模块包名，`app_pkg_name` = `com.tencent.mobileqq`，`user_id` = 0 |

> **手工方式也可以**：在 LSPosed 管理器里找到 qqmoremd，勾选启用，并把作用域勾到 QQ。
> 脚本只是把这套点击动作自动化了（顺便省掉「先装 APK 再去管理器里找」的来回）。
> 首次安装后如果 LSPosed 里看不到模块，通常是因为没重启手机，框架要重启才能重新扫描模块列表。

**模块 App 的 prefs 被卸载清掉后，用 root 手工写回时的注意事项**：

Android 的应用私有目录在卸载时会被一并删除，用 root 往里塞文件时有三个坑：

1. **写之前先 `am force-stop` 掉模块 App** —— 否则它会用内存里的旧值把文件覆盖回去；
2. **属主默认是 `system:system`** —— 必须 `chown` 回应用自己的 uid，否则模块 App 读不到
   （表现为“配置写进去了但设置页没反应”）；
3. **SELinux 标签也会丢** —— 必须 `restorecon -R` 恢复上下文。

```bash
# 1) 先停掉模块 App，避免它把内存里的旧值写回去
adb shell am force-stop io.github.haperwu.qqmoremd

# 2) 取 uid
adb shell pm list packages -U | grep qqmoremd

# 3) 写文件后补属主、权限与 SELinux 标签
adb shell su -c "chown -R <uid>:<uid> /data/data/io.github.haperwu.qqmoremd/shared_prefs"
adb shell su -c "chmod 660 /data/data/io.github.haperwu.qqmoremd/shared_prefs/qqmoremd_settings.xml"
adb shell su -c "restorecon -R /data/data/io.github.haperwu.qqmoremd"
```

`<uid>` 用 `adb shell pm list packages -U | grep qqmoremd` 取（输出形如
`package:io.github.haperwu.qqmoremd uid:10123`）。

### 5.6 打开设置页

- 桌面图标：`qqmoremd`（`ui.ConfigActivityLauncher` 别名，`MAIN` / `LAUNCHER`）。
- LSPosed 模块设置入口：`de.robv.android.xposed.category.MODULE_SETTINGS`（`ui.ConfigActivity`）。

设置项逐条说明见 [`docs/使用说明.md`](docs/使用说明.md)。

---

## 六、真机验证方法

### 6.1 看日志

模块所有日志的 TAG 固定为 `qqmoremd`：

```bash
adb logcat -s qqmoremd
# 或者把框架日志也带出来
adb logcat -s qqmoremd:* LSPosed:*
```

日志分两级：

- **INFO / WARN / ERROR** 始终输出 —— 初始化、每个 hook 是否安装成功、配置读取与刷新、色板重建、颜色普查汇总。
- **DEBUG（`MqLog.v`）** 由设置项 `mq_log` 控制，默认关闭。

QQ 启动约 25 秒后，`MqCensus` 会打印一次**颜色普查**汇总（`MqCensus.start()` 默认延迟 25s），
格式形如：

```
qui token roles loaded: 194 entries
qui hook installed: entries=194 tokenMap=true override=true default=true filter=true
qui token map patched: 160/181 keys
nine patch tinted: qui_bg_nav_primary.9.png -> bg_nav_primary
hook ok: mq.chats.bg.color
hook ok: mq.chats.bg.row
mq.chats.bg: ChatsColorCache cache cleared via p()
mq.chats.bg installed: color=true row=true
---- color census ----
census mq.skin.resources.getColor: #FFFFFFFF×120, #FF1A1C1E×88, ...
census maps: 7F0612DD FF1A1C1E->FF6750A4 x42, ...
---- census end ----
```

排查换肤问题**先看这两行**：

- `census <site>: #AARRGGBB×次数` —— 每个**取色点**（hook id）实际流过了哪些颜色、各多少次。
  某个点一次都没出现，说明这条链路压根没被走到；出现了却还是原色，说明映射表里没这个颜色。
- `census maps: 资源ID 原色->新色 次数` —— 每个**资源**被换成什么色、换了多少次。
  这一行是判断"某个具体界面元素为什么没变色"的直接依据。

### 6.2 二分定位「哪个 hook 起作用」

`core/MqSkinHook.kt` 支持四个分组诊断开关：

| 开关名 | 关掉后的效果 |
| --- | --- |
| `no_res` | 不再替换**资源层**取色（`Resources` / `TypedArray`） |
| `no_paint` | 不再替换**绘制层**颜色（`Paint` / `Canvas`） |
| `no_view` | 不再替换 **View 层**颜色（`TextView` / `View` 背景 / `Drawable.tint`） |
| `no_drawable` | 不再处理 **Drawable 层**（`getDrawable` / `setBackground`） |

开关的读取顺序（`MqSkinHook.loadFlags()`）：

1. **优先读系统属性** `qqmoremd.flag.<名字>`，值为 `1` 即启用该开关。
2. 兜底读文件 `/data/local/tmp/qqmoremd.flags`，每行一个开关名（`#` 开头为注释）。

> **必须用 `Runtime.exec(arrayOf("getprop"))` 读，不能用 `System.getProperty`。**
> Android 的 Java 属性表是在 zygote 启动时固化下来的，之后 `setprop` 写入的值
> **对 fork 出来的应用进程不可见** —— `System.getProperty("qqmoremd.flag.no_res")`
> 永远读不到你刚 `setprop` 的东西。`getprop` 走的是另一条路（直接读 property service），
> 所以能读到。模块代码用的是前者，实测可用。

```java
// 模块里的实际实现（core/MqSkinHook.kt）
val p = Runtime.getRuntime().exec(arrayOf("getprop"))
p.inputStream.bufferedReader().forEachLine { line ->
    val m = Regex("^\\[(qqmoremd\\.flag\\.[A-Za-z0-9_]+)\\]: \\[(\\d)\\]$")
        .find(line.trim()) ?: return@forEachLine
    if (m.groupValues[2] == "1") set.add(m.groupValues[1].removePrefix("qqmoremd.flag."))
}
```

用法示例（用 root 执行）：

```bash
# 只关掉 drawable 这一组
su -c 'setprop qqmoremd.flag.no_drawable 1'
# 恢复全部
su -c 'setprop qqmoremd.flag.no_drawable 0'
```

改完属性要**重启 QQ 进程**（`adb shell am force-stop com.tencent.mobileqq` 或杀进程）才会重新读取
—— `MqSkinHook` 的开关集合是**安装时一次性读取**的（`flags` 缓存）。

#### QUI token 层另有两个开关

`core/MqQuiHook.kt` 有自己的一套开关，读法相同（`Runtime.exec(getprop)`），但**语义不一样**：

| 开关名 | 效果 |
| --- | --- |
| `qqmoremd.flag.no_qui=1` | **整张 token 表都不覆盖** —— 用于 A/B 对比「没有 token 覆盖时 QQ 长什么样」 |
| `qqmoremd.flag.qui_sentinel=1` | **哨兵模式**：把所有命中映射的 token 强制改成洋红 `#FF00FF`。<br>屏幕上凡是「由 token 表驱动」的区域都会变洋红；**没有任何区域变洋红，就说明那些区域根本不读 token 表** |

```bash
# 哨兵模式：哪些区域变洋红，就说明哪些区域读 token 表
#（这两个开关是热读的，不用重启 QQ）
su -c 'setprop qqmoremd.flag.qui_sentinel 1'
# 关掉 token 覆盖，做 A/B 对比
su -c 'setprop qqmoremd.flag.no_qui 1'
```

> `MqQuiHook` 的开关是**运行时热读的**（`refreshFlags()` 最多每 2 秒刷新一次，
> 每次 `getCurrentTokenMap` 返回时都会重新判断），
> 所以**改完属性不用重启 QQ**也能生效 —— 这和 `MqSkinHook` 那四个不一样。
> 启动时 logcat 会打印 `qui flag no_qui=false raw=`。

#### 另外两层的开关现状

`core/MqResHook.kt`（QQ 自有资源树）与 `core/MqChatsListBgHook.kt`（会话列表）
**目前没有各自独立的 kill switch** —— 这两个文件里没有读 `qqmoremd.flag.*` 的地方。
要单独排查这两层，现有的手段是：

| 想排查 | 怎么排查 |
| --- | --- |
| `SkinEngine` 层（顶栏 / 底栏 / 搜索框等） | 用「换肤强度」分档切换：设为**关闭**时只剩 QUI token 层生效；设为**基础 / 完整**时才轮到资源层与 `SkinEngine` 层 |
| 会话列表行底色 | 先看 logcat 里有没有 `hook ok: mq.chats.bg.color`；没有就说明这层没装上（QQ 升级后类名 / 方法名变了） |

> 这两层 hook 的是 **QQ 私有类**，类名与方法名都不是稳定契约，
> **QQ 一升级就可能失效** —— 表现是顶栏 / 会话列表又变回原色，见 §7.2。

#### 换完配色必须重启 QQ 进程

QQ 会把解析好的颜色缓存进静态字段，不重启就看不到效果：

```bash
adb shell am force-stop com.tencent.mobileqq
adb shell am start -n com.tencent.mobileqq/.activity.SplashActivity
```

#### 像素直方图对比脚本

调色时最直观的手段是"两张截图差多少"。本机用一个放在 `/tmp/` 的临时脚本：

```bash
python3 /tmp/pnghist.py 旧图.png 新图.png
# 输出两张图的像素变化率与颜色直方图对比
```

§6.4 里「顶栏 `#EFF4FE` → `#FFF8F5`」「气泡 `#F7E4E1` 5.37% → 48.00%」这类结论
都是用这个脚本量出来的。

### 6.3 一次完整的验收流程

1. 构建并安装：`./tools/build.sh && ./tools/install_and_enable.sh`（脚本最后会自动重启手机）。
2. 开机后启动 QQ，确认 LSPosed 已加载模块（logcat 里应出现 `hook ok: mq.skin.*`）。
3. 进入主界面 → 聊天 → 会话列表 → 我的，观察：
   - 气泡、自己/对方文字、页面底色是否已变成 MD3 配色；
   - 状态栏/导航栏是否透明、图标明暗是否随深浅色模式切换。
4. 打开模块设置页，改「调色板风格」或「种子色」，保存。
5. `adb shell am force-stop com.tencent.mobileqq` 后重新打开 QQ，确认配色已更新。
6. 如果开了「QQ 内悬浮控制面板」，在 QQ 里点一个种子色，确认：
   - QQ 界面**当场变色**（logcat：`palette rebuilt: seed=#FF0B57D0 …`）；
   - 改动**回写到了模块 App**（logcat 依次出现 `host setting pushed: …` →
     `host settings pushed: N keys` → `remote settings published: N keys`）；
   - 模块 App 的设置界面显示的新种子色与面板里选的一致。
   > 如果第 2 步的 `host settings pushed:` 一直没出现，多半是**模块 App 被
   > `am force-stop` 过**（系统不再投送它的 manifest receiver）—— 打开一次模块 App 即可。
7. 需要更细的对照时，用 6.2 的开关逐组关闭，配合 `docs/screenshots/` 下的截图对照。

### 6.4 真机实测数据

#### 当前状态（棕色种子 `#8E4E00`，棕色调）

| 区域 | 状态 | 说明 |
| --- | --- | --- |
| 频道页整体 | ✅ 已换色 | 底色、文字、图标都跟着色板走 |
| 消息页顶栏 | ✅ 已换色 | **`#EFF4FE` 9.49% → `#FFF8F5` 9.50%**（当前色板的 `surface`），靠 §3.10 的 `SkinEngine` 层接管 |
| 搜索框 | ✅ 已换色 | 半透明品牌色保留 alpha，不会变成一坨重色块 |
| 底部标签栏 | ✅ 已换色 | `r/` 树里的底栏背景由 `SkinEngine` 层接管 |
| 聊天气泡（自己 / 对方） | ✅ 已换色 | QUI token 层（§3.8） |
| Tab 文字与图标 | ✅ 已换色 | |
| **会话列表白底** | ✅ **已换色** | 纯白像素占比从 **35.93% 降到 0.99%**，靠 §3.11 的 `ChatsColorCache` 层 |

**最新像素分布**（棕色种子 `#8E4E00`，棕色调）：

消息列表页 [`docs/screenshots/qq_final01.png`](docs/screenshots/qq_final01.png)：

| 颜色 | 占比 | 对应角色 / 区域 |
| --- | --- | --- |
| `#FFF8F5` | **51.73%** | `surface` —— 顶栏 + 搜索框 + 会话列表行底色 |
| `#FFF1E8` | **19.65%** | `surface_container_low` —— 页面底色 |
| `#F5E5DB` | **8.47%** | 搜索框 / 卡片 |
| `#FFF6F2` | **7.51%** | 底部标签栏 |
| `#F0DFD3` | 3.66% | 描边 / 次级容器 |
| `#FFFFFF` | **1.00%** | 纯白**已基本消失**（换色前是 35.93%） |

频道页 [`docs/screenshots/qq_final_channel.png`](docs/screenshots/qq_final_channel.png)：
`#FFF8F5` 占 **55.15%**。

> 会话列表那一块现在是**已验证通过**的状态：
> 代码落地（logcat 里能看到 `hook ok: mq.chats.bg.color` / `hook ok: mq.chats.bg.row`），
> 纯白底从 35.93% 降到 0.99%，行底色是 `surface`（`#FFF8F5`），
> 页面底色是 `surface_container_low`（`#FFF1E8`），层次分明。
> 对照截图：[`docs/screenshots/qq_chats_hook01.png`](docs/screenshots/qq_chats_hook01.png)、
> [`docs/screenshots/qq_final01.png`](docs/screenshots/qq_final01.png)。

#### 早期对照（红色种子 `#B3261E`）

在真机上把种子色设为 `#B3261E`（预设色块里的第 4 个），重启 QQ 后抓主界面截图统计像素分布：

**已换色区域**（原本的纯白大面积底色已经消失）：

| 颜色 | 占比 | 对应 MD3 角色 |
| --- | --- | --- |
| `#FFF0EE` | **33.70%** | `surfaceContainerLow`（主背景） |
| `#F3DEDB` | 3.66% | `surfaceContainer`（搜索框 / 卡片底） |
| `#F7E4E1` | 3.10% | `surfaceContainerHigh` |
| `#904A42` | 3.74% | `primary`（强调色） |
| `#534341` | 1.00% | `onSurfaceVariant` |
| `#231918` | 0.76% | `onSurface`（正文） |

对照：**原来的 `#FFFFFF` 占 39.10%，换色后基本消失。**

**当时仍未换色**（这一条后来已经解决，见 §3.10）：

| 颜色 | 占比 | 原因 |
| --- | --- | --- |
| `#EFF4FE` | 9.49% | 顶栏背景是 9-patch 图片 `r/k/qui_bg_nav_primary.9.png`，当时还没找到 `SkinEngine` 这一层的接管点，见 §3.9 / §3.10 |

搜索框曾经因为「品牌蓝 → `primary`」的映射而变成深红 `#904A42`，
**已修**：`core/MqSkin.kt` 的 `colorFor(role, original)` 现在**保留原色 alpha** ——
半透明品牌色 `#330099FF` 换色后仍然是半透明，搜索框因此从 `#904A42` 变回浅粉 `#F3DEDB`。
保留 alpha 的写法是只换 RGB：

```
(color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
```

#### 聊天气泡的 A/B 对照

把 QUI token 覆盖**打开**与**关闭**（`qqmoremd.flag.no_qui=1`）各抓一次聊天页截图对比：

| 颜色 | 关掉 token 覆盖 | 打开 token 覆盖 | 角色 |
| --- | --- | --- | --- |
| `#F7E4E1` | 5.37% | **48.00%** | `chat_bubble_other`（对方气泡） |
| `#FFDAD5` | — | **1.43%** | `chat_bubble_self`（自己的气泡，新增） |

也就是说 token 覆盖**确实把聊天气泡换成了当前色板**，
`chat_bubble_other` / `chat_bubble_self` 两个角色都被正确命中。

#### 深色模式实测

配色模式切到「深色」后，用同一台机器抓图统计像素分布：

| 截图 | 主背景色 | 占比 | 次要容器 | 说明 |
| --- | --- | --- | --- | --- |
| [`qq_dark04.png`](docs/screenshots/qq_dark04.png) | `#0E1513` | 69.42% | `#252B2A` 5.36% / `#424E4C` 3.66% | 文字色 `#FAF8FF` 占 9.52% |
| [`qq_dark06.png`](docs/screenshots/qq_dark06.png) | `#0E1513` | 78.92% | `#252B2A` 5.36% / `#424E4C` 3.66% | 整页底色统一为深色 |
| [`qq_v2hook02.png`](docs/screenshots/qq_v2hook02.png) | `#0E1513` | 79.12% | `#252B2A` 5.36% / `#424E4C` 3.66% | v2 主题层接入后的深色状态 |

- **深色下文字能看清**，靠的是 §3.10.1 的 `Resources.Theme.resolveAttribute` 主题属性层 ——
  `android:textColorPrimary` 一类属性不走 `getColor`，不单独 hook 这一层就会「深底深字」。
- `#0E1513` / `#FAF8FF` 是**色板推导出来的实测色值**，源码里搜不到这两个常量。

#### 悬浮面板的实时换肤与回写

在 QQ 的悬浮面板里点一个蓝色种子色，logcat 里依次出现：

```
palette rebuilt: seed=#FF0B57D0 style=0 dark=false   ← 当前 QQ 进程立刻换肤
host setting pushed: mq_seed_color=#8E4E00           ← 面板把改动发回模块 App
host settings pushed: 1 keys                         ← 模块 App 落库
remote settings published: 12 keys                   ← 模块 App 重新发布给 QQ
```

模块 App 的设置界面会**立即显示新种子色**并跟随换肤。

**当场生效的实机验证**：在 QQ 面板里选青绿色种子色，QQ 界面**不需要重启**就整体变成青绿色调，
截图 [`docs/screenshots/qq_live_teal.png`](docs/screenshots/qq_live_teal.png)
（`#F4FBF8` 占 42.25%，是这套色板的 `surface`）。

### 6.5 逐项核对配置是否送达

配置下发走三条通道，可以分别验证：

```bash
# 通道三：Provider（模块 App 存活时）
adb shell content query --uri content://io.github.haperwu.qqmoremd.settings/__all__

# 通道二：广播是否发出（logcat 里应有这两行）
adb logcat -s qqmoremd | grep "settings broadcast sent"
adb logcat -s qqmoremd | grep "remote settings published"
```

logcat 里出现 `settings refreshed from remote|broadcast|provider: N keys` 表示 QQ 侧已经收到新配置。

**反方向**（QQ 里的悬浮面板 → 模块 App）验证：

```bash
adb logcat -s qqmoremd | grep "host setting"
# 期望依次看到：
#   host setting pushed: mq_seed_color=#8E4E00
#   host settings pushed: 1 keys
#   remote settings published: 12 keys
```

第二行不出现 = 广播没人收（模块 App 被 force-stop），见 §3.14。

---

## 七、已知限制

### 7.1 框架层面的硬限制

1. **API 102 没有资源替换 API，也没有注解式回调。** 没有 `XResources`、没有 `replace()` / `hookResValue()`，
   也就**没法整体替换 QQ 的某个 `color/xxx` 资源**，只能在取色链路上逐次改值。
   同时**没有 `@BeforeInvocation` / `@AfterInvocation`**，所有回调都只能在
   `XposedInterface.Chain` 上完成。这决定了本模块永远追不上"真·换肤包"的覆盖度。
   由此还带出两条硬约束（详见 §3.1）：
   - **hook 回调的返回值类型必须与被 hook 方法严格一致**，否则抛
     `java.lang.ClassCastException: Return value's type from hook callback does not match the hooked method`；
   - **必须调用 `call.proceed()`**，漏掉会让视图拿不到背景，表现为整块黑屏。
2. **覆盖不到不经过取色链路的颜色。** 直接写进 `Paint` 常量、直接写进 `Canvas` 绘制代码、
   或者写进图片资源的颜色，模块无能为力。第三级"运行时色调归类"能兜一部分，
   但只处理中性灰阶，彩色（饱和度 > 0.12）不参与。
3. **QQ 会缓存已解析的颜色。** 不少颜色在 QQ 启动早期就被解析并存进静态字段，
   因此**换配色后需要重启 QQ 进程才能看到完整效果**。设置页上的提示文案也是这么写的
   （`about_restart_hint` = "设置变更后需重启 QQ 生效"）。
4. **配置回写只能走显式广播。** QQ 进程里 `getRemotePreferences()` 是**只读**的，
   调它会抛 `UnsupportedOperationException: Read only implementation`；
   而模块 App 的 Provider 在 QQ 进程里解析不到（QQ 的 manifest 没有 `<queries>` 声明，
   会抛 `IllegalArgumentException: Unknown authority`）。
   所以悬浮面板改完配色只能发显式广播
   `io.github.haperwu.qqmoremd.action.PUSH_SETTINGS` 写回模块 App（§3.14）。
   **模块 App 处于 force-stop 状态时收不到 manifest receiver** —— 需要先打开一次模块 App。
5. **宿主进程里不能写 Selected / ToggleableState 语义的 Compose 组件。**
   M3 的 `Switch` / `FilterChip` / `Modifier.selectable` 会写
   `SemanticsProperties.ToggleableState` / `Selected`，compose-ui 的无障碍委托随后要用
   `resources.getString(R.string.selected)` / `R.string.indeterminate` 解析**它自己模块的**资源 ID
   （合并进宿主后是 `0x7f090098`）。在 QQ 进程里这些 ID 交给了 **QQ 的 `Resources`**，
   于是抛 `android.content.res.Resources$NotFoundException: String resource ID #0x7f090098` ——
   **直接把 QQ 进程搞崩**。所以悬浮面板里的开关与选项全部**自绘**
   （`ui/overlay/MqOverlayPanel.kt` 的 `MqSwitch` / `Chip`），只保留 `Modifier.clickable`，
   见 §3.14。
6. **不能用 `Activity.recreate()` 触发重绘。** 实测它会把 QQ **顶回登录页**。
   实时换肤改用「清缓存 + 清 `ChatsColorCache` + 列表重绑 +
   `com.tencent.theme.SkinEngine.notifyUIChanged(Context)`」，见 §3.14。

### 7.2 QQ 自身的限制

4. **聊天气泡的圆角改不了。** 气泡背景是 shape drawable，`<corners android:radius="8px"/>` 直接写在 XML 里，
   **不能通过颜色 token 或主题修改**（依据：`docs/qq_internals.md` §2.2，
   全库 `com/tencent/**` 下 `Canvas.drawRoundRect` 零命中 —— 气泡不是 Canvas 自绘的，
   而是 shape drawable 资源 + 颜色 token）。
   `mq_corner_radius` 统一圆角时改的是 `GradientDrawable`（§3.12），
   而气泡的圆角硬编码在 XML 里，**不是 `GradientDrawable` 能改的属性**，
   所以实测命中 15 处圆角背景、气泡却纹丝不动 —— 视觉变化很小是预期内的。
   （气泡的**底色与文字色**是可以换的，见 §3.8 —— 它们由 QUI token 表驱动。）
5. **顶栏与列表白底都来自 QQ 自有 `r/` 资源树，QQ 用自己的加载器读。**
   顶栏背景 `r/k/qui_bg_nav_primary.9.png`（100×12，首像素 `#EFF4FE`）由 QQ 自有资源加载器读取，
   既不经过 `android.content.res.Resources.getDrawable`，也不是 `View.setBackground` 的入口（§3.9）——
   我们 hook 的 `Resources.getDrawable` 在真机上**一次都没有被调用过**。
   会话列表的白底同理：颜色资源 `color/qui_common_fill_light_primary`（`0x7f0612f8`，`#FFFFFFFF`）
   也在 `r/` 树里，由 QQ 自己的加载器解析（§3.11）。
   模块为此新增了 `core/MqResHook.kt`，在 `com.tencent.theme.SkinEngine` /
   `com.tencent.mobileqq.vas.theme.api.QUITintHelper` 这一层接管（§3.10），
   **顶栏已实测换色成功**（`#EFF4FE` → `#FFF8F5`）。
   但这条路径**依赖 QQ 私有类名与方法名**（`getColor` / `loadColorStateList` / `loadDrawable` / `tint`），
   **QQ 一升级就可能失效**，届时顶栏会悄悄变回原色 —— 这是已知的最脆弱的一环。
6. **底栏与搜索框不读 token 表，换色靠的是 SkinEngine 层。**
   QQ 有一套自己的设计 token（`assets/qui_token_config.json`，181 个语义色 / 模式），
   由 `QUIUtil` / `TokenEngine` / `TintManager` 一族管理，**不走 `Activity.setTheme` / `Theme.applyStyle`**
   （业务侧 `applyTheme` 调用为 0）。这些区域的颜色不会经过标准 `Resources` 取色链路，
   模块为它们单独做了一层 **QUI token 覆盖**（`core/MqQuiHook.kt`，见 §3.8），
   但这一层仍有硬边界：
   - **真正由 token 表驱动的只有聊天气泡**（气泡底色 / 气泡内引用块 / 气泡文字）。
     真机哨兵实测（把命中 token 强制洋红）：聊天页 **15.86%** 像素变洋红，
     而**消息列表页、频道页 0.0000%** —— 顶栏、底部标签栏、会话列表、搜索框
     **都不读这张表**，token 覆盖对它们无效（§3.8 有完整数据）。
     这些区域现在**能换色**是因为 §3.10 的 `SkinEngine` 层从 `r/` 树里接管过来的，
     **不是 token 层的功劳**；
   - **只覆盖收录在 `assets/qq_token_roles.json` 里的 token**（映射表共 **194** 条；
     运行期 token 表 181 个 key 里实际改写 **160** 个，
     `qui_common_bg_mask_safearea_00/_25/_35` 故意不映射），未收录的 token 保持 QQ 原色；
   - **只改 value，不改 key 集合**，因此依赖"新增 token"来实现的界面效果拿不到；
   - **token 表是静态缓存**（`QUIUtil.defaultThemeTokenMap`，进程启动时读一次并被原地改写），
     运行中改配色不会重刷这张表，必须重启 QQ 进程；
   - 静态侦察结论见 `docs/qq_internals.md` §一、§3.5、§7.3。
7. **会话列表白底已解决，但这一层仍绑 QQ 私有类名。**
   `core/MqChatsListBgHook.kt`（§3.11）已在真机验证通过：纯白像素占比从 **35.93% 降到 0.99%**，
   行底色是 `surface`（`#FFF8F5`）、页面底色是 `surface_container_low`（`#FFF1E8`）。
   但它 hook 的是 `com.tencent.qqnt.chats.utils.ChatsColorCache.m(Context,int)` 与
   `com.tencent.qqnt.chats.core.itempart.background.b.a(itemdata.j, View)` ——
   **都是 QQ 私有类名与方法名，QQ 一升级就可能失效**，届时白底会悄悄回来。
   另外这一层**只影响最近联系人行**（`background.b.a` 的调用范围），其它行型不受影响。
8. **资源 ID 会被版本打乱。** QQ 每次升级都重新混淆资源 ID（9.3.85 的主界面颜色已被打散成
   `color/0`…`color/N`）。映射表的 `id_roles` 通道**只在版本完全对应时可靠**，
   跨版本主要靠 `value_roles`（按颜色值）兜底。因此**换 QQ 版本后建议重新生成映射表**：
   ```bash
   python3 tools/build_skin_map.py    # 详见 docs/qq_skin_map.md §6.1
   ```
9. **版本绑定。** 模块当前面向 QQ **9.3.85**（versionCode 16920）。其它版本未做适配。

### 7.3 本模块自身的限制

10. **`圆角半径` / `强制深色文字` / `Compose 覆盖层` 三个设置项都已经实现，但都有边界。**
   - `mq_corner_radius`（§3.12）：只作用于 `GradientDrawable` / `LayerDrawable`。
     聊天气泡的圆角是硬编码在 shape XML 里的（8px / 13px），改不到，
     所以实际视觉变化很小（实测命中 15 处）。
   - `mq_force_dark_text`（§3.13）：**只在浅色模式生效**，且要求原色 alpha 完全不透明、
     RGB ≥ `0xF0F0F0`；深色模式下不干预，半透明文字色也不干预。
   - `mq_overlay_enabled`（§3.14）：实验功能。宿主 Activity **不是 `LifecycleOwner` 时模块自造 owner**
     （反射挂 `ViewTreeLifecycleOwner` 等三个 owner），挂载失败会打
     `overlay owner attach failed, skip overlay`，此时面板不会出现；
     面板本身只提供配色相关的 4 项控制，不做通用 UI 替换。
     面板里的开关与选项是**自绘**的 `MqSwitch` / `Chip`（只用 `Modifier.clickable`），
     **不能**换回 M3 `Switch` / `FilterChip`，否则无障碍一读就抛
     `Resources$NotFoundException: String resource ID #0x7f090098` 把 QQ 搞崩（§7.1 第 5 条）。
11. **圆角与强制深色文字需要重启 QQ 才稳定。** 这两项在换肤管线的取色阶段生效，
    QQ 启动早期已缓存的颜色不会回溯更新。
12. **性能。** `Resources.getColor` 是全 App 高频路径（`docs/qq_internals.md` 统计 dex 里
   `Resources.getColor(int)` 有 3378 个 invoke 站点）。模块用了一个三元组高频缓存、
   并且只统计数量不记录调用栈（`MqCensus`）来压开销，但极端情况下仍可能观察到轻微掉帧。
13. **误伤第三方 SDK。** 取色链路是全局的，第三方 SDK 自己的配色也可能被一并替换。
    模块用 `valueFallbackAllowed()` 做了限制，但无法完全避免。
14. **单用户假设。** LSPosed 数据库的读写固定 `user_id = 0`（多用户设备上其他用户不会被配置）。
15. **「换肤强度 = 基础」并不约束 QUI token 层。** `MqQuiHook` 只检查总开关
    （`MqSkin.enabled()`），不区分「基础」和「完整」两档 ——
    也就是说即使选「基础」，自绘层 token 仍然会按完整角色色替换，
    「基础」档的克制效果只体现在 Android 资源/绘制链路上。
16. **QUI token 层与换肤层是两套开关。** `no_res` / `no_paint` / `no_view` / `no_drawable`
    四个二分开关只作用于 `core/MqSkinHook.kt`；QUI token 覆盖有**自己**的两个开关
    —— `qqmoremd.flag.no_qui=1`（整张 token 表不覆盖）和
    `qqmoremd.flag.qui_sentinel=1`（命中 token 全强制洋红 `#FF00FF`），见 §6.2。
    另外，QUI 那两个开关是**运行时热读的**（最多每 2 秒刷新一次），
    换肤那四个是**安装时一次性读取**的，改完要重启 QQ 进程。
17. **`SkinEngine` 层与会话列表层没有独立开关。** `core/MqResHook.kt` 与
    `core/MqChatsListBgHook.kt` 里没有读 `qqmoremd.flag.*` 的代码，
    想单独排查这两层只能靠「换肤强度」分档来二分（§6.2）。

---

## 八、许可与致谢

### 8.1 致谢

- **[Material3TIM](https://github.com/linx3141/Material3TIM)** —— 本模块的关键思路参考了它
  （GPL-3.0），包括"用 Xposed 在运行时把宿主 App 的取色链路改写成 Material You 配色"这一整体路线，
  以及部分相关代码。**本模块并未整体采用 GPL-3.0 授权**；若要分发本项目，请自行确认并履行
  Material3TIM（GPL-3.0）所要求的署名与衍生作品条款。
- **[Material Design 3 / Material Color Utilities](https://m3.material.io/)** —— 配色体系与色板算法。
  工程使用 `com.materialkolor:material-color-utilities-android:6.0.0`。
- **[Miuix](https://github.com/YuKingA/Miuix)** —— 设置页的 Miuix 界面风格。
  工程使用 `top.yukonga.miuix.kmp:miuix-*-android:0.9.5-rc01`。
- **[Jetpack Compose](https://developer.android.com/jetpack/compose)** —— 设置界面技术栈。
- **[LSPosed / libxposed](https://github.com/libxposed/service)** —— 模块框架与 API 102。
  工程使用 `io.github.libxposed:api:102.0.0`、`io.github.libxposed:service:102.0.0`。
- **QQ** —— 腾讯科技。QQ 及其资源、商标归原权利人所有；本项目与腾讯无任何关联。

### 8.2 许可

> **仓库当前没有 `LICENSE` 文件**，因此本项目尚未声明整体授权。
> 需要明确的是：工程中参考了 **GPL-3.0** 授权的 Material3TIM 的思路与部分代码。
> 在补上正式的 `LICENSE` 文件之前，请把本项目视为**未指定授权**，
> 并注意 GPL-3.0 对衍生作品的传染性要求。
>
> 如果你要分发本项目，请先补上一份正式的 `LICENSE` 文件，并按 GPL-3.0 的要求
> 标注 Material3TIM 的来源。

### 8.3 第三方组件

| 组件 | 版本 | 许可证 |
| --- | --- | --- |
| `io.github.libxposed:api` / `:service` / `:annotation` | 102.0.0 / 102.0.0 / 1.0.0 | Apache-2.0 |
| `androidx.compose.material3:material3` | 1.5.0 | Apache-2.0 |
| `androidx.activity:activity-compose` | 1.13.0 | Apache-2.0 |
| `androidx.core:core-ktx` | 1.13.1 | Apache-2.0 |
| `top.yukonga.miuix.kmp:miuix-*-android` | 0.9.5-rc01 | Apache-2.0 |
| `com.materialkolor:material-color-utilities-android` | 6.0.0 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | Apache-2.0 |

> 依赖坐标以 `app/build.gradle` 为准。

---

## 九、相关文档

| 文档 | 内容 |
| --- | --- |
| [`docs/使用说明.md`](docs/使用说明.md) | 面向使用者的设置项逐条说明（作用 / 可选值 / 设置键 / 默认值 / 生效方式） |
| [`docs/FAQ.md`](docs/FAQ.md) | 常见问题排查 |
| [`docs/LibXposed_API102_模块开发指南.md`](docs/LibXposed_API102_模块开发指南.md) | API 102 逆向与开发指南（含 API 面、`META-INF/xposed/` 规范、构建与安装链路、踩坑清单） |
| [`docs/qq_internals.md`](docs/qq_internals.md) | QQ 9.3.85 内部结构侦察报告 |
| [`docs/qq_skin_map.md`](docs/qq_skin_map.md) | QQ 颜色资源映射表分析报告 |
| [`docs/skin_loader.md`](docs/skin_loader.md) | QQ 自有资源树 `r/` 的加载链与 hook 点分析（§3.10 的依据） |
| [`docs/list_background.md`](docs/list_background.md) | 会话列表行白底来源分析（§3.11 的依据） |
| [`docs/list_background_snippet.kt`](docs/list_background_snippet.kt) | 上面那份分析的 dexdump 摘录 |
