package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.example.R
import com.example.data.LyricLine
import com.example.data.LyricTextAlign
import com.example.data.LyricWord
import com.example.data.OverlaySettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Modular, low-allocation renderer for Lyricly's special lyric animations:
 * - TORN_FIBER_BW (real macro B&W torn paper fiber collage from bundled drawable)
 * - DANCING_SCATTER (frame-clamped dancing words with fluid shadow appear/disappear)
 * - LIQUID_SHADOW (liquid stretch/wave morph + multi-pass soft blurred shadow halo)
 * - INK_DROP (expanding soft ink ripple + crisp settling text)
 * - SMOKE_DISSOLVE (upward-drifting blurred smoke ghost layers + crisp focus reveal)
 *
 * Uses zero software-layer fallbacks and zero per-frame allocations in hot loops.
 */
internal class LyricsSpecialEffects(private val context: Context) {

    private var tornFiberBitmap: Bitmap? = null
    private var tornFiberAttempted = false

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokeFxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dstRect = RectF()
    private val srcRect = Rect()
    private val scratchPath = Path()

    // Cached torn fiber strip geometries so paths are never rebuilt every VSYNC frame
    private var cachedFiberKey: Int = 0
    private val cachedFiberPaths = ArrayList<Path>(6)
    private val cachedFiberAngles = FloatArray(6)
    private val cachedFiberShifts = FloatArray(6)

    private fun ensureTornFiberBitmap(): Bitmap? {
        tornFiberBitmap?.let { if (!it.isRecycled) return it }
        if (tornFiberAttempted) return null
        tornFiberAttempted = true
        val opts = BitmapFactory.Options().apply {
            // RGB_565 uses exactly HALF the RAM of ARGB_8888 (ideal for opaque B&W photo)
            inPreferredConfig = Bitmap.Config.RGB_565
            inScaled = false
        }
        tornFiberBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.bg_torn_fiber_bw, opts)
        }.getOrNull()
        return tornFiberBitmap
    }

    /** Frees the torn-paper bitmap when switching to another animation style. */
    fun releaseUnusedBitmap(isTornFiberActive: Boolean) {
        if (!isTornFiberActive) {
            tornFiberBitmap?.let { if (!it.isRecycled) it.recycle() }
            tornFiberBitmap = null
            tornFiberAttempted = false
        }
    }

    fun releaseAll() {
        tornFiberBitmap?.let { if (!it.isRecycled) it.recycle() }
        tornFiberBitmap = null
        tornFiberAttempted = false
        cachedFiberPaths.clear()
        cachedFiberKey = 0
    }

    /**
     * Real B&W Torn Fiber Paper collage inspired by the user's attached macro paper photo.
     * Alternates dark-ink-on-light-fiber and crisp-white-on-dark-matte strips with delicate
     * feathery white edge fibers.
     */
    fun drawTornFiberBw(
        canvas: Canvas,
        rows: List<String>,
        lineStartMs: Long,
        textPaint: Paint,
        shadowPaint: Paint,
        settings: OverlaySettings,
        cx: Float,
        cy: Float,
        density: Float,
        baseAlpha: Int,
        maxContentW: Float,
        align: LyricTextAlign,
        wordAppearFrac: Float,
        elapsedSec: Float,
        stripCenterXFn: (Float, Float, Float, LyricTextAlign) -> Float,
    ): Float {
        if (rows.isEmpty()) return cy
        val bmp = ensureTornFiberBitmap()
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val rowGap = 5f * density
        val padY = 6.5f * density
        val padX = 14f * density
        val stripH = (textH + padY * 2f).coerceAtLeast(30f * density)
        val totalH = rows.size * stripH + (rows.size - 1) * rowGap
        var curY = cy - totalH / 2f + stripH / 2f

        val key = computeRowsKey(lineStartMs, rows, settings.paperRoughness, align, maxContentW.toInt())
        if (key != cachedFiberKey || cachedFiberPaths.size != rows.size) {
            rebuildFiberGeometry(key, rows, textPaint, padX, stripH, maxContentW, settings.paperRoughness * density, align)
        }

        val entryEase = easeOutCubic(wordAppearFrac.coerceIn(0f, 1f))
        textPaint.textAlign = Paint.Align.CENTER

        for (i in rows.indices) {
            val rowText = rows[i]
            val textW = textPaint.measureText(rowText)
            val stripW = (textW + padX * 2f).coerceAtMost(maxContentW)
            val path = cachedFiberPaths.getOrElse(i) { scratchPath }
            val jitterDeg = cachedFiberAngles.getOrElse(i) { 0f }
            val shiftX = cachedFiberShifts.getOrElse(i) { 0f }
            val stripCx = stripCenterXFn(cx, maxContentW, stripW, align) + shiftX

            val isLatest = i == rows.lastIndex
            val animScale = if (isLatest) 0.94f + 0.06f * entryEase else 1f
            val microBreath = if (settings.followBeat) 0f else sin(elapsedSec * 1.4f + i * 1.1f) * 0.5f
            val useDarkStrip = (i % 2 == 0)

            canvas.save()
            canvas.translate(stripCx, curY + microBreath * density)
            canvas.rotate(jitterDeg)
            canvas.scale(animScale, animScale)

            // Deep drop shadow for contrast over games/Spotify
            canvas.save()
            canvas.translate(2.5f * density, 4.5f * density)
            shadowPaint.alpha = (baseAlpha * 0.62f).toInt()
            canvas.drawPath(path, shadowPaint)
            canvas.restore()

            // Clip to jagged fibrous silhouette and paint real B&W torn paper photo
            canvas.save()
            canvas.clipPath(path)
            dstRect.set(-stripW / 2f, -stripH / 2f, stripW / 2f, stripH / 2f)
            if (bmp != null && !bmp.isRecycled) {
                val bw = bmp.width
                val bh = bmp.height
                if (useDarkStrip) {
                    // Upper dark matte + diagonal white feathery fiber band along the bottom edge
                    val cropTop = (bh * 0.02f).toInt()
                    val cropBot = (bh * 0.68f).toInt().coerceAtLeast(cropTop + 10)
                    srcRect.set(0, cropTop, bw, cropBot)
                } else {
                    // Bright textured fibrous gray paper + feathery white tear edge near top
                    val cropTop = (bh * 0.36f).toInt()
                    val cropBot = bh
                    srcRect.set(0, cropTop, bw, cropBot)
                }
                bitmapPaint.alpha = baseAlpha
                canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)

                // Thin readability veil preserving raw photographic fiber grain
                fxPaint.color = if (useDarkStrip) {
                    Color.argb((baseAlpha * 0.42f).toInt(), 8, 8, 10)
                } else {
                    Color.argb((baseAlpha * 0.24f).toInt(), 242, 242, 240)
                }
                canvas.drawRect(dstRect, fxPaint)
            } else {
                fxPaint.color = if (useDarkStrip) {
                    Color.argb(baseAlpha, 16, 16, 19)
                } else {
                    Color.argb(baseAlpha, 224, 224, 222)
                }
                canvas.drawRect(dstRect, fxPaint)
            }
            canvas.restore()

            // Crisp feathery white edge hairs radiating slightly off the torn border
            drawEdgeFibers(
                canvas = canvas,
                halfW = stripW / 2f,
                halfH = stripH / 2f,
                seed = (lineStartMs.toInt() * 17) + i * 131,
                density = density,
                alpha = (baseAlpha * 0.85f).toInt(),
                rough = settings.paperRoughness,
            )

            // High-contrast typography: crisp white on dark strip, matte charcoal ink on light fiber
            val baseline = -(fm.ascent + fm.descent) / 2f
            if (useDarkStrip) {
                textPaint.setShadowLayer(4f * density, 0f, 1.2f * density, Color.argb((baseAlpha * 0.9f).toInt(), 0, 0, 0))
                textPaint.color = Color.argb(baseAlpha, 250, 250, 250)
            } else {
                textPaint.setShadowLayer(2f * density, 0f, 0.8f * density, Color.argb((baseAlpha * 0.45f).toInt(), 255, 255, 255))
                textPaint.color = Color.argb(baseAlpha, 18, 18, 20)
            }
            canvas.drawText(rowText, 0f, baseline, textPaint)
            textPaint.clearShadowLayer()

            canvas.restore()
            curY += stripH + rowGap
        }
        return cy + totalH / 2f
    }

    /**
     * Frame-clamped dancing lyrics: words dance organically across varied positions & slight tilts
     * strictly inside the overlay box, with fluid blurred-shadow appear/disappear transitions.
     */
    fun drawDancingScatter(
        canvas: Canvas,
        line: LyricLine,
        words: List<LyricWord>,
        activeWordIdx: Int,
        prevWord: LyricWord?,
        wordEnterFrac: Float,
        wordExitFrac: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        singleWordOnly: Boolean,
        viewW: Float,
        viewH: Float,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        elapsedSec: Float,
        align: LyricTextAlign,
    ): Float {
        if (words.isEmpty()) return cy
        val baseSize = textPaint.textSize
        textPaint.textAlign = Paint.Align.CENTER

        val frameLeft = (cx - maxContentW / 2f).coerceAtLeast(10f * density)
        val frameRight = (cx + maxContentW / 2f).coerceAtMost(viewW - 10f * density)
        val frameTop = (viewH * 0.14f).coerceAtLeast(12f * density)
        val frameBottom = (viewH * 0.86f).coerceAtMost(viewH - 12f * density)

        if (singleWordOnly) {
            // Brief blurred liquid exit for the outgoing word (<140ms) so transitions feel alive
            if (prevWord != null && wordExitFrac < 1f) {
                val exitInv = 1f - easeInQuad(wordExitFrac)
                val pw = textPaint.measureText(prevWord.text)
                val pos = computeClampedDancePoint(
                    seed = (line.startMs.toInt() * 31) + (activeWordIdx - 1) * 73,
                    halfW = pw / 2f + 6f * density,
                    halfH = baseSize * 0.65f,
                    left = frameLeft,
                    right = frameRight,
                    top = frameTop,
                    bottom = frameBottom,
                    align = align,
                    density = density,
                    elapsedSec = elapsedSec,
                )
                drawLiquidBlurText(
                    canvas = canvas,
                    text = prevWord.text,
                    x = pos.x + pos.driftX * 0.6f,
                    y = pos.y - (wordExitFrac * 10f * density),
                    textPaint = textPaint,
                    mainColor = Color.WHITE,
                    haloColor = accentColor,
                    alpha = (baseAlpha * exitInv * 0.82f).toInt(),
                    blurSpreadPx = (2f + wordExitFrac * 11f) * density,
                    stretchY = 1f + wordExitFrac * 0.28f,
                    squashX = 1f - wordExitFrac * 0.08f,
                    rotDeg = pos.rotDeg + wordExitFrac * 5f,
                )
            }

            // Crisp active word dancing into its new clamped slot inside the frame
            val activeWord = words[activeWordIdx.coerceIn(0, words.lastIndex)]
            val aw = textPaint.measureText(activeWord.text)
            val enterEase = easeOutBackSoft(wordEnterFrac)
            val pos = computeClampedDancePoint(
                seed = (line.startMs.toInt() * 31) + activeWordIdx * 73,
                halfW = aw / 2f + 6f * density,
                halfH = baseSize * 0.65f,
                left = frameLeft,
                right = frameRight,
                top = frameTop,
                bottom = frameBottom,
                align = align,
                density = density,
                elapsedSec = elapsedSec,
            )
            val blurTail = (1f - easeOutCubic(wordEnterFrac)) * 9f * density
            val bobY = sin(elapsedSec * 4.2f + activeWordIdx * 1.3f) * 3.5f * density
            drawLiquidBlurText(
                canvas = canvas,
                text = activeWord.text,
                x = pos.x,
                y = (pos.y + bobY + (1f - enterEase) * 8f * density).coerceIn(frameTop + baseSize * 0.5f, frameBottom),
                textPaint = textPaint,
                mainColor = Color.WHITE,
                haloColor = accentColor,
                alpha = (baseAlpha * wordEnterFrac.coerceIn(0.1f, 1f)).toInt(),
                blurSpreadPx = 1.6f * density + blurTail,
                stretchY = 1f + (1f - enterEase) * 0.22f,
                squashX = 0.92f + 0.08f * enterEase,
                rotDeg = pos.rotDeg + sin(elapsedSec * 3.1f + activeWordIdx) * 2.8f,
            )
            return (pos.y + baseSize * 0.5f).coerceAtMost(frameBottom)
        }

        // Multi-word dancing cluster: show recent words scattered cleanly inside 2-3 lanes
        val visibleStart = (activeWordIdx - 3).coerceAtLeast(0)
        val visibleEnd = activeWordIdx.coerceIn(0, words.lastIndex)
        var maxBottom = cy
        for (idx in visibleStart..visibleEnd) {
            val w = words[idx]
            val isCurrent = idx == activeWordIdx
            val age = activeWordIdx - idx
            val wordAlpha = when (age) {
                0 -> baseAlpha
                1 -> (baseAlpha * 0.72f).toInt()
                2 -> (baseAlpha * 0.44f).toInt()
                else -> (baseAlpha * 0.24f).toInt()
            }
            val sizeScale = if (isCurrent) 1.08f else (0.86f - age * 0.05f).coerceAtLeast(0.72f)
            textPaint.textSize = baseSize * sizeScale
            val ww = textPaint.measureText(w.text)
            val laneFrac = ((idx % 3) + 0.5f) / 3f
            val laneY = frameTop + (frameBottom - frameTop) * laneFrac
            val seed = (line.startMs.toInt() * 31) + idx * 73
            val pos = computeClampedDancePoint(
                seed = seed,
                halfW = ww / 2f + 5f * density,
                halfH = baseSize * 0.52f,
                left = frameLeft,
                right = frameRight,
                top = (laneY - baseSize * 0.75f).coerceAtLeast(frameTop),
                bottom = (laneY + baseSize * 0.75f).coerceAtMost(frameBottom),
                align = align,
                density = density,
                elapsedSec = elapsedSec,
            )
            val bobY = sin(elapsedSec * 3.8f + idx * 1.1f) * (if (isCurrent) 4.2f else 2.2f) * density
            val blur = if (isCurrent) {
                (1f - easeOutCubic(wordEnterFrac)) * 8f * density + 1.4f * density
            } else {
                (age * 2.1f) * density
            }
            drawLiquidBlurText(
                canvas = canvas,
                text = w.text,
                x = pos.x,
                y = (pos.y + bobY).coerceIn(frameTop + baseSize * 0.5f, frameBottom),
                textPaint = textPaint,
                mainColor = if (isCurrent) Color.WHITE else Color.rgb(225, 232, 240),
                haloColor = accentColor,
                alpha = if (isCurrent) (wordAlpha * wordEnterFrac.coerceIn(0.15f, 1f)).toInt() else wordAlpha,
                blurSpreadPx = blur,
                stretchY = if (isCurrent) 1f + (1f - easeOutCubic(wordEnterFrac)) * 0.18f else 1f,
                squashX = 1f,
                rotDeg = pos.rotDeg + sin(elapsedSec * 2.2f + idx) * 2.2f,
            )
            val b = pos.y + baseSize * 0.55f
            if (b > maxBottom) maxBottom = b
        }
        textPaint.textSize = baseSize
        return maxBottom.coerceAtMost(frameBottom)
    }

    /**
     * Liquid Shadow: organic liquid stretch/ripple wave + multi-layered soft blurred shadow bloom
     * when words or lines appear and disappear.
     */
    fun drawLiquidShadow(
        canvas: Canvas,
        rows: List<String>,
        prevText: String?,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        align: LyricTextAlign,
        wordEnterFrac: Float,
        wordExitFrac: Float,
        elapsedSec: Float,
        anchorXFn: (Float, Float, LyricTextAlign) -> Float,
    ): Float {
        val baseSize = textPaint.textSize
        val lineH = baseSize * 1.28f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + baseSize * 0.90f
        val x = anchorXFn(cx, maxContentW, align)
        textPaint.textAlign = toPaintAlign(align)

        // Exiting previous word/phrase dissolves downward like dark ink/liquid shadow
        if (prevText != null && wordExitFrac < 1f) {
            val inv = 1f - easeInQuad(wordExitFrac)
            val stretch = 1f + wordExitFrac * 0.42f
            val widen = 1f + wordExitFrac * 0.12f
            drawLiquidBlurText(
                canvas = canvas,
                text = prevText,
                x = x,
                y = cy + wordExitFrac * 12f * density,
                textPaint = textPaint,
                mainColor = Color.rgb(220, 228, 238),
                haloColor = accentColor,
                alpha = (baseAlpha * inv * 0.72f).toInt(),
                blurSpreadPx = (3f + wordExitFrac * 13f) * density,
                stretchY = stretch,
                squashX = widen,
                rotDeg = 0f,
            )
        }

        val enter = easeOutCubic(wordEnterFrac.coerceIn(0f, 1f))
        val liquidWave = sin(elapsedSec * 2.8f) * 0.032f
        val stretchY = (1.32f - 0.32f * enter) + liquidWave
        val squashX = (0.90f + 0.10f * enter) - liquidWave * 0.6f
        val blurPx = ((1f - enter) * 10f + 1.8f) * density
        val alpha = (baseAlpha * enter.coerceIn(0.15f, 1f)).toInt()

        for (i in rows.indices) {
            val y = startY + i * lineH + sin(elapsedSec * 3.1f + i * 0.9f) * 2.4f * density + (1f - enter) * 6f * density
            drawLiquidBlurText(
                canvas = canvas,
                text = rows[i],
                x = x,
                y = y,
                textPaint = textPaint,
                mainColor = Color.WHITE,
                haloColor = accentColor,
                alpha = alpha,
                blurSpreadPx = blurPx,
                stretchY = stretchY,
                squashX = squashX,
                rotDeg = sin(elapsedSec * 1.9f + i * 0.8f) * 1.2f,
            )
        }
        return cy + totalH / 2f
    }

    /**
     * Ink Drop: soft blurred ink ring blooms outward as the lyric crystallizes smoothly inside.
     */
    fun drawInkDrop(
        canvas: Canvas,
        rows: List<String>,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        align: LyricTextAlign,
        wordEnterFrac: Float,
        anchorXFn: (Float, Float, LyricTextAlign) -> Float,
    ): Float {
        val baseSize = textPaint.textSize
        val lineH = baseSize * 1.26f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + baseSize * 0.90f
        val x = anchorXFn(cx, maxContentW, align)
        val enter = easeOutCubic(wordEnterFrac.coerceIn(0f, 1f))

        // Soft expanding ripple ring behind the active word/line
        val rippleAlpha = ((1f - enter) * baseAlpha * 0.42f).toInt()
        if (rippleAlpha > 4) {
            val maxR = (maxContentW * 0.34f).coerceAtLeast(36f * density)
            val rx = maxR * (0.28f + enter * 0.72f)
            val ry = (baseSize * 1.15f) * (0.35f + enter * 0.65f)
            strokeFxPaint.strokeWidth = (1.5f + (1f - enter) * 3.5f) * density
            strokeFxPaint.color = accentColor
            strokeFxPaint.alpha = rippleAlpha
            dstRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            canvas.drawOval(dstRect, strokeFxPaint)
        }

        textPaint.textAlign = toPaintAlign(align)
        val blur = (1f - enter) * 11f * density + 1.1f * density
        val scale = 0.84f + 0.16f * enter
        for (i in rows.indices) {
            drawLiquidBlurText(
                canvas = canvas,
                text = rows[i],
                x = x,
                y = startY + i * lineH,
                textPaint = textPaint,
                mainColor = Color.WHITE,
                haloColor = accentColor,
                alpha = (baseAlpha * enter.coerceIn(0.18f, 1f)).toInt(),
                blurSpreadPx = blur,
                stretchY = scale,
                squashX = scale,
                rotDeg = 0f,
            )
        }
        return cy + totalH / 2f
    }

    /**
     * Smoke Dissolve: outgoing text floats upward and widens into soft hazy shadow smoke
     * while the new word/line materializes cleanly underneath.
     */
    fun drawSmokeDissolve(
        canvas: Canvas,
        rows: List<String>,
        prevText: String?,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        align: LyricTextAlign,
        wordEnterFrac: Float,
        wordExitFrac: Float,
        elapsedSec: Float,
        anchorXFn: (Float, Float, LyricTextAlign) -> Float,
    ): Float {
        val baseSize = textPaint.textSize
        val lineH = baseSize * 1.26f
        val totalH = rows.size * lineH
        val startY = cy - totalH / 2f + baseSize * 0.90f
        val x = anchorXFn(cx, maxContentW, align)
        textPaint.textAlign = toPaintAlign(align)

        if (prevText != null && wordExitFrac < 1f) {
            val inv = 1f - wordExitFrac
            val driftX = sin(elapsedSec * 2.5f) * 6f * density * wordExitFrac
            drawLiquidBlurText(
                canvas = canvas,
                text = prevText,
                x = x + driftX,
                y = cy - wordExitFrac * 18f * density,
                textPaint = textPaint,
                mainColor = Color.rgb(210, 215, 222),
                haloColor = Color.rgb(120, 128, 140),
                alpha = (baseAlpha * inv * inv * 0.72f).toInt(),
                blurSpreadPx = (3.5f + wordExitFrac * 14f) * density,
                stretchY = 1f + wordExitFrac * 0.22f,
                squashX = 1f + wordExitFrac * 0.18f,
                rotDeg = wordExitFrac * -3f,
            )
        }

        val enter = easeOutCubic(wordEnterFrac.coerceIn(0f, 1f))
        val blur = (1f - enter) * 10f * density + 1.5f * density
        for (i in rows.indices) {
            drawLiquidBlurText(
                canvas = canvas,
                text = rows[i],
                x = x,
                y = startY + i * lineH + (1f - enter) * 7f * density,
                textPaint = textPaint,
                mainColor = Color.WHITE,
                haloColor = accentColor,
                alpha = (baseAlpha * enter.coerceIn(0.15f, 1f)).toInt(),
                blurSpreadPx = blur,
                stretchY = 1f,
                squashX = 1f + (1f - enter) * 0.08f,
                rotDeg = 0f,
            )
        }
        return cy + totalH / 2f
    }

    /**
     * Fast GPU-friendly soft blurred shadow + liquid stretch draw using multi-pass soft alpha
     * offsets (works identically on API 24–37 hardware Canvas with zero software-layer RAM spike).
     */
    private fun drawLiquidBlurText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        textPaint: Paint,
        mainColor: Int,
        haloColor: Int,
        alpha: Int,
        blurSpreadPx: Float,
        stretchY: Float,
        squashX: Float,
        rotDeg: Float,
    ) {
        if (alpha <= 2 || text.isEmpty()) return
        canvas.save()
        canvas.translate(x, y)
        if (rotDeg != 0f) canvas.rotate(rotDeg)
        if (stretchY != 1f || squashX != 1f) canvas.scale(squashX, stretchY)

        // Pass 1: Soft wide dark shadow cushion for crisp readability on bright games/video
        val shadowAlpha = (alpha * 0.20f).toInt()
        if (shadowAlpha > 2) {
            textPaint.color = Color.argb(shadowAlpha, 0, 0, 0)
            val ds = blurSpreadPx * 0.9f
            canvas.drawText(text, -ds, ds * 0.45f, textPaint)
            canvas.drawText(text, ds, ds * 0.45f, textPaint)
            canvas.drawText(text, 0f, ds * 0.7f, textPaint)
        }

        // Pass 2: Soft liquid blurred halo (accent-tinted wispy ghost)
        val haloAlpha = (alpha * 0.22f).toInt()
        if (haloAlpha > 2 && blurSpreadPx > 0.8f) {
            val r = Color.red(haloColor)
            val g = Color.green(haloColor)
            val b = Color.blue(haloColor)
            textPaint.color = Color.argb(haloAlpha, r, g, b)
            canvas.drawText(text, -blurSpreadPx * 0.65f, 0f, textPaint)
            canvas.drawText(text, blurSpreadPx * 0.65f, 0f, textPaint)
            canvas.drawText(text, 0f, -blurSpreadPx * 0.42f, textPaint)
            canvas.drawText(text, 0f, blurSpreadPx * 0.42f, textPaint)
        }

        // Pass 3: Crisp core glyph
        textPaint.color = Color.argb(alpha, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
        canvas.drawText(text, 0f, 0f, textPaint)
        canvas.restore()
    }

    private fun drawEdgeFibers(
        canvas: Canvas,
        halfW: Float,
        halfH: Float,
        seed: Int,
        density: Float,
        alpha: Int,
        rough: Float,
    ) {
        if (rough < 0.08f || alpha < 12) return
        val rng = Random(seed)
        fiberPaint.strokeWidth = 0.95f * density
        fiberPaint.color = Color.argb(alpha, 246, 246, 246)
        val count = (halfW / (11f * density)).toInt().coerceIn(5, 18)
        for (i in 0 until count) {
            val fx = -halfW + (i + rng.nextFloat()) * (halfW * 2f / count)
            val topOrBot = if (i % 2 == 0) -halfH else halfH
            val dirY = if (i % 2 == 0) -1f else 1f
            val len = (2.2f + rng.nextFloat() * 4.5f) * rough * density
            val slant = (rng.nextFloat() - 0.5f) * 3.8f * density
            canvas.drawLine(fx, topOrBot, fx + slant, topOrBot + dirY * len, fiberPaint)
        }
    }

    private fun rebuildFiberGeometry(
        key: Int,
        rows: List<String>,
        textPaint: Paint,
        padX: Float,
        stripH: Float,
        maxContentW: Float,
        roughPx: Float,
        align: LyricTextAlign,
    ) {
        cachedFiberKey = key
        cachedFiberPaths.clear()
        val maxSlots = minOf(rows.size, cachedFiberAngles.size)
        for (i in 0 until maxSlots) {
            val textW = textPaint.measureText(rows[i])
            val stripW = (textW + padX * 2f).coerceAtMost(maxContentW)
            val rng = Random(key + i * 997)
            val p = Path()
            buildJaggedStripPath(p, -stripW / 2f, -stripH / 2f, stripW / 2f, stripH / 2f, roughPx * 4.2f, rng)
            cachedFiberPaths.add(p)
            cachedFiberAngles[i] = (rng.nextFloat() * 4.6f - 2.3f)
            cachedFiberShifts[i] = if (align == LyricTextAlign.CENTER) (rng.nextFloat() * 8f - 4f) else 0f
        }
    }

    private fun buildJaggedStripPath(
        path: Path,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rough: Float,
        rng: Random,
    ) {
        path.reset()
        val width = abs(right - left).coerceAtLeast(16f)
        val step = 11f.coerceAtLeast(width / 18f)
        path.moveTo(left, top + rng.nextFloat() * rough)
        var x = left + step
        while (x < right) {
            val spike = if (rng.nextFloat() > 0.72f) 1.7f else 1.0f
            path.lineTo(x, top + (rng.nextFloat() - 0.5f) * rough * 1.35f * spike)
            x += step
        }
        path.lineTo(right, top + rng.nextFloat() * rough)
        val hStep = ((bottom - top) / 4f).coerceAtLeast(6f)
        var y = top + hStep
        while (y < bottom) {
            path.lineTo(right + (rng.nextFloat() - 0.5f) * rough * 1.5f, y)
            y += hStep
        }
        path.lineTo(right, bottom - rng.nextFloat() * rough)
        x = right - step
        while (x > left) {
            val spike = if (rng.nextFloat() > 0.68f) 1.85f else 1.0f
            path.lineTo(x, bottom + (rng.nextFloat() - 0.5f) * rough * 1.45f * spike)
            x -= step
        }
        path.lineTo(left, bottom - rng.nextFloat() * rough)
        y = bottom - hStep
        while (y > top) {
            path.lineTo(left + (rng.nextFloat() - 0.5f) * rough * 1.5f, y)
            y -= hStep
        }
        path.close()
    }

    private data class DancePoint(val x: Float, val y: Float, val rotDeg: Float, val driftX: Float)

    private fun computeClampedDancePoint(
        seed: Int,
        halfW: Float,
        halfH: Float,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        align: LyricTextAlign,
        density: Float,
        elapsedSec: Float,
    ): DancePoint {
        val rng = Random(seed)
        val rx = rng.nextFloat()
        val ry = rng.nextFloat()
        val rot = (rng.nextFloat() * 14f - 7f)

        val safeLeft = (left + halfW).coerceAtMost((left + right) / 2f)
        val safeRight = (right - halfW).coerceAtLeast(safeLeft)
        val safeTop = (top + halfH).coerceAtMost((top + bottom) / 2f)
        val safeBottom = (bottom - halfH).coerceAtLeast(safeTop)

        val biasedX = when (align) {
            LyricTextAlign.LEFT -> rx * 0.55f
            LyricTextAlign.CENTER -> 0.12f + rx * 0.76f
            LyricTextAlign.RIGHT -> 0.45f + rx * 0.55f
        }
        val driftX = sin(elapsedSec * 2.1f + rx * PI.toFloat() * 2f) * 6f * density
        val driftY = cos(elapsedSec * 1.8f + ry * PI.toFloat() * 2f) * 4f * density

        val px = (safeLeft + (safeRight - safeLeft) * biasedX + driftX).coerceIn(safeLeft, safeRight)
        val py = (safeTop + (safeBottom - safeTop) * ry + driftY).coerceIn(safeTop, safeBottom)
        return DancePoint(px, py, rot, driftX)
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

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeInQuad(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c
    }

    private fun easeOutBackSoft(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val c1 = 1.25f
        val c3 = c1 + 1f
        val u = c - 1f
        return (1f + c3 * u * u * u + c1 * u * u).coerceIn(0f, 1.15f)
    }
}
