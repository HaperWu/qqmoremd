package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * 配置下发通道（模块 App 侧）。
 *
 * 宿主进程（QQ）读不到模块 App 的 data 分区，因此配置必须由模块 App 主动推送。
 * 三条互不依赖的通道，任何一条可用即可生效：
 *
 * 1. [publishToRemote] —— libxposed 框架远端配置（RemotePreferences）。
 *    数据由框架托管，模块 App 进程被杀也不影响宿主进程读取，这是最可靠的一条。
 * 2. [broadcast] —— 模块 App 主动向 QQ 发送带配置值的显式广播，
 *    宿主进程里的运行时 Receiver 立即接收。
 * 3. [MqSettingsProvider] —— 只读 ContentProvider 通道（模块 App 进程存活时可用）。
 */
object MqRemoteSettings {

    private var service: XposedService? = null
    private var registered = false

    /**
     * 注册框架服务监听。
     *
     * 框架会在模块 App 的 XposedProvider 被创建时下发 binder，
     * 收到后立刻把本地配置写入框架远端存储。
     */
    fun register(context: Context) {
        if (registered) return
        registered = true
        try {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(bound: XposedService) {
                    service = bound
                    MqLog.i("xposed service bound, publishing settings")
                    // 先吸收远端（宿主进程可能改过配色），再把本地发布回去，
                    // 否则本地旧值会把宿主侧的修改覆盖掉。
                    adoptRemote(context, bound)
                    publishToRemote(context)
                    watchRemote(context, bound)
                }

                override fun onServiceDied(dead: XposedService) {
                    if (service === dead) service = null
                }
            })
        } catch (t: Throwable) {
            // 框架没有下发服务（或运行在不完整实现的框架上）：退回 Provider + 广播通道。
            MqLog.w("xposed service listener unavailable: " + t)
        }
    }

    /** 把本地配置发布到所有通道（远端存储 + 广播）。 */
    fun publishCurrent(context: Context) {
        publishToRemote(context)
        broadcast(context)
    }

    /**
     * 把框架托管的远端配置吸收到本地。
     *
     * 远端配置是跨进程的唯一真值来源：宿主进程（QQ 里的悬浮面板）可以直接写它，
     * 而宿主进程拿不到模块 App 的 ContentProvider（QQ 的 manifest 没有 `<queries>` 声明）。
     */
    private fun adoptRemote(context: Context, bound: XposedService) {
        try {
            val remote = bound.getRemotePreferences(MqConfig.REMOTE_GROUP)
            val all = remote.all ?: return
            if (all.isEmpty()) return
            val local = MqConfig.prefs(context)
            val editor = local.edit()
            var changed = 0
            for ((key, value) in all) {
                if (key !in MqConfig.ALL_KEYS) continue
                val current = local.all[key]
                val same = when (value) {
                    is Boolean -> MqConfig.toInt(value) == MqConfig.toInt(current)
                    is Number -> MqConfig.toInt(value) == MqConfig.toInt(current)
                    is String -> value == (current as? String)
                    else -> false
                }
                if (same) continue
                when (value) {
                    is Boolean -> editor.putInt(key, if (value) 1 else 0)
                    is Number -> editor.putInt(key, value.toInt())
                    is String -> editor.putString(key, value)
                    else -> Unit
                }
                changed++
            }
            if (changed > 0) {
                editor.apply()
                MqLog.i("remote settings adopted: $changed keys")
            }
        } catch (t: Throwable) {
            MqLog.w("adopt remote failed: " + t)
        }
    }

    /** 监听远端配置变化：宿主进程改过配色后，模块 App 立刻吸收。 */
    private fun watchRemote(context: Context, bound: XposedService) {
        if (remoteWatched) return
        remoteWatched = true
        try {
            val remote = bound.getRemotePreferences(MqConfig.REMOTE_GROUP)
            remote.registerOnSharedPreferenceChangeListener { _, _ ->
                adoptRemote(context, bound)
            }
        } catch (t: Throwable) {
            MqLog.w("remote watch failed: " + t)
        }
    }

    private var remoteWatched = false

    /** 写入框架托管的远端配置。 */
    fun publishToRemote(context: Context) {
        val bound = service ?: return
        try {
            val local = MqConfig.prefs(context)
            val remote = bound.getRemotePreferences(MqConfig.REMOTE_GROUP)
            val editor = remote.edit()
            // 清掉远端里已经不存在的旧配置项，否则远端与本地键集合不一致，
            // 会让配置通道反复判定为「有变化」。
            val localKeys = local.all.keys
            for (key in remote.all.keys) {
                if (key !in localKeys) editor.remove(key)
            }
            for ((key, value) in local.all) {
                when (value) {
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Long -> editor.putLong(key, value)
                    is String -> editor.putString(key, value)
                    else -> Unit
                }
            }
            editor.apply()
            MqLog.i("remote settings published: " + local.all.size + " keys")
        } catch (t: Throwable) {
            MqLog.w("remote publish failed: " + t)
        }
    }

    /**
     * 向 QQ 推送一份配置。
     *
     * 广播是显式的（限定包名），不会唤醒其它应用；
     * 宿主进程用运行时 Receiver 接收，收到后立即生效。
     */
    fun broadcast(context: Context) {
        try {
            val local = MqConfig.prefs(context)
            val payload = Bundle()
            val text = Bundle()
            var count = 0
            for ((key, value) in local.all) {
                if (value is String) {
                    text.putString(key, value)
                } else {
                    payload.putInt(key, MqConfig.toInt(value))
                }
                count++
            }
            val intent = Intent(MqConfig.ACTION_CONFIG_CHANGED)
            intent.setPackage(MqConfig.TARGET_QQ)
            intent.putExtra(MqConfig.EXTRA_KEYS, payload)
            intent.putExtra(MqConfig.EXTRA_TEXT, text)
            context.sendBroadcast(intent)
            MqLog.i("settings broadcast sent: " + count + " keys")
        } catch (t: Throwable) {
            MqLog.w("settings broadcast failed: " + t)
        }
    }
}
