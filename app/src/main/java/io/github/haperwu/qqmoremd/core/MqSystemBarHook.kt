package io.github.haperwu.qqmoremd.core

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.Window
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 系统栏（状态栏 / 导航栏）外观调整。
 *
 * 这里只改**颜色与图标明暗**，不动布局：
 * 强行 `setDecorFitsSystemWindows(false)` 会让 QQ 自绘的顶部栏钻到状态栏下面，
 * 而 QQ 9.x 的顶栏是自己算的 padding，模块没法补偿，容易出「标题被状态栏盖住」的兼容问题。
 *
 * Hook 点选 `Activity.onResume` / `onPostResume`：
 * - `onResume` 基本每个 Activity 都会 `super.onResume()`，能兜住大部分页面；
 * - `onPostResume` 极少被重写，作为补充。
 */
object MqSystemBarHook {

    /** 安装 Hook。 */
    fun install() {
        val activity = Activity::class.java
        MqHook.hookMethod("mq.bars.onResume", activity, "onResume") { call ->
            val result = call.proceed()
            (call.thisObject as? Activity)?.let { apply(it) }
            result
        }
        MqHook.hookMethod("mq.bars.onPostResume", activity, "onPostResume") { call ->
            val result = call.proceed()
            (call.thisObject as? Activity)?.let { apply(it) }
            result
        }
    }

    /** 把配置里的系统栏样式应用到 Activity。 */
    fun apply(activity: Activity) {
        try {
            val window: Window = activity.window ?: return
            val decor = window.decorView

            tintHostBackgrounds(activity)

            val statusMode = MqSettingsClient.int(MqConfig.KEY_STATUS_BAR, MqConfig.BAR_TRANSPARENT)
            val navMode = MqSettingsClient.int(MqConfig.KEY_NAV_BAR, MqConfig.BAR_TRANSPARENT)
            if (statusMode == MqConfig.BAR_DEFAULT && navMode == MqConfig.BAR_DEFAULT) return

            // QQ 自己会重置窗口属性，加一个布局回调反复兜底。
            decor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                applyOnce(window, statusMode, navMode)
            }

            applyOnce(window, statusMode, navMode)
        } catch (t: Throwable) {
            MqLog.w("system bar apply failed", t)
        }
    }

    /**
     * 宿主底色兜底 + 诊断。
     *
     * QQ 主界面的会话列表白底与顶栏淡蓝并不走 `android.content.res.Resources`，
     * 而是 QQ 自有 `r/` 资源树（`r/l/qui_common_bg_top_light.xml`、`r/k/qui_bg_nav_primary.9.png`）。
     * 这里遍历宿主视图树，找出白色 / 淡蓝色的纯色背景并按当前色板换掉，
     * 同时把命中情况打出来，便于确认到底是哪一层在画底色。
     */
    private fun tintHostBackgrounds(activity: Activity) {
        try {
            val decor = activity.window?.decorView ?: return
            tintDrawableBackground(decor, "decor")
            val content = decor.findViewById<android.view.View>(android.R.id.content)
            if (content != null) tintDrawableBackground(content, "content")
            scanForFlatBackgrounds(decor)
            // QQ 主界面是异步构建的，onResume 时只有闪屏页；延后再扫几次。
            for (delay in longArrayOf(800L, 2000L, 4500L)) {
                decor.postDelayed({ scanForFlatBackgrounds(decor) }, delay)
            }
            // QQ 的列表是懒加载的，切页之后才会出现；持续扫一会儿。
            repeat(24) { i ->
                decor.postDelayed({ scanForFlatBackgrounds(decor, quiet = i > 2) }, 1500L * (i + 1))
            }
        } catch (t: Throwable) {
            MqLog.i("host background tint failed: " + t)
        }
    }

    /** 深度优先扫描宿主视图树，定位纯白 / 淡蓝的纯色背景。 */
    private fun scanForFlatBackgrounds(root: android.view.View, quiet: Boolean = false) {
        try {
            val stack = ArrayDeque<Pair<android.view.View, Int>>()
            stack.addLast(root to 0)
            var scanned = 0
            var hits = 0
            var itemBgLogged = 0
            val treeNodes = ArrayList<Pair<android.view.View, Int>>()
            while (stack.isNotEmpty() && scanned < 600) {
                val (view, depth) = stack.removeLast()
                scanned++
                treeNodes.add(view to depth)
                val bg = view.background
                // 会话列表行诊断：整行宽、较矮的 View，把它的背景类型/颜色打出来
                // （quiet 轮次不打印，避免日志被刷爆）
                if (bg != null && !quiet && view.width >= 1000 && view.height in 40..600) {
                    if (itemBgLogged < 24) {
                        itemBgLogged++
                        val desc = when (bg) {
                            is android.graphics.drawable.ColorDrawable -> "ColorDrawable " + hex(bg.color)
                            is android.graphics.drawable.GradientDrawable -> "GradientDrawable colors=" +
                                (bg.colors?.joinToString(",") { hex(it) } ?: "null") +
                                " corner=" + bg.cornerRadius
                            is android.graphics.drawable.BitmapDrawable -> "BitmapDrawable " +
                                (bg.bitmap?.let { bmp ->
                                    "${bmp.width}x${bmp.height} center=" + hex(
                                        bmp.getPixel(bmp.width / 2, bmp.height / 2)
                                    )
                                } ?: "no bitmap")
                            else -> bg.javaClass.name
                        }
                        MqLog.i(
                            "item bg: " + view.javaClass.name + " " + view.width + "x" + view.height +
                                " bg=" + desc +
                                " tint=" + (view.backgroundTintList?.defaultColor?.let { hex(it) } ?: "null")
                        )
                    }
                }
                if (bg is android.graphics.drawable.ColorDrawable) {
                    val c = bg.color
                    if ((c ushr 24) == 0xFF && (c and 0x00FFFFFF) >= 0xF0F0F0) {
                        hits++
                        val target = MqSkin.resolve(0, c, null)
                        if (!quiet) {
                            MqLog.i(
                                "flat bg hit: " + view.javaClass.name +
                                    " " + hex(c) + " -> " + hex(target) +
                                    " size=" + view.width + "x" + view.height
                            )
                        }
                        if (target != c) view.setBackgroundColor(target)
                    }
                }
                if (depth < 14 && view is android.view.ViewGroup) {
                    for (i in 0 until view.childCount) {
                        val child = view.getChildAt(i)
                        if (child != null) stack.addLast(child to depth + 1)
                    }
                }
            }
            if (quiet && hits == 0) return
            if (!quiet) MqLog.i("flat bg scan done: scanned=$scanned hits=$hits")
            if (!quiet && scanned > 20) {
                val hist = HashMap<String, Int>()
                for ((v, _) in treeNodes) {
                    val n = v.javaClass.name
                    hist[n] = (hist[n] ?: 0) + 1
                }
                val top = hist.entries.sortedByDescending { it.value }.take(18)
                    .joinToString(", ") { it.key.substringAfterLast('.') + "x" + it.value }
                MqLog.i("view tree: " + top)
            }
        } catch (t: Throwable) {
            MqLog.i("flat bg scan failed: " + t)
        }
    }

    private fun tintDrawableBackground(view: android.view.View, tag: String) {
        try {
            val bg = view.background ?: return
            if (bg !is android.graphics.drawable.ColorDrawable) {
                MqLog.i("host bg[$tag]: " + bg.javaClass.name)
                return
            }
            val cur = bg.color
            val target = MqSkin.resolve(0, cur, null)
            MqLog.i(
                "host bg[$tag]: " + bg.javaClass.simpleName +
                    " " + hex(cur) + " -> " + hex(target)
            )
            if (target != cur && (cur ushr 24) == 0xFF) {
                view.setBackgroundColor(target)
                MqLog.i("host bg[$tag] tinted " + hex(cur) + " -> " + hex(target))
            }
        } catch (t: Throwable) {
            MqLog.v("host bg tint failed: " + t)
        }
    }

    private fun hex(c: Int): String =
        String.format("%08X", c)

    /** 只设置颜色和图标明暗，不动布局。 */
    // statusBarColor / navigationBarColor 在 API 35 起被标记废弃，
    // 但低版本系统上仍然是控制系统栏底色的唯一手段，这里保留并显式抑制告警。
    @Suppress("DEPRECATION")
    private fun applyOnce(window: Window, statusMode: Int, navMode: Int) {
        try {
            val dark = MqSkin.isDark()
            val controller: WindowInsetsControllerCompat =
                WindowCompat.getInsetsController(window, window.decorView)

            if (statusMode != MqConfig.BAR_DEFAULT) {
                window.statusBarColor = Color.TRANSPARENT
                // 2 = 强制浅色（白色）图标；1 = 跟随主题自动。
                controller.isAppearanceLightStatusBars = when (statusMode) {
                    MqConfig.BAR_TRANSPARENT_LIGHT -> false
                    else -> !dark
                }
            }

            if (navMode != MqConfig.BAR_DEFAULT) {
                window.navigationBarColor = Color.TRANSPARENT
                controller.isAppearanceLightNavigationBars = when (navMode) {
                    MqConfig.BAR_TRANSPARENT_LIGHT -> false
                    else -> !dark
                }
                // Android 10+ 导航栏默认会加一层对比度底色，去掉才能真正透明。
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
            }
        } catch (t: Throwable) {
            MqLog.v("system bar apply once failed: " + t)
        }
    }
}
