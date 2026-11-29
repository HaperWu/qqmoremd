package io.github.haperwu.qqmoremd.core

import android.content.Context

/**
 * 获取被 Hook 进程内的 Application 上下文。
 *
 * libxposed API 102 的 PackageReadyParam 只提供 ClassLoader，
 * 这里沿用反射 `ActivityThread.currentApplication()` 的方式拿到当前进程的 Application。
 */
object MqApp {

    @Volatile
    private var cached: Context? = null

    fun currentApplication(): Context? {
        cached?.let { return it }
        return try {
            val clazz = Class.forName("android.app.ActivityThread")
            val app = clazz.getMethod("currentApplication").invoke(null) as? Context
            if (app != null) cached = app
            app
        } catch (t: Throwable) {
            null
        }
    }
}
