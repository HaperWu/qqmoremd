package io.github.haperwu.qqmoremd.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * 模块 App 侧的设置回写接收器。
 *
 * 背景：宿主进程（QQ 里运行的 qqmoremd 悬浮面板）改配色后需要把新值落回模块 App，
 * 否则设置界面里看不到宿主侧的改动。宿主进程只有三条通道可用：
 *
 * 1. 框架托管的远端偏好 `getRemotePreferences(...)` —— **宿主侧是只读的**
 *    （写会抛 `UnsupportedOperationException: Read only implementation`）；
 * 2. 模块 App 的 ContentProvider —— **宿主侧解析不了 authority**
 *    （QQ 的 manifest 没有 `<queries>` 声明，会抛 `Unknown authority`）；
 * 3. 显式广播 —— 唯一不需要修改 QQ manifest 的通道 ✓。
 *
 * 所以宿主进程把新值用广播发到这里，这里写进本地 SharedPreferences，
 * 再通过 [MqRemoteSettings] 发布到所有跨进程通道，闭环完成。
 */
class MqSettingsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent == null) return
        if (intent.action != MqConfig.ACTION_SETTINGS_PUSH) return
        val ctx = context?.applicationContext ?: return
        val payload: Bundle? = intent.getBundleExtra(MqConfig.EXTRA_KEYS)
        val text: Bundle? = intent.getBundleExtra(MqConfig.EXTRA_TEXT)
        if (payload == null && text == null) return

        try {
            val prefs = MqConfig.prefs(ctx)
            val editor = prefs.edit()
            var changed = 0
            payload?.keySet()?.forEach { key ->
                if (key !in MqConfig.ALL_KEYS) return@forEach
                editor.putInt(key, payload.getInt(key))
                changed++
            }
            text?.keySet()?.forEach { key ->
                if (key !in MqConfig.ALL_KEYS) return@forEach
                editor.putString(key, text.getString(key) ?: return@forEach)
                changed++
            }
            if (changed > 0) {
                editor.apply()
                MqLog.i("host settings pushed: $changed keys")
                // 落库后立刻推给宿主，宿主侧立即生效。
                MqRemoteSettings.publishCurrent(ctx)
            }
        } catch (t: Throwable) {
            MqLog.w("host settings push failed: " + t)
        }
    }
}
