package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable

/**
 * QQ 自有资源树（`r/`）换色 Hook。
 *
 * QQ 9.x 把界面配色放在自己编译出来的 `r/` 目录里：
 * - `r/l/qui_common_bg_top_light.xml` —— 颜色 / selector；
 * - `r/k/qui_bg_nav_primary.9.png`      —— 顶栏 9-patch，像素里烘焙死了颜色。
 *
 * 这两样都不走 `android.content.res.Resources` 的常规路径，而是由
 * `com.tencent.theme.SkinEngine` 解析，因此本模块在 Resources 那一层永远看不到它们。
 *
 * 这里在 SkinEngine 的三个取色/取图入口上接管：
 * - `getColor(int)`                —— 颜色；
 * - `loadColorStateList(int)`      —— selector（就地改色，不替换对象，避免类型被强转失败）；
 * - `loadDrawable(int)`            —— 9-patch（按 ConstantState.mFileName 识别后强制染色）。
 *
 * 判定条件只用「资源名以 `qui_` 开头」+ token 白名单，不会误伤第三方 SDK。
 * 详细分析见 `docs/skin_loader.md`。
 */
object MqResHook {

    private const val SKIN_ENGINE = "com.tencent.theme.SkinEngine"

    /** 宿主 ClassLoader 里解析出来的 SkinEngine 类（notifyUIChanged 要用）。 */
    @Volatile
    private var skinEngineClass: Class<*>? = null
    private const val TINT_HELPER = "com.tencent.mobileqq.vas.theme.api.QUITintHelper"

    /**
     * QQ 自带的 9-patch 文件名 -> token 短名。
     *
     * 与 QQ 内部 `QUITintHelper.tintDrawableMap` 同表（键是纯文件名）。
     */
    private val NINE_PATCH_TOKENS = mapOf(
        "qui_bg_nav_primary.9.png" to "bg_nav_primary",
        "qui_bg_nav_secondary.9.png" to "bg_nav_secondary",
        "qui_common_bg_nav_aio_bg.9.png" to "bg_nav_aio"
    )

    /** resourceId -> 换算后的颜色。 */
    private val colorCache = HashMap<Int, Int>()

    /** token 短名 -> 颜色。 */
    private val tokenCache = HashMap<String, Int>()

    @Volatile
    private var installed = false

    /** 安装 Hook。幂等。 */
    @Synchronized
    fun install(classLoader: ClassLoader) {
        if (installed) return
        installed = true
        hookSkinEngine(classLoader)
        hookTintHelper(classLoader)
        hookV2Theme(classLoader)
    }

    // ------------------------------------------------------------ SkinEngine

    private fun hookSkinEngine(classLoader: ClassLoader) {
        val engine = try {
            Class.forName(SKIN_ENGINE, false, classLoader).also { skinEngineClass = it }
        } catch (t: Throwable) {
            MqLog.w("skin engine class missing: " + t)
            return
        }

        // getColor(int) -> int
        MqHook.hookMethod("mq.res.skin.getColor", engine, "getColor", Int::class.java) { call ->
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            logRes("skin.getColor", id)
            val ours = ourColorFor(id)
            if (ours != 0) ours else call.proceed()
        }

        // loadColorStateList(int) -> SkinnableColorStateList
        MqHook.hookMethod("mq.res.skin.loadColorStateList", engine, "loadColorStateList", Int::class.java) { call ->
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            logRes("skin.csl", id)
            val original = call.proceed()
            if (original is ColorStateList) {
                // 返回类型是 SkinnableColorStateList，只能就地改，不能换成普通 ColorStateList。
                MqColorStateList.mapInPlace(original) { MqSkin.resolve(id, it, null) }
            }
            original
        }

        // loadDrawable(int) -> Drawable（顶栏 9-patch 在这里被解析出来）
        MqHook.hookMethod("mq.res.skin.loadDrawable", engine, "loadDrawable", Int::class.java) { call ->
            val id = call.arg(0) as? Int ?: return@hookMethod call.proceed()
            logRes("skin.drawable", id)
            val original = call.proceed()
            if (original is Drawable) {
                tintNinePatch(original)
            }
            original
        }
    }

    // ---------------------------------------------------------- QUITintHelper

    /**
     * `QUITintHelper.tint(Paint, String fileName, String token)`。
     *
     * QQ 默认主题下 `needTint()` 会返回 false，这段逻辑根本不会执行，
     * 于是顶栏 9-patch 保持 PNG 里烘焙的淡蓝色。这里强制接管：命中 token 就自己上色。
     */
    private fun hookTintHelper(classLoader: ClassLoader) {
        val helper = try {
            Class.forName(TINT_HELPER, false, classLoader)
        } catch (t: Throwable) {
            MqLog.v("tint helper class missing: " + t)
            return
        }
        MqHook.hookMethod(
            "mq.res.tint", helper, "tint",
            Paint::class.java, String::class.java, String::class.java
        ) { call ->
            val paint = call.arg(0) as? Paint
                ?: return@hookMethod call.proceed()
            val file = call.arg(1) as? String
            val token = call.arg(2) as? String
            val short = NINE_PATCH_TOKENS[file] ?: token?.let { MqQuiHook.roleForToken(it)?.let { r -> r } }
            val color = short?.let { colorOfToken(it) } ?: 0
            if (color == 0) return@hookMethod call.proceed()
            paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            // QQ 会缓存这个 Paint（顶栏 9-patch 就是靠它染色的），
            // 换色板后要靠 tintedPaints 重新染一遍。
            tintedPaints[paint] = short
            true
        }
    }

    // -------------------------------------------------------------- 工具

    /**
     * QQ 的第二套主题引擎（`com.tencent.theme.v2`）。
     *
     * v1 的 `SkinEngine` 只覆盖了一部分取色路径，头像栏这种由 v2 的
     * `loader.b`（单例门面）+ `attr.b`（属性解析）画的界面仍然拿原色。
     *
     * - `loader.b.d(Context, int) : int`              —— 取颜色；
     * - `loader.b.e(Context, int) : ColorStateList`   —— 取 selector；
     * - `loader.b.f(Context, int) : Drawable`         —— 取图片；
     * - `attr.b.c() : int`                            —— 背景色（BackgroundAttr）；
     * - `attr.b.d() : ColorStateList`                 —— 文字色 selector；
     * - `attr.b.e() : Drawable`                       —— 背景图片。
     *
     * 返回值类型必须严格匹配：int / ColorStateList / Drawable 都不能返回 null。
     */
    private fun hookV2Theme(classLoader: ClassLoader) {
        val loader = try {
            Class.forName("com.tencent.theme.v2.loader.b", false, classLoader)
        } catch (t: Throwable) {
            MqLog.v("v2 loader class missing: " + t)
            null
        }
        if (loader != null) {
            MqHook.hookMethod("mq.res.v2.getColor", loader, "d", Context::class.java, Int::class.java) { call ->
                val id = call.arg(1) as? Int ?: return@hookMethod call.proceed()
                val original = call.proceed() as? Int ?: 0
                val ours = ourColorForId(id, original)
                if (ours != 0) ours else original
            }
            MqHook.hookMethod("mq.res.v2.getCsl", loader, "e", Context::class.java, Int::class.java) { call ->
                val id = call.arg(1) as? Int ?: return@hookMethod call.proceed()
                val original = call.proceed()
                if (original is ColorStateList) {
                    MqColorStateList.mapInPlace(original) { MqSkin.resolve(id, it, null) }
                }
                original
            }
            MqHook.hookMethod("mq.res.v2.getDrawable", loader, "f", Context::class.java, Int::class.java) { call ->
                val id = call.arg(1) as? Int ?: return@hookMethod call.proceed()
                val original = call.proceed()
                if (original is Drawable) tintDrawableFor(id, original)
                original
            }
        }

        val attr = try {
            Class.forName("com.tencent.theme.v2.attr.b", false, classLoader)
        } catch (t: Throwable) {
            MqLog.v("v2 attr class missing: " + t)
            null
        }
        if (attr != null) {
            MqHook.hookMethod("mq.res.v2.attrColor", attr, "c") { call ->
                val original = call.proceed() as? Int ?: 0
                val id = resIdOf(call.thisObject)
                val ours = if (id != 0) ourColorForId(id, original) else 0
                if (ours != 0) ours else original
            }
            MqHook.hookMethod("mq.res.v2.attrCsl", attr, "d") { call ->
                val original = call.proceed()
                if (original is ColorStateList) {
                    val id = resIdOf(call.thisObject)
                    MqColorStateList.mapInPlace(original) { MqSkin.resolve(id, it, null) }
                }
                original
            }
            MqHook.hookMethod("mq.res.v2.attrDrawable", attr, "e") { call ->
                val original = call.proceed()
                if (original is Drawable) {
                    val id = resIdOf(call.thisObject)
                    if (id != 0) tintDrawableFor(id, original)
                }
                original
            }
        }
    }

    /** 从 attr 对象里翻出它持有的资源 id（形如 0x7f0xxxxx）。 */
    private fun resIdOf(target: Any?): Int {
        if (target == null) return 0
        var clazz: Class<*>? = target.javaClass
        var depth = 0
        while (clazz != null && depth < 4) {
            for (field in clazz.declaredFields) {
                if (field.type != Int::class.javaPrimitiveType) continue
                runCatching {
                    field.isAccessible = true
                    val v = field.getInt(target)
                    if ((v ushr 24) == 0x7f) return v
                }
            }
            clazz = clazz.superclass
            depth++
        }
        return 0
    }

    /**
     * 按资源 id 给 Drawable 上色。
     *
     * 只处理「纯色图片」这一种：QQ 把很多背景做成一张纯色 9-patch，
     * 直接用 SRC_IN 染成对应的 surface 色即可。
     */
    private fun tintDrawableFor(id: Int, drawable: Drawable) {
        runCatching {
            val name = MqSkin.skinMap()?.idNames?.get(id)
            val role = name?.let { MqQuiHook.roleForToken(it) }
                ?: MqSkin.skinMap()?.idRoles?.get(id)
            val color = role?.let { MqSkin.previewColor(it) } ?: 0
            if (color == 0) return
            val state = drawable.constantState
            val file = state?.let { fileNameOf(it) }
            if (file != null) {
                drawable.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
                tintedDrawables[drawable] = role ?: return
            }
        }
    }

    /**
     * 按资源 id 取颜色。
     *
     * 优先用映射表里的角色（映射表是按同一个 QQ 版本生成的，比 framework 可靠），
     * 拿不到再退回 [MqSkin.resolve]。
     */
    private fun ourColorForId(id: Int, original: Int): Int {
        val role = MqSkin.skinMap()?.idRoles?.get(id)
        if (role != null) {
            val color = MqSkin.previewColor(role)
            if (color != 0) {
                return (color and 0x00FFFFFF) or (original and 0xFF000000.toInt())
            }
        }
        return MqSkin.resolve(id, original, null)
    }

    /** 记录一次资源访问（诊断用）。 */
    private val loggedRes = HashSet<String>()

    private fun logRes(site: String, id: Int) {
        MqCensus.record(site, id)
        val app = MqApp.currentApplication() ?: return
        val name = try {
            app.resources.getResourceEntryName(id)
        } catch (t: Throwable) {
            "?"
        }
        val key = site + ":" + name
        if (loggedRes.size < 60 && loggedRes.add(key)) {
            MqLog.i("res " + site + ": " + name + " id=" + Integer.toHexString(id))
        }
    }

    /** 按资源 id 换色：只处理 `qui_` 命名空间的资源。 */
    private fun ourColorFor(id: Int): Int {
        colorCache[id]?.let { return it }
        val app = MqApp.currentApplication() ?: return 0
        val res: Resources = app.resources
        val name = try {
            res.getResourceEntryName(id)
        } catch (t: Throwable) {
            return 0
        }
        if (!name.startsWith("qui_")) return 0
        val short = MqQuiHook.roleForToken(name) ?: return 0
        val color = colorOfToken(short)
        if (color != 0) colorCache[id] = color
        return color
    }

    /** token 短名 -> 当前色板里对应的颜色（0 表示没有映射）。 */
    private fun colorOfToken(short: String): Int {
        tokenCache[short]?.let { return it }
        val role = MqQuiHook.roleForToken(short) ?: return 0
        val color = MqSkin.previewColor(role)
        if (color != 0) tokenCache[short] = color
        return color
    }

    /**
     * 已经染过色的 Drawable → token 名。
     *
     * QQ 会把 Drawable 缓存起来（顶栏那张 9-patch 就是），
     * 换色板后光清缓存没用，得把之前染过的 Drawable 重新染一遍。
     */
    private val tintedDrawables = java.util.WeakHashMap<Drawable, String>()

    /** 已经被 QUITintHelper 染过色的 Paint → token 短名。 */
    private val tintedPaints = java.util.WeakHashMap<Paint, String>()

    /** 清缓存（换色板后要重新算），并把之前染过色的 Drawable 重新染一遍。 */
    fun invalidate() {
        colorCache.clear()
        tokenCache.clear()
        reapplyTints()
    }

    /** 用当前色板重新给已染色的 Drawable / Paint 上色。 */
    private fun reapplyTints() {
        val drawables = try {
            tintedDrawables.entries.map { it.key to it.value }
        } catch (t: Throwable) {
            emptyList()
        }
        for ((drawable, token) in drawables) {
            val color = colorOfToken(token)
            if (color == 0) continue
            runCatching {
                drawable.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
            }
        }
        val paints = try {
            tintedPaints.entries.map { it.key to it.value }
        } catch (t: Throwable) {
            emptyList()
        }
        for ((paint, token) in paints) {
            val color = colorOfToken(token)
            if (color == 0) continue
            runCatching {
                paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            }
        }
        MqLog.i("re-tinted drawables: " + drawables.size + " paints: " + paints.size)
    }

    /**
     * 通知 QQ 刷新界面（换色板后用）。
     *
     * `com.tencent.theme.SkinEngine.getInstances()` 是静态入口，
     * `notifyUIChanged(Context)` 会让 QQ 重新走一遍取色流程，
     * 这样顶栏 9-patch、底栏这类被缓存的 Drawable 才会用上新颜色。
     *
     * 失败就忽略：这一步只是锦上添花，不影响其它换肤路径。
     */
    fun notifyUiChanged(context: Context) {
        runCatching {
            // 必须用宿主 ClassLoader 解析：QQ 的类是插件加载的，
            // 用模块自己的 ClassLoader 会 ClassNotFoundException。
            val cls = skinEngineClass ?: Class.forName(SKIN_ENGINE, false, context.classLoader)
            val instance = cls.getDeclaredMethod("getInstances").apply { isAccessible = true }
                .invoke(null)
            if (instance == null) return
            cls.getDeclaredMethod("notifyUIChanged", Context::class.java)
                .apply { isAccessible = true }
                .invoke(instance, context)
            MqLog.i("skin engine notified ui changed")
        }.onFailure {
            MqLog.w("skin engine notify failed: " + it)
        }
    }

    /**
     * 顶栏 9-patch 染色。
     *
     * QQ 在 `SkinEngine.loadConstantState` 里给 ConstantState 塞了 `mFileName`
     * （纯文件名，如 `qui_bg_nav_primary.9.png`），用它来识别是不是顶栏那张图。
     */
    private fun tintNinePatch(drawable: Drawable) {
        try {
            val state = drawable.constantState ?: return
            val file = fileNameOf(state) ?: return
            val token = NINE_PATCH_TOKENS[file] ?: return
            val color = colorOfToken(token)
            if (color == 0) return
            drawable.setColorFilter(PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN))
            tintedDrawables[drawable] = token
            MqLog.i("nine patch tinted: " + file + " -> " + token)
        } catch (t: Throwable) {
            MqLog.v("nine patch tint failed: " + t)
        }
    }

    /** 反射取 ConstantState.mFileName。 */
    private fun fileNameOf(state: Any): String? {
        var clazz: Class<*>? = state.javaClass
        var depth = 0
        while (clazz != null && depth < 6) {
            val field = clazz.declaredFields.firstOrNull { it.name == "mFileName" }
            if (field != null) {
                field.isAccessible = true
                val v = field.get(state)
                if (v is String) return v
            }
            clazz = clazz.superclass
            depth++
        }
        return null
    }
}
