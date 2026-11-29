package io.github.haperwu.qqmoremd.core

import android.content.res.ColorStateList
import java.lang.reflect.Field

/**
 * [ColorStateList] 的安全改写工具。
 *
 * 背景：`android.content.res.ColorStateList` 的
 * `getColors()` 与 `getStateSets()` 在 AOSP 里是 **@hide**（不在公开 android.jar 里），
 * 只有 `ColorStateList(int[][], int[])` 构造器、`valueOf(int)`、`getColorForState` 等是公开 API。
 *
 * 所以只能反射拿 `mColors` / `mStateSets` 两个私有字段。
 * AOSP 从 API 21 起这两个字段名一直没有变，且都属于 greylist，
 * 在宿主进程里反射访问是可行的；万一 ROM 改字段名，就退化成「不换色」。
 */
internal object MqColorStateList {

    private val colorsField: Field? = findField("mColors")
    private val stateSetsField: Field? = findField("mStateSets")

    private fun findField(name: String): Field? = try {
        ColorStateList::class.java.getDeclaredField(name).apply { isAccessible = true }
    } catch (t: Throwable) {
        null
    }

    /**
     * 按 [mapper] 逐个改写 ColorStateList 里的颜色。
     *
     * @param original 原始列表（不修改原对象）
     * @param mapper   单色映射函数，返回新颜色；返回与原值相同的颜色视为未改动
     * @return 改写后的新列表；没有任何颜色变化时返回 [original] 本身
     */
    fun map(original: ColorStateList, mapper: (Int) -> Int): ColorStateList {
        return try {
            val colors = colorsField?.get(original) as? IntArray ?: return original
            if (colors.isEmpty()) return original

            val mapped = IntArray(colors.size)
            var changed = false
            for (i in colors.indices) {
                val source = colors[i]
                val target = try {
                    mapper(source)
                } catch (t: Throwable) {
                    source
                }
                mapped[i] = target
                if (target != source) changed = true
            }
            if (!changed) return original

            @Suppress("UNCHECKED_CAST")
            val stateSets = stateSetsField?.get(original) as? Array<IntArray>
            return try {
                if (stateSets != null && stateSets.size == mapped.size) {
                    ColorStateList(stateSets, mapped)
                } else {
                    // 非状态型（单一颜色）列表：用 valueOf 重建即可。
                    ColorStateList.valueOf(mapped[0])
                }
            } catch (t: Throwable) {
                original
            }
        } catch (t: Throwable) {
            original
        }
    }

    /**
     * **就地**改写 ColorStateList 里的颜色（不新建对象）。
     *
     * QQ 的 `SkinEngine.loadColorStateList` 返回的是 `SkinnableColorStateList`
     * （ColorStateList 的子类），调用方会按具体类型强转，
     * 所以这里不能换成普通 ColorStateList，只能改原对象的 `mColors`。
     */
    fun mapInPlace(original: ColorStateList, mapper: (Int) -> Int): Boolean {
        return try {
            val field = colorsField ?: return false
            val colors = field.get(original) as? IntArray ?: return false
            if (colors.isEmpty()) return false
            var changed = false
            for (i in colors.indices) {
                val source = colors[i]
                val target = try {
                    mapper(source)
                } catch (t: Throwable) {
                    source
                }
                if (target != source) {
                    colors[i] = target
                    changed = true
                }
            }
            if (changed) MqCensus.record("csl.inplace", colors.firstOrNull() ?: 0)
            changed
        } catch (t: Throwable) {
            false
        }
    }
}
