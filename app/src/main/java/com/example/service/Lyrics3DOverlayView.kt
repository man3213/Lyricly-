package com.example.service

import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.DemoCatalog
import com.example.data.DriftMotionStyle
import com.example.data.IdleMotionStyle
import com.example.data.LrcParser
import com.example.data.LyricAnimationStyle
import com.example.data.LyricFontStyle
import com.example.data.LyricLine
import com.example.data.LyricTextAlign
import com.example.data.LyricWord
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.data.PlaybackStateBus
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Single source-of-truth GPU-accelerated 3D / flat-paper lyrics renderer.
 * Used identically inside BOTH the floating WindowManager overlay AND the in-app Preview
 * so preview and floating window match 100% pixel-for-pixel.
 */
class Lyrics3DOverlayView(context: Context) : View(context) {

    private var settings: OverlaySettings = OverlaySettings()
    private var liveTrack: MediaTrackInfo? = null
    private var lyricsState: LyricsState = LyricsState()
    private var windowControlsAlpha: Boolean = false
    private var repositionMode: Boolean = false
    private var previewMode: Boolean = false
    private var previewPositionMs: Long = 0L
    private var previewMessageOverride: String? = null

    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(145, 0, 0, 0)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guideBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(215, 255, 82, 82)
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val guideFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, 20, 12, 14)
    }
    private val guideRect = RectF()
    private val paperPath = Path()
    private val cachedTypefaces = mutableMapOf<LyricFontStyle, Typeface>()
    private val startTimeMs = SystemClock.elapsedRealtime()
    private var lastFrameDrawMs = 0L

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun updateState(
        newSettings: OverlaySettings,
        newTrack: MediaTrackInfo?,
        newLyrics: LyricsState,
        windowControlsAlpha: Boolean = false,
        repositionMode: Boolean = false,
        previewMode: Boolean = false,
        previewPositionMs: Long = 0L,
        previewMessageOverride: String? = null,
    ) {
        settings = newSettings
        liveTrack = newTrack
        lyricsState = newLyrics
        this.windowControlsAlpha = windowControlsAlpha
        this.repositionMode = repositionMode
        this.previewMode = previewMode
        this.previewPositionMs = previewPositionMs
        this.previewMessageOverride = previewMessageOverride
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val density = resources.displayMetrics.density
        val nowElapsed = SystemClock.elapsedRealtime()
        val elapsedSec = (nowElapsed - startTimeMs) / 1000f

        if (repositionMode && !previewMode) {
            guideRect.set(4f * density, 4f * density, width - 4f * density, height - 4f * density)
            canvas.drawRoundRect(guideRect, 14f * density, 14f * density, guideFillPaint)
            canvas.drawRoundRect(guideRect, 14f * density, 14f * density, guideBorderPaint)
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10f * density
            textPaint.color = Color.argb(235, 255, 214, 214)
            canvas.drawText("⇄ GESER POSISI LIRIK", width / 2f, 16f * density, textPaint)
        }

        val currentLive = liveTrack
        val isLive = currentLive != null && currentLive.isLiveSession
        val track = currentLive ?: if (settings.demoWhenIdle || repositionMode || previewMode) {
            DemoCatalog.sampleTrack()
        } else {
            null
        }

        val lines: List<LyricLine> = when {
            previewMode -> lyricsState.lines
            isLive -> {
                // NEVER fall back to demo/sample lyrics while a live track is active!
                if (lyricsState.songKey == currentLive!!.songKey && lyricsState.lines.isNotEmpty()) {
                    lyricsState.lines
                } else {
                    emptyList()
                }
            }
            settings.demoWhenIdle || repositionMode -> {
                if (lyricsState.songKey == DemoCatalog.sampleTrack().songKey && lyricsState.lines.isNotEmpty()) {
                    lyricsState.lines
                } else {
                    DemoCatalog.sampleLyricsState().lines
                }
            }
            else -> emptyList()
        }

        val baseAlpha = if (windowControlsAlpha && !previewMode) {
            255
        } else {
            (settings.overlayOpacity * 255f).toInt().coerceIn(40, 255)
        }
        val accentColor = settings.accentPreset.argb

        if (lines.isEmpty()) {
            val statusSub = previewMessageOverride ?: when {
                lyricsState.status == LyricsLoadStatus.LOADING -> "♪ Mencari lirik…"
                lyricsState.status == LyricsLoadStatus.NOT_FOUND -> "Lirik belum ditemukan"
                else -> "Putar musik"
            }
            if (previewMode || (isLive && (lyricsState.status == LyricsLoadStatus.LOADING || repositionMode))) {
                drawStatusPill(canvas, track?.title ?: "Lyricly", statusSub, density, baseAlpha, accentColor)
            }
            if (!previewMode) scheduleNextFrame(nowElapsed, isPlaying = false)
            return
        }

        val rawPosMs = when {
            previewMode -> previewPositionMs
            track != null && track.isLiveSession -> PlaybackStateBus.interpolatedPositionMs(track)
            else -> (nowElapsed - startTimeMs) % 44_000L
        }
        val effectivePosMs = (rawPosMs + (settings.lyricsOffsetSec * 1000f).toLong()).coerceAtLeast(0L)
        // Small look-ahead for word-level reveals so words pop instantaneously on the beat with zero lag.
        val revealPosMs = effectivePosMs + WORD_REVEAL_LOOKAHEAD_MS

        val activeIdx = LrcParser.findActiveLineIndex(lines, effectivePosMs).coerceIn(0, lines.lastIndex)
        val activeLine = lines[activeIdx]
        val lineEndMs = activeLine.words.lastOrNull()?.endMs
            ?: lines.getOrNull(activeIdx + 1)?.startMs
            ?: (activeLine.startMs + 3_500L)
        val lineDurationMs = (lineEndMs - activeLine.startMs).coerceAtLeast(800L)
        val lineProgress = ((effectivePosMs - activeLine.startMs).toFloat() / lineDurationMs)
            .coerceIn(0f, 1f)

        val idleBobY: Float
        val idleSwayDeg: Float
        val idleScale: Float
        when (settings.idleMotion) {
            IdleMotionStyle.OFF -> {
                idleBobY = 0f; idleSwayDeg = 0f; idleScale = 1f
            }
            IdleMotionStyle.GENTLE_SWAY -> {
                idleBobY = sin(elapsedSec * 1.3f) * 3.5f * density
                idleSwayDeg = sin(elapsedSec * 1.0f) * 4f
                idleScale = 1f
            }
            IdleMotionStyle.BREATHING -> {
                idleBobY = 0f
                idleSwayDeg = 0f
                idleScale = 1f + sin(elapsedSec * 1.9f) * 0.048f
            }
            IdleMotionStyle.FLOATING -> {
                idleBobY = sin(elapsedSec * 1.7f) * 7f * density
                idleSwayDeg = sin(elapsedSec * 0.9f) * 2.5f
                idleScale = 1f + sin(elapsedSec * 0.85f) * 0.02f
            }
        }

        val driftX: Float
        val driftY: Float
        when (settings.driftMotion) {
            DriftMotionStyle.OFF -> {
                driftX = 0f; driftY = 0f
            }
            DriftMotionStyle.HORIZONTAL -> {
                driftX = sin(elapsedSec * 0.7f) * 14f * density
                driftY = 0f
            }
            DriftMotionStyle.DIAGONAL -> {
                driftX = sin(elapsedSec * 0.65f) * 12f * density
                driftY = sin(elapsedSec * 0.65f + 0.8f) * 7f * density
            }
            DriftMotionStyle.VERTICAL -> {
                driftX = 0f
                driftY = sin(elapsedSec * 0.75f) * 8f * density
            }
        }

        val beatPulse = if (settings.followBeat && (track?.isPlaying != false)) {
            val beatPhase = (effectivePosMs % 520L) / 520f
            val env = (1f - beatPhase).coerceIn(0f, 1f)
            1f + env * env * 0.075f
        } else {
            1f
        }

        val cx = width / 2f + driftX
        val cy = height / 2f + idleBobY + driftY + (if (repositionMode && !previewMode) 6f * density else 0f)

        // Exact same 3D camera transform + roll Z + flat-paper vertical compression in preview & overlay
        val perspectiveScale = (settings.perspectivePct / 100f).coerceIn(0.25f, 1.8f)
        val cameraDist = (16f - (perspectiveScale * 7.5f)).coerceIn(3.5f, 20f)
        canvas.save()
        camera.save()
        camera.setLocation(0f, 0f, -cameraDist)
        camera.rotateX(settings.tiltXDeg.coerceIn(-72f, 72f))
        camera.rotateY((settings.tiltYDeg + idleSwayDeg).coerceIn(-72f, 72f))
        camera.rotateZ(settings.tiltZDeg.coerceIn(-45f, 45f))
        camera.getMatrix(cameraMatrix)
        camera.restore()

        cameraMatrix.preTranslate(-cx, -cy)
        cameraMatrix.postTranslate(cx, cy)
        canvas.concat(cameraMatrix)

        val previewScaleBoost = if (previewMode) {
            settings.overlayScale.coerceIn(0.60f, 1.25f)
        } else {
            1f
        }
        val totalScaleX = idleScale * beatPulse * previewScaleBoost
        val totalScaleY = totalScaleX * settings.paperSquashY.coerceIn(0.45f, 1.2f)
        canvas.scale(totalScaleX, totalScaleY, cx, cy)

        val useNonLatinFallback = containsNonLatinScript(activeLine.text)
        val typeface = if (useNonLatinFallback) {
            Typeface.DEFAULT_BOLD
        } else {
            getTypeface(settings.fontStyle)
        }
        textPaint.typeface = typeface
        glowPaint.typeface = typeface

        val align = settings.textAlign
        val paintAlign = toPaintAlign(align)
        textPaint.textAlign = paintAlign
        glowPaint.textAlign = paintAlign

        val baseContentW = (width * 0.90f).coerceAtLeast(120f * density)
        val maxContentW = if (previewMode) {
            val widthFactor = (settings.lyricsWidthPct / 100f).coerceIn(0.55f, 1.0f)
            (baseContentW * widthFactor).coerceAtLeast(120f * density)
        } else {
            baseContentW
        }

        val renderedBottomY: Float = when (settings.animationStyle) {
            LyricAnimationStyle.TORN_NOTES -> {
                drawTornNotes(canvas, activeLine, revealPosMs, cx, cy, density, baseAlpha, maxContentW, align)
            }
            LyricAnimationStyle.NEON_POP -> {
                drawNeonPop(canvas, activeLine, revealPosMs, cx, cy, density, accentColor, baseAlpha, maxContentW, align)
            }
            LyricAnimationStyle.TYPEWRITER -> {
                drawTypewriter(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, useNonLatinFallback, align)
            }
            LyricAnimationStyle.BOUNCE_WAVE -> {
                drawBounceWave(canvas, activeLine, revealPosMs, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, align)
            }
            LyricAnimationStyle.VINYL_SPIN -> {
                drawVinylFlip(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, maxContentW, align)
            }
            LyricAnimationStyle.GLITCH_CUT -> {
                drawGlitchCut(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, align)
            }
            LyricAnimationStyle.FLOAT_FADE -> {
                drawFloatFade(canvas, activeLine, revealPosMs, cx, cy, density, accentColor, baseAlpha, maxContentW, align)
            }
        }

        if (settings.showWatermark && settings.watermarkText.isNotBlank()) {
            textPaint.textSize = 9.5f * density
            textPaint.textAlign = paintAlign
            textPaint.color = Color.argb((baseAlpha * 0.62f).toInt(), 255, 255, 255)
            textPaint.letterSpacing = 0.14f
            val wmX = anchorX(cx, maxContentW, align)
            canvas.drawText(settings.watermarkText.uppercase(), wmX, renderedBottomY + 14f * density, textPaint)
            textPaint.letterSpacing = 0f
        }

        canvas.restore()

        val shouldAnimate = (track?.isPlaying != false) ||
            settings.idleMotion != IdleMotionStyle.OFF ||
            settings.driftMotion != DriftMotionStyle.OFF ||
            repositionMode
        if (!previewMode || shouldAnimate) {
            scheduleNextFrame(nowElapsed, isPlaying = shouldAnimate)
        }
    }

    private fun drawStatusPill(
        canvas: Canvas,
        title: String,
        subtitle: String,
        density: Float,
        baseAlpha: Int,
        accentColor: Int,
    ) {
        val cx = width / 2f
        val cy = height / 2f
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 11.5f * density
        val maxW = width * 0.85f
        val shortTitle = ellipsizeToWidth(title, textPaint, maxW - 28f * density)
        val w = maxOf(textPaint.measureText(shortTitle), textPaint.measureText(subtitle)) + 28f * density
        val h = 42f * density
        guideRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        paperPaint.color = Color.argb((baseAlpha * 0.78f).toInt(), 22, 16, 20)
        canvas.drawRoundRect(guideRect, 12f * density, 12f * density, paperPaint)
        textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
        canvas.drawText(shortTitle, cx, cy - 3f * density, textPaint)
        textPaint.textSize = 9.5f * density
        textPaint.color = accentColor
        textPaint.alpha = baseAlpha
        canvas.drawText(subtitle, cx, cy + 12f * density, textPaint)
    }

    private fun drawTornNotes(
        canvas: Canvas,
        line: LyricLine,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val words = if (line.words.isNotEmpty()) line.words else {
            val fallbackWords = line.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                .map { LyricWord(it, line.startMs, line.startMs + 2_000L) }
            if (fallbackWords.isEmpty()) return cy
            fallbackWords
        }

        val maxShow = if (settings.wordByWord) {
            val activeW = words.indexOfLast { it.startMs <= revealPosMs }.coerceAtLeast(0)
            activeW + 1
        } else {
            words.size
        }

        val visibleText = words.take(maxShow.coerceAtMost(words.size)).joinToString(" ") { it.text }
        val fontSizePx = fitFontSizeForHeight(
            text = visibleText,
            baseSizePx = settings.fontSizeSp * density,
            maxWidth = maxContentW - 28f * density,
            maxHeight = (height * 0.82f).coerceAtLeast(70f * density),
            maxLines = 5,
            rowGapPx = 4f * density,
            rowPadYPx = 5f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.textAlign = Paint.Align.CENTER

        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent
        val wrappedLines = wrapTextToWidthComplete(visibleText, textPaint, maxContentW - 26f * density, maxLines = 5)
        val rowGap = 4f * density
        val padY = 4.5f * density
        val stripH = textHeight + padY * 2f
        val totalHeight = wrappedLines.size * stripH + (wrappedLines.size - 1) * rowGap
        var curY = cy - totalHeight / 2f + stripH / 2f

        wrappedLines.forEachIndexed { rowIdx, joined ->
            val textW = textPaint.measureText(joined)
            val padX = 12f * density
            val stripW = (textW + padX * 2f).coerceAtMost(maxContentW)
            val seed = (line.startMs.toInt() * 31) + (rowIdx * 997) + joined.hashCode()
            val rng = Random(seed)
            val jitterDeg = (rng.nextFloat() * 6f - 3f)
            val shiftX = if (align == LyricTextAlign.CENTER) (rng.nextFloat() * 10f - 5f) * density else 0f
            val stripCenterX = stripCenterX(cx, maxContentW, stripW, align) + shiftX

            canvas.save()
            canvas.translate(stripCenterX, curY)
            canvas.rotate(jitterDeg)

            buildTornRectPath(
                paperPath,
                -stripW / 2f,
                -stripH / 2f,
                stripW / 2f,
                stripH / 2f,
                settings.paperRoughness * 4f * density,
                rng,
            )

            canvas.save()
            canvas.translate(2.5f * density, 4f * density)
            shadowPaint.alpha = (baseAlpha * 0.52f).toInt()
            canvas.drawPath(paperPath, shadowPaint)
            canvas.restore()

            val isLatestRow = rowIdx == wrappedLines.lastIndex
            val paperAlpha = if (isLatestRow) baseAlpha else (baseAlpha * 0.93f).toInt()
            paperPaint.color = Color.argb(paperAlpha, 246, 242, 236)
            canvas.drawPath(paperPath, paperPaint)

            textPaint.color = Color.argb(paperAlpha, 20, 17, 17)
            val baseline = -(fm.ascent + fm.descent) / 2f
            canvas.drawText(joined, 0f, baseline, textPaint)
            canvas.restore()

            curY += stripH + rowGap
        }
        return cy + totalHeight / 2f
    }

    private fun drawNeonPop(
        canvas: Canvas,
        line: LyricLine,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val text = if (settings.wordByWord && line.words.isNotEmpty()) {
            val activeW = line.words.indexOfLast { it.startMs <= revealPosMs }.coerceAtLeast(0)
            line.words.take(activeW + 1).joinToString(" ") { it.text }.ifEmpty { line.text }
        } else {
            line.text
        }
        val fontSizePx = fitFontSizeForHeight(
            text = text,
            baseSizePx = settings.fontSizeSp * 1.04f * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.84f).coerceAtLeast(70f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 3f * density,
        )
        textPaint.textSize = fontSizePx
        glowPaint.textSize = fontSizePx
        val paintAlign = toPaintAlign(align)
        textPaint.textAlign = paintAlign
        glowPaint.textAlign = paintAlign

        val rows = wrapTextToWidthComplete(text, textPaint, maxContentW, maxLines = 5)
        val lineH = fontSizePx * 1.24f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + fontSizePx * 0.92f
        val x = anchorX(cx, maxContentW, align)

        glowPaint.color = accentColor
        glowPaint.alpha = (baseAlpha * 0.78f).toInt()
        glowPaint.setShadowLayer(18f * density, 0f, 0f, accentColor)
        rows.forEachIndexed { idx, row ->
            canvas.drawText(row, x, startY + idx * lineH, glowPaint)
        }
        glowPaint.clearShadowLayer()

        textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
        rows.forEachIndexed { idx, row ->
            canvas.drawText(row, x, startY + idx * lineH, textPaint)
        }
        return cy + totalH / 2f
    }

    private fun drawTypewriter(
        canvas: Canvas,
        line: LyricLine,
        progress: Float,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
        useNonLatinFallback: Boolean,
        align: LyricTextAlign,
    ): Float {
        // Finish typing quickly so the full lyric line is always completely visible before the next line!
        val count = (line.text.length * (progress * 1.45f).coerceIn(0.15f, 1f)).toInt()
        val shown = line.text.take(count)
        val cursor = if (((elapsedSec * 3f).toInt() % 2) == 0) "_" else ""
        textPaint.typeface = if (useNonLatinFallback) {
            Typeface.DEFAULT_BOLD
        } else {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
        }
        val fontSizePx = fitFontSizeForHeight(
            text = line.text,
            baseSizePx = settings.fontSizeSp * 0.9f * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 2f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.textAlign = toPaintAlign(align)
        textPaint.color = Color.argb(baseAlpha, 250, 246, 246)

        val rows = wrapTextToWidthComplete(shown + cursor, textPaint, maxContentW, maxLines = 5)
        val lineH = fontSizePx * 1.24f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + fontSizePx * 0.92f
        val x = anchorX(cx, maxContentW, align)
        rows.forEachIndexed { idx, row ->
            canvas.drawText(row, x, startY + idx * lineH, textPaint)
        }

        val maxRowW = (rows.maxOfOrNull { textPaint.measureText(it) } ?: 28f * density)
            .coerceIn(28f * density, maxContentW)
        val barTop = cy + totalH / 2f + 4f * density
        val barLeft = when (align) {
            LyricTextAlign.LEFT -> cx - maxContentW / 2f
            LyricTextAlign.CENTER -> cx - maxRowW / 2f
            LyricTextAlign.RIGHT -> cx + maxContentW / 2f - maxRowW
        }
        paperPaint.color = accentColor
        paperPaint.alpha = baseAlpha
        canvas.drawRoundRect(barLeft, barTop, barLeft + maxRowW, barTop + 3f * density, 2f * density, 2f * density, paperPaint)
        return barTop + 4f * density
    }

    private fun drawBounceWave(
        canvas: Canvas,
        line: LyricLine,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val words = if (line.words.isNotEmpty()) line.words else {
            line.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                .map { LyricWord(it, line.startMs, line.startMs + 2_000L) }
        }
        if (words.isEmpty()) return cy

        val fontSizePx = fitFontSizeForHeight(
            text = line.text,
            baseSizePx = (settings.fontSizeSp * 0.96f * density),
            maxWidth = maxContentW,
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 4f * density,
            rowPadYPx = 4f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.textAlign = Paint.Align.LEFT
        val spaceW = textPaint.measureText(" ")
        val rows = wrapWordsIntoRows(words, textPaint, maxContentW, spaceW, maxLines = 5)
        val lineH = fontSizePx * 1.32f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + fontSizePx * 0.9f

        var globalWordIdx = 0
        rows.forEachIndexed { rIdx, rowWords ->
            val rowW = rowWords.sumOf { textPaint.measureText(it.text).toDouble() }.toFloat() +
                spaceW * (rowWords.size - 1).coerceAtLeast(0)
            var x = when (align) {
                LyricTextAlign.LEFT -> cx - maxContentW / 2f
                LyricTextAlign.CENTER -> cx - rowW / 2f
                LyricTextAlign.RIGHT -> cx + maxContentW / 2f - rowW
            }
            val baseY = startY + rIdx * lineH
            rowWords.forEach { word ->
                val active = revealPosMs in word.startMs..word.endMs
                val waveY = sin(elapsedSec * 5f + globalWordIdx * 0.9f) * (if (active) 7.5f else 2.8f) * density
                textPaint.color = if (active) accentColor else Color.argb((baseAlpha * 0.94f).toInt(), 255, 255, 255)
                canvas.drawText(word.text, x, baseY + waveY, textPaint)
                x += textPaint.measureText(word.text) + spaceW
                globalWordIdx++
            }
        }
        return cy + totalH / 2f
    }

    private fun drawVinylFlip(
        canvas: Canvas,
        line: LyricLine,
        progress: Float,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val flipAngle = (1f - (progress * 5f).coerceIn(0f, 1f)) * 38f
        val fontSizePx = fitFontSizeForHeight(
            text = line.text,
            baseSizePx = settings.fontSizeSp * 0.96f * density,
            maxWidth = maxContentW - 34f * density,
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 4f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.textAlign = toPaintAlign(align)

        val rows = wrapTextToWidthComplete(line.text, textPaint, maxContentW - 34f * density, maxLines = 5)
        val maxRowW = rows.maxOfOrNull { textPaint.measureText(it) } ?: 60f * density
        val tw = (maxRowW + 30f * density).coerceAtMost(maxContentW)
        val lineH = fontSizePx * 1.24f
        val th = (rows.size * lineH + 18f * density)
        val cardCenterX = stripCenterX(cx, maxContentW, tw, align)

        canvas.save()
        canvas.translate(cardCenterX, cy)
        canvas.rotate(flipAngle * 0.12f)
        paperPaint.color = Color.argb((baseAlpha * 0.86f).toInt(), 18, 13, 16)
        canvas.drawRoundRect(-tw / 2f, -th / 2f, tw / 2f, th / 2f, 12f * density, 12f * density, paperPaint)

        paperPaint.color = accentColor
        paperPaint.alpha = baseAlpha
        if (align == LyricTextAlign.RIGHT) {
            canvas.drawRoundRect(tw / 2f - 5f * density, -th / 2f, tw / 2f, th / 2f, 4f * density, 4f * density, paperPaint)
        } else {
            canvas.drawRoundRect(-tw / 2f, -th / 2f, -tw / 2f + 5f * density, th / 2f, 4f * density, 4f * density, paperPaint)
        }

        textPaint.color = Color.argb(baseAlpha, 252, 248, 248)
        val startY = -((rows.size - 1) * lineH) / 2f + fontSizePx * 0.34f
        val innerX = when (align) {
            LyricTextAlign.LEFT -> -tw / 2f + 16f * density
            LyricTextAlign.CENTER -> 0f
            LyricTextAlign.RIGHT -> tw / 2f - 16f * density
        }
        rows.forEachIndexed { idx, row ->
            canvas.drawText(row, innerX, startY + idx * lineH, textPaint)
        }
        canvas.restore()
        return cy + th / 2f
    }

    private fun drawGlitchCut(
        canvas: Canvas,
        line: LyricLine,
        progress: Float,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val fontSizePx = fitFontSizeForHeight(
            text = line.text,
            baseSizePx = settings.fontSizeSp * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.82f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 2f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.textAlign = toPaintAlign(align)
        val rows = wrapTextToWidthComplete(line.text, textPaint, maxContentW, maxLines = 5)
        val lineH = fontSizePx * 1.22f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + fontSizePx * 0.9f
        val x = anchorX(cx, maxContentW, align)
        val jitter = if (sin(elapsedSec * 19f) > 0.72f || progress < 0.12f) 4f * density else 1.2f * density

        rows.forEachIndexed { idx, row ->
            val y = startY + idx * lineH
            textPaint.color = Color.argb((baseAlpha * 0.65f).toInt(), 0, 230, 255)
            canvas.drawText(row, x - jitter, y, textPaint)
            textPaint.color = accentColor
            textPaint.alpha = (baseAlpha * 0.65f).toInt()
            canvas.drawText(row, x + jitter, y + 1.5f * density, textPaint)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            canvas.drawText(row, x, y, textPaint)
        }
        return cy + totalH / 2f
    }

    private fun drawFloatFade(
        canvas: Canvas,
        line: LyricLine,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
    ): Float {
        val fontSizePx = fitFontSizeForHeight(
            text = line.text,
            baseSizePx = settings.fontSizeSp * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.84f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 2f * density,
        )
        textPaint.textSize = fontSizePx
        textPaint.setShadowLayer(8f * density, 0f, 2f * density, Color.argb(175, 0, 0, 0))

        val words = line.words
        if (!settings.wordByWord || words.isEmpty()) {
            textPaint.textAlign = toPaintAlign(align)
            val rows = wrapTextToWidthComplete(line.text, textPaint, maxContentW, maxLines = 5)
            val lineH = fontSizePx * 1.24f
            val totalH = rows.size * lineH
            val startY = cy - totalH / 2f + fontSizePx * 0.9f
            val x = anchorX(cx, maxContentW, align)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            rows.forEachIndexed { idx, row ->
                canvas.drawText(row, x, startY + idx * lineH, textPaint)
            }
            textPaint.clearShadowLayer()
            return cy + totalH / 2f
        }

        textPaint.textAlign = Paint.Align.LEFT
        val spaceW = textPaint.measureText(" ")
        val rows = wrapWordsIntoRows(words, textPaint, maxContentW, spaceW, maxLines = 5)
        val lineH = fontSizePx * 1.26f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + fontSizePx * 0.9f

        rows.forEachIndexed { rIdx, rowWords ->
            val rowW = rowWords.sumOf { textPaint.measureText(it.text).toDouble() }.toFloat() +
                spaceW * (rowWords.size - 1).coerceAtLeast(0)
            var x = when (align) {
                LyricTextAlign.LEFT -> cx - maxContentW / 2f
                LyricTextAlign.CENTER -> cx - rowW / 2f
                LyricTextAlign.RIGHT -> cx + maxContentW / 2f - rowW
            }
            val y = startY + rIdx * lineH
            rowWords.forEach { w ->
                val passed = revealPosMs >= w.startMs
                val active = revealPosMs in w.startMs..w.endMs
                textPaint.color = when {
                    active -> accentColor
                    passed -> Color.argb(baseAlpha, 255, 255, 255)
                    else -> Color.argb((baseAlpha * 0.45f).toInt(), 255, 255, 255)
                }
                canvas.drawText(w.text, x, y, textPaint)
                x += textPaint.measureText(w.text) + spaceW
            }
        }
        textPaint.clearShadowLayer()
        return cy + totalH / 2f
    }

    private fun toPaintAlign(align: LyricTextAlign): Paint.Align = when (align) {
        LyricTextAlign.LEFT -> Paint.Align.LEFT
        LyricTextAlign.CENTER -> Paint.Align.CENTER
        LyricTextAlign.RIGHT -> Paint.Align.RIGHT
    }

    private fun anchorX(cx: Float, maxContentW: Float, align: LyricTextAlign): Float = when (align) {
        LyricTextAlign.LEFT -> cx - maxContentW / 2f
        LyricTextAlign.CENTER -> cx
        LyricTextAlign.RIGHT -> cx + maxContentW / 2f
    }

    private fun stripCenterX(cx: Float, maxContentW: Float, stripW: Float, align: LyricTextAlign): Float = when (align) {
        LyricTextAlign.LEFT -> cx - maxContentW / 2f + stripW / 2f
        LyricTextAlign.CENTER -> cx
        LyricTextAlign.RIGHT -> cx + maxContentW / 2f - stripW / 2f
    }

    /**
     * Dynamically scales font size slightly down ONLY when a very long lyric line
     * would otherwise exceed the available height, guaranteeing zero dropped words.
     */
    private fun fitFontSizeForHeight(
        text: String,
        baseSizePx: Float,
        maxWidth: Float,
        maxHeight: Float,
        maxLines: Int,
        rowGapPx: Float,
        rowPadYPx: Float,
    ): Float {
        var size = baseSizePx.coerceAtLeast(11f * resources.displayMetrics.density)
        val minSize = (11f * resources.displayMetrics.density).coerceAtMost(size)
        repeat(6) {
            textPaint.textSize = size
            val rows = wrapTextToWidthComplete(text, textPaint, maxWidth, maxLines = maxLines + 2)
            val estRowH = size * 1.24f + rowPadYPx * 2f
            val totalH = rows.size * estRowH + (rows.size - 1).coerceAtLeast(0) * rowGapPx
            if (rows.size <= maxLines && totalH <= maxHeight) {
                return size
            }
            size = (size * 0.88f).coerceAtLeast(minSize)
            if (size <= minSize) return minSize
        }
        return size
    }

    /**
     * Wraps text cleanly WITHOUT EVER dropping trailing words.
     */
    private fun wrapTextToWidthComplete(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int = 5,
    ): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (paint.measureText(clean) <= maxWidth) return listOf(clean)

        val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
        // Handle CJK/Thai/no-space long strings gracefully without dropping characters
        if (words.size <= 1) {
            val out = mutableListOf<String>()
            var cur = StringBuilder()
            for (ch in clean) {
                val cand = cur.toString() + ch
                if (cur.isNotEmpty() && paint.measureText(cand) > maxWidth && out.size < maxLines - 1) {
                    out.add(cur.toString())
                    cur = StringBuilder(ch.toString())
                } else {
                    cur.append(ch)
                }
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
            return out
        }

        val lines = mutableListOf<String>()
        var current = ""
        for (i in words.indices) {
            val word = words[i]
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                if (lines.size >= maxLines - 1) {
                    // Keep ALL remaining words on the last line instead of dropping them!
                    current = candidate
                } else {
                    lines.add(current)
                    current = word
                }
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current)
        }
        return lines.ifEmpty { listOf(clean) }
    }

    private fun wrapWordsIntoRows(
        words: List<LyricWord>,
        paint: Paint,
        maxWidth: Float,
        spaceW: Float,
        maxLines: Int = 5,
    ): List<List<LyricWord>> {
        if (words.isEmpty()) return emptyList()
        val rows = mutableListOf<MutableList<LyricWord>>()
        var curRow = mutableListOf<LyricWord>()
        var curW = 0f

        for (w in words) {
            val ww = paint.measureText(w.text)
            val nextW = if (curRow.isEmpty()) ww else curW + spaceW + ww
            if (curRow.isNotEmpty() && nextW > maxWidth && rows.size < maxLines - 1) {
                rows.add(curRow)
                curRow = mutableListOf(w)
                curW = ww
            } else {
                curRow.add(w)
                curW = nextW
            }
        }
        if (curRow.isNotEmpty()) rows.add(curRow)
        return rows
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun containsNonLatinScript(text: String): Boolean {
        return text.any { ch ->
            val code = ch.code
            code > 0x058F && (
                code in 0x0600..0x06FF ||
                    code in 0x0900..0x0D7F ||
                    code in 0x0E00..0x0E7F ||
                    code in 0x1100..0x11FF ||
                    code in 0x3040..0x30FF ||
                    code in 0x3400..0x9FFF ||
                    code in 0xAC00..0xD7AF
                )
        }
    }

    private fun buildTornRectPath(
        path: Path,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rough: Float,
        rng: Random,
    ) {
        path.reset()
        val step = 14f.coerceAtLeast(abs(right - left) / 14f)
        path.moveTo(left, top + rng.nextFloat() * rough)
        var x = left + step
        while (x < right) {
            path.lineTo(x, top + (rng.nextFloat() - 0.5f) * rough * 1.3f)
            x += step
        }
        path.lineTo(right, top + rng.nextFloat() * rough)
        var y = top + (bottom - top) / 3f
        while (y < bottom) {
            path.lineTo(right + (rng.nextFloat() - 0.5f) * rough * 1.4f, y)
            y += (bottom - top) / 3f
        }
        path.lineTo(right, bottom - rng.nextFloat() * rough)
        x = right - step
        while (x > left) {
            path.lineTo(x, bottom + (rng.nextFloat() - 0.5f) * rough * 1.4f)
            x -= step
        }
        path.lineTo(left, bottom - rng.nextFloat() * rough)
        y = bottom - (bottom - top) / 3f
        while (y > top) {
            path.lineTo(left + (rng.nextFloat() - 0.5f) * rough * 1.4f, y)
            y -= (bottom - top) / 3f
        }
        path.close()
    }

    private fun getTypeface(style: LyricFontStyle): Typeface {
        return cachedTypefaces.getOrPut(style) {
            val resId = when (style) {
                LyricFontStyle.MARKER_NOTE -> R.font.permanent_marker
                LyricFontStyle.MODERN_DISPLAY -> R.font.space_grotesk
                LyricFontStyle.EDITORIAL_SANS -> R.font.plus_jakarta_sans
                LyricFontStyle.MONO_TYPE -> R.font.jetbrains_mono
                LyricFontStyle.EXPRESSIVE_BOLD -> R.font.syne
            }
            ResourcesCompat.getFont(context, resId) ?: Typeface.DEFAULT_BOLD
        }
    }

    private fun scheduleNextFrame(nowElapsed: Long, isPlaying: Boolean) {
        if (settings.tornNotes60Fps && isPlaying) {
            // Direct VSYNC scheduling for zero-delay 60/90/120Hz responsiveness
            lastFrameDrawMs = nowElapsed
            postInvalidateOnAnimation()
            return
        }
        val targetInterval = when {
            !isPlaying && !repositionMode -> 160L
            else -> 33L
        }
        val elapsed = nowElapsed - lastFrameDrawMs
        lastFrameDrawMs = nowElapsed
        if (elapsed < targetInterval) {
            postInvalidateDelayed(targetInterval - elapsed)
        } else {
            postInvalidateOnAnimation()
        }
    }

    companion object {
        private const val WORD_REVEAL_LOOKAHEAD_MS = 70L
    }
}
