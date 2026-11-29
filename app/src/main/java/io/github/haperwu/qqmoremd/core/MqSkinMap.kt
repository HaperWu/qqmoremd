package io.github.haperwu.qqmoremd.core

import org.json.JSONObject

/**
 * QQ 换肤映射表。
 *
 * 映射表由 `tools/build_skin_map.py` 从 QQ 的 aapt2 资源 dump 生成，
 * 打���成 `assets/qq_skin_map.json` 随模块一起分发。
 *
 * 表里同时给两种索引：
 *
 * - **id_roles**：`资源 ID → 语义角色`。QQ 每次升级都会重新混淆资源 ID
 *   （9.3.85 的主界面颜色已经被打乱成 `color/0`、`color/1`……），
 *   所以 ID 索引只在「完全对应的 QQ 版本」上可靠。
 * - **value_roles**：`颜色原值 → 语义角色`。这个索引与资源 ID 无关，
 *   即使 QQ 换了版本，只要配色没大改就仍然可用，作为兜底。
 *
 * 命中策略（见 [MqSkin.resolve]）：先查 ID，ID 命中但颜色对不上时放弃
 * （多半是模块自身资源 ID 与 QQ 撞号），再退回按颜色原值查。
 */
class MqSkinMap private constructor(
    val qqVersion: String,
    val qqVersionCode: Int,
    /** 资源 ID → 角色名。 */
    val idRoles: Map<Int, String>,
    /** 资源 ID → 该 ID 已知的颜色原值集合（浅色/深色等变体）。 */
    val idValues: Map<Int, Set<Int>>,
    /** 资源 ID → 资源名（例如 "color/8"），用于排查。 */
    val idNames: Map<Int, String>,
    /** 颜色原值（Int） → 角色名。 */
    val valueRoles: Map<Int, String>
) {

    val isEmpty: Boolean get() = idRoles.isEmpty() && valueRoles.isEmpty()

    /** 资源 ID 是否已知。 */
    fun hasId(id: Int): Boolean = idRoles.containsKey(id)

    /**
     * 判断解析出的颜色是否与表里记录的一致。
     *
     * 用来排除「资源 ID 撞号」：模块自身的颜色资源在运行时也可能占用同一个 ID，
     * 但它的颜色值和 QQ 的不一样。
     */
    fun valueMatches(id: Int, color: Int): Boolean {
        val known = idValues[id] ?: return true
        if (known.isEmpty()) return true
        return color in known
    }

    /** 按角色名查颜色原值。 */
    fun roleOfValue(color: Int): String? = valueRoles[color]

    companion object {

        /** 映射表文件名。 */
        const val FILE_NAME = "qq_skin_map.json"

        @Volatile
        private var cached: MqSkinMap? = null

        /** 读取（并缓存）映射表。 */
        fun load(force: Boolean = false): MqSkinMap? {
            cached?.let { if (!force) return it }
            val text = MqAssets.readText(FILE_NAME)
            if (text.isNullOrBlank()) {
                MqLog.w("skin map not found in module assets")
                return null
            }
            val parsed = try {
                parse(text)
            } catch (t: Throwable) {
                MqLog.e("skin map parse failed", t)
                null
            }
            if (parsed != null) {
                cached = parsed
                MqLog.i(
                    "skin map loaded: qq=" + parsed.qqVersion + " ids=" + parsed.idRoles.size +
                        " values=" + parsed.valueRoles.size
                )
            }
            return parsed
        }

        /** 解析 JSON。 */
        fun parse(text: String): MqSkinMap {
            val root = JSONObject(text)

            val idRoles = HashMap<Int, String>()
            val idValues = HashMap<Int, MutableSet<Int>>()
            val idNames = HashMap<Int, String>()

            root.optJSONObject("id_roles")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = parseId(key) ?: continue
                    val entry = obj.opt(key) ?: continue
                    val role = if (entry is JSONObject) entry.optString("role") else entry.toString()
                    if (role.isNullOrEmpty() || role == "unknown") continue
                    idRoles[id] = role
                    val values = HashSet<Int>()
                    if (entry is JSONObject) {
                        parseColor(entry.opt("value"))?.let { values.add(it) }
                        parseColor(entry.opt("day_value"))?.let { values.add(it) }
                        parseColor(entry.opt("night_value"))?.let { values.add(it) }
                        // 生成器把深色变体放在 "night" 字段里（见 tools/build_skin_map.py）。
                        parseColor(entry.opt("night"))?.let { values.add(it) }
                        entry.optJSONArray("values")?.let { arr ->
                            for (i in 0 until arr.length()) parseColor(arr.opt(i))?.let { values.add(it) }
                        }
                        val name = entry.optString("name")
                        if (name.isNotEmpty()) idNames[id] = name
                    }
                    if (values.isNotEmpty()) idValues[id] = values
                }
            }

            val valueRoles = HashMap<Int, String>()
            root.optJSONObject("value_roles")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val color = parseColor(key) ?: parseColor(obj.opt(key)) ?: continue
                    val entry = obj.opt(key)
                    val role = when {
                        entry is JSONObject -> entry.optString("role")
                        entry is String -> entry
                        else -> ""
                    }
                    if (role.isEmpty() || role == "unknown") continue
                    valueRoles[color] = role
                }
            }

            return MqSkinMap(
                qqVersion = root.optString("qq_version", ""),
                qqVersionCode = root.optInt("qq_version_code", 0),
                idRoles = idRoles,
                idValues = idValues,
                idNames = idNames,
                valueRoles = valueRoles
            )
        }

        /** 解析资源 ID（支持 "0x7f060008" 与十进制）。 */
        private fun parseId(text: String): Int? {
            val t = text.trim()
            if (t.isEmpty()) return null
            return try {
                if (t.startsWith("0x", ignoreCase = true)) {
                    t.substring(2).toLong(16).toInt()
                } else {
                    t.toLong().toInt()
                }
            } catch (t2: Throwable) {
                null
            }
        }

        /**
         * 解析颜色：支持 "#aarrggbb" / "#rrggbb" / 十进制 / 十六进制数字。
         *
         * 返回值统一是带 alpha 的 Int（0xAARRGGBB）。
         */
        private fun parseColor(value: Any?): Int? {
            if (value == null || value == JSONObject.NULL) return null
            return when (value) {
                is Int -> value
                is Long -> value.toInt()
                is Number -> value.toInt()
                else -> {
                    val text = value.toString().trim()
                    if (text.isEmpty()) {
                        null
                    } else if (text.startsWith("#")) {
                        val hex = text.substring(1)
                        when (hex.length) {
                            6 -> (0xFF000000L or hex.toLong(16)).toInt()
                            8 -> hex.toLong(16).toInt()
                            else -> null
                        }
                    } else {
                        text.toLongOrNull()?.toInt()
                    }
                }
            }
        }
    }
}
