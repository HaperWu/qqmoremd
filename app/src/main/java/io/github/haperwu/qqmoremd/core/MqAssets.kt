package io.github.haperwu.qqmoremd.core

import android.content.res.AssetManager
import java.io.InputStream

/**
 * 模块自身资源（assets）读取器。
 *
 * 模块 APK 被框架加载进宿主进程后，模块 ClassLoader 的 classpath 里就带着这个 APK，
 * 因此 `assets/xxx` 可以直接用 ClassLoader 读；万一读不到（例如部分框架实现
 * 用了自定义 ClassLoader），再退回 AssetManager.addAssetPath 反射的路子。
 */
object MqAssets {

    /** 读取模块 assets 下的文件内容。 */
    fun readText(name: String): String? {
        openStream(name)?.use { stream ->
            return stream.readBytes().toString(Charsets.UTF_8)
        }
        return null
    }

    /** 打开模块 assets 下的文件流。 */
    fun openStream(name: String): InputStream? {
        val path = if (name.startsWith("assets/")) name else "assets/$name"

        // ① ClassLoader 直读（最常见、最可靠）
        try {
            val cl = MqAssets::class.java.classLoader
            cl?.getResourceAsStream(path)?.let { return it }
        } catch (t: Throwable) {
            MqLog.v("classloader asset read failed: $path ($t)")
        }

        // ② 回退到宿主 ClassLoader
        try {
            val hostCl = MqApp.currentApplication()?.javaClass?.classLoader
            hostCl?.getResourceAsStream(path)?.let { return it }
        } catch (t: Throwable) {
            MqLog.v("host classloader asset read failed: $path ($t)")
        }

        // ③ AssetManager.addAssetPath 反射
        try {
            val app = MqApp.currentApplication() ?: return null
            val am = app.assets
            val add = AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            val sourceDir = MqModuleInfo.sourceDir() ?: return null
            add.invoke(am, sourceDir)
            return am.open(path.removePrefix("assets/"), AssetManager.ACCESS_STREAMING)
        } catch (t: Throwable) {
            MqLog.v("assetmanager asset read failed: $path ($t)")
        }
        return null
    }
}

/**
 * 模块 APK 的位置信息。
 *
 * libxposed API 102 提供 [io.github.libxposed.api.XposedInterface.getModuleApplicationInfo]，
 * 里面带 `sourceDir`，是模块 APK 在设备上的绝对路径。
 */
object MqModuleInfo {

    @Volatile
    private var cachedSourceDir: String? = null

    /** 模块 APK 的 sourceDir。 */
    fun sourceDir(): String? {
        cachedSourceDir?.let { return it }
        val info = try {
            MqLog.framework()?.getModuleApplicationInfo()
        } catch (t: Throwable) {
            MqLog.w("module application info unavailable: " + t)
            null
        }
        val dir = info?.sourceDir
        if (!dir.isNullOrEmpty()) cachedSourceDir = dir
        return dir
    }
}
