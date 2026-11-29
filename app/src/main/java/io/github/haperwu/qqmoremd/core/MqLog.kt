package io.github.haperwu.qqmoremd.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

/**
 * 统一日志出口。
 *
 * - TAG 固定为 [TAG]（"qqmoremd"），便于 `adb logcat -s qqmoremd` 观察。
 * - 初始化 / Hook 成功失败 / 配置读取等关键信息始终输出；
 *   逐条调试信息由配置项 `mq_log` 控制。
 */
object MqLog {

    const val TAG = "qqmoremd"

    @Volatile
    private var framework: XposedInterface? = null

    /** 是否输出逐条调试日志（由 `mq_log` 配置项驱动）。 */
    @Volatile
    var verbose: Boolean = false

    fun attach(fx: XposedInterface) {
        framework = fx
    }

    /** 供设置读取器等组件使用：取得当前进程里的框架接口。 */
    fun framework(): XposedInterface? = framework

    fun i(message: String) = write(Log.INFO, message, null)

    fun w(message: String, error: Throwable? = null) = write(Log.WARN, message, error)

    fun e(message: String, error: Throwable? = null) = write(Log.ERROR, message, error)

    fun v(message: String) {
        if (verbose) write(Log.DEBUG, message, null)
    }

    private fun write(level: Int, message: String, error: Throwable?) {
        val fx = framework
        if (fx != null) {
            try {
                if (error != null) fx.log(level, TAG, message, error) else fx.log(level, TAG, message)
            } catch (t: Throwable) {
                // 框架尚未 attach 时退回 Logcat
            }
        }
        // 同时写一份到 Logcat，方便 `adb logcat -s qqmoremd` 直接观察
        try {
            if (error != null) Log.e(TAG, message, error) else Log.println(level, TAG, message)
        } catch (ignored: Throwable) {
        }
    }
}
