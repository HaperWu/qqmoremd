package io.github.haperwu.qqmoremd.core

import kotlin.math.max
import kotlin.math.min

/**
 * 运行时色调归类器。
 *
 * QQ 9.x 里有大量颜色是**写死在代码里**的（根本不在 aapt2 的资源表里），
 * 例如主界面顶栏底色 `#EFF4FE`、搜索框占位文字 `#A9AAAF`。
 * 预生成的映射表覆盖不到这些，只能在运行时按颜色本身推断语义。
 *
 * 推断只用**明度（HSL L）与饱和度（HSL S）**，不看色相：
 *
 * - **中性色**（低饱和度：灰 / 白 / 黑）→ 映射到 MD3 的 surface / onSurface 系，
 *   让整套界面的灰阶跟色板一致，这是「统一观感」的主要来源。
 * - **彩色**（品牌蓝、消息红点、在线绿、彩色头像）→ 原样保留。
 *   把这些染成同一个颜色反而会破坏 QQ 的品牌辨识度，得不偿失。
 */
object MqTone {

    /**
     * 饱和度阈值：高于这个值认为是彩色，不做替换。
     *
     * 取 0.12 是为了把「几乎看不出色相」的淡色（如 `#EFF4FE`、淡蓝灰）也算作中性色，
     * 它们通常是界面底色；真正带明显色相的品牌色饱和度都在 0.3 以上。
     */
    private const val CHROMA_LIMIT = 0.12

    /**
     * 把一个颜色归到 MD3 角色。
     *
     * @return 角色名；返回 null 表示「不处理」（彩色或全透明）。
     */
    fun roleOf(color: Int, dark: Boolean): String? {
        val alpha = (color ushr 24) and 0xFF
        if (alpha == 0) return null

        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))

        // HSL 亮度
        val lightness = (maxC + minC) / 2.0 / 255.0
        // HSL 饱和度
        val saturation = if (maxC == minC) 0.0 else (maxC - minC).toDouble() / (maxC + minC).toDouble()
        if (saturation > CHROMA_LIMIT) return null

        return if (dark) darkRole(lightness) else lightRole(lightness)
    }

    /** 浅色模式下的明度 → 角色。 */
    private fun lightRole(l: Double): String = when {
        l >= 0.985 -> "surface"                    // 纯白
        l >= 0.950 -> "surface_container_low"      // 极浅底色
        l >= 0.920 -> "surface_container"          // 浅底色
        l >= 0.880 -> "surface_container_high"
        l >= 0.840 -> "surface_variant"            // 分组底色 / 卡片
        l >= 0.700 -> "outline_variant"            // 分割线
        l >= 0.500 -> "outline"                    // 次级描边 / 禁用文字
        l >= 0.280 -> "on_surface_variant"         // 次级文字
        else -> "on_surface"                      // 主文字
    }

    /** 深色模式下的明度 → 角色（明暗关系与浅色模式相反）。 */
    private fun darkRole(l: Double): String = when {
        l <= 0.035 -> "surface_container_lowest"
        l <= 0.075 -> "surface"
        l <= 0.115 -> "surface_container_low"
        l <= 0.155 -> "surface_container"
        l <= 0.200 -> "surface_container_high"
        l <= 0.250 -> "surface_container_highest"
        l <= 0.320 -> "surface_variant"
        l <= 0.420 -> "outline_variant"
        l <= 0.600 -> "outline"
        l <= 0.800 -> "on_surface_variant"
        else -> "on_surface"
    }

    /**
     * 按角色换色，保留原透明度。
     *
     * 半透明色（按下态遮罩、涟漪等）只换 RGB，不动 alpha。
     */
    fun apply(color: Int, role: String, roles: MqPalette.Roles): Int {
        val target = MqPalette.roleColor(roles, role)
        if (target == 0) return color
        val alpha = color and 0xFF000000.toInt()
        return (target and 0x00FFFFFF) or alpha
    }
}
