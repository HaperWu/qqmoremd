package io.github.haperwu.qqmoremd.core

import android.content.Context
import android.os.Build
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import kotlin.math.roundToInt

/**
 * Material 3 调色板引擎。
 *
 * 本类是「查表」的右半边：给定一个 MD3 语义角色名，产出应该替换过去的颜色。
 * 左半边（原始 ARGB → 角色名）由 hook 层的映射表负责。
 *
 * 依赖 `com.materialkolor:material-color-utilities-android:6.0.0`
 * （包名前缀是 `com.materialkolor`，不是 `com.google.android.material`）。
 *
 * 已用 javap 核对过的外部 API（classes.jar 反查签名）：
 * - `com.materialkolor.hct.Hct.fromInt(int): Hct` —— 静态方法，接受 ARGB（0xAARRGGBB）。
 * - `com.materialkolor.scheme.SchemeTonalSpot / SchemeVibrant / SchemeExpressive /
 *    SchemeContent / SchemeFruitSalad / SchemeNeutral`
 *    构造函数 `(Hct, boolean isDark, double contrastLevel, ColorSpec.SpecVersion, DynamicScheme.Platform)`。
 *    注意：materialkolor 6.0.0 **没有** `getInstance()` / `getDarkInstance()` 静态工厂，
 *    必须走构造函数（`isDark` 是第 2 个参数）。
 * - `com.materialkolor.dynamiccolor.DynamicScheme` 的只读属性：
 *    primary / onPrimary / primaryContainer / onPrimaryContainer /
 *    secondary / onSecondary / secondaryContainer / onSecondaryContainer /
 *    tertiary / onTertiary / tertiaryContainer / onTertiaryContainer /
 *    error / onError / errorContainer / onErrorContainer /
 *    background / onBackground / surface / onSurface / surfaceVariant / onSurfaceVariant /
 *    outline / outlineVariant / scrim / inverseSurface / inverseOnSurface / inversePrimary /
 *    surfaceTint / surfaceBright / surfaceContainer /
 *    surfaceContainerHigh / surfaceContainerHighest / surfaceContainerLow / surfaceContainerLowest
 * - `com.materialkolor.dynamiccolor.ColorSpec.SpecVersion.SPEC_2021`
 * - `com.materialkolor.dynamiccolor.DynamicScheme.Platform.PHONE`
 */
object MqPalette {

    /**
     * MD3 全部语义角色的 ARGB 值（0xAARRGGBB，不透明）。
     *
     * 字段顺序与 MD3 规范角色表一致：先强调色（primary/secondary/tertiary），
     * 再错误色，再背景/表面族，最后是 surfaceContainer 的五级色阶。
     */
    data class Roles(
        val primary: Int, val onPrimary: Int, val primaryContainer: Int, val onPrimaryContainer: Int,
        val secondary: Int, val onSecondary: Int, val secondaryContainer: Int, val onSecondaryContainer: Int,
        val tertiary: Int, val onTertiary: Int, val tertiaryContainer: Int, val onTertiaryContainer: Int,
        val error: Int, val onError: Int, val errorContainer: Int, val onErrorContainer: Int,
        val background: Int, val onBackground: Int,
        val surface: Int, val onSurface: Int, val surfaceVariant: Int, val onSurfaceVariant: Int,
        val outline: Int, val outlineVariant: Int,
        val scrim: Int, val inverseSurface: Int, val inverseOnSurface: Int, val inversePrimary: Int,
        val surfaceTint: Int,
        val surfaceBright: Int, val surfaceContainer: Int,
        val surfaceContainerHigh: Int, val surfaceContainerHighest: Int,
        val surfaceContainerLow: Int, val surfaceContainerLowest: Int
    )

    /**
     * MD3 基线种子色（Material 3 默认紫色 #6750A4）。seedColor 非法时的回退值。
     *
     * 注意：0xFF6750A4 超出 Int 正数范围，Kotlin 会把它推断成 Long 字面量，
     * 所以这里显式 `.toInt()`，保证类型是 Int。
     */
    const val BASELINE_SEED: Int = 0xFF6750A4.toInt()

    /** ripple 叠加层的不透明度。MD3 水波纹用 12% 的 on-surface，这里用 primary 同等量级。 */
    private const val RIPPLE_ALPHA: Int = 0x1F

    /**
     * 使用的 MD3 规范版本。
     *
     * 选 SPEC_2021 而不是库默认的 SPEC_2025，原因有三：
     * 1. SPEC_2021 产出的角色值就是社区通行的 MD3 基线（surface #FDF7FF、onSurface #1D1B20、
     *    outline #7A757F、error #BA1A1A），QQ 自身资源与各类换肤表大多按这套值对齐；
     * 2. materialkolor 6.0.0 内部对 variant 有降级逻辑（SPEC_2026 → SPEC_2025，
     *    而 Content / FruitSalad 只支持 SPEC_2021），统一用 SPEC_2021 才能让 6 种风格横向可比；
     * 3. SPEC_2025 的 surface 换成了「对比度感知」色阶（onSurface 变 #34313A），
     *    对本项目「按原始色值查表替换」的策略不利——原始色表大多不区分这层差异。
     */
    private val SPEC_VERSION: ColorSpec.SpecVersion = ColorSpec.SpecVersion.SPEC_2021

    /** 目标平台固定为 PHONE（QQ 跑在手机上）。 */
    private val PLATFORM: DynamicScheme.Platform = DynamicScheme.Platform.PHONE

    /** 标准对比度档（0.0 = MD3 默认 contrastLevel）。 */
    private const val CONTRAST_STANDARD: Double = 0.0

    // ------------------------------------------------------------------ 角色查表

    /**
     * 角色名 → ARGB。未知角色返回 0（表示不替换）。
     *
     * 角色名大小写严格一致，统一为全小写下划线。
     *
     * 除 `ripple` 外全部返回**不透明** ARGB；`ripple` 是唯一例外——
     * 它是叠在内容之上的水波纹遮罩，按设计必须半透明（alpha = 0x1F），
     * 否则会变成一块实心色块把被点击的内容盖住。
     */
    fun roleColor(roles: Roles, role: String): Int = when (role) {
        // ---- 一级强调色 ----
        "primary" -> roles.primary
        "on_primary" -> roles.onPrimary
        "primary_container" -> roles.primaryContainer
        "on_primary_container" -> roles.onPrimaryContainer

        // ---- 二级强调色 ----
        "secondary" -> roles.secondary
        "on_secondary" -> roles.onSecondary
        "secondary_container" -> roles.secondaryContainer
        "on_secondary_container" -> roles.onSecondaryContainer

        // ---- 三级强调色 ----
        "tertiary" -> roles.tertiary
        "on_tertiary" -> roles.onTertiary
        "tertiary_container" -> roles.tertiaryContainer
        "on_tertiary_container" -> roles.onTertiaryContainer

        // ---- 错误色 ----
        "error" -> roles.error
        "on_error" -> roles.onError
        "error_container" -> roles.errorContainer
        "on_error_container" -> roles.onErrorContainer

        // ---- 背景 ----
        "background" -> roles.background
        "on_background" -> roles.onBackground

        // ---- 表面族 ----
        "surface" -> roles.surface
        "on_surface" -> roles.onSurface
        "surface_variant" -> roles.surfaceVariant
        "on_surface_variant" -> roles.onSurfaceVariant
        "outline" -> roles.outline
        "outline_variant" -> roles.outlineVariant
        "scrim" -> roles.scrim
        "inverse_surface" -> roles.inverseSurface
        "inverse_on_surface" -> roles.inverseOnSurface
        "inverse_primary" -> roles.inversePrimary
        "surface_tint" -> roles.surfaceTint
        "surface_bright" -> roles.surfaceBright
        "surface_container" -> roles.surfaceContainer
        "surface_container_high" -> roles.surfaceContainerHigh
        "surface_container_highest" -> roles.surfaceContainerHighest
        "surface_container_low" -> roles.surfaceContainerLow
        "surface_container_lowest" -> roles.surfaceContainerLowest

        // ---- 文字 ----
        // text_primary 与 on_surface 同义：MD3 里正文/图标默认都取 on_surface。
        "text_primary" -> roles.onSurface
        // text_secondary 与 on_surface_variant 同义：次要说明文字。
        "text_secondary" -> roles.onSurfaceVariant
        // text_disabled：MD3 规定禁用态文字使用 on-surface 的 38% 不透明度。
        // 这里把「不透明度」折算成不透明 RGB，做两级 alpha 混合：
        //   ① on_surface_variant 与 outline 各 50% —— outline 在 MD3 色阶里夹在
        //      on_surface_variant 与 surface 之间，等权混合等于把文字对比度先降一档；
        //   ② 上一步结果再与 surface 各 50% —— 再次向背景色靠拢。
        // 两步都是线性 RGB 混合，输出 alpha 固定 0xFF，结果是纯正的不透明弱化色。
        "text_disabled" -> mix(mix(roles.onSurfaceVariant, roles.outline, 0.5f), roles.surface, 0.5f)

        // ---- 结构件 ----
        // avatar_placeholder：surface_variant 与 on_surface_variant 的等权（1:1）中性混合。
        // 前者是「浅中性底」，后者是「深中性前景」，1:1 混合后得到中灰，
        // 正好是头像占位圆的标准色调——既能衬出白色人像图标，又不会抢正文内容的视觉权重。
        "avatar_placeholder" -> mix(roles.surfaceVariant, roles.onSurfaceVariant, 0.5f)
        // divider：MD3 规定分割线用 outline-variant（outline 只用于输入框边框等重要边界）。
        "divider" -> roles.outlineVariant

        // ---- 会话气泡 ----
        // chat_bubble_self：用自己的主色容器。primaryContainer 与种子色同源，
        // 能保留「本人消息」的品牌识别度；且 MD3 保证 primaryContainer 与
        // onPrimaryContainer 成对，文字对比度有 ≥4.5:1 的保证。
        // （浅色模式下也可以用 secondaryContainer 更柔和，但那会丢掉主色识别，
        //   这里统一用 primaryContainer；浅色下它本身就是淡色调 #E9DDFF 一类，已经足够柔和。）
        "chat_bubble_self" -> roles.primaryContainer
        // chat_bubble_other：对方气泡用 surface_container_high，
        // 比默认 surface 略高一层色阶，与本人气泡形成清晰的主次区分。
        "chat_bubble_other" -> roles.surfaceContainerHigh
        // 气泡文字色必须与各自气泡底色配对，否则对比度不达标。
        "chat_bubble_self_text" -> roles.onPrimaryContainer
        "chat_bubble_other_text" -> roles.onSurface

        // ---- 交互状态 ----
        // tab_indicator：选中标签的指示条用主色，是最常见的强调表达。
        "tab_indicator" -> roles.primary
        // ripple：水波纹遮罩，唯一允许半透明的角色。
        "ripple" -> (roles.primary and 0x00FFFFFF) or (RIPPLE_ALPHA shl 24)
        // selected：列表选中态用主色容器（浅色下是淡色块，深色下是深色块）。
        "selected" -> roles.primaryContainer
        // pressed：按压态用 surface_variant，作为轻微的「压深」提示。
        "pressed" -> roles.surfaceVariant

        // 未知角色：返回 0，让调用方保持原色不替换。
        else -> 0
    }

    // ------------------------------------------------------------------ 色板构建

    /**
     * 用种子色构建一套 MD3 色板。
     *
     * @param seedColor 种子色 ARGB；为 0 或退化色时退回 [BASELINE_SEED]。
     * @param style     调色板风格，取 [MqConfig.PALETTE_*]。
     * @param dark      是否深色。
     */
    fun build(seedColor: Int, style: Int, dark: Boolean): Roles {
        val hct = seedHct(seedColor)
        // materialkolor 6.0.0 的 Scheme 类没有 getInstance()/getDarkInstance()，
        // 只能直接构造；isDark 是第 2 个构造参数。
        val scheme: DynamicScheme = when (style) {
            MqConfig.PALETTE_VIBRANT ->
                SchemeVibrant(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
            MqConfig.PALETTE_EXPRESSIVE ->
                SchemeExpressive(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
            MqConfig.PALETTE_CONTENT ->
                SchemeContent(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
            MqConfig.PALETTE_FRUIT_SALAD ->
                SchemeFruitSalad(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
            MqConfig.PALETTE_NEUTRAL ->
                SchemeNeutral(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
            // MqConfig.PALETTE_TONAL_SPOT 以及任何越界值都回落到 Material 3 默认风格。
            else ->
                SchemeTonalSpot(hct, dark, CONTRAST_STANDARD, SPEC_VERSION, PLATFORM)
        }
        return rolesOf(scheme)
    }

    // ------------------------------------------------------------------ 系统取色

    /**
     * 取系统动态取色（Material You），API 31+ 可用则返回种子色，不可用返回 null。
     *
     * 实现：读取系统壁纸主题色 `android.R.color.system_accent{1,3}_500`。
     * 浅色模式取 accent1（主强调色），深色模式取 accent3（第三强调色，
     * 在深色底上对比度更合适）。
     *
     * 注意：这是**系统壁纸取色**，在 OnePlus / ColorOS 等深度定制系统上
     * 与 Material You 的动态色板可能不完全一致；取不到时返回 null，
     * 由上层退回用户手动设置的种子色。
     */
    fun systemSeed(context: Context, dark: Boolean): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            val resId = if (dark) {
                android.R.color.system_accent3_500
            } else {
                android.R.color.system_accent1_500
            }
            val color = context.resources.getColor(resId, null)
            // 资源存在但返回 0（透明/无效）时同样视为取不到。
            if (color == 0) null else color
        } catch (t: Throwable) {
            // Resources.NotFoundException 等一律按「取不到」处理，不影响宿主进程。
            null
        }
    }

    // ------------------------------------------------------------------ 内部工具

    /**
     * 种子色归一化：非法种子退回 MD3 基线种子色。
     *
     * 非法指 seedColor == 0 或 RGB 三通道全 0（纯黑）——
     * 这类种子在 HCT 空间里会退化成 chroma=0 / tone=0 的无意义值。
     * 半透明种子（alpha == 0）不算非法：HCT 只看 RGB，alpha 会被忽略。
     */
    private fun normalizeSeed(seedColor: Int): Int {
        val rgb = seedColor and 0xFFFFFF
        if (seedColor == 0 || rgb == 0) return BASELINE_SEED
        return seedColor
    }

    /** 归一化后的种子色 → HCT；极端情况下再兜一层，保证不抛异常。 */
    private fun seedHct(seedColor: Int): Hct {
        val seed = normalizeSeed(seedColor)
        return try {
            Hct.fromInt(seed)
        } catch (t: Throwable) {
            Hct.fromInt(BASELINE_SEED)
        }
    }

    /** DynamicScheme → [Roles]，逐一对应 MD3 语义角色。 */
    private fun rolesOf(scheme: DynamicScheme) = Roles(
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        primaryContainer = scheme.primaryContainer,
        onPrimaryContainer = scheme.onPrimaryContainer,
        secondary = scheme.secondary,
        onSecondary = scheme.onSecondary,
        secondaryContainer = scheme.secondaryContainer,
        onSecondaryContainer = scheme.onSecondaryContainer,
        tertiary = scheme.tertiary,
        onTertiary = scheme.onTertiary,
        tertiaryContainer = scheme.tertiaryContainer,
        onTertiaryContainer = scheme.onTertiaryContainer,
        error = scheme.error,
        onError = scheme.onError,
        errorContainer = scheme.errorContainer,
        onErrorContainer = scheme.onErrorContainer,
        background = scheme.background,
        onBackground = scheme.onBackground,
        surface = scheme.surface,
        onSurface = scheme.onSurface,
        surfaceVariant = scheme.surfaceVariant,
        onSurfaceVariant = scheme.onSurfaceVariant,
        outline = scheme.outline,
        outlineVariant = scheme.outlineVariant,
        scrim = scheme.scrim,
        inverseSurface = scheme.inverseSurface,
        inverseOnSurface = scheme.inverseOnSurface,
        inversePrimary = scheme.inversePrimary,
        surfaceTint = scheme.surfaceTint,
        surfaceBright = scheme.surfaceBright,
        surfaceContainer = scheme.surfaceContainer,
        surfaceContainerHigh = scheme.surfaceContainerHigh,
        surfaceContainerHighest = scheme.surfaceContainerHighest,
        surfaceContainerLow = scheme.surfaceContainerLow,
        surfaceContainerLowest = scheme.surfaceContainerLowest
    )

    /**
     * 线性混合两个颜色，返回**不透明** ARGB。
     *
     * @param a        颜色 a。
     * @param b        颜色 b。
     * @param weightA  a 的权重（0f = 全 b，1f = 全 a），内部会 clamp 到 [0,1]。
     */
    private fun mix(a: Int, b: Int, weightA: Float): Int {
        val w = weightA.coerceIn(0f, 1f)
        val iw = 1f - w
        fun channel(shift: Int): Int =
            (((a ushr shift) and 0xFF) * w + ((b ushr shift) and 0xFF) * iw)
                .roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /**
     * 把色板格式化成一串 `角色=#AARRGGBB`，用于日志排查。
     *
     * 换肤效果不对时，第一件事就是看这行：确认模块算出来的色板本身是对的，
     * 再去查「原色 → 角色」的映射是不是断在了某一步。
     */
    fun dump(roles: Roles): String {
        fun hex(c: Int) = "#%08X".format(c)
        return buildString {
            append("primary=").append(hex(roles.primary))
            append(" onPrimary=").append(hex(roles.onPrimary))
            append(" primaryContainer=").append(hex(roles.primaryContainer))
            append(" onPrimaryContainer=").append(hex(roles.onPrimaryContainer))
            append(" secondary=").append(hex(roles.secondary))
            append(" tertiary=").append(hex(roles.tertiary))
            append(" error=").append(hex(roles.error))
            append(" surface=").append(hex(roles.surface))
            append(" onSurface=").append(hex(roles.onSurface))
            append(" surfaceVariant=").append(hex(roles.surfaceVariant))
            append(" onSurfaceVariant=").append(hex(roles.onSurfaceVariant))
            append(" outline=").append(hex(roles.outline))
            append(" outlineVariant=").append(hex(roles.outlineVariant))
            append(" surfaceContainer=").append(hex(roles.surfaceContainer))
            append(" scLow=").append(hex(roles.surfaceContainerLow))
            append(" scHigh=").append(hex(roles.surfaceContainerHigh))
            append(" scHighest=").append(hex(roles.surfaceContainerHighest))
        }
    }
}
