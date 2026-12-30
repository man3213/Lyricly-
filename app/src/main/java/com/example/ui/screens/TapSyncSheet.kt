package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LrcParser
import com.example.data.LyricsState
import com.example.data.LyricsSyncEngine
import com.example.data.MediaTrackInfo
import com.example.data.PlaybackStateBus
import com.example.ui.AppStrings
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TapSyncSheet(
    track: MediaTrackInfo?,
    lyricsState: LyricsState,
    currentOffsetSec: Float,
    clockPositionMs: Long,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onApplyOffset: (Float) -> Unit,
) {
    val studio = LocalStudioColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val lines = remember(track?.songKey, lyricsState.songKey, lyricsState.lines) {
        if (track != null && lyricsState.songKey == track.songKey) lyricsState.lines else emptyList()
    }

    val samples = remember { mutableStateListOf<Float>() }
    var candidateOffsetSec by remember(currentOffsetSec) {
        mutableStateOf(LyricsSyncEngine.roundOffsetSec(currentOffsetSec))
    }

    // Initialize target line to the upcoming line right after the current audio clock
    var targetIdx by remember(track?.songKey, lines.size) {
        val initialPos = track?.let { PlaybackStateBus.interpolatedPositionMs(it) } ?: clockPositionMs
        val currentIdx = if (lines.isNotEmpty()) LrcParser.findActiveLineIndex(lines, initialPos) else 0
        val nextIdx = if (lines.size > 1 && currentIdx < lines.lastIndex) currentIdx + 1 else currentIdx
        mutableIntStateOf(nextIdx.coerceIn(0, (lines.size - 1).coerceAtLeast(0)))
    }

    val pulseScale = remember { Animatable(1f) }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty() && targetIdx !in lines.indices) {
            targetIdx = 0
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = studio.panel,
        contentColor = studio.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = studio.accentBright,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = strings.tapSyncTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = studio.textPrimary,
                    )
                }
                Text(
                    text = formatOffset(candidateOffsetSec),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (abs(candidateOffsetSec) < 0.005f) studio.textMuted else studio.accentBright,
                    modifier = Modifier.testTag("tap_sync_readout"),
                )
            }

            if (track == null || lines.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = studio.card,
                    border = BorderStroke(1.dp, studio.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = studio.textMuted,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = strings.tapSyncNoTrackTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = studio.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = strings.tapSyncNoTrackDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = studio.textMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("tap_sync_close_empty"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = studio.accent,
                        contentColor = studio.onAccent,
                    ),
                ) {
                    Text(strings.offlineCancel)
                }
                return@Column
            }

            Text(
                text = strings.tapSyncSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textMuted,
                textAlign = TextAlign.Center,
            )

            // Active song header + offset direction summary
            val directionText = when {
                abs(candidateOffsetSec) < 0.005f -> strings.tapSyncNeutralLabel
                candidateOffsetSec > 0f -> "${strings.tapSyncEarlierPrefix} ${String.format(Locale.US, "%.2fs", abs(candidateOffsetSec))}"
                else -> "${strings.tapSyncLaterPrefix} ${String.format(Locale.US, "%.2fs", abs(candidateOffsetSec))}"
            }
            Text(
                text = "${track.title} • $directionText",
                style = MaterialTheme.typography.labelMedium,
                color = studio.accentBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Target lyric line card with prev/next steppers (48.dp targets)
            val safeTargetIdx = targetIdx.coerceIn(0, lines.lastIndex)
            val targetLine = lines[safeTargetIdx]
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = studio.card,
                border = BorderStroke(1.dp, studio.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { targetIdx = (safeTargetIdx - 1).coerceAtLeast(0) },
                        enabled = safeTargetIdx > 0,
                        modifier = Modifier.testTag("tap_sync_prev_line"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous line",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${strings.tapSyncTargetLabel} • ${LrcParser.formatClock(targetLine.startMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = studio.textMuted,
                        )
                        Text(
                            text = targetLine.text,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = studio.textPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { targetIdx = (safeTargetIdx + 1).coerceAtMost(lines.lastIndex) },
                        enabled = safeTargetIdx < lines.lastIndex,
                        modifier = Modifier.testTag("tap_sync_next_line"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next line",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Large tactile Tap Sync circle button using live PlaybackStateBus clock directly
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .size(136.dp)
                    .scale(pulseScale.value)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(studio.accent, studio.accent.copy(alpha = 0.72f)),
                        ),
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val liveTrack = PlaybackStateBus.liveTrack.value ?: track
                        val rawAudioPosMs = PlaybackStateBus.interpolatedPositionMs(liveTrack)
                        val computed = LyricsSyncEngine.computeTapOffsetSec(
                            targetLineStartMs = targetLine.startMs,
                            rawAudioPosMs = rawAudioPosMs,
                        )
                        samples.add(computed)
                        if (samples.size > 3) {
                            samples.removeAt(0)
                        }
                        candidateOffsetSec = LyricsSyncEngine.computeAverageTapOffsetSec(samples)
                        if (safeTargetIdx < lines.lastIndex) {
                            targetIdx = safeTargetIdx + 1
                        }
                        scope.launch {
                            pulseScale.snapTo(0.90f)
                            pulseScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 550f))
                        }
                    }
                    .testTag("tap_sync_trigger_button"),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = strings.tapSyncTapLabel,
                        tint = studio.onAccent,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = if (samples.isEmpty()) strings.tapSyncTapLabel else strings.tapSyncTapAgainLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = studio.onAccent,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Sample count + fine-tune steppers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        candidateOffsetSec = LyricsSyncEngine.roundOffsetSec(candidateOffsetSec - 0.05f)
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("tap_sync_nudge_minus"),
                ) {
                    Text("−0.05s")
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${strings.tapSyncSamplesPrefix}: ${samples.size}/3",
                    style = MaterialTheme.typography.labelMedium,
                    color = studio.textMuted,
                )
                Spacer(Modifier.width(12.dp))
                OutlinedButton(
                    onClick = {
                        candidateOffsetSec = LyricsSyncEngine.roundOffsetSec(candidateOffsetSec + 0.05f)
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("tap_sync_nudge_plus"),
                ) {
                    Text("+0.05s")
                }
            }

            // Bottom Reset / Cancel / Apply actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = {
                        samples.clear()
                        candidateOffsetSec = 0f
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tap_sync_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(strings.tapSyncReset)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tap_sync_cancel_button"),
                ) {
                    Text(strings.offlineCancel)
                }
                Button(
                    onClick = {
                        onApplyOffset(candidateOffsetSec)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = studio.accent,
                        contentColor = studio.onAccent,
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("tap_sync_apply_button"),
                ) {
                    Text(strings.tapSyncApply)
                }
            }
        }
    }
}

private fun formatOffset(sec: Float): String =
    if (abs(sec) < 0.005f) "0.00s" else String.format(Locale.US, "%+.2fs", sec)
