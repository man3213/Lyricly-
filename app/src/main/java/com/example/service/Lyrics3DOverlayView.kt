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
 *
 * Optimized for low RAM (no redundant offscreen hardware layer, lazy RGB_565 paper texture,
 * cached wrapped layouts & strip paths, precompiled regex, and self-driven PlaybackStateBus clock).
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

    private val specialEffects = LyricsSpecialEffects(context)
    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
    private val cachedTypefaces = HashMap<LyricFontStyle, Typeface>(5)
    private val startTimeMs = SystemClock.elapsedRealtime()
    private var lastFrameDrawMs = 0L

    // Cached layout calculation (eliminates repeated wrap/measure passes every frame)
    private var cachedLayoutKey: Int = 0
    private var cachedFontSizePx: Float = 0f
    private var cachedRows: List<String> = emptyList()

    // Cached Torn Notes strip paths
    private var cachedTornKey: Int = 0
    private val cachedTornPaths = ArrayList<Path>(6)
    private val cachedTornAngles = FloatArray(6)
    private val cachedTornShifts = FloatArray(6)

    // Transition tracking for snappy single-word swaps & fluid disappear effects
    private var lastSongKey: String = ""
    private var lastLineIdx: Int = -1
    private var lastWordIdx: Int = -1
    private var lastWordChangeMs: Long = 0L
    private var lastLineChangeMs: Long = 0L
    private var prevWordSnapshot: LyricWord? = null
    private var prevLineTextSnapshot: String? = null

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
        val animChanged = settings.animationStyle != newSettings.animationStyle
        settings = newSettings
        liveTrack = newTrack
        lyricsState = newLyrics
        this.windowControlsAlpha = windowControlsAlpha
        this.repositionMode = repositionMode
        this.previewMode = previewMode
        this.previewPositionMs = previewPositionMs
        this.previewMessageOverride = previewMessageOverride

        if (animChanged) {
            specialEffects.releaseUnusedBitmap(newSettings.animationStyle == LyricAnimationStyle.TORN_FIBER_BW)
            cachedLayoutKey = 0
            cachedTornKey = 0
        }
        invalidate()
    }

    /** Frees optional bitmap and path caches on service destroy / trimMemory / view detach. */
    fun releaseResources() {
        specialEffects.releaseAll()
        cachedTornPaths.clear()
        cachedTornKey = 0
        cachedRows = emptyList()
        cachedLayoutKey = 0
        cachedTypefaces.clear()
    }

    override fun onDetachedFromWindow() {
        releaseResources()
        super.onDetachedFromWindow()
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
        val lines: List<LyricLine> = if (isLive &&
            lyricsState.songKey == currentLive!!.songKey &&
            lyricsState.lines.isNotEmpty()
        ) {
            lyricsState.lines
        } else {
            emptyList()
        }

        val baseAlpha = if (windowControlsAlpha && !previewMode) {
            255
        } else {
            (settings.overlayOpacity * 255f).toInt().coerceIn(40, 255)
        }
        val accentColor = settings.accentPreset.argb

        if (!isLive || lines.isEmpty()) {
            resetTransitions()
            val statusSub = previewMessageOverride ?: when {
                !isLive -> "Putar Spotify / YT Music"
                lyricsState.status == LyricsLoadStatus.LOADING -> "♪ Mencari lirik…"
                lyricsState.status == LyricsLoadStatus.OFFLINE -> "Offline — menunggu jaringan"
                lyricsState.status == LyricsLoadStatus.NOT_FOUND -> "Lirik belum ditemukan"
                else -> "Menunggu lirik…"
            }
            val statusTitle = currentLive?.title ?: "Lyricly"
            if (previewMode || repositionMode || (isLive && lyricsState.status == LyricsLoadStatus.LOADING)) {
                drawStatusPill(canvas, statusTitle, statusSub, density, baseAlpha, accentColor)
            }
            if (!previewMode && repositionMode) scheduleNextFrame(nowElapsed, isPlaying = false)
            return
        }

        // Self-driven clock in BOTH floating window AND preview mode so lyrics never lag behind Compose state!
        val rawPosMs = PlaybackStateBus.interpolatedPositionMs(currentLive!!)
            .takeIf { currentLive.positionUpdateElapsedMs > 0L || !previewMode }
            ?: previewPositionMs

        val effectivePosMs = (rawPosMs + (settings.lyricsOffsetSec * 1000f).toLong()).coerceAtLeast(0L)
        // Calibrated audio-buffer lead compensates Spotify/YT Music MediaSession reporting latency.
        val linePosMs = effectivePosMs + LINE_SYNC_LEAD_MS
        val revealPosMs = effectivePosMs + WORD_REVEAL_LOOKAHEAD_MS

        val activeIdx = LrcParser.findActiveLineIndex(lines, linePosMs).coerceIn(0, lines.lastIndex)
        val activeLine = lines[activeIdx]
        val lineWords = if (activeLine.words.isNotEmpty()) {
            activeLine.words
        } else {
            val tokens = activeLine.text.split(SPACE_REGEX).filter { it.isNotBlank() }
            if (tokens.isEmpty()) emptyList() else {
                val step = 420L
                tokens.mapIndexed { idx, tok ->
                    LyricWord(tok, activeLine.startMs + idx * step, activeLine.startMs + (idx + 1) * step)
                }
            }
        }
        val activeWordIdx = if (lineWords.isNotEmpty()) {
            lineWords.indexOfLast { it.startMs <= revealPosMs }.coerceAtLeast(0)
        } else {
            0
        }

        // Track song/line/word transitions for crisp appear & blurred-shadow disappear timing
        if (currentLive.songKey != lastSongKey) {
            resetTransitions()
            lastSongKey = currentLive.songKey
            lastLineIdx = activeIdx
            lastWordIdx = activeWordIdx
            lastLineChangeMs = nowElapsed
            lastWordChangeMs = nowElapsed
        } else {
            if (activeIdx != lastLineIdx) {
                prevLineTextSnapshot = lines.getOrNull(lastLineIdx)?.text
                lastLineIdx = activeIdx
                lastLineChangeMs = nowElapsed
                prevWordSnapshot = null
                lastWordIdx = activeWordIdx
                lastWordChangeMs = nowElapsed
            } else if (activeWordIdx != lastWordIdx) {
                prevWordSnapshot = lineWords.getOrNull(lastWordIdx)
                lastWordIdx = activeWordIdx
                lastWordChangeMs = nowElapsed
            }
        }

        val wordElapsedMs = (nowElapsed - lastWordChangeMs).coerceAtLeast(0L)
        val lineElapsedMs = (nowElapsed - lastLineChangeMs).coerceAtLeast(0L)
        val wordEnterFrac = (wordElapsedMs / WORD_ENTER_MS.toFloat()).coerceIn(0f, 1f)
        val wordExitFrac = (wordElapsedMs / WORD_EXIT_MS.toFloat()).coerceIn(0f, 1f)
        val lineEnterFrac = (lineElapsedMs / LINE_ENTER_MS.toFloat()).coerceIn(0f, 1f)
        val lineExitFrac = (lineElapsedMs / LINE_EXIT_MS.toFloat()).coerceIn(0f, 1f)

        val lineEndMs = lineWords.lastOrNull()?.endMs
            ?: lines.getOrNull(activeIdx + 1)?.startMs
            ?: (activeLine.startMs + 3_500L)
        val lineDurationMs = (lineEndMs - activeLine.startMs).coerceAtLeast(750L)
        val lineProgress = ((linePosMs - activeLine.startMs).toFloat() / lineDurationMs).coerceIn(0f, 1f)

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
                idleBobY = 0f; idleSwayDeg = 0f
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
                driftX = sin(elapsedSec * 0.7f) * 14f * density; driftY = 0f
            }
            DriftMotionStyle.DIAGONAL -> {
                driftX = sin(elapsedSec * 0.65f) * 12f * density
                driftY = sin(elapsedSec * 0.65f + 0.8f) * 7f * density
            }
            DriftMotionStyle.VERTICAL -> {
                driftX = 0f; driftY = sin(elapsedSec * 0.75f) * 8f * density
            }
        }

        val beatPulse = if (settings.followBeat && currentLive.isPlaying) {
            val beatPhase = (effectivePosMs % 520L) / 520f
            val env = (1f - beatPhase).coerceIn(0f, 1f)
            1f + env * env * 0.075f
        } else {
            1f
        }

        val cx = width / 2f + driftX
        val cy = height / 2f + idleBobY + driftY + (if (repositionMode && !previewMode) 6f * density else 0f)

        // Exact same 3D camera transform + roll Z + flat-paper squash in preview & floating window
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

        val previewScaleBoost = if (previewMode) settings.overlayScale.coerceIn(0.60f, 1.25f) else 1f
        val totalScaleX = idleScale * beatPulse * previewScaleBoost
        val totalScaleY = totalScaleX * settings.paperSquashY.coerceIn(0.45f, 1.2f)
        canvas.scale(totalScaleX, totalScaleY, cx, cy)

        val useNonLatinFallback = containsNonLatinScript(activeLine.text)
        val typeface = if (useNonLatinFallback) Typeface.DEFAULT_BOLD else getTypeface(settings.fontStyle)
        textPaint.typeface = typeface
        glowPaint.typeface = typeface

        val align = settings.textAlign
        val paintAlign = toPaintAlign(align)
        textPaint.textAlign = paintAlign
        glowPaint.textAlign = paintAlign

        val baseContentW = (width * 0.90f).coerceAtLeast(120f * density)
        val maxContentW = if (previewMode) {
            (baseContentW * (settings.lyricsWidthPct / 100f).coerceIn(0.55f, 1.0f)).coerceAtLeast(120f * density)
        } else {
            baseContentW
        }

        // Single-word exclusive display string (immediately replaces previous word)
        val singleWordMode = settings.singleWordOnly && lineWords.isNotEmpty()
        val displayText = when {
            singleWordMode -> lineWords[activeWordIdx].text
            settings.wordByWord && lineWords.isNotEmpty() -> {
                lineWords.take(activeWordIdx + 1).joinToString(" ") { it.text }.ifEmpty { activeLine.text }
            }
            else -> activeLine.text
        }
        val activeEnterFrac = if (singleWordMode || settings.wordByWord) wordEnterFrac else lineEnterFrac
        val activeExitFrac = if (singleWordMode) wordExitFrac else lineExitFrac
        val activePrevText = if (singleWordMode) prevWordSnapshot?.text else if (lineElapsedMs < LINE_EXIT_MS) prevLineTextSnapshot else null

        val renderedBottomY: Float = when (settings.animationStyle) {
            LyricAnimationStyle.TORN_NOTES -> {
                drawTornNotes(canvas, activeLine, displayText, cx, cy, density, baseAlpha, maxContentW, align, singleWordMode)
            }
            LyricAnimationStyle.TORN_FIBER_BW -> {
                val padX = if (singleWordMode) 1.18f else 1.0f
                val rows = computeCachedLayout(
                    keySeed = activeLine.startMs,
                    text = displayText,
                    baseSizePx = settings.fontSizeSp * padX * density,
                    maxWidth = (maxContentW - 30f * density).coerceAtLeast(70f * density),
                    maxHeight = (height * 0.82f).coerceAtLeast(68f * density),
                    maxLines = if (singleWordMode) 2 else 5,
                    rowGapPx = 5f * density,
                    rowPadYPx = 6.5f * density,
                    useNonLatin = useNonLatinFallback,
                )
                textPaint.textSize = cachedFontSizePx
                specialEffects.drawTornFiberBw(
                    canvas = canvas,
                    rows = rows,
                    lineStartMs = activeLine.startMs,
                    textPaint = textPaint,
                    shadowPaint = shadowPaint,
                    settings = settings,
                    cx = cx,
                    cy = cy,
                    density = density,
                    baseAlpha = baseAlpha,
                    maxContentW = maxContentW,
                    align = align,
                    wordAppearFrac = activeEnterFrac,
                    elapsedSec = elapsedSec,
                    stripCenterXFn = ::stripCenterX,
                )
            }
            LyricAnimationStyle.DANCING_SCATTER -> {
                val danceScale = if (singleWordMode) 1.24f else 0.96f
                textPaint.textSize = (settings.fontSizeSp * danceScale * density).coerceIn(13f * density, height * 0.34f)
                specialEffects.drawDancingScatter(
                    canvas = canvas,
                    line = activeLine,
                    words = lineWords,
                    activeWordIdx = activeWordIdx,
                    prevWord = prevWordSnapshot,
                    wordEnterFrac = wordEnterFrac,
                    wordExitFrac = wordExitFrac,
                    textPaint = textPaint,
                    accentColor = accentColor,
                    baseAlpha = baseAlpha,
                    singleWordOnly = singleWordMode,
                    viewW = width.toFloat(),
                    viewH = height.toFloat(),
                    cx = cx,
                    cy = cy,
                    maxContentW = maxContentW,
                    density = density,
                    elapsedSec = elapsedSec,
                    align = align,
                )
            }
            LyricAnimationStyle.LIQUID_SHADOW -> {
                val rows = computeCachedLayout(
                    keySeed = activeLine.startMs,
                    text = displayText,
                    baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.28f else 1.02f) * density,
                    maxWidth = maxContentW,
                    maxHeight = (height * 0.84f).coerceAtLeast(68f * density),
                    maxLines = if (singleWordMode) 2 else 5,
                    rowGapPx = 0f,
                    rowPadYPx = 4f * density,
                    useNonLatin = useNonLatinFallback,
                )
                textPaint.textSize = cachedFontSizePx
                specialEffects.drawLiquidShadow(
                    canvas = canvas,
                    rows = rows,
                    prevText = if (singleWordMode || lineElapsedMs < LINE_EXIT_MS) activePrevText else null,
                    textPaint = textPaint,
                    accentColor = accentColor,
                    baseAlpha = baseAlpha,
                    cx = cx,
                    cy = cy,
                    maxContentW = maxContentW,
                    density = density,
                    align = align,
                    wordEnterFrac = activeEnterFrac,
                    wordExitFrac = activeExitFrac,
                    elapsedSec = elapsedSec,
                    anchorXFn = ::anchorX,
                )
            }
            LyricAnimationStyle.INK_DROP -> {
                val rows = computeCachedLayout(
                    keySeed = activeLine.startMs,
                    text = displayText,
                    baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.28f else 1.02f) * density,
                    maxWidth = maxContentW,
                    maxHeight = (height * 0.84f).coerceAtLeast(68f * density),
                    maxLines = if (singleWordMode) 2 else 5,
                    rowGapPx = 0f,
                    rowPadYPx = 3f * density,
                    useNonLatin = useNonLatinFallback,
                )
                textPaint.textSize = cachedFontSizePx
                specialEffects.drawInkDrop(
                    canvas = canvas,
                    rows = rows,
                    textPaint = textPaint,
                    accentColor = accentColor,
                    baseAlpha = baseAlpha,
                    cx = cx,
                    cy = cy,
                    maxContentW = maxContentW,
                    density = density,
                    align = align,
                    wordEnterFrac = activeEnterFrac,
                    anchorXFn = ::anchorX,
                )
            }
            LyricAnimationStyle.SMOKE_DISSOLVE -> {
                val rows = computeCachedLayout(
                    keySeed = activeLine.startMs,
                    text = displayText,
                    baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.26f else 1.02f) * density,
                    maxWidth = maxContentW,
                    maxHeight = (height * 0.84f).coerceAtLeast(68f * density),
                    maxLines = if (singleWordMode) 2 else 5,
                    rowGapPx = 0f,
                    rowPadYPx = 4f * density,
                    useNonLatin = useNonLatinFallback,
                )
                textPaint.textSize = cachedFontSizePx
                specialEffects.drawSmokeDissolve(
                    canvas = canvas,
                    rows = rows,
                    prevText = if (singleWordMode || lineElapsedMs < LINE_EXIT_MS) activePrevText else null,
                    textPaint = textPaint,
                    accentColor = accentColor,
                    baseAlpha = baseAlpha,
                    cx = cx,
                    cy = cy,
                    maxContentW = maxContentW,
                    density = density,
                    align = align,
                    wordEnterFrac = activeEnterFrac,
                    wordExitFrac = activeExitFrac,
                    elapsedSec = elapsedSec,
                    anchorXFn = ::anchorX,
                )
            }
            LyricAnimationStyle.NEON_POP -> {
                drawNeonPop(canvas, activeLine.startMs, displayText, cx, cy, density, accentColor, baseAlpha, maxContentW, align, singleWordMode, useNonLatinFallback)
            }
            LyricAnimationStyle.TYPEWRITER -> {
                drawTypewriter(canvas, activeLine, lineWords, activeWordIdx, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, useNonLatinFallback, align, singleWordMode)
            }
            LyricAnimationStyle.BOUNCE_WAVE -> {
                drawBounceWave(canvas, activeLine, lineWords, activeWordIdx, revealPosMs, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, align, singleWordMode, useNonLatinFallback)
            }
            LyricAnimationStyle.VINYL_SPIN -> {
                drawVinylFlip(canvas, activeLine.startMs, if (singleWordMode) displayText else activeLine.text, lineProgress, cx, cy, density, accentColor, baseAlpha, maxContentW, align, singleWordMode, useNonLatinFallback)
            }
            LyricAnimationStyle.GLITCH_CUT -> {
                drawGlitchCut(canvas, activeLine.startMs, if (singleWordMode) displayText else activeLine.text, lineProgress, cx, cy, density, accentColor, baseAlpha, elapsedSec, maxContentW, align, singleWordMode, useNonLatinFallback)
            }
            LyricAnimationStyle.FLOAT_FADE -> {
                drawFloatFade(canvas, activeLine, lineWords, activeWordIdx, revealPosMs, cx, cy, density, accentColor, baseAlpha, maxContentW, align, singleWordMode, useNonLatinFallback)
            }
        }

        if (settings.showWatermark && settings.watermarkText.isNotBlank()) {
            textPaint.textSize = 9.5f * density
            textPaint.textAlign = paintAlign
            textPaint.color = Color.argb((baseAlpha * 0.62f).toInt(), 255, 255, 255)
            textPaint.letterSpacing = 0.14f
            canvas.drawText(settings.watermarkText.uppercase(), anchorX(cx, maxContentW, align), renderedBottomY + 14f * density, textPaint)
            textPaint.letterSpacing = 0f
        }

        canvas.restore()

        val shouldAnimate = currentLive.isPlaying ||
            settings.idleMotion != IdleMotionStyle.OFF ||
            settings.driftMotion != DriftMotionStyle.OFF ||
            wordEnterFrac < 1f ||
            wordExitFrac < 1f ||
            repositionMode
        if (shouldAnimate || !previewMode) {
            scheduleNextFrame(nowElapsed, isPlaying = shouldAnimate)
        }
    }

    private fun resetTransitions() {
        lastSongKey = ""
        lastLineIdx = -1
        lastWordIdx = -1
        prevWordSnapshot = null
        prevLineTextSnapshot = null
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
        visibleText: String,
        cx: Float,
        cy: Float,
        density: Float,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
    ): Float {
        if (visibleText.isBlank()) return cy
        val baseSize = settings.fontSizeSp * (if (singleWordMode) 1.24f else 1.0f) * density
        val wrappedLines = computeCachedLayout(
            keySeed = line.startMs,
            text = visibleText,
            baseSizePx = baseSize,
            maxWidth = (maxContentW - 28f * density).coerceAtLeast(70f * density),
            maxHeight = (height * 0.82f).coerceAtLeast(68f * density),
            maxLines = if (singleWordMode) 2 else 5,
            rowGapPx = 4f * density,
            rowPadYPx = 5f * density,
            useNonLatin = containsNonLatinScript(visibleText),
        )
        textPaint.textSize = cachedFontSizePx
        textPaint.textAlign = Paint.Align.CENTER

        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent
        val rowGap = 4f * density
        val padY = 4.5f * density
        val padX = 12f * density
        val stripH = textHeight + padY * 2f
        val totalHeight = wrappedLines.size * stripH + (wrappedLines.size - 1) * rowGap
        var curY = cy - totalHeight / 2f + stripH / 2f

        val tornKey = computeRowsKey(line.startMs, wrappedLines, settings.paperRoughness, align, maxContentW.toInt())
        if (tornKey != cachedTornKey || cachedTornPaths.size != wrappedLines.size) {
            cachedTornKey = tornKey
            cachedTornPaths.clear()
            for (rowIdx in 0 until minOf(wrappedLines.size, cachedTornAngles.size)) {
                val stripW = (textPaint.measureText(wrappedLines[rowIdx]) + padX * 2f).coerceAtMost(maxContentW)
                val rng = Random(tornKey + rowIdx * 997)
                val path = Path()
                buildTornRectPath(
                    path,
                    -stripW / 2f,
                    -stripH / 2f,
                    stripW / 2f,
                    stripH / 2f,
                    settings.paperRoughness * 4f * density,
                    rng,
                )
                cachedTornPaths.add(path)
                cachedTornAngles[rowIdx] = rng.nextFloat() * 6f - 3f
                cachedTornShifts[rowIdx] = if (align == LyricTextAlign.CENTER) (rng.nextFloat() * 10f - 5f) * density else 0f
            }
        }

        wrappedLines.forEachIndexed { rowIdx, joined ->
            val stripW = (textPaint.measureText(joined) + padX * 2f).coerceAtMost(maxContentW)
            val path = cachedTornPaths.getOrNull(rowIdx) ?: return@forEachIndexed
            val jitterDeg = cachedTornAngles.getOrElse(rowIdx) { 0f }
            val shiftX = cachedTornShifts.getOrElse(rowIdx) { 0f }
            val stripCenterX = stripCenterX(cx, maxContentW, stripW, align) + shiftX

            canvas.save()
            canvas.translate(stripCenterX, curY)
            canvas.rotate(jitterDeg)

            canvas.save()
            canvas.translate(2.5f * density, 4f * density)
            shadowPaint.alpha = (baseAlpha * 0.52f).toInt()
            canvas.drawPath(path, shadowPaint)
            canvas.restore()

            val paperAlpha = if (rowIdx == wrappedLines.lastIndex) baseAlpha else (baseAlpha * 0.93f).toInt()
            paperPaint.color = Color.argb(paperAlpha, 246, 242, 236)
            canvas.drawPath(path, paperPaint)

            textPaint.color = Color.argb(paperAlpha, 20, 17, 17)
            canvas.drawText(joined, 0f, -(fm.ascent + fm.descent) / 2f, textPaint)
            canvas.restore()

            curY += stripH + rowGap
        }
        return cy + totalHeight / 2f
    }

    private fun drawNeonPop(
        canvas: Canvas,
        lineStartMs: Long,
        text: String,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        useNonLatin: Boolean,
    ): Float {
        val rows = computeCachedLayout(
            keySeed = lineStartMs,
            text = text,
            baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.32f else 1.04f) * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.84f).coerceAtLeast(68f * density),
            maxLines = if (singleWordMode) 2 else 5,
            rowGapPx = 0f,
            rowPadYPx = 3f * density,
            useNonLatin = useNonLatin,
        )
        textPaint.textSize = cachedFontSizePx
        glowPaint.textSize = cachedFontSizePx
        val paintAlign = toPaintAlign(align)
        textPaint.textAlign = paintAlign
        glowPaint.textAlign = paintAlign

        val lineH = cachedFontSizePx * 1.24f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + cachedFontSizePx * 0.92f
        val x = anchorX(cx, maxContentW, align)

        glowPaint.color = accentColor
        glowPaint.alpha = (baseAlpha * 0.78f).toInt()
        glowPaint.setShadowLayer(18f * density, 0f, 0f, accentColor)
        rows.forEachIndexed { idx, row -> canvas.drawText(row, x, startY + idx * lineH, glowPaint) }
        glowPaint.clearShadowLayer()

        textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
        rows.forEachIndexed { idx, row -> canvas.drawText(row, x, startY + idx * lineH, textPaint) }
        return cy + totalH / 2f
    }

    private fun drawTypewriter(
        canvas: Canvas,
        line: LyricLine,
        words: List<LyricWord>,
        activeWordIdx: Int,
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
        singleWordMode: Boolean,
    ): Float {
        val targetText = if (singleWordMode && words.isNotEmpty()) words[activeWordIdx].text else line.text
        val count = if (singleWordMode) {
            targetText.length
        } else {
            (targetText.length * (progress * 1.45f).coerceIn(0.15f, 1f)).toInt()
        }
        val shown = targetText.take(count)
        val cursor = if (((elapsedSec * 3f).toInt() % 2) == 0) "_" else ""
        textPaint.typeface = if (useNonLatinFallback) Typeface.DEFAULT_BOLD else getTypeface(LyricFontStyle.MONO_TYPE)
        val fontSizePx = fitFontSizeForHeight(
            text = targetText,
            baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.22f else 0.90f) * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = if (singleWordMode) 2 else 5,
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
        rows.forEachIndexed { idx, row -> canvas.drawText(row, x, startY + idx * lineH, textPaint) }

        val maxRowW = (rows.maxOfOrNull { textPaint.measureText(it) } ?: 28f * density).coerceIn(28f * density, maxContentW)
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
        words: List<LyricWord>,
        activeWordIdx: Int,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        useNonLatin: Boolean,
    ): Float {
        if (words.isEmpty()) return cy
        if (singleWordMode) {
            val word = words[activeWordIdx]
            val fontSizePx = fitFontSizeForHeight(word.text, settings.fontSizeSp * 1.3f * density, maxContentW, height * 0.80f, 2, 0f, 4f * density)
            textPaint.textSize = fontSizePx
            textPaint.textAlign = toPaintAlign(align)
            val waveY = sin(elapsedSec * 5.8f + activeWordIdx * 0.9f) * 7f * density
            textPaint.color = accentColor
            textPaint.alpha = baseAlpha
            canvas.drawText(word.text, anchorX(cx, maxContentW, align), cy + fontSizePx * 0.34f + waveY, textPaint)
            return cy + fontSizePx * 0.7f
        }

        computeCachedLayout(
            keySeed = line.startMs,
            text = line.text,
            baseSizePx = settings.fontSizeSp * 0.96f * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 4f * density,
            rowPadYPx = 4f * density,
            useNonLatin = useNonLatin,
        )
        textPaint.textSize = cachedFontSizePx
        textPaint.textAlign = Paint.Align.LEFT
        val spaceW = textPaint.measureText(" ")
        val rows = wrapWordsIntoRows(words, textPaint, maxContentW, spaceW, maxLines = 5)
        val lineH = cachedFontSizePx * 1.32f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + cachedFontSizePx * 0.9f

        var globalWordIdx = 0
        rows.forEachIndexed { rIdx, rowWords ->
            val rowW = rowWords.sumOf { textPaint.measureText(it.text).toDouble() }.toFloat() + spaceW * (rowWords.size - 1).coerceAtLeast(0)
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
        lineStartMs: Long,
        text: String,
        progress: Float,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        useNonLatin: Boolean,
    ): Float {
        val flipAngle = (1f - (progress * 5f).coerceIn(0f, 1f)) * 38f
        val rows = computeCachedLayout(
            keySeed = lineStartMs,
            text = text,
            baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.24f else 0.96f) * density,
            maxWidth = (maxContentW - 34f * density).coerceAtLeast(70f * density),
            maxHeight = (height * 0.80f).coerceAtLeast(64f * density),
            maxLines = if (singleWordMode) 2 else 5,
            rowGapPx = 0f,
            rowPadYPx = 4f * density,
            useNonLatin = useNonLatin,
        )
        textPaint.textSize = cachedFontSizePx
        textPaint.textAlign = toPaintAlign(align)
        val maxRowW = rows.maxOfOrNull { textPaint.measureText(it) } ?: 60f * density
        val tw = (maxRowW + 30f * density).coerceAtMost(maxContentW)
        val lineH = cachedFontSizePx * 1.24f
        val th = rows.size * lineH + 18f * density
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
        val startY = -((rows.size - 1) * lineH) / 2f + cachedFontSizePx * 0.34f
        val innerX = when (align) {
            LyricTextAlign.LEFT -> -tw / 2f + 16f * density
            LyricTextAlign.CENTER -> 0f
            LyricTextAlign.RIGHT -> tw / 2f - 16f * density
        }
        rows.forEachIndexed { idx, row -> canvas.drawText(row, innerX, startY + idx * lineH, textPaint) }
        canvas.restore()
        return cy + th / 2f
    }

    private fun drawGlitchCut(
        canvas: Canvas,
        lineStartMs: Long,
        text: String,
        progress: Float,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        useNonLatin: Boolean,
    ): Float {
        val rows = computeCachedLayout(
            keySeed = lineStartMs,
            text = text,
            baseSizePx = settings.fontSizeSp * (if (singleWordMode) 1.28f else 1.0f) * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.82f).coerceAtLeast(64f * density),
            maxLines = if (singleWordMode) 2 else 5,
            rowGapPx = 0f,
            rowPadYPx = 2f * density,
            useNonLatin = useNonLatin,
        )
        textPaint.textSize = cachedFontSizePx
        textPaint.textAlign = toPaintAlign(align)
        val lineH = cachedFontSizePx * 1.22f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + cachedFontSizePx * 0.9f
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
        words: List<LyricWord>,
        activeWordIdx: Int,
        revealPosMs: Long,
        cx: Float,
        cy: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        useNonLatin: Boolean,
    ): Float {
        if (singleWordMode && words.isNotEmpty()) {
            val word = words[activeWordIdx].text
            val rows = computeCachedLayout(line.startMs, word, settings.fontSizeSp * 1.3f * density, maxContentW, height * 0.84f, 2, 0f, 2f * density, useNonLatin)
            textPaint.textSize = cachedFontSizePx
            textPaint.setShadowLayer(8f * density, 0f, 2f * density, Color.argb(175, 0, 0, 0))
            textPaint.textAlign = toPaintAlign(align)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            val lineH = cachedFontSizePx * 1.24f
            val totalH = rows.size * lineH
            val startY = cy - totalH / 2f + cachedFontSizePx * 0.9f
            rows.forEachIndexed { i, r -> canvas.drawText(r, anchorX(cx, maxContentW, align), startY + i * lineH, textPaint) }
            textPaint.clearShadowLayer()
            return cy + totalH / 2f
        }

        val rows = computeCachedLayout(
            keySeed = line.startMs,
            text = line.text,
            baseSizePx = settings.fontSizeSp * density,
            maxWidth = maxContentW,
            maxHeight = (height * 0.84f).coerceAtLeast(64f * density),
            maxLines = 5,
            rowGapPx = 0f,
            rowPadYPx = 2f * density,
            useNonLatin = useNonLatin,
        )
        textPaint.textSize = cachedFontSizePx
        textPaint.setShadowLayer(8f * density, 0f, 2f * density, Color.argb(175, 0, 0, 0))

        if (!settings.wordByWord || words.isEmpty()) {
            textPaint.textAlign = toPaintAlign(align)
            val lineH = cachedFontSizePx * 1.24f
            val totalH = rows.size * lineH
            val startY = cy - totalH / 2f + cachedFontSizePx * 0.9f
            val x = anchorX(cx, maxContentW, align)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            rows.forEachIndexed { idx, row -> canvas.drawText(row, x, startY + idx * lineH, textPaint) }
            textPaint.clearShadowLayer()
            return cy + totalH / 2f
        }

        textPaint.textAlign = Paint.Align.LEFT
        val spaceW = textPaint.measureText(" ")
        val wordRows = wrapWordsIntoRows(words, textPaint, maxContentW, spaceW, maxLines = 5)
        val lineH = cachedFontSizePx * 1.26f
        val totalH = wordRows.size * lineH
        val startY = cy - totalH / 2f + cachedFontSizePx * 0.9f

        wordRows.forEachIndexed { rIdx, rowWords ->
            val rowW = rowWords.sumOf { textPaint.measureText(it.text).toDouble() }.toFloat() + spaceW * (rowWords.size - 1).coerceAtLeast(0)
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

    private fun computeCachedLayout(
        keySeed: Long,
        text: String,
        baseSizePx: Float,
        maxWidth: Float,
        maxHeight: Float,
        maxLines: Int,
        rowGapPx: Float,
        rowPadYPx: Float,
        useNonLatin: Boolean,
    ): List<String> {
        var h = keySeed.toInt()
        h = 31 * h + text.hashCode()
        h = 31 * h + baseSizePx.toInt()
        h = 31 * h + maxWidth.toInt()
        h = 31 * h + maxHeight.toInt()
        h = 31 * h + maxLines
        h = 31 * h + settings.fontStyle.ordinal
        h = 31 * h + (if (useNonLatin) 1 else 0)
        if (h == cachedLayoutKey && cachedRows.isNotEmpty()) {
            return cachedRows
        }
        val fitted = fitFontSizeForHeight(text, baseSizePx, maxWidth, maxHeight, maxLines, rowGapPx, rowPadYPx)
        textPaint.textSize = fitted
        cachedFontSizePx = fitted
        cachedRows = wrapTextToWidthComplete(text, textPaint, maxWidth, maxLines)
        cachedLayoutKey = h
        return cachedRows
    }

    private fun computeRowsKey(
        lineStartMs: Long,
        rows: List<String>,
        roughness: Float,
        align: LyricTextAlign,
        maxWInt: Int,
    ): Int {
        var h = lineStartMs.toInt()
        h = 31 * h + (roughness * 100f).toInt()
        h = 31 * h + align.ordinal
        h = 31 * h + maxWInt
        for (i in rows.indices) h = 31 * h + rows[i].hashCode()
        return h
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
            if (rows.size <= maxLines && totalH <= maxHeight) return size
            size = (size * 0.88f).coerceAtLeast(minSize)
            if (size <= minSize) return minSize
        }
        return size
    }

    private fun wrapTextToWidthComplete(text: String, paint: Paint, maxWidth: Float, maxLines: Int = 5): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (paint.measureText(clean) <= maxWidth) return listOf(clean)

        val words = clean.split(SPACE_REGEX).filter { it.isNotEmpty() }
        if (words.size <= 1) {
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            for (ch in clean) {
                if (cur.isNotEmpty() && paint.measureText(cur.toString() + ch) > maxWidth && out.size < maxLines - 1) {
                    out.add(cur.toString())
                    cur.setLength(0)
                    cur.append(ch)
                } else {
                    cur.append(ch)
                }
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
            return out
        }

        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                if (lines.size >= maxLines - 1) {
                    current = candidate
                } else {
                    lines.add(current)
                    current = word
                }
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines.ifEmpty { listOf(clean) }
    }

    private fun wrapWordsIntoRows(words: List<LyricWord>, paint: Paint, maxWidth: Float, spaceW: Float, maxLines: Int = 5): List<List<LyricWord>> {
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
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
        return text.substring(0, end) + "…"
    }

    private fun containsNonLatinScript(text: String): Boolean = text.any { ch ->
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

    private fun buildTornRectPath(path: Path, left: Float, top: Float, right: Float, bottom: Float, rough: Float, rng: Random) {
        path.reset()
        val step = 14f.coerceAtLeast(abs(right - left) / 14f)
        path.moveTo(left, top + rng.nextFloat() * rough)
        var x = left + step
        while (x < right) {
            path.lineTo(x, top + (rng.nextFloat() - 0.5f) * rough * 1.3f)
            x += step
        }
        path.lineTo(right, top + rng.nextFloat() * rough)
        val hStep = (bottom - top) / 3f
        var y = top + hStep
        while (y < bottom) {
            path.lineTo(right + (rng.nextFloat() - 0.5f) * rough * 1.4f, y)
            y += hStep
        }
        path.lineTo(right, bottom - rng.nextFloat() * rough)
        x = right - step
        while (x > left) {
            path.lineTo(x, bottom + (rng.nextFloat() - 0.5f) * rough * 1.4f)
            x -= step
        }
        path.lineTo(left, bottom - rng.nextFloat() * rough)
        y = bottom - hStep
        while (y > top) {
            path.lineTo(left + (rng.nextFloat() - 0.5f) * rough * 1.4f, y)
            y -= hStep
        }
        path.close()
    }

    private fun getTypeface(style: LyricFontStyle): Typeface = cachedTypefaces.getOrPut(style) {
        val resId = when (style) {
            LyricFontStyle.MARKER_NOTE -> R.font.permanent_marker
            LyricFontStyle.MODERN_DISPLAY -> R.font.space_grotesk
            LyricFontStyle.EDITORIAL_SANS -> R.font.plus_jakarta_sans
            LyricFontStyle.MONO_TYPE -> R.font.jetbrains_mono
            LyricFontStyle.EXPRESSIVE_BOLD -> R.font.syne
        }
        ResourcesCompat.getFont(context, resId) ?: Typeface.DEFAULT_BOLD
    }

    private fun scheduleNextFrame(nowElapsed: Long, isPlaying: Boolean) {
        // Cap cleanly at ~60fps (16ms) instead of spinning at 120Hz to slash RAM/GPU/battery overhead.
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

    companion object {
        private val SPACE_REGEX = Regex("\\s+")
        // Compensates MediaSession position reporting + audio output pipeline delay for instant vocal lock.
        private const val LINE_SYNC_LEAD_MS = 120L
        private const val WORD_REVEAL_LOOKAHEAD_MS = 150L
        private const val WORD_ENTER_MS = 135L
        private const val WORD_EXIT_MS = 140L
        private const val LINE_ENTER_MS = 220L
        private const val LINE_EXIT_MS = 220L
    }
}
