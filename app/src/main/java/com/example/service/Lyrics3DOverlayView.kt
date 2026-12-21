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
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.data.OverlaySettings
import com.example.data.PlaybackStateBus
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class Lyrics3DOverlayView(context: Context) : View(context) {

    private var settings: OverlaySettings = OverlaySettings()
    private var liveTrack: MediaTrackInfo? = null
    private var lyricsState: LyricsState = LyricsState()
    private var windowControlsAlpha: Boolean = false
    private var repositionMode: Boolean = false

    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(145, 0, 0, 0)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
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
    ) {
        settings = newSettings
        liveTrack = newTrack
        lyricsState = newLyrics
        this.windowControlsAlpha = windowControlsAlpha
        this.repositionMode = repositionMode
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val nowElapsed = SystemClock.elapsedRealtime()
        val elapsedSec = (nowElapsed - startTimeMs) / 1000f

        if (repositionMode) {
            guideRect.set(4f * density, 4f * density, width - 4f * density, height - 4f * density)
            canvas.drawRoundRect(guideRect, 14f * density, 14f * density, guideFillPaint)
            canvas.drawRoundRect(guideRect, 14f * density, 14f * density, guideBorderPaint)
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 10f * density
            textPaint.color = Color.argb(235, 255, 214, 214)
            canvas.drawText("⇄ GESER POSISI LIRIK", width / 2f, 16f * density, textPaint)
        }

        val currentLive = liveTrack
        val isLive = currentLive != null && currentLive.isLiveSession
        val track = currentLive ?: if (settings.demoWhenIdle || repositionMode) DemoCatalog.sampleTrack() else null

        // NEVER fall back to demo/sample lyrics while a live track is active!
        val lines: List<LyricLine> = if (isLive) {
            if (lyricsState.songKey == currentLive!!.songKey && lyricsState.lines.isNotEmpty()) {
                lyricsState.lines
            } else {
                emptyList()
            }
        } else if (settings.demoWhenIdle || repositionMode) {
            if (lyricsState.songKey == DemoCatalog.sampleTrack().songKey && lyricsState.lines.isNotEmpty()) {
                lyricsState.lines
            } else {
                DemoCatalog.sampleLyricsState().lines
            }
        } else {
            emptyList()
        }

        val baseAlpha = if (windowControlsAlpha) {
            255
        } else {
            (settings.overlayOpacity * 255f).toInt().coerceIn(40, 255)
        }
        val accentColor = settings.accentPreset.argb

        if (lines.isEmpty()) {
            if (isLive && (lyricsState.status == LyricsLoadStatus.LOADING || repositionMode)) {
                drawStatusPill(canvas, currentLive!!.title, "♪ Mencari lirik…", density, baseAlpha, accentColor)
            } else if (isLive && repositionMode) {
                drawStatusPill(canvas, currentLive!!.title, "Lirik belum tersedia", density, baseAlpha, accentColor)
            }
            scheduleNextFrame(nowElapsed, isPlaying = false)
            return
        }

        val rawPosMs = when {
            track != null && track.isLiveSession -> PlaybackStateBus.interpolatedPositionMs(track)
            else -> (nowElapsed - startTimeMs) % 44_000L
        }
        val effectivePosMs = (rawPosMs + (settings.lyricsOffsetSec * 1000f).toLong()).coerceAtLeast(0L)

        val activeIdx = LrcParser.findActiveLineIndex(lines, effectivePosMs).coerceIn(0, lines.lastIndex)
        val activeLine = lines[activeIdx]
        val lineProgress = if (activeLine.words.isNotEmpty()) {
            val end = activeLine.words.last().endMs.coerceAtLeast(activeLine.startMs + 1000L)
            ((effectivePosMs - activeLine.startMs).toFloat() / (end - activeLine.startMs).coerceAtLeast(1L))
                .coerceIn(0f, 1f)
        } else {
            0.5f
        }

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
        val cy = height / 2f + idleBobY + driftY + (if (repositionMode) 6f * density else 0f)

        // Apply flexible 3D perspective + roll Z + flat-paper vertical compression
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

        val totalScaleX = idleScale * beatPulse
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

        val maxContentW = (width * 0.88f).coerceAtLeast(100f * density)

        when (settings.animationStyle) {
            LyricAnimationStyle.TORN_NOTES -> {
                drawTornNotes(canvas, activeLine, effectivePosMs, cx, cy, density, baseAlpha, maxContentW)
            }
            LyricAnimationStyle.NEON_POP -> {
                drawNeonPop(canvas, activeLine, effectivePosMs, cx, cy, density, accentColor, baseAlpha, maxContentW)
            }
            LyricAnimationStyle.TYPEWRITER -> {
                drawTypewriter(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, useNonLatinFallback)
            }
            LyricAnimationStyle.BOUNCE_WAVE -> {
                drawBounceWave(canvas, activeLine, effectivePosMs, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW)
            }
            LyricAnimationStyle.VINYL_SPIN -> {
                drawVinylFlip(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, maxContentW)
            }
            LyricAnimationStyle.GLITCH_CUT -> {
                drawGlitchCut(canvas, activeLine, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW)
            }
            LyricAnimationStyle.FLOAT_FADE -> {
                drawFloatFade(canvas, activeLine, effectivePosMs, cx, cy, density, accentColor, baseAlpha, maxContentW)
            }
        }

        if (settings.showWatermark && settings.watermarkText.isNotBlank()) {
            textPaint.textSize = 9.5f * density
            textPaint.color = Color.argb((baseAlpha * 0.55f).toInt(), 255, 255, 255)
            textPaint.letterSpacing = 0.14f
            canvas.drawText(settings.watermarkText.uppercase(), cx, cy + 48f * density, textPaint)
            textPaint.letterSpacing = 0f
        }

        canvas.restore()
        scheduleNextFrame(nowElapsed, isPlaying = track?.isPlaying != false)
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
        textPaint.textSize = 11.5f * density
        val maxW = width * 0.85f
        val shortTitle = ellipsizeToWidth(title, textPaint, maxW - 28f * density)
        val w = maxOf(textPaint.measureText(shortTitle), textPaint.measureText(subtitle)) + 28f * density
        val h = 42f * density
        guideRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        paperPaint.color = Color.argb((baseAlpha * 0.78f).toInt(), 22, 13, 14)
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
        effectivePosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        baseAlpha: Int,
        maxContentW: Float,
    ) {
        val words = if (line.words.isNotEmpty()) line.words else return
        val fontSizePx = settings.fontSizeSp * density
        textPaint.textSize = fontSizePx
        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent

        val maxShow = if (settings.wordByWord) {
            val activeW = words.indexOfLast { it.startMs <= effectivePosMs }.coerceAtLeast(0)
            activeW + 1
        } else {
            words.size
        }

        val visibleText = words.take(maxShow.coerceAtMost(words.size)).joinToString(" ") { it.text }
        val wrappedLines = wrapTextToWidth(visibleText, textPaint, maxContentW - 28f * density, maxLines = 3)
        val rowGap = 4f * density
        val padY = 5f * density
        val stripH = textHeight + padY * 2f
        val totalHeight = wrappedLines.size * stripH + (wrappedLines.size - 1) * rowGap
        var curY = cy - totalHeight / 2f + stripH / 2f

        wrappedLines.forEachIndexed { rowIdx, joined ->
            val textW = textPaint.measureText(joined)
            val padX = 12f * density
            val stripW = (textW + padX * 2f).coerceAtMost(maxContentW)
            val seed = (line.startMs.toInt() * 31) + (rowIdx * 997) + joined.hashCode()
            val rng = Random(seed)
            val jitterDeg = (rng.nextFloat() * 6.5f - 3.25f)
            val shiftX = (rng.nextFloat() * 10f - 5f) * density

            canvas.save()
            canvas.translate(cx + shiftX, curY)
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
            val paperAlpha = if (isLatestRow) baseAlpha else (baseAlpha * 0.90f).toInt()
            paperPaint.color = Color.argb(paperAlpha, 246, 242, 236)
            canvas.drawPath(paperPath, paperPaint)

            textPaint.color = Color.argb(paperAlpha, 20, 17, 17)
            val baseline = -(fm.ascent + fm.descent) / 2f
            canvas.drawText(ellipsizeToWidth(joined, textPaint, stripW - padX * 1.4f), 0f, baseline, textPaint)
            canvas.restore()

            curY += stripH + rowGap
        }
    }

    private fun drawNeonPop(
        canvas: Canvas,
        line: LyricLine,
        effectivePosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
    ) {
        val text = if (settings.wordByWord) {
            line.words.filter { it.startMs <= effectivePosMs }.joinToString(" ") { it.text }.ifEmpty { line.text }
        } else {
            line.text
        }
        val fontSizePx = settings.fontSizeSp * 1.04f * density
        textPaint.textSize = fontSizePx
        glowPaint.textSize = fontSizePx
        val rows = wrapTextToWidth(text, textPaint, maxContentW, maxLines = 2)
        val lineH = fontSizePx * 1.25f
        val startY = cy - ((rows.size - 1) * lineH) / 2f + fontSizePx * 0.3f

        glowPaint.color = accentColor
        glowPaint.alpha = (baseAlpha * 0.72f).toInt()
        glowPaint.setShadowLayer(18f * density, 0f, 0f, accentColor)
        rows.forEachIndexed { idx, row ->
            val y = startY + idx * lineH
            canvas.drawText(row, cx, y, glowPaint)
        }
        glowPaint.clearShadowLayer()

        textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
        rows.forEachIndexed { idx, row ->
            val y = startY + idx * lineH
            canvas.drawText(row, cx, y, textPaint)
        }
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
    ) {
        val count = (line.text.length * (progress * 1.25f).coerceIn(0.08f, 1f)).toInt()
        val shown = line.text.take(count)
        val cursor = if (((elapsedSec * 3f).toInt() % 2) == 0) "_" else ""
        val fontSizePx = settings.fontSizeSp * 0.9f * density
        textPaint.typeface = if (useNonLatinFallback) {
            Typeface.DEFAULT_BOLD
        } else {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
        }
        textPaint.textSize = fontSizePx
        textPaint.color = Color.argb(baseAlpha, 250, 246, 246)
        val display = ellipsizeToWidth(shown + cursor, textPaint, maxContentW)
        canvas.drawText(display, cx, cy + fontSizePx * 0.3f, textPaint)
        val w = textPaint.measureText(display).coerceIn(28f * density, maxContentW)
        paperPaint.color = accentColor
        paperPaint.alpha = baseAlpha
        canvas.drawRect(cx - w / 2f, cy + fontSizePx * 0.48f, cx + w / 2f, cy + fontSizePx * 0.48f + 3f * density, paperPaint)
    }

    private fun drawBounceWave(
        canvas: Canvas,
        line: LyricLine,
        effectivePosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
    ) {
        val words = line.words
        if (words.isEmpty()) return
        val fontSizePx = (settings.fontSizeSp * density).coerceAtMost(24f * density)
        textPaint.textSize = fontSizePx
        val fullW = textPaint.measureText(line.text)
        val fitScale = if (fullW > maxContentW) (maxContentW / fullW).coerceAtLeast(0.62f) else 1f
        textPaint.textSize = fontSizePx * fitScale

        val totalW = textPaint.measureText(line.text)
        var x = cx - totalW / 2f
        val spaceW = textPaint.measureText(" ")
        textPaint.textAlign = Paint.Align.LEFT

        words.forEachIndexed { i, word ->
            val active = effectivePosMs in word.startMs..word.endMs
            val waveY = sin(elapsedSec * 5f + i * 0.9f) * (if (active) 9f else 3.5f) * density
            textPaint.color = if (active) accentColor else Color.argb((baseAlpha * 0.9f).toInt(), 255, 255, 255)
            canvas.drawText(word.text, x, cy + waveY + textPaint.textSize * 0.3f, textPaint)
            x += textPaint.measureText(word.text) + spaceW
        }
        textPaint.textAlign = Paint.Align.CENTER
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
    ) {
        val flipAngle = (1f - (progress * 4f).coerceIn(0f, 1f)) * 45f
        val fontSizePx = settings.fontSizeSp * 0.96f * density
        textPaint.textSize = fontSizePx
        val rows = wrapTextToWidth(line.text, textPaint, maxContentW - 32f * density, maxLines = 2)
        val maxRowW = rows.maxOfOrNull { textPaint.measureText(it) } ?: 60f * density
        val tw = (maxRowW + 28f * density).coerceAtMost(maxContentW)
        val lineH = fontSizePx * 1.24f
        val th = (rows.size * lineH + 18f * density)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(flipAngle * 0.12f)
        paperPaint.color = Color.argb((baseAlpha * 0.85f).toInt(), 18, 11, 12)
        canvas.drawRoundRect(-tw / 2f, -th / 2f, tw / 2f, th / 2f, 12f * density, 12f * density, paperPaint)
        paperPaint.color = accentColor
        paperPaint.alpha = baseAlpha
        canvas.drawRoundRect(-tw / 2f, -th / 2f, -tw / 2f + 5f * density, th / 2f, 4f * density, 4f * density, paperPaint)
        textPaint.color = Color.argb(baseAlpha, 252, 248, 248)
        val startY = -((rows.size - 1) * lineH) / 2f + fontSizePx * 0.32f
        rows.forEachIndexed { idx, row ->
            canvas.drawText(row, 0f, startY + idx * lineH, textPaint)
        }
        canvas.restore()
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
    ) {
        val fontSizePx = settings.fontSizeSp * density
        textPaint.textSize = fontSizePx
        val rows = wrapTextToWidth(line.text, textPaint, maxContentW, maxLines = 2)
        val lineH = fontSizePx * 1.22f
        val startY = cy - ((rows.size - 1) * lineH) / 2f + fontSizePx * 0.3f
        val jitter = if (sin(elapsedSec * 19f) > 0.72f || progress < 0.12f) 4f * density else 1.2f * density

        rows.forEachIndexed { idx, row ->
            val y = startY + idx * lineH
            textPaint.color = Color.argb((baseAlpha * 0.65f).toInt(), 0, 230, 255)
            canvas.drawText(row, cx - jitter, y, textPaint)
            textPaint.color = accentColor
            textPaint.alpha = (baseAlpha * 0.65f).toInt()
            canvas.drawText(row, cx + jitter, y + 1.5f * density, textPaint)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            canvas.drawText(row, cx, y, textPaint)
        }
    }

    private fun drawFloatFade(
        canvas: Canvas,
        line: LyricLine,
        effectivePosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
    ) {
        val words = line.words
        val fontSizePx = settings.fontSizeSp * density
        textPaint.textSize = fontSizePx

        if (!settings.wordByWord || words.isEmpty()) {
            val rows = wrapTextToWidth(line.text, textPaint, maxContentW, maxLines = 2)
            val lineH = fontSizePx * 1.25f
            val startY = cy - ((rows.size - 1) * lineH) / 2f + fontSizePx * 0.3f
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            textPaint.setShadowLayer(10f * density, 0f, 3f * density, Color.argb(180, 0, 0, 0))
            rows.forEachIndexed { idx, row ->
                canvas.drawText(row, cx, startY + idx * lineH, textPaint)
            }
            textPaint.clearShadowLayer()
            return
        }

        val fullW = textPaint.measureText(line.text)
        val fitScale = if (fullW > maxContentW) (maxContentW / fullW).coerceAtLeast(0.65f) else 1f
        textPaint.textSize = fontSizePx * fitScale

        textPaint.textAlign = Paint.Align.LEFT
        val totalW = textPaint.measureText(line.text)
        var x = cx - totalW / 2f
        val spaceW = textPaint.measureText(" ")
        textPaint.setShadowLayer(8f * density, 0f, 2f * density, Color.argb(160, 0, 0, 0))
        words.forEach { w ->
            val passed = effectivePosMs >= w.startMs
            val active = effectivePosMs in w.startMs..w.endMs
            textPaint.color = when {
                active -> accentColor
                passed -> Color.argb(baseAlpha, 255, 255, 255)
                else -> Color.argb((baseAlpha * 0.42f).toInt(), 255, 255, 255)
            }
            canvas.drawText(w.text, x, cy + textPaint.textSize * 0.32f, textPaint)
            x += textPaint.measureText(w.text) + spaceW
        }
        textPaint.clearShadowLayer()
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun wrapTextToWidth(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int = 3,
    ): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (paint.measureText(clean) <= maxWidth) return listOf(clean)

        val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
        // Handle CJK/Thai/no-space long strings gracefully
        if (words.size <= 1) {
            val out = mutableListOf<String>()
            var cur = StringBuilder()
            for (ch in clean) {
                val cand = cur.toString() + ch
                if (cur.isNotEmpty() && paint.measureText(cand) > maxWidth) {
                    out.add(cur.toString())
                    cur = StringBuilder(ch.toString())
                    if (out.size >= maxLines - 1) break
                } else {
                    cur.append(ch)
                }
            }
            if (cur.isNotEmpty() && out.size < maxLines) out.add(cur.toString())
            return out
        }

        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                lines.add(current)
                current = word
                if (lines.size >= maxLines - 1) {
                    // Put remaining words on last line & ellipsize if needed
                    break
                }
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) {
            lines.add(ellipsizeToWidth(current, paint, maxWidth))
        }
        return lines.ifEmpty { listOf(ellipsizeToWidth(clean, paint, maxWidth)) }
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
                code in 0x0600..0x06FF || // Arabic
                code in 0x0900..0x0D7F || // Indic (Hindi/Devanagari etc.)
                code in 0x0E00..0x0E7F || // Thai
                code in 0x1100..0x11FF || // Hangul Jamo
                code in 0x3040..0x30FF || // Hiragana/Katakana
                code in 0x3400..0x9FFF || // CJK Unified
                code in 0xAC00..0xD7AF    // Hangul Syllables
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
        val targetInterval = when {
            !isPlaying && !repositionMode -> 180L
            settings.tornNotes60Fps -> 16L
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
}
