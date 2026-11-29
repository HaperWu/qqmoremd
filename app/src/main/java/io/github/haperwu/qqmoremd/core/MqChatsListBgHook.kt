package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewParent
import java.lang.ref.WeakReference

/**
 * QQ 消息页「会话列表行」白色背景换色 Hook。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 根因（QQ 9.3.85，dex 实证，详见 docs/list_background.md）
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
 *                   │                 .getDefaultColor()                   // = 0xFFFFFFFF
 *                   └─ view.setBackground(drawable)
 *
 *   0x7f0612f8 = color/qui_common_fill_light_primary
 *              = QUI token 短名 "fill_light_primary"
 *
 *   ⇒ 白底就是 QUI token `fill_light_primary` 的默认色 #FFFFFFFF，
 *     经 `new ColorDrawable(int)` 构造（不走 setColor），再由 View.setBackground 铺上去。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 之前为什么没换掉
 *
 *   1. 白底走 `new ColorDrawable(int)` 构造函数，不经过任何 setColor/setter；
 *   2. 取色走 `Resources.getColorStateList(int, Theme)` 的 2 参重载，
 *      而 QQ 的 r/ 资源树由 SkinEngine 解析，绕开了 framework 的取色路径；
 *   3. 承载者是 StateListDrawable 而不是 ColorDrawable。
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 本 Hook 的做法
 *
 *   主闸：`ChatsColorCache.m(Context, int) : int`
 *        —— 会话列表所有颜色（行底色 / 按下色 / 置顶色 / 标题色 / 摘要色）的唯一出口。
 *           在这里按「资源名 → QUI token → MD3 角色 → 色板色」换掉返回值。
 *           返回类型是原始 int，handler 必须返回 Int（返回 null 会拆箱 NPE）。
 *
 *   旁路：`itempart.background.b.a(itemdata.j, View) : void`
 *        —— chats 包内唯一的 View.setBackground 调用点。
 *           这里只做两件事：记录最近绑定的行 View（用于换色板后重绑列表），
 *           以及在行背景仍是老白底时兜底换色。返回类型 void，必须返回 null。
 *
 * 资源 ID 不写死：QQ 每次升级都会重新混淆资源 ID，
 * 所以这里用 `resources.getResourceEntryName(resId)` 反查真实名字
 * （形如 `color/qui_common_fill_light_primary`），
 * 去掉 `color/` 前缀后交给 [MqQuiHook.roleForToken] 换算角色。
 */
object MqChatsListBgHook {

    private const val TAG = "mq.chats.bg"

    /** QQ 里负责会话列表配色的类。 */
    private const val CLS_COLOR_CACHE = "com.tencent.qqnt.chats.utils.ChatsColorCache"

    /** 行背景装配类（chats 包内唯一 View.setBackground 调用点）。 */
    private const val CLS_ITEM_BG = "com.tencent.qqnt.chats.core.itempart.background.b"

    /** 行数据类（itempart.background.b.a 的第一个参数类型）。 */
    private const val CLS_ITEM_DATA = "com.tencent.qqnt.chats.core.adapter.itemdata.j"

    /**
     * 行背景 token 的角色覆盖。
     *
     * 键是去掉 `qui_common_` 前缀后的短名。
     *
     * 原版 QQ 是「近白的行 + 略深的页面底色」，换肤后要保留这个层次，
     * 否则整块列表糊成一片、看不出行。所以：
     *
     * - 行底色用 `surface`（最亮的一档，接近白但带色调）；
     * - 按下态用 `surface_variant`（压深一档）。
     *
     * 页面底色（ListViewBackgroundView）落在 `surface_container_low`，
     * 比行底色略深，两者相邻但不重合。
     */
    private val ROLE_OVERRIDES = mapOf(
        "fill_light_primary" to "surface",
        "fill_light_primary_pressed" to "surface_variant"
    )

    /** 持有 ChatsColorCache 的 Class，用来读它内部的 resId→token 映射。 */
    @Volatile
    private var cacheClass: Class<*>? = null

    @Volatile
    private var installed = false

    /** 最近一次绑定行背景的 View，用于换色板之后让列表重绑一次。 */
    private var lastRow: WeakReference<View>? = null

    /** 已经打过日志的资源 ID，避免刷屏。 */
    private val loggedIds = HashSet<Int>()

    /** 行背景打样日志的次数上限。 */
    private var logBudget = 24

    /** 资源名→角色 诊断日志的次数上限。 */
    private var debugBudget = 24

    // ------------------------------------------------------------------ install

    /**
     * 安装 Hook（幂等）。
     *
     * @param classLoader QQ 进程的 ClassLoader。
     */
    @Synchronized
    fun install(classLoader: ClassLoader) {
        if (installed) return
        installed = true

        val cacheClass = loadClass(classLoader, CLS_COLOR_CACHE)
        if (cacheClass == null) {
            MqLog.w("$TAG: ChatsColorCache not found")
            return
        }

        val colorHook = hookColorGate(cacheClass)
        val rowHook = hookRowBackground(classLoader)

        // QQ 把颜色缓存在静态字段里，装完 Hook 先清一次，避免拿到旧值。
        clearColorCache(cacheClass)

        MqLog.i("$TAG installed: color=$colorHook row=$rowHook")
    }

    // -------------------------------------------------- 主闸：颜色出口

    /**
     * Hook `ChatsColorCache.m(Context, int) : int`。
     *
     * 这是会话列表所有颜色的唯一出口：
     * ```
     * resColor = context.resources.getColorStateList(resId, null).getDefaultColor()
     * // 若 QUI 开关打开，还会走 IAIOTokenUtilsApi.getRealTokenColorNoCache(tokenName, resColor)
     * ```
     * 返回类型是原始 int，handler 必须返回 Int；返回 null 会在拆箱时 NPE。
     */
    private fun hookColorGate(cacheClass: Class<*>): Boolean =
        MqHook.hookMethod(
            "$TAG.color",
            cacheClass,
            "m",
            Context::class.java,
            Int::class.java
        ) { call ->
            val original = call.proceed() as? Int ?: 0
            val resId = call.arg(1) as? Int ?: 0
            if (resId == 0 || original == 0) return@hookMethod original
            val mapped = mapChatsColor(resId, original)
            if (logBudget > 0 && loggedIds.add(resId)) {
                logBudget--
                MqLog.i(
                    "$TAG.color resId=0x${Integer.toHexString(resId)} " +
                        "orig=0x${Integer.toHexString(original)} -> 0x${Integer.toHexString(mapped)}"
                )
            }
            mapped
        }

    // -------------------------------------------------- 旁路：行背景装配

    /**
     * Hook `itempart.background.b.a(itemdata.j, View) : void`。
     *
     * QQ 先按原逻辑 setBackground，我们随后：
     * 1. 记下这个行 View（换色板之后要靠它让列表重绑）；
     * 2. 如果行背景还是「老白底」，兜底换掉。
     *
     * 返回类型 void —— handler **必须返回 null**，否则框架抛 ClassCastException。
     */
    private fun hookRowBackground(classLoader: ClassLoader): Boolean {
        val bgClass = loadClass(classLoader, CLS_ITEM_BG) ?: return false
        val itemClass = loadClass(classLoader, CLS_ITEM_DATA) ?: return false
        return MqHook.hookMethod("$TAG.row", bgClass, "a", itemClass, View::class.java) { call ->
            val view = call.arg(1) as? View
            call.proceed() // 先让 QQ 按原逻辑设置背景
            if (view != null) {
                lastRow = WeakReference(view)
                retintRowBackground(view)
                if (logBudget > 0) {
                    logBudget--
                    val bg = view.background
                    MqLog.i(
                        "$TAG.row bg=" + bg.javaClass.name +
                            " " + describeDrawable(bg) +
                            " tint=" + (view.backgroundTintList?.defaultColor?.let { hex(it) } ?: "null")
                    )
                }
            }
            null // ★ void 方法必须返回 null
        }
    }

    /** 简单描述 drawable 的颜色构成，便于定位。 */
    private fun describeDrawable(bg: android.graphics.drawable.Drawable?): String = when (bg) {
        null -> "null"
        is android.graphics.drawable.ColorDrawable -> "ColorDrawable " + hex(bg.color)
        is android.graphics.drawable.StateListDrawable -> {
            val sb = StringBuilder("StateListDrawable[")
            for (i in 0 until bg.stateCount) {
                if (i > 0) sb.append(", ")
                sb.append(hex((bg.getStateDrawable(i) as? ColorDrawable)?.color ?: 0))
            }
            sb.append("]")
            sb.toString()
        }
        else -> bg.javaClass.name
    }

    // ------------------------------------------------------------------ 换色

    /**
     * 把会话列表的一个颜色换成当前色板里的对应色。
     *
     * @param resId QQ 的颜色资源 ID
     * @param original QQ 原本解析出来的颜色
     */
    private fun mapChatsColor(resId: Int, original: Int): Int {
        if (!MqSkin.enabled()) return original
        val app = MqApp.currentApplication() ?: return original
        val res = app.resources

        // 资源名 → QUI token 短名。
        //
        // QQ 的 r/ 资源树由 SkinEngine 自己解析，framework 的 getResourceEntryName
        // 在宿主进程里未必给得出 "color/xxx" 这种标准形式；
        // 映射表（assets/qq_skin_map.json）是按同一个 QQ 版本生成的，名字更可靠，
        // 所以先用映射表里的名字，拿不到再退回 framework。
        val entry = skinMapName(resId) ?: resourceEntryName(res, resId)
        val token = entry?.let { if (it.contains("/")) it.substringAfter("/") else it }
        val short = token?.let { shortTokenName(it) }

        // 角色优先级：
        //   1. 本地覆盖表（人工指定，例如列表行底色）；
        //   2. 映射表里的 id_roles —— 按同一个 QQ 版本生成，语义最贴近 QQ 原本的配色意图；
        //   3. QUI token 表（按命名约定推断），映射表没收录时的兜底。
        val role = short?.let { ROLE_OVERRIDES[it] }
            ?: skinMapRole(resId)
            ?: token?.let { MqQuiHook.roleForToken(it) }

        if (debugBudget > 0) {
            debugBudget--
            MqLog.i(
                "$TAG.map resId=0x${Integer.toHexString(resId)} entry=$entry " +
                    "token=$token short=$short role=$role " +
                    "override=${short?.let { ROLE_OVERRIDES[it] }} " +
                    "tokenRole=${token?.let { MqQuiHook.roleForToken(it) }} " +
                    "mapRole=${skinMapRole(resId)}"
            )
        }
        if (role == null) return MqSkin.resolve(resId, original, res)

        val color = MqSkin.previewColor(role)
        if (color == 0) return original
        // 保留原色 alpha：QQ 的 overlay 系列是半透明的，换成不透明色会糊成一块。
        return (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
    }

    /** 映射表里记录的资源名（例如 "color/qui_common_fill_light_primary"）。 */
    private fun skinMapName(resId: Int): String? = MqSkin.skinMap()?.idNames?.get(resId)

    /** 映射表里记录的资源角色。 */
    private fun skinMapRole(resId: Int): String? = MqSkin.skinMap()?.idRoles?.get(resId)

    /**
     * 兜底：行背景如果还是老白底，就换成当前色板里的行底色。
     *
     * 正常情况下主闸已经把颜色换掉了，这里只是双保险。
     */
    private fun retintRowBackground(view: View) {
        try {
            val bg = view.background ?: return
            val sld = bg as? StateListDrawable ?: return
            val count = sld.stateCount
            if (count == 0) return
            val colors = IntArray(count) { (sld.getStateDrawable(it) as? ColorDrawable)?.color ?: 0 }
            // 只在还是老白底（#FFFFFFFF）时兜底，避免动到已经被主闸换过的行。
            if (!colors.contains(0xFFFFFFFF.toInt())) return
            val target = MqSkin.previewColor(ROLE_OVERRIDES["fill_light_primary"] ?: "surface_container_low")
            if (target == 0) return
            val rebuilt = StateListDrawable()
            for (i in 0 until count) {
                val color = colors[i]
                val replaced = if (color == 0) {
                    sld.getStateDrawable(i)
                } else if (color == 0xFFFFFFFF.toInt()) {
                    ColorDrawable(target)
                } else {
                    ColorDrawable(color)
                }
                rebuilt.addState(sld.getStateSet(i), replaced)
            }
            view.setBackground(rebuilt)
        } catch (t: Throwable) {
            MqLog.v("$TAG: row retint skipped: $t")
        }
    }

    // ------------------------------------------------------------------ 缓存与刷新

    /**
     * 清掉 QQ `ChatsColorCache` 的静态颜色缓存。
     *
     * 它把颜色缓存在 static volatile 字段里（ColorStateList / Integer），
     * 不清的话换色板之后 QQ 会一直用旧色。
     *
     * 优先调用 QQ 官方的清缓存入口 `p()V`；找不到再退回「把静态字段置 null」。
     */
    private fun clearColorCache(cacheClass: Class<*>) {
        if (invokeOfficialClear(cacheClass)) {
            MqLog.i("$TAG: ChatsColorCache cache cleared via p()")
            return
        }
        try {
            var count = 0
            for (f in cacheClass.declaredFields) {
                if (!java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val typeName = f.type.name
                // 只清「颜色缓存」字段：java.lang.Integer 与 ColorStateList
                if (typeName != "java.lang.Integer" && typeName != "android.content.res.ColorStateList") continue
                f.isAccessible = true
                f.set(null, null)
                count++
            }
            MqLog.i("$TAG: ChatsColorCache cache cleared ($count fields)")
        } catch (t: Throwable) {
            MqLog.w("$TAG: cache clear failed: $t")
        }
    }

    /** 调用 QQ 官方清缓存方法 `p()V`（静态或实例都试）。 */
    private fun invokeOfficialClear(cacheClass: Class<*>): Boolean {
        val method = MqReflect.findMethodByName(cacheClass, "p") ?: return false
        return try {
            method.isAccessible = true
            if (java.lang.reflect.Modifier.isStatic(method.modifiers)) {
                method.invoke(null)
            } else {
                val singleton = MqReflect.staticField(cacheClass, "a") ?: return false
                method.invoke(singleton)
            }
            true
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 色板 / 主题变化后调用：清模块缓存 + 清 QQ 缓存 + 让列表重绑一次。
     */
    fun invalidate() {
        try {
            MqResHook.invalidate()
            val app = MqApp.currentApplication()
            val cacheClass = app?.let {
                loadClass(it.classLoader, CLS_COLOR_CACHE)
            }
            if (cacheClass != null) clearColorCache(cacheClass)
            rebindList()
        } catch (t: Throwable) {
            MqLog.w("$TAG: invalidate failed: $t")
        }
    }

    /**
     * 让会话列表重新绑定一次（否则旧行会一直保留旧底色）。
     *
     * 必须在 layout 之外调用 RecyclerView.Adapter.notifyDataSetChanged()，
     * 所以这里用 post 丢到下一帧。
     */
    private fun rebindList() {
        val row = lastRow?.get() ?: return
        row.post {
            try {
                val rv = findRecyclerView(row) ?: return@post
                val adapter = rv.javaClass.getMethod("getAdapter").invoke(rv) ?: return@post
                adapter.javaClass.getMethod("notifyDataSetChanged").invoke(adapter)
                MqLog.i("$TAG: chat list rebound")
            } catch (t: Throwable) {
                MqLog.v("$TAG: rebind skipped: $t")
            }
        }
    }

    /** 从行 View 往上找到 RecyclerView。 */
    private fun findRecyclerView(view: View): View? {
        var parent: ViewParent? = view.parent
        while (parent != null) {
            if (parent is View && parent.javaClass.name.contains("RecyclerView")) return parent
            parent = parent.parent
        }
        return null
    }

    // ------------------------------------------------------------------ 工具

    /** 资源 ID → 资源名，失败返回 null。 */
    private fun resourceEntryName(res: Resources, id: Int): String? = try {
        res.getResourceEntryName(id)
    } catch (t: Throwable) {
        null
    }

    private fun hex(color: Int): String = String.format("#%08X", color)

    /**
     * 去掉 QQ 的资源名前缀，得到运行期 token 短名。
     *
     * 与 `QUIUtil.filterQUIPrefix` 的规则保持一致：
     * 含 `qui_common_` 的去掉全部 `qui_common_`；
     * 否则含 `qui_button_` 的去掉全部 `qui_`；最后去掉 `.xml`。
     */
    private fun shortTokenName(token: String): String {
        var out = token
        if (out.contains("qui_common_")) {
            out = out.replace("qui_common_", "")
        } else if (out.contains("qui_button_")) {
            out = out.replace("qui_", "")
        }
        return out.replace(".xml", "")
    }

    private fun loadClass(classLoader: ClassLoader, name: String): Class<*>? = try {
        Class.forName(name, false, classLoader)
    } catch (t: Throwable) {
        MqLog.w("$TAG: class missing $name")
        null
    }
}
