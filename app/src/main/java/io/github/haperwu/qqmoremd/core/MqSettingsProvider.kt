package io.github.haperwu.qqmoremd.core

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle

/**
 * 配置读取通道（模块 App 侧）。
 *
 * 宿主进程（QQ）读不到模块 App 的 data 分区，因此通过这个只读 Provider 取配置：
 *
 * - `content://io.github.haperwu.qqmoremd.settings/__all__` → 列 `k`,`v`,`s`
 * - `content://io.github.haperwu.qqmoremd.settings/<key>`    → 列 `k`,`v`,`s`
 *
 * `v` 是数值型配置（开关 / 枚举 / 数值），`s` 是字符串型配置（种子色）。
 *
 * 写入走 `call("set", key, extras)`：更新模块 App 的 SharedPreferences 并重新广播。
 */
class MqSettingsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val all = try {
            MqConfig.prefs(ctx).all
        } catch (t: Throwable) {
            MqLog.e("settings query failed: $uri", t)
            emptyMap()
        }
        val cursor = MatrixCursor(arrayOf("k", "v", "s"))
        val key = uri.lastPathSegment
        try {
            if (key.isNullOrEmpty() || key == MqConfig.KEY_ALL) {
                for ((k, v) in all) {
                    cursor.addRow(rowOf(k, v))
                }
            } else {
                val value = all[key] ?: return cursor
                cursor.addRow(rowOf(key, value))
            }
        } catch (t: Throwable) {
            MqLog.e("settings rows failed: $uri", t)
        }
        return cursor
    }

    /** 一行配置：k=键，v=数值，s=字符串（无字符串时为空）。 */
    private fun rowOf(key: String, value: Any?): Array<Any> = arrayOf(
        key,
        MqConfig.toInt(value),
        if (value is String) value else ""
    )

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.qqmoremd.settings"

    /**
     * 写入口：`call("set", key, bundleOf("v" to value))`。
     *
     * 宿主进程（QQ）里的 Compose 覆盖层通过它把设置写回模块 App，
     * 由模块 App 负责更新 SharedPreferences 并重新广播给所有进程。
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "set" || arg.isNullOrEmpty()) return null
        val ctx = context ?: return null
        try {
            // Bundle.get 已废弃：用 getString / getInt 分别取，
            // 面板写回时按值的类型决定用哪一种。
            val value: Any? = extras?.getString("v") ?: extras?.getInt("v")
            val editor = MqConfig.prefs(ctx).edit()
            when (value) {
                is Boolean -> editor.putBoolean(arg, value)
                is Int -> editor.putInt(arg, value)
                is Long -> editor.putLong(arg, value)
                is String -> editor.putString(arg, value)
                else -> return null
            }
            editor.apply()
            MqRemoteSettings.publishCurrent(ctx)
            MqLog.i("settings updated via provider: " + arg)
            return Bundle()
        } catch (t: Throwable) {
            MqLog.e("settings write failed: " + arg, t)
            return null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
