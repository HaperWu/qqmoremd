package io.github.haperwu.qqmoremd.ui

import android.content.Context
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.core.MqLog
import io.github.haperwu.qqmoremd.core.MqRemoteSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置界面侧的配置状态。
 *
 * 写操作单一出口：所有 setter → 写 SharedPreferences → 发布到所有跨进程通道
 * （框架远端偏好 + 显式广播 + Provider）。
 */
object MqSettingsState {

    private val _values = MutableStateFlow<Map<String, Any>>(emptyMap())

    /** 当前配置快照，供 Compose 观察。 */
    val values: StateFlow<Map<String, Any>> = _values.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    /** 绑定模块 App 上下文（由 Application 初始化时调用）。 */
    fun attach(context: Context) {
        appContext = context.applicationContext
        // 监听本地配置变化：宿主进程（QQ 里的悬浮面板）通过远端配置改写本地时，
        // 设置界面能立刻反映出来。
        try {
            val prefs = MqConfig.prefs(context)
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                reload()
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            prefsListener = listener
        } catch (t: Throwable) {
            MqLog.w("prefs listener failed: " + t)
        }
        reload()
    }

    /** SharedPreferences 只持有监听器的弱引用，这里保留强引用防止被回收。 */
    private var prefsListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** 从 SharedPreferences 重新载入配置。 */
    fun reload() {
        val ctx = appContext ?: return
        try {
            // SharedPreferences.getAll() 的返回类型是 Map<String, ?>，直接喂给
            // HashMap<String, Any> 会因为通配符捕获失败（Kotlin 选不出重载），
            // 所以这里先按星号投影读出来，再逐项塞进可变 Map。
            val raw: Map<String, *> = MqConfig.prefs(ctx).all
            val all = LinkedHashMap<String, Any>()
            for ((key, value) in raw) {
                if (value != null) all[key] = value
            }
            for ((key, def) in MqConfig.DEFAULTS) {
                if (!all.containsKey(key)) all[key] = def
            }
            _values.value = all
        } catch (t: Throwable) {
            MqLog.e("settings reload failed", t)
        }
    }

    fun int(key: String, default: Int = 0): Int {
        val v = _values.value[key] ?: MqConfig.DEFAULTS[key] ?: default
        return MqConfig.toInt(v)
    }

    fun bool(key: String, default: Boolean = false): Boolean {
        val v = _values.value[key] ?: MqConfig.DEFAULTS[key] ?: default
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.toIntOrNull()?.let { it != 0 } ?: default
            else -> default
        }
    }

    fun string(key: String, default: String = ""): String {
        val v = _values.value[key] ?: MqConfig.DEFAULTS[key] ?: default
        return v as? String ?: default
    }

    fun setInt(key: String, value: Int) = write(key, value)

    fun setBool(key: String, value: Boolean) = write(key, if (value) 1 else 0)

    fun setString(key: String, value: String) = write(key, value)

    /** 写入并发布。 */
    private fun write(key: String, value: Any) {
        val ctx = appContext ?: return
        try {
            val prefs = MqConfig.prefs(ctx)
            prefs.edit().apply {
                when (value) {
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                    else -> Unit
                }
            }.apply()
            reload()
            publish(ctx)
        } catch (t: Throwable) {
            MqLog.e("settings write failed: $key", t)
        }
    }

    /** 把配置推送到宿主进程（框架远端偏好 + 显式广播）。 */
    fun publish(ctx: Context) {
        try {
            MqRemoteSettings.publishCurrent(ctx)
        } catch (t: Throwable) {
            MqLog.e("settings publish failed", t)
        }
    }
}
