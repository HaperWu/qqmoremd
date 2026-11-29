package io.github.haperwu.qqmoremd.core

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import io.github.haperwu.qqmoremd.ui.overlay.QqMoreMdOverlayPanel

/**
 * Phase 2：Compose 覆盖层。
 *
 * Material3TIM 的做法是在宿主 decorView 上盖一整块 Compose UI，把 QQ 原生界面整个替换掉。
 * 那需要把 QQNT 的 kernel 反射桥（两万行）做出来，本模块目前不做那么大的工程，
 * 而是先用同一套技术路线做一个 **Material You 悬浮控制面板**：
 *
 * - 挂在 QQ 每个 Activity 的 decorView 右下角（避开底部标签栏）；
 * - 面板里可以直接改配色模式 / 调色板风格 / 种子色，改完**当前进程立刻换肤**；
 * - 通过显式广播（[MqConfig.ACTION_SETTINGS_PUSH]）写回模块 App 的 SharedPreferences，做到持久化。
 *
 * 为什么走广播而不是 ContentProvider：
 * 宿主进程里 `getRemotePreferences()` 是只读的（抛 `UnsupportedOperationException: Read only implementation`），
 * 而 QQ 的 manifest 里没有 `<queries>` 声明，解析模块 App 的 Provider 会抛
 * `IllegalArgumentException: Unknown authority`。广播是唯一走得通的回写通道。
 * 代价是模块 App 处于 force-stop 状态时收不到 manifest receiver，需要先打开一次模块 App。
 *
 * 这条链路也验证了「Compose UI 可以在宿主进程里跑」这件事，
 * 后续要替换底部标签栏或做整页 Material 化，基础设施就是这套。
 */
object MqOverlay {

    /**
     * 为宿主 Activity 造一套 Compose 需要的 owner。
     *
     * QQ 的 SplashActivity 既不是 LifecycleOwner 也不是 SavedStateRegistryOwner，
     * 而 Compose 的 WindowRecomposer 强制要求 decorView 上挂着 ViewTreeLifecycleOwner，
     * 否则会抛 `IllegalStateException: ViewTreeLifecycleOwner not found` 直接把 QQ 搞崩。
     * （Material3TIM 处理 TIM 时用的是同一套办法。）
     */
    private class HostOwner(activity: Activity) :
        LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

        private val registry = LifecycleRegistry(this)
        private val store = ViewModelStore()
        private val savedState = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore: ViewModelStore get() = store
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

        init {
            // SavedStateRegistryController 要先 attach/restore，
            // 并且 Lifecycle 必须先经过 CREATED 再到 RESUMED，
            // 否则 SavedStateRegistry 的观察者会抛
            // "You can 'consumeRestoredStateForKey' only after ... 'CREATED' state"。
            runCatching {
                savedState.performAttach()
                savedState.performRestore(null)
            }
            registry.currentState = Lifecycle.State.CREATED
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            runCatching { registry.currentState = Lifecycle.State.DESTROYED }
            runCatching { store.clear() }
        }
    }

    /**
     * 用反射把 owner 挂到 decorView 的 ViewTree 上。
     *
     * 目标类可能是 Kotlin 顶层函数（`androidx.lifecycle.setViewTreeLifecycleOwner`），
     * 也可能是静态方法（`ViewTreeLifecycleOwner.set(View, LifecycleOwner)`），
     * 两种都试一遍。
     */
    private fun setTreeOwner(decor: View, className: String, owner: Any): Boolean {
        val ownerClass = owner.javaClass.interfaces.firstOrNull {
            it.name.startsWith("androidx.lifecycle.LifecycleOwner") ||
                it.name.startsWith("androidx.lifecycle.ViewModelStoreOwner") ||
                it.name.startsWith("androidx.savedstate.SavedStateRegistryOwner")
        } ?: owner.javaClass
        // 静态方法形式
        runCatching {
            val cls = Class.forName(className)
            val m = cls.methods.firstOrNull {
                it.name == "set" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[0].isAssignableFrom(decor.javaClass)
            }
            if (m != null) {
                m.invoke(null, decor, owner)
                return true
            }
        }
        // 顶层函数形式：xxxKt.set(decor, owner)
        runCatching {
            val cls = Class.forName(className + "Kt")
            val m = cls.methods.firstOrNull {
                it.name == "set" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[0].isAssignableFrom(decor.javaClass)
            }
            if (m != null) {
                m.invoke(null, decor, owner)
                return true
            }
        }
        MqLog.w("view tree owner class not found: " + className)
        return false
    }

    /** 每个 Activity 一套 owner，弱引用持有，避免泄漏。 */
    private val owners = java.util.WeakHashMap<Activity, HostOwner>()

    /** 最近一次 resumed 的宿主 Activity，用来在换色后让 QQ 重新取色。 */
    private var lastActivity: java.lang.ref.WeakReference<Activity>? = null

    /** 挂在 decorView 上的 tag，用来去重。 */
    private const val TAG = "qqmoremd.overlay"

    /** 安装 Activity 生命周期 Hook。 */
    fun install() {
        MqHook.hookMethod(
            "mq.overlay.activity.onPostResume",
            Activity::class.java, "onPostResume"
        ) { call ->
            val activity = call.thisObject as? Activity
            call.proceed()
            if (activity != null) {
                lastActivity = java.lang.ref.WeakReference(activity)
                try {
                    sync(activity)
                } catch (t: Throwable) {
                    MqLog.w("overlay sync failed", t)
                }
            }
            null
        }
    }

    /**
     * 换色之后让 QQ 立刻用新色板重新取色。
     *
     * QQ 会把解析好的颜色缓存到静态字段里（会话列表行底色在 `ChatsColorCache`，
     * 顶栏 9-patch 在 SkinEngine 的 Drawable 缓存），所以换完色板必须：
     *
     * 1. 清掉我们自己的颜色缓存；
     * 2. 清掉 QQ 的 `ChatsColorCache` 并让列表重新绑定；
     * 3. 调 `com.tencent.theme.SkinEngine.notifyUIChanged(Context)` 让 QQ 自己刷新界面。
     *
     * 注意：**不要**用 `Activity.recreate()` 来刷新——实测会把 QQ 顶回登录页。
     */
    fun refreshHostUi() {
        MqResHook.invalidate()
        MqChatsListBgHook.invalidate()
        val activity = lastActivity?.get() ?: return
        MqResHook.notifyUiChanged(activity)
    }

    /** 按当前设置挂载 / 卸载覆盖层。 */
    private fun sync(activity: Activity) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val existing = decor.findViewWithTag<View>(TAG)
        val enabled = MqSettingsClient.bool(MqConfig.KEY_OVERLAY_ENABLED, false)
        if (!enabled) {
            if (existing != null) {
                decor.removeView(existing)
                MqLog.i("overlay removed")
            }
            return
        }
        if (existing != null) return

        // 宿主的 Activity 不一定是 LifecycleOwner（QQ 的 SplashActivity 就是），
        // 所以这里不依赖 ViewTreeLifecycleOwner：
        // 用 Default 策略，视图从窗口摘掉时合成随之释放（Activity 销毁时 decorView 会被摘掉）。

        // 先把 Compose 需要的 owner 挂到 decorView 上，否则 WindowRecomposer 会崩。
        val owner = owners.getOrPut(activity) { HostOwner(activity) }
        // 这几个 ViewTree owner 的 set 方法在不同 lifecycle/savedstate 版本里
        // 可能是顶层函数也可能是静态方法，这里统一用反射调用，避开依赖版本差异。
        val attached = setTreeOwner(decor, "androidx.lifecycle.ViewTreeLifecycleOwner", owner)
            && setTreeOwner(decor, "androidx.lifecycle.ViewTreeViewModelStoreOwner", owner)
            && setTreeOwner(decor, "androidx.savedstate.ViewTreeSavedStateRegistryOwner", owner)
        if (!attached) {
            MqLog.w("overlay owner attach failed, skip overlay")
            return
        }

        val compose = try {
            ComposeView(activity)
        } catch (t: Throwable) {
            MqLog.w("overlay compose view failed", t)
            return
        }
        compose.tag = TAG
        compose.setViewCompositionStrategy(ViewCompositionStrategy.Default)
        try {
            compose.setContent { QqMoreMdOverlayPanel() }
        } catch (t: Throwable) {
            MqLog.w("overlay setContent failed", t)
            return
        }

        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END
        )
        // 让开 QQ 底部标签栏
        lp.bottomMargin = dp(96)
        lp.rightMargin = dp(12)
        decor.addView(compose, lp)
        MqLog.i("overlay attached to " + activity.javaClass.name)
    }
}
