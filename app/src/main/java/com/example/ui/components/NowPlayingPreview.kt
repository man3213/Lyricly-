package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LrcParser
import com.example.data.MediaTrackInfo
import com.example.data.MusicSource
import com.example.data.NowPlayingLayout
import com.example.data.OverlaySettings
import com.example.ui.AppStrings
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.YouTubeRed
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun NowPlayingPreview(
    settings: OverlaySettings,
    track: MediaTrackInfo?,
    positionMs: Long,
    strings: AppStrings,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val infinite = rememberInfiniteTransition(label = "npMotion")
    val spinDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "vinylSpin",
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotPulse",
    )

    if (!settings.previewEnabled) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = strings.previewOffHint,
                style = MaterialTheme.typography.bodyMedium,
                color = studio.textMuted,
            )
        }
        return
    }

    if (track == null) {
        Box(modifier = modifier.padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Text(
                text = strings.waitingMusic,
                style = MaterialTheme.typography.bodyMedium,
                color = studio.textMuted,
            )
        }
        return
    }

    val safeDuration = track.durationMs.coerceAtLeast(1L)
    val effectivePos = positionMs.coerceIn(0L, safeDuration)
    val progress = (effectivePos.toFloat() / safeDuration).coerceIn(0f, 1f)

    val isPill = settings.nowPlayingLayout == NowPlayingLayout.MINIMAL_PILL
    val corner = if (isPill) 999.dp else settings.cornerRadiusDp.dp
    val dotColor = when {
        !settings.showSourceBadge -> studio.accent
        track.source == MusicSource.SPOTIFY -> SpotifyGreen
        track.source == MusicSource.YOUTUBE_MUSIC -> YouTubeRed
        track.source == MusicSource.OFFLINE -> Color(0xFF38BDF8)
        else -> studio.accent
    }

    val artContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier.size(if (isPill) 42.dp else 56.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (settings.nowPlayingLayout == NowPlayingLayout.VINYL) {
                // Peeking spinning vinyl disc
                Box(
                    modifier = Modifier
                        .offset(x = if (settings.flipHorizontal) (-14).dp else 14.dp)
                        .size(48.dp)
                        .rotate(if (track.isPlaying) spinDeg else 0f)
                        .clip(CircleShape)
                        .background(Color(0xFF141112))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                    )
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(studio.accent),
                    )
                }
            }
            AlbumArtworkImage(
                bitmap = track.albumArt,
                contentDescription = track.title,
                modifier = Modifier
                    .size(if (isPill) 40.dp else 54.dp)
                    .clip(if (isPill) CircleShape else RoundedCornerShape(10.dp))
                    .border(1.dp, studio.border, if (isPill) CircleShape else RoundedCornerShape(10.dp)),
            )
        }
    }

    val infoContent: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .alpha(pulse)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (track.isLiveSession) {
                        if (settings.showSourceBadge) "${strings.liveNowPlaying} • ${track.source.displayName.uppercase()}"
                        else strings.liveNowPlaying
                    } else {
                        strings.previewNowPlaying
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.9.sp),
                    color = studio.textSecondary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = studio.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(7.dp))
            if (settings.nowPlayingLayout == NowPlayingLayout.WAVE_BAR) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(18) { i ->
                        val active = (i / 18f) <= progress
                        val h = (4f + abs(sin(spinDeg * 0.08f + i * 0.7f)) * 10f).dp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(h)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (active) studio.accent else studio.trackInactive),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(studio.trackInactive),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(studio.accent),
                    )
                }
            }
            if (!isPill) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = LrcParser.formatClock(effectivePos),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = studio.textMuted,
                    )
                    Text(
                        text = LrcParser.formatClock(safeDuration),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = studio.textMuted,
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .scale(settings.overlayScale.coerceIn(0.8f, 1.12f))
            .alpha(settings.overlayOpacity.coerceIn(0.35f, 1f)),
        contentAlignment = Alignment.Center,
    ) {
        val cardColor = if (settings.noBox) Color.Transparent else studio.cardElevated.copy(alpha = 0.94f)
        val borderStroke = if (settings.noBox) null else BorderStroke(1.dp, studio.border)
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            shape = RoundedCornerShape(corner),
            color = cardColor,
            border = borderStroke,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (settings.flipHorizontal) {
                    Box(modifier = Modifier.weight(1f)) { infoContent() }
                    Spacer(Modifier.width(18.dp))
                    artContent()
                } else {
                    artContent()
                    Spacer(Modifier.width(if (settings.nowPlayingLayout == NowPlayingLayout.VINYL) 22.dp else 14.dp))
                    Box(modifier = Modifier.weight(1f)) { infoContent() }
                }
            }
        }
    }
}
