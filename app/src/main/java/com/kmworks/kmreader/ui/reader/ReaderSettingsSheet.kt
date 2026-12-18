package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import com.kmworks.kmreader.ui.components.AppModalDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.image.upscale.UpscaleConfig
import com.kmworks.kmreader.ui.components.AppChoiceChip
import com.kmworks.kmreader.ui.components.AppDropdownField
import com.kmworks.kmreader.ui.components.AppSlider
import com.kmworks.kmreader.ui.components.AppSwitch
import com.kmworks.kmreader.ui.settings.MiuixSettingsSection
import com.kmworks.kmreader.ui.settings.MiuixSettingsSliderRow
import com.kmworks.kmreader.ui.settings.MiuixSettingsSwitchRow
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * Reader settings panel (mirrors the grouping and options of the original Views/Sheets/Divina/ReaderSettingsSheet.swift):
 * Appearance / Page Turn / Gestures / Performance / Image Processing. Every option writes directly into [DivinaSettings],
 * is persisted, and takes effect immediately.
 *
 * Differences from the original (recorded in the README differences list):
 * - Page transitions only offer "Scroll" and "Cover"; "Page Curl" is iOS PageCurl-specific and not implemented on Android
 * - Panel Mode and Live Text are not implemented per project constraints
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    settings: DivinaSettings,
    direction: ReadingDirection,
    onUpdate: ((DivinaSettings) -> DivinaSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val isWebtoon = direction == ReadingDirection.Webtoon
    // Shared with the EPUB panel; disabled instead of hidden on a device without a cutout.
    val hasDisplayCutout = rememberReaderWindowInsetsCss().hasCutout

    AppModalDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.reader_settings_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            ) {

            ReaderSettingsGroup(stringResource(R.string.reader_group_appearance)) {
            SettingsChoiceRow(
                label = stringResource(R.string.reader_background_title),
                options = ReaderBackground.entries,
                selected = settings.background,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(background = value) } },
            )
            SettingsToggleRow(stringResource(R.string.reader_show_page_number), settings.showPageNumber) { value ->
                onUpdate { it.copy(showPageNumber = value) }
            }
            SettingsToggleRow(stringResource(R.string.reader_show_page_shadow), settings.showPageShadow) { value ->
                onUpdate { it.copy(showPageShadow = value) }
            }
            SettingsToggleRow(stringResource(R.string.reader_controls_gradient), settings.controlsGradient) { value ->
                onUpdate { it.copy(controlsGradient = value) }
            }
            SettingsToggleRow(stringResource(R.string.reader_show_progress_bar), settings.showProgressBar) { value ->
                onUpdate { it.copy(showProgressBar = value) }
            }
            // Reading behavior shared by all three readers (one persisted switch per row; the
            // Reader Defaults page mirrors the same values). Kept in the appearance group because
            // both rows change what the window looks like while reading.
            }
            ReaderSettingsGroup(stringResource(R.string.reader_behavior_section)) {
            SettingsToggleRow(
                label = stringResource(R.string.reader_keep_screen_awake),
                checked = settings.keepScreenAwake,
                onCheckedChange = { value -> onUpdate { it.copy(keepScreenAwake = value) } },
            )
            SettingsToggleRow(
                label = stringResource(R.string.reader_draw_under_cutout),
                subtitle = stringResource(
                    if (hasDisplayCutout) {
                        R.string.reader_draw_under_cutout_hint
                    } else {
                        R.string.reader_no_display_cutout
                    },
                ),
                checked = settings.drawUnderCutout,
                enabled = hasDisplayCutout,
                onCheckedChange = { value -> onUpdate { it.copy(drawUnderCutout = value) } },
            )
            if (isWebtoon) {
                SettingsSliderRow(
                    label = stringResource(R.string.reader_webtoon_page_width),
                    value = settings.webtoonPageWidthPercentage,
                    valueRange = 50f..100f,
                    steps = 9,
                    display = "${settings.webtoonPageWidthPercentage.roundToInt()}%",
                    onValueChange = { value ->
                        onUpdate { it.copy(webtoonPageWidthPercentage = (value / 5f).roundToInt() * 5f) }
                    },
                )
            }

            }
            ReaderSettingsGroup(stringResource(R.string.reader_group_page_turn)) {
            if (!isWebtoon) {
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_transition_title),
                    options = PageTransitionStyle.entries,
                    selected = settings.pageTransition,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = { value -> onUpdate { it.copy(pageTransition = value) } },
                )
            }
            SettingsToggleRow(stringResource(R.string.reader_animate_tap_turns), settings.animateTapTurns) { value ->
                onUpdate { it.copy(animateTapTurns = value) }
            }
            // Volume keys turn pages instead of changing the volume; shared with the EPUB
            // readers (one persisted switch, mirroring the original volumeButtonPageTurnEnabled).
            SettingsToggleRow(
                stringResource(R.string.reader_volume_button_page_turn),
                settings.volumeButtonPageTurnEnabled,
            ) { value ->
                onUpdate { it.copy(volumeButtonPageTurnEnabled = value) }
            }
            if (settings.volumeButtonPageTurnEnabled) {
                SettingsHintText(stringResource(R.string.reader_volume_button_page_turn_hint))
            }
            SettingsChoiceRow(
                label = stringResource(R.string.reader_tap_zone_layout),
                options = TapZoneMode.entries,
                selected = settings.tapZoneMode,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(tapZoneMode = value) } },
            )
            if (!settings.tapZoneMode.isDisabled) {
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_tap_zone_inversion),
                    options = TapZoneInversion.entries,
                    selected = settings.tapZoneInversion,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = { value -> onUpdate { it.copy(tapZoneInversion = value) } },
                )
                SettingsToggleRow(stringResource(R.string.reader_show_tap_zone_hints), settings.showTapZoneHints) { value ->
                    onUpdate { it.copy(showTapZoneHints = value) }
                }
                if (isWebtoon) {
                    SettingsSliderRow(
                        label = stringResource(R.string.reader_webtoon_tap_scroll_height),
                        value = settings.webtoonTapScrollPercentage,
                        valueRange = 25f..100f,
                        steps = 14,
                        display = "${settings.webtoonTapScrollPercentage.roundToInt()}%",
                        onValueChange = { value ->
                            onUpdate { it.copy(webtoonTapScrollPercentage = (value / 5f).roundToInt() * 5f) }
                        },
                    )
                }
            }

            }
            ReaderSettingsGroup(stringResource(R.string.reader_group_gestures)) {
            SettingsChoiceRow(
                label = stringResource(R.string.reader_double_tap_action),
                options = DoubleTapZoomMode.entries,
                selected = settings.doubleTapZoomMode,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(doubleTapZoomMode = value) } },
            )
            if (settings.doubleTapZoomMode == DoubleTapZoomMode.Enabled) {
                SettingsSliderRow(
                    label = stringResource(R.string.reader_double_tap_zoom_scale),
                    value = settings.doubleTapZoomScale,
                    valueRange = 1f..8f,
                    steps = 13,
                    display = "%.1fx".format(settings.doubleTapZoomScale),
                    onValueChange = { value ->
                        onUpdate { it.copy(doubleTapZoomScale = (value * 2f).roundToInt() / 2f) }
                    },
                )
            }
            SettingsChoiceRow(
                label = stringResource(R.string.reader_long_press_action),
                options = LongPressAction.entries,
                selected = settings.longPressAction,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(longPressAction = value) } },
            )

            }
            ReaderSettingsGroup(stringResource(R.string.reader_group_performance)) {
            SettingsChoiceRow(
                label = stringResource(R.string.reader_preload_title),
                options = PreloadProfile.entries,
                selected = settings.preloadProfile,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(preloadProfile = value) } },
            )
            SettingsHintText(
                when (settings.preloadProfile) {
                    PreloadProfile.LowMemory -> stringResource(R.string.reader_preload_hint_low_memory)
                    PreloadProfile.Balanced -> stringResource(R.string.reader_preload_hint_balanced)
                    PreloadProfile.FastPageTurns -> stringResource(R.string.reader_preload_hint_fast_page_turns)
                },
            )

            }
            ReaderSettingsGroup(stringResource(R.string.reader_group_image_processing)) {
            SettingsChoiceRow(
                label = stringResource(R.string.reader_crop_title),
                options = BorderCropMode.entries,
                selected = settings.borderCrop,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(borderCrop = value) } },
            )
            SettingsHintText(stringResource(R.string.reader_crop_hint))
            SettingsChoiceRow(
                label = stringResource(R.string.reader_upscale_title),
                options = UpscaleMode.entries,
                selected = settings.upscale.mode,
                optionLabel = { stringResource(it.labelRes) },
                onSelect = { value -> onUpdate { it.copy(upscale = it.upscale.copy(mode = value)) } },
            )
            if (settings.upscale.mode != UpscaleMode.Off) {
                if (settings.upscale.mode == UpscaleMode.Auto) {
                    // Same control the iOS sheet shows below its mode picker: 1.00...1.50 in 0.01 steps.
                    SettingsSliderRow(
                        label = stringResource(R.string.reader_upscale_auto_scale_title),
                        value = settings.upscale.autoTriggerScale,
                        valueRange = UpscaleConfig.MIN_AUTO_TRIGGER_SCALE..UpscaleConfig.MAX_AUTO_TRIGGER_SCALE,
                        steps = 49,
                        display = "%.2fx".format(settings.upscale.autoTriggerScale),
                        onValueChange = { value ->
                            onUpdate {
                                it.copy(
                                    upscale = it.upscale.copy(
                                        autoTriggerScale = (value * 100f).roundToInt() / 100f,
                                    ),
                                )
                            }
                        },
                    )
                    SettingsHintText(stringResource(R.string.reader_upscale_auto_scale_hint))
                }
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_upscale_denoise_title),
                    options = DenoiseLevel.entries,
                    selected = settings.upscale.denoise,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = { value -> onUpdate { it.copy(upscale = it.upscale.copy(denoise = value)) } },
                )
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_upscale_precision_title),
                    options = UpscalePrecision.entries,
                    selected = settings.upscale.precision,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = { value -> onUpdate { it.copy(upscale = it.upscale.copy(precision = value)) } },
                )
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_upscale_preprocessing_title),
                    options = UpscalePreprocessingMode.entries,
                    selected = settings.upscale.preprocessingMode,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = { value ->
                        onUpdate { it.copy(upscale = it.upscale.copy(preprocessingMode = value)) }
                    },
                )
                SettingsHintText(stringResource(R.string.reader_upscale_preprocessing_hint))
                SettingsChoiceRow(
                    label = stringResource(R.string.reader_upscale_preload_ahead_title),
                    options = (0..UpscaleSettings.MAX_PRELOAD_AHEAD).toList(),
                    selected = settings.upscale.preloadAhead,
                    optionLabel = { value ->
                        if (value == 0) {
                            stringResource(R.string.reader_upscale_preload_ahead_off)
                        } else {
                            value.toString()
                        }
                    },
                    onSelect = { value ->
                        onUpdate { it.copy(upscale = it.upscale.copy(preloadAhead = value)) }
                    },
                )
                SettingsHintText(stringResource(R.string.reader_upscale_preload_ahead_hint))
                SettingsHintText(stringResource(R.string.reader_upscale_hint))
            }
            }
            }
        }
    }
}

@Composable
private fun ReaderSettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSettingsSection(
            title = title,
            modifier = Modifier.padding(bottom = 12.dp),
            content = content,
        )
    } else {
        Column {
            SettingsGroupTitle(title)
            content()
        }
    }
}

@Composable
private fun SettingsGroupTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsHintText(text: String) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
        )
        return
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingsChoiceRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Column(
        modifier = if (miuix) {
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
        } else {
            Modifier.padding(vertical = 6.dp)
        },
    ) {
        if (miuix) {
            MiuixText(label, style = MiuixTheme.textStyles.main)
        } else {
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
        if (miuix) {
            AppDropdownField(
                selectedLabel = optionLabel(selected),
                options = options.map { it to optionLabel(it) },
                onSelect = onSelect,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
            return
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                AppChoiceChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = optionLabel(option),
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSettingsSwitchRow(
            title = label,
            checked = checked,
            onCheckedChange = onCheckedChange,
            subtitle = subtitle,
            icon = null,
            enabled = enabled,
        )
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AppSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    display: String,
    onValueChange: (Float) -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSettingsSliderRow(
            title = label,
            value = value,
            valueRange = valueRange,
            steps = steps,
            valueLabel = display,
            onValueChange = onValueChange,
        )
        return
    }
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                display,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AppSlider(value = value, onValueChange = onValueChange, valueRange = valueRange, steps = steps)
    }
}
