package io.github.haperwu.modernqq.core

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import java.lang.ref.WeakReference

/**
 * QQ 9.3.85 消息页「会话列表行」白色背景（#FFFFFF）换色 Hook —— 可直接落地的骨架。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 根因（详见 docs/list_background.md，dex 实证）
 *
 *   ChatRecentContactItemLayout.m(Context)              // 只搭 UI，不设背景
 *        └─ com.tencent.qqnt.chats.core.itempart.background.b
 *              .a(itemdata.j, View)                      // 仅对 item.n()==104 生效
 *                   ├─ item.E() ? ChatsColorCache.c(ctx) : ChatsColorCache.b(ctx)
 *                   │     ChatsColorCache.b(ctx)
 *                   │        └─ com.tencent.qqnt.util.c.b(i(ctx), j(ctx))
 *                   │             └─ new StateListDrawable()
 *                   │                  ├─ pressed/focused → new ColorDrawable(按下色)
 *                   │                  └─ default         → new ColorDrawable(普通色)  ← 白底在这
 *                   │        i(ctx) = m(ctx, 0x7f0612f8)
 *                   │             = Resources.getColorStateList(0x7f0612f8, null)
 *                          .getDefaultColor()                     // = 0xFFFFFFFF
 *                   └─ view.setBackground(drawable)
 *
 *   0x7f0612f8 = color/qui_common_fill_light_primary
 *              = QUI token 短名 "fill_light_primary"
 *              = r/l/qui_common_fill_light_primary.xml → <selector><item color="#FFFFFFFF"/>
 *
 *   ⇒ 白底就是 QUI token `fill_light_primary` 的默认色 #FFFFFFFF，经
 *     `new ColorDrawable(int)` 构造（不走 setColor），再由 View.setBackground(Drawable) 铺上去。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 三个候选 hook 点（本文件按性价比排序，★ 为推荐）
 *
 *   ★1. com.tencent.qqnt.chats.utils.ChatsColorCache
 *        m(Landroid/content/Context; I) I                —— 会话列表所有颜色的唯一出口
 *      · 能精确按 resId 映射到 QUI token，再 token→角色→色板色。
 *      · 返回类型 int：handler 必须返回 Int（不能 null，否则拆箱 NPE）。
 *
 *   2. com.tencent.qqnt.chats.utils.ChatsColorCache
 *        b(Landroid/content/Context;) Landroid/graphics/drawable/Drawable;   —— 行背景 drawable 入口
 *        c(Landroid/content/Context;) Landroid/graphics/drawable/Drawable;   —— 置顶行背景入口
 *      · 每次绑定行都会调用；重建 StateListDrawable 时保留 pressed/focused 状态。
 *      · 返回类型 Drawable：handler 必须返回 Drawable（返回 null 等于清空背景）。
 *
 *   3. com.tencent.qqnt.chats.core.itempart.background.b
 *        a(Lcom/tencent/qqnt/chats/core/adapter/itemdata/j; Landroid/view/View;) V
 *      · 最末端：QQ 设完背景后我们再换一次。
 *      · 返回类型 void：handler 必须返回 null，否则 LSPosed 抛 ClassCastException。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 用法：在模块的 Hook 安装入口（类似 MqResHook.install 的位置）调用
 *      MqChatsListBgHook.install(classLoader)
 *      色板变化后调用 MqChatsListBgHook.invalidate()
 */
object MqChatsListBgHook {

    private const val TAG = "mq.chats.bg"

    private const val CLS_COLOR_CACHE = "com.tencent.qqnt.chats.utils.ChatsColorCache"
    private const val CLS_ITEMPART_BG = "com.tencent.qqnt.chats.core.itempart.background.b"
    private const val CLS_ITEMDATA_J = "com.tencent.qqnt.chats.core.adapter.itemdata.j"

    /**
     * QQ 资源 id → QUI token 短名。
     *
     * 与 `ChatsColorCache.<clinit>` 里那张静态 Map（字段 `.b`）同表；
     * token 短名是**去前缀**的写法（`qui_common_fill_light_primary` → `fill_light_primary`）。
     */
    private val TOKEN_BY_RES_ID = mapOf(
        0x7f0612f8 to "fill_light_primary",           // ★ 会话列表行背景（普通态）
        0x7f0612f9 to "fill_light_primary_pressed",  // 行背景（按下态）
        0x7f061314 to "overlay_light",                // 置顶行背景底色
        0x7f061315 to "overlay_standard_primary",     // overlay
        0x7f061317 to "overlay_standard_tertiary",    // overlay
        0x7f061334 to "text_primary",
        0x7f06133d to "text_secondary",
        0x7f061345 to "text_tertiary",
        0x7f06131e to "text_allwhite_primary"
    )

    /**
     * 行背景强制角色。
     *
     * null = 用模块自带的 token→角色表（`fill_light_primary` → `surface`）。
     * 非 null = 强制用该角色，例如 "surface_container" / "surface_container_low"，
     *           用来把「纯白」换成带色调的列表底色。
     */
    private val ROW_BG_ROLE_OVERRIDE: String? = null

    /** 行背景资源 id（候选 1 的主目标）。 */
    private const val RES_FILL_LIGHT_PRIMARY = 0x7f0612f8

    @Volatile
    private var installed = false

    /** QQ 的 ChatsColorCache 静态颜色缓存需要清掉（换色板 / 主题变化后）。 */
    @Volatile
    private var cacheDirty = true

    /** 最近一次绑定到的行 View（用于色板变化后强制重绑）。 */
    private var lastRow: WeakReference<View>? = null

    // ------------------------------------------------------------------ install

    /** 安装 Hook。幂等。 */
    @Synchronized
    fun install(classLoader: ClassLoader) {
        if (installed) return
        installed = true

        val cacheClass = loadClass(classLoader, CLS_COLOR_CACHE)
        if (cacheClass == null) {
            MqLog.w("$TAG: ChatsColorCache not found")
            return
        }

        hookTokenColorSource(cacheClass)   // ★1
        hookRowDrawable(cacheClass)        // 2
        hookRowBackground(classLoader)     // 3
    }

    // -------------------------------------------------- ★1 颜色总闸（推荐）

    /**
     * hook `ChatsColorCache.m(Context, int) : int`。
     *
     * 这是会话列表 **所有** 颜色（行背景、按下态、置顶态、标题色、摘要色）的唯一出口：
     *   resColor = ctx.resources.getColorStateList(resId, null).getDefaultColor()
     *   若 QUI 开关开着，再走 IAIOTokenUtilsApi.getRealTokenColorNoCache(tokenName, resColor)。
     *
     * 返回类型是原始 int —— handler 必须返回 Int；返回 null 会在拆箱时 NPE。
     */
    private fun hookTokenColorSource(cacheClass: Class<*>) {
        MqHook.hookMethod(
            "$TAG.tokenColor",
            cacheClass,
            "m",
            Context::class.java,
            Int::class.java
        ) { call ->
            // 先拿原值（必须 proceed 一次）
            val original = call.proceed() as? Int ?: 0
            val resId = call.arg(1) as? Int ?: 0
            if (resId == 0 || original == 0) return@hookMethod original

            val ctx = call.arg(0) as? Context
            val mapped = resolveForToken(resId, original, ctx?.resources)
            if (mapped != original) {
                MqLog.i("$TAG: 0x${resId.toString(16)} -> #${mapped.toUInt().toString(16)}")
            }
            mapped // Int，符合被 hook 方法的返回类型
        }
    }

    // -------------------------------------------------- 2 行背景 drawable 入口

    /**
     * hook `ChatsColorCache.b(Context) : Drawable` 与 `c(Context) : Drawable`。
     *
     * b() = 普通行，c() = 置顶行。两者都在**每次绑定行**时被调用，
     * 所以在这里重建 StateListDrawable 能立刻看到新颜色（顺带保住 pressed/focused 状态）。
     *
     * 返回类型是 Drawable —— handler 必须返回 Drawable；返回 null 等于把行背景清成透明。
     */
    private fun hookRowDrawable(cacheClass: Class<*>) {
        for (name in arrayOf("b", "c")) {
            MqHook.hookMethod("$TAG.drawable.$name", cacheClass, name, Context::class.java) { call ->
                val original = call.proceed() as? Drawable
                    ?: return@hookMethod null // 原方法理论上不会返回 null
                val ctx = call.arg(0) as? Context
                retint(original, ctx?.resources)
            }
        }
    }

    // -------------------------------------------------- 3 最末端：行 View 背景

    /**
     * hook `itempart.background.b.a(item, view) : void`。
     *
     * QQ 先按原逻辑 setBackground，我们随后把已经铺上去的 StateListDrawable 换色。
     * 返回类型是 void —— handler **必须返回 null**，否则 LSPosed 会抛 ClassCastException。
     */
    private fun hookRowBackground(classLoader: ClassLoader) {
        val bgClass = loadClass(classLoader, CLS_ITEMPART_BG) ?: return
        val itemClass = loadClass(classLoader, CLS_ITEMDATA_J) ?: return

        MqHook.hookMethod("$TAG.row", bgClass, "a", itemClass, View::class.java) { call ->
            val view = call.arg(1) as? View
            call.proceed() // 先让 QQ 按原逻辑设置背景
            if (view != null) {
                lastRow = WeakReference(view)
                if (cacheDirty) {
                    cacheDirty = false
                    clearColorCache(classLoader)
                }
                view.background?.let { bg ->
                    val rebuilt = retint(bg, view.context?.resources)
                    if (rebuilt !== bg) view.setBackground(rebuilt)
                }
            }
            null // ★ void 方法必须返回 null
        }
    }

    // ------------------------------------------------------------------ 工具

    /**
     * 把一个 Drawable 里的 ColorDrawable 颜色换掉，重建等价 Drawable。
     *
     * StateListDrawable 的 state / 顺序原样保留，所以 pressed / focused 状态不丢。
     *
     * QQ 的 `util.c.b(p0 普通态, p1 按下态)` 把三个 state 依次写成
     * [pressed→p1]、[focused→p1]、[默认(空 state)→p0]，
     * 所以最后一个 child 的颜色就是普通态底色。
     * 其余 state 用「相对普通态的 RGB 偏移」平移到新底色上，
     * 这样按下态不会因为底色变了而变得比常态更亮。
     */
    private fun retint(drawable: Drawable, resources: Resources?): Drawable {
        return try {
            val sld = drawable as? StateListDrawable ?: return drawable
            val count = sld.stateCount
            if (count == 0) return drawable

            val colors = IntArray(count) { (sld.getStateDrawable(it) as? ColorDrawable)?.color ?: 0 }
            val origDefault = colors[count - 1]
            val newDefault = resolveByValue(origDefault, resources)

            val out = StateListDrawable()
            for (i in 0 until count) {
                val color = colors[i]
                val replaced = when {
                    color == 0 -> sld.getStateDrawable(i)
                    i == count - 1 -> ColorDrawable(newDefault)
                    else -> ColorDrawable(shiftRgb(newDefault, color, origDefault))
                }
                out.addState(sld.getStateSet(i), replaced)
            }
            out
        } catch (t: Throwable) {
            MqLog.w("$TAG: retint failed: $t")
            drawable
        }
    }

    /** 把 [color] 相对 [origDefault] 的 RGB 偏移平移到 [base] 上，alpha 保持 [color] 的。 */
    private fun shiftRgb(base: Int, color: Int, origDefault: Int): Int {
        val delta = color - origDefault
        val a = (color ushr 24) and 0xFF
        val r = (((base shr 16) and 0xFF) + (delta shr 16)).coerceIn(0, 255)
        val g = (((base shr 8) and 0xFF) + ((delta shr 8) and 0xFF)).coerceIn(0, 255)
        val b = ((base and 0xFF) + (delta and 0xFF)).coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 按 resId → QUI token → 角色 → 色板色 换色。
     *
     * 优先走 token 通道（最精确，能拿到 fill_light_primary 这种语义化 token）；
     * 拿不到角色时退回 MqSkin.resolve(id, original, resources)（按资源 id 查表）。
     */
    private fun resolveForToken(resId: Int, original: Int, resources: Resources?): Int {
        val token = TOKEN_BY_RES_ID[resId]
        val role = if (resId == RES_FILL_LIGHT_PRIMARY && ROW_BG_ROLE_OVERRIDE != null) {
            ROW_BG_ROLE_OVERRIDE
        } else {
            token?.let { MqQuiHook.roleForToken(it) }
        }
        if (role != null) {
            val color = MqSkin.previewColor(role)
            if (color != 0) {
                // 保留原 alpha：QQ 的 overlay 系列是半透明的，换成不透明色会糊成一块。
                return (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
            }
        }
        return MqSkin.resolve(resId, original, resources)
    }

    /** 只有一个颜色值时按「颜色原值」查表（resolve 的 id=0 模式）。 */
    private fun resolveByValue(color: Int, resources: Resources?): Int =
        MqSkin.resolve(0, color, resources)

    /**
     * 清掉 QQ `ChatsColorCache` 的静态颜色缓存。
     *
     * 它把颜色缓存在 static volatile 字段里（Integer / ColorStateList），
     * 不清的话换色板后 QQ 会一直用旧色。
     */
    private fun clearColorCache(classLoader: ClassLoader) {
        try {
            val clazz = loadClass(classLoader, CLS_COLOR_CACHE) ?: return
            for (f in clazz.declaredFields) {
                if (!java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val t = f.type
                if (t != Integer::class.java && t != ColorStateList::class.java) continue
                f.isAccessible = true
                f.set(null, null)
            }
            MqLog.i("$TAG: ChatsColorCache cache cleared")
        } catch (t: Throwable) {
            MqLog.w("$TAG: cache clear failed: $t")
        }
    }

    /**
     * 色板 / 主题变化后调用：清模块缓存 + 清 QQ 缓存 + 让列表重绑一次。
     */
    fun invalidate() {
        MqResHook.invalidate()
        cacheDirty = true
        val row = lastRow?.get() ?: return
        // post 出去： RecyclerView 在 layout 期间不允许 notifyDataSetChanged
        row.post {
            try {
                val parent = row.parent ?: return@post
                val adapter = parent.javaClass.getMethod("getAdapter").invoke(parent) ?: return@post
                adapter.javaClass.getMethod("notifyDataSetChanged").invoke(adapter)
            } catch (t: Throwable) {
                MqLog.v("$TAG: refresh skipped: $t")
            }
        }
    }

    private fun loadClass(classLoader: ClassLoader, name: String): Class<*>? = try {
        Class.forName(name, false, classLoader)
    } catch (t: Throwable) {
        MqLog.w("$TAG: class missing $name")
        null
    }
}
