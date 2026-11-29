package io.github.haperwu.qqmoremd

import android.app.Application
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.core.MqLog
import io.github.haperwu.qqmoremd.core.MqRemoteSettings
import io.github.haperwu.qqmoremd.ui.MqSettingsState

/**
 * 模块 App 进程入口。
 *
 * 负责：
 * - 初始化配置默认值（首次启动时把 DEFAULTS 落盘，保证 Provider 能返回完整键集）；
 * - 向框架注册远端配置通道，把本地配置推给宿主进程；
 * - 供设置界面订阅配置状态。
 */
class QqMoreMdApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        ensureDefaults()
        MqSettingsState.attach(this)
        MqRemoteSettings.register(this)
        MqLog.i("qqmoremd app started, prefs=${MqConfig.prefs(this).all.size} keys")
    }

    /** 首次启动时把默认配置写入 SharedPreferences。 */
    private fun ensureDefaults() {
        try {
            val prefs = MqConfig.prefs(this)
            val editor = prefs.edit()
            var changed = false
            for ((key, def) in MqConfig.DEFAULTS) {
                if (!prefs.contains(key)) {
                    when (def) {
                        is Int -> editor.putInt(key, def)
                        is Boolean -> editor.putBoolean(key, def)
                        is String -> editor.putString(key, def)
                        else -> Unit
                    }
                    changed = true
                }
            }
            if (changed) editor.apply()
        } catch (t: Throwable) {
            MqLog.e("ensure defaults failed", t)
        }
    }
}
