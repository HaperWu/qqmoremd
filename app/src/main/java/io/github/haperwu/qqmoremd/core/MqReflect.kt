package io.github.haperwu.qqmoremd.core

import java.lang.reflect.Method

/**
 * 反射小工具。
 *
 * QQ 的内部类名/方法名随版本变化，因此所有「按名字找方法」的操作都要
 * 允许失败，并在失败时返回 null 而不是抛异常。
 */
object MqReflect {

    /** 按「精确参数类型」查找方法（不做子类匹配，避免找到重载错的那个）。 */
    fun findMethodExact(clazz: Class<*>, name: String, vararg types: Class<*>): Method? {
        return try {
            clazz.getDeclaredMethod(name, *types)
        } catch (t: Throwable) {
            try {
                clazz.getMethod(name, *types)
            } catch (t2: Throwable) {
                null
            }
        }
    }

    /** 按「参数个数」查找方法（重载较多时取第一个声明的）。 */
    fun findMethodByArgCount(clazz: Class<*>, name: String, argCount: Int): Method? {
        return try {
            clazz.declaredMethods.firstOrNull { m ->
                m.name == name && m.parameterTypes.size == argCount
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** 按名字查找方法（忽略参数类型，命中第一个）。 */
    fun findMethodByName(clazz: Class<*>, name: String): Method? {
        return try {
            clazz.declaredMethods.firstOrNull { it.name == name }
        } catch (t: Throwable) {
            null
        }
    }

    /** 安全地读取静态字段。 */
    fun staticField(clazz: Class<*>, name: String): Any? {
        return try {
            clazz.getDeclaredField(name).apply { isAccessible = true }.get(null)
        } catch (t: Throwable) {
            null
        }
    }

    /** 安全地读取实例字段。 */
    fun instanceField(target: Any, name: String): Any? {
        return try {
            var c: Class<*>? = target.javaClass
            while (c != null) {
                try {
                    return c.getDeclaredField(name).apply { isAccessible = true }.get(target)
                } catch (ignored: Throwable) {
                    c = c.superclass
                }
            }
            null
        } catch (t: Throwable) {
            null
        }
    }

    /** 安全地调用实例方法。 */
    fun callInstance(target: Any, name: String, vararg args: Any?): Any? {
        return try {
            var c: Class<*>? = target.javaClass
            while (c != null) {
                try {
                    val m = c.getDeclaredMethod(name, *args.map { it?.javaClass ?: Any::class.java }.toTypedArray())
                    m.isAccessible = true
                    return m.invoke(target, *args)
                } catch (ignored: Throwable) {
                    c = c.superclass
                }
            }
            null
        } catch (t: Throwable) {
            null
        }
    }
}
