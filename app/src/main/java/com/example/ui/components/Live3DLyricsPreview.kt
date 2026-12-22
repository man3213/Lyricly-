package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.service.Lyrics3DOverlayView
import com.example.ui.AppStrings
import com.example.ui.theme.LocalStudioColors

/**
 * Renders the EXACT same [Lyrics3DOverlayView] used by the floating WindowManager overlay,
 * guaranteeing 100% visual, alignment, wrapping, animation, and 3D parity between Preview and Window.
 */
@Composable
fun Live3DLyricsPreview(
    settings: OverlaySettings,
    lyricsState: LyricsState,
    positionMs: Long,
    strings: AppStrings,
    modifier: Modifier = Modifier,
    track: MediaTrackInfo? = null,
) {
    val studio = LocalStudioColors.current

    // Dark translucent screen-like stage behind the floating lyrics view so white/neon/paper styles
    // look identical to how they float over Spotify, YouTube Music, or a game — even in Pearl Light theme.
    val stageBrush = if (studio.isLight) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1E293B),
                Color(0xFF0F172A),
            ),
        )
    } else {
        Brush.radialGradient(
            colors = listOf(
                studio.accent.copy(alpha = 0.22f),
                studio.bgVoid.copy(alpha = 0.55f),
            ),
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(stageBrush)
            .border(
                width = 1.dp,
                color = if (studio.isLight) Color(0x33FFFFFF) else studio.borderSubtle.copy(alpha = 0.7f),
                shape = RoundedCornerShape(14.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!settings.previewEnabled) {
            Text(
                text = strings.previewOffHint,
                style = MaterialTheme.typography.bodyMedium,
                color = if (studio.isLight) Color(0xFFCBD5E1) else studio.textMuted,
            )
            return@Box
        }

        val statusHint = when (lyricsState.status) {
            LyricsLoadStatus.LOADING -> strings.lyricsStatusLoading
            LyricsLoadStatus.NOT_FOUND -> strings.lyricsStatusNotFound
            else -> strings.waitingMusic
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> Lyrics3DOverlayView(ctx) },
            update = { view ->
                view.updateState(
                    newSettings = settings,
                    newTrack = track,
                    newLyrics = lyricsState,
                    windowControlsAlpha = false,
                    repositionMode = false,
                    previewMode = true,
                    previewPositionMs = positionMs,
                    previewMessageOverride = statusHint,
                )
            },
            onRelease = { view -> view.releaseResources() },
        )
    }
}
