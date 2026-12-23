package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import com.example.data.AccentPreset
import com.example.data.AlbumArtColorExtractor
import com.example.data.AppBackgroundPreset
import com.example.data.AppLanguage
import com.example.data.LyricFontStyle
import com.example.data.MediaTrackInfo
import com.example.data.NowPlayingLayout
import com.example.data.OverlaySettings
import com.example.ui.AppStrings
import com.example.ui.OverlaySubTab
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioSliderControl
import com.example.ui.components.StudioSwitchRow
import com.example.ui.theme.LocalStudioColors
import kotlin.math.roundToInt

@Composable
fun OverlayTabScreen(
    settings: OverlaySettings,
    track: MediaTrackInfo?,
    subTab: OverlaySubTab,
    strings: AppStrings,
    onSelectSubTab: (OverlaySubTab) -> Unit,
    onToggleNowPlayingOverlay: (Boolean) -> Unit,
    onUpdateSettings: ((OverlaySettings) -> OverlaySettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val isId = settings.language == AppLanguage.ID

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = strings.tabOverlay,
            style = MaterialTheme.typography.headlineSmall,
            color = studio.textPrimary,
        )

        // Sub-tabs: Now Playing | Branding (matching screenshot 2)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SubTabChip(
                text = strings.subTabNowPlaying,
                selected = subTab == OverlaySubTab.NOW_PLAYING,
                onClick = { onSelectSubTab(OverlaySubTab.NOW_PLAYING) },
                testTag = "subtab_now_playing",
            )
            SubTabChip(
                text = strings.subTabBranding,
                selected = subTab == OverlaySubTab.BRANDING,
                onClick = { onSelectSubTab(OverlaySubTab.BRANDING) },
                testTag = "subtab_branding",
            )
        }

        if (subTab == OverlaySubTab.NOW_PLAYING) {
            SectionHeader(strings.sectionNowPlaying)
            StudioCard {
                StudioDropdown(
                    label = strings.nowPlayingLayout,
                    selectedText = if (isId) settings.nowPlayingLayout.labelId else settings.nowPlayingLayout.labelEn,
                    options = NowPlayingLayout.entries.map {
                        it to (if (isId) it.labelId else it.labelEn)
                    },
                    onSelected = { layout -> onUpdateSettings { it.copy(nowPlayingLayout = layout) } },
                    testTag = "now_playing_layout_dropdown",
                )

                Spacer(Modifier.height(14.dp))
                Text(
                    text = strings.flipLeftRight,
                    style = MaterialTheme.typography.titleSmall,
                    color = studio.textPrimary,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlipOptionButton(
                        selected = !settings.flipHorizontal,
                        isRight = false,
                        contentDescription = "Album art left",
                        onClick = { onUpdateSettings { it.copy(flipHorizontal = false) } },
                        testTag = "flip_left_button",
                    )
                    FlipOptionButton(
                        selected = settings.flipHorizontal,
                        isRight = true,
                        contentDescription = "Album art right",
                        onClick = { onUpdateSettings { it.copy(flipHorizontal = true) } },
                        testTag = "flip_right_button",
                    )
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(8.dp))

                StudioSwitchRow(
                    label = strings.showOverlayWindow,
                    checked = settings.showNowPlayingOverlay,
                    onCheckedChange = onToggleNowPlayingOverlay,
                    testTag = "show_overlay_window_switch",
                )
                StudioSwitchRow(
                    label = strings.windowClickThrough,
                    subtitle = if (settings.clickThrough) strings.clickThroughHint else strings.dragHintActive,
                    checked = settings.clickThrough,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(clickThrough = v) } },
                    testTag = "window_click_through_switch",
                )
                StudioSwitchRow(
                    label = strings.noBox,
                    checked = settings.noBox,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(noBox = v) } },
                    testTag = "no_box_switch",
                )
                StudioSwitchRow(
                    label = strings.alwaysOnTop,
                    checked = settings.alwaysOnTop,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(alwaysOnTop = v) } },
                    testTag = "always_on_top_switch",
                )
                StudioSwitchRow(
                    label = strings.floatingShortcutLabel,
                    subtitle = strings.floatingShortcutDesc,
                    checked = settings.floatingShortcutEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(floatingShortcutEnabled = v) } },
                    testTag = "floating_shortcut_switch",
                )

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(10.dp))

                StudioSliderControl(
                    label = strings.overlayOpacity,
                    value = settings.overlayOpacity,
                    valueRange = 0.35f..1.0f,
                    step = 0.05f,
                    readout = "${(settings.overlayOpacity * 100).roundToInt()}%",
                    onValueChange = { v -> onUpdateSettings { it.copy(overlayOpacity = v) } },
                    testTag = "overlay_opacity_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.overlayScale,
                    value = settings.overlayScale,
                    valueRange = 0.7f..1.4f,
                    step = 0.05f,
                    readout = "${(settings.overlayScale * 100).roundToInt()}%",
                    onValueChange = { v -> onUpdateSettings { it.copy(overlayScale = v) } },
                    testTag = "overlay_scale_slider",
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
            ) {
                TextButton(
                    onClick = { onUpdateSettings { it.withResetNowPlaying() } },
                    modifier = Modifier.testTag("reset_now_playing_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = studio.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.resetNowPlayingDefaults,
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textSecondary,
                    )
                }
            }
        } else {
            SectionHeader(strings.sectionBranding)
            StudioCard {
                Text(
                    text = strings.backgroundTheme,
                    style = MaterialTheme.typography.titleSmall,
                    color = studio.textPrimary,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppBackgroundPreset.entries.forEach { bg ->
                        val selected = settings.backgroundPreset == bg
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onUpdateSettings { it.copy(backgroundPreset = bg) } }
                                .testTag("bg_${bg.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = bg.swatchColor,
                            border = BorderStroke(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) studio.accent else studio.border,
                            ),
                        ) {
                            Text(
                                text = if (isId) bg.labelId else bg.labelEn,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (bg.isLight) Color(0xFF172130) else Color(0xFFF3F7FC),
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = strings.accentTheme,
                    style = MaterialTheme.typography.titleSmall,
                    color = studio.textPrimary,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AccentPreset.entries.forEach { preset ->
                        val selected = settings.accentPreset == preset
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onUpdateSettings { it.copy(accentPreset = preset) } }
                                .testTag("accent_${preset.name.lowercase()}"),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(preset.color)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) studio.textPrimary else studio.border,
                                        shape = CircleShape,
                                    ),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (isId) preset.labelId else preset.labelEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) studio.textPrimary else studio.textMuted,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                val previewTintArgb = remember(track?.songKey, track?.albumArt) {
                    AlbumArtColorExtractor.extractTintArgb(track)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (previewTintArgb != null) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(previewTintArgb))
                                .border(1.5.dp, studio.textPrimary, CircleShape),
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    StudioSwitchRow(
                        label = strings.albumArtTintLabel,
                        subtitle = strings.albumArtTintDesc,
                        checked = settings.albumArtTintEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(albumArtTintEnabled = v) } },
                        testTag = "album_art_tint_switch",
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(12.dp))
                StudioDropdown(
                    label = strings.lyricFontStyle,
                    selectedText = if (isId) settings.fontStyle.labelId else settings.fontStyle.labelEn,
                    options = LyricFontStyle.entries.map {
                        it to (if (isId) it.labelId else it.labelEn)
                    },
                    onSelected = { font -> onUpdateSettings { it.copy(fontStyle = font) } },
                    testTag = "font_style_dropdown",
                )

                Spacer(Modifier.height(12.dp))
                StudioSliderControl(
                    label = strings.lyricFontSize,
                    value = settings.fontSizeSp,
                    valueRange = 16f..34f,
                    step = 1f,
                    readout = "${settings.fontSizeSp.roundToInt()} sp",
                    onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v.roundToInt().toFloat()) } },
                )
                StudioSliderControl(
                    label = strings.cornerRadius,
                    value = settings.cornerRadiusDp,
                    valueRange = 4f..28f,
                    step = 2f,
                    readout = "${settings.cornerRadiusDp.roundToInt()} dp",
                    onValueChange = { v -> onUpdateSettings { it.copy(cornerRadiusDp = v.roundToInt().toFloat()) } },
                )
                StudioSliderControl(
                    label = strings.paperRoughness,
                    value = settings.paperRoughness,
                    valueRange = 0.15f..1.0f,
                    step = 0.05f,
                    readout = "${(settings.paperRoughness * 100).roundToInt()}%",
                    onValueChange = { v -> onUpdateSettings { it.copy(paperRoughness = v) } },
                )

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(8.dp))

                StudioSwitchRow(
                    label = strings.showSourceBadge,
                    checked = settings.showSourceBadge,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showSourceBadge = v) } },
                )
                StudioSwitchRow(
                    label = strings.showWatermark,
                    checked = settings.showWatermark,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(showWatermark = v) } },
                )
                if (settings.showWatermark) {
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = settings.watermarkText,
                        onValueChange = { txt ->
                            if (txt.length <= 24) onUpdateSettings { it.copy(watermarkText = txt) }
                        },
                        label = { Text(strings.watermarkText) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = studio.accent,
                            unfocusedBorderColor = studio.border,
                            focusedTextColor = studio.textPrimary,
                            unfocusedTextColor = studio.textPrimary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SubTabChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) studio.accent else studio.card,
        border = if (selected) null else BorderStroke(1.dp, studio.borderSubtle),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) studio.onAccent else studio.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun FlipOptionButton(
    selected: Boolean,
    isRight: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) studio.accent else studio.inputBg,
        border = BorderStroke(1.dp, if (selected) studio.accent else studio.border),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isRight) {
                    Icons.AutoMirrored.Rounded.FormatAlignRight
                } else {
                    Icons.AutoMirrored.Rounded.FormatAlignLeft
                },
                contentDescription = contentDescription,
                tint = if (selected) studio.onAccent else studio.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
