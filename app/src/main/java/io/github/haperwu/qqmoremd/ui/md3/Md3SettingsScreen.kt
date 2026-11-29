@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.haperwu.qqmoremd.ui.md3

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlin.math.roundToInt

/**
 * Material 3 风格的设置界面。
 *
 * 所有控件都直接读写 [MqSettingsState]，顶部的「切换界面」按钮在 MD3 / Miuix 之间切换。
 */
@Composable
fun Md3SettingsScreen() {
    val values by MqSettingsState.values.collectAsState()
    val uiStyle by UiThemeState.style.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                actions = {
                    TextButton(onClick = { UiThemeState.toggle() }) {
                        Text(stringResource(R.string.action_switch_ui))
                    }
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
            SettingsSection(stringResource(R.string.section_basic)) {
                SwitchRow(
                    title = stringResource(R.string.label_enabled),
                    summary = stringResource(
                        if (values.mqBool(MqConfig.KEY_ENABLED, true)) R.string.hint_enabled_on
                        else R.string.hint_enabled_off
                    ),
                    checked = values.mqBool(MqConfig.KEY_ENABLED, true),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_ENABLED, it) }
                )
                SettingsDivider()
                DropdownRow(
                    title = stringResource(R.string.label_ui_style),
                    summary = stringResource(R.string.hint_ui_style),
                    items = listOf(
                        stringResource(R.string.ui_style_material),
                        stringResource(R.string.ui_style_miuix)
                    ),
                    selectedIndex = if (uiStyle == UiStyle.MATERIAL) 0 else 1,
                    onSelected = { index ->
                        UiThemeState.set(if (index == 0) UiStyle.MATERIAL else UiStyle.MIUIX)
                    }
                )
            }

            /* ---------------------------------------------- 配色 */
            SettingsSection(stringResource(R.string.section_color)) {
                DropdownRow(
                    title = stringResource(R.string.label_color_mode),
                    summary = stringResource(R.string.hint_color_mode),
                    items = listOf(
                        stringResource(R.string.color_mode_system),
                        stringResource(R.string.color_mode_light),
                        stringResource(R.string.color_mode_dark)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_COLOR_MODE, MqConfig.COLOR_MODE_SYSTEM),
                    onSelected = { MqSettingsState.setInt(MqConfig.KEY_COLOR_MODE, it) }
                )
                SettingsDivider()
                SwitchRow(
                    title = stringResource(R.string.label_dynamic_color),
                    summary = stringResource(R.string.hint_dynamic_color),
                    checked = values.mqBool(MqConfig.KEY_DYNAMIC_COLOR, true),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_DYNAMIC_COLOR, it) }
                )
                SettingsDivider()
                DropdownRow(
                    title = stringResource(R.string.label_palette_style),
                    summary = stringResource(R.string.hint_palette_style),
                    items = listOf(
                        stringResource(R.string.palette_tonal_spot),
                        stringResource(R.string.palette_vibrant),
                        stringResource(R.string.palette_expressive),
                        stringResource(R.string.palette_content),
                        stringResource(R.string.palette_fruit_salad),
                        stringResource(R.string.palette_neutral)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_PALETTE_STYLE, MqConfig.PALETTE_TONAL_SPOT),
                    onSelected = { MqSettingsState.setInt(MqConfig.KEY_PALETTE_STYLE, it) }
                )
                SettingsDivider()
                SeedColorRow(
                    current = values.mqString(MqConfig.KEY_SEED_COLOR, DEFAULT_SEED_HEX),
                    onCommit = { MqSettingsState.setString(MqConfig.KEY_SEED_COLOR, it) }
                )
            }

            /* ---------------------------------------------- 外观 */
            SettingsSection(stringResource(R.string.section_appearance)) {
                DropdownRow(
                    title = stringResource(R.string.label_skin_level),
                    summary = stringResource(R.string.hint_skin_level),
                    items = listOf(
                        stringResource(R.string.skin_off),
                        stringResource(R.string.skin_basic),
                        stringResource(R.string.skin_full)
                    ),
                    selectedIndex = values.mqInt(MqConfig.KEY_SKIN_LEVEL, MqConfig.SKIN_FULL),
                    onSelected = { MqSettingsState.setInt(MqConfig.KEY_SKIN_LEVEL, it) }
                )
                SettingsDivider()
                val corner = values.mqInt(MqConfig.KEY_CORNER_RADIUS, 16)
                SliderRow(
                    title = stringResource(R.string.label_corner_radius),
                    summary = stringResource(R.string.hint_corner_radius),
                    value = corner.toFloat(),
                    valueRange = 0f..28f,
                    steps = 6,
                    valueText = stringResource(R.string.corner_radius_value, corner),
                    onValueChange = { raw ->
                        val snapped = ((raw / 4f).roundToInt() * 4).coerceIn(0, 28)
                        if (snapped != corner) MqSettingsState.setInt(MqConfig.KEY_CORNER_RADIUS, snapped)
                    }
                )
            }

            /* ---------------------------------------------- 系统栏 */
            SettingsSection(stringResource(R.string.section_system_bars)) {
                DropdownRow(
                    title = stringResource(R.string.label_status_bar),
                    summary = stringResource(R.string.hint_status_bar),
                    items = barStyleLabels(),
                    selectedIndex = values.mqInt(MqConfig.KEY_STATUS_BAR, MqConfig.BAR_TRANSPARENT),
                    onSelected = { MqSettingsState.setInt(MqConfig.KEY_STATUS_BAR, it) }
                )
                SettingsDivider()
                DropdownRow(
                    title = stringResource(R.string.label_nav_bar),
                    summary = stringResource(R.string.hint_nav_bar),
                    items = barStyleLabels(),
                    selectedIndex = values.mqInt(MqConfig.KEY_NAV_BAR, MqConfig.BAR_TRANSPARENT),
                    onSelected = { MqSettingsState.setInt(MqConfig.KEY_NAV_BAR, it) }
                )
            }

            /* ---------------------------------------------- 高级 */
            SettingsSection(stringResource(R.string.section_advanced)) {
                SwitchRow(
                    title = stringResource(R.string.label_force_dark_text),
                    summary = stringResource(R.string.hint_force_dark_text),
                    checked = values.mqBool(MqConfig.KEY_FORCE_DARK_TEXT, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_FORCE_DARK_TEXT, it) }
                )
                SettingsDivider()
                SwitchRow(
                    title = stringResource(R.string.label_overlay),
                    summary = stringResource(R.string.hint_overlay),
                    checked = values.mqBool(MqConfig.KEY_OVERLAY_ENABLED, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_OVERLAY_ENABLED, it) }
                )
                SettingsDivider()
                SwitchRow(
                    title = stringResource(R.string.label_log),
                    summary = stringResource(R.string.hint_log),
                    checked = values.mqBool(MqConfig.KEY_LOG, false),
                    onCheckedChange = { MqSettingsState.setBool(MqConfig.KEY_LOG, it) }
                )
            }

            /* ---------------------------------------------- 关于 */
            SettingsSection(stringResource(R.string.section_about)) {
                AboutRow(
                    title = stringResource(R.string.about_module_label),
                    value = stringResource(R.string.app_name)
                )
                SettingsDivider()
                AboutRow(
                    title = stringResource(R.string.about_version_label),
                    value = stringResource(R.string.about_version, BuildConfig.VERSION_NAME)
                )
                SettingsDivider()
                AboutRow(
                    title = stringResource(R.string.about_target_qq_label),
                    value = stringResource(R.string.about_target_qq)
                )
                SettingsDivider()
                Text(
                    text = stringResource(R.string.about_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                Text(
                    text = stringResource(R.string.about_restart_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)
                )
            }
        }
    }
}

/* ------------------------------------------------------------------------------------ *
 * 基础组件
 * ------------------------------------------------------------------------------------ */

/** 带小标题的卡片分组。 */
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        content()
    }
}

/** 分组内的分隔线。 */
@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/** 开关行。 */
// MD3 1.5 新的 Expressive ListItem / Slider 签名会改变行高与间距，
// 这里保留旧签名以维持既有排版。
@Suppress("DEPRECATION")
@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

/** 下拉选择行。 */
// MD3 1.5 新的 Expressive ListItem / Slider 签名会改变行高与间距，
// 这里保留旧签名以维持既有排版。
@Suppress("DEPRECATION")
@Composable
private fun DropdownRow(
    title: String,
    summary: String,
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(summary) },
            trailingContent = { Text(items.getOrNull(selectedIndex) ?: "") },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            items.forEachIndexed { index, item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        expanded = false
                        onSelected(index)
                    }
                )
            }
        }
    }
}

/** 滑块行。 */
// MD3 1.5 新的 Expressive ListItem / Slider 签名会改变行高与间距，
// 这里保留旧签名以维持既有排版。
@Suppress("DEPRECATION")
@Composable
private fun SliderRow(
    title: String,
    summary: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(summary) },
            trailingContent = { Text(valueText) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
    }
}

/** 关于信息行。 */
// MD3 1.5 新的 Expressive ListItem / Slider 签名会改变行高与间距，
// 这里保留旧签名以维持既有排版。
@Suppress("DEPRECATION")
@Composable
private fun AboutRow(title: String, value: String) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(value) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

/**
 * 种子色输入：Hex 文本框 + 一排预设色块。
 *
 * 输入非法时不写入配置（保留上一个有效值），只在行内给出错误提示。
 */
@Composable
private fun SeedColorRow(
    current: String,
    onCommit: (String) -> Unit
) {
    var text by remember(current) { mutableStateOf(current) }
    var invalid by remember { mutableStateOf(false) }

    LaunchedEffect(current) { invalid = false }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                text = input
                if (parseSeedHex(input) != null) {
                    invalid = false
                    onCommit(normalizeSeedHex(input))
                } else {
                    invalid = true
                }
            },
            label = { Text(stringResource(R.string.seed_color_label)) },
            isError = invalid,
            supportingText = if (invalid) {
                {
                    Text(
                        text = stringResource(R.string.seed_color_error),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.seed_color_presets),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { onCommit(hex) }
                )
            }
        }
    }
}

/** 系统栏样式的三个选项。 */
@Composable
private fun barStyleLabels(): List<String> = listOf(
    stringResource(R.string.bar_default),
    stringResource(R.string.bar_transparent),
    stringResource(R.string.bar_transparent_light)
)
