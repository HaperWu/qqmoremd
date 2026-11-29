package io.github.haperwu.qqmoremd

import io.github.haperwu.qqmoremd.core.MqCensus
import io.github.haperwu.qqmoremd.core.MqChatsListBgHook
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.core.MqHook
import io.github.haperwu.qqmoremd.core.MqLog
import io.github.haperwu.qqmoremd.core.MqOverlay
import io.github.haperwu.qqmoremd.core.MqQuiHook
import io.github.haperwu.qqmoremd.core.MqResHook
import io.github.haperwu.qqmoremd.core.MqSettingsClient
import io.github.haperwu.qqmoremd.core.MqSkin
import io.github.haperwu.qqmoremd.core.MqSkinHook
import io.github.haperwu.qqmoremd.core.MqSystemBarHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

/**
 * qqmoremd 模块入口。
 *
 * 工作流程：
 *
 * 1. [onModuleLoaded]：绑定日志、记录框架信息。
 * 2. [onPackageLoaded]：包刚加载、QQ 的 `Application.onCreate` 还没跑的时候
 *    就把 Hook 装上。这一步非常关键：QQ 会把很多颜色缓存进静态字段，
 *    装晚了那些颜色就永远换不掉。
 * 3. [onPackageReady]：包完全就绪后再兜底装一次（此时能拿到 QQ 的 ClassLoader），
 *    并启动跨进程配置读取器。
 *
 * API 102 没有 `@BeforeInvocation` / `@AfterInvocation`，
 * 所有回调都在 [io.github.libxposed.api.XposedInterface.Chain] 上完成。
 */
class QqMoreMdModule : XposedModule() {

    /** 当前进程名，用于筛掉 QQ 的子进程。 */
    @Volatile
    private var processName: String = ""

    /** 是否已经在本进程装过 Hook。 */
    @Volatile
    private var hooksInstalled = false

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        MqLog.attach(this)
        MqHook.attach(this)
        processName = param.processName
        MqLog.i(
            "qqmoremd loaded: framework=" + getFrameworkName() + " " + getFrameworkVersion() +
                " api=" + getApiVersion() +
                " process=" + processName +
                " systemServer=" + param.isSystemServer
        )
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        if (param.packageName != MqConfig.TARGET_QQ) return
        // 只在 QQ 主进程里干活，子进程（:tools / :msdk / :sandbox 等）不装 Hook。
        if (processName.isNotEmpty() && processName != MqConfig.TARGET_QQ) {
            MqLog.v("skip sub process: " + processName)
            return
        }
        // 尽早安装：QQ 的 Application.onCreate 里会把颜色缓存进静态字段。
        installHooks("onPackageLoaded")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != MqConfig.TARGET_QQ) return
        if (processName.isNotEmpty() && processName != MqConfig.TARGET_QQ) {
            MqLog.v("skip sub process: " + processName)
            return
        }
        installHooks("onPackageReady")

        // 2) QUI token 覆盖：QQ 自绘层（顶栏 / 底栏 / 聊天气泡）的颜色来自
        //    assets/qui_token_config.json，不走 Android 资源，只能在 token 表这一层改。
        //    这里必须等 PackageReadyParam 才能拿到 QQ 的 ClassLoader。
        try {
            MqQuiHook.install(param.classLoader)
        } catch (t: Throwable) {
            MqLog.e("qui hook install failed", t)
        }

        // 2.1) QQ 自有资源树（r/）：顶栏 9-patch 与列表白底由 SkinEngine 解析，
        //      绕过了 android.content.res.Resources，只能在 SkinEngine 这一层接管。
        try {
            MqResHook.install(param.classLoader)
        } catch (t: Throwable) {
            MqLog.e("res hook install failed", t)
        }

        // 2.2) 消息页「会话列表行」白底：QUI token `fill_light_primary`
        //      （0x7f0612f8）经 ChatsColorCache.m(Context,int) 出口，
        //      在这里按 token → MD3 角色换成当前色板的颜色。
        try {
            MqChatsListBgHook.install(param.classLoader)
        } catch (t: Throwable) {
            MqLog.e("chats list bg hook install failed", t)
        }

        // 配置通道：跨进程读取模块 App 的设置
        try {
            MqSettingsClient.start()
        } catch (t: Throwable) {
            MqLog.e("settings client start failed", t)
        }
    }

    /** 安装全部 Hook（幂等）。 */
    private fun installHooks(stage: String) {
        if (hooksInstalled) return
        hooksInstalled = true
        MqLog.i("QQ package $stage, installing hooks")

        try {
            // 1) 换肤映射表 + 色板
            MqSkin.init()

            // 2) 资源级 + 绘制级换肤
            MqSkinHook.install()

            // 3) 系统栏外观
            MqSystemBarHook.install()

            // 3.5) Phase 2：Compose 覆盖层（默认关闭，由 mq_overlay_enabled 控制）
            MqOverlay.install()

            // 4) 设置变化时重建色板（颜色是即时生效的，布局相关的改动需要重启 QQ）
            MqSettingsClient.addChangeListener {
                try {
                    // 色板真的变了才让宿主重建界面，避免重复 recreate
                    if (MqSkin.refresh()) {
                        MqOverlay.refreshHostUi()
                    }
                } catch (t: Throwable) {
                    MqLog.w("palette refresh on change failed", t)
                }
            }

            MqLog.i("qqmoremd hooks installed")

            // 5) 颜色普查（诊断）：统计各取色点实际流过的颜色
            MqCensus.start()
        } catch (t: Throwable) {
            MqLog.e("qqmoremd hook setup failed", t)
        }
    }
}
