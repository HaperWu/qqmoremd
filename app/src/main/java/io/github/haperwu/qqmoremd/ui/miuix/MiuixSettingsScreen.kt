package io.github.haperwu.qqmoremd.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.haperwu.qqmoremd.BuildConfig
import io.github.haperwu.qqmoremd.R
import io.github.haperwu.qqmoremd.core.MqConfig
import io.github.haperwu.qqmoremd.ui.DEFAULT_SEED_HEX
import io.github.haperwu.qqmoremd.ui.MqSettingsState
import io.github.haperwu.qqmoremd.ui.SEED_COLOR_PRESETS
import io.github.haperwu.qqmoremd.ui.UiStyle
import io.github.haperwu.qqmoremd.ui.UiThemeState
import io.github.haperwu.qqmoremd.ui.mqBool
import io.github.haperwu.qqmoremd.ui.mqInt
import io.github.haperwu.qqmoremd.ui.mqString
import io.github.haperwu.qqmoremd.ui.normalizeSeedHex
import io.github.haperwu.qqmoremd.ui.parseSeedHex
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * Miuix 风格的设置界面。
 *
 * 与 MD3 版共用 [MqSettingsState]，内容完全一致，只有视觉层不同。
 * 布局遵循 Miuix 规范：SmallTitle + Card 分组。
 */
@Composable
fun MiuixSettingsScreen() {
    val values by MqSettingsState.values.collectAsState()
    val uiStyle by UiThemeState.style.collectAsState()

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(R.string.settings_title),
                actions = {
                    TextButton(
                        text = stringResource(R.string.action_switch_ui),
                        onClick = { UiThemeState.toggle() }
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(bottom = 24.dp)
        ) {
            /* ---------------------------------------------- 基础 */
            SmallTitle(stringResource(R.string.section_basic))
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    checked = values.mqBool(MqConfig.KEY_ENABLED, true),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_ENABLED, it) },
                    title = stringResource(R.string.label_enabled),
                    summary = stringResource(
                        if (values.mqBool(MqConfig.KEY_ENABLED, true)) R.string.hint_enabled_on
                        else R.string.hint_enabled_off
                    )
                )
                OverlayDropdownPreference(
                    items = listOf(
                        stringResource(R.string.ui_style_material),
                        stringResource(R.string.ui_style_miuix)
                    ),
                    selectedIndex = if (uiStyle == UiStyle.MATERIAL) 0 else 1,
                    title = stringResource(R.string.label_ui_style),
                    summary = stringResource(R.string.hint_ui_style),
                    onSelectedIndexChange = { index ->
                        UiThemeState.set(if (index == 0) UiStyle.MATERIAL else UiStyle.MIUIX)
                    }
                )
            }

            /* ---------------------------------------------- 配色 */
            SmallTitle(stringResource(R.string.section_color))
            Card(modifier = Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    items = listOf(
                        stringResource(R.string.color_mode_system),
                        stringResource(R.string.color_mode_light),
                        stringResource(R.string.color_mode_dark)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM),
                    title = stringResource(R.string.label_color_mode),
                    summary = stringResource(R.string.hint_color_mode),
                    onSelectedIndexChange = { MqSettingsState.setInt(MqConfig.KEY_COLOR_MODE, it) }
                )
                SwitchPreference(
                    checked = values.mqBool(MqConfig.KEY_DYNAMIC_COLOR, true),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_DYNAMIC_COLOR, it) },
                    title = stringResource(R.string.label_dynamic_color),
                    summary = stringResource(R.string.hint_dynamic_color)
                )
                OverlayDropdownPreference(
                    items = listOf(
                        stringResource(R.string.palette_tonal_spot),
                        stringResource(R.string.palette_vibrant),
                        stringResource(R.string.palette_expressive),
                        stringResource(R.string.palette_content),
                        stringResource(R.string.palette_fruit_salad),
                        stringResource(R.string.palette_neutral)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT),
                    title = stringResource(R.string.label_palette_style),
                    summary = stringResource(R.string.hint_palette_style),
                    onSelectedIndexChange = { MqSettingsState.setInt(MqConfig.KEY_PALETTE_STYLE, it) }
                )
                SeedColorField(
                    current = values.mqString(MqConfig.KEY_SEED_COLOR, DEFAULT_SEED_HEX),
                    onCommit = { MqSettingsState.setString(MqConfig.KEY_SEED_COLOR, it) }
                )
            }

            /* ---------------------------------------------- 外观 */
            SmallTitle(stringResource(R.string.section_appearance))
            Card(modifier = Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    items = listOf(
                        stringResource(R.string.skin_off),
                        stringResource(R.string.skin_basic),
                        stringResource(R.string.skin_full)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_SKIN_LEVEL, MqConfig.SKIN_FULL),
                    title = stringResource(R.string.label_skin_level),
                    summary = stringResource(R.string.hint_skin_level),
                    onSelectedIndexChange = { MqSettingsState.setInt(MqConfig.KEY_SKIN_LEVEL, it) }
                )
                val corner = values.mqInt(MqConfig.KEY_CORNER_RADIUS, 16)
                SliderPreference(
                    value = corner.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 4f).roundToInt() * 4).coerceIn(0, 28)
                        if (snapped != corner) MqSettingsState.setInt(MqConfig.KEY_CORNER_RADIUS, snapped)
                    },
                    title = stringResource(R.string.label_corner_radius),
                    summary = stringResource(R.string.hint_corner_radius),
                    valueText = stringResource(R.string.corner_radius_value, corner),
                    valueRange = 0f..28f,
                    steps = 6
                )
            }

            /* ---------------------------------------------- 系统栏 */
            SmallTitle(stringResource(R.string.section_system_bars))
            Card(modifier = Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    items = barStyleLabels(),
                    selectedIndex = values.mqInt(MqConfig.KEY_STATUS_BAR, MqConfig.BAR_TRANSPARENT),
                    title = stringResource(R.string.label_status_bar),
                    summary = stringResource(R.string.hint_status_bar),
                    onSelectedIndexChange = { MqSettingsState.setInt(MqConfig.KEY_STATUS_BAR, it) }
                )
                OverlayDropdownPreference(
                    items = barStyleLabels(),
                    selectedIndex = values.mqInt(MqConfig.KEY_NAV_BAR, MqConfig.BAR_TRANSPARENT),
                    title = stringResource(R.string.label_nav_bar),
                    summary = stringResource(R.string.hint_nav_bar),
                    onSelectedIndexChange = { MqSettingsState.setInt(MqConfig.KEY_NAV_BAR, it) }
                )
            }

            /* ---------------------------------------------- 高级 */
            SmallTitle(stringResource(R.string.section_advanced))
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    checked = values.mqBool(MqConfig.KEY_FORCE_DARK_TEXT, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_FORCE_DARK_TEXT, it) },
                    title = stringResource(R.string.label_force_dark_text),
                    summary = stringResource(R.string.hint_force_dark_text)
                )
                SwitchPreference(
                    checked = values.mqBool(MqConfig.KEY_OVERLAY_ENABLED, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_OVERLAY_ENABLED, it) },
                    title = stringResource(R.string.label_overlay),
                    summary = stringResource(R.string.hint_overlay)
                )
                SwitchPreference(
                    checked = values.mqBool(MqConfig.KEY_LOG, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_LOG, it) },
                    title = stringResource(R.string.label_log),
                    summary = stringResource(R.string.hint_log)
                )
            }

            /* ---------------------------------------------- 关于 */
            SmallTitle(stringResource(R.string.section_about))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    AboutLine(
                        label = stringResource(R.string.about_module_label),
                        value = stringResource(R.string.app_name)
                    )
                    AboutLine(
                        label = stringResource(R.string.about_version_label),
                        value = stringResource(R.string.about_version, BuildConfig.VERSION_NAME)
                    )
                    AboutLine(
                        label = stringResource(R.string.about_target_qq_label),
                        value = stringResource(R.string.about_target_qq)
                    )
                    Text(
                        text = stringResource(R.string.about_description),
                        style = MiuixTheme.textStyles.footnote2,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        text = stringResource(R.string.about_restart_hint),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------------------------ *
 * 基础组件
 * ------------------------------------------------------------------------------------ */

/** 种子色输入：Hex 文本框 + 一排预设色块。输入非法时保留上一个有效值并给出行内错误。 */
@Composable
private fun SeedColorField(
    current: String,
    onCommit: (String) -> Unit
) {
    var invalid by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(current)

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        // androidx 的 rememberTextFieldState 没有 onValueChange，用 snapshotFlow 监听文本变化。
        // key(current) 保证外部值变化（例如点击预设色块）时重建输入框。
        key(current) {
            val fieldState = rememberTextFieldState(initialText = current)
            LaunchedEffect(fieldState) {
                snapshotFlow { fieldState.text.toString() }
                    .collect { text ->
                        if (parseSeedHex(text) != null) {
                            invalid = false
                            val normalized = normalizeSeedHex(text)
                            if (normalized != latest) onCommit(normalized)
                        } else {
                            invalid = true
                        }
                    }
            }
            TextField(
                state = fieldState,
                label = stringResource(R.string.seed_color_label),
                useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (invalid) {
            Text(
                text = stringResource(R.string.seed_color_error),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Text(
            text = stringResource(R.string.seed_color_presets),
            style = MiuixTheme.textStyles.footnote2,
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SEED_COLOR_PRESETS.forEach { hex ->
                val swatch = parseSeedHex(hex)?.let { Color(it) } ?: Color.Gray
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(1.dp, MiuixTheme.colorScheme.outline, CircleShape)
                        .clickable { onCommit(hex) }
                )
            }
        }
    }
}

/** 关于信息行。 */
@Composable
private fun AboutLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MiuixTheme.textStyles.body1)
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

/** 系统栏样式的三个选项。 */
@Composable
private fun barStyleLabels(): List<String> = listOf(
    stringResource(R.string.bar_default),
    stringResource(R.string.bar_transparent),
    stringResource(R.string.bar_transparent_light)
)
