package io.github.haperwu.qqmoremd.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.core.MqOverlay
import io.github.haperwu.qqmoremd.core.MqPalette
import io.github.haperwu.qqmoremd.core.MqSkin

/**
 * QQ 内的 Material You 悬浮控制面板。
 *
 * 面板直接复用 QQ 进程里已经算好的色板（[MqSkin.roles]），
 * 所以「面板长什么样」和「QQ 被换成了什么颜色」永远是同一套颜色。
 *
 * 面板里的改动有两层效果：
 *
 * 1. 立刻生效：调用 [MqSkin.setLocalOverride] 重建当前进程的色板，QQ 界面当场变色；
 * 2. 持久化：把值通过显式广播（`MqConfig.ACTION_SETTINGS_PUSH`）写回模块 App，
 *    模块 App 收到后更新 SharedPreferences 并重新广播，下次启动依然生效。
 *
 * 注意：面板跑在 QQ 进程里，用的是 QQ 的 `Resources`，
 * 所以面板里不能出现任何会引用「模块自己资源 id」的 Material3 组件
 * （`FilterChip` 的 `stateDescription` 就是这种，详见 [Chip] 的注释）。
 */
@Composable
fun QqMoreMdOverlayPanel(modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    // 读一次版本号：色板重建时自增，用来触发本面板重组
    @Suppress("UNUSED_VARIABLE")
    val revision = MqSkin.revision
    val roles = MqSkin.roles()
    val dark = MqSkin.isDark()
    val fallback = MaterialTheme.colorScheme
    val scheme = remember(roles, dark) {
        roles?.toColorScheme(dark) ?: fallback
    }

    MaterialTheme(colorScheme = scheme) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(28.dp),
            color = scheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(scheme.primary)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "qqmoremd",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (expanded) "收起" else "配色",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (expanded) {
                    SectionTitle("配色模式")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("跟随系统", MqConfig.COLOR_MODE_SYSTEM, dark)
                        Chip("浅色", MqConfig.COLOR_MODE_LIGHT, dark)
                        Chip("深色", MqConfig.COLOR_MODE_DARK, dark)
                    }

                    SectionTitle("调色板风格")
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in 0..2) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (col in 0..1) {
                                    val index = row * 2 + col
                                    if (index < MqConfig.PALETTE_COUNT) {
                                        Chip(MqConfig.PALETTE_NAMES[index], index, dark)
                                    }
                                }
                            }
                        }
                    }

                    SectionTitle("种子色")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (preset in SEED_PRESETS) {
                            val color = remember(preset) { parseSeed(preset) }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = 1.dp,
                                        color = scheme.outlineVariant,
                                        shape = CircleShape
                                    )
                                    .clickable { apply(seed = color.toArgb(), style = null, dark = null) }
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "换肤",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        MqSwitch(
                            checked = MqSkin.enabled(),
                            onCheckedChange = { apply(enabled = it) }
                        )
                    }
                }
            }
        }
    }
}

/** 一个小标题。 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * 开关。
 *
 * 这里**不能用** Material3 的 `Switch`：它的 `toggleable` 会写入
 * `SemanticsProperties.ToggleableState`，compose-ui 的无障碍委托在读取节点信息时
 * 会用 `resources.getString(R.string.indeterminate)` 去解析它；
 * 同理 `Modifier.selectable` 写入的 `SemanticsProperties.Selected` 会被解析成
 * `R.string.selected`。
 *
 * 这些字符串是 **compose-ui 自己的**资源（合并进模块后是 0x7f090098 这种 id），
 * 而面板跑在 QQ 进程里，委托拿到的是 QQ 的 `Resources`，
 * 于是抛 `android.content.res.Resources$NotFoundException: String resource ID #0x7f090098`
 * 把 QQ 直接带崩（无障碍服务或 `uiautomator dump` 一读节点信息就触发）。
 *
 * 所以这里自己画一个开关：只用 `clickable`（不写 Selected/ToggleableState 语义）。
 */
@Composable
private fun MqSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val track = if (checked) scheme.primary else scheme.surfaceVariant
    val thumb = if (checked) scheme.onPrimary else scheme.outline
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(track)
            .clickable { onCheckedChange(!checked) }
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(thumb)
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 4.dp)
        )
    }
}

/**
 * 过滤芯片。
 *
 * 这里**不能用** Material3 的 `FilterChip`：它内部用 `Modifier.selectable`，
 * 会写入 `SemanticsProperties.Selected`，compose-ui 的无障碍委托读取节点信息时
 * 会去 `resources.getString(R.string.selected)` 解析这个 compose-ui 自己的资源，
 * 在 QQ 进程里用 QQ 的 `Resources` 解析必然抛
 * `Resources$NotFoundException`（详见 [MqSwitch] 的注释）。
 *
 * 所以这里自己画一个芯片：外观照 Material3 的 FilterChip，
 * 语义只用 `clickable`（不写 Selected 语义）。
 */
@Composable
private fun Chip(label: String, value: Int, dark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val selected = when (label) {
        "跟随系统" -> MqSkin.isDark() == dark && MqConfig.COLOR_MODE_SYSTEM == currentMode()
        "浅色" -> currentMode() == MqConfig.COLOR_MODE_LIGHT
        "深色" -> currentMode() == MqConfig.COLOR_MODE_DARK
        else -> currentStyle() == value
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) scheme.secondaryContainer else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else scheme.outlineVariant,
                shape = shape
            )
            .clickable {
                when (label) {
                    "跟随系统" -> apply(dark = null, mode = MqConfig.COLOR_MODE_SYSTEM)
                    "浅色" -> apply(dark = false, mode = MqConfig.COLOR_MODE_LIGHT)
                    "深色" -> apply(dark = true, mode = MqConfig.COLOR_MODE_DARK)
                    else -> apply(style = value)
                }
            }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface
        )
    }
}

/** 当前的配色模式。 */
private fun currentMode(): Int =
    io.github.haperwu.qqmoremd.core.MqSettingsClient.int(
        MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM
    )

/** 当前的调色板风格。 */
private fun currentStyle(): Int = MqSkin.currentStyle()

/**
 * 应用改动。
 *
 * @param seed 新的种子色（null = 不改）
 * @param style 新的调色板风格（null = 不改）
 * @param dark 新的明暗（null = 不改）
 * @param mode 新的配色模式（null = 不改）
 * @param enabled 换肤总开关（null = 不改）
 */
private fun apply(
    seed: Int? = null,
    style: Int? = null,
    dark: Boolean? = null,
    mode: Int? = null,
    enabled: Boolean? = null
) {
    // 1) 先写回模块 App，保证值不会丢
    if (mode != null) {
        persist(MqConfig.KEY_COLOR_MODE, mode)
    }
    if (style != null) {
        persist(MqConfig.KEY_PALETTE_STYLE, style)
    }
    if (seed != null) {
        persist(MqConfig.KEY_SEED_COLOR, String.format("#%06X", seed and 0xFFFFFF))
        persist(MqConfig.KEY_DYNAMIC_COLOR, 0)
    }
    if (enabled != null) {
        persist(MqConfig.KEY_ENABLED, if (enabled) 1 else 0)
    }
    // 2) 当前进程立刻换色
    MqSkin.setLocalOverride(
        seed = seed ?: MqSkin.currentSeed(),
        style = style ?: MqSkin.currentStyle(),
        dark = dark ?: MqSkin.isDark()
    )
    // 3) 让 QQ 清缓存并重新取色（会话列表行底色、顶栏 9-patch 之类都缓存在静态字段里）
    MqOverlay.refreshHostUi()
}

/**
 * 把设置写回去。
 *
 * 宿主进程（QQ 里）能用的回写通道只有显式广播：
 * 框架托管的远端偏好在宿主侧是**只读**的（写会抛 `Read only implementation`），
 * 模块 App 的 ContentProvider 在宿主侧**解析不了 authority**（QQ 的 manifest 没有
 * `<queries>` 声明，会抛 `Unknown authority`）。广播不要求改 QQ 的 manifest ✓。
 */
private fun persist(key: String, value: Any) {
    try {
        val ctx = io.github.haperwu.qqmoremd.core.MqApp.currentApplication() ?: return
        val payload = android.os.Bundle()
        val text = android.os.Bundle()
        when (value) {
            is Int -> payload.putInt(key, value)
            is Boolean -> payload.putInt(key, if (value) 1 else 0)
            is String -> text.putString(key, value)
            else -> return
        }
        val intent = android.content.Intent(MqConfig.ACTION_SETTINGS_PUSH)
        intent.setPackage(MqConfig.MODULE_PKG)
        intent.putExtra(MqConfig.EXTRA_KEYS, payload)
        intent.putExtra(MqConfig.EXTRA_TEXT, text)
        ctx.sendBroadcast(intent)
        io.github.haperwu.qqmoremd.core.MqLog.i("host setting pushed: $key=$value")
    } catch (t: Throwable) {
        io.github.haperwu.qqmoremd.core.MqLog.w("overlay persist failed: " + t)
    }
}

/** 解析 `#RRGGBB`。 */
private fun parseSeed(text: String): Color {
    val value = text.removePrefix("#").toLongOrNull(16) ?: 0x6750A4
    return Color(0xFF000000L or value)
}

/** 预设种子色。 */
private val SEED_PRESETS = listOf(
    "#6750A4", "#0B57D0", "#006A60", "#B3261E", "#8E4E00", "#7D5260"
)

/** 把模块色板角色转换成 Compose 的 ColorScheme。 */
private fun MqPalette.Roles.toColorScheme(dark: Boolean): ColorScheme = buildScheme(
    dark = dark,
    primary = Color(primary),
    onPrimary = Color(onPrimary),
    primaryContainer = Color(primaryContainer),
    onPrimaryContainer = Color(onPrimaryContainer),
    secondary = Color(secondary),
    onSecondary = Color(onSecondary),
    secondaryContainer = Color(secondaryContainer),
    onSecondaryContainer = Color(onSecondaryContainer),
    tertiary = Color(tertiary),
    onTertiary = Color(onTertiary),
    tertiaryContainer = Color(tertiaryContainer),
    onTertiaryContainer = Color(onTertiaryContainer),
    background = Color(background),
    onBackground = Color(onBackground),
    surface = Color(surface),
    onSurface = Color(onSurface),
    surfaceVariant = Color(surfaceVariant),
    onSurfaceVariant = Color(onSurfaceVariant),
    outline = Color(outline),
    outlineVariant = Color(outlineVariant),
    error = Color(error),
    onError = Color(onError),
    errorContainer = Color(errorContainer),
    onErrorContainer = Color(onErrorContainer),
    inverseSurface = Color(inverseSurface),
    inverseOnSurface = Color(inverseOnSurface),
    inversePrimary = Color(inversePrimary),
    surfaceTint = Color(surfaceTint),
    scrim = Color(scrim),
    surfaceBright = Color(surfaceBright),
    surfaceContainer = Color(surfaceContainer),
    surfaceContainerHigh = Color(surfaceContainerHigh),
    surfaceContainerHighest = Color(surfaceContainerHighest),
    surfaceContainerLow = Color(surfaceContainerLow),
    surfaceContainerLowest = Color(surfaceContainerLowest)
)

/**
 * 用同一组颜色分别构造浅色 / 深色方案。
 *
 * `lightColorScheme` 与 `darkColorScheme` 的参数完全一致，
 * 所以这里只写一份具名参数列表。
 */
private fun buildScheme(
    dark: Boolean,
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    onSecondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    onTertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    background: Color,
    onBackground: Color,
    surface: Color,
    onSurface: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    outline: Color,
    outlineVariant: Color,
    error: Color,
    onError: Color,
    errorContainer: Color,
    onErrorContainer: Color,
    inverseSurface: Color,
    inverseOnSurface: Color,
    inversePrimary: Color,
    surfaceTint: Color,
    scrim: Color,
    surfaceBright: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceContainerHighest: Color,
    surfaceContainerLow: Color,
    surfaceContainerLowest: Color
): ColorScheme = if (dark) {
    darkColorScheme(
        primary = primary, onPrimary = onPrimary,
        primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondary = secondary, onSecondary = onSecondary,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary, onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = onTertiaryContainer,
        background = background, onBackground = onBackground,
        surface = surface, onSurface = onSurface,
        surfaceVariant = surfaceVariant, onSurfaceVariant = onSurfaceVariant,
        outline = outline, outlineVariant = outlineVariant,
        error = error, onError = onError,
        errorContainer = errorContainer, onErrorContainer = onErrorContainer,
        inverseSurface = inverseSurface, inverseOnSurface = inverseOnSurface,
        inversePrimary = inversePrimary, surfaceTint = surfaceTint, scrim = scrim,
        surfaceBright = surfaceBright, surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainerLowest = surfaceContainerLowest
    )
} else {
    lightColorScheme(
        primary = primary, onPrimary = onPrimary,
        primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondary = secondary, onSecondary = onSecondary,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary, onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = onTertiaryContainer,
        background = background, onBackground = onBackground,
        surface = surface, onSurface = onSurface,
        surfaceVariant = surfaceVariant, onSurfaceVariant = onSurfaceVariant,
        outline = outline, outlineVariant = outlineVariant,
        error = error, onError = onError,
        errorContainer = errorContainer, onErrorContainer = onErrorContainer,
        inverseSurface = inverseSurface, inverseOnSurface = inverseOnSurface,
        inversePrimary = inversePrimary, surfaceTint = surfaceTint, scrim = scrim,
        surfaceBright = surfaceBright, surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainerLowest = surfaceContainerLowest
    )
}
