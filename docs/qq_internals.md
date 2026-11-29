# QQ 9.3.85 内部「美化下手点」侦察报告（只读）

- **目标**：`com.tencent.mobileqq` 9.3.85（APK `.apk/qq-9.3.85.apk`，399MB，42 个 dex）
- **性质**：**纯静态只读侦察**。未修改任何 Kotlin 源码、未改动 `.apk/` 目录、未构建、未在设备上写入任何数据。
- **方法**：自写 DEX 解析器（无 jadx/apktool 可用）解析 42 个 dex 的 class_data / method_ids / code_item，做 const-string 交叉引用与 invoke 站点统计；自写 AXML 解码器直接读 APK 内的混淆资源文件；辅以 `aapt2` 资源 dump、真机 `dumpsys` / `uiautomator dump`。
- **所有类名 / 方法名均来自实际 dex 字节**，无法确证的条目一律标「未找到 / 不确定」。
- **置信度标注**：高 = dex/资源字节直接实证；中 = 链路与调用关系实证但存在未验证分支；低 = 单一间接线索。

---

## 一、结论速览：最值得 Hook 的 5 个点

> Hook 方式均以 Xposed/LSPosed 为例（工程内已有 `docs/LibXposed_API102_模块开发指南.md`）。签名取自 dex 原文，可直接用于 `XposedBridge.findClassExact` + `hookAllMethods`。

### 1️⃣ `com.tencent.mobileqq.vas.theme.api.QUIUtil` — 全 App 配色 token 表总入口 ⭐ 最高性价比

| 项 | 内容 |
|---|---|
| 类 | `Lcom/tencent/mobileqq/vas/theme/api/QUIUtil;`（dex `classes3`） |
| 方法 | `public static void overrideTokenMap(Ljava/util/Map;Ljava/util/Map;)V`、`public static Map parseHashMap(Lorg/json/JSONObject;)Ljava/util/Map;`、`public static Map getCurrentTokenMap()Ljava/util/Map;`、`public static Map getDefaultThemeTokenMap()Ljava/util/Map;`、`public static void filterQUIPrefix(Ljava/util/Map;)Ljava/util/Map;` |
| Hook 方式 | hook `overrideTokenMap(Map,Map)`，在原方法执行后把第二个 Map（token 表）合并/覆盖为自造值；或直接 hook `getCurrentTokenMap()` 返回自造 Map |
| 预期收益 | **一处改，全 App 181 个语义色全变**：气泡（自己/对方/文字/链接）、输入栏、Tab 栏文字、图标主/次色、页面背景、品牌色 `qui_common_brand_standard` 全部走这张表 |
| 风险 | 是**整表替换**语义，必须保留原表全部 key（否则缺色会 fallback 到黑/白）；非 QUI 渲染层（Compose/adilie/kuikly/native view）可能走另一条取色路径，覆盖率不是 100%；token 表在 `assets/qui_token_config.json`，运行时解析，需要在解析后注入而不是改文件（APK 只读） |

### 2️⃣ `com.tencent.theme.SkinEngine` — 唯一「换整个皮肤根目录」的汇点 ⭐ 覆盖最广

| 项 | 内容 |
|---|---|
| 类 | `Lcom/tencent/theme/SkinEngine;`（dex `classes`，**124 个方法**） |
| 方法 | `public boolean setSkinRootPath(Landroid/content/Context;Ljava/lang/String;)Z`、`setSkinRootPath(Landroid/content/Context;Ljava/lang/String;Z)Z`、`public String getSkinRootPath()Ljava/lang/String;`、`public void notifyUIChanged(Landroid/content/Context;)V`、`public int getColor(I)I`、`public int getColorInner(I)I`、`public void updateColorState()V`、`public void reloadColor(Lcom/tencent/theme/SkinnableColorStateList;)V`、`public void initColorInterceptor(Landroid/content/res/Resources;[I;Ljava/io/File;)V`、`public void hookColorOld(Landroid/content/res/Resources;III;Ljava/io/File;)V` |
| Hook 方式 | hook `setSkinRootPath(Context,String)`（及 3 参重载），把传入路径替换为自造皮肤目录 |
| 预期收益 | 引擎会按该目录解析 `config.json` + `color/` + `drawable/` + `drawable-hdpi..xxxhdpi/`，并广播 `com.tencent.qplus.THEME_UPDATE` → **全 App 换色（不止 QUI）** |
| 风险 | 自造目录格式必须严格匹配引擎期望（引擎字面量：`SkinEngine.load.clr`、`SkinEngine.switch`、`theme_root`、`theme_simple_root`、`theme_font_root`），格式错会走 fallback；`SkinEngine` 由 `com/tencent/mobileqq/startup/step/InitSkin.initSkin(Context)` 异步初始化，hook 时机需早于首次 `setSkinRootPath`；无官方文档，逆向了目录结构才敢造 |

### 3️⃣ `com.tencent.mobileqq.activity.home.impl.TabFrameControllerImpl` — 底栏 Tab 文字色与图标构建 ⭐ 改 Tab 栏首选

| 项 | 内容 |
|---|---|
| 类 | `Lcom/tencent/mobileqq/activity/home/impl/TabFrameControllerImpl;`（dex `classes5`） |
| 方法 | `public View generateTabItem(IIIIILjava/lang/String;IIIILjava/lang/String;Ljava/lang/String;)Landroid/view/View;`（+ 2 个重载）、`public TabViewMap buildTabIcon(Landroid/content/Context;)Landroid/view/ViewMap;`、`public View buildSingleTabIcon(Ljava/lang/String;Lcom/tencent/mobileqq/app/FrameFragment;)Landroid/view/View;`、`applyTabBarTransparentIfNeeded(FrameFragment;II)V`、`generateRedTouch(Context;FrameFragment;View;String;)View` |
| Hook 方式 | hook `generateTabItem`（**按 3 参签名选重载**：`(I I I I I Ljava/lang/String; I I I I Ljava/lang/String; Ljava/lang/String;)` 那个才是带文字色的版本），返回 View 后遍历子 `TextView` 调 `setTextColor`；或直接在 `getColor(int)` 层面替换 `0x7f06130c` |
| 预期收益 | 底栏 **选中/未选文字色**在这里被运行时写入（选中色 = `color/qui_common_icon_primary` = `0x7f06130c`），布局 XML 里的默认色会被覆盖 —— 这是唯一能改到「运行时真实 Tab 文字色」的点；也可在此换 Tab 图标 drawable |
| 风险 | 方法名 `generateTabItem` 有 **3 个重载**（混淆后同名），必须按完整签名匹配否则 hook 错方法；Tab 图标是 `TabDragAnimationView`（自绘 + Lottie），换 drawable 可能与 Lottie 动画冲突；底栏整体走 `QQTabHost`/`QQTabWidget`（系统 TabHost），布局层级里还有 `QQBlurViewWrapper` 毛玻璃层 |

### 4️⃣ `android.content.res.Resources.getColor(int)` — 覆盖率最高的单点换色（虚拟派发总闸）

| 项 | 内容 |
|---|---|
| 类 | `Landroid/content/res/Resources;`（平台类，但 **QQ 自己覆写了它**） |
| 覆写类 | `Landroid/content/res/ResourcesWrapper;`（`classes41`，extends `Resources`，覆写 40+ 方法）、`Landroid/content/res/QUIResourcesWrapper;`（`classes5`）、`Landroid/content/res/QUIProfileResources;`（`classes8`）、`Landroid/content/res/GuildQUIProfileResources;`（`classes5`）、`Landroid/content/res/MixResources;`（`classes41`）、`Landroid/content/res/QZoneQUIProfileResources;` |
| Hook 方式 | hook `Resources.getColor(int)`（必要时一并 hook `getColor(int,Resources$Theme)` / `getColorStateList(int)`），按资源 id 做映射改值；或更精准地 hook `QUIResourcesWrapper.getColor(I)I` |
| 预期收益 | `Resources.getColor(int)` 在 dex 中有 **3378 个 invoke 站点 / 35 个 dex**（`getColor(int,Theme)` 另 194），`ContextCompat.getColor` 710、`ResourcesCompat.getColor` 135 都是虚拟派发到它 —— **一个 hook 覆盖全 App** |
| 风险 | **性能开销最大**（每帧可能触发数千次）；`Resources` 是 boot classloader 类，需用 `XposedBridge` 早期 hook；会同时影响系统级/第三方 SDK 的取色，容易误伤（例如把不该改的图标 tint 也改了），必须按资源 id 精确白名单 |

### 5️⃣ `com.tencent.mobileqq.vas.bubble.impl.BubbleTextColorManagerImpl` — 气泡文字色

| 项 | 内容 |
|---|---|
| 类 | `Lcom/tencent/mobileqq/vas/bubble/impl/BubbleTextColorManagerImpl;`（dex `classes8`）；接口 `Lcom/tencent/mobileqq/vas/bubble/IBubbleTextColorManager;`（`classes6`） |
| 方法 | `public int calculateTextColor(II)I`、`public int calculateTransparentBubbleTextColor(String;I;Lcom/tencent/mobileqq/aio/msg/AIOMsgItem;)I`、`public boolean isTransparentBitmap(String;)Z`、`public int getChatBgMainPixel(String;)I`、`public boolean isCloseColor(II)Z`、`public int constrain(III)I`、`public int convHSLToColor([F)I` |
| Hook 方式 | hook `calculateTextColor(int,int)` 返回值，或 hook `calculateTransparentBubbleTextColor(...)` 强制返回指定色 |
| 预期收益 | 气泡内文字色会根据聊天背景主色动态算（贴图气泡会变白/变黑），hook 后可**强制气泡文字为固定色**，解决"自定义背景导致文字看不清" |
| 风险 | **只能改文字色，改不了气泡背景色和圆角**；`BubbleTextColorManagerImpl` 只负责「文字色」一件事，覆盖面有限 |

> **补充候选（不在 Top5 但值得记）**：`com.tencent.mobileqq.vas.theme.BusinessTintManager.preferThemePackageColor(String)Z`（dex `classes`）—— 读取服务端下发开关 `vas_theme_effect_night_prefer_package_color`（真机 MMKV `united_config_mmkv_2445076301` 中已下发，id 100529）。hook 返回 `true` 即可让**夜间模式优先使用主题包配色而非内置夜间色**，是现成的「换肤开关」。置信度：高（开关与读取点实证）。

---

## 二、Q1 聊天气泡视图

### 2.1 结论

1. **气泡背景不是自绘 Canvas，而是 shape drawable 资源 + 颜色 token。** `Canvas.drawRoundRect` 在整个 `com/tencent/**` 下 **零命中**（全库仅 `androidx/cardview/widget/RoundRectDrawableWithShadow$RoundRectHelper`、`CardViewApi17Impl$1`、`CardViewBaseImpl$1`）。置信度：**高**。
2. **气泡圆角是硬编码在 shape XML 里的**，**不能通过 token/主题改**。置信度：**高**。
3. **自己（host）与对方（guest）用不同的颜色 token**：自己侧 `qui_common_bubble_host_top` / `_host_bottom`（上下两色），对方侧 `qui_common_bubble_guest` / `_guest_secondary`。置信度：**中高**（资源与 token 表实证确凿；未在 dex 中定位到把这两组 color 填进 drawable 的那个具体类）。
4. **未找到「左右圆角不同」的文字气泡实现**。`setSharpCornerCor([F)V` 属于**图片缩略图**气泡（`BubbleImageView`），不是文字气泡。置信度：**高（未找到）**。
5. 聊天文字本体是 **TextView**，背景由外层 FrameLayout 承载。置信度：**高**。

### 2.2 资源级硬证据（APK 内解码 `r/**/*.xml`）

> 资源**文件名**被混淆成 `r/<字母>/<名字>.xml`，但**资源名是真名**（aapt2 dump 里 `resource 0x7f083ef3 drawable/qui_common_bubble_guest_bg` 下一行 `() "r/g/qui_common_bubble_guest_bg.xml"`）。

| 资源 | id | 解码内容 |
|---|---|---|
| `drawable/qui_common_bubble_guest_bg` | `0x7f083ef3` | `<shape><solid android:color="@0x7F0612DD"/></shape>`（纯色矩形，**无 corners**） |
| `drawable/qui_common_bubble_guest_secondary_bg_corner_8` | `0x7f083ef4` | `<shape><corners android:radius="8px"/><solid android:color="@0x7F0612DE"/></shape>` → **8px 圆角硬编码** |
| `drawable/brs` | `0x7f080518` | selector：pressed→`@0x7F080519`，default→`@0x7F083EF4` |
| `drawable/brx` | `0x7f080519` | layer-list 两层 shape，各 `corners radius=8px`，solid = `@0x7F0612DE` / `@0x7F061316` |
| `drawable/bk1` | `0x7f08040e` | selector：`corners radius=13px`，solid `@0x7F0612E7`(host_top)，pressed 时 `#7FFFFFFF` |
| `drawable/bu7` / `drawable/bu8` | `0x7f08052e` / `0x7f08052f` | layer-list，shape solid `@0x7F0612E7` + `corners radius=@0x7F070703`（**dimen 引用**） |
| `drawable/qui_common_bubble_blue_bg` | `0x7f083ef2` | `<bitmap android:src="@0x7F080B08" android:tint="@0x7F0612DC"/>` |
| **`layout/az4`** | `0x7f0d0242` | FrameLayout `background=@0x7F083EF3`(guest_bg)，内含 TextView `textColor=@0x7F0612E0`(guest_text_primary)、第二个 TextView `textColor=@0x7F0612E1`(guest_text_secondary)、FrameLayout `background=@0x7F083F29`、ImageView `src=@0x7F0804EA` → **这是「对方气泡」布局** |

**引用扫描**（对 25306 个 `r/**/*.xml` 二进制搜资源 id）：只有 `r/i/az4.xml` 引用 `drawable/qui_common_bubble_guest_bg`；`drawable/brx` 只被 `r/g/brs.xml` 引用；**`drawable/brs` / `bu7` / `bu8` / `bk1` 在任何 XML 里都没被引用** → 它们由**代码动态 `setBackgroundResource(R 常量)`** 使用（`R` 常量编译期内联，所以 dex 字符串里搜不到 `qui_common_bubble_guest_bg`，grep 计数 **0**）。

**颜色 token 与资源 id 对应**：

| color 资源 | id |
|---|---|
| `color/qui_common_bubble_guest` | `0x7f0612dd` |
| `color/qui_common_bubble_guest_secondary` | `0x7f0612de` |
| `color/qui_common_bubble_guest_text` | `0x7f0612df` |
| `color/qui_common_bubble_guest_text_primary` | `0x7f0612e0` |
| `color/qui_common_bubble_guest_text_secondary` | `0x7f0612e1` |
| `color/qui_common_bubble_host_bottom` | `0x7f0612e2` |
| `color/qui_common_bubble_host_text` | `0x7f0612e3` |
| `color/qui_common_bubble_host_text_link` | `0x7f0612e4` |
| `color/qui_common_bubble_host_text_primary` | `0x7f0612e5` |
| `color/qui_common_bubble_host_text_secondary` | `0x7f0612e6` |
| `color/qui_common_bubble_host_top` | `0x7f0612e7` |

### 2.3 `assets/qui_token_config.json` 里的气泡色（原文）

APK 内 `assets/qui_token_config.json`（45722 字节）顶层 6 个模式：

| 模式 key | desc | color 条数 |
|---|---|---|
| `"1001"` | `默认模式` | 181 |
| `"1002"` | `夜间模式` | 181 |
| `"1"` | `白金主题配置` | 115 |
| `"2"` | `黑金主题配置` | 115 |
| `"3"` | `白紫主题配置` | 115 |
| `"4"` | `黑紫主题配置` | 115 |

气泡相关 token 值（原文摘录）：

```
1001(默认):  qui_common_bubble_host_top       #0099FF
             qui_common_bubble_host_bottom    #0099FF
             qui_common_bubble_guest          #FFFFFF
             qui_common_bubble_guest_secondary#CCFFFFFF
             qui_common_bubble_host_text_primary  #FFFFFF
             qui_common_bubble_host_text_secondary#CCFFFFFF
             qui_common_bubble_guest_text_primary #1A1C1E
             qui_common_bubble_guest_text_secondary#909094
             qui_common_bubble_host_text_link #FFFFFF
1002(夜间):  qui_common_bubble_host_top/bottom #242628
             qui_common_bubble_guest           #242628
             qui_common_bubble_guest_secondary #CC242628
             qui_common_bubble_host_text_primary #F0F0F4
             qui_common_bubble_guest_text_primary #F0F0F4
             qui_common_bubble_host_text_link  #7A95CC
主题"1":     qui_common_bubble_guest.xml      #FFFFF8F3
             qui_common_bubble_host_top.xml    #FFBB9F6D
```

> 主题包（1/2/3/4）的键名带 `.xml` 后缀 —— 因为它们映射到 drawable 文件而非纯色（见 `assets/qui_token_mapping.json`）。

**同表还有全 App 级 token**，例：`qui_common_brand_standard #0099FF`、`qui_common_text_primary #E6000000`、`qui_common_text_tabbar_primary`、`qui_common_icon_primary #1A1A1A`、`qui_common_icon_secondary #929296`、`qui_common_bg_bottom_standard`。→ **这就是一张「全 App 配色 token 表」，是「统一改色」的天然抓手。** 置信度：**高**。

### 2.4 相关类

```
Lcom/tencent/qqnt/aio/widget/AIOMsgTextView;          (dex classes4, extends SelectableTextView)
    M onDraw(Landroid/graphics/Canvas;)V
    M onMeasure(II)V
    M setTextDrawable(Lcom/tencent/mobileqq/vas/font/a;Ljava/lang/CharSequence;)V
    M setText(Ljava/lang/CharSequence;Landroid/widget/TextView$BufferType;)V
    M g0()Lcom/tencent/mobileqq/vas/font/a;
    M f0(Ljava/lang/CharSequence;)V
  同族: Lcom/tencent/qqnt/aio/widget/AIOMsgFasterTextView;  (dex classes8, extends SelectableFasterTextView)

Lcom/tencent/mobileqq/vas/bubble/impl/BubbleTextColorManagerImpl;   (dex classes8)
    M calculateTextColor(II)I
    M calculateTransparentBubbleTextColor(Ljava/lang/String;ILcom/tencent/mobileqq/aio/msg/AIOMsgItem;)I
    M isTransparentBitmap(Ljava/lang/String;)Z
    M getChatBgMainPixel(Ljava/lang/String;)I
    M saveChatBgMainPixel(Ljava/lang/String;)V
    M saveNativeAllChatBgMainPixel(Ljava/lang/String;)V
    M saveBubbleIsTransparent(Ljava/lang/String;Ljava/lang/String;)V
    M isCloseColor(II)Z
    M constrain(III)I
    M convHSLToColor([F)I
    M checkMd5AndClearMMkv()V
  接口: Lcom/tencent/mobileqq/vas/bubble/IBubbleTextColorManager;  (dex classes6)

Lcom/tencent/mobileqq/activity/aio/vasbubble/BubbleTextColorManage;  (dex classes3)
    M a(...)Lcom/tencent/mobileqq/activity/aio/vasbubble/a;
    M b(...;Ljava/lang/String;)V
    M c()...
    M d(II)Z
    M e(Ljava/lang/String;Ljava/lang/String;)V
    M f()V

Lcom/tencent/mobileqq/guide/QUICustomGradientBubbleView;   (dex classes17, extends FrameLayout)
    M onDraw(Landroid/graphics/Canvas;)V
    M setBubbleColor(I)V
    M setArrowOffsetX(I)V / setArrowOffsetY(I)V / setArrowPosition(I)V
    M setEnableBound(Z)V / setEnableShadow(Z)V
    M b()Landroid/graphics/Path;
    M c()I
  → QQ 里确实存在「自绘渐变气泡」类，但它是【引导/说明气泡】，不是聊天消息气泡。

Lcom/tencent/qqnt/aio/widget/BubbleImageView;    (dex classes17, extends ChatThumbView)
    M setSharpCornerCor([F)V     ← 各角不同圆角（图片气泡专用）
    M setRadius(F) / setRadiusTop(F) / setRadiusBottom(F)
    M setColorMask(I) / setSend(Z) / setShowEdge(Z)
  同构旧类: Lcom/tencent/mobileqq/widget/BubbleImageView;   Lcom/tencent/mobileqq/widget/CircleBubbleImageView;

Lcom/tencent/mobileqq/activity/aio/item/PttThemeBaseView;   (dex classes17, extends View)
    M onDraw(Landroid/graphics/Canvas;)V
    M setThemeColor(I)V
```

### 2.5 Q1 复现命令

```bash
# 1) 确认 com/tencent 下无 drawRoundRect
grep -c 'drawRoundRect' /tmp/qqwork/all.classes.txt
grep -n 'drawRoundRect' /tmp/qqwork/all.classes.txt | grep -i 'com/tencent'   # → 0 行

# 2) 气泡类清单
grep -nE 'CLASS L(com/tencent/(qqnt/)?aio/widget/(AIOMsgTextView|BubbleImageView)|com/tencent/mobileqq/(vas/bubble|activity/aio/vasbubble))' /tmp/qqwork/all.classes.txt

# 3) 气泡资源（aapt2 dump）
grep -n 'drawable/qui_common_bubble' /home/haper/Documents/deepseek-harness/qqmoremd/.apk/qq_resources.txt
grep -n 'color/qui_common_bubble'  /home/haper/Documents/deepseek-harness/qqmoremd/.apk/qq_resources.txt

# 4) 解码 shape XML（本工程自写工具）
python3 /tmp/qqwork/axml.py /home/haper/Documents/deepseek-harness/qqmoremd/.apk/qq-9.3.85.apk \
  r/g/qui_common_bubble_guest_bg.xml r/g/qui_common_bubble_guest_secondary_bg_corner_8.xml \
  r/g/bk1.xml r/g/bu7.xml r/g/bu8.xml r/i/az4.xml

# 5) token 表
python3 -c "import zipfile;z=zipfile.ZipFile('/home/haper/Documents/deepseek-harness/qqmoremd/.apk/qq-9.3.85.apk');print(z.read('assets/qui_token_config.json').decode()[:2000])"
```

---

## 三、Q2 主题 / 皮肤系统

### 3.1 `com.tencent.mobileqq.app.ThemeHandler` 结构

**存在**，dex `classes`，`extends Lcom/tencent/mobileqq/app/BusinessHandler;`：

```
Lcom/tencent/mobileqq/app/ThemeHandler;   (dex classes)
    <clinit>
    <init>(QQAppInterface)
    M handleAppMode(Lcom/tencent/vas/qqtheme/model/AppMode;)
    M handleDIYTheme(Lij4/b;)
    M observerClass()
    M onReceive(...)
    M sendThemeAuth()
    M sendThemeVersionCheck(...)
    M P2/Q2/R2/S2/V2/X2/Z2/a3/b3/c3/e3/f3/g3/T2/U2/W2/Y2/d3   ← 混淆方法
  内部类:
    ThemeHandler$1 / $2 / $3            (均 implements Runnable, M run()V)
    ThemeHandler$a                        (含 M onQueryItemVer(...))
    ThemeHandler$MyThemeSwitchCallback    (extends Lcom/tencent/mobileqq/vas/theme/ThemeSwitchCallback,
                                           M beforeSwitch(Lcom/tencent/mobileqq/vas/theme/api/ThemeLocator;)Z)
```

关联实现：
- `Lcom/tencent/mobileqq/vas/theme/api/IThemeHandler;`（6 个方法）
- `Lcom/tencent/mobileqq/vas/theme/api/impl/ThemeHandlerImpl;` + `$a`：
  `getThemeHandler()Lcom/tencent/mobileqq/app/ThemeHandler;`、`fetchAppMode(Function2)V`、`handleAppMode(AppMode)V`、`handleDIYTheme(Lij4/b;)V`、`isNeedAuth()Ljava/util/concurrent/atomic/AtomicBoolean;`、`sendThemeAuth()V`、`sendThemeVersionCheck(String,String,Z)V`
- `Lcom/tencent/mobileqq/vas/theme/api/impl/ThemeSwitcherImpl;`

置信度：**高**。

### 3.2 `com.tencent.mobileqq.vas.manager.api.impl.ThemeSwitchManagerImpl` 结构

**存在**，dex `classes`。**它本质是「主题切换动画 + 截屏」管理器，不是配色核心** —— 想改颜色不要 hook 它。

```
Lcom/tencent/mobileqq/vas/manager/api/impl/ThemeSwitchManagerImpl;
    M doScreenShot()V / doScreenShot(Landroid/app/Activity;)V / doScreenShot(Z)V
    M doScreenShotByDrawingCache(Activity;View)V
    M doScreenShotByPixelCopy(Activity;View)V
    M drawImgOnRootView(Activity;Bitmap;View)V
    M drawImgOnRootViewDirect(Activity;Bitmap;View)V
    M getScreenShotView(Activity;)Landroid/view/View;
    M getColorFilterForIcon(Activity;)Ljava/lang/Integer;
    M openSwitchDialog(Activity)V / dismissSwitchDialog()V
    M addLoadingView(Activity;RelativeLayout)V
    M initPagView(Lcom/tencent/mobileqq/vas/ui/VasPagView;)Z
    M addPagListener(Lorg/libpag/PAGView;)V
    M playVipThemeAnimation(View)V
    M resetAnimation()V / destroyScreenShot()V
    M getIsEnableAnimate(Bundle)Z
    M getManagerName()Ljava/lang/String;
    M getstyleCallBack()Lcom/tencent/mobileqq/vas/theme/diy/ThemeDiyStyleLogic$StyleCallBack;
    M setstyleCallBack(...)
    M onPostThemeChanged()V / onDestroy()V
    M clearOnErr(I)V
  内部类: $1(Runnable) $a(AnimationListener) $b/$c(invoke) $d(PAGView回调) $e(extends Landroid/os/Handler) $4$1(Runnable)
接口:
Lcom/tencent/mobileqq/vas/manager/api/IThemeSwitchManager;
    clearOnErr(I)V, doScreenShot()V/(Activity)V/(Z)V, getIsEnableAnimate(Bundle)Z,
    getstyleCallBack()..., onPostThemeChanged()V, openSwitchDialog(Activity)V, setstyleCallBack(...)
```

置信度：**高**。

### 3.3 `com.tencent.mobileqq.theme.ThemeConstants` 关键字段

**存在**，dex `classes`，**只有 `<clinit>()V`**（常量全在静态初始化里，字段值需运行时反射才能拿到）。

**与「美化」最相关的字段**（全部 `static final`）：

| 字段 | 用途推测 | 置信度 |
|---|---|---|
| `KEY_SIMPLE_UI_PREF` / `KEY_SIMPLE_UI_PREF_828` / `KEY_SIMPLE_UI_PREF_NEW` | 简洁 UI 偏好 SP key —— **最可能直接改值实现换肤** | 中 |
| `KEY_SIMPLE_UI_SWITCH` / `KEY_SIMPLE_NO_NIGHT_UI_828` / `KEY_SIMPLE_NO_NIGHT_UI_NEW` | 简洁 UI 开关 / 夜间屏蔽 | 中 |
| `KEY_SIMPLE_THEME_ID` | 简洁主题 id | 中 |
| `THEME_PATH` / `DEFAULT_THEME_ID` / `LOCAL_THEME_ID` / `DIY_THEME_ID` | 主题 id 与路径 | 中 |
| `THEME_ID_NIGHTMODE` / `THEME_ID_NIGHTMODE_SIMPLE` / `THEME_ID_WHITEMODE` / `THEME_ID_SIMPLE_SPEC` | 内置主题 id 常量 | 中 |
| `THEME_KEY_CURRENT_THEME_ID` / `THEME_KEY_CURRENT_THEME_VERSION` / `THEME_KEY_USER_DOWNLOAD` / `THEME_KEY_USER_SWITCH_TIMES` | 当前主题状态（MMKV/SP key） | 中 |
| `THEME_SHARED_PREFERENCES` / `MMKV_THEME_MMAP_FILE` | 存储位置 | 中 |
| `THEME_TYPE` / `THEME_TYPE_ANIMATE` / `THEME_TYPE_EFFECT` / `THEME_TYPE_FROM_SERVER` | 主题类型 | 中 |
| `THEME_STATUS` / `THEME_STATUS_COMPLETE` / `_DOWNLOAD_END` / `_DOWNLOAD_NONE` / `_DOWNLOAD_PAUSE` / `_DOWNLOAD_PROGRESS` | 下载状态 | 中 |
| `KEY_THEME` / `THEME_URL` / `THEME_VERSION` / `THEME_SIZE` / `THEME_SET_TIME_KEY` | 主题包元信息 | 中 |
| `DIY_STYLE_START` / `DIY_STYLE_END` / `DIY_THEME_VERSION` / `DIY_ASSETS_EMPTY` | DIY 主题 | 中 |
| `BUNDLE_KEY_DYNAMIC_*` / `BUNDLE_KEY_PAGE_*` | 动态主题（Dynamic）bundle | 低 |
| `CMD_THEME_AUTH` / `CMD_REQ_GET_0X5EB_FOR_THEME` | 主题鉴权 | 低 |
| `ANIMATE_BG_AIO` / `_CONVERSATION` / `_DRAWER` / `ANIMATE_TAB_*`（CALL/CONTACTS/CONVERSATION/FLASH_SHOW/GUILD/LEBA/NOW/QCIRCLE/SEE） | 动效主题背景 | 低 |
| `KEY_ENABLE_NEW_HEADER_RES` / `KEY_ENABLE_SKIN_CACHE_REPAIR` / `KEY_ENABLE_FIX_FONT_REFRESH` / `KEY_ENABLE_TOOL_SYNC` | 功能开关 | 低 |
| `WEEK_KEY_INDEX` / `WEEK_KEY_SERIES_ID` / `WEEK_KEY_THEME_ARRAY` / `WEEK_KEY_THEME_LENGTH` / `WEEK_KEY_THEME_START_TIME` | 周期主题 | 低 |

> 注：字段**名字**来自 dex 字节，**字段值（字面量）未取到**，因此「改哪个 key 能换肤」尚未验证 —— 标 **中/低**。

### 3.4 ⭐ 主题色到底怎么应用的？—— **不走 `setTheme` / `applyStyle`**

**结论：QQ 皮肤色不走 `Activity.setTheme(...)` / `Resources.Theme.applyStyle`，而是「按 resource id 现读原始 XML/JSON」+ 在 `Resources` 取色层拦截。** 置信度：**高**。

证据：
- `applyTheme(Resources$Theme)V` 在全库 **13 处，全部属于 `androidx/appcompat` 与 `androidx/vectordrawable`，QQ 业务 0 处**。
- `Activity.setTheme` 37 处 / `Theme.applyStyle` 21 处，**业务侧仅框架 chrome**：`QBaseActivityWrapper.setTheme/initializeTheme`、`CompatPublicActivity.setTheme()V`、`GuildContextWrapper.setTheme(I)V`、`XWebContextWrapper.setTheme(I)V`、`PluginContext.createTheme`、`APPluginContext.getSelfTheme`。
- `onThemeChanged()V` 127 处 —— 是**通知扇出**（改完后通知刷新），不是应用点。
- 真正的应用点：
  - `SkinEngine.createColorIntercepter(...)` / `initColorInterceptor(Resources;[I;File;)V` / `hookColorOld(Resources;III;File;)V` —— **在 `Resources` 取色层拦截**（内部字段 `mResourcesImpl` / `mALDC` / `mColorStateList`）。
  - `SkinEngine.getXml` / `grabColorFile(Resources;String;)String` / `ResourcesFactory.createColorStateListFromXmlFile` —— 按 resource id 现读原始 XML。
  - `ThemeConfigParser.parseXmlColor(String;I)I` / `parseConfigFromXml(String;String;)Ljava/util/List;` / `SimpleTintManager.parseXmlColor(String;I)I` —— 现读 XML。
  - `TintManager.overrideColor(JSONObject;String;String;String;String;)String` —— **JSON 覆盖层**（用 `org.json.JSONObject`）。
  - `ThemeConfigParser.parseJSONObject2Map(JSONObject;Map;)V`、`getQUIExtraMap(Context;)Map;`。

> **这也解释了为什么「自己读 XML/JSON」比「setTheme」更值得 hook**：改 JSON token 表比改 `Resources.Theme` 有效得多。

### 3.5 ⭐「统一设置所有颜色」的入口方法

**存在，且不止一个**，按粒度排列：

| 粒度 | 类 + 方法 | 说明 | 置信度 |
|---|---|---|---|
| **整表** | `com.tencent.mobileqq.vas.theme.api.QUIUtil.overrideTokenMap(Map,Map)V` + `parseHashMap(JSONObject)Map` + `getCurrentTokenMap()Map` | QUI token 整表读写 | 高 |
| **整表（新 SDK）** | `com.tencent.mobileqq.vas.theme.TokenEngine.switchTheme(String)V` → `refreshUIInfo(String)V` → `refreshToLocalTheme(Z)V` / `refreshToOtherTheme(String)V` | 新版 Token 层总入口 | 高 |
| **整表（皮肤引擎）** | `com.tencent.theme.SkinEngine.setSkinRootPath(Context,String)Z` | 换整包皮肤目录 | 高 |
| **整表（启动应用）** | `com.tencent.mobileqq.vas.theme.api.ThemeUtil.initTheme(Lmqq/app/AppRuntime;)V` | 启动时按持久化主题全量应用 | 高 |
| **逐色** | `com.tencent.mobileqq.vas.theme.TokenEngine.loadColorFromThemeFile(SkinnableColorStateList,String)V`、`tintColorFromThemeConfig(SkinnableColorStateList,ThemeConfigItem)V` | 单个 colorStateList 换色 | 高 |
| **逐色** | `com.tencent.mobileqq.vas.theme.TintManager.overrideColor(JSONObject,String,String,String,String)String`、`overrideBackgroundColor`、`overrideTextColor` | JSON 覆盖层 | 高 |
| **逐色** | `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint(Paint,String,String)Z`、`needTint(String,String)Z` | 给 Paint 上 token 色 | 高 |
| **逐色（输入栏）** | `com.tencent.mobileqq.aio.input.themecompat.InputBarTokenResUtil.a(Context,Z)Drawable` / `b(Z)I` / `c()I` / `d(Context,Z)ColorStateList` | 聊天输入栏取色 | 高 |

### 3.6 主题包（vas theme）怎么加载？

**结论：不用 `AssetManager.addAssetPath`。真实机制是「ZIP → 解压 → 按磁盘路径读」。** 置信度：**高**。

- `AssetManager.addAssetPath` 在全 APK **0 处调用**；该字符串只出现在 `classes10`（Kotlin 反射元数据）和 `classes17`（Robolectric/AndroidThunk 测试桩：`"Can't get addAssetPath function."`）。
- 解压链：`ThemeSwitcher.doUnzipTheme(...)` / `unzipTheme(...)` / `unzipExtraTheme(...)` / `moveThemeDir(...)`；路径：`ThemeLocator.getZipPath(...)` / `getUnzipPath(...)` / `getBasePath(...)`；相关字面量 `'theme.'` `'.zip'` `'.cfg'` `'.effect'` `'_night'`。
- `SkinEngine.getInputStream(...)` / `grabColorFile(...)` / `grabImageFile(...)` 用 `AssetManager->open`，但读的是 **skinRoot 目录**：`config.json` + `color/` + `drawable/` + `drawable-hdpi..xxxhdpi/`。
- 颜色配置真实路径：`business_theme_config/business_config_list.xml`、`config.json`、`config_night.json`。
- DIY 主题：`com.tencent.mobileqq.vas.theme.diy.ThemeBackground.applyThemeBg(AppRuntime;View;II;String;)V`（static）/ `applyThemeBg(AppRuntime;View;I;String;)V`；`DIYThemeUtils.getDIYDrawable(Context;ResData;IIIZ)Drawable`（static）；`ThemeDiyStyleLogic.getDataDIYDir()` / `getDiyVFSPath(String)` / `getNewCustomBackgroundPath()`。
- 资源映射表 `assets/qui_token_mapping.json`（顶层 `vas` / `super` 两分区）：
  - `vas.desc` = `"增值主题qui token到增值res的映射，只支持png和bitmap格式的xml；#force表示强制映射，只用在背景图上"`
  - 例：`qui_common_bg_chat_bg.xml → chat_bg_texture.xml#force`、`qui_common_bg_nav_bottom_aio_bg.xml → skin_panel_background.png#force`、`qui_tab_bottom_nav_bg.xml → skin_bottom_bar_background_theme_version2.png#force`、`qui_common_bg_nav_aio_bg.9.png → skin_header_bar_bg.9.png`
  - `super` 分区还有 `qui_set_switch_vas_icon_white.xml → leba_setting_nor.png`
- 其它相关 assets：`assets/QQThemePkgConfig.xml`、`assets/theme_mapping.json`、`assets/theme_mapping_extra.json`、`assets/simpleTheme/146869178063473a354776bd35f03602.zip`(436948B)、`assets/skin/darkmode.skin`(318429B)、`assets/skin/version.conf`、`assets/business_theme_config/{business_config_list.xml,common_night_config.json,qui_night_config.json,guild_theme_config.json}`、`assets/qfsdarkmode/darkmode.skin`、`assets/wink_darkmode/darkmode.skin`。
- 字符串归属：`qui_token_config.json` 出现在 `classes.dex` / `classes3.dex` / `classes4.dex`；`qui_token_mapping.json` + `qui_token_res_mapping` + `qui_resources_transform_theme_id` + `qui_resources_transform_theme_path` 都在 `classes.dex`；`qui_token_theme_mode` 出现在 `classes12/13/15`（作为 kuikly URL query：`&qui_token_theme_mode=0&bottom_nav_bar_immersive=1`）。

### 3.7 主题相关类族全景（置信度：高）

```
com/tencent/mobileqq/vas/theme/api/
    QUIUtil  QUITintHelper  ThemeUtil(+ThemeInfo)  ThemeLocator  IThemeHandler
    IThemeSwitcher  IThemeSwitchCallback  IThemeEffectApi  IThemeFontAdapter  IThemeRequest
com/tencent/mobileqq/vas/theme/api/impl/
    ThemeHandlerImpl(+a)  ThemeSwitcherImpl  ThemeEffectApiImpl  ThemeFileCheckImpl
    ThemeFontAdapterImpl  ThemeRequestImpl  NormalNightModeHandlerImpl
    SimpleUIHandlerImpl  SimpleUIUtilImpl
com/tencent/mobileqq/vas/theme/
    TokenEngine  TintManager  BusinessTintManager  AbsTintManger  QUITintManager
    ThemeConfigParser  ThemeConfigItem  NightModeLogic
    blend/{MaterialTokenConfigKt, MaterialTokenHelper, MaterialTokenSkinTint, ThemeBlendParser}
    chatbg/ChatBackgroundDrawable
    diy/{DIYThemeUtils, ResData, ResSuitData(+BgSuit/StyleSuit), ThemeBackground(+8), ThemeDiyStyleLogic(+StyleCallBack)}
com/tencent/mobileqq/vas/theme/sdk/QQThemeSwitch
com/tencent/vas/qqtheme/switcher/DefaultThemeSwitcher
com/tencent/vas/qqtheme/processor/DataProcessor
com/tencent/vas/qqtheme/model/AppMode
com/tencent/mobileqq/theme/
    ThemeConstants  DarkModeManager  BottomBarStyle(enum)  EffectThemeConfig
com/tencent/theme/
    SkinEngine(124 方法)  SkinnableColorStateList  SkinData  ISkinTint  SkinEngineHandler
com/tencent/mobileqq/startup/step/InitSkin
```

`ThemeUtil`（`com/tencent/mobileqq/vas/theme/api/ThemeUtil`）关键静态方法：

```
getCurrentThemeId()Ljava/lang/String;
getUserCurrentThemeId(Lmqq/app/AppRuntime;)Ljava/lang/String;
getThemeId()Ljava/lang/String;
getThemeInfo(Landroid/content/Context;Ljava/lang/String;)Lcom/tencent/mobileqq/vas/theme/api/ThemeUtil$ThemeInfo;
getThemePreferences(Landroid/content/Context;)Landroid/content/SharedPreferences;
getUinThemePreferences(Lmqq/app/AppRuntime;)Landroid/content/SharedPreferences;
initTheme(Lmqq/app/AppRuntime;)V        ← 启动时全量应用
initQQThemeSDK()V
isInNightMode(Lmqq/app/AppRuntime;)Z
isNowThemeIsNight(Lmqq/app/AppRuntime;ZLjava/lang/String;)Z
isDefaultNightTheme()Z / isDefaultTheme()Z / isNowThemeIsDIY()Z
isDIYTheme(Ljava/lang/String;)Z / isEffectTheme(String)Z / isEffectThemeById(Context,String)Z
isNewSimpleTheme(String)Z / isIOSTheme(String)Z / isGoldenTheme()Z / isLocalNightModeTheme(String)Z
drawableTint(Landroid/content/Context;II)Landroid/graphics/drawable/Drawable;
getBgBottomStandardColorDrawable(Landroid/content/Context;)Landroid/graphics/drawable/Drawable;
currentThemeTransparentTitleBar()Z
getAnimatePathByTag / getThemeVideoFilePath / getThemeVoiceRootPath / getWeekLoopTheme
 内部类: ThemeUtil$ThemeInfo  ThemeUtil$a(BroadcastReceiver)  ThemeUtil$b(invoke)
         ThemeUtil$3(beforeSwitch/beginSwitch/onProgress/postSwitch)  ThemeUtil$4(Runnable)
```

`ThemeConfigParser`（dex `classes7`）关键方法：
`parseBusinessConfig(Context,String;)Lcom/tencent/mobileqq/vas/theme/ThemeConfigItem;`、`parseSimpleConfig(Context,String;)`、`parseConfigFromXml(String,String;)Ljava/util/List;`、`parseColor(String;I)I`、`parseColor(String;II)I`、`parseXmlColor(String;I)I`、`parseJSONObject2Map(JSONObject,Map;)V`、`parseLinkedConfig(JSONArray;)`、`parseThemeIdFromPath(String;)String;`、`getConfigPathList(Context;)`、`getFallbackThemeId(String;)`、`getQUIExtraMap(Context;)Map;`

`ThemeConfigItem`（dex `classes7`）：`getTintColorMap()Map;`、`getTintDrawableMap()Map;`、`getDefaultColor()I`、`getThemeId()String;`、`getDesc()String;`、`getLinkedConfigs()List;`、`mergeLinkedItem(...)`、`mergeSameItem(...)`、`addQUIExtraMap(Map;)V`

`InitSkin`（dex `classes`）：`initSkin(Context;)Z`、`initSkinEngine(Context;II)V`、`initSkinTinter()V`、`asynInitSkin()V`、`waitAsynInitSkin()V`、`startInitSkinEngine()V`、`parseEffectConfig()V`、`initMMKV()V`、`enableToolSync()Z`

### 3.8 `ThemeConstants` 路径提示

`com/tencent/mobileqq/theme/ThemeConstants` **存在**（dex `classes`）。
子代理另报告 `com/tencent/mobileqq/vas/theme/ThemeConstants` **不存在**（0 类）—— 两个路径不同，不要混用。

---

## 四、Q3 主界面底部 Tab 栏 / 导航

### 4.1 ⚠️ `com.tencent.mobileqq.activity.MainActivity` **不存在**

- 42 个 dex 全量扫描 **无该类描述符**。
- 真机 `cmd package resolve-activity` 确认 launcher = `com.tencent.mobileqq.activity.SplashActivity`。
- 置信度：**高**。

> 网上大量 QQ 教程写的 `MainActivity` 是旧版本（≤8.x）的类名；9.x 改为 `FrameFragment` + `TabFrame` 架构。

### 4.2 Tab 栏是系统 TabHost 还是自绘？→ **系统 TabHost 的子类**

| 类 | dex | 父类 | 说明 |
|---|---|---|---|
| `Lcom/tencent/mobileqq/widget/QQTabHost;` | `classes5` | **`android.widget.TabHost`** | 底栏宿主 |
| `Lcom/tencent/mobileqq/widget/QQTabWidget;` | `classes17` | **`android.widget.TabWidget`** | Tab 条 |
| `Lcom/tencent/mobileqq/widget/TabBarView;` | `classes26` | `android.widget.LinearLayout` | **另一套自绘 Tab 条**（其它页面用，非主界面底栏） |
| `Lcom/tencent/mobileqq/widget/TabDragAnimationView;` | `classes5` | `android.view.View` | Tab 图标（自绘 + Lottie） |

真机 `dumpsys window` 实证：`com.tencent.mobileqq.widget.QQTabHost{... 0,0-1080,2376 #1020012 android:id/tabhost}`。

`QQTabHost` 方法：`setup(Lcom/tencent/mobileqq/app/FrameFragment;)V`、`setCurrentTab(I)V` / `(IZ)V`、`clearAllTabs()V`、`draw(Canvas)`、`onMeasure(II)`、`onLayout(ZIIII)`、`a()Landroid/view/View;`（覆写 `getTabWidget`）、`setOnTabSelectionListener(Lcom/tencent/mobileqq/tab/c;)V`、`setFirstDrawTrue()V`、`setOnDrawCompleteListener(...)V`、`onTouchModeChanged(Z)V`。

`TabDragAnimationView` 方法：`setTabDrawable(IIIIIIIILjava/lang/String;Ljava/lang/String;)V`、`onDraw(Canvas)`、`draw(Canvas)`、`k(TabLottieHelper$STATE;)Drawable`、`l(TabLottieHelper$STATE;)Drawable`、`setClickAnimationDrawable(Drawable)V`、`invalidateDrawable(Drawable)V`。

`TabBarView` 方法（自绘那套）：`dispatchDraw(Canvas)`、`setSelectColor(I)V`、`setUnselectColor(I)V`、`setSelectBgRes(I)V`、`setUnSelectBgRes(I)V`、`setSelectedTab(IZ)V`/`(IZZ)V`、`setTabTitleList([Ljava/lang/String;)V`、`setTabTextSize(I)V`、`setUnderLineHeight(I)V`、`setUnderLineMargin(I)V`、`setTextPadding(IIII)V`、`setOnTabChangeListener(Lcom/tencent/mobileqq/widget/TabBarView$b;)V`。子类：`TabBarView2;`（`classes26`）、`Lcom/tencent/mobileqq/webview/swift/SwiftFragmentTabBar;`

### 4.3 底栏布局结构

- 底栏布局 = **`layout/qm`**（`r/i/qm.xml`, `0x7f0d0f6b`）：
  `QQTabHost` > `com.tencent.mobileqq.activity.recent.cur.DragFrameLayout`(id/b9o) > `FrameLayout`(android:id/tabcontent) + `com.tencent.qui.quiblurview.QQBlurViewWrapper`(54dp) + `QQTabWidget`(android:id/tabs, background=`@0x7f0854f8`, showDividers=0) + `include(layout/ati)` + ImageView
- 底栏背景 = **`drawable/skin_bottom_bar_background_theme_version2`**（`0x7f0854f8`）
- 单个 Tab 格 = **`layout/c07`**（`r/i/c07.xml`, `0x7f0d2533`）：
  `View id/kmv`(`0x7f0a91d2`, 1dp×54dp 选中条) + **`TabDragAnimationView id/j_k`**(`0x7f0a8180`) + `com.tencent.biz.qui.blend.QUIBlendTextView id/kbi`(`0x7f0a8eca`) + `com.tencent.mobileqq.quibadge.QUIBadge id/khc`(`0x7f0a9071`)

### 4.4 Tab 图标 drawable 资源名

**从 `com/tencent/mobileqq/activity/framebusiness/*` 的 InjectImpl 构造 Tab 描述符 `com.tencent.mobileqq.activity.home.impl.c`（builder `impl.c$a`）时通过 `.w()/.x()/.y()/.z()/.v()/.Q()` 取到的资源 id 反查得到：**

| Tab | QUI 系列（`qui_tab_*`） | 皮肤系列 | `.Q()` |
|---|---|---|---|
| 消息 CONVERSATION | `qui_tab_conversation_default` / `_default_pressed` / `_simple` / `_simple_pressed` / `_default_dark` | `skin_tab_icon_conversation_normal` / `_selected` / `_normal_simple` / `_selected_simple` | `drawable/skin_tab_icon_1` |
| 联系人 CONTACT | `qui_tab_contact_default` / `_default_pressed` / `_simple` / `_simple_pressed` / `_default_dark` | `skin_tab_icon_contact_normal_simple` / `_selected_simple` | `drawable/skin_tab_icon_2` |
| 频道 GUILD | `qui_tab_guild_default` / `_default_pressed` / `_simple` / `_simple_pressed` / `_default_dark` | `skin_tab_icon_guild_normal_simple` / `_selected_simple` | `drawable/skin_tab_icon_5` |
| 动态 QZONE/LEBA | `qui_tab_activity_default` / `_default_pressed` / `_simple` / `_simple_pressed` / `_default_dark` | — | `drawable/skin_tab_icon_4` |
| 我 ME | `qui_tab_me_*` | — | — |
| 元梦营地 META_DREAM | `qui_tab_meta_dream_*` | — | — |
| 小Q AI_ASSISTANT | `qui_tab_ai_assistant_default_tint` / `_default_pressed_tint` / `_default_dark` | — | — |

其它：`qui_tab_small_world_*`、`qui_tab_new_btm_small_world_*`、`qui_tab_qqai_normal` / `qui_tab_qqai_press`、`drawable/qui_tab_bottom_nav_bg`(`0x7f08446a`)、`drawable/skin_tab_icon_1..5(_selected)`。

命名规律：`<tab>_<variant>`，`variant ∈ {default, default_dark, default_pressed, simple, simple_dark, simple_pressed, vas, tint}`。
「`_default`=实心选中 / `_simple`=线框未选 / `_pressed`=按下 / `_dark`=暗色」这个对应关系 **置信度：中**。

### 4.5 Tab 文字与文字色

| 项 | 值 |
|---|---|
| 文案资源 | 消息 `string/c76`(`0x7f122614`)、联系人 `string/c75`(`0x7f122613`)、动态 `string/c77`(`0x7f122618`)、频道 `string/yus`(`0x7f121915`)、我 `string/0xd`(`0x7f12265c`)、元梦营地 `string/0yy`(`0x7f1226a6`)、小Q `string/v8v`(`0x7f1203a7`) |
| 取文案 | `com.tencent.mobileqq.app.HardCodeUtil.qqStr(I)` |
| **选中文字色** | **`color/qui_common_icon_primary`** = `0x7f06130c`（**运行时写入**） |
| 布局默认色 | `color/ai1` = `0x7f06186b`（被运行时覆盖） |
| **写入点** | `TabFrameControllerImpl.generateTabItem(IIIIILjava/lang/String;IIIILjava/lang/String;Ljava/lang/String;)Landroid/view/View;` |

dexdump 片段（子代理 B 提取）：`00ca: const v4 // #7f06130c` → `00cd getColor` → `00d1 TextView.setTextColor`。

> `QQTabHost` / `QQTabWidget` **自身没有任何设色代码**（已 grep 确认），所以要改 Tab 文字色只有 `generateTabItem` 这一个入口。

### 4.6 真机现状

- 当前 4 个 Tab = **消息 / 频道 / 联系人 / 动态**（不是「空间 / 我的」）。
- `uiautomator dump`：`text="消息" resource-id="com.tencent.mobileqq:id/kbi" selected="true"`。
- 截图：`/tmp/qqwork/shot.png` (1080×2376)。
- `IVasApngUtilApi.updateIsDefaultTheme()`（QRoute）返回 true 时，`generateTabItem` 会把默认/线框图标 id 置 `-1` → 只画 Lottie。（置信度：中）

---

## 五、Q4 会话列表 cell

### 5.1 架构（`com.tencent.qqnt.chats` 包，不是 `mobileqq.chatlist`）

| 角色 | 类 | dex |
|---|---|---|
| Adapter | `Lcom/tencent/qqnt/chats/core/adapter/ChatsListAdapter;`（extends `androidx.recyclerview.widget.ListAdapter`） | `classes5` |
| ViewHolder | `Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemHolder;`（基类 `holder.b` extends `RecyclerView$ViewHolder`） | `classes3` |
| **行 View** | **`Lcom/tencent/qqnt/chats/kit/x2k/ChatRecentContactItemLayout;`** —— **整行 UI 由代码 `new` + `addView` 构建，APK 内没有对应 XML 布局** | `classes3` |
| 头像容器 | `Lcom/tencent/qqnt/chats/view/widget/DefaultRecentAvatarView;`（extends FrameLayout） | `classes3` |
| 圆角框 | `Lcom/tencent/qqnt/chats/view/widget/RoundFrameLayout;`（extends FrameLayout，**自绘**） | `classes4` |
| 头像描边 | `Lcom/tencent/qqnt/chats/view/widget/HollowOutAvatarFrameLayout;` | `classes3` |
| 未读气泡 | `Lcom/tencent/qqnt/chats/view/RollingTextView;`（**extends `com.tencent.mobileqq.quibadge.QUIBadge`**）→ 子类 `RecentRollingTextView;` | `classes3` |
| 构建器 | `Lcom/tencent/qqnt/chats/core/adapter/builder/CommonRecentItemBuilder;`（extends `builder/a`）→ 子类 `GuildRecentItemBuilder;` | `classes3` |
| 列表容器 | `Lcom/tencent/qqnt/chats/view/ClipSkinnableRecycleView;`（layout `r/i/cnx.xml` = `layout/cnx`） | — |
| 列表背景 | `Lcom/tencent/mobileqq/activity/home/view/ListViewBackgroundView;`（extends View，id `0x7f0a4510`=id/vg9，layout `r/i/ik.xml`=`layout/ik`） | `classes4` |
| 折叠行 | `ChatsFoldItemHolder;` / `TopFoldItemHolder;` / `TopFoldBarView;` / `ChatsFoldBarView;` | `classes25` |
| 右侧扩展 | `Lcom/tencent/qqnt/chats/core/adapter/holder/RecentContactItemRightLayout;`（extends RelativeLayout） | `classes3` |

### 5.2 是否自绘？→ **不是 onDraw，是可插拔的 `IBackgroundProcessor`**

```
com/tencent/qqnt/chats/core/itempart/background/a;.a(itemdata/j, RecentContactItemHolder)V
  → holder.u() → holder/i → .b()(RelativeLayout)
  → com/tencent/qqnt/chats/utils/c;.c(View,item)
  → 逐个 com/tencent/qqnt/chats/inject/background/a;.a(item,View)
```
更新入口（`CommonRecentItemBuilder` 的 StopWatch 标签）：`updateAvatar` / `updateTitle` / `updateSummary` / `updateTime` / `updateUnread` / `updateBackground` / `updateSelect` / `updateContent` → `itempart/{avatar,title,summary,time,background}/a`。

`RecentContactItemHolder` 方法：`g(itemdata/b;)V`、`m(itemdata/b;List;)V`、`n()V`、`onRecycled()V`、`s(builder/a;itemdata/j;I)V`、`t(View;I;itemdata/b;)V`、`u()Lcom/tencent/qqnt/chats/core/adapter/holder/i;`、`v()Litemdata/b;`、`w(Z)V`。

`holder/i` 构造参数即 cell 控件清单（15 个）：
`RollingTextView, ImageView, SingleLineTextView, ImageView, View, Lrs3/a;, SwipeMenuLayout, SwipeMenuLayout, RelativeLayout, ImageView, RelativeLayout, LinearLayoutCompat, View, Lcom/tencent/qqnt/chats/view/widget/RoundFrameLayout`；访问器 `a()..q(Z)V`。

### 5.3 头像占位图与分割线的取色方式

**头像占位图：未找到具体 drawable 名（置信度：低）**
- `DefaultRecentAvatarView` 构造只创建 `RoundRectImageView`（尺寸取 `IRecentAvatarApi.getRecentAvatarSize(Context)`）+ 角标 ImageView，**不设默认头像图**。
- 实际占位是**程序化骨架屏**：`com.tencent.biz.qui.quishimmer.view.QUIShimmerImageView`（由 `RecentAvatarViewWrapper.h()/i()` 创建）。
- 唯一候选 `drawable/qui_avatar`(`0x7f083d8c`, `r/b/qui_avatar.png`) —— **仅低置信度线索，未证实**。

**分割线：未找到 —— 结论是这个列表根本没有分割线（置信度：高）**
5 条独立证据：
1. `com/tencent/qqnt/chats/**` 包内唯一的 `onDraw` 属于三方容器 `com/tencent/qqnt/chats/core/ui/third/e$b`；
2. 没有 `qqnt` 包下的 `RecyclerView$ItemDecoration` 子类；
3. 资源表里没有对应的 divider 资源名；
4. 行布局是代码搭的，里面没有 divider View；
5. 真机截图里 5 条会话之间只有空白。

**列表背景取色（有实证，置信度：高）**
`ListViewBackgroundView.H(F)V` 里按 `QQTheme.isVasTheme()` 分支 `setBackground`：
- 普通主题 → **`drawable/qui_common_fill_light_primary_bg`**（`0x7f083f12`）
- VAS 主题 → **`drawable/bg_texture_theme_version2`**（`0x7f080759`）
其 `draw(Canvas)` 只在 VAS 主题下 `clipRect(dimen/c7f 72dp)`，不画线。

**行内取色（有实证）**
- 标题色 = `color/qui_common_text_primary`（`0x7f061334`）（旧布局 `layout/cj5` `0x7f0d036a` / `layout/e66` `0x7f0d0d0b`：`com.tencent.qqnt.classadapter.SingleLineTextView` id/title textColor=@0x7f061334）
- 新消息气泡底 = `drawable/skin_tips_newmessage`（`0x7f0856a2`）（`RollingTextView` id/5g4 background，置信度：中）

**容器链（真机）**：
`QQTabHost` > `com.tencent.mobileqq.activity.recent.DrawerFrame` > `DragFrameLayout` > `android:id/tabcontent` > `com.tencent.mobileqq.ui.ConversationContainer`(id/root) > `ListViewBackgroundView`(id/vg9) + FrameLayout(id/vvx) > `HongBaoSmartRefreshLayout`(id/1hi) > `ClipSkinnableRecycleView`(id `0x7f0a1296`=id/oc3)

---

## 六、Q5 取色入口统计

### 6.1 计数（42 dex 全量 invoke 站点重建，非字符串计数）

| 入口 | method_id 条目 | 覆盖 dex | **invoke 调用点数** |
|---|---|---|---|
| `Landroid/content/res/Resources;->getColor` | 59 | 35 | **3572**（`getColor(I)` 3378 + `getColor(I,Resources$Theme)` 194） |
| `Landroid/content/res/Resources;->getDrawable` | 59 | 37 | 798（`(I)` 733 + `(I,Theme)` 65） |
| `Landroidx/core/content/res/ContextCompat;->getColor` | 32 | 32 | 710 |
| `Landroid/content/res/Resources;->getColorStateList` | 50 | 31 | 565（`(I)` 450 + `(I,Theme)` 115） |
| `Landroid/content/res/Resources;->getIdentifier` | 35 | 35 | 358（签名 `(String;String;String;)`） |
| `Landroid/content/res/TypedArray;->getColor` | 25 | 25 | 342（签名 `(II)`） |
| `Landroid/content/Context;->getTheme` | 30 | — | 204 |
| `Landroidx/core/content/res/ContextCompat;->getColorStateList` | 22 | 22 | 164（签名 `(Context;I)`） |
| `Landroidx/core/content/res/ResourcesCompat;->getColor` | 20 | 20 | 135（签名 `(Resources;I;Resources$Theme;)`） |
| `Landroid/content/res/TypedArray;->getColorStateList` | 12 | 12 | 44（签名 `(I)`） |
| `Landroidx/core/content/res/ResourcesCompat;->getColorStateList` | 12 | 12 | 32（签名 `(Resources;I;Resources$Theme;)`） |
| **`Landroid/content/res/Resources;->getTheme`** | **0** | **0** | **0 —— 平台这个方法根本不存在** |

`Resources.getColor(int)` 每 dex 分布（前 9）：`classes23` 319、`classes35` 300、`classes17` 259、`classes25` 185、`classes13` 183、`classes33` 182、`classes34` 179、`classes32` 176。

> **覆盖率最高的单点 = 平台 `Resources.getColor(int)`**（3378 处 / 35 dex），因为 `ContextCompat.getColor`(710)、`ResourcesCompat.getColor`(135) 以及 QQ 自己的 `android/content/res/QUIResourcesWrapper` 都是**虚拟派发**到它。置信度：**高**。

### 6.2 可疑的自定义取色工具类全名（31 个定义了颜色方法）

> 全部来自 dex CLASS 头 + 方法名实证（`com/tencent` 下 268 个 `Color/Resources/Skin/Theme` 命名模式命中中，31 个真正定义了取色方法）。

**核心（最可能直接改）**
```
Lcom/tencent/theme/SkinEngine;                       (dex classes, 124 方法)
   getColor(I)I / getColorInner(I)I
   loadColor(I;Landroid/content/res/Resources;Lcom/tencent/theme/SkinData;)Lcom/tencent/theme/SkinnableColorStateList;
   realLoadColor(...) / loadColorForTheme(ILjava/lang/String;)SkinnableColorStateList;
   loadColorStateList(I)Lcom/tencent/theme/SkinnableColorStateList;
   grabImageAndLoadColor(...) / initColorInterceptor(Resources;[I;File;)V
   hookColorOld(Resources;III;File;)V / initIntercepter(...) / createColorIntercepter(...)
   initResInterceptor(...) / updateColorState()V / reloadColor(SkinnableColorStateList;)V
   refreshGradientDrawable(GradientDrawable;)V / refreshSolidColor(...) / refreshStrokeColor(...)
   invalidateAll(View;)V / needTint(String;)Z / isNotQuiRes(String;)Z
   tintConstantState(...) / tintQuiPic(...) / setSkinTint(ISkinTint;)V
   getThemeConfig(String;Object;)Object; / getInstances()SkinEngine;
Lcom/tencent/mobileqq/vas/theme/TintManager;          (dex classes, 37 方法)
Lcom/tencent/mobileqq/vas/theme/BusinessTintManager;   (dex classes, extends AbsTintManger)
Lcom/tencent/mobileqq/vas/theme/SimpleTintManager;     (dex classes3)
Lcom/tencent/mobileqq/vas/theme/QUITintManager;         (dex classes31, setTokenMap(Map;)V)
Lcom/tencent/mobileqq/vas/theme/TokenEngine;           (dex classes)
Lcom/tencent/mobileqq/vas/theme/api/QUIUtil;           (dex classes3)
Lcom/tencent/mobileqq/vas/theme/api/QUITintHelper;     (dex classes3)
Lcom/tencent/mobileqq/vas/theme/ThemeConfigParser;     (dex classes7)
Lcom/tencent/mobileqq/vas/theme/ThemeConfigItem;        (dex classes7)
```

**辅助 / 业务侧**
```
Lcom/tencent/util/TokenResUtils;                    (getTokenRes/getTokenRes1/getTokenRes2/getDefaultRes/getStandardDefaultRes)
Lcom/tencent/util/QUIProfileTokenResUtils;          (getColorStateList(Context;Lbw/a;I) / (View;I))
Lcom/tencent/util/QUITokenResCompat;                (isTokenResMappingSwitchOn()Z)
Lcom/tencent/widget/TypedArrayWarpper;              (30 方法, getColor(II)I / getColorStateList(I))
Lcom/tencent/widget/immersive/SystemBarTintManager;
Lcom/tencent/ecommerce/base/ui/ECSkin;              (getColor(I)I ← 101 处调用，全库最高)
Lcom/tencent/ecommerce/base/ui/ECEnableSkinManager;
Lcom/tencent/ecommerce/base/ui/ECDisableSkinManager;
Lcom/tencent/ecommerce/base/ui/ECResourcesTransformHelper;   (getStrResIdToTokenMap()Map; ← 资源名→token 桥)
Lcom/tencent/mobileqq/vas/util/VasColorUtil;        (static getColorWithAlpha(FI)I)
Lcom/tencent/mobileqq/mini/util/ResourceUtil;       (static getColor(I)I)
Lcom/tencent/hippy/qq/view/tkd/listview/ResourceUtil; (static getColor(I)I)
Lcom/tencent/mobileqq/guild/util/IQQGuildUIUtilApi;      (getColor(I)I / getColor(Context;I)I)
Lcom/tencent/mobileqq/guild/util/impl/QQGuildUIUtilApiImpl;
Lcom/tencent/mobileqq/guild/widget/TitleBarTheme;
Lcom/tencent/mobileqq/guild/theme/QuiBitmapResourceObtainColorHelper(+a);  (obtainBubbleDrawableAsyncInternal / obtainColorInVasTheme)
Lcom/tencent/mobileqq/auto/engine/skin/loader/SkinManager;
Lcom/tencent/mobileqq/auto/engine/skin/RFWSkinFactory2;
Lcom/tencent/mobileqq/pluginsdk/SkinEngineInitBridge;
Lcom/tencent/mobileqq/vas/api/IVasThemeUtil;  +  impl/VasThemeUtilImpl;
Lcom/tencent/mobileqq/vas/theme/IFoldableThemeHelper;  +  impl/FoldableThemeHelperImpl;
Lcom/tencent/mobileqq/activity/qqsettingme/api/IThemeUtilApi;  +  impl/ThemeUtilApiImpl;
Lcom/tencent/mobileqq/nearby/now/IResourceUtil;  +  impl/ResourceUtilImpl;
Lcom/tencent/mobileqq/profilecard/utils/SpecialPersonalityLabelResourceUtil;
Lcom/tencent/mobileqq/ergo/util/QuiThemeUtil;     (+ ThemeMode 内部类)
Lcom/tencent/mobileqq/ergo/util/PetResourcesUtil;
Lcom/tencent/qqmini/sdk/launcher/utils/ColorUtils;
Lcom/tencent/qqmini/sdk/launcher/utils/DisplayUtil;
Lcom/tencent/qqmini/sdk/widget/MiniCustomDialog$BrandColorManager;
Lcom/tencent/ditto/utils/DittoResourcesUtil;
Lcom/tencent/biz/richframework/compat/RFWThemeUtil;
Lcom/tencent/biz/pubaccount/readinjoy/view/proteus/virtualview/utils/ColorUtil;
Lcom/tencent/mobileqq/vas/bubble/IBubbleTextColorManager;  +  impl/BubbleTextColorManagerImpl;
```

**QQ 自带的 `android.content.res` 覆写类（也是取色 hook 面）**
```
Landroid/content/res/ResourcesWrapper;          (classes41, extends Resources, 覆写 40+ 方法)
Landroid/content/res/QUIResourcesWrapper;       (classes5,  extends Resources)
Landroid/content/res/QUIProfileResources;        (classes8,  extends QUIResourcesWrapper)
Landroid/content/res/GuildQUIProfileResources;   (classes5,  extends QUIResourcesWrapper, +isVasThemeDisabled()Z)
Landroid/content/res/MixResources;               (classes41, extends ResourcesWrapper, 构造 (Resources;Resources;)V)
Landroid/content/res/QZoneQUIProfileResources;
Landroid/content/res/QUIProfileLayoutInflater;
Landroid/content/res/GuildResourcesKt;
```

---

## 七、Q6 现成的「换肤 / 主题色」开关

### 7.1 字面量普查（42 dex 字符串表 + const-string 引用扫描）

| 字面量 | 存在 | 计数 | 引用类（主题相关） |
|---|---|---|---|
| `is_night_mode` | ✅ | 26 次 / 24 dex，40 处引用 | `RecommendGameCardSection.onThemeChanged()`、`QQKuiklyRenderView.onThemeChanged()`、`GrowthNTComposeContainerWrapper.s(String,Z)`、`UIBridgeInvokeHandler.f()`、`g31/a.b()`、`kuikly/core/pager/g.x(Lqm1/b;)`、`QQGameHelperImpl.enterAIO(Activity,Z)`、`NightModeHandler.execute(...)`、`NightModeResult.toString()` |
| **`vas_theme_effect_night_prefer_package_color`** | ✅ | **仅 2 处** | **`com/tencent/mobileqq/vas/theme/BusinessTintManager.<clinit>()V`**、**`com/tencent/mobileqq/aio/input/themecompat/InputBarTokenResUtil$preferPackageColorSwitch$2.invoke()Ljava/lang/Boolean;`** |
| `theme_id` | ✅ | 39 / 30 dex，116 处 | `app/ThemeHandler.e3/b3/d3/sendThemeAuth/sendThemeVersionCheck/X2`、`vas/theme/api/ThemeUtil.getCurrentThemeId()/initTheme()`、`ThemeSwitcherImpl.startSwitch(...)`、`ThemeBackground.setOldDiyBackground`、`SimpleUIUtilImpl.isThemeSimpleUI(String)`、`ThemeIPCModule.onCall`、`JsbCallImpl.setThemeAndBackGround(String)` |
| `current_theme_id` | ✅ | 5 / 4 dex | `SimpleUIUtilImpl.isThemeSimpleDayUI(String)`、`vas/qqtheme/processor/DataProcessor.i(...)/n(String,...)` |
| `night_mode` | ✅ | 8 / 7 dex | `QcDetailSvrPB$GetDetailForQQClientRsp/$SetNightModeReq/$NightInfo/$ThemeInfo.<clinit>`、`smtt/sdk/WebView.switchNightMode(Z)`、`hippy/bridge/b.c` |
| `is_night`（dex 实拼 `isNight`） | ✅ | 12 / 12 dex | `mobileqq/theme/c.c()HashMap`、`vas/effect/.../ThemeController.y(Map)`、`TroopAppShortcutContainer.k()`、`WSPublicAccReport.handleIsNightMode(HashMap)` |
| `skin` | ✅ | 9 / 9 dex，17 处 | `auto/engine/skin/loader/SkinManager`、`QCircleSkinHelper`、`HbSkinListFragment` 等 |
| `diy_theme` | ✅ | **1** | `pb/QcDetailSvrPB$ThemeInfo.<clinit>` |
| `apply_theme` | ⚠️ | 7 / 7 dex | **字符串表里有，但 0 条 const-string 引用** → 不可作为 hook 点 |

**❌ 精确匹配 0 条（在 9.3.85 里根本不存在）**：
`night_bg`、`home_page_bg_night`、`night_prefer_package_color`、`prefer_package_color`、`package_color`、`theme_effect`、`vas_theme_effect`、`diy_theme_id`、`use_theme_package`、`theme_package_name`。
置信度：**高**。

### 7.2 真正有用的 key（比原候选更有价值）

| key | 归属类 | 含义 |
|---|---|---|
| `currentThemeId_6.3.5` | `ThemeUtil` + `ThemeHandler` | 当前主题 id（真机 MMKV 里存在，本机值为空） |
| `theme_` + `current_theme_id` / `current_theme_mode` / `current_app_mode` / `current_simple_mode_id` / `previous_theme_id` | `com/tencent/vas/qqtheme/processor/DataProcessor` | 新 SDK 主题状态 |
| `QQTheme-DayNight` / `QQTheme-AppMode` | `classes12` | 主题模式 |
| `dark_switch_key` / `dialog_has_shown_key` / `themeID` / `version` | SP `DarkModeManagerdark_mode_ui` | 夜间模式 SP |
| `theme_root` / `theme_simple_root` / `theme_font_root` / `pending_theme_root` | `SkinEngine` | 皮肤根目录 |
| `SkinEngine.switch` / `SkinEngine.load.clr` | `SkinEngine` | 皮肤切换 / 颜色缓存文件 |

### 7.3 ⭐ 三个可直接利用的换肤开关

**① `SkinEngine.setSkinRootPath(Context,String)Z` — 换整个皮肤根目录**
- 类：`Lcom/tencent/theme/SkinEngine;`（dex `classes`），行号 `all.classes.txt:2561313`（2 参重载）、`:2561314`（3 参重载）
- 自造包布局（照抄引擎字面量）：`config.json` + `color/` + `drawable/` + `drawable-hdpi..xxxhdpi/`
- 内部会触发 `updateColorState()→reloadColor` / `updateImage()→reloadImage`，并广播 `com.tencent.qplus.THEME_UPDATE`
- 9 个实测调用点：`app/ThemeHandler.e3`、`ThemeSwitcher.onSwitchSuccess` / `realDoSwitchTheme`、`ThemePreviewManager.r`、`VasThemeHippyHelper$ThemeSwitchListener$1.run`、`ThemeJsPlugin$ThemeSwitchListener$1.run`、`ThemeNewJsbPlugin$ThemeSwitchListener$1.run`
- 置信度：高（汇点语义） / 中（自定义目录是否 100% 生效未验）

**② `TokenEngine.switchTheme(String)V` → `refreshUIInfo(String)V`（新版 Token 换色层总入口）**
- 类：`Lcom/tencent/mobileqq/vas/theme/TokenEngine;`（dex `classes`）
- 验证签名：`switchTheme(Ljava/lang/String;)V`、`refreshUIInfo(Ljava/lang/String;)V [acc=0x20002]`、`refreshToLocalTheme(Z)V`、`refreshToOtherTheme(Ljava/lang/String;)V`、`loadColorFromThemeFile(Lcom/tencent/theme/SkinnableColorStateList;Ljava/lang/String;)V [acc=0x2]`、`tintColorFromThemeConfig(SkinnableColorStateList,ThemeConfigItem)V`、`isTokenEngineSwitchOn()Z`
- 更细粒度 hook：`loadColorFromThemeFile(...)`（逐个 colorStateList 换色）或 `TintManager.overrideColor(JSONObject,...)`（喂自造 JSON）
- 置信度：高（链路） / 中（覆盖范围）

**③ 夜间模式 + 主题包配色优先**
- `Lcom/tencent/mobileqq/vas/theme/NightModeLogic;`（dex `classes7`）：`setupNightTheme()Z [acc=0x1]`、`switchEffectThemeDayNight(Lmqq/app/AppRuntime;)Z [acc=0x2]`、`getNightModeStatus()I`、`isDownloadOrSwtich()Z`、`onPostThemeChanged()V`、`registerModeCallbacks(NightModeLogic$NightModeCallback;Z)V`、`updateBlockScreenShotSwitch(String)`、`destroy()V`
- `Lcom/tencent/mobileqq/theme/DarkModeManager;`（dex `classes`）：`m(ZZ,Lcom/tencent/mobileqq/vas/theme/...IThemeSwitchCallback;)V`（→ `ThemeSwitcher.startSwitch`）
- **服务端开关 `vas_theme_effect_night_prefer_package_color`（真机已下发）** → `BusinessTintManager.preferThemePackageColor(String)Z` 读取。**hook 返回 true 即让夜间模式用主题包配色**。
- 置信度：高（开关与读取点实证） / 中（视觉效果）

**④ 备选**：`com/tencent/mobileqq/vas/theme/sdk/QQThemeSwitch.c(String,Z,AppMode,switcher/c,String,Continuation)` → `ThemeSwitcher.startSwitch(...)`；新 SDK 直连点 `com/tencent/vas/qqtheme/switcher/DefaultThemeSwitcher.c(String,Z,AppMode,switcher/c,String,Continuation)`。

### 7.4 真机（`3B157N001GB00000`，KernelSU root）发现

| 观察 | 结果 | 置信度 |
|---|---|---|
| `find /data/data/com.tencent.mobileqq -iname '*theme*'` | **无输出** —— 该账号**从未下载过任何主题包**（默认 id 1000） | 高 |
| `grep -ril 'theme\|night' shared_prefs/` | **无输出**（167 个 SP，`DarkModeManagerdark_mode_ui` / `userThemeSharedPreferences` 均不存在 ⇒ 从未开过夜间模式） | 高 |
| `cache/skin/` | **唯一换肤产物**：`skin_cache_mobileqq_537402557_fe91e501_15_2245075393_v3`(81788B) + `.v3.lock` + `..._v3_color`(14996B)（对应字面量 `SkinEngine.load.clr`） | 高 |
| MMKV `vas_mmkv_configurations` | `2445076301_theme_@Stri_currentThemeId_6.3.5`（**当前主题 id**，本机为空）、`_currentThemeVersion`=1000、`_Bool_key_simple_ui_switch`、`_Inte_key_simple_no_night_ui_828`、`_Inte_user_switch_theme_times`=20000000 | 高 |
| MMKV `common_mmkv_configurations` | **`theme_@Stri_theme_0` = `{"id":"0","dayNightMode":0,"isDiy":false}`**（新 SDK 主题状态 JSON，**最高价值 MMKV 杠杆**）、`theme_@Bool_enableEffectTheme`、`com.tencent.mobileqq#theme_@Bool_forceDisableEffectTheme`、`theme_@Bool_isSuperTheme`、`dpcConfig_@Stri_theme_profile`=`{1\|1\|1}` | 高 |
| MMKV `united_config_mmkv_2445076301` | **`vas_theme_effect_night_prefer_package_color`(id 100529)** + `_key_switch` / `_key_content` / `_key_business_id` / `_key_config_version_int`(10047) —— 服务端配置真实下发 | 高 |
| MMKV `4cd6974be1_10001_null_2445076301` | `theme_id_cache` / `theme_id_cache_2`（值空） | 高 |
| `files/ZRes/online/4cd6974be1/1/{res,unzip}/vas_qqvip_*/<ver>/<pkg>.apk` + `kuikly_config.json` | vas **业务**资源包以独立 APK 落盘（不是主题包） | 高 |
| `files/` 下 theme 目录 / zip | 无；`app_files/` 为空 | 高 |

---

## 八、明确「未找到 / 不确定」清单

> 这一节很重要，避免后续基于臆测的名字写代码。

| # | 结论 | 置信度 | 查法 |
|---|---|---|---|
| 1 | **`com.tencent.mobileqq.activity.MainActivity` 在 9.3.85 不存在** | 高 | 42 dex 全量扫描无该描述符；真机 `resolve-activity` = `SplashActivity` |
| 2 | **`night_bg` / `home_page_bg_night` / `prefer_package_color` / `package_color` / `theme_effect` / `vas_theme_effect` / `diy_theme_id` / `use_theme_package` / `theme_package_name` 全部不存在** | 高 | 42 dex 字符串表精确匹配 0 条 |
| 3 | **文字气泡「左右圆角不同」未找到**（`setSharpCornerCor` 属图片气泡） | 高 | 全库 `setSharpCornerCor` 归属只有 `BubbleImageView` 系 |
| 4 | **`Canvas.drawRoundRect` 在 `com/tencent/**` 下零命中** | 高 | grep 全库仅 androidx.cardview 命中 |
| 5 | **会话列表 divider drawable 未找到 —— 该列表根本没有分割线** | 高 | 5 重证据（见 §5.3） |
| 6 | **默认头像 drawable 名未找到**（占位是程序化骨架屏 `QUIShimmerImageView`） | 高 | `drawable/qui_avatar` 仅低置信度线索 |
| 7 | **`ThemeConstants` 的字段字面量未取到**（只有 `<clinit>`，需运行时反射） | 高 | dex 中只有 `<clinit>()V` |
| 8 | **没有全局 `applyTheme(Resources$Theme)`**（13 处全属 androidx） | 高 | invoke 站点统计 |
| 9 | **没有 `AssetManager.addAssetPath` 调用**（主题包走 ZIP→解压→磁盘路径） | 高 | 全 APK 0 处调用 |
| 10 | **`apply_theme` 字符串无 const-string 引用**，不可作 hook 点 | 高 | const-string 扫描 |
| 11 | **QQ 自己覆写 `android.content.res.Resources` 的类存在，但未定位到它们被注入的时机**（`QUIResourcesWrapper` 等） | 中 | 找到类，未找到装配点 |
| 12 | **Tab Lottie json（`conversation.json` 等）在 APK 内的实际路径未找到** | 中 | 资源名匹配不到 |
| 13 | **气泡背景 drawable 由哪个类 `setBackgroundResource` 填入，未定位**（已知 `brs/bu7/bu8/bk1` 无 XML 引用 ⇒ 代码动态设置，但未找到调用类） | 中 | XML 引用扫描 |
| 14 | **`com/tencent/mobileqq/vas/theme/ThemeConstants` 不存在**（真实路径是 `com/tencent/mobileqq/theme/ThemeConstants`） | 高 | 子代理 grep 0 类 |
| 15 | **`VasMMKVProxy.getBubbleTextColorInfo` 不存在**（是 `VasMMKV$Companion` 的方法，返回类型 `VasMMKVProxy`） | 高 | 子代理 grep |
| 16 | Tab 变体语义（`_default`=选中 / `_simple`=未选） | 中 | 资源命名推断，未运行时验证 |

---

## 九、附录：本次使用的自建只读工具（均在 `/tmp/qqwork/`，未写入工程源码）

| 脚本 | 作用 |
|---|---|
| `dexparse.py` | DEX 解析器：header / string_ids / type_ids / proto_ids / method_ids / class_defs / class_data，输出每类方法名 + 完整签名 + access flags，并导出每 dex 字符串表 |
| `dump.py` / `dm.py` | 按正则打印匹配类的完整成员（含所属 dex 名）；`--fields` 可打印字段 |
| `fielddump.py` | 解析 class_data 的**字段**（名 + 类型 + access），输出 `F static final I NAME [acc=0x19]` |
| `xref.py` | **const-string 交叉引用器**：遍历 class_data→encoded_method→code_item，按 DEX 指令宽度表解码，输出 `dex名\t类名\t方法名\t签名\t@code_unit_offset` |
| `axml.py` | **Android 二进制 XML 解码器**：直接从 APK 读 `r/**/*.xml`，输出 shape / selector / layer-list / layout 结构 |
| `refscan.py` | Dalvik `code_item` 解码器（函数 `code_item_calls(dx, code_off, want_idx)`），用于 invoke 站点统计 |
| `finalcensus.py` | Q5 取色入口普查（42 dex 全量） |
| `topclasses.py` / `utility_inventory.py` / `wrapper_scan.py` | 自定义取色工具类清单、Resources 覆写类扫描 |
| 产物 | `all.classes.txt`（42 dex 方法拼接）、`all.strings.txt`、`out/classes_*.methods.txt`、`finalcensus.json`、`refscan2/3/4.json`、`p1_hits.json`、`color_census.md`、`tabs_and_list.md`、`night_theme.md` |

**踩过的坑（供后续复用参考）**
1. `encoded_method` 的 `method_idx_diff` 在 `direct_methods` 与 `virtual_methods` 两个列表中**各自独立累加**。
2. 必须读 `encoded_method` 的**第三个 uleb128 `code_off`**，漏读会导致指令流错位。
3. AXML 文件头 chunk 的 `size` **覆盖整个文件**，不能当 offset 用；属性数组基址是 `off + 16 + attrStart`；dimension 类型要用 complex 编码还原（`mantissa>>8`、`unit=(raw&0xf)-1`、`radix=(raw>>4)&3`）。
4. `Resources.getTheme` 这个平台方法**不存在**（grep 恒 0），别写 hook。
5. `R` 常量在编译期内联 —— **dex 字符串里搜不到资源名**，反查资源引用必须去 APK 的 `r/**/*.xml` 二进制里搜资源 id。

**只读声明**：本次全程未修改 `app/src` 下任何文件、未改动 `.apk/` 目录、未执行构建；设备侧仅执行 `find` / `ls` / `cat` / `grep` / `dumpsys` / `uiautomator dump` 等读操作（`uiautomator dump` 的临时 xml 写到 `/sdcard/ui_qq.xml` 并拉回 `/tmp`）。

---

*侦察完成。报告由子代理 `qqinternals` 产出。*
