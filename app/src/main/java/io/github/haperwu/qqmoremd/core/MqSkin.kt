package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Collections
import java.util.WeakHashMap

/**
 * 换肤引擎：把 QQ 请求的「原始颜色」翻译成「Material You 配色」。
 *
 * 工作流程：
 *
 * 1. 读取配置（是否启用、配色模式、种子色、调色板风格、换肤强度）；
 * 2. 用 [MqPalette] 生成一套 MD3 角色色；
 * 3. 换肤时按 [MqSkinMap] 把 QQ 的颜色 ID / 颜色原值映射到角色，
 *    再用角色色替换。
 *
 * 换肤强度：
 * - [MqConfig.SKIN_OFF]：完全不换；
 * - [MqConfig.SKIN_BASIC]：只换主色系（强调色相关的角色）；
 * - [MqConfig.SKIN_FULL]：整套 MD3 色板（背景、文本、气泡、分割线一起换）。
 */
object MqSkin {

    /** 「基础」强度下参与替换的角色。 */
    private val BASIC_ROLES = setOf(
        "primary", "on_primary", "primary_container", "on_primary_container",
        "secondary", "on_secondary", "secondary_container", "on_secondary_container",
        "tertiary", "on_tertiary", "tertiary_container", "on_tertiary_container"
    )

    /** 模块自身创建的 Resources 实例（避免把自己的颜色也换掉）。 */
    private val ownResources: MutableSet<Resources> =
        Collections.newSetFromMap(WeakHashMap<Resources, Boolean>())

    /**
     * 模块 UI 保护标记。
     *
     * 模块的 Compose 覆盖层跑在 QQ 进程里，它绘制时也会调 `Paint.setColor`，
     * 必须用这个标记把自己的绘制排除在换肤之外，否则模块界面会跟着变色。
     */
    private val moduleUi = ThreadLocal.withInitial { false }

    /** 标记当前线程正在绘制模块自己的界面。 */
    fun enterModuleUi() {
        moduleUi.set(true)
    }

    /** 取消模块 UI 标记。 */
    fun exitModuleUi() {
        moduleUi.set(false)
    }

    /**
     * 高频缓存：自绘层每次上色都会走一遍查找，
     * 而同一个颜色会被反复使用，用「上一次命中」做一层快速路径。
     */
    @Volatile
    private var cachedFrom: Int = 0

    @Volatile
    private var cachedTo: Int = 0

    /** 缓存命中时的资源 ID（同一个颜色在不同 ID 下可能走不同角色）。 */
    @Volatile
    private var cachedId: Int = Int.MIN_VALUE

    @Volatile
    private var map: MqSkinMap? = null

    @Volatile
    private var roles: MqPalette.Roles? = null

    /** 当前色板对应的生成参数，用于判断是否需要重建。 */
    @Volatile
    private var paletteKey: String = ""

    @Volatile
    private var skinLevel: Int = MqConfig.SKIN_FULL

    /** 记录一个「模块自有」的 Resources，跳过换肤。 */
    fun markOwn(resources: Resources?) {
        if (resources == null) return
        try {
            synchronized(ownResources) { ownResources.add(resources) }
        } catch (ignored: Throwable) {
        }
    }

    fun isOwn(resources: Resources?): Boolean {
        if (resources == null) return false
        return try {
            synchronized(ownResources) { ownResources.contains(resources) }
        } catch (ignored: Throwable) {
            false
        }
    }

    /** 初始化：加载映射表。 */
    fun init() {
        if (map == null) map = MqSkinMap.load()
        refresh()
    }

    /**
     * 悬浮面板（Compose 覆盖层）下发的临时配置。
     *
     * null 表示「跟随持久化设置」；这里只影响当前 QQ 进程，
     * 不会写回模块 App 的 SharedPreferences。
     */
    @Volatile
    private var overrideSeed: Int? = null

    @Volatile
    private var overrideStyle: Int? = null

    @Volatile
    private var overrideDark: Boolean? = null

    /** 临时覆盖配色参数；传 null 表示该项跟随持久化设置。 */
    fun setLocalOverride(seed: Int?, style: Int?, dark: Boolean?) {
        overrideSeed = seed
        overrideStyle = style
        overrideDark = dark
        refresh()
    }

    /** 当前生效的种子色（考虑临时覆盖）。 */
    fun currentSeed(): Int = overrideSeed ?: resolveSeed(isDark())

    /** 当前生效的调色板风格（考虑临时覆盖）。 */
    fun currentStyle(): Int =
        overrideStyle ?: MqSettingsClient.int(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT)

    /** 当前色板角色表（供 Compose 覆盖层复用同一套配色）。 */
    fun roles(): MqPalette.Roles? = roles

    /**
     * 色板版本号。
     *
     * 色板重建时自增，Compose 覆盖层读它来触发重组
     * （色板本身是普通字段，改了不会自动让 Compose 重新组合）。
     */
    private val revisionState = androidx.compose.runtime.mutableIntStateOf(0)

    /** 当前色板版本号（每次重建色板 +1）。 */
    val revision: Int get() = revisionState.intValue

    /**
     * 按当前配置重建色板。
     *
     * @return true 表示色板真的重建了（配色参数发生了变化）。
     */
    fun refresh(): Boolean {
        try {
            skinLevel = MqSettingsClient.int(MqConfig.KEY_SKIN_LEVEL, MqConfig.SKIN_FULL)
            val dark = overrideDark ?: isDark()
            val seed = overrideSeed ?: resolveSeed(dark)
            val style = overrideStyle
                ?: MqSettingsClient.int(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT)
            val key = "$seed|$style|$dark"
            if (key != paletteKey || roles == null) {
                paletteKey = key
                roles = MqPalette.build(seed, style, dark)
                // 换色板了，缓存要作废
                cachedFrom = 0
                cachedTo = 0
                cachedId = Int.MIN_VALUE
                MqLog.i("palette rebuilt: seed=" + String.format("#%08X", seed) + " style=" + style + " dark=" + dark)
                MqLog.i("palette roles: " + MqPalette.dump(roles!!))
                revisionState.intValue = revisionState.intValue + 1
                return true
            }
        } catch (t: Throwable) {
            MqLog.e("palette refresh failed", t)
        }
        return false
    }

    /** 换肤总开关。 */
    fun enabled(): Boolean =
        MqSettingsClient.bool(MqConfig.KEY_ENABLED, true) && skinLevel != MqConfig.SKIN_OFF

    /** 当前是否深色。 */
    fun isDark(): Boolean {
        return when (MqSettingsClient.int(MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM)) {
            MqConfig.COLOR_MODE_LIGHT -> false
            MqConfig.COLOR_MODE_DARK -> true
            else -> systemDark()
        }
    }

    /** 系统当前是否深色。 */
    fun systemDark(): Boolean {
        val ctx = MqApp.currentApplication() ?: return false
        return try {
            val cfg = ctx.resources.configuration
            (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        } catch (t: Throwable) {
            false
        }
    }

    /** 解析种子色。 */
    private fun resolveSeed(dark: Boolean): Int {
        val dynamic = MqSettingsClient.bool(MqConfig.KEY_DYNAMIC_COLOR, true)
        if (dynamic) {
            val ctx = MqApp.currentApplication()
            if (ctx != null) {
                MqPalette.systemSeed(ctx, dark)?.let {
                    MqLog.v("using system dynamic seed")
                    return it
                }
            }
        }
        val text = MqSettingsClient.string(MqConfig.KEY_SEED_COLOR, "#6750A4")
        return parseColor(text) ?: 0xFF6750A4.toInt()
    }

    /**
     * 核心：把 QQ 的颜色翻译成新颜色。
     *
     * @param id 资源 ID（可能为 0 / 无效）
     * @param original QQ 原本解析出来的颜色
     * @param resources 发起查询的 Resources（用于排除模块自有资源）
     * @return 替换后的颜色；不需要替换时返回 [original]
     */
    fun resolve(id: Int, original: Int, resources: Resources?): Int {
        if (!enabled()) return original
        if (original == 0) return original
        if (moduleUi.get() == true) return original
        if (isOwn(resources)) return original

        // 高频快速路径
        if (original == cachedFrom && id == cachedId) return cachedTo

        val m = map ?: return original
        val result = try {
            var mapped: Int? = null

            // ① 资源 ID 命中（最精确：aapt2 dump 时 know 了这个 ID 对应哪个角色）
            if (id != 0 && m.hasId(id)) {
                if (m.valueMatches(id, original)) {
                    val role = m.idRoles[id]
                    if (role != null) mapped = colorFor(role, original)
                } else {
                    // 记录值与运行时解析值对不上：多半是限定符差异（day/night/v29）
                    // 或者模块自身资源与 QQ 撞号。这种情况不按 ID 换，
                    // 但仍然可以按颜色本身推断角色（见 ③）。
                    MqLog.v("skip id $id: value mismatch (orig=${hex(original)})")
                }
            }

            // ② 颜色原值命中 / ③ 运行时色调归类
            // 这两级都按「颜色值」工作，因此必须先确认这个 ID 允许按值兜底。
            if (mapped == null && valueFallbackAllowed(id)) {
                val role = m.roleOfValue(original)
                if (role != null) mapped = colorFor(role, original)
                if (mapped == null) mapped = toneResolve(original)
            }

            mapped ?: original
        } catch (t: Throwable) {
            MqLog.e("skin resolve failed", t)
            original
        }
        if (result != original) MqCensus.recordMap(id, original, result)
        cachedFrom = original
        cachedTo = result
        cachedId = id
        return result
    }

    /**
     * 兜底换色：把写死在 QQ 代码里的中性色按明度归到 MD3 角色。
     *
     * 预生成的映射表只覆盖 QQ 资源表里能查到角色的那 225 个色值，
     * 而主界面顶栏底色（`#EFF4FE`）、搜索框占位文字（`#A9AAAF`）这类
     * 是写死在代码里的，根本查不到 —— 只能靠运行时推断。
     *
     * 只在「完整」强度下启用；「基础」强度保持克制，只换强调色系。
     */
    private fun toneResolve(original: Int): Int {
        if (skinLevel != MqConfig.SKIN_FULL) return original
        val current = roles ?: return original
        val role = try {
            MqTone.roleOf(original, isDark())
        } catch (t: Throwable) {
            null
        } ?: return original
        return try {
            val mapped = MqTone.apply(original, role, current)
            if (mapped == 0) original else mapped
        } catch (t: Throwable) {
            original
        }
    }

    /**
     * 判断是否允许走「按颜色原值」的兜底替换。
     *
     * 只有两种情况允许：
     * - `id == 0`：调用方直接给了字面量颜色（例如 `setTextColor(0xFF0079FF)`）；
     * - `id` 落在 QQ 自己的颜色资源类型上（package `0x7f` + type `0x06`）。
     *
     * 其余一律放行，原因：
     * 1. 框架资源（package `0x01`）里 `android.R.color.system_accent1_500` 之类
     *    正是 [MqPalette.systemSeed] 读的目标，若被自己的 hook 换掉，
     *    会形成「读种子色 → 换色 → 再读」的反馈环；
     * 2. 其它包（第三方 SDK、厂商框架）的配色不属于「美化 QQ」的范围，乱换会出兼容性事故。
     */
    private fun valueFallbackAllowed(id: Int): Boolean {
        if (id == 0) return true
        val pkg = (id ushr 24) and 0xFF
        if (pkg != 0x7f) return false
        val type = (id ushr 16) and 0xFF
        return type == 0x06
    }

    /**
     * 按角色取替换色。
     *
     * 返回 `null` 表示「这个角色在当前色板下没有对应颜色」，调用方需要走下一级兜底。
     */
    private fun colorFor(role: String, original: Int): Int? {
        if (skinLevel == MqConfig.SKIN_BASIC && role !in BASIC_ROLES) return null
        val current = roles ?: return null
        val color = try {
            MqPalette.roleColor(current, role)
        } catch (t: Throwable) {
            MqLog.e("role color failed: $role", t)
            return null
        }
        // 角色不存在时 MqPalette 返回 0，视为没有对应颜色。
        if (color == 0) return null
        // 保留原色 alpha：QQ 大量用「半透明品牌色」做背景（例如搜索框 #330099FF），
        // 如果换成不透明的主色，浅色胶囊会变成一块深色重色块。
        val alpha = original and 0xFF000000.toInt()
        return (color and 0x00FFFFFF) or alpha
    }

    /** 解析 #RRGGBB / #AARRGGBB / 0xAARRGGBB。 */
    fun parseColor(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty()) return null
        return try {
            if (t.startsWith("#")) {
                val hex = t.substring(1)
                when (hex.length) {
                    6 -> (0xFF000000L or hex.toLong(16)).toInt()
                    8 -> hex.toLong(16).toInt()
                    else -> null
                }
            } else if (t.startsWith("0x", ignoreCase = true)) {
                t.substring(2).toLong(16).toInt()
            } else {
                t.toLongOrNull()?.toInt()
            }
        } catch (t2: Throwable) {
            null
        }
    }

    private fun hex(color: Int): String = String.format("#%08X", color)

    /**
     * 「强制深色文字」：浅色配色下，接近白色的文字改成 on_surface。
     *
     * QQ 大量文字直接写死 #FFFFFF（品牌色按钮上的文字、图标底色等），
     * 换肤后如果按值映射成浅色 surface，就会出现「浅底浅字」看不清。
     * 这里只在用户显式打开开关时纠正，返回 null 表示不干预。
     */
    fun forceTextColor(original: Int): Int? {
        if (!enabled()) return null
        if (!MqSettingsClient.bool(MqConfig.KEY_FORCE_DARK_TEXT, false)) return null
        if (isDark()) return null
        val rgb = original and 0x00FFFFFF
        // 接近白色（各通道 >= 0xF0）且不透明
        if (rgb < 0xF0F0F0) return null
        if ((original ushr 24) != 0xFF) return null
        val current = roles ?: return null
        val c = try {
            MqPalette.roleColor(current, "on_surface")
        } catch (t: Throwable) {
            return null
        }
        return if (c == 0) null else c
    }

    /** 供设置界面预览用：取当前某个角色的颜色。 */
    fun previewColor(role: String): Int {
        val current = roles ?: return 0
        return try {
            MqPalette.roleColor(current, role)
        } catch (t: Throwable) {
            0
        }
    }

    /** 当前映射表（可能为 null）。 */
    fun skinMap(): MqSkinMap? = map
}
