package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DriftMotionStyle
import com.example.data.IdleMotionStyle
import com.example.data.LrcParser
import com.example.data.LyricAnimationStyle
import com.example.data.LyricFontStyle
import com.example.data.LyricWord
import com.example.data.LyricsState
import com.example.data.OverlaySettings
import com.example.ui.AppStrings
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.PaperInk
import com.example.ui.theme.PaperShadow
import com.example.ui.theme.PaperWhite
import com.example.ui.theme.PermanentMarker
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.SpaceGrotesk
import com.example.ui.theme.SyneFont
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun Live3DLyricsPreview(
    settings: OverlaySettings,
    lyricsState: LyricsState,
    positionMs: Long,
    strings: AppStrings,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val density = LocalDensity.current.density

    val infiniteTransition = rememberInfiniteTransition(label = "previewMotion")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )

    val effectivePosMs = (positionMs + (settings.lyricsOffsetSec * 1000f).toLong()).coerceAtLeast(0L)
    val lines = lyricsState.lines
    val activeIdx = remember(lines, effectivePosMs) {
        LrcParser.findActiveLineIndex(lines, effectivePosMs)
    }
    val activeLine = lines.getOrNull(activeIdx)

    val idleBobY = when (settings.idleMotion) {
        IdleMotionStyle.OFF -> 0f
        IdleMotionStyle.GENTLE_SWAY -> sin(phase * 1.1f) * 5f
        IdleMotionStyle.BREATHING -> 0f
        IdleMotionStyle.FLOATING -> sin(phase * 1.5f) * 11f
    }
    val idleSwayY = when (settings.idleMotion) {
        IdleMotionStyle.GENTLE_SWAY -> sin(phase) * 5f
        IdleMotionStyle.FLOATING -> sin(phase * 0.9f) * 3f
        else -> 0f
    }
    val idleScale = if (settings.idleMotion == IdleMotionStyle.BREATHING) {
        1f + sin(phase * 1.8f) * 0.055f
    } else {
        1f
    }

    val driftX = when (settings.driftMotion) {
        DriftMotionStyle.HORIZONTAL -> sin(phase * 0.8f) * 18f
        DriftMotionStyle.DIAGONAL -> sin(phase * 0.7f) * 15f
        else -> 0f
    }
    val driftY = when (settings.driftMotion) {
        DriftMotionStyle.VERTICAL -> sin(phase * 0.8f) * 12f
        DriftMotionStyle.DIAGONAL -> sin(phase * 0.7f + 0.8f) * 10f
        else -> 0f
    }

    val beatPulse = if (settings.followBeat) {
        val beatPhase = (effectivePosMs % 520L) / 520f
        val env = (1f - beatPhase).coerceIn(0f, 1f)
        1f + env * env * 0.09f
    } else {
        1f
    }

    val fontFamily: FontFamily = when (settings.fontStyle) {
        LyricFontStyle.MARKER_NOTE -> PermanentMarker
        LyricFontStyle.MODERN_DISPLAY -> SpaceGrotesk
        LyricFontStyle.EDITORIAL_SANS -> PlusJakartaSans
        LyricFontStyle.MONO_TYPE -> JetBrainsMono
        LyricFontStyle.EXPRESSIVE_BOLD -> SyneFont
    }

    // Map Perspective % (20..150) to Compose cameraDistance
    val perspectiveNorm = (settings.perspectivePct / 100f).coerceIn(0.25f, 1.5f)
    val cameraDistance = ((16f - perspectiveNorm * 7f) * density).coerceIn(4f * density, 20f * density)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        studio.accent.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!settings.previewEnabled) {
            Text(
                text = strings.previewOffHint,
                style = MaterialTheme.typography.bodyMedium,
                color = studio.textMuted,
            )
            return@Box
        }

        if (activeLine == null) {
            val message = when (lyricsState.status) {
                com.example.data.LyricsLoadStatus.LOADING -> strings.lyricsStatusLoading
                com.example.data.LyricsLoadStatus.NOT_FOUND -> strings.lyricsStatusNotFound
                else -> strings.waitingMusic
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = studio.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
            return@Box
        }

        // True GPU 3D & flat-paper tilted lyrics stage!
        val widthFraction = (settings.lyricsWidthPct / 100f).coerceIn(0.5f, 1.0f)
        Box(
            modifier = Modifier
                .fillMaxWidth(widthFraction)
                .offset { IntOffset(driftX.roundToInt(), (idleBobY + driftY).roundToInt()) }
                .graphicsLayer {
                    this.rotationY = settings.tiltYDeg + idleSwayY
                    this.rotationX = settings.tiltXDeg
                    this.rotationZ = settings.tiltZDeg
                    this.cameraDistance = cameraDistance
                    val s = settings.overlayScale.coerceIn(0.65f, 1.35f) * idleScale * beatPulse
                    this.scaleX = s
                    this.scaleY = s * settings.paperSquashY.coerceIn(0.45f, 1.2f)
                    this.transformOrigin = TransformOrigin.Center
                    this.alpha = settings.overlayOpacity.coerceIn(0.35f, 1f)
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (settings.animationStyle) {
                LyricAnimationStyle.TORN_NOTES -> {
                    TornNotesStage(
                        words = activeLine.words,
                        lineSeed = activeLine.startMs,
                        effectivePosMs = effectivePosMs,
                        wordByWord = settings.wordByWord,
                        fontFamily = fontFamily,
                        fontSizeSp = settings.fontSizeSp.coerceIn(16f, 34f),
                        roughness = settings.paperRoughness,
                    )
                }
                LyricAnimationStyle.NEON_POP -> {
                    val shown = if (settings.wordByWord) {
                        activeLine.words.filter { it.startMs <= effectivePosMs }
                            .joinToString(" ") { it.text }
                            .ifEmpty { activeLine.text }
                    } else {
                        activeLine.text
                    }
                    Text(
                        text = shown,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = settings.fontSizeSp.coerceIn(16f, 30f).sp,
                        color = studio.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .background(studio.accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                LyricAnimationStyle.TYPEWRITER -> {
                    val lineDuration = activeLine.words.lastOrNull()?.endMs?.minus(activeLine.startMs) ?: 3000L
                    val progress = ((effectivePosMs - activeLine.startMs).toFloat() / lineDuration.coerceAtLeast(1L))
                        .coerceIn(0.1f, 1f)
                    val shown = activeLine.text.take((activeLine.text.length * progress * 1.15f).toInt())
                    val blink = if (sin(phase * 6f) > 0f) "_" else " "
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = shown + blink,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                            fontSize = (settings.fontSizeSp * 0.85f).coerceIn(14f, 24f).sp,
                            color = studio.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.5f)
                                .height(3.dp)
                                .background(studio.accent, RoundedCornerShape(2.dp)),
                        )
                    }
                }
                LyricAnimationStyle.BOUNCE_WAVE -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        activeLine.words.take(5).forEachIndexed { idx, w ->
                            val isActive = effectivePosMs in w.startMs..w.endMs
                            val bob = sin(phase * 3f + idx * 0.85f) * (if (isActive) 8f else 3f)
                            Text(
                                text = w.text,
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = (settings.fontSizeSp * 0.88f).coerceIn(15f, 26f).sp,
                                color = if (isActive) studio.accentBright else studio.textPrimary,
                                modifier = Modifier.offset { IntOffset(0, bob.roundToInt()) },
                            )
                        }
                    }
                }
                LyricAnimationStyle.VINYL_SPIN -> {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xD9160E0F))
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .background(studio.accent, RoundedCornerShape(3.dp))
                                    .height(26.dp)
                                    .padding(horizontal = 2.dp),
                            )
                            Text(
                                text = activeLine.text,
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = (settings.fontSizeSp * 0.85f).coerceIn(15f, 26f).sp,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                LyricAnimationStyle.GLITCH_CUT -> {
                    val jitter = if (sin(phase * 8f) > 0.65f) 4f else 1.5f
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = activeLine.text,
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = (settings.fontSizeSp * 0.9f).coerceIn(15f, 28f).sp,
                            color = Color(0xFF00E5FF).copy(alpha = 0.72f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.offset { IntOffset(-jitter.roundToInt(), 0) },
                        )
                        Text(
                            text = activeLine.text,
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = (settings.fontSizeSp * 0.9f).coerceIn(15f, 28f).sp,
                            color = studio.accent.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.offset { IntOffset(jitter.roundToInt(), 2) },
                        )
                        Text(
                            text = activeLine.text,
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = (settings.fontSizeSp * 0.9f).coerceIn(15f, 28f).sp,
                            color = studio.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                LyricAnimationStyle.FLOAT_FADE -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        activeLine.words.take(6).forEach { w ->
                            val isActive = effectivePosMs in w.startMs..w.endMs
                            val passed = effectivePosMs >= w.startMs
                            Text(
                                text = w.text,
                                fontFamily = fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = (settings.fontSizeSp * 0.88f).coerceIn(15f, 26f).sp,
                                color = when {
                                    isActive -> studio.accentBright
                                    passed -> studio.textPrimary
                                    else -> studio.textMuted.copy(alpha = 0.6f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TornNotesStage(
    words: List<LyricWord>,
    lineSeed: Long,
    effectivePosMs: Long,
    wordByWord: Boolean,
    fontFamily: FontFamily,
    fontSizeSp: Float,
    roughness: Float,
) {
    if (words.isEmpty()) return
    val visible = if (wordByWord) {
        val activeW = words.indexOfLast { it.startMs <= effectivePosMs }.coerceAtLeast(0)
        words.take((activeW + 1).coerceAtMost(words.size))
    } else {
        words
    }

    // Group into 2-3 playful stacked torn-paper strips just like Screenshot 1
    val rows = remember(visible) {
        if (visible.size <= 2) {
            listOf(visible)
        } else {
            val result = mutableListOf<List<LyricWord>>()
            var idx = 0
            while (idx < visible.size) {
                val chunk = if (visible.size - idx == 3 && result.isEmpty()) 1 else 2
                val end = (idx + chunk).coerceAtMost(visible.size)
                result.add(visible.subList(idx, end))
                idx = end
            }
            result.take(3)
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((-2).dp),
    ) {
        rows.forEachIndexed { rowIdx, rowWords ->
            val joined = rowWords.joinToString(" ") { it.text }
            val seed = (lineSeed.toInt() * 31) + (rowIdx * 997) + joined.hashCode()
            val rng = remember(seed) { Random(seed) }
            val angle = remember(seed) { (rng.nextFloat() * 9f - 4.5f) }
            val shiftX = remember(seed) { (rng.nextFloat() * 14f - 7f) }
            val isLatest = rowIdx == rows.lastIndex

            Box(
                modifier = Modifier
                    .offset { IntOffset(shiftX.roundToInt(), 0) }
                    .rotate(angle)
                    .alpha(if (isLatest) 1f else 0.94f)
                    .drawBehind {
                        val path = Path()
                        val r = roughness.coerceIn(0.15f, 1.0f) * 5.dp.toPx()
                        val edgeRng = Random(seed + 7)
                        val w = size.width
                        val h = size.height
                        val step = (w / 14f).coerceAtLeast(10f)
                        path.moveTo(0f, edgeRng.nextFloat() * r)
                        var x = step
                        while (x < w) {
                            path.lineTo(x, (edgeRng.nextFloat() - 0.5f) * r * 1.4f)
                            x += step
                        }
                        path.lineTo(w, edgeRng.nextFloat() * r)
                        path.lineTo(w + (edgeRng.nextFloat() - 0.5f) * r, h * 0.5f)
                        path.lineTo(w, h - edgeRng.nextFloat() * r)
                        x = w - step
                        while (x > 0f) {
                            path.lineTo(x, h + (edgeRng.nextFloat() - 0.5f) * r * 1.4f)
                            x -= step
                        }
                        path.lineTo(0f, h - edgeRng.nextFloat() * r)
                        path.lineTo((edgeRng.nextFloat() - 0.5f) * r, h * 0.5f)
                        path.close()

                        // Soft drop shadow
                        translate(left = 3.dp.toPx(), top = 5.dp.toPx()) {
                            drawPath(path = path, color = PaperShadow)
                        }
                        // Torn white paper note
                        drawPath(path = path, color = PaperWhite)
                    }
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = joined,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = (fontSizeSp * (if (isLatest) 1f else 0.9f)).sp,
                    color = PaperInk,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
