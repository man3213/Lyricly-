package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.MediaTrackInfo
import com.example.data.MusicSource
import com.example.ui.AppStrings
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.WarningBg
import com.example.ui.theme.WarningBorder
import com.example.ui.theme.WarningText
import com.example.ui.theme.YouTubeRed
import kotlin.math.roundToInt

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = studio.card.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, studio.borderSubtle),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    val studio = LocalStudioColors.current
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = studio.textSecondary,
        modifier = modifier.padding(horizontal = 2.dp, vertical = 4.dp),
    )
}

@Composable
fun StudioSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val studio = LocalStudioColors.current
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> studio.trackInactive.copy(alpha = 0.45f)
            checked -> studio.accent
            else -> studio.trackInactive
        },
        label = "switchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "switchThumb",
    )

    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(trackColor),
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset, y = 2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            !enabled -> Color.White.copy(alpha = 0.5f)
                            checked -> studio.onAccent
                            else -> Color.White
                        }
                    ),
            )
        }
    }
}

@Composable
fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    testTag: String? = null,
) {
    val studio = LocalStudioColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) studio.textPrimary else studio.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = studio.textMuted,
                )
            }
        }
        StudioSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            testTag = testTag,
        )
    }
}

@Composable
fun <T> StudioDropdown(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val studio = LocalStudioColors.current
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = studio.textPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Box {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                    .minimumInteractiveComponentSize()
                    .clickable { expanded = true },
                shape = RoundedCornerShape(10.dp),
                color = studio.inputBg,
                border = BorderStroke(1.dp, if (expanded) studio.accent else studio.border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = selectedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = studio.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = label,
                        tint = studio.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(studio.cardElevated),
            ) {
                options.forEach { (value, text) ->
                    val isSelected = text == selectedText
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isSelected) studio.accentBright else studio.textPrimary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelected(value)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun StudioSliderControl(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    readout: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    val studio = LocalStudioColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = studio.textPrimary,
            )
            Text(
                text = readout,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = studio.textPrimary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    val next = ((value - step).coerceIn(valueRange.start, valueRange.endInclusive))
                    onValueChange((next * 100f).roundToInt() / 100f)
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Decrease $label",
                    tint = studio.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Slider(
                value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                onValueChange = onValueChange,
                valueRange = valueRange,
                modifier = Modifier
                    .weight(1f)
                    .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
                colors = SliderDefaults.colors(
                    thumbColor = studio.accent,
                    activeTrackColor = studio.accent,
                    inactiveTrackColor = studio.trackInactive,
                ),
            )
            IconButton(
                onClick = {
                    val next = ((value + step).coerceIn(valueRange.start, valueRange.endInclusive))
                    onValueChange((next * 100f).roundToInt() / 100f)
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Increase $label",
                    tint = studio.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
fun LanguageTogglePill(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = modifier.testTag("language_toggle_pill"),
        shape = RoundedCornerShape(10.dp),
        color = studio.inputBg,
        border = BorderStroke(1.dp, studio.borderSubtle),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLanguage.entries.forEach { lang ->
                val selected = language == lang
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) studio.accent else Color.Transparent)
                        .clickable { onLanguageChange(lang) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = lang.code,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) studio.onAccent else studio.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumArtworkImage(
    bitmap: Bitmap?,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Image(
            painter = painterResource(id = R.drawable.img_default_album_art),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

@Composable
fun NowPlayingControllerCard(
    track: MediaTrackInfo?,
    strings: AppStrings,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onEditLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val hasTrack = track != null
    StudioCard(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArtworkImage(
                bitmap = track?.albumArt,
                contentDescription = track?.title ?: strings.waitingMusic,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, studio.border, RoundedCornerShape(10.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: strings.waitingMusic,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (hasTrack) studio.textPrimary else studio.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (track != null) {
                        Text(
                            text = if (track.artist.isNotBlank()) "${strings.byArtistPrefix}${track.artist}" else track.source.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = studio.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        SourceBadgePill(track.source, strings)
                    } else {
                        Text(
                            text = "Spotify • YouTube Music",
                            style = MaterialTheme.typography.bodySmall,
                            color = studio.textMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPrevious,
                    enabled = hasTrack,
                    modifier = Modifier.testTag("transport_prev_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = if (hasTrack) studio.textPrimary else studio.textMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(
                    onClick = onPlayPause,
                    enabled = hasTrack,
                    modifier = Modifier.testTag("transport_play_pause_button"),
                ) {
                    Icon(
                        imageVector = if (track?.isPlaying == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (track?.isPlaying == true) "Pause" else "Play",
                        tint = if (hasTrack) studio.accentBright else studio.textMuted,
                        modifier = Modifier.size(26.dp),
                    )
                }
                IconButton(
                    onClick = onNext,
                    enabled = hasTrack,
                    modifier = Modifier.testTag("transport_next_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = if (hasTrack) studio.textPrimary else studio.textMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Button(
                onClick = onEditLyrics,
                enabled = hasTrack,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = studio.accent,
                    disabledContainerColor = studio.cardElevated,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier.testTag("edit_lyrics_button"),
            ) {
                Text(
                    text = strings.editLyrics,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasTrack) studio.onAccent else studio.textMuted,
                )
            }
        }
    }
}

@Composable
fun SourceBadgePill(source: MusicSource, strings: AppStrings) {
    val studio = LocalStudioColors.current
    val (bg, fg, label) = when (source) {
        MusicSource.SPOTIFY -> Triple(SpotifyGreen.copy(alpha = 0.16f), if (studio.isLight) Color(0xFF15803D) else SpotifyGreen, "Spotify")
        MusicSource.YOUTUBE_MUSIC -> Triple(YouTubeRed.copy(alpha = 0.16f), if (studio.isLight) Color(0xFFB91C1C) else Color(0xFFFF6B7A), "YT Music")
        MusicSource.OFFLINE -> Triple(Color(0xFF38BDF8).copy(alpha = 0.18f), if (studio.isLight) Color(0xFF0369A1) else Color(0xFF7DD3FC), "Offline")
        MusicSource.OTHER -> Triple(studio.textPrimary.copy(alpha = 0.1f), studio.textPrimary, "Live")
        MusicSource.PREVIEW -> Triple(studio.warningBg, studio.warningText, strings.samplePreviewBadge)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun SetupPermissionBanner(
    text: String,
    actionLabel: String,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onActionClick)
            .testTag("setup_permission_banner"),
        shape = RoundedCornerShape(12.dp),
        color = studio.warningBg,
        border = BorderStroke(1.dp, studio.warningBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = studio.warningText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = studio.warningText,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = studio.textPrimary,
            )
        }
    }
}
