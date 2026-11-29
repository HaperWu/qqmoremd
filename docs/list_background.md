# QQ 9.3.85 消息页「会话列表行」白底来源分析

> 目标：定位消息页会话列表（RecyclerView 行）的白色背景 `#FFFFFF` 究竟从哪来，并给出可落地的 LSPosed API 102 hook 方案。
> 方法：全部结论基于 **dex 字节码**（官方 `dexdump -d`）与 APK 资源表（`aapt2 dump`）静态分析，未使用真机动态验证（按分工要求不碰设备）。
> 目标 APK：`.apk/qq-9.3.85.apk`（versionCode 16920），dex 位于 `.apk/dex/classes.dex … classes42.dex`。

---

## 0. 一句话结论

**白底 = QUI token `fill_light_primary`（resId `0x7f0612f8` = `color/qui_common_fill_light_primary`，值 `#FFFFFFFF`），它由 `ChatsColorCache.i(Context)` 取出后经 `com.tencent.qqnt.util.c.b(int,int)` 用 `new ColorDrawable(int)` 构造进 `StateListDrawable`，最后由 `com.tencent.qqnt.chats.core.itempart.background.b.a(item,view)` 调用 `View.setBackground(Drawable)` 铺到每一行上。**

置信度：**高（0.95）**。完整证据链见 §2，每一段都是 dex 原文。

---

## 1. 为什么之前 hook 全部落空

| 之前的假设 | 实际情况（dex 实证） |
| --- | --- |
| 白底是 `View.setBackgroundColor(int)` 画的 | 从不走 setBackgroundColor，走 `View.setBackground(Drawable)`（参数是 `StateListDrawable`，不是 `ColorDrawable`） |
| `ColorDrawable.setColor(int)` 会被调用 | **从不调用**；是 `new ColorDrawable(int)` 构造函数一次性定色 |
| `Resources.getColor(int)` 是取色入口 | 实际是 **2 参重载** `Resources.getColorStateList(int, Theme)` → `ColorStateList.getDefaultColor()` |
| `GradientDrawable.setColor` | 背景是 `StateListDrawable`，没有 GradientDrawable |
| 白底来自 QUI 渲染层缓存位图 | **不是**。是纯 `ColorDrawable`，没有位图参与，也没有 `Canvas.drawBitmap` |
| 白底来自列表容器背景 | **不是**。截图中容器背景是浅粉米色，白色严格按 5 行 × 195px 行高逐行出现 |

> 附带线索：之前若 hook 了 `View.setBackground` 但只按参数类型过滤，会看到 `StateListDrawable` 而误判"没命中"。
> 真正需要盯的是 `ColorDrawable` 的**构造**或 `getColorStateList(int,Theme)`。

---

## 2. 完整调用链（dex 原文）

### 2.1 行 View 本身不设背景

`com.tencent.qqnt.chats.kit.x2k.ChatRecentContactItemLayout`（classes3.dex，`public final`，extends `Ljava/lang/Object;`，implements `Landroidx/viewbinding/ViewBinding;`）

* 13 个实例字段 a..m（`SwipeMenuLayout` / `ImageView` / `RecentAvatarViewWrapper` / `SingleLineTextView` / `RollingTextView` / `RelativeLayout` / `LinearLayoutCompat` / `FrameLayout` …）
* 唯一真正搭 UI 的方法是 `m(Landroid/content/Context;)Lcom/tencent/qqnt/widget/SwipeMenuLayout;`（约 1585 字节码）
  → **该方法内部没有任何 `setBackground` / `getColor` / `getDrawable` 调用**。

结论：行的背景**全部由外部的 background processor 注入**，不在布局类里。

### 2.2 background processor（`IBackgroundProcessor` 等价物）

`com.tencent.qqnt.chats.inject.background.a`（classes3.dex + classes13.dex）
```
Access flags : 0x0401 (PUBLIC ABSTRACT)
Superclass   : 'Ljava/lang/Object;'
唯一抽象方法  : public abstract void a(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;Landroid/view/View;)V
```
全部实现类（全 42 个 dex 扫出，共 3 个）：

| 实现类 | dex | 用途 |
| --- | --- | --- |
| `com.tencent.qqnt.chats.core.itempart.background.b` | classes3 | **会话列表行背景（就是它）** |
| `com.tencent.mobileqq.activity.home.chats.background.QQTopBackgroundProcessor` | classes13 | 顶部（搜索/发现） |
| `com.tencent.mobileqq.matchfriend.reborn.content.msg.nt.e` | classes3 | 匹配好友（无关） |

`com.tencent.qqnt.chats.core.itempart.background.a`（classes3）本身**不是**处理器，而是注册表：静态 `ArrayList .b` 在 `<clinit>` 里塞进上面两个实例，实例字段 `.a` 是处理器列表。

### 2.3 ★ 会话列表行背景的真正执行者

`com.tencent.qqnt.chats.core.itempart.background.b`（classes3.dex，`public final`，extends `...inject.background.a`）

dex 原文（`/tmp/qqwork/out/itempart_background_b.txt`）：
```
93a2e0:  |[93a2e0] com.tencent.qqnt.chats.core.itempart.background.b.a:(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;Landroid/view/View;)V
93a326: 6e10 c6d0 0900  |001b: invoke-virtual {v9}, Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;.n:()I // method@d0c6
93a32c: 0a00            |001e: move-result v0
93a32e: 1302 6800       |001f: const/16 v2, #int 104 // #68
93a332: 3320 0300       |0021: if-ne v0, v2, 0024 // +0003
93a336: 0e00            |0023: return-void                 ← item 类型 != 104 直接返回
93a338: 6e10 b3d0 0900  |0024: invoke-virtual {v9}, Lcom/tencent/qqnt/chats/core/adapter/itemdata/j;.E:()Z // method@d0b3
...
93a364: 6205 375d       |003a: sget-object v5, Lcom/tencent/qqnt/chats/utils/ChatsColorCache;.a:...ChatsColorCache; // field@5d37
93a368: 6e10 e004 0a00  |003c: invoke-virtual {v10}, Landroid/view/View;.getContext:()Landroid/content/Context; // method@04e0
93a36e: 0c06            |003f: move-result-object v6
93a37a: 6e20 cfd3 6500  |0045: invoke-virtual {v5, v6}, Lcom/tencent/qqnt/chats/utils/ChatsColorCache;.c:(Landroid/content/Context;)Landroid/graphics/drawable/Drawable; // method@d3cf   ← 置顶态
93a384: 6e20 ced3 6500  |004a: invoke-virtual {v5, v6}, Lcom/tencent/qqnt/chats/utils/ChatsColorCache;.b:(Landroid/content/Context;)Landroid/graphics/drawable/Drawable; // method@d3ce   ← 普通态
93a38c: 6e20 0d05 5a00  |004e: invoke-virtual {v10, v5}, Landroid/view/View;.setBackground:(Landroid/graphics/drawable/Drawable;)V // method@050d
```

* `item.n()` = `itemdata.j.c:I`（item 类型字段）。
* `item.E()` + `GuildLayoutManager.a.m()` 组合出「是否置顶」→ 决定用 `c(ctx)`（置顶）还是 `b(ctx)`（普通）。
* **全 chats 包内 `View.setBackground` 只有这一处调用**（`tools/listbg/callsite.py` 在 classes3 全量扫描）→ 改这里或改它上游都能精准命中会话列表行。

### 2.4 颜色缓存 `ChatsColorCache`

`com.tencent.qqnt.chats.utils.ChatsColorCache`（classes3.dex，单例 `.a`）

| 方法 | 描述符 | 说明 |
| --- | --- | --- |
| `b` | `(Landroid/content/Context;)Landroid/graphics/drawable/Drawable;` | **普通行背景 drawable** |
| `c` | `(Landroid/content/Context;)Landroid/graphics/drawable/Drawable;` | **置顶行背景 drawable** |
| `i` | `(Landroid/content/Context;)I` | **普通行背景色** = `m(ctx, 0x7f0612f8)` |
| `j` | `(Landroid/content/Context;)I` | 按下/聚焦色 = `quicommon.a.a(i(ctx), m(ctx, 0x7f061317\|0x7f061315))` |
| `k` | `(Landroid/content/Context;)I` | 置顶底色 = `quicommon.a.a(i(ctx), m(ctx, 0x7f061314))` |
| `l` | `(Landroid/content/Context;)I` | 置顶叠加 = `quicommon.a.a(k(ctx), m(ctx, 0x7f061315))` |
| **`m`** | **`(Landroid/content/Context;I)I`** | **颜色总闸**（所有颜色都从这里出） |
| `p` | `()V` | 清空静态颜色缓存（`.d/.e/.f/.g/.h/.i/.j/.k` 置 null） |
| `n` | `()V` | 注册广播 `com.tencent.qplus.THEME_INVALIDATE` |
| `o` | `(Landroid/content/Context;)V` | 主题变更后重算并写 `.l` |

`b(Context)` 原文：
```
invoke-virtual {v3, v4}, Lcom/tencent/qqnt/chats/utils/ChatsColorCache;.i:(Landroid/content/Context;)I
invoke-virtual {v3, v4}, Lcom/tencent/qqnt/chats/utils/ChatsColorCache;.j:(Landroid/content/Context;)I
invoke-virtual {v0, v1, v4}, Lcom/tencent/qqnt/util/c;.b:(II)Landroid/graphics/drawable/StateListDrawable;
```
`i(Context)` 原文（逻辑）：
```
sget-object v0, ChatsColorCache;.h      ← 命中缓存直接返回
const v0, #0x7f0612f8                    ← color/qui_common_fill_light_primary
invoke-virtual {v3, v4, v0}, ChatsColorCache;.m:(Context;I)I
sput-object v0, ChatsColorCache;.h
```

### 2.5 ★ 颜色总闸 `m(Context,int) : int`

dex 原文（`/tmp/qqwork/out/ChatsColorCache.txt`）：
```
94ae78: invoke-virtual/range {v17}, Landroid/content/Context;.getResources:()Landroid/content/res/Resources;
94ae82: 6e30 5602 2103   |0027: invoke-virtual {v1, v2, v3}, Landroid/content/res/Resources;.getColorStateList:(ILandroid/content/res/Resources$Theme;)Landroid/content/res/ColorStateList; // method@0256
94ae96: 6e10 4b02 0100   |0031: invoke-virtual {v1}, Landroid/content/res/ColorStateList;.getDefaultColor:()I // method@024b
94aeca: 1b09 5cab 0000   |004b: const-string/jumbo v9, "chats_list_qui_color_switch" // string@0000ab5c
94aed0: 6e30 8ed6 9608   |004e: invoke-virtual {v6, v9, v8}, Lcom/tencent/qqnt/freesia_wrapper/FreesiaWrapperImpl;.isSwitchOn:(Ljava/lang/String;Z)Z // method@d68e
94af88: 7230 71bf 3902   |00aa: invoke-interface {v9, v3, v2}, Lcom/tencent/qqnt/aio/adapter/api/IAIOTokenUtilsApi;.getRealTokenColorNoCache:(Ljava/lang/String;I)I // method@bf71
```

即：
1. `resColor = ctx.resources.getColorStateList(resId, null).getDefaultColor()`
2. 若 Freesia 开关 `chats_list_qui_color_switch` 打开 → 再用 `IAIOTokenUtilsApi.getRealTokenColorNoCache(tokenName, resColor)` 取 QUI token 真色覆盖。
3. token 短名来自静态表 `ChatsColorCache.b`（`Map<Integer resId, String tokenShortName>`），`<clinit>` 里建立。

`ChatsColorCache.b` 静态表（dex 实证，key = resId）：
| resId | token 短名 | 资源名（aapt2） |
| --- | --- | --- |
| **0x7f0612f8** | **`fill_light_primary`** | `color/qui_common_fill_light_primary` ← **行背景** |
| 0x7f0612f9 | `fill_light_primary_pressed` | `color/qui_common_fill_light_primary_pressed` (#FFE4E4E4) |
| 0x7f061314 | `overlay_light` | `color/qui_common_overlay_light` |
| 0x7f061315 | `overlay_standard_primary` | `color/qui_common_overlay_standard_primary` |
| 0x7f061317 | `overlay_standard_tertiary` | `color/qui_common_overlay_standard_tertiary` |
| 0x7f061334 | `text_primary` | `color/qui_common_text_primary` |
| 0x7f06133d | `text_secondary` | `color/qui_common_text_secondary` |
| 0x7f061345 | `text_tertiary` | `color/qui_common_text_tertiary` |
| 0x7f06131e | `text_allwhite_primary` | `color/qui_common_text_allwhite_primary` |

### 2.6 ★ 白底像素的诞生点：StateListDrawable + ColorDrawable

`com.tencent.qqnt.util.c`（classes3.dex，单例 `.a`）→ `b(II)Landroid/graphics/drawable/StateListDrawable;`（`public final`）

dex 原文（`/tmp/qqwork/out/qqnt_util_c.txt`）：
```
99a6c4:  |[99a6c4] com.tencent.qqnt.util.c.b:(II)Landroid/graphics/drawable/StateListDrawable;
99a722: 2200 3301        |0027: new-instance v0, Landroid/graphics/drawable/StateListDrawable; // type@0133
99a726: 7010 1603 0000   |0029: invoke-direct {v0}, Landroid/graphics/drawable/StateListDrawable;.<init>:()V // method@0316
99a72c: 1402 a700 0101   |002c: const v2, #float 2.3694e-38 // #010100a7      ← android.R.attr.state_pressed
99a732: 2410 a64e 0200   |002f: filled-new-array {v2}, [I
99a73a: 2203 2c01        |0033: new-instance v3, Landroid/graphics/drawable/ColorDrawable; // type@012c
99a73e: 7020 f102 6300   |0035: invoke-direct {v3, v6}, Landroid/graphics/drawable/ColorDrawable;.<init>:(I)V // method@02f1   ← p1 = 按下态色
99a744: 6e30 1703 2003   |0038: invoke-virtual {v0, v2, v3}, Landroid/graphics/drawable/StateListDrawable;.addState:([ILandroid/graphics/drawable/Drawable;)V
99a74b: 1402 a100 0101   |003b: const v2, #float 2.3694e-38 // #010100a1      ← android.R.attr.state_focused
99a758: 2203 2c01        |0042: new-instance v3, Landroid/graphics/drawable/ColorDrawable;
99a75c: 7020 f102 6300   |0044: invoke-direct {v3, v6}, Landroid/graphics/drawable/ColorDrawable;.<init>:(I)V   ← p1 = 按下态色
99a762: 6e30 1703 2003   |0047: invoke-virtual {v0, v2, v3}, Landroid/graphics/drawable/StateListDrawable;.addState:...
99a768: 2316 a64e        |004a: new-array v6, v1, [I                    ← v1 = 0，空 state 数组 = 默认态
99a76c: 2201 2c01        |004c: new-instance v1, Landroid/graphics/drawable/ColorDrawable;
99a770: 7020 f102 5100   |004e: invoke-direct {v1, v5}, Landroid/graphics/drawable/ColorDrawable;.<init>:(I)V // method@02f1   ← ★ p0 = 普通态色（白底）
99a776: 6e30 1703 6001   |0051: invoke-virtual {v0, v6, v1}, Landroid/graphics/drawable/StateListDrawable;.addState:...
99a77c: 1100              |0054: return-object v0
```
* 参数顺序：**p0 = 普通态色，p1 = 按下/聚焦态色**。
* 默认态（空 state 数组）用的就是 **p0** → `ChatsColorCache.b()` 传的 p0 = `i(ctx)` = `fill_light_primary` = **#FFFFFFFF**。
* 白底是 `new ColorDrawable(0xFFFFFFFF)`，**不经过 `setColor`**。

### 2.7 资源值确认

`r/l/qui_common_fill_light_primary.xml`（APK 内 compiled XML，`tools/listbg/axml.py` 解出）：
```xml
<selector>
  <item android:color="#FFFFFFFF" />
</selector>
```
`r/l/qui_common_fill_light_primary_pressed.xml` → `android:color="#FFE4E4E4"`
`r/g/qui_common_fill_light_primary_bg.xml` → `<shape><solid android:color="@0x7F0612F8"/></shape>`（列表容器用同一个 color）

### 2.8 颜色混合算法

`com.tencent.biz.qui.quicommon.a.a(II)I`（classes3.dex，`public static`）：把 p1 按 `alpha/255` 浮点叠到 p0 上；p0 完全不透明时直接返回 p0。
→ QQ 的 overlay 色（0x7f061314/0x7f061315/0x7f061317）是**半透明**的，换色时必须保留原 alpha，否则按下态会糊成实色块。

### 2.9 排除项

| 假设 | 结论 | 依据 |
| --- | --- | --- |
| 白底来自 `ListViewBackgroundView`（容器背景） | **排除** | 截图中容器背景是浅粉米色；白色严格按 5 行 × 195px 出现（uiautomator：5 个 `id/obs` 行 bounds y=407..1382） |
| 白底来自 `ChatRecentContactItemLayout` 自身 | **排除** | `m(Context)` 内部无任何 setBackground/getColor |
| 白底来自 QUI 缓存位图 / `Canvas.drawBitmap` | **排除** | 背景链上没有任何位图，全是 `ColorDrawable` |
| 之前 hook 的 `View.setBackground` 没命中 | **其实是命中了**，但参数是 `StateListDrawable` | §2.3 |

---

## 3. 三个候选 hook 点（按性价比排序）

> 公共约束（LSPosed API 102 / `MqHook`）：
> * handler 的返回值类型必须与被 hook 方法的返回类型**一致**，否则 LSPosed 抛 `ClassCastException`；
> * 被 hook 方法返回 `void` 时，handler **必须返回 `null`**；
> * 返回原始类型（`int`）时 handler 必须返回对应的装箱值，**不能返回 null**（否则拆箱 NPE）。

### ★ 候选 1（推荐）：`ChatsColorCache.m(Context, int) : int`

| 项 | 值 |
| --- | --- |
| 目标类 | `com.tencent.qqnt.chats.utils.ChatsColorCache` |
| 方法 | `m` |
| 完整描述符 | `m(Landroid/content/Context; I) I` |
| 返回类型 | `int`（handler 必须返回 `Int`） |
| 命中时机 | 会话列表所有颜色（行底色/按下色/置顶底色/标题色/摘要色）的**唯一出口** |
| 换色做法 | `proceed()` 拿到原色 → 用 `resId` 查 token 短名 → `MqQuiHook.roleForToken(token)` → `MqSkin.previewColor(role)` → **保留原 alpha** 后返回 |
| 副作用 | 会同时改到行底色 + 标题色 + 摘要色（可用 token 表精确控制：只处理 `fill_light_primary` / `fill_light_primary_pressed` / `overlay_*`） |
| 风险 | 低-中：`ChatsColorCache` 只服务会话列表；但注意 `m()` 也被 `i/j/k/l` 用作 overlay 底色来源 |

**为什么排第一**：一处 hook 覆盖普通态 + 按下态 + 置顶态，且拿到的是**带 resId 的语义上下文**，可以精确映射到 QUI token → MD3 角色，不需要猜颜色。

### 候选 2：`ChatsColorCache.b(Context) : Drawable`（普通行）/ `c(Context) : Drawable`（置顶行）

| 项 | 值 |
| --- | --- |
| 目标类 | `com.tencent.qqnt.chats.utils.ChatsColorCache` |
| 方法 | `b` / `c` |
| 完整描述符 | `b(Landroid/content/Context;) Landroid/graphics/drawable/Drawable;`<br>`c(Landroid/content/Context;) Landroid/graphics/drawable/Drawable;` |
| 返回类型 | `Drawable`（handler 必须返回 `Drawable`，返回 null 等于清空背景） |
| 命中时机 | **每次绑定一行**都会调用 → 换色即时生效，不用刷列表 |
| 换色做法 | 拿到原 drawable，若是 `StateListDrawable` 就按 `getStateSet(i)` 逐个重建：默认态颜色用 `MqSkin.resolve(0, color, resources)`（id=0 = 按颜色原值查表）换掉，其余 state 用「相对默认态的 RGB 偏移」平移到新底色上（这样按下态不会比常态更亮） |
| 副作用 | 小：只影响会话列表行背景 |
| 风险 | 中：这是"按颜色值"映射（白 → surface），不如候选 1 精确；overlay 半透明色可能匹配不到表 |

> 变体（更干净）：直接 hook `com.tencent.qqnt.util.c.b(II)Landroid/graphics/drawable/StateListDrawable;` —— 能同时拿到 p0/p1 两个语义色（普通/按下）。
> 该方法在 classes3 里**只有两个调用点**（`ChatsColorCache.b` / `ChatsColorCache.c`），爆炸半径极小。

### 候选 3：`itempart.background.b.a(itemdata.j, View) : void`（最末端）

| 项 | 值 |
| --- | --- |
| 目标类 | `com.tencent.qqnt.chats.core.itempart.background.b` |
| 方法 | `a` |
| 完整描述符 | `a(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j; Landroid/view/View;) V` |
| 返回类型 | `void`（handler **必须返回 null**） |
| 命中时机 | 每次行背景被设置时（chats 包内唯一 `View.setBackground` 调用点） |
| 换色做法 | `proceed()` 让 QQ 正常设完背景，再把 `view.background`（`StateListDrawable`）按候选 2 的方式重建并 `setBackground` 回去 |
| 副作用 | 小：只影响会话列表行 |
| 风险 | 中-低：需要多一步重建；且 `item.n() != 104` 的行（其它类型）不受影响 |

> 若不想重建 drawable，也可以在这个 hook 里 `view.setBackground(ColorDrawable(目标色))` —— 最粗暴但最稳（会丢失按下态）。

---

## 4. 推荐方案（候选 1）的 Kotlin 核心逻辑

完整可编译版本见 **`docs/list_background_snippet.kt`**（已用 `tools/listbg/verify_snippet.sh` 编译验证通过）。

核心（≤20 行）：

```kotlin
// hook: ChatsColorCache.m(Context, int) : int
MqHook.hookMethod("mq.chats.bg.tokenColor", cacheClass, "m",
                   Context::class.java, Int::class.java) { call ->
    val original = call.proceed() as? Int ?: 0          // 先拿原值
    val resId = call.arg(1) as? Int ?: 0
    if (resId == 0 || original == 0) return@hookMethod original

    val token = TOKEN_BY_RES_ID[resId]                   // 0x7f0612f8 -> "fill_light_primary"
    val role = token?.let { MqQuiHook.roleForToken(it) }  // -> "surface"
    if (role == null) return@hookMethod original

    val color = MqSkin.previewColor(role)                // 当前色板里的 surface
    if (color == 0) return@hookMethod original
    (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())  // 保留原 alpha
}
```

配套必须做的两件事：

1. **清 QQ 的颜色缓存**：`ChatsColorCache` 把颜色缓存在 `static volatile` 字段（`.d/.e/.f/.g/.h/.i/.j/.k`）里。
   换色板/换主题后必须清空，否则 QQ 会一直用旧色。
   官方自带清缓存入口是 `ChatsColorCache.p()V`（把这些字段全部置 null），但它是 `private/public final` 实例方法，hook 更稳的做法是反射把这些静态字段置 null。
2. **让列表重绑**：`invalidate()` 里 `MqResHook.invalidate()` + 清缓存 + `row.post { adapter.notifyDataSetChanged() }`（必须在 layout 之外 post，否则 RecyclerView 抛 `IllegalStateException`）。

---

## 5. 模块自带的 token 角色表（现成可用）

`app/src/main/assets/qq_token_roles.json`（194 条）已经包含：

| token 短名 | MD3 角色 |
| --- | --- |
| `fill_light_primary` | **`surface`** |
| `fill_light_primary_pressed` | `surface` |
| `overlay_light` | `on_surface` |
| `overlay_standard_primary` / `overlay_standard_tertiary` | `on_surface` |
| `text_primary` | `on_surface` |
| `text_secondary` | `text_secondary` |
| `text_tertiary` | `text_disabled` |
| `text_allwhite_primary` | `on_primary` |

所以 `MqQuiHook.roleForToken("fill_light_primary")` 直接给出 `"surface"`，`MqSkin.previewColor("surface")` 拿到当前色板的 surface 色。

> 注意：浅色主题下 `surface` 本身就很接近白（#FFFBFE 一类）。若目标是「把纯白换成带色调的列表底色」，
> 在 snippet 里把 `ROW_BG_ROLE_OVERRIDE` 设成 `"surface_container"` / `"surface_container_low"` 即可。

---

## 6. 置信度标注

| 结论 | 置信度 | 依据 |
| --- | --- | --- |
| 白底 = `fill_light_primary` = `#FFFFFFFF` | **高 0.95** | 资源 XML + `ChatsColorCache.i()` 的常量 + `util.c.b` 的 p0 落点，三处独立互证 |
| 承载白底的是 `StateListDrawable`（非 ColorDrawable/位图） | **高 0.95** | dex 原文 `new StateListDrawable()` + 三次 `addState` |
| 白底逐行（不是容器背景） | **高 0.9** | 截图 + uiautomator bounds（5 行 × 195px）；容器背景是浅粉 |
| `item.n() == 104` 即最近联系人行类型 | **中高 0.8** | 静态分析没能闭环到 104 的赋值点，但行背景 processor 只对 104 生效且截图为白色 → 行为一致 |
| `ChatsColorCache.b/c` 是会话列表行背景的唯一来源 | **高 0.9** | chats 包内 `View.setBackground` 唯一调用点 + `util.c.b` 只有两个调用点 |
| 候选 1 hook 能覆盖按下态/置顶态 | **中 0.75** | 静态推导（`i/j/k/l` 全部经 `m()`），未做真机验证 |

---

## 7. 复现方法（脚本）

```bash
# 1) 官方 dexdump 反汇编（42 个 dex 缓存到 /tmp/qqwork/ddump_cache）
python3 tools/listbg/ddump.py .apk/dex/classes3.dex 'Lcom/tencent/qqnt/chats/utils/ChatsColorCache;'

# 2) 在 dexdump 文本里找某个调用点属于哪个 class.method
python3 tools/listbg/callsite.py /tmp/qqwork/ddump_cache/classes3.dex.txt \
        'Landroid/view/View;\.setBackground:' 'com\.tencent\.qqnt\.chats'

# 3) 找某个常量出现在哪些 chats 方法里
python3 tools/listbg/find_const.py /tmp/qqwork/ddump_cache/classes3.dex.txt \
        '#int 104\b' 'com\.tencent\.qqnt\.chats'

# 4) 资源 id → 资源名
grep "0x7f0612f8" .apk/qq_resources.txt

# 5) 解 APK 内 compiled XML（拿 fill_light_primary 的 #FFFFFFFF）
python3 tools/listbg/axml.py .apk/qq-9.3.85.apk r/l/qui_common_fill_light_primary.xml

# 6) 编译校验 Kotlin 骨架
bash tools/listbg/verify_snippet.sh
```

工具清单：

| 文件 | 作用 |
| --- | --- |
| `tools/listbg/ddump.py` | 官方 `dexdump -d` 全文缓存 + 按 `Class descriptor :` 切类 |
| `tools/listbg/callsite.py` | 在 dexdump 文本里定位调用点所属 class.method |
| `tools/listbg/find_const.py` | 在 dexdump 文本里定位常量出现位置 |
| `tools/listbg/axml.py` | 解 APK 内 compiled binary XML（看 drawable/color 的真实值） |
| `tools/listbg/extract_class.py` | 从前人留下的 dexdump 文本 dump 里切出单个类 |
| `tools/listbg/dxdis.py` | 自写 DEX 解析 + Dalvik 反汇编（快速 xref / impls 扫描用） |
| `tools/listbg/validate_against_dexdump.py` | 自写反汇编器 vs 官方 dexdump 的一致性校验 |
| `tools/listbg/calib_35c.py` | 35c/3rc 位布局标定脚本 |
| `tools/listbg/verify_snippet.sh` | 用 kotlin-compiler-embeddable + android.jar 校验 Kotlin 骨架 |

---

## 8. 附：自写反汇编器的编码结论（供后续复用）

官方 `dexdump` 落地后，用它把自写反汇编器 `dxdis.py` 的编码全部校准（结论与 AOSP 一致）：

* `23x`（`op vAA, vBB, vCC`）= **A=byte1, B=byte2, C=byte3**（各占整字节，**不是** nibble 打包）；
  语义实证：`aput-object` 连续写入数组时索引序列只有按整字节读才自洽。
* `22b`（`op vA, vB, #+CC`）= A=byte1&0xF、B=byte2、literal=byte3（有符号）；
  语义实证：`e100 0008` 必须读成 `shr-int/lit8 v0, v0, #8`（nibble 读法会变成 shift #0 的废指令）。
* `35c` = unit0.byte1=(count<<4)|G，unit1=method index，unit2 = C|D|E|F 打包；实际使用前 count 个 (C,D,E,F,G)。
* `3rc` = unit0.byte1=count，unit1=method index，unit2=首寄存器。
* `22c`/`12x` = byte1 高低 nibble 装两个寄存器，16 位索引在 byte2..3。
* lit16 组 = `0xd0..0xd7`（add/rsub/mul/div/rem/and/or/xor）；
  lit8 组 = `0xd8..0xe2`（add/rsub/mul/div/rem/and/or/xor/shl/shr/ushr）；`0xe3+` 未使用。

校验状态（`tools/listbg/validate_against_dexdump.py`，官方 dexdump 为基准）：

| 类 | 指令数（dexdump / dxdis） | differences |
| --- | --- | --- |
| `ChatRecentContactItemLayout` | 2027 / 2027 | **0** |
| `ChatsColorCache` | 675 / 675 | **0** |
| `chats.core.itempart.background.b` | 121 / 121 | **0** |
| `qqnt.util.c` | 94 / 94 | **0** |
