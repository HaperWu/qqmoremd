# QQ 9.3.85 自有资源树 `r/` 的加载链与 hook 点

> 作者：teammate `skinloader`　·　目标 App：`com.tencent.mobileqq` 9.3.85 (versionCode 16920)
> 样本：`.apk/qq-9.3.85.apk`（42 个 dex）　·　工具：`tools/skinprobe/*.py`（见文末）
> 置信度标注约定：**【高】**=dex 指令/字符串原文摘录；**【中】**=dex 原文 + 合理推断；**【低】**=grep/字符串推测，尚未在字节码中确证。

---

## 0. 一页结论（TL;DR）

真机残留的两处「不换色」，**都不是 token 表读不到，而是根本没走 token 表**：

| 现象 | 真实取色链 | 为什么现有 hook 没抓到 |
|---|---|---|
| 会话列表白底 `#FFFFFF`（`r/l/qui_common_bg_top_light.xml`） | 布局 XML 里 `android:background="@color/qui_common_bg_top_light"` → framework `TypedArray` → **`android.content.res.Resources.getColorStateList(int, Theme)`（2 参重载）** → 解析 `r/l/*.xml` → `#FFFFFF` | 模块 hook 的是 1 参 `Resources.getDrawable`；颜色根本不走 `getDrawable` |
| 顶栏 `#EFF4FE`（`r/k/qui_bg_nav_primary.9.png`） | 该 9-patch 在 **25306 个 XML 里 0 处引用**，只能由代码按 id 取；其像素 = token `qui_common_bg_nav_primary` = **`#EFF4FF`** 被**烘焙进 PNG** | token map 改了也没用——PNG 是静态位图；且 QQ 自己的 VAS 染色（`QUITintHelper.tint`）只在 `needTint` 成立时才生效 |

**推荐总闸（三层，互相独立、逐层兜底）**

1. **framework 层（覆盖 92 个布局 XML + 代码按 id 取的 9-patch）**
   - `android.content.res.Resources.getColorStateList(int, android.content.res.Resources$Theme)`
   - `android.content.res.Resources.getColor(int, android.content.res.Resources$Theme)`
   - `android.content.res.Resources.getDrawable(int, android.content.res.Resources$Theme)`
   → 命中条件：`resources.getResourceEntryName(id)` 以 `qui_` 开头（QQ 自有命名空间，第三方 SDK 不会被误伤）。
2. **QQ 皮肤引擎层（覆盖 VAS 主题 / v2 自定义属性 / `ft` 门面）**
   - `com.tencent.theme.SkinEngine.getColor(int) : int`
   - `com.tencent.theme.SkinEngine.loadColorStateList(int) : com.tencent.theme.SkinnableColorStateList`
   - `com.tencent.theme.SkinEngine.loadDrawable(int) : android.graphics.drawable.Drawable`
3. **9-patch 染色层（强制 QQ 自绘 9-patch 变色）**
   - `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint(android.graphics.Paint, String, String) : boolean`
   - 备选：`com.tencent.theme.SkinEngine.needTint(String) : boolean`（返回 true，让 QQ 自己的染色链跑起来）

---

## 1. `r/` 是什么 【高】

- APK 顶层目录**就是 `r/`**（39253 条目），**没有 `res/`**。目录名被混淆（`a`=anim、`b`/`g`/`i`/`k`=drawable/布局、`l`=color 等），部分文件名保留可读名：
  - `r/l/qui_common_bg_top_light.xml`（颜色 selector）
  - `r/k/qui_bg_nav_primary.9.png`（9-patch）
  - `r/g/qui_common_bg_top_light_bg.xml`（shape/布局）
- 这是 **ResGuard 类工具**对 `res/` 做重命名 + 混淆的产物；`com.tencent.mobileqq.skin.transform.ResGuardIgnoreCollection.initColorCollection()/initDrawableCollection()`（classes4.dex）负责告诉 ResGuard 哪些资源 id 不能被混淆。**【高】**
- **dex 里没有任何 `r/...` 字面路径字符串**（`all.strings.txt` 无以 `r/` 开头的条目）→ QQ **不按字面路径**读 `r/`，只能靠 framework 的 resource-id API 拿到 `TypedValue.string`（该值就是 `r/l/xxx.xml`）。**【高】**
  - 该路径字符串的真正产地：`com.tencent.theme.SkinEngine.loadColorStateList(int)` / `loadConstantState(int,boolean)` 里 `mResources.getValue(resId, tv, true); tv.string.toString()`。**【高】**

### 1.1 资源 id ↔ 短 token 名对照 【高】

来自 `.apk/qq_resources.txt`：

| id | 类型/名称 | 备注 |
|---|---|---|
| `0x7f0612d4` | `color/qui_common_bg_top_light` | 会话列表底色，**被 92 个 XML 引用** |
| `0x7f0612d5` | `color/qui_common_bg_top_light_pressed` | |
| `0x7f083d97` | `drawable/qui_bg_nav_primary` (xhdpi → `r/k/qui_bg_nav_primary.9.png`) | 顶栏 9-patch，**全树 0 引用** |
| `0x7f083ee1` | `drawable/qui_common_bg_top_light_bg` (`r/g/*.xml`) | |
| `0x7f083f13` | `drawable/qui_common_fill_light_primary_bg_selector` (`r/g/...selector.xml`) | 被 `ThemeResHelperImpl` 使用 |

### 1.2 token 表数值 【高】（`.apk/assets/qui_token_config.json`，`1001`=默认模式 / `1002`=夜间，每档 181 条）

```
qui_common_bg_nav_primary            = #EFF4FF   ← 顶栏 9-patch 里烘焙的 #EFF4FE 就是它
qui_common_bg_nav_secondary          = #FFFFFF
qui_common_bg_nav_aio                = #E6F1F1F2
qui_common_bg_nav_aio_bg             = (不存在)
qui_common_bg_top_light              = #FFFFFF   ← 会话列表白底
qui_common_fill_light_primary        = #FFFFFF
qui_common_fill_light_primary_stick  = #EFF4FF
qui_common_overlay_standard_primary  = #1A000000
```

运行期 token map 的 **key 是短名**（`QUIUtil.filterQUIPrefix` 会去掉 `qui_common_` / `qui_button_` / `qui_` 前缀与 `.xml` 后缀）→ `bg_nav_primary`、`bg_top_light`、`fill_light_primary`…
与模块 `app/src/main/assets/qq_token_roles.json`（194 条，短名 → MD3 角色）的口径**完全一致**，且这几个 key 都有映射：

```
bg_top_light       -> surface
bg_nav_primary     -> surface
fill_light_primary -> surface
bg_nav_secondary   -> surface
bg_nav_aio         -> surface_container
```

> **结论：颜色「值」我们早就有了，缺的是「在正确的取色点上替换」。**

### 1.3 模块侧的覆盖缺口（顺带发现） 【高】

`tools/skinprobe/tokens.py`（本次新增）比对 `assets/qui_token_config.json`（主题 `1001`，181 条）与模块 `app/src/main/assets/qq_token_roles.json`（194 条）：

```
总 token: 181 / 模块已覆盖: 132 / 缺失: 49
```

缺失的 49 条几乎全是 `qui_button_*` 族（`bg_primary_default`、`bg_secondary_*`、`border_*`、`text_primary_default` …）与 `bg_mask_safearea_*`。
→ **即使 token 表 hook 完全生效，这些按钮/边框 token 仍会保持 QQ 默认色。**
新增 hook 时建议顺手把这 49 条补进 `qq_token_roles.json`（映射到 `primary` / `on_primary` / `outline` / `surface` 等 MD3 角色）。

---

## 2. QQ 自有资源加载器：四层结构 【高】

```
① framework android.content.res.Resources
      getValue(resId, tv, true) → tv.string = "r/l/qui_common_bg_top_light.xml" / "r/k/qui_bg_nav_primary.9.png"
      ↓ getColorStateList(int,Theme) / getDrawable(int,Theme) / getColor(int,Theme)
② com.tencent.theme.SkinEngine                ← QQ 自有加载器（r/ 树真正被解析的地方）
      loadColorStateList(int) / loadConstantState(int,boolean) / loadDrawable(int)
      ↳ 走 skinRoot 目录（skin 包）时用 AssetManager.open 读 color/ drawable/ drawable-hdpi../
③ com.tencent.theme.v2.loader.b                ← v2 门面（单例 g()）
      d(Context,int)→int / e(Context,int)→ColorStateList / f(Context,int)→Drawable
      ↳ 转调 SkinEngine，异常时回退 context.getResources()
④ com.tencent.theme.v2.attr.{a,b,c,d,e}        ← 布局属性应用器（只认 QQ 自定义属性）
      attr.b.c()→loader.b.d→SkinEngine.getColor
      attr.b.e()→loader.b.f→SkinEngine.loadDrawable
```

### 2.1 ① framework 层为什么是主入口 【高】

- 布局里写的是 **framework 属性** `android:background="@color/qui_common_bg_top_light"`。
- QQ 自己的 v2 inflater（`com.tencent.theme.v2.a`，`LayoutInflater.Factory2`）**只处理三个 QQ 自定义属性**（`v2/a.d` 里三连调 `v2/a.e`）：
  - `("TextColorAttr", "skin_text_color")`
  - `("SrcAttr", "skin_src")`
  - `("BackgroundAttr", "skin_background")`
  → **`android:background` 根本不经 QQ 的 v2 inflater**，只能走 framework 的 `TypedArray` → `Resources.getColorStateList(int,Theme)`。**【高】**
- v2 inflater 的安装点（`setFactory2` 调用方）：`com.tencent.biz.richframework.layoutinflater.RFWAsyncLayoutInflater$BasicInflater.<init>`、`com.tencent.theme.v2.base.SkinActivity.onCreate`、`MainSettingFragment.initWindowStyleAndAnimation`、`ECBaseFragment.onCreate`、`GuildQUIProfileLayoutInflater`、`MultiLanguageEngine.register(Activity)`。**【高】**

### 2.2 `r/` 树引用扫描（25306 个 XML 全扫，工具 `tools/skinprobe/res_ref_scan.py`） 【高】

| id | XML 引用数 | 结论 |
|---|---|---|
| `0x7f0612d4`（color/qui_common_bg_top_light） | **92** | 大量使用来自布局属性声明 → framework 路径 |
| `0x7f083d97`（drawable/qui_bg_nav_primary，9-patch） | **0** | 只能由代码按 id 取 → 必然走 `getDrawable(int,Theme)` 或 `SkinEngine.loadDrawable` |

> 扫描注意：二进制 XML 解出来的引用形如 `@0x7F0612D4`（**十六进制**），早期按十进制匹配会得到假 0 命中。

### 2.3 ② `com.tencent.theme.SkinEngine` 关键方法体 【高】

`getColor(int) : int`
```java
if (mThemeService != null && mThemeService.switchOn("vas_theme_engine_load_lock", true))
    return getColorInner(resId);
mResources.getValue(resId, mTmpValue, true);
switch (mTmpValue.type) {
  case TYPE_FIRST_COLOR_INT (0x10):  case 0x1f:  return mTmpValue.data;   // 内联颜色
  case TYPE_STRING (3):             return loadColorStateList(resId).getDefaultColor();
  default: throw new Resources.NotFoundException(
             "Resource ID #0x"+Integer.toHexString(resId)+" type #0x"+...+" is not valid");
}
```

`loadColorStateList(int) : SkinnableColorStateList` —— **r/ 路径真正被解析的地方**
```java
mResources.getValue(resId, tv, true);
String path = (tv.string != null) ? tv.string.toString() : "";   // 例："r/l/qui_common_bg_top_light.xml"
if (path.endsWith(".xml")) {
    SkinData sd = new SkinData();  sd.mResourcesID = resId;
    // 按 path.lastIndexOf("/") 拆目录
    // com.tencent.theme.AndroidXmlResourceParser + SkinnableColorStateList.createFromXml(...)
}
```

`loadConstantState(int, boolean) : Drawable$ConstantState` —— **9-patch 文件名的产地**
```java
mResources.getValue(resId, tv, true);
String path = tv.string.toString();          // 例："r/k/qui_bg_nav_primary.9.png"
SkinData sd = new SkinData();
sd.mResourcesID = resId;
int i = path.lastIndexOf("/") + 1;
sd.mFileName = path.substring(i);            // ⇒ "qui_bg_nav_primary.9.png"（纯文件名）
// → loadImage(...) → 写入 mDrawableCache(LongSparseArray) + ReentrantReadWriteLock
```

`loadImage(int, Resources, SkinData, TypedValue) : BaseConstantState`
```java
if (needTint(sd.mFileName)) { tintConstantState(cs, sd.mFileName); }   // ← 染色开关
```

`loadDrawable(int) → loadDrawableInner(int) → loadConstantState(int) → ConstantState.newDrawable(mResources)`，
带 `mDrawableCache` 缓存与读写锁。**【高】**

### 2.4 ③ `com.tencent.theme.v2.loader.b`（单例 `g()`） 【高】

```java
int d(Context ctx, int resId) {                       // 取色
  if (resId == 0) { log("getColor invalid resId : " + resId); return 0; }
  try { return SkinEngine.getInstances().getColor(resId); }
  catch (Resources.NotFoundException e) {
    log("getColor default NotFoundException resId : ");
    return ctx.getResources().getColor(resId);        // 回退 framework
  }
}
Drawable f(Context ctx, int resId) {                  // 取图
  try { return SkinEngine.getInstances().loadDrawable(resId); }
  catch (Resources.NotFoundException e) { return ctx.getResources().getDrawable(resId); }
}
ColorStateList e(Context ctx, int resId) {           // 取 ColorStateList
  try { return SkinEngine.getInstances().loadColorStateList(resId); } catch (...) { ... }
}
```
调用方：`com.tencent.mobileqq.utils.ft`（静态门面 `a(I)I`/`b(I)ColorStateList`/`c(I)Drawable`/`e(I)String`）、`com.tencent.theme.v2.attr.b`。**【高】**

### 2.5 ④ `com.tencent.theme.v2.attr.b` 与其子类 【高】

| 类 | 作用 |
|---|---|
| `attr.b` | 基类：`a`=attrName、`b`=?、`c`=type("color"/"drawable")、`d`=resId、`e`=Context；`c()I`→`loader.b.g().d(ctx,resId)`；`d()ColorStateList`→`loader.b.g().e(...)`；`e()Drawable`→`loader.b.g().f(...)` |
| `attr.a` | `BackgroundAttr`：`b(View)Z` → color 分支 `view.setBackgroundColor(c())`；drawable 分支 `view.setBackground(e())` + setPadding |
| `attr.d` / `attr.e` | `SrcAttr` / `TextColorAttr` |
| `attr.c` | 工厂：`a(Context, String className, int resId, String entryName) : attr.b`，按 className 分派 |

> **关键副作用解释**：会话列表白底是 `setBackgroundColor(#FFFFFF)` 而不是 `setBackground(drawable)` → 模块里「查 `View.setBackground`」的 census **必然 0 命中**。**【高】**

### 2.6 VAS 自绘层（token 表 + 9-patch 染色） 【高】

`com.tencent.mobileqq.vas.theme.api.QUIUtil`（classes3）
```java
public static Map getCurrentTokenMap() {
  Map map = getDefaultThemeTokenMap();
  map = filterQUIPrefix(map);                       // 去 qui_common_ / qui_button_ / qui_ + .xml
  Map map2 = isNowQUIDebugTheme() ? QUITintManager.instance().getCurrentTintColorMap()
           : isNowSimpleUI()      ? SimpleTintManager.instance().getCurrentTintColorMap()
                                  : BusinessTintManager.instance().getCurrentTintColorMap();
  map2 = filterQUIPrefix(map2);
  overrideTokenMap(map, map2);                      // 原地合并
  return map;
}
```
> **token map 的 key 是短名**（`bg_nav_primary`…），与模块 `qq_token_roles.json` 同口径 → 模块现有的 `overrideTokenMap` 改写是对的，问题只在于「哪些像素走 token 表」。

`com.tencent.mobileqq.vas.theme.api.QUITintHelper`（classes3）—— **9-patch 染色的落点**
```java
// <clinit>: static HashMap tintDrawableMap（9 条，文件名 → token 短名）
//  "qui_bg_nav_primary.9.png"       -> "bg_nav_primary"
//  "qui_bg_nav_secondary.9.png"     -> "bg_nav_secondary"
//  "qui_common_bg_nav_aio_bg.9.png" -> "bg_nav_aio"
//  "skin_header_tab_left_normal.9.png" / "_select." / "middle_*" / "right_*" -> "text_nav_secondary"

public boolean tint(Paint paint, String fileName, String token) {   // 实例方法
  if (fileName == null || fileName.isEmpty()) return false;
  if (!needTint(fileName, token)) return false;
  String tintToken = tintDrawableMap.get(fileName);
  String colorStr  = QUIUtil.getCurrentTokenMap().get(tintToken);
  int    tintColor = Color.parseColor(colorStr);
  Log.i("QUITintHelper", "tint drawable, fileName:"+fileName+" tintToken:"+tintToken+" tintColor:"+colorStr);
  if (Color.alpha(tintColor) == 255) paint.setColorFilter(new LightingColorFilter(tintColor, tintColor));
  else                              paint.setColorFilter(new PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN));
  return true;
}
// 异常 → QLog.e("QUITintHelper","tint error, ", e) → return false
```
`needTint(String fileName, String token)`：`isNowQUIDebugTheme()` 为真时看 token（null → false）；否则最终落回 **`tintDrawableMap.containsKey(fileName)`**。**【高】**

调用链（`find_invokes --name tint` 全量只有 6 处）**【高】**：

```
SkinEngine.tintConstantState(BaseConstantState, String)
   ├─ tintQuiPic(cs, name)                       // LightingColorFilter(color,0)，仅 BitmapState
   └─ mSkinTint.tint(paint, name)                // ISkinTint
        └─ Lr03/c;.tint(Paint,String)            // extends com.tencent.mobileqq.vas.theme.AbsTintManger
             ├─ BusinessTintManager.tint  → QUITintHelper.tint + TintManager.tint
             ├─ SimpleTintManager.tint    → QUITintHelper.tint
             └─ QUITintManager.tint       → QUITintHelper.tint(paint, name, null)
```
`setSkinTint(ISkinTint)` 的注入点：`com.tencent.mobileqq.startup.step.InitSkin.initSkinTinter()`、`com.tencent.mobileqq.vas.theme.ThemeSwitcher.realDoSwitchTheme(Context,String,String)`。**【高】**

> ⚠️ **没有**任何调用方直接调用 `QUITintManager.tint`；真正入口是 `SkinEngine.tintConstantState` → `ISkinTint.tint`。
> ⚠️ `QUITintManager.needTintRes(String)` **恒返回 true**；`SkinEngine.needTint(String)` → `mSkinTint.needTintRes(name)`。

---

## 3. `com.tencent.theme.SkinEngine` 精确描述符表 【高】（`all.classes.txt` 原文）

| 方法 | 描述符 | 作用 | 适合当 hook 点？ |
|---|---|---|---|
| `getColor` | `(I)I` | 取色总入口：内联色 or `loadColorStateList().getDefaultColor()` | ✅ **颜色总闸 A** |
| `getColorInner` | `(I)I` | 带主题锁时的取色分支 | ⚠️ 与 `getColor` 二选一即可 |
| `loadColorStateList` | `(I)Lcom/tencent/theme/SkinnableColorStateList;` | 解析 `r/l/*.xml` 颜色 selector | ✅ **颜色总闸 B**（能拿到 `r/` 路径） |
| `loadDrawable` | `(I)Landroid/graphics/drawable/Drawable;` | 取 drawable/9-patch 总入口 | ✅ **图片总闸 A** |
| `loadDrawableInner` | `(I)Landroid/graphics/drawable/Drawable;` | `loadConstantState` → `newDrawable` | ⚠️ 二选一 |
| `loadConstantState` | `(I)Landroid/graphics/drawable/Drawable$ConstantState;` | 解析 `r/k/*.9.png` 等 | ✅ 可拿到 `mFileName` |
| `loadConstantState` | `(IZ)Landroid/graphics/drawable/Drawable$ConstantState;` | 同上 + 缓存 | |
| `initColorInterceptor` | `(Landroid/content/res/Resources;[ILjava/io/File;)V` | 安装「皮肤包颜色拦截器」到 framework Resources | ❌ 只在加载 skin 包时有用 |
| `hookColorOld` | `(Landroid/content/res/Resources;IIILjava/io/File;)V` | 旧版 framework 资源 hook | ❌ 同上 |
| `initDrawableInterceptor` | `(Landroid/content/res/Resources;[ILjava/io/File;)V` | 安装「皮肤包图片拦截器」 | ❌ |
| `hookDrawableOld` | `(Landroid/content/res/Resources;IIILjava/io/File;)V` | 旧版 | ❌ |
| `reloadColor` | `(Lcom/tencent/theme/SkinnableColorStateList;)V` | 重载单个颜色 | ❌ |
| `updateColorState` | `()V` | 刷新所有颜色状态 | ❌ |
| `updateImage` | `()V` | 刷新所有图片 | ❌ |
| `updateTintedColor` | `(Lcom/tencent/theme/SkinnableColorStateList;)V` | 刷新被染色的颜色 | ❌ |
| `reloadImage` | `(Lcom/tencent/theme/BaseConstantState;)V` / `(Lcom/tencent/theme/BaseConstantState;Landroid/util/TypedValue;)V` | 重载图片 | ❌ |
| `tintConstantState` | `(Lcom/tencent/theme/BaseConstantState;Ljava/lang/String;)V` | **对 ConstantState 施加 Paint 染色** | ✅ **图片总闸 B**（能拿到文件名！） |
| `tintQuiPic` | `(Lcom/tencent/theme/BaseConstantState;Ljava/lang/String;)V` | 给 BitmapState 挂 `LightingColorFilter` | ✅ 可选 |
| `needTint` | `(Ljava/lang/String;)Z` | 是否染色（→ `mSkinTint.needTintRes`） | ✅ 强制返回 true 可让 QQ 自绘染色 |
| `isNotQuiRes` | `(Ljava/lang/String;)Z` | 是否属于 QUI 资源（决定 tintQuiPic） | ⚠️ 参考 |
| `setSkinRootPath` | `(Landroid/content/Context;Ljava/lang/String;)Z` / `(Landroid/content/Context;Ljava/lang/String;Z)Z` | 指定皮肤根目录 | ❌（改这里等于造 skin 包，代价大） |
| `notifyUIChanged` | `(Landroid/content/Context;)V` | 通知 UI 重绘 | ❌ |
| `update` | `(Landroid/content/Context;)V` | 整体更新 | ❌ |
| `setQuiPicRenderColorRes` | `(I)V` | 指定统一染色色 resId | ❌（会全局染色） |
| `getInstances` | `()Lcom/tencent/theme/SkinEngine;`（static） | 单例 | ⚠️ 可用来拿 `mResources` |

> **注意**：类中**不存在** `updateColor(...)` 方法，只有 `updateColorState()V`、`updateImage()V`、`update(Context)V`。**【高】**

### 3.1 「总闸」判定 【中】

- **颜色**：真正能覆盖「编译进 `r/l/*.xml` 的 token 颜色」的是 **framework 的 2 参重载**（`Resources.getColorStateList(int,Theme)` / `getColor(int,Theme)`），因为布局属性和 QQ 的 `SkinEngine.getColor` 是**两条并行**的取色路径，`SkinEngine` 只覆盖「QQ 皮肤引擎 / VAS / v2 属性」这一小片。
- **图片（9-patch）**：两条路都要接：
  - framework `Resources.getDrawable(int,Theme)`（按 id 取的 9-patch 必走这条）
  - `SkinEngine.loadDrawable(int)` / `tintConstantState(BaseConstantState,String)`（QQ 皮肤引擎取的图）
- **最省事的 9-patch 方案**：hook `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint(Paint,String,String)Z`，**绕过 `needTint` 判定**，直接用我们色板里的 token 色给 `Paint` 上 `ColorFilter`。这样 9 个 QQ 已知的 9-patch（`qui_bg_nav_primary.9.png` 等）立刻变色，且不影响其它 drawable。

---

## 4. 落地方案（LSPosed API 102）

### 4.1 映射口径

```
resId ──resources.getResourceEntryName(resId)──► "qui_common_bg_top_light"
                                                   │ 去 "qui_common_" / "qui_button_" / "qui_" 前缀、去 ".xml"
                                                   ▼
                                               "bg_top_light"
                                                   │ app/src/main/assets/qq_token_roles.json
                                                   ▼
                                                role = "surface"
                                                   │ MqSkin.previewColor(role)
                                                   ▼
                                             ARGB（如 0xFFF7F2FA）
```

### 4.2 hook 清单

| # | 目标 | 描述符 | 动作 |
|---|---|---|---|
| 1 | `android.content.res.Resources` | `getColorStateList(int, Resources$Theme)` **和** `getColorStateList(int)` | entryName 以 `qui_` 开头 → 返回 `ColorStateList.valueOf(我们的色)` |
| 2 | `android.content.res.Resources` | `getColor(int, Resources$Theme)` **和** `getColor(int)` | 同上 → 返回我们的色 |
| 3 | `android.content.res.Resources` | `getDrawable(int, Resources$Theme)` | entryName 命中 9-patch 名单 → 给 Drawable 挂 ColorFilter |
| 4 | `com.tencent.theme.SkinEngine` | `getColor(int)` | 按 resId→短名→role 替换 |
| 5 | `com.tencent.theme.SkinEngine` | `loadColorStateList(int)` | 替换返回的 `SkinnableColorStateList`（可选） |
| 6 | `com.tencent.theme.SkinEngine` | `loadDrawable(int)` | 命中 9-patch 名单 → 挂 ColorFilter |
| 7 | `com.tencent.mobileqq.vas.theme.api.QUITintHelper` | `tint(Paint, String, String)` | **强制**用我们的 token 色（绕过 needTint） |

> framework 的 1 参与 2 参重载都挂上：`TypedArray` / `Theme.applyStyle` / `Resources.loadDrawable` 内部走哪条不确定，
> 但两个重载都只在「entryName 以 `qui_` 开头」时才接管，代价可忽略。

### 4.3 Kotlin 骨架（可直接粘进 `core/`，只依赖本模块已有的 `MqHook`）

```kotlin
package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.NinePatchDrawable

/**
 * QQ 自有资源树 `r/` 的换色 Hook。
 *
 * 背景（QQ 9.3.85，dex 原文结论）：
 * - 颜色分两条路：framework 的 `Resources.getColorStateList/getColor(int,Theme)`（布局属性）
 *   与 `com.tencent.theme.SkinEngine.getColor/loadColorStateList`（QQ 皮肤引擎 / VAS）。
 * - 9-patch（顶栏 `r/k/qui_bg_nav_primary.9.png`）在 25306 个 XML 里 0 处引用，只能按 id 取，
 *   其像素 = token `qui_common_bg_nav_primary`(#EFF4FF) 烘焙进 PNG。
 * - QQ 自己的 9-patch 染色落在 `com.tencent.mobileqq.vas.theme.api.QUITintHelper.tint(Paint,String,String)`。
 *
 * 所有取值都走「短 token 名 → MD3 角色 → MqSkin.previewColor(role)」，
 * 与已有的 QUIUtil token 覆盖保持同一口径。
 */
object MqResHook {

    private const val TAG = "mq.res"
    private const val SKIN_ENGINE = "com.tencent.theme.SkinEngine"
    private const val TINT_HELPER = "com.tencent.mobileqq.vas.theme.api.QUITintHelper"

    /** QQ 的 9-patch 文件名 → token 短名（与 QQ 自带 tintDrawableMap 同表，可再增补）。 */
    private val NINE_PATCH_TOKENS = mapOf(
        "qui_bg_nav_primary.9.png" to "bg_nav_primary",
        "qui_bg_nav_secondary.9.png" to "bg_nav_secondary",
        "qui_common_bg_nav_aio_bg.9.png" to "bg_nav_aio",
        "skin_header_tab_left_normal.9.png" to "text_nav_secondary",
        "skin_header_tab_left_select.9.png" to "text_nav_secondary",
        "skin_header_tab_middle_normal.9.png" to "text_nav_secondary",
        "skin_header_tab_middle_select.9.png" to "text_nav_secondary",
        "skin_header_tab_right_normal.9.png" to "text_nav_secondary",
        "skin_header_tab_right_select.9.png" to "text_nav_secondary",
    )

    /** resId → 目标色，避免每次都查表 + 反射。 */
    private val colorCache = HashMap<Int, Int>()

    /** 文件名 → 目标色。 */
    private val fileColorCache = HashMap<String, Int>()

    @Volatile
    private var installed = false

    fun install(classLoader: ClassLoader) {
        if (installed) return
        installed = true

        // ---------- ① framework 层：布局属性 + 代码按 id 取的 9-patch ----------
        val resCls = Resources::class.java
        val themeCls = Class.forName("android.content.res.Resources\$Theme")

        MqHook.hookMethod(
            "mq.res.getColorStateList", resCls,
            "getColorStateList", Int::class.java, themeCls
        ) { call ->
            val res = call.thisObject as? Resources
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            val our = ourColorFor(res, id)
            if (our != 0) ColorStateList.valueOf(our) else call.proceed()
        }

        MqHook.hookMethod(
            "mq.res.getColor", resCls,
            "getColor", Int::class.java, themeCls
        ) { call ->
            val res = call.thisObject as? Resources
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            val our = ourColorFor(res, id)
            if (our != 0) our else call.proceed()
        }

        MqHook.hookMethod(
            "mq.res.getDrawable", resCls,
            "getDrawable", Int::class.java, themeCls
        ) { call ->
            val res = call.thisObject as? Resources
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            val d = call.proceed() as? Drawable ?: return@hookMethod null
            tintIfNinePatch(res, id, d)
            d
        }

        // 1 参重载（TypedArray / Theme.applyStyle 可能走这条）
        MqHook.hookMethod(
            "mq.res.getColorStateList1", resCls,
            "getColorStateList", Int::class.java
        ) { call ->
            val res = call.thisObject as? Resources
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            val our = ourColorFor(res, id)
            if (our != 0) ColorStateList.valueOf(our) else call.proceed()
        }
        MqHook.hookMethod(
            "mq.res.getColor1", resCls,
            "getColor", Int::class.java
        ) { call ->
            val res = call.thisObject as? Resources
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            val our = ourColorFor(res, id)
            if (our != 0) our else call.proceed()
        }

        // ---------- ② QQ 皮肤引擎层 ----------
        val engine = try {
            Class.forName(SKIN_ENGINE, false, classLoader)
        } catch (t: Throwable) {
            MqLog.w("SkinEngine not found: ${t.message}"); null
        }
        if (engine != null) {
            MqHook.hookMethod("mq.res.skin.getColor", engine, "getColor", Int::class.java) { call ->
                val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                val our = ourColorFor(null, id)
                if (our != 0) our else call.proceed()
            }
            MqHook.hookMethod(
                "mq.res.skin.loadDrawable", engine,
                "loadDrawable", Int::class.java
            ) { call ->
                val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
                val d = call.proceed() as? Drawable ?: return@hookMethod null
                tintIfNinePatch(null, id, d)
                d
            }
        }

        // ---------- ③ 9-patch 强制染色：绕过 QQ 的 needTint 判定 ----------
        val helper = try {
            Class.forName(TINT_HELPER, false, classLoader)
        } catch (t: Throwable) {
            MqLog.w("QUITintHelper not found: ${t.message}"); null
        }
        if (helper != null) {
            MqHook.hookMethod(
                "mq.res.tintHelper", helper,
                "tint",
                Paint::class.java, String::class.java, String::class.java
            ) { call ->
                val paint = call.arg(0) as? Paint ?: return@hookMethod call.proceed()
                val fileName = call.arg(1) as? String ?: return@hookMethod call.proceed()
                val token = call.arg(2) as? String
                // fileName 形如 "qui_bg_nav_primary.9.png"；token 由 QQ 自己从 tintDrawableMap 取
                val shortName = NINE_PATCH_TOKENS[fileName]
                    ?: token
                    ?: return@hookMethod call.proceed()
                val color = colorOfToken(shortName)
                if (color == 0) return@hookMethod call.proceed()
                paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
                true   // 告诉 QQ「已染色」，别再让它用原色
            }
        }
    }

    /** resId → 短 token 名 → role → 我们的色。返回 0 表示不处理。 */
    private fun ourColorFor(res: Resources?, id: Int): Int {
        val cached = colorCache[id]
        if (cached != 0) return cached
        val name = entryName(res, id) ?: return 0
        if (!name.startsWith("qui_")) return 0          // 只碰 QQ 自有命名空间
        val short = shortToken(name)
        val color = colorOfToken(short)
        if (color != 0) colorCache[id] = color
        return color
    }

    /** 拿资源名：优先用 hook 传入的 Resources 实例，否则用进程 Application 的 Resources。 */
    private fun entryName(res: Resources?, id: Int): String? {
        val r = res ?: MqApp.currentApplication()?.resources ?: return null
        return try {
            r.getResourceEntryName(id)
        } catch (t: Throwable) {
            null
        }
    }

    private fun shortToken(name: String): String {
        var n = name
        if (n.endsWith(".xml")) n = n.removeSuffix(".xml")
        if (n.startsWith("qui_common_")) return n.removePrefix("qui_common_")
        if (n.startsWith("qui_button_")) return n.removePrefix("qui_button_")
        if (n.startsWith("qui_")) return n.removePrefix("qui_")
        return n
    }

    /** 短 token 名 → MD3 角色 → 色板颜色。 */
    private fun colorOfToken(shortName: String): Int {
        val cached = fileColorCache[shortName]
        if (cached != 0) return cached
        val role = MqSkin.tokenRole(shortName) ?: return 0   // ← 见下方说明
        val c = MqSkin.previewColor(role)
        if (c != 0) fileColorCache[shortName] = c
        return c
    }

    /** 给 9-patch / 位图 drawable 挂 ColorFilter。 */
    private fun tintIfNinePatch(res: Resources?, id: Int, d: Drawable) {
        try {
            val name = entryName(res, id) ?: return
            val short = NINE_PATCH_TOKENS[name] ?: return       // 只染 QQ 已知的 9-patch
            val color = colorOfToken(short)
            if (color == 0) return
            if (d is NinePatchDrawable) {
                d.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
            } else {
                d.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
            }
        } catch (t: Throwable) {
            MqLog.w("nine-patch tint failed: ${t.message}")
        }
    }

}
```

> **关于 `MqSkin.tokenRole(shortName)`**：模块当前只有 `qq_token_roles.json` 资产与 `MqSkin.previewColor(role)`。骨架里用到的 `tokenRole()` 请在 `MqSkin` 里补一个 5 行的读取函数（资产 → `Map<String,String>`），例如：
> ```kotlin
> // MqSkin.kt 内新增
> private val tokenRoles: Map<String, String> by lazy { MqAssets.loadJsonMap("qq_token_roles.json") }
> fun tokenRole(shortName: String): String? = tokenRoles[shortName]
> ```
> 若不想改 `MqSkin`，也可以在 `MqResHook` 里自己读 `context.assets.open("qq_token_roles.json")`（模块已有 `MqAssets` 工具类）。

### 4.4 完全独立版（不依赖 `MqHook`，直接用 API 102）

```kotlin
package io.github.haperwu.qqmoremd.core

import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * 最小可编译的 libxposed API 102 骨架（自包含）。
 *
 * 用法：在 onPackageReady 里调用
 *   ResHook.install(classLoader, XposedInterface)
 */
object ResHook {

    fun install(cl: ClassLoader, module: XposedInterface) {
        // 反射取 Class
        val resCls = Class.forName("android.content.res.Resources")
        val themeCls = Class.forName("android.content.res.Resources\$Theme")
        val engineCls = try { Class.forName("com.tencent.theme.SkinEngine", false, cl) } catch (t: Throwable) { null }
        val tintCls  = try { Class.forName("com.tencent.mobileqq.vas.theme.api.QUITintHelper", false, cl) } catch (t: Throwable) { null }

        // 反射取 Method
        fun method(owner: Class<*>, name: String, vararg types: Class<*>): Method? = try {
            owner.getDeclaredMethod(name, *types).also { it.isAccessible = true }
        } catch (t: Throwable) { null }

        // hook(Executable).setId().setExceptionMode(PROTECTIVE).intercept(Hooker)
        fun hook(id: String, m: Method, body: (XposedInterface.Chain) -> Any?) {
            try {
                module.deoptimize(m)
            } catch (ignored: Throwable) { }
            module.hook(m)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        return try {
                            body(chain)
                        } catch (t: Throwable) {
                            try { chain.proceed() } catch (ignored: Throwable) { null }
                        }
                    }
                })
        }

        // ① framework: getColorStateList(int, Theme)
        method(resCls, "getColorStateList", Int::class.java, themeCls)?.let { m ->
            hook("mq.res.getColorStateList", m) { chain ->
                val id = chain.getArg(0) as? Int
                val res = chain.thisObject as? android.content.res.Resources
                val our = if (id != null) ourColor(res, id) else 0
                if (our != 0) android.content.res.ColorStateList.valueOf(our) else chain.proceed()
            }
        }

        // ① framework: getDrawable(int, Theme)
        method(resCls, "getDrawable", Int::class.java, themeCls)?.let { m ->
            hook("mq.res.getDrawable", m) { chain ->
                val id = chain.getArg(0) as? Int
                val res = chain.thisObject as? android.content.res.Resources
                val d = chain.proceed() as? android.graphics.drawable.Drawable
                if (d != null && id != null) tintNinePatch(res, id, d)
                d
            }
        }

        // ② SkinEngine.getColor(int)
        engineCls?.let { c ->
            method(c, "getColor", Int::class.java)?.let { m ->
                hook("mq.res.skin.getColor", m) { chain ->
                    val id = chain.getArg(0) as? Int
                    val our = if (id != null) ourColor(null, id) else 0
                    if (our != 0) our else chain.proceed()
                }
            }
        }

        // ③ QUITintHelper.tint(Paint, String, String)
        tintCls?.let { c ->
            method(c, "tint", android.graphics.Paint::class.java, String::class.java, String::class.java)?.let { m ->
                hook("mq.res.tint", m) { chain ->
                    val paint = chain.getArg(0) as? android.graphics.Paint
                    val file = chain.getArg(1) as? String
                    val token = chain.getArg(2) as? String
                    val short = NinePatchTokens[file] ?: token
                    val color = if (short != null) colorOfToken(short) else 0
                    if (paint == null || color == 0) chain.proceed()
                    else {
                        paint.colorFilter = android.graphics.PorterDuffColorFilter(
                            color, android.graphics.PorterDuff.Mode.SRC_IN)
                        true
                    }
                }
            }
        }
    }

    // ---- 下面这些换成你模块里的实现 ----
    private val NinePatchTokens = mapOf(
        "qui_bg_nav_primary.9.png" to "bg_nav_primary",
        "qui_bg_nav_secondary.9.png" to "bg_nav_secondary",
        "qui_common_bg_nav_aio_bg.9.png" to "bg_nav_aio",
    )
    private fun ourColor(res: android.content.res.Resources?, id: Int): Int = 0
    private fun colorOfToken(short: String): Int = 0
    private fun tintNinePatch(res: android.content.res.Resources?, id: Int, d: android.graphics.drawable.Drawable) { }
}
```

---

## 5. 风险与验证

### 5.1 风险

| 风险 | 说明 | 缓解 |
|---|---|---|
| **误伤第三方 SDK** | hook 的是 framework `Resources`，QQ 进程内所有资源都过 | 只在 `getResourceEntryName(id).startsWith("qui_")` 时接管；QQ 的资源前缀是 `qui_common_`/`qui_button_`，第三方 SDK 不会用这个前缀。**再叠加 `qq_token_roles.json` 命中白名单**（双保险） |
| **性能** | `getColorStateList/getDrawable` 调用频次高 | ① `resId→color` 用 `HashMap` 缓存（模块里 `colorCache`）；② `getResourceEntryName` 只在未命中缓存时调用；③ 未命中直接 `proceed()`，不改动任何行为 |
| **`ColorStateList` 语义丢失** | 原资源可能是多状态 selector | 只对命中白名单的单色 token 替换；返回 `ColorStateList.valueOf(color)` 保持 pressed/disabled 一致；若资源原为多状态，先用 `ColorStateList.valueOf` 会丢状态 → 建议只对**单色** token 生效（`qq_token_roles.json` 里 `*_selector` 类 token 排除） |
| **9-patch 变形** | 用 `PorterDuffColorFilter(SRC_IN)` 会把 9-patch 的渐变/阴影压成纯色 | 提供开关：默认 `SRC_IN`（纯色导航栏），若要保留明暗细节改用 QQ 自己的 `LightingColorFilter(color,color)` |
| **Drawable 复用** | 同一个 Drawable 实例可能被多处复用，挂 ColorFilter 会影响所有使用者 | 只染 QQ 名单里的 9-patch；必要时 `d.mutate()` 后再挂 |
| **热修复（qfix）冲突** | QQ 的类带 `PatchRedirectCenter` 重定向包装（`<clinit>` 里 `sget $redirector_`，方法开头 `hasPatch` 分支） | LSPosed 拦截器在方法体之前执行 → **我们 hook 后不 proceed 即可绕过热修复分支**，反而不冲突 |
| **Hook 时机** | `SkinEngine` 相关类在 QQ 启动后才加载 | `Class.forName(name, false, cl)` 只做类引用不初始化；在 `onPackageReady` 装 hook 即可（方法被调用时才真正初始化） |

### 5.2 真机验证

模块已装在 `3B157N001GB00000`，日志 tag `qqmoremd`：

```bash
# 1) 看 hook 是否装上
adb -s 3B157N001GB00000 logcat -d -s qqmoremd | grep -E "mq\.res|hook ok|hook target missing"

# 2) 确认命中了哪些资源（建议在 hook 里对首次命中的 resId 打一行）
adb -s 3B157N001GB00000 logcat -d -s qqmoremd | grep "res hit"

# 3) 现有 QUI token census（对照用）
adb -s 3B157N001GB00000 logcat -d -s qqmoremd | grep -iE "qui palette|census"
```

**验证清单**

1. `mq.res.getColorStateList` / `mq.res.getDrawable` / `mq.res.skin.getColor` / `mq.res.tint` 四条 `hook ok` 都要出现；出现 `hook target missing` 说明签名写错（回看本报告 §3 描述符）。
2. 顶栏：从 `#EFF4FE` → 色板 `surface`（浅色主题下应是浅灰/淡紫，不是纯白）。
3. 会话列表底：从 `#FFFFFF` → 色板 `surface`。
4. **回归检查**：底部标签栏、搜索框、聊天气泡、纯文字区域颜色**不得改变**（这些是 token 表驱动的，模块原有覆盖必须仍然生效）→ 若它们变了，说明 framework hook 覆盖面过宽，把 `qui_` 前缀判断收紧。
5. **哨兵模式**：把 `ourColorFor` 临时改成恒返回 `0xFF00FF`（洋红），凡是变洋红的地方 = 走了本 hook 的路径，一眼看清覆盖面。

---

## 6. 置信度汇总

| 结论 | 置信度 | 依据 |
|---|---|---|
| APK 顶层 `r/` 是混淆后的 `res/`，dex 无 `r/` 字面路径 | 高 | 目录清单 + 全量字符串扫描 |
| `SkinEngine.loadColorStateList` / `loadConstantState` 里拿到 `r/l/xxx.xml`、`r/k/xxx.9.png` | 高 | dex 指令原文 |
| 布局属性走 framework 2 参重载（`getColorStateList(int,Theme)` 等） | 高 | `v2/a.d` 只处理 3 个 QQ 自定义属性 + 92 个 XML 引用统计 |
| `0x7f083d97`（顶栏 9-patch）全树 0 引用 | 高 | 25306 个 XML 全扫 |
| `QUITintHelper.tintDrawableMap` 9 条 + tint 实现 | 高 | dex 指令原文 |
| `QUIUtil.getCurrentTokenMap` 键为短名 | 高 | dex 指令原文 |
| token `qui_common_bg_nav_primary`=#EFF4FF ≈ 顶栏 `#EFF4FE` | 中 | 数值接近 + 9-patch 烘焙常识；未在像素级逐点比对 |
| 顶栏 9-patch 具体由哪行代码按 id 取 | **低（未解）** | 无直接 const 引用（只有 QZone 与 ResGuardIgnoreCollection），需运行时 trace |
| `r/l/qui_common_bg_top_light.xml` 是否真的被会话列表使用 | 中 | 92 个 XML 引用里包含 `qui_cardlist_item_bg.xml` 等强相关布局，但未逐一定位到「会话列表那一项」 |

### 6.1 未解 / 建议后续

1. **顶栏 9-patch 的取用点**：建议在模块里 hook `android.content.res.Resources.getDrawable(int,Theme)` 后打印 `getResourceEntryName(id)`，看是否出现 `qui_bg_nav_primary`；若出现即证实走 framework 路径（方案 ①③ 生效）。若不出现，则它走 `SkinEngine.loadDrawable`（方案 ② 生效）。
2. **`SkinEngine.mResources` 字段名**：本报告用 `mResources` 表述（由 `getColor`/`loadColorStateList` 的 `mResources.getValue(...)` 推断）；若需要跨类取 `Resources`，请先用 `MqReflect.instanceField` 反射确认字段名后再写死。
3. **`qq_token_roles.json` 是否要剔除 `*_selector` token**：多状态 token 不适合用单色替换，建议在 `tokenRole()` 里过滤掉以 `_selector` 结尾的 key。

---

## 7. 工具

| 脚本 | 作用 |
|---|---|
| `tools/skinprobe/resid_scan.py` | DEX 指令级扫描内联 const（资源 id / 魔数），定位「谁在用这个资源 id」 |
| `tools/skinprobe/callers.py` | 方法引用/调用点查询（`--list`/`--callee`/`--owner`/`--out`） |
| `tools/skinprobe/dexasm.py` | 迷你反汇编器（35c/3rc 寄存器解码正确、参数自动命名、invoke 目标解析） |
| `tools/skinprobe/find_invokes.py` | 精确匹配调用点（`--name`/`--owner`/`--param`） |
| `tools/skinprobe/res_ref_scan.py` | 解码 APK `r/` 下全部 XML，统计某资源 id 的引用分布 |
| `tools/skinprobe/tokens.py` | 导出 `qui_token_config.json` 的短名 token 表，并标出 `qq_token_roles.json` 的覆盖情况 |

用法示例：

```bash
python3 tools/skinprobe/resid_scan.py --instr 0x7f083d97          # 谁内联了这个资源 id
python3 tools/skinprobe/dexasm.py --class 'Lcom/tencent/theme/SkinEngine;' --method getColor
python3 tools/skinprobe/find_invokes.py --name tint --owner 'Lcom/tencent/theme/SkinEngine;'
python3 tools/skinprobe/res_ref_scan.py --root .apk/qq-9.3.85.apk/r --id 0x7f0612d4
```
