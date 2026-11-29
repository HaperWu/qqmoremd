package io.github.haperwu.qqmoremd.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import io.github.haperwu.qqmoremd.core.MqConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置界面风格。
 *
 * [storageValue] 是写入 SharedPreferences 的稳定标识，不要随意修改。
 */
enum class UiStyle(val storageValue: String) {
    MATERIAL("material"),
    MIUIX("miuix");

    companion object {
        const val STORAGE_MATERIAL = "material"
        const val STORAGE_MIUIX = "miuix"

        fun fromStorage(value: String?): UiStyle =
            entries.firstOrNull { it.storageValue == value } ?: MATERIAL
    }
}

/**
 * 设置页界面风格的持久化状态。
 *
 * - 存储：独立的 SharedPreferences（`qqmoremd_ui`），key = `mq_ui_theme`
 * - 取值："material" / "miuix"，默认 "material"
 * - 通过 [style] 这个 StateFlow 供 Compose 观察
 */
object UiThemeState {

    const val KEY_UI_THEME = "mq_ui_theme"
    private const val PREFS_NAME = "qqmoremd_ui"

    private val _style = MutableStateFlow(UiStyle.MATERIAL)

    /** 当前界面风格，Compose 侧用 collectAsState() 订阅。 */
    val style: StateFlow<UiStyle> = _style.asStateFlow()

    private var prefs: SharedPreferences? = null

    /** 绑定 Context 并从持久化数据恢复界面风格，可重复调用。 */
    @Synchronized
    fun attach(context: Context) {
        val appContext = context.applicationContext
        val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val stored = try {
            sp.getString(KEY_UI_THEME, null)
        } catch (t: Throwable) {
            null
        }
        _style.value = UiStyle.fromStorage(stored)
    }

    /** 显式设置界面风格并持久化。 */
    fun set(style: UiStyle) {
        _style.value = style
        try {
            prefs?.edit()?.putString(KEY_UI_THEME, style.storageValue)?.apply()
        } catch (t: Throwable) {
            // 持久化失败不影响本次会话内的切换
        }
    }

    /** 在 Material 3 与 Miuix 之间来回切换。 */
    fun toggle() {
        set(if (_style.value == UiStyle.MATERIAL) UiStyle.MIUIX else UiStyle.MATERIAL)
    }
}

/* ------------------------------------------------------------------------------------ *
 * 共享的取值 / 校验工具（internal，仅本模块可见）
 * ------------------------------------------------------------------------------------ */

/** 默认种子色。 */
internal const val DEFAULT_SEED_HEX = "#6750A4"

/** 预设种子色，点击色块即写入。 */
internal val SEED_COLOR_PRESETS: List<String> = listOf(
    "#6750A4",
    "#0B57D0",
    "#006A60",
    "#B3261E",
    "#8E4E00",
    "#7D5260"
)

private val SEED_HEX_REGEX = Regex("^#[0-9a-fA-F]{6}$")

/** 是否是合法的 `#RRGGBB` 种子色。 */
internal fun isValidSeedHex(value: String): Boolean = SEED_HEX_REGEX.matches(value.trim())

/** 把 `#RRGGBB` 解析成 ARGB Int；非法返回 null（调用方需自行处理，不要崩溃）。 */
internal fun parseSeedHex(value: String): Int? {
    val text = value.trim()
    if (!SEED_HEX_REGEX.matches(text)) return null
    return try {
        AndroidColor.parseColor(text)
    } catch (t: Throwable) {
        null
    }
}

/** 规范化成 `#RRGGBB`（大写）。非法输入回退到默认种子色。 */
internal fun normalizeSeedHex(value: String): String {
    val text = value.trim()
    if (!SEED_HEX_REGEX.matches(text)) return DEFAULT_SEED_HEX
    return text.uppercase()
}

/** 从配置 Map 里取 Int。 */
internal fun Map<String, Any>.mqInt(key: String, default: Int = 0): Int {
    val raw = this[key] ?: return default
    return try {
        MqConfig.toInt(raw)
    } catch (t: Throwable) {
        default
    }
}

/** 从配置 Map 里取 Boolean。 */
internal fun Map<String, Any>.mqBool(key: String, default: Boolean = false): Boolean {
    val raw = this[key] ?: return default
    return when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        is String -> raw.trim().toIntOrNull()?.let { it != 0 } ?: default
        else -> default
    }
}

/** 从配置 Map 里取 String。 */
internal fun Map<String, Any>.mqString(key: String, default: String = ""): String =
    (this[key] as? String) ?: default
