package io.github.haperwu.qqmoremd.ui

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.core.MqPalette
import io.github.haperwu.qqmoremd.ui.md3.Md3SettingsScreen
import io.github.haperwu.qqmoremd.ui.miuix.MiuixSettingsScreen
import top.yukonga.miuix.kmp.theme.Colors as MiuixColors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.material3.darkColorScheme as md3DarkColorScheme
import androidx.compose.material3.lightColorScheme as md3LightColorScheme
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColorScheme

/**
 * qqmoremd 设置界面入口。
 *
 * - 主题由 [UiThemeState] 决定：Material 3 或 Miuix，两者都在设置页顶部提供切换入口。
 * - 真正的配色来自 [MqPalette]，只有当用户开启"系统动态取色"且系统为 Android 12+ 时才使用系统壁纸色。
 */
class ConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiThemeState.attach(this)
        MqSettingsState.attach(this)
        setContent {
            QqMoreMdSettingsRoot()
        }
    }
}

/** 设置页根节点：根据 [UiThemeState.style] 在 Material 3 与 Miuix 之间切换。 */
@Composable
fun QqMoreMdSettingsRoot() {
    val uiStyle by UiThemeState.style.collectAsState()
    when (uiStyle) {
        UiStyle.MATERIAL -> {
            val scheme = rememberMqMaterialColorScheme()
            MaterialTheme(colorScheme = scheme) {
                Md3SettingsScreen()
            }
        }

        UiStyle.MIUIX -> {
            val colors = rememberMiuixColors()
            MiuixTheme(colors = colors) {
                MiuixSettingsScreen()
            }
        }
    }
}

/* ------------------------------------------------------------------------------------ *
 * 主题配色
 * ------------------------------------------------------------------------------------ */

/** 默认种子色（ARGB）。 */
internal val DEFAULT_SEED_COLOR: Int = 0xFF6750A4.toInt()

/** 角色名 -> 颜色的取值器，只允许通过 [MqPalette.roleColor] 取色。 */
private class RoleColors(roles: MqPalette.Roles) {
    private val roles = roles

    fun of(role: String): Color = Color(MqPalette.roleColor(roles, role))
}

/** Material 3 的配色方案：优先系统动态取色，否则由种子色 + 调色板风格推导。 */
@Composable
internal fun rememberMqMaterialColorScheme(): ColorScheme {
    val values by MqSettingsState.values.collectAsState()
    val context = LocalContext.current

    val colorMode = values.mqInt(MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM)
    val dynamicColor = values.mqBool(MqConfig.KEY_DYNAMIC_COLOR, true)
    val paletteStyle = values.mqInt(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT)
    val seedHex = values.mqString(MqConfig.KEY_SEED_COLOR, DEFAULT_SEED_HEX)

    val dark = when (colorMode) {
        MqConfig.COLOR_MODE_LIGHT -> false
        MqConfig.COLOR_MODE_DARK -> true
        else -> isSystemInDarkTheme()
    }

    return remember(values, dark) {
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            buildMaterialColorScheme(parseSeedHex(seedHex) ?: DEFAULT_SEED_COLOR, paletteStyle, dark)
        }
    }
}

/** Miuix 的配色方案：始终由种子色 + 调色板风格推导。 */
@Composable
internal fun rememberMiuixColors(): MiuixColors {
    val values by MqSettingsState.values.collectAsState()

    val colorMode = values.mqInt(MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM)
    val paletteStyle = values.mqInt(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT)
    val seedHex = values.mqString(MqConfig.KEY_SEED_COLOR, DEFAULT_SEED_HEX)

    val dark = when (colorMode) {
        MqConfig.COLOR_MODE_LIGHT -> false
        MqConfig.COLOR_MODE_DARK -> true
        else -> isSystemInDarkTheme()
    }

    return remember(values, dark) {
        buildMiuixColors(parseSeedHex(seedHex) ?: DEFAULT_SEED_COLOR, paletteStyle, dark)
    }
}

/** 由种子色生成 Material 3 [ColorScheme]。 */
internal fun buildMaterialColorScheme(seedColor: Int, paletteStyle: Int, dark: Boolean): ColorScheme {
    val r = RoleColors(MqPalette.build(seedColor, paletteStyle, dark))

    val primary = r.of("primary")
    val onPrimary = r.of("on_primary")
    val primaryContainer = r.of("primary_container")
    val onPrimaryContainer = r.of("on_primary_container")
    val inversePrimary = r.of("inverse_primary")
    val secondary = r.of("secondary")
    val onSecondary = r.of("on_secondary")
    val secondaryContainer = r.of("secondary_container")
    val onSecondaryContainer = r.of("on_secondary_container")
    val tertiary = r.of("tertiary")
    val onTertiary = r.of("on_tertiary")
    val tertiaryContainer = r.of("tertiary_container")
    val onTertiaryContainer = r.of("on_tertiary_container")
    val background = r.of("background")
    val onBackground = r.of("on_background")
    val surface = r.of("surface")
    val onSurface = r.of("on_surface")
    val surfaceVariant = r.of("surface_variant")
    val onSurfaceVariant = r.of("on_surface_variant")
    val surfaceTint = r.of("surface_tint")
    val inverseSurface = r.of("inverse_surface")
    val inverseOnSurface = r.of("inverse_on_surface")
    val error = r.of("error")
    val onError = r.of("on_error")
    val errorContainer = r.of("error_container")
    val onErrorContainer = r.of("on_error_container")
    val outline = r.of("outline")
    val outlineVariant = r.of("outline_variant")
    val scrim = r.of("scrim")

    return if (dark) {
        md3DarkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            surfaceTint = surfaceTint,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            outline = outline,
            outlineVariant = outlineVariant,
            scrim = scrim
        )
    } else {
        md3LightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            surfaceTint = surfaceTint,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            outline = outline,
            outlineVariant = outlineVariant,
            scrim = scrim
        )
    }
}

/** 由种子色生成 Miuix [MiuixColors]。 */
internal fun buildMiuixColors(seedColor: Int, paletteStyle: Int, dark: Boolean): MiuixColors {
    val r = RoleColors(MqPalette.build(seedColor, paletteStyle, dark))

    val primary = r.of("primary")
    val onPrimary = r.of("on_primary")
    val primaryContainer = r.of("primary_container")
    val onPrimaryContainer = r.of("on_primary_container")
    val secondary = r.of("secondary")
    val onSecondary = r.of("on_secondary")
    val secondaryContainer = r.of("secondary_container")
    val onSecondaryContainer = r.of("on_secondary_container")
    val tertiaryContainer = r.of("tertiary_container")
    val onTertiaryContainer = r.of("on_tertiary_container")
    val error = r.of("error")
    val onError = r.of("on_error")
    val errorContainer = r.of("error_container")
    val onErrorContainer = r.of("on_error_container")
    val background = r.of("background")
    val onBackground = r.of("on_background")
    val surface = r.of("surface")
    val onSurface = r.of("on_surface")
    val surfaceVariant = r.of("surface_variant")
    val onSurfaceVariant = r.of("on_surface_variant")
    val disabledOnSurface = r.of("text_disabled")
    val surfaceContainer = r.of("surface_container")
    val onSurfaceContainer = r.of("on_surface")
    val surfaceContainerHigh = r.of("surface_container_high")
    val onSurfaceContainerHigh = r.of("on_surface")
    val outline = r.of("outline")
    val dividerLine = r.of("divider")
    val windowDimming = r.of("scrim")
    val sliderBackground = r.of("surface_container_high")

    return if (dark) {
        miuixDarkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = primary,
            onPrimaryVariant = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceSecondary = onSurfaceVariant,
            onSurfaceVariantSummary = onSurfaceVariant,
            onSurfaceVariantActions = onSurfaceVariant,
            disabledOnSurface = disabledOnSurface,
            surfaceContainer = surfaceContainer,
            onSurfaceContainer = onSurfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            onSurfaceContainerHigh = onSurfaceContainerHigh,
            outline = outline,
            dividerLine = dividerLine,
            windowDimming = windowDimming,
            sliderBackground = sliderBackground
        )
    } else {
        miuixLightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = primary,
            onPrimaryVariant = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceSecondary = onSurfaceVariant,
            onSurfaceVariantSummary = onSurfaceVariant,
            onSurfaceVariantActions = onSurfaceVariant,
            disabledOnSurface = disabledOnSurface,
            surfaceContainer = surfaceContainer,
            onSurfaceContainer = onSurfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            onSurfaceContainerHigh = onSurfaceContainerHigh,
            outline = outline,
            dividerLine = dividerLine,
            windowDimming = windowDimming,
            sliderBackground = sliderBackground
        )
    }
}
