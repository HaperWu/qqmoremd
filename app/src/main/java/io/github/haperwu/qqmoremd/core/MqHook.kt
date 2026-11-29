package io.github.haperwu.qqmoremd.core

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

/**
 * libxposed API 102 的 Hook 封装。
 *
 * 约定：
 * - 处理器返回 `null` 且不调用 [HookCall.proceed] 时，原方法被跳过；
 * - 需要保留原行为时调用 [HookCall.proceed]，其结果即原方法返回值；
 * - 处理器抛异常时自动兜底调用原方法，避免把宿主应用搞崩。
 */
class HookCall internal constructor(private val chain: XposedInterface.Chain) {

    var proceeded: Boolean = false
        private set

    /** 被 Hook 的实例（this）。 */
    val thisObject: Any?
        get() = chain.thisObject

    /** 被 Hook 方法的参数列表。 */
    val args: List<Any?>
        get() = chain.args

    fun arg(index: Int): Any? = chain.getArg(index)

    /** 调用原方法。 */
    fun proceed(): Any? {
        proceeded = true
        return chain.proceed()
    }

    /** 用新参数调用原方法。 */
    fun proceedWith(newArgs: Array<Any?>): Any? {
        proceeded = true
        return chain.proceed(newArgs)
    }
}

/**
 * Hook 工具入口。
 *
 * 通过 [attach] 绑定框架接口后即可安装 Hook。
 */
object MqHook {

    @Volatile
    private var module: XposedInterface? = null

    fun attach(m: XposedInterface) {
        module = m
    }

    /**
     * Hook 一个方法，返回是否安装成功。
     *
     * @param id 日志里显示的 Hook 标识
     * @param executable 目标方法
     * @param handler Hook 逻辑，返回值即被 Hook 方法的返回值
     */
    fun hook(id: String, executable: Executable, handler: (HookCall) -> Any?): Boolean {
        val m = module ?: run {
            MqLog.e("hook skipped (no framework): $id")
            return false
        }
        return try {
            try {
                executable.isAccessible = true
            } catch (ignored: Throwable) {
                // 某些实现不允许修改访问标志，忽略
            }
            try {
                m.deoptimize(executable)
            } catch (ignored: Throwable) {
                // 部分实现无需显式 deoptimize，忽略
            }
            m.hook(executable)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val call = HookCall(chain)
                        return try {
                            handler(call)
                        } catch (t: Throwable) {
                            MqLog.e("hook handler failed: $id", t)
                            if (!call.proceeded) {
                                try {
                                    chain.proceed()
                                } catch (ignored: Throwable) {
                                    null
                                }
                            } else {
                                null
                            }
                        }
                    }
                })
            true
        } catch (t: Throwable) {
            MqLog.e("hook install failed: $id", t)
            false
        }
    }

    /** Hook 指定类的指定方法（精确参数类型）。 */
    fun hookMethod(
        id: String,
        clazz: Class<*>,
        name: String,
        vararg types: Class<*>,
        handler: (HookCall) -> Any?
    ): Boolean {
        val method = MqReflect.findMethodExact(clazz, name, *types)
        if (method == null) {
            MqLog.w("hook target missing: $id (${clazz.name}.$name)")
            return false
        }
        val ok = hook(id, method, handler)
        if (ok) MqLog.i("hook ok: $id")
        return ok
    }

    /** Hook 一个已经拿到的 Method（隐藏类 / 反射场景）。 */
    fun hookMethod(
        id: String,
        method: Method,
        handler: (HookCall) -> Any?
    ): Boolean {
        val ok = hook(id, method, handler)
        if (ok) MqLog.i("hook ok: $id")
        return ok
    }

    /** Hook 指定类的所有同名重载方法。 */
    fun hookAllMethods(
        id: String,
        clazz: Class<*>,
        name: String,
        handler: (HookCall) -> Any?
    ): Boolean {
        val methods: List<Method> = try {
            clazz.declaredMethods.filter { it.name == name }
        } catch (t: Throwable) {
            MqLog.w("hook target scan failed: $id", t)
            emptyList()
        }
        var any = false
        for (method in methods) {
            try {
                method.isAccessible = true
            } catch (ignored: Throwable) {
            }
            if (hook("$id#${method.name}", method, handler)) any = true
        }
        if (!any) MqLog.w("hook target missing: $id (${clazz.name}.$name)")
        return any
    }
}
