package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

/**
 * qqmoremd 配置项定义。
 *
 * 配置需要跨进程传递：模块 App 进程（写）↔ QQ 宿主进程（读）。
 * 因此这里同时声明三件东西：
 *
 * - **key 常量 + DEFAULTS**：唯一事实来源，设置界面、Provider、Hook 侧都从这里取。
 * - **[AUTHORITY] / [KEY_ALL]**：只读 ContentProvider 通道的地址。
 * - **[REMOTE_GROUP] / [ACTION_CONFIG_CHANGED]**：框架远端偏好与广播通道。
 *
 * 数值型配置（开关 / 枚举 / 数值）统一存 Int，字符串型（颜色种子）存 String。
 */
object MqConfig {

    /** SharedPreferences 文件名。 */
    const val PREF_NAME = "qqmoremd_settings"

    /** 设置 Provider 授权名，QQ 进程通过它读取配置。 */
    const val AUTHORITY = "io.github.haperwu.qqmoremd.settings"

    /** Provider 中代表「全部配置」的 key。 */
    const val KEY_ALL = "__all__"

    /** 框架远端配置（libxposed RemotePreferences）的分组名。 */
    const val REMOTE_GROUP = "qqmoremd_settings"

    /** 模块 App 主动把配置推送给宿主进程时使用的广播 action。 */
    const val ACTION_CONFIG_CHANGED = "io.github.haperwu.qqmoremd.action.CONFIG_CHANGED"

    /** 广播里携带数值型配置的 extra key（Bundle&lt;String, Int&gt;）。 */
    const val EXTRA_KEYS = "io.github.haperwu.qqmoremd.extra.KEYS"

    /** 广播里携带字符串型配置的 extra key（Bundle&lt;String, String&gt;）。 */
    const val EXTRA_TEXT = "io.github.haperwu.qqmoremd.extra.TEXT"

    /** 目标宿主包名。 */
    const val TARGET_QQ = "com.tencent.mobileqq"

    /** 模块 App 自己的包名（宿主进程向它发设置回写广播时用）。 */
    const val MODULE_PKG = "io.github.haperwu.qqmoremd"

    /**
     * 宿主进程 → 模块 App 的设置回写广播。
     *
     * 宿主进程写不了框架托管的远端偏好（`getRemotePreferences` 在宿主侧是只读的），
     * 也解析不了模块 App 的 ContentProvider（QQ 的 manifest 没有 `<queries>` 声明，
     * 解析会报 Unknown authority）。广播是唯一不需要改 QQ manifest 的回写通道。
     */
    const val ACTION_SETTINGS_PUSH = "io.github.haperwu.qqmoremd.action.PUSH_SETTINGS"


    // ------------------------------------------------------------ 外观 / Appearance

    /** 模块总开关。 */
    const val KEY_ENABLED = "mq_enabled"

    /** 配色模式：0=跟随系统，1=浅色，2=深色。 */
    const val KEY_COLOR_MODE = "mq_color_mode"

    /** 是否使用系统动态取色（Material You）。关闭后使用 [KEY_SEED_COLOR]。 */
    const val KEY_DYNAMIC_COLOR = "mq_dynamic_color"

    /** 手动种子色，形如 "#6750A4"。 */
    const val KEY_SEED_COLOR = "mq_seed_color"

    /** 调色板风格：0=TonalSpot 1=Vibrant 2=Expressive 3=Content 4=FruitSalad 5=Neutral。 */
    const val KEY_PALETTE_STYLE = "mq_palette_style"

    /** 换肤强度：0=关闭 1=基础（只换主色/强调色） 2=完整（整套 MD3 色板）。 */
    const val KEY_SKIN_LEVEL = "mq_skin_level"

    /** 统一圆角半径（dp）。 */
    const val KEY_CORNER_RADIUS = "mq_corner_radius"

    /** 状态栏样式：0=保持 QQ 原样 1=透明 2=透明 + 浅色图标。 */
    const val KEY_STATUS_BAR = "mq_status_bar"

    /** 导航栏样式：0=保持 QQ 原样 1=透明 2=透明 + 浅色图标。 */
    const val KEY_NAV_BAR = "mq_nav_bar"

    /** 是否强制深色模式下文字也用深色（用于 OLED 深色界面反色实验）。 */
    const val KEY_FORCE_DARK_TEXT = "mq_force_dark_text"

    /** Phase 2：Compose 覆盖层总开关（实验功能，默认关闭）。 */
    const val KEY_OVERLAY_ENABLED = "mq_overlay_enabled"

    /** 是否输出逐条调试日志。 */
    const val KEY_LOG = "mq_log"

    // ------------------------------------------------------------ 常量

    /** 配色模式：跟随系统。 */
    const val COLOR_MODE_SYSTEM = 0

    /** 配色模式：浅色。 */
    const val COLOR_MODE_LIGHT = 1

    /** 配色模式：深色。 */
    const val COLOR_MODE_DARK = 2

    /** 调色板风格：TonalSpot（Material 3 默认）。 */
    const val PALETTE_TONAL_SPOT = 0

    /** 调色板风格：Vibrant。 */
    const val PALETTE_VIBRANT = 1

    /** 调色板风格：Expressive。 */
    const val PALETTE_EXPRESSIVE = 2

    /** 调色板风格：Content。 */
    const val PALETTE_CONTENT = 3

    /** 调色板风格：FruitSalad。 */
    const val PALETTE_FRUIT_SALAD = 4

    /** 调色板风格：Neutral。 */
    const val PALETTE_NEUTRAL = 5

    /** 调色板风格总数。 */
    const val PALETTE_COUNT = 6

    /** 调色板风格的可读名称。 */
    val PALETTE_NAMES = arrayOf(
        "TonalSpot", "Vibrant", "Expressive", "Content", "FruitSalad", "Neutral"
    )

    /** 换肤强度：关闭。 */
    const val SKIN_OFF = 0

    /** 换肤强度：基础。 */
    const val SKIN_BASIC = 1

    /** 换肤强度：完整。 */
    const val SKIN_FULL = 2

    /** 系统栏样式：保持原样。 */
    const val BAR_DEFAULT = 0

    /** 系统栏样式：透明。 */
    const val BAR_TRANSPARENT = 1

    /** 系统栏样式：透明 + 浅色图标。 */
    const val BAR_TRANSPARENT_LIGHT = 2

    /** 全部配置项的默认值。类型即存储类型（Int / String）。 */
    val DEFAULTS: Map<String, Any> = mapOf(
        KEY_ENABLED to 1,
        KEY_COLOR_MODE to COLOR_MODE_SYSTEM,
        KEY_DYNAMIC_COLOR to 1,
        KEY_SEED_COLOR to "#6750A4",
        KEY_PALETTE_STYLE to PALETTE_TONAL_SPOT,
        KEY_SKIN_LEVEL to SKIN_FULL,
        KEY_CORNER_RADIUS to 16,
        KEY_STATUS_BAR to BAR_TRANSPARENT,
        KEY_NAV_BAR to BAR_TRANSPARENT,
        KEY_FORCE_DARK_TEXT to 0,
        KEY_OVERLAY_ENABLED to 0,
        KEY_LOG to 0
    )

    /** 全部配置项 key（顺序稳定）。 */
    val ALL_KEYS: List<String> = DEFAULTS.keys.toList()

    /** 全部配置对应的 Provider URI。 */
    val allUri: Uri = Uri.parse("content://$AUTHORITY/$KEY_ALL")

    /** 模块 App 侧 SharedPreferences。 */
    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 把任意存储值归一化成 Int（布尔按 1/0）。 */
    fun toInt(value: Any?): Int = when (value) {
        null -> 0
        is Boolean -> if (value) 1 else 0
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: 0
        else -> 0
    }

    fun readInt(prefs: SharedPreferences, key: String, default: Int): Int {
        if (!prefs.contains(key)) return default
        return toInt(prefs.all[key])
    }

    fun readBool(prefs: SharedPreferences, key: String, default: Boolean): Boolean {
        if (!prefs.contains(key)) return default
        return when (val value = prefs.all[key]) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.toIntOrNull()?.let { it != 0 } ?: default
            else -> default
        }
    }

    fun readString(prefs: SharedPreferences, key: String, default: String = ""): String {
        if (!prefs.contains(key)) return default
        return prefs.all[key] as? String ?: default
    }

    /** 某个 key 的默认值。 */
    fun defaultOf(key: String): Any? = DEFAULTS[key]

    /** 该 key 是否是字符串型配置（决定跨进程通道的取值方式）。 */
    fun isStringKey(key: String): Boolean = DEFAULTS[key] is String
}
