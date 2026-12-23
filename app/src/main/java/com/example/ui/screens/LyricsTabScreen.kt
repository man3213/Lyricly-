package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.example.data.AppLanguage
import com.example.data.DriftMotionStyle
import com.example.data.IdleMotionStyle
import com.example.data.LyricAnimationStyle
import com.example.data.LyricTextAlign
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.ui.AppStrings
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioDropdown
import com.example.ui.components.StudioSliderControl
import com.example.ui.components.StudioSwitchRow
import com.example.ui.theme.LocalStudioColors
import kotlin.math.roundToInt

@Composable
fun LyricsTabScreen(
    settings: OverlaySettings,
    track: MediaTrackInfo?,
    strings: AppStrings,
    searchQuery: String,
    onUpdateSettings: ((OverlaySettings) -> OverlaySettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val isId = settings.language == AppLanguage.ID
    val q = searchQuery.trim().lowercase()
    val matchesAnim = q.isEmpty() || "anim".contains(q) || "torn".contains(q) ||
        "motion".contains(q) || "beat".contains(q) || "word".contains(q) || "offset".contains(q) ||
        "lirik".contains(q) || "waktu".contains(q) || "kata".contains(q) || "menari".contains(q) ||
        "mesin".contains(q) || "tik".contains(q) || "typewriter".contains(q) || "delay".contains(q) ||
        "cepat".contains(q) || "lambat".contains(q) || "tempo".contains(q) || "robek".contains(q) ||
        "salju".contains(q) || "badai".contains(q) || "snow".contains(q) || "bulan".contains(q) ||
        "monster".contains(q) || "moon".contains(q) || "fantasi".contains(q)
    val matchesTilt = q.isEmpty() || "tilt".contains(q) || "3d".contains(q) ||
        "perspective".contains(q) || "miring".contains(q) || "gpu".contains(q) ||
        "kertas".contains(q) || "gepeng".contains(q) || "paper".contains(q) || "posisi".contains(q) ||
        "game".contains(q)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = strings.tabLyrics,
            style = MaterialTheme.typography.headlineSmall,
            color = studio.textPrimary,
        )

        if (matchesTilt) {
            SectionHeader(strings.quickPositionTitle)
            StudioCard {
                // Gaming touch pass-through status banner
                val safe = settings.clickThrough
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (safe) studio.successBg else studio.warningBg,
                    border = BorderStroke(1.dp, if (safe) studio.successBorder else studio.warningBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (safe) Icons.Rounded.TouchApp else Icons.Rounded.OpenWith,
                            contentDescription = null,
                            tint = if (safe) studio.successText else studio.warningText,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (safe) strings.gamingSafeNote else strings.dragHintActive,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (safe) studio.successText else studio.warningText,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Quick position anchor chips (anywhere on screen)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuickChip(strings.posTopLeft, testTag = "pos_top_left") {
                        onUpdateSettings { it.copy(lyricsXFrac = 0.24f, lyricsYFrac = 0.10f) }
                    }
                    QuickChip(strings.posTopCenter, testTag = "pos_top_center") {
                        onUpdateSettings { it.copy(lyricsXFrac = 0.50f, lyricsYFrac = 0.09f) }
                    }
                    QuickChip(strings.posTopRight, testTag = "pos_top_right") {
                        onUpdateSettings { it.copy(lyricsXFrac = 0.76f, lyricsYFrac = 0.10f) }
                    }
                    QuickChip(strings.posCenter, testTag = "pos_center") {
                        onUpdateSettings { it.copy(lyricsXFrac = 0.50f, lyricsYFrac = 0.50f) }
                    }
                    QuickChip(strings.posBottom, testTag = "pos_bottom") {
                        onUpdateSettings { it.copy(lyricsXFrac = 0.50f, lyricsYFrac = 0.86f) }
                    }
                }

                Spacer(Modifier.height(10.dp))

                StudioSliderControl(
                    label = strings.posHorizontal,
                    value = settings.lyricsXFrac * 100f,
                    valueRange = 8f..92f,
                    step = 2f,
                    readout = "${(settings.lyricsXFrac * 100f).roundToInt()}%",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(lyricsXFrac = (v / 100f).coerceIn(0.08f, 0.92f)) }
                    },
                    testTag = "lyrics_pos_x_slider",
                )
                StudioSliderControl(
                    label = strings.posVertical,
                    value = settings.lyricsYFrac * 100f,
                    valueRange = 5f..95f,
                    step = 2f,
                    readout = "${(settings.lyricsYFrac * 100f).roundToInt()}%",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(lyricsYFrac = (v / 100f).coerceIn(0.05f, 0.95f)) }
                    },
                    testTag = "lyrics_pos_y_slider",
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = strings.textAlignLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = studio.textPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LyricTextAlign.entries.forEach { align ->
                        val selected = settings.textAlign == align
                        val (label, icon) = when (align) {
                            LyricTextAlign.LEFT -> strings.alignLeft to Icons.AutoMirrored.Rounded.FormatAlignLeft
                            LyricTextAlign.CENTER -> strings.alignCenter to Icons.Rounded.FormatAlignCenter
                            LyricTextAlign.RIGHT -> strings.alignRight to Icons.AutoMirrored.Rounded.FormatAlignRight
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clickable { onUpdateSettings { it.copy(textAlign = align) } }
                                .testTag("lyric_align_${align.name.lowercase()}"),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) studio.accent else studio.inputBg,
                            border = BorderStroke(1.dp, if (selected) studio.accent else studio.border),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = label,
                                    tint = if (selected) studio.onAccent else studio.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) studio.onAccent else studio.textPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Button(
                    onClick = { onUpdateSettings { it.copy(clickThrough = !it.clickThrough) } },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (settings.clickThrough) studio.inputBg else studio.accent,
                    ),
                    border = if (settings.clickThrough) BorderStroke(1.dp, studio.border) else null,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("toggle_drag_position_button"),
                ) {
                    Icon(
                        imageVector = if (settings.clickThrough) Icons.Rounded.OpenWith else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (settings.clickThrough) studio.textPrimary else studio.onAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (settings.clickThrough) strings.dragToggleUnlock else strings.dragToggleLock,
                        color = if (settings.clickThrough) studio.textPrimary else studio.onAccent,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        if (matchesTilt) {
            StudioCard {
                Text(
                    text = strings.tilt3d,
                    style = MaterialTheme.typography.titleMedium,
                    color = studio.textPrimary,
                )
                Spacer(Modifier.height(10.dp))

                // 1-tap paper shape presets for gaming & flat-paper readability
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuickChip(strings.presetFlatTop, testTag = "preset_flat_top") {
                        onUpdateSettings { it.withFlatPaperTopPreset() }
                    }
                    QuickChip(strings.presetSlanted, testTag = "preset_slanted") {
                        onUpdateSettings { it.withSlantedPaperPreset() }
                    }
                    QuickChip(strings.presetGamingCorner, testTag = "preset_gaming_corner") {
                        onUpdateSettings { it.withGamingCornerPreset() }
                    }
                    QuickChip(strings.presetNormal, testTag = "preset_normal") {
                        onUpdateSettings { it.withResetTilt() }
                    }
                }

                Spacer(Modifier.height(12.dp))

                StudioSliderControl(
                    label = strings.paperSquashLabel,
                    value = settings.paperSquashY * 100f,
                    valueRange = 45f..120f,
                    step = 5f,
                    readout = "${(settings.paperSquashY * 100f).roundToInt()}%",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(paperSquashY = (v / 100f).coerceIn(0.45f, 1.2f)) }
                    },
                    testTag = "paper_squash_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.lyricsWidthLabel,
                    value = settings.lyricsWidthPct,
                    valueRange = 55f..140f,
                    step = 5f,
                    readout = "${settings.lyricsWidthPct.roundToInt()}%",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(lyricsWidthPct = v.roundToInt().toFloat()) }
                    },
                    testTag = "lyrics_width_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.tiltLeftRight,
                    value = settings.tiltYDeg,
                    valueRange = -72f..72f,
                    step = 2f,
                    readout = "${settings.tiltYDeg.roundToInt()}°",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(tiltYDeg = v.roundToInt().toFloat()) }
                    },
                    testTag = "tilt_y_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.tiltUpDown,
                    value = settings.tiltXDeg,
                    valueRange = -72f..72f,
                    step = 2f,
                    readout = "${settings.tiltXDeg.roundToInt()}°",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(tiltXDeg = v.roundToInt().toFloat()) }
                    },
                    testTag = "tilt_x_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.tiltRollZ,
                    value = settings.tiltZDeg,
                    valueRange = -45f..45f,
                    step = 1f,
                    readout = "${settings.tiltZDeg.roundToInt()}°",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(tiltZDeg = v.roundToInt().toFloat()) }
                    },
                    testTag = "tilt_z_slider",
                )
                Spacer(Modifier.height(4.dp))
                StudioSliderControl(
                    label = strings.perspective,
                    value = settings.perspectivePct,
                    valueRange = 20f..160f,
                    step = 5f,
                    readout = "${settings.perspectivePct.roundToInt()} %",
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(perspectivePct = v.roundToInt().toFloat()) }
                    },
                    testTag = "perspective_slider",
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.tiltStatusActive,
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { onUpdateSettings { it.withResetTilt() } },
                        modifier = Modifier.testTag("reset_tilt_button"),
                    ) {
                        Text(
                            text = strings.resetTilt,
                            style = MaterialTheme.typography.labelLarge,
                            color = studio.accentBright,
                        )
                    }
                }
            }
        }

        if (matchesAnim) {
            SectionHeader(strings.sectionAnimationTiming)
            StudioCard {
                StudioDropdown(
                    label = strings.lyricsAnimation,
                    selectedText = if (isId) settings.animationStyle.labelId else settings.animationStyle.labelEn,
                    options = LyricAnimationStyle.entries.map {
                        it to (if (isId) it.labelId else it.labelEn)
                    },
                    onSelected = { style ->
                        onUpdateSettings {
                            it.copy(
                                animationStyle = style,
                                typewriterEnabled = if (style == LyricAnimationStyle.TYPEWRITER) true else it.typewriterEnabled,
                            )
                        }
                    },
                    testTag = "lyrics_animation_dropdown",
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StudioDropdown(
                        label = strings.idleMotion,
                        selectedText = if (isId) settings.idleMotion.labelId else settings.idleMotion.labelEn,
                        options = IdleMotionStyle.entries.map {
                            it to (if (isId) it.labelId else it.labelEn)
                        },
                        onSelected = { idle -> onUpdateSettings { it.copy(idleMotion = idle) } },
                        modifier = Modifier.weight(1f),
                        testTag = "idle_motion_dropdown",
                    )
                    StudioDropdown(
                        label = strings.driftMotion,
                        selectedText = if (isId) settings.driftMotion.labelId else settings.driftMotion.labelEn,
                        options = DriftMotionStyle.entries.map {
                            it to (if (isId) it.labelId else it.labelEn)
                        },
                        onSelected = { drift -> onUpdateSettings { it.copy(driftMotion = drift) } },
                        modifier = Modifier.weight(1f),
                        testTag = "drift_motion_dropdown",
                    )
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(8.dp))

                StudioSwitchRow(
                    label = strings.tornNotes60Fps,
                    checked = settings.tornNotes60Fps,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(tornNotes60Fps = v) } },
                    testTag = "torn_notes_60fps_switch",
                )
                StudioSwitchRow(
                    label = strings.randomPosition,
                    subtitle = if (!settings.animationStyle.supportsRandomPos) strings.notAvailableForAnim else null,
                    checked = settings.randomPosition && settings.animationStyle.supportsRandomPos,
                    enabled = settings.animationStyle.supportsRandomPos,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(randomPosition = v) } },
                    testTag = "random_position_switch",
                )
                StudioSwitchRow(
                    label = strings.followBeat,
                    checked = settings.followBeat,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(followBeat = v) } },
                    testTag = "follow_beat_switch",
                )
                StudioSwitchRow(
                    label = strings.wordMode,
                    checked = settings.wordByWord || settings.singleWordOnly,
                    onCheckedChange = { v ->
                        onUpdateSettings {
                            it.copy(
                                wordByWord = v,
                                singleWordOnly = if (!v) false else it.singleWordOnly,
                            )
                        }
                    },
                    testTag = "word_mode_switch",
                )
                StudioSwitchRow(
                    label = strings.singleWordOnlyLabel,
                    subtitle = strings.singleWordOnlyDesc,
                    checked = settings.singleWordOnly,
                    onCheckedChange = { v ->
                        onUpdateSettings {
                            it.copy(
                                singleWordOnly = v,
                                wordByWord = if (v) true else it.wordByWord,
                            )
                        }
                    },
                    testTag = "single_word_only_switch",
                )
                StudioSwitchRow(
                    label = strings.typewriterToggleLabel,
                    subtitle = strings.typewriterToggleDesc,
                    checked = settings.typewriterEnabled,
                    onCheckedChange = { v ->
                        onUpdateSettings { it.copy(typewriterEnabled = v) }
                    },
                    testTag = "typewriter_mode_switch",
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = studio.borderSubtle)
                Spacer(Modifier.height(10.dp))

                // Per-Song Sync Offset (-0.2s / Reset / +0.2s)
                val activeSongKey = track?.songKey?.takeIf { it.isNotBlank() }
                val songOffset = settings.songOffsetSec(activeSongKey)
                val totalOffset = settings.effectiveOffsetSec(activeSongKey)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = studio.inputBg,
                    border = BorderStroke(1.dp, studio.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.perSongOffsetTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = studio.textPrimary,
                                )
                                Text(
                                    text = if (track != null) {
                                        if (track.artist.isNotBlank()) "${track.title} • ${track.artist}" else track.title
                                    } else {
                                        strings.perSongOffsetEmptyHint
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studio.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = String.format(java.util.Locale.US, "%+.1f %s", songOffset, strings.perSongOffsetUnit),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (kotlin.math.abs(songOffset) >= 0.01f) studio.accentBright else studio.textSecondary,
                            )
                        }
                        if (kotlin.math.abs(settings.lyricsOffsetSec) >= 0.01f && activeSongKey != null) {
                            Text(
                                text = "${strings.perSongOffsetGlobalNote}: ${String.format(java.util.Locale.US, "%+.2f %s", totalOffset, strings.perSongOffsetUnit)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = studio.textMuted,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    activeSongKey?.let { key ->
                                        onUpdateSettings { it.withSongOffset(key, it.songOffsetSec(key) - 0.2f) }
                                    }
                                },
                                enabled = activeSongKey != null,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, studio.border),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).testTag("song_offset_minus_button"),
                            ) {
                                Text("-0.2s", color = if (activeSongKey != null) studio.textPrimary else studio.textMuted)
                            }
                            OutlinedButton(
                                onClick = {
                                    activeSongKey?.let { key ->
                                        onUpdateSettings { it.withSongOffset(key, 0f) }
                                    }
                                },
                                enabled = activeSongKey != null && kotlin.math.abs(songOffset) >= 0.01f,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, studio.borderSubtle),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).testTag("song_offset_reset_button"),
                            ) {
                                Text(strings.resetShort, color = if (activeSongKey != null && kotlin.math.abs(songOffset) >= 0.01f) studio.accentBright else studio.textMuted)
                            }
                            OutlinedButton(
                                onClick = {
                                    activeSongKey?.let { key ->
                                        onUpdateSettings { it.withSongOffset(key, it.songOffsetSec(key) + 0.2f) }
                                    }
                                },
                                enabled = activeSongKey != null,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, studio.accent.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).testTag("song_offset_plus_button"),
                            ) {
                                Text("+0.2s", color = if (activeSongKey != null) studio.accentBright else studio.textMuted)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                StudioSliderControl(
                    label = strings.lyricsOffset,
                    value = settings.lyricsOffsetSec,
                    valueRange = -5f..5f,
                    step = 0.05f,
                    readout = if (settings.lyricsOffsetSec == 0f) {
                        "0.00s"
                    } else {
                        String.format(java.util.Locale.US, "%+.2fs", settings.lyricsOffsetSec)
                    },
                    onValueChange = { v ->
                        val rounded = (v * 20f).roundToInt() / 20f
                        onUpdateSettings { it.copy(lyricsOffsetSec = rounded) }
                    },
                    testTag = "lyrics_offset_slider",
                )
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = studio.inputBg,
        border = BorderStroke(1.dp, studio.border),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = studio.textPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            maxLines = 1,
        )
    }
}
