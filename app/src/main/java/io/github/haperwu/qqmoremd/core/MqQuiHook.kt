package io.github.haperwu.qqmoremd.core

import org.json.JSONObject

/**
 * QQ QUI（QQ UI）token 覆盖 Hook。
 *
 * QQ 9.x 的「自绘层」——顶栏、底部标签栏、聊天气泡底色等——颜色并不来自
 * Android 资源，而是来自 QQ 自带的 token 表 `assets/qui_token_config.json`。
 * 这张表由 `com.tencent.mobileqq.vas.theme.api.QUIUtil` 负责，真实签名（QQ 9.3.85，classes3.dex）：
 *
 * - `public static Map getCurrentTokenMap()` —— 返回「默认主题表 + 当前主题 tint 表」
 *   合并后的 token 表；实现是 `filterQUIPrefix(getDefaultThemeTokenMap())`，
 *   再 `overrideTokenMap(base, tint)` 把主题色盖回 base，最后返回 base。
 * - `private static void overrideTokenMap(Map base, Map override)` —— 把 override 里
 *   **已存在于 base** 的 key 覆盖回 base（原地合并）。
 * - `public static Map filterQUIPrefix(Map)` —— 裁掉 key 里的 `qui_common_` /
 *   `qui_button_` 前缀，所以运行期拿到的 key 是短名：
 *   `brand_standard` / `bg_nav_primary` / `button_text_primary_default`。
 * - value 一律是字符串（`#RRGGBB` 或 `#AARRGGBB`），状态选择器是逗号分隔的多值字符串。
 *
 * 本 Hook 在 `getCurrentTokenMap()` 返回后，把命中映射表的 token 颜色换成当前色板
 * 里对应角色的颜色，从而让这些区域跟随换肤。
 *
 * 硬约束：
 * - 只改 value，**不新增 / 不删除 key**——QQ 按 key 取值，多余 key 可能引发异常；
 * - 保留原 value 的 alpha：`#RRGGBB` 仍输出 6 位，`#AARRGGBB` 仍输出 8 位；
 * - 状态选择器（`#AARRGGBB,#AARRGGBB,...`）原样跳过；
 * - 任何异常都吞掉、返回原 map，绝不让 QQ 崩溃。
 */
object MqQuiHook {

    /** QQ 里负责 token 表的类。 */
    private const val QUI_UTIL = "com.tencent.mobileqq.vas.theme.api.QUIUtil"

    /** token -> role 映射表（由 `tools/build_token_roles.py` 从 qq_skin_map.json 生成）。 */
    private const val TOKEN_ROLES_ASSET = "qq_token_roles.json"

    /** 已安装标记，避免重复 hook。 */
    @Volatile
    private var installed = false

    /** 归一化后的短 token 名 -> role。 */
    @Volatile
    private var roleTable: Map<String, String> = emptyMap()

    /** 重入标记：`getCurrentTokenMap()` 内部会调用 `overrideTokenMap()`，避免重复改一遍。 */
    private val patching = ThreadLocal.withInitial { false }

    /** 上次打印的统计，用于只在结果变化时打日志。 */
    private var lastPatched = -1

    /** 已经打印过的 (patched/total) 组合，避免刷屏。 */
    private val loggedSigs = HashSet<String>()
    private var lastTotal = -1
    private var logCount = 0

    /**
     * 诊断开关：系统属性 `qqmoremd.flag.no_qui=1` 时整张 token 表不做覆盖。
     *
     * 用法：`adb shell su -c "setprop qqmoremd.flag.no_qui 1"`，再重启 QQ 即可做 A/B 对比。
     */
    @Volatile
    private var disabledByFlag = false

    /** 哨兵模式开关：把所有命中映射的 token 统一改成洋红。 */
    @Volatile
    private var sentinelOn = false

    /** 哨兵色：#FF00FF。 */
    private const val SENTINEL = 0xFFFF00FF.toInt()

    /** 上次读系统属性的时间（2 秒内不重复读，避免频繁起进程）。 */
    private var flagCheckedAt = 0L

    /** role -> 颜色缓存（一次换算里同一个 role 只查一次色板）。 */
    private val roleColors = HashMap<String, Int>(32)

    /** 颜色 -> 字符串缓存，避免每次都跑一遍 String.format。 */
    private val colorText8 = HashMap<Int, String>(64)
    private val colorText6 = HashMap<Int, String>(64)

    /**
     * 安装 QUI token 覆盖 Hook。
     *
     * 幂等：重复调用不会重复 hook。
     *
     * @param classLoader QQ 进程的 ClassLoader（用来加载 QUIUtil）。
     */
    @Synchronized
    fun install(classLoader: ClassLoader) {
        if (installed) return
        installed = true
        try {
            val clazz = classLoader.loadClass(QUI_UTIL)
            loadRoleTable()

            val mapHook = hookTokenMap(clazz)
            val overrideHook = hookOverrideTokenMap(clazz)
            val defaultHook = hookDefaultThemeTokenMap(clazz)
            val filterHook = hookFilterQUIPrefix(clazz)
            MqLog.i("qui hook installed: entries=" + roleTable.size +
                    " tokenMap=" + mapHook + " override=" + overrideHook +
                    " default=" + defaultHook + " filter=" + filterHook)
            logPalette()
            MqLog.i("qui flag no_qui=" + readPropFlag("no_qui") + " raw=" + rawProp("no_qui"))
        } catch (t: Throwable) {
            MqLog.e("qui hook install failed", t)
        }
    }

    // ------------------------------------------------------------------ Hook

    /** Hook `public static Map getCurrentTokenMap()`：在返回后改写 token 颜色。 */
    private fun hookTokenMap(clazz: Class<*>): Boolean =
        MqHook.hookMethod("mq.qui.getCurrentTokenMap", clazz, "getCurrentTokenMap") { call ->
            patching.set(true)
            try {
                val result = call.proceed()
                if (result is Map<*, *>) patchMap(result)
                result
            } finally {
                patching.set(false)
            }
        }

    /** Hook `private static void overrideTokenMap(Map, Map)`：单独被调用时也要覆盖。 */
    private fun hookOverrideTokenMap(clazz: Class<*>): Boolean =
        MqHook.hookMethod(
            "mq.qui.overrideTokenMap", clazz, "overrideTokenMap",
            Map::class.java, Map::class.java
        ) { call ->
            call.proceed()
            if (patching.get() != true) {
                (call.arg(0) as? Map<*, *>)?.let { patchMap(it) }
            }
            null
        }

    /**
     * Hook `public static Map getDefaultThemeTokenMap()`。
     *
     * 这张表是 QUIUtil 内部缓存的静态 Map，key 仍是完整的 `qui_common_*`。
     * 直接改它的 value，后续所有 `getCurrentTokenMap()` 的结果都会带上我们的颜色。
     */
    private fun hookDefaultThemeTokenMap(clazz: Class<*>): Boolean =
        MqHook.hookMethod("mq.qui.getDefaultThemeTokenMap", clazz, "getDefaultThemeTokenMap") { call ->
            val result = call.proceed()
            if (result is Map<*, *>) patchMap(result)
            result
        }

    /** Hook `public static Map filterQUIPrefix(Map)`：这里是运行期短名产生的地方。 */
    private fun hookFilterQUIPrefix(clazz: Class<*>): Boolean =
        MqHook.hookMethod(
            "mq.qui.filterQUIPrefix", clazz, "filterQUIPrefix", Map::class.java
        ) { call ->
            val result = call.proceed()
            if (result is Map<*, *>) patchMap(result)
            result
        }

    // ------------------------------------------------------------------ 映射表

    /**
     * 读取 `assets/qq_token_roles.json`，并把 key 归一化成 QQ 运行期使用的短名。
     *
     * 归一化规则与 QQ 的 `QUIUtil.filterQUIPrefix` 完全一致：
     * 含 `qui_common_` 就去掉全部 `qui_common_`；否则含 `qui_button_` 就去掉全部 `qui_`；
     * 最后去掉 `.xml`。
     */
    private fun loadRoleTable() {
        val text = try {
            MqAssets.readText(TOKEN_ROLES_ASSET)
        } catch (t: Throwable) {
            MqLog.e("qui token roles read failed", t)
            null
        }
        if (text.isNullOrBlank()) {
            MqLog.w("qui token roles asset missing: " + TOKEN_ROLES_ASSET)
            return
        }
        val table = try {
            val obj = JSONObject(text)
            val map = HashMap<String, String>(obj.length() * 2)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val role = obj.optString(key, "")
                if (role.isEmpty()) continue
                map[normalize(key)] = role
            }
            map
        } catch (t: Throwable) {
            MqLog.e("qui token roles parse failed", t)
            emptyMap()
        }
        roleTable = table
        MqLog.i("qui token roles loaded: " + table.size + " entries")
    }

    /**
     * 前缀归一化，必须与 QQ 的 `filterQUIPrefix` 保持一致。
     *
     * `qui_common_brand_standard` -> `brand_standard`
     * `qui_button_text_primary_default` -> `button_text_primary_default`
     * `qui_common_bubble_host_top.xml` -> `bubble_host_top`
     */
    private fun normalize(name: String): String {
        var out = name
        if (out.contains("qui_common_")) {
            out = out.replace("qui_common_", "")
        } else if (out.contains("qui_button_")) {
            out = out.replace("qui_", "")
        }
        return out.replace(".xml", "")
    }

    // ------------------------------------------------------------------ 改写

    /**
     * 把 token 表里的颜色替换成当前色板里对应角色的颜色。
     *
     * 只改 value，不动 key 集合；任何一步出错都直接放弃本次改写。
     */
    private fun patchMap(map: Map<*, *>) {
        try {
            if (!MqSkin.enabled()) return
            if (quiDisabled()) return
            val table = roleTable
            if (table.isEmpty()) return

            patchCalls++
            if (patchCalls == 1) {
                MqLog.i("qui token map first hit: keys=" + map.size + " sample=" + sampleKeys(map))
                MqLog.i("qui token map stack: " + stackTrace())
            }

            val colors = HashMap<String, Int>(32)
            var total = 0

            // 先收集要改的项，再统一写回，避免边遍历边修改导致 ConcurrentModificationException。
            val updates = LinkedHashMap<String, Any>()
            for ((rawKey, oldValue) in map) {
                total++
                val key = rawKey as? String ?: continue
                val short = normalize(key)
                val role = table[short] ?: fallbackRole(short) ?: continue
                val color = if (sentinelMode()) {
                    SENTINEL
                } else {
                    colors.getOrPut(role) { MqSkin.previewColor(role) }
                }
                if (color == 0) continue
                val newValue = when (oldValue) {
                    is String -> recolor(oldValue, color)
                    is Int -> (color and 0x00FFFFFF) or (oldValue and 0xFF000000.toInt())
                    else -> null
                }
                if (newValue == null || newValue == oldValue) continue
                updates[key] = newValue
            }
            val patched = writeBack(map, updates)

            if (patched != lastPatched || total != lastTotal) {
                lastPatched = patched
                lastTotal = total
                logCount++
                // 同一个 (patched,total) 只打一次，避免 getCurrentTokenMap 高频调用刷屏
                val sig = "$patched/$total"
                if (loggedSigs.add(sig)) {
                    MqLog.i("qui token map patched: $sig keys")
                }
            }
            if (logCount == 1) MqLog.i("qui token map sample: " + sample(table))
            if (patchCalls == 1) MqLog.i("qui token map values: " + dumpImportant(map))
        } catch (t: Throwable) {
            MqLog.e("qui token map patch failed", t)
        }
    }

    /** 打印几个关键 token 的最终值，用来确认覆盖真的生效了。 */
    private fun dumpImportant(map: Map<*, *>): String {
        val interesting = arrayOf(
            "brand_standard", "text_primary", "text_secondary", "icon_primary",
            "bg_nav_primary", "bg_bottom_standard", "bubble_host_top", "bubble_guest",
            "icon_tabbar_primary", "text_nav_secondary"
        )
        val sb = StringBuilder()
        for ((k, v) in map) {
            val key = k as? String ?: continue
            val short = normalize(key)
            if (!interesting.contains(short)) continue
            sb.append(short).append('=').append(v).append(' ')
        }
        return sb.toString()
    }

    /**
     * 写回改写后的值。
     *
     * 优先用迭代器的 `setValue`（省一次哈希）；遇到不可变 Map 再退回 `put`。
     */
    private fun writeBack(map: Map<*, *>, updates: Map<String, Any>): Int {
        if (updates.isEmpty()) return 0
        return try {
            @Suppress("UNCHECKED_CAST")
            val mutable = map as MutableMap<String, Any>
            var n = 0
            for ((k, v) in updates) {
                if (mutable[k] == v) continue
                mutable[k] = v
                n++
            }
            n
        } catch (ignored: Throwable) {
            0
        }
    }

    /**
     * 把 `#RRGGBB` / `#AARRGGBB` 形式的颜色串换成新颜色，并保留原来的 alpha。
     *
     * - 状态选择器（逗号分隔多值，如 `#73000000,#45000000,#E6000000`）**逐个替换**
     *   再拼回去，状态个数与每段格式都保持不变；任一段解析不了就整条放弃；
     * - `#RRGGBB` 保持 6 位输出（原本就没有 alpha 段）；
     * - `#AARRGGBB` 保持 8 位输出，alpha 取原值。
     */
    private fun recolor(value: String, newColor: Int): String? {
        if (value.isEmpty() || value[0] != '#') return null
        if (value.contains(',')) {
            val parts = value.split(',')
            val sb = StringBuilder(value.length + 8)
            for (i in parts.indices) {
                if (i > 0) sb.append(',')
                val one = recolorSingle(parts[i], newColor) ?: return null
                sb.append(one)
            }
            return sb.toString()
        }
        return recolorSingle(value, newColor)
    }

    /** 单个 `#RRGGBB` / `#AARRGGBB`。 */
    private fun recolorSingle(value: String, newColor: Int): String? {
        if (value.length != 7 && value.length != 9) return null
        if (value[0] != '#') return null
        val parsed = try {
            value.substring(1).toLong(16)
        } catch (t: Throwable) {
            return null
        }
        val rgb = newColor and 0x00FFFFFF
        return if (value.length == 9) {
            val oldAlpha = ((parsed shr 24) and 0xFF).toInt()
            format8(rgb or (oldAlpha shl 24))
        } else {
            format6(rgb)
        }
    }

    /** `#AARRGGBB`。 */
    private fun format8(color: Int): String =
        colorText8.getOrPut(color) {
            val sb = StringBuilder(9)
            sb.append('#')
            for (shift in 28 downTo 0 step 4) sb.append(HEX[(color shr shift) and 0xF])
            sb.toString()
        }

    /** `#RRGGBB`。 */
    private fun format6(rgb: Int): String =
        colorText6.getOrPut(rgb) {
            val sb = StringBuilder(7)
            sb.append('#')
            for (shift in 20 downTo 0 step 4) sb.append(HEX[(rgb shr shift) and 0xF])
            sb.toString()
        }

    private const val HEX = "0123456789ABCDEF"

    /** patchMap 被调用的次数（诊断用）。 */
    @Volatile
    private var patchCalls = 0

    /** 打印前几个 key，确认运行期 key 形态。 */
    private fun sampleKeys(map: Map<*, *>): String {
        val sb = StringBuilder()
        var n = 0
        for (k in map.keys) {
            if (n >= 6) break
            if (n > 0) sb.append(", ")
            sb.append(k)
            n++
        }
        return sb.toString()
    }

    /** 打印映射表里用到的每个 role 对应的当前色板颜色（诊断用）。 */
    private fun logPalette() {
        try {
            val roles = LinkedHashSet<String>()
            for (r in roleTable.values) roles.add(r)
            val sb = StringBuilder()
            for (r in roles) {
                val c = MqSkin.previewColor(r)
                if (c == 0) {
                    sb.append(r).append("=none ")
                } else {
                    sb.append(r).append('=').append(String.format("#%08X", c)).append(' ')
                }
            }
            MqLog.i("qui palette: " + sb.toString())
        } catch (t: Throwable) {
            MqLog.w("qui palette dump failed: " + t)
        }
    }

    /** 读取诊断开关（2 秒节流，避免频繁起 getprop 进程）。 */
    private fun quiDisabled(): Boolean {
        refreshFlags()
        return disabledByFlag
    }

    /**
     * 哨兵模式：把所有命中映射的 token 统一改成洋红（#FF00FF）。
     *
     * 用法：`setprop qqmoremd.flag.qui_sentinel 1` → 屏幕上凡是「由 token 表驱动」的区域
     * 都会变成洋红；没有任何区域变洋红，就说明那些区域根本不读 token 表。
     */
    private fun sentinelMode(): Boolean {
        refreshFlags()
        return sentinelOn
    }

    /** 刷新诊断开关。 */
    private fun refreshFlags() {
        val now = System.currentTimeMillis()
        if (now - flagCheckedAt <= 2000) return
        flagCheckedAt = now
        disabledByFlag = readPropFlag("no_qui")
        sentinelOn = readPropFlag("qui_sentinel")
    }

    /** 读 `getprop qqmoremd.flag.<name>`，值为 "1" 时返回 true。 */
    private fun readPropFlag(name: String): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("getprop", "qqmoremd.flag.$name"))
        val out = p.inputStream.bufferedReader().readText().trim()
        out == "1"
    } catch (t: Throwable) {
        false
    }

    /** 读原始属性值（诊断用）。 */
    private fun rawProp(name: String): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("getprop", "qqmoremd.flag.$name"))
        p.inputStream.bufferedReader().readText().trim()
    } catch (t: Throwable) {
        "exec-failed:" + t.javaClass.simpleName
    }

    /** 当前调用栈（诊断用）。 */
    private fun stackTrace(): String {
        val t = Throwable("qui stack")
        return t.stackTrace.take(14).joinToString(" <- ") { it.toString() }
    }

    /** 调试用：打印几个关键 token 的映射结果。 */
    private fun sample(table: Map<String, String>): String {
        val keys = arrayOf(
            "brand_standard", "bg_nav_primary", "bg_bottom_standard",
            "text_nav_primary", "icon_tabbar_primary", "bubble_host_top"
        )
        val sb = StringBuilder()
        for (key in keys) {
            val role = table[key] ?: continue
            sb.append(key).append('=').append(role).append(' ')
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ 命名约定回退

    /**
     * 内置命名约定推断（兜底）。
     *
     * `app/src/main/assets/qq_token_roles.json` 是主表（由 `tools/build_token_roles.py`
     * 从 `qq_skin_map.json` + 人工校准规则生成）；这张约定表只在主表缺失时兜底，
     * 语义与主表保持一致。
     *
     * 约定按 QQ 运行期的短名（已裁掉 `qui_common_` / `qui_button_` 前缀）匹配。
     */
    private fun fallbackRole(name: String): String? = when {
        // ---- 品牌色 ----
        name == "brand_standard" || name == "brand_light" -> "primary"
        name == "on_brand_primary" -> "on_primary"

        // ---- 文字 ----
        name.startsWith("text_primary_light") -> "on_surface_variant"
        name.startsWith("text_primary") -> "on_surface"
        name.startsWith("text_secondary") -> "text_secondary"
        name.startsWith("text_tertiary") -> "text_disabled"
        name.startsWith("text_allwhite") -> "on_primary"
        name.startsWith("text_nav_primary") -> "on_surface"
        name.startsWith("text_nav_secondary") -> "on_surface_variant"
        name == "text_tabbar_primary" -> "on_surface"
        name.startsWith("text_link_qzone") -> "tertiary"
        name.startsWith("text_link") -> "primary"

        // ---- 图标 ----
        name == "icon_primary_light" -> "on_surface_variant"
        name == "icon_primary" -> "on_surface"
        name == "icon_secondary" -> "on_surface_variant"
        name == "icon_tertiary" -> "outline_variant"
        name.startsWith("icon_nav_primary") -> "on_surface"
        name == "icon_nav_secondary" -> "on_surface_variant"
        name == "icon_tabbar_primary" -> "on_surface"
        name == "icon_allwhite_primary" -> "on_primary"
        name == "icon_white" -> "on_primary"
        name == "icon_aio_toolbar_normal" -> "on_surface"
        name == "icon_aio_toolbar_active" -> "primary"
        name == "icon_aio_nav_active" -> "primary"

        // ---- 背景 ----
        name == "bg_nav_primary" -> "surface"
        name == "bg_nav_secondary" -> "surface"
        name == "bg_nav_bottom" -> "surface_container"
        name == "bg_nav_bottom_aio" -> "surface_container"
        name == "bg_nav_aio" -> "surface_container"
        name == "bg_bottom_light" -> "surface"
        name == "bg_bottom_standard" -> "surface_container"
        name == "bg_bottom_brand" -> "surface"
        name == "bg_bottom_dark" -> "surface_container_lowest"
        name.startsWith("bg_middle") -> "surface"
        name == "bg_top_light_pressed" -> "surface_variant"
        name.startsWith("bg_top_light") -> "surface"
        name == "bg_top_dark" -> "surface_container_high"
        name.startsWith("bg_aio_") -> "surface_container"
        name.startsWith("bg_toast_") -> "inverse_surface"
        // bg_mask_safearea_* 是纯 alpha 遮罩，保持原样

        // ---- 填充 / 遮罩 ----
        name.startsWith("fill_light_primary") -> "surface"
        name.startsWith("fill_light_secondary") -> "surface"
        name == "fill_light_tertiary" -> "surface_variant"
        name.startsWith("fill_standard_") -> "surface_variant"
        name.startsWith("fill_allwhite_") -> "on_primary"
        name.startsWith("fill_allblack_") -> "on_surface"
        name.startsWith("overlay_") -> "on_surface"

        // ---- 描边 ----
        name.startsWith("border_allwhite_") -> "on_primary"
        name == "border_superlight" -> "surface"
        name.startsWith("border_") -> "outline_variant"

        // ---- 气泡 ----
        name.startsWith("bubble_host_text") -> "chat_bubble_self_text"
        name.startsWith("bubble_host") -> "chat_bubble_self"
        name.startsWith("bubble_guest_text_primary") -> "chat_bubble_other_text"
        name.startsWith("bubble_guest_text_secondary") -> "text_secondary"
        name.startsWith("bubble_guest") -> "chat_bubble_other"

        // ---- 进度条 ----
        name.startsWith("progressbar_") -> "primary"

        // ---- 反馈 ----
        name == "feedback_normal" -> "primary"
        name.startsWith("feedback_success") -> "tertiary"
        name.startsWith("feedback_warning") -> "tertiary"
        name.startsWith("feedback_error") -> "error"

        // ---- 按钮 ----
        name.startsWith("button_text_primary_outline") -> "primary"
        name.startsWith("button_text_primary") -> "on_primary"
        name.startsWith("button_text_secondary") -> "on_surface"
        name.startsWith("button_text_error") -> "error"
        name.startsWith("button_text_ghost") -> "on_surface"
        name.startsWith("button_bg_primary") -> "primary"
        name.startsWith("button_bg_secondary") -> "surface"
        name.startsWith("button_bg_error") -> "surface"
        name.startsWith("button_bg_ghost") -> "surface"
        name.startsWith("button_border_primary_outline") -> "primary"
        name.startsWith("button_border_primary") -> "primary"
        name.startsWith("button_border_secondary") -> "outline_variant"
        name.startsWith("button_border_error") -> "error"
        name.startsWith("button_border_ghost") -> "outline_variant"

        else -> null
    }

    /**
     * token 名 -> 语义角色。
     *
     * 供 [MqResHook] 使用：QQ 自有资源树里的颜色资源名（如 `qui_common_bg_top_light`）
     * 与运行期 token 短名（`bg_top_light`）是同一套命名，
     * 统一走这张表换算成 MD3 角色。
     */
    fun roleForToken(name: String): String? {
        if (name.isEmpty()) return null
        val short = normalize(name)
        roleTable[short]?.let { return it }
        return fallbackRole(short)
    }
}
