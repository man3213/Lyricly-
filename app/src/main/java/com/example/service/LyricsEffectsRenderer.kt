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
import com.example.data.LyricAnimationStyle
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
 * Lightweight, low-allocation renderer for Lyricly's special & dancing lyric styles:
 * - TORN_FIBER_BW (real macro B&W torn paper fiber collage from bundled drawable)
 * - DANCING_SCATTER (frame-clamped dancing words on B&W torn-fiber cutouts)
 * - GRAFFITI_SPRAY (animated aerosol mist + wet paint drips + street graffiti outline)
 * - COMIC_POP (animated liquid waves + drifting clouds + flapping birds + comic starburst badge)
 */
internal class LyricsSpecialEffects(private val context: Context) {

    private var tornFiberBitmap: Bitmap? = null
    private var tornFiberAttempted = false

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dstRect = RectF()
    private val srcRect = Rect()
    private val scratchPath = Path()
    private val backdropPath = Path()
    private val birdPath = Path()

    private var cachedFiberKey: Int = 0
    private val cachedFiberPaths = ArrayList<Path>(6)
    private val cachedFiberAngles = FloatArray(6)
    private val cachedFiberShifts = FloatArray(6)

    private fun ensureTornFiberBitmap(): Bitmap? {
        tornFiberBitmap?.let { if (!it.isRecycled) return it }
        if (tornFiberAttempted) return null
        tornFiberAttempted = true
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inScaled = false
        }
        tornFiberBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.bg_torn_fiber_bw, opts)
        }.getOrNull()
        return tornFiberBitmap
    }

    fun releaseUnusedBitmap(needsFiberBitmap: Boolean) {
        if (!needsFiberBitmap) {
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

            canvas.save()
            canvas.translate(2.5f * density, 4.5f * density)
            shadowPaint.alpha = (baseAlpha * 0.62f).toInt()
            canvas.drawPath(path, shadowPaint)
            canvas.restore()

            drawTornPaperSurface(canvas, path, bmp, stripW, stripH, baseAlpha, useDarkStrip)
            drawEdgeFibers(canvas, stripW / 2f, stripH / 2f, (lineStartMs.toInt() * 17) + i * 131, density, (baseAlpha * 0.85f).toInt(), settings.paperRoughness)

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
     * Unified non-overlapping frame-clamped "Menari Bebas" renderer powering:
     * - DANCING_SCATTER (real B&W torn paper fiber cutouts)
     * - GRAFFITI_SPRAY (animated aerosol mist + flowing drips + bold street outline)
     * - COMIC_POP (animated cartoon waves + clouds + flying birds + comic burst bubble)
     */
    fun drawDancingStyle(
        style: LyricAnimationStyle,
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
        paperRoughness: Float,
    ): Float {
        if (words.isEmpty()) return cy
        val bmp = if (style == LyricAnimationStyle.DANCING_SCATTER) ensureTornFiberBitmap() else null
        val baseSize = textPaint.textSize
        textPaint.textAlign = Paint.Align.CENTER

        val frameLeft = (cx - maxContentW / 2f).coerceAtLeast(8f * density)
        val frameRight = (cx + maxContentW / 2f).coerceAtMost(viewW - 8f * density)
        val frameTop = (viewH * 0.10f).coerceAtLeast(10f * density)
        val frameBottom = (viewH * 0.90f).coerceAtMost(viewH - 10f * density)

        // Lightweight living ambient backgrounds (zero allocations, GPU-friendly for gaming)
        when (style) {
            LyricAnimationStyle.GRAFFITI_SPRAY -> drawGraffitiSprayBackdrop(
                canvas = canvas,
                left = frameLeft,
                top = frameTop,
                right = frameRight,
                bottom = frameBottom,
                accentColor = accentColor,
                baseAlpha = baseAlpha,
                density = density,
                elapsedSec = elapsedSec,
                wordEnterFrac = wordEnterFrac,
                wordSeed = (line.startMs.toInt() * 13) + activeWordIdx * 41,
            )
            LyricAnimationStyle.COMIC_POP -> drawCartoonBackdrop(
                canvas = canvas,
                left = frameLeft,
                top = frameTop,
                right = frameRight,
                bottom = frameBottom,
                accentColor = accentColor,
                baseAlpha = baseAlpha,
                density = density,
                elapsedSec = elapsedSec,
                wordEnterFrac = wordEnterFrac,
            )
            else -> Unit
        }

        val fmBase = textPaint.fontMetrics
        val padX = when (style) {
            LyricAnimationStyle.COMIC_POP -> 15f * density
            else -> 11f * density
        }
        val padY = when (style) {
            LyricAnimationStyle.COMIC_POP -> 7.5f * density
            else -> 5.5f * density
        }

        if (singleWordOnly) {
            // Brief crisp exit for the outgoing word (<140ms) only when transitioning
            if (prevWord != null && wordExitFrac < 1f) {
                val exitInv = 1f - easeInQuad(wordExitFrac)
                val pw = textPaint.measureText(prevWord.text)
                val stripW = (pw + padX * 2f).coerceAtMost(frameRight - frameLeft)
                val stripH = ((fmBase.descent - fmBase.ascent) + padY * 2f).coerceAtLeast(28f * density)
                val pos = computeClampedDancePoint(
                    seed = (line.startMs.toInt() * 31) + (activeWordIdx - 1) * 73,
                    halfW = stripW / 2f + 2f * density,
                    halfH = stripH / 2f + 2f * density,
                    left = frameLeft,
                    right = frameRight,
                    top = frameTop,
                    bottom = frameBottom,
                    align = align,
                    density = density,
                    elapsedSec = elapsedSec,
                )
                drawSingleChip(
                    style = style,
                    canvas = canvas,
                    text = prevWord.text,
                    bmp = bmp,
                    textPaint = textPaint,
                    cx = pos.x + pos.driftX * 0.45f,
                    cy = pos.y - wordExitFrac * 10f * density,
                    stripW = stripW,
                    stripH = stripH,
                    rotDeg = pos.rotDeg + wordExitFrac * 5f,
                    scaleX = 1f - wordExitFrac * 0.14f,
                    scaleY = 1f - wordExitFrac * 0.14f,
                    alpha = (baseAlpha * exitInv * 0.72f).toInt(),
                    wordIdx = (activeWordIdx - 1).coerceAtLeast(0),
                    seed = (line.startMs.toInt() * 17) + (activeWordIdx - 1) * 131,
                    density = density,
                    paperRoughness = paperRoughness,
                    accentColor = accentColor,
                    isCurrent = false,
                )
            }

            val activeWord = words[activeWordIdx.coerceIn(0, words.lastIndex)]
            val aw = textPaint.measureText(activeWord.text)
            val stripW = (aw + padX * 2.2f).coerceAtMost(frameRight - frameLeft)
            val stripH = ((fmBase.descent - fmBase.ascent) + padY * 2.2f).coerceAtLeast(30f * density)
            val enterEase = easeOutBackSoft(wordEnterFrac)
            val pos = computeClampedDancePoint(
                seed = (line.startMs.toInt() * 31) + activeWordIdx * 73,
                halfW = stripW / 2f + 2f * density,
                halfH = stripH / 2f + 2f * density,
                left = frameLeft,
                right = frameRight,
                top = frameTop,
                bottom = frameBottom,
                align = align,
                density = density,
                elapsedSec = elapsedSec,
            )
            val bobY = sin(elapsedSec * 4.2f + activeWordIdx * 1.3f) * 3.5f * density
            drawSingleChip(
                style = style,
                canvas = canvas,
                text = activeWord.text,
                bmp = bmp,
                textPaint = textPaint,
                cx = pos.x,
                cy = (pos.y + bobY + (1f - enterEase) * 6f * density).coerceIn(
                    frameTop + stripH / 2f,
                    (frameBottom - stripH / 2f).coerceAtLeast(frameTop + stripH / 2f),
                ),
                stripW = stripW,
                stripH = stripH,
                rotDeg = pos.rotDeg + sin(elapsedSec * 3.1f + activeWordIdx) * 2.8f,
                scaleX = 0.86f + 0.14f * enterEase,
                scaleY = 0.86f + 0.14f * enterEase,
                alpha = (baseAlpha * wordEnterFrac.coerceIn(0.24f, 1f)).toInt(),
                wordIdx = activeWordIdx,
                seed = (line.startMs.toInt() * 17) + activeWordIdx * 131,
                density = density,
                paperRoughness = paperRoughness,
                accentColor = accentColor,
                isCurrent = true,
            )
            return (pos.y + stripH / 2f).coerceAtMost(frameBottom)
        }

        // Multi-word staggered non-overlapping vertical lanes inside the frame
        val visibleStart = (activeWordIdx - 2).coerceAtLeast(0)
        val visibleEnd = activeWordIdx.coerceIn(0, words.lastIndex)
        val count = (visibleEnd - visibleStart + 1).coerceAtLeast(1)
        val frameH = (frameBottom - frameTop).coerceAtLeast(60f * density)
        val frameW = (frameRight - frameLeft).coerceAtLeast(80f * density)
        val laneStep = frameH / count.toFloat()
        var maxBottom = cy

        for (slot in 0 until count) {
            val idx = visibleStart + slot
            val w = words[idx]
            val isCurrent = idx == activeWordIdx
            val age = activeWordIdx - idx
            val wordAlpha = when (age) {
                0 -> baseAlpha
                1 -> (baseAlpha * 0.90f).toInt()
                else -> (baseAlpha * 0.76f).toInt()
            }
            val sizeScale = if (isCurrent) 1.05f else (0.87f - (age - 1) * 0.05f).coerceAtLeast(0.75f)
            textPaint.textSize = baseSize * sizeScale
            val fm = textPaint.fontMetrics
            val textW = textPaint.measureText(w.text)
            val stripW = (textW + padX * 1.95f).coerceAtMost(frameW * 0.92f)
            val stripH = ((fm.descent - fm.ascent) + padY * 1.7f).coerceAtMost(laneStep * 0.92f).coerceAtLeast(24f * density)

            val laneCy = frameTop + laneStep * (slot + 0.5f)
            val rng = Random((line.startMs.toInt() * 31) + idx * 73)
            val jitterRot = when (style) {
                LyricAnimationStyle.GRAFFITI_SPRAY -> rng.nextFloat() * 14f - 7f
                LyricAnimationStyle.COMIC_POP -> rng.nextFloat() * 11f - 5.5f
                else -> rng.nextFloat() * 9f - 4.5f
            }
            val baseXFrac = when (align) {
                LyricTextAlign.LEFT -> if (slot % 2 == 0) 0.14f else 0.42f
                LyricTextAlign.RIGHT -> if (slot % 2 == 0) 0.86f else 0.58f
                LyricTextAlign.CENTER -> when (slot % 3) {
                    0 -> 0.28f + rng.nextFloat() * 0.14f
                    1 -> 0.58f + rng.nextFloat() * 0.14f
                    else -> 0.42f + rng.nextFloat() * 0.16f
                }
            }
            val minX = frameLeft + stripW / 2f + 2f * density
            val maxX = (frameRight - stripW / 2f - 2f * density).coerceAtLeast(minX)
            val driftX = sin(elapsedSec * 2.2f + idx * 1.4f) * 5.5f * density
            val bobY = sin(elapsedSec * 3.6f + idx * 1.1f) * (if (isCurrent) 3.8f else 1.8f) * density
            val px = (minX + (maxX - minX) * baseXFrac + driftX).coerceIn(minX, maxX)
            val py = (laneCy + bobY).coerceIn(frameTop + stripH / 2f, (frameBottom - stripH / 2f).coerceAtLeast(frameTop + stripH / 2f))

            val enterEase = if (isCurrent) easeOutBackSoft(wordEnterFrac) else 1f
            drawSingleChip(
                style = style,
                canvas = canvas,
                text = w.text,
                bmp = bmp,
                textPaint = textPaint,
                cx = px,
                cy = py + if (isCurrent) (1f - enterEase) * 5f * density else 0f,
                stripW = stripW,
                stripH = stripH,
                rotDeg = jitterRot + sin(elapsedSec * 2.2f + idx) * 2.2f,
                scaleX = if (isCurrent) 0.88f + 0.12f * enterEase else 1f,
                scaleY = if (isCurrent) 0.88f + 0.12f * enterEase else 1f,
                alpha = if (isCurrent) (wordAlpha * wordEnterFrac.coerceIn(0.26f, 1f)).toInt() else wordAlpha,
                wordIdx = idx,
                seed = (line.startMs.toInt() * 17) + idx * 131,
                density = density,
                paperRoughness = paperRoughness,
                accentColor = accentColor,
                isCurrent = isCurrent,
            )
            val b = py + stripH / 2f
            if (b > maxBottom) maxBottom = b
        }
        textPaint.textSize = baseSize
        return maxBottom.coerceAtMost(frameBottom)
    }

    private fun drawSingleChip(
        style: LyricAnimationStyle,
        canvas: Canvas,
        text: String,
        bmp: Bitmap?,
        textPaint: Paint,
        cx: Float,
        cy: Float,
        stripW: Float,
        stripH: Float,
        rotDeg: Float,
        scaleX: Float,
        scaleY: Float,
        alpha: Int,
        wordIdx: Int,
        seed: Int,
        density: Float,
        paperRoughness: Float,
        accentColor: Int,
        isCurrent: Boolean,
    ) {
        if (alpha <= 4 || text.isEmpty()) return
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotDeg)
        canvas.scale(scaleX, scaleY)

        when (style) {
            LyricAnimationStyle.DANCING_SCATTER -> drawTornChipBody(canvas, text, bmp, textPaint, stripW, stripH, alpha, (wordIdx and 1) == 0, seed, density, paperRoughness)
            LyricAnimationStyle.GRAFFITI_SPRAY -> drawGraffitiSprayBody(canvas, text, textPaint, stripW, stripH, alpha, wordIdx, seed, density, accentColor, isCurrent)
            LyricAnimationStyle.COMIC_POP -> drawComicPopBody(canvas, text, textPaint, stripW, stripH, alpha, wordIdx, seed, density, accentColor)
            else -> Unit
        }
        canvas.restore()
    }

    private fun drawTornChipBody(
        canvas: Canvas,
        text: String,
        bmp: Bitmap?,
        textPaint: Paint,
        stripW: Float,
        stripH: Float,
        alpha: Int,
        useDarkStrip: Boolean,
        seed: Int,
        density: Float,
        paperRoughness: Float,
    ) {
        buildJaggedStripPath(scratchPath, -stripW / 2f, -stripH / 2f, stripW / 2f, stripH / 2f, paperRoughness * 3.6f * density, Random(seed))
        canvas.save()
        canvas.translate(2f * density, 3.5f * density)
        fxPaint.color = Color.argb((alpha * 0.56f).toInt(), 0, 0, 0)
        canvas.drawPath(scratchPath, fxPaint)
        canvas.restore()

        drawTornPaperSurface(canvas, scratchPath, bmp, stripW, stripH, alpha, useDarkStrip)
        drawEdgeFibers(canvas, stripW / 2f, stripH / 2f, seed + 41, density, (alpha * 0.85f).toInt(), paperRoughness)

        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        if (useDarkStrip) {
            textPaint.setShadowLayer(3f * density, 0f, 1f * density, Color.argb((alpha * 0.85f).toInt(), 0, 0, 0))
            textPaint.color = Color.argb(alpha, 250, 250, 250)
        } else {
            textPaint.setShadowLayer(1.8f * density, 0f, 0.7f * density, Color.argb((alpha * 0.4f).toInt(), 255, 255, 255))
            textPaint.color = Color.argb(alpha, 18, 18, 20)
        }
        canvas.drawText(text, 0f, baseline, textPaint)
        textPaint.clearShadowLayer()
    }

    /**
     * Graffiti Spray: vivid spray paint mist dots, subtle vertical drip ticks,
     * thick black ink outline, and crisp offset 3D street-art shadow.
     */
    private fun drawGraffitiSprayBody(
        canvas: Canvas,
        text: String,
        textPaint: Paint,
        stripW: Float,
        stripH: Float,
        alpha: Int,
        wordIdx: Int,
        seed: Int,
        density: Float,
        accentColor: Int,
        isCurrent: Boolean,
    ) {
        val sprayColor = pickPopColor(wordIdx, accentColor)
        val rng = Random(seed)
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        // Subtle spray paint cloud & splatter dots behind text
        fxPaint.color = Color.argb((alpha * 0.24f).toInt(), Color.red(sprayColor), Color.green(sprayColor), Color.blue(sprayColor))
        dstRect.set(-stripW * 0.56f, -stripH * 0.48f, stripW * 0.56f, stripH * 0.48f)
        canvas.drawOval(dstRect, fxPaint)

        val dotCount = if (isCurrent) 14 else 8
        for (i in 0 until dotCount) {
            val dx = (rng.nextFloat() - 0.5f) * stripW * 1.18f
            val dy = (rng.nextFloat() - 0.5f) * stripH * 1.28f
            val r = (1.1f + rng.nextFloat() * 2.4f) * density
            fxPaint.color = if (i % 3 == 0) {
                Color.argb((alpha * 0.65f).toInt(), 255, 255, 255)
            } else {
                Color.argb((alpha * 0.80f).toInt(), Color.red(sprayColor), Color.green(sprayColor), Color.blue(sprayColor))
            }
            canvas.drawCircle(dx, dy, r, fxPaint)
        }

        // Paint drip ticks hanging slightly off the bottom
        val drips = 2 + (wordIdx % 2)
        fiberPaint.strokeWidth = 2.6f * density
        fiberPaint.color = Color.argb((alpha * 0.85f).toInt(), Color.red(sprayColor), Color.green(sprayColor), Color.blue(sprayColor))
        for (d in 0 until drips) {
            val dx = (rng.nextFloat() - 0.5f) * stripW * 0.62f
            val topY = stripH * 0.22f
            val dripLen = (5f + rng.nextFloat() * 8f) * density
            canvas.drawLine(dx, topY, dx, topY + dripLen, fiberPaint)
            fxPaint.color = fiberPaint.color
            canvas.drawCircle(dx, topY + dripLen, 1.8f * density, fxPaint)
        }

        // Hard offset black comic shadow
        outlinePaint.textSize = textPaint.textSize
        outlinePaint.typeface = textPaint.typeface
        outlinePaint.textAlign = Paint.Align.CENTER
        outlinePaint.strokeWidth = 5.5f * density
        outlinePaint.color = Color.argb((alpha * 0.92f).toInt(), 10, 10, 12)
        canvas.drawText(text, 3.2f * density, baseline + 3.6f * density, outlinePaint)

        // Thick black street outline
        outlinePaint.strokeWidth = 5.0f * density
        outlinePaint.color = Color.argb(alpha, 12, 12, 14)
        canvas.drawText(text, 0f, baseline, outlinePaint)

        // Vibrant graffiti fill
        textPaint.color = Color.argb(alpha, Color.red(sprayColor), Color.green(sprayColor), Color.blue(sprayColor))
        canvas.drawText(text, 0f, baseline, textPaint)

        // Tiny crisp white top-edge highlight pass
        textPaint.color = Color.argb((alpha * 0.35f).toInt(), 255, 255, 255)
        canvas.drawText(text, -0.6f * density, baseline - 1.1f * density, textPaint)
    }

    /**
     * Comic Pop!: punchy starburst comic-book bubble with hard black border,
     * solid offset drop shadow, vibrant pop background, and bold cartoon ink text.
     */
    private fun drawComicPopBody(
        canvas: Canvas,
        text: String,
        textPaint: Paint,
        stripW: Float,
        stripH: Float,
        alpha: Int,
        wordIdx: Int,
        seed: Int,
        density: Float,
        accentColor: Int,
    ) {
        val popBg = when (wordIdx % 4) {
            0 -> Color.rgb(255, 224, 51)  // Comic yellow
            1 -> Color.rgb(255, 255, 255) // Speech bubble white
            2 -> accentColor              // User theme accent
            else -> Color.rgb(255, 94, 98) // Pop coral red
        }
        val useDarkInk = luminance(popBg) > 0.52f

        buildComicBurstPath(scratchPath, stripW * 0.53f, stripH * 0.56f, Random(seed))

        // Solid offset black comic shadow
        canvas.save()
        canvas.translate(3.5f * density, 4.2f * density)
        fxPaint.color = Color.argb((alpha * 0.92f).toInt(), 12, 12, 14)
        canvas.drawPath(scratchPath, fxPaint)
        canvas.restore()

        // Bubble fill
        fxPaint.color = Color.argb(alpha, Color.red(popBg), Color.green(popBg), Color.blue(popBg))
        canvas.drawPath(scratchPath, fxPaint)

        // Crisp thick comic ink outline
        outlinePaint.strokeWidth = 2.6f * density
        outlinePaint.color = Color.argb(alpha, 12, 12, 14)
        canvas.drawPath(scratchPath, outlinePaint)

        // Bold cartoon lettering
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        outlinePaint.textSize = textPaint.textSize
        outlinePaint.typeface = textPaint.typeface
        outlinePaint.textAlign = Paint.Align.CENTER
        if (!useDarkInk) {
            outlinePaint.strokeWidth = 3.2f * density
            outlinePaint.color = Color.argb(alpha, 12, 12, 14)
            canvas.drawText(text, 0f, baseline, outlinePaint)
            textPaint.color = Color.argb(alpha, 255, 255, 255)
        } else {
            textPaint.color = Color.argb(alpha, 15, 15, 18)
        }
        canvas.drawText(text, 0f, baseline, textPaint)
    }

    /**
     * Animated Graffiti Spray backdrop: drifting aerosol mist plumes, word-triggered
     * expanding spray-can puffs, and smooth flowing liquid paint drips.
     */
    private fun drawGraffitiSprayBackdrop(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        accentColor: Int,
        baseAlpha: Int,
        density: Float,
        elapsedSec: Float,
        wordEnterFrac: Float,
        wordSeed: Int,
    ) {
        val w = (right - left).coerceAtLeast(40f * density)
        val h = (bottom - top).coerceAtLeast(40f * density)
        val r = 16f * density
        dstRect.set(left, top, right, bottom)
        canvas.save()
        backdropPath.reset()
        backdropPath.addRoundRect(dstRect, r, r, Path.Direction.CW)
        canvas.clipPath(backdropPath)

        // Deep subtle urban mist base
        fxPaint.color = Color.argb((baseAlpha * 0.24f).toInt(), 12, 14, 22)
        canvas.drawRect(dstRect, fxPaint)

        // Drifting layered aerosol paint clouds (zero BlurMaskFilter for fast gaming FPS)
        val c1 = accentColor
        val c2 = Color.rgb(255, 92, 138)
        val c3 = Color.rgb(66, 245, 194)
        for (i in 0 until 4) {
            val col = when (i) {
                0 -> c1
                1 -> c2
                2 -> c3
                else -> Color.rgb(255, 224, 51)
            }
            val cx = left + w * (0.18f + i * 0.22f) + sin(elapsedSec * (0.65f + i * 0.14f) + i * 1.9f) * w * 0.10f
            val cy = top + h * (0.35f + (i % 2) * 0.30f) + cos(elapsedSec * (0.55f + i * 0.12f) + i) * h * 0.14f
            val rx = (28f + (i % 3) * 14f) * density
            val ry = (18f + (i % 2) * 10f) * density
            fxPaint.color = Color.argb((baseAlpha * 0.11f).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            dstRect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            canvas.drawOval(dstRect, fxPaint)
            fxPaint.color = Color.argb((baseAlpha * 0.08f).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            dstRect.set(cx - rx * 1.45f, cy - ry * 1.45f, cx + rx * 1.45f, cy + ry * 1.45f)
            canvas.drawOval(dstRect, fxPaint)
        }

        // Animated liquid paint drips flowing smoothly downward from the top mist edge
        val dripCount = 6
        fiberPaint.strokeWidth = 3.2f * density
        for (d in 0 until dripCount) {
            val col = pickPopColor(d, accentColor)
            val dx = left + w * (0.09f + d * 0.16f)
            val cycle = (elapsedSec * (0.28f + (d % 3) * 0.08f) + d * 0.37f) % 1f
            val len = h * (0.10f + 0.30f * sin(cycle * PI.toFloat()).coerceAtLeast(0f))
            val dripAlpha = (baseAlpha * (0.30f - 0.12f * cycle)).toInt().coerceAtLeast(8)
            fiberPaint.color = Color.argb(dripAlpha, Color.red(col), Color.green(col), Color.blue(col))
            canvas.drawLine(dx, top, dx, top + len, fiberPaint)
            fxPaint.color = Color.argb((dripAlpha * 1.25f).toInt().coerceAtMost(255), Color.red(col), Color.green(col), Color.blue(col))
            canvas.drawCircle(dx, top + len, 2.7f * density, fxPaint)
        }

        // Word-synced aerosol spray puff burst (expands & fades out as each word pops in)
        val puffT = wordEnterFrac.coerceIn(0f, 1f)
        val puffAlpha = (1f - puffT) * 0.52f
        if (puffAlpha > 0.02f) {
            val rng = Random(wordSeed)
            val burstCx = left + w * (0.25f + rng.nextFloat() * 0.5f)
            val burstCy = top + h * (0.25f + rng.nextFloat() * 0.5f)
            val burstCol = pickPopColor(abs(wordSeed), accentColor)
            val maxR = (38f + puffT * 46f) * density
            for (s in 0 until 10) {
                val angle = (s.toFloat() / 10f) * (2f * PI.toFloat()) + rng.nextFloat() * 0.35f
                val dist = maxR * (0.35f + rng.nextFloat() * 0.65f) * (0.4f + 0.6f * puffT)
                val sx = burstCx + cos(angle) * dist
                val sy = burstCy + sin(angle) * dist
                val dotR = (1.6f + rng.nextFloat() * 2.8f) * density * (1f - puffT * 0.4f)
                fxPaint.color = Color.argb((baseAlpha * puffAlpha).toInt(), Color.red(burstCol), Color.green(burstCol), Color.blue(burstCol))
                canvas.drawCircle(sx, sy, dotR, fxPaint)
            }
        }

        // Slowly floating ambient spray dust specks
        for (i in 0 until 8) {
            val x = left + ((elapsedSec * (10f + (i % 3) * 6f) * density + i * w * 0.17f) % w)
            val y = top + h * (0.16f + (i * 0.11f) % 0.72f) + sin(elapsedSec * 1.4f + i) * 5f * density
            val col = if (i % 2 == 0) Color.WHITE else pickPopColor(i, accentColor)
            fxPaint.color = Color.argb((baseAlpha * 0.34f).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            canvas.drawCircle(x, y, (1.1f + (i % 2) * 0.9f) * density, fxPaint)
        }

        canvas.restore()
    }

    /**
     * Animated Cartoon Pop backdrop: rolling double-layer liquid/ocean waves,
     * drifting cartoon clouds, flapping bird silhouettes gliding across the frame,
     * and subtle pop speed-lines on new word hits.
     */
    private fun drawCartoonBackdrop(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        accentColor: Int,
        baseAlpha: Int,
        density: Float,
        elapsedSec: Float,
        wordEnterFrac: Float,
    ) {
        val w = (right - left).coerceAtLeast(40f * density)
        val h = (bottom - top).coerceAtLeast(40f * density)
        val r = 16f * density
        dstRect.set(left, top, right, bottom)
        canvas.save()
        backdropPath.reset()
        backdropPath.addRoundRect(dstRect, r, r, Path.Direction.CW)
        canvas.clipPath(backdropPath)

        // Soft cartoon sky wash tint
        fxPaint.color = Color.argb((baseAlpha * 0.16f).toInt(), 56, 189, 248)
        canvas.drawRect(dstRect, fxPaint)

        // Drifting stylized cartoon clouds
        for (c in 0 until 2) {
            val speed = if (c == 0) 14f else 9f
            val rawX = ((elapsedSec * speed * density) + c * w * 0.56f) % (w + 64f * density)
            val cx = left - 32f * density + rawX
            val cy = top + h * (if (c == 0) 0.22f else 0.36f)
            val scale = if (c == 0) 1.0f else 0.78f
            fxPaint.color = Color.argb((baseAlpha * 0.24f).toInt(), 255, 255, 255)
            canvas.drawCircle(cx, cy, 11f * scale * density, fxPaint)
            canvas.drawCircle(cx + 12f * scale * density, cy - 3f * scale * density, 13f * scale * density, fxPaint)
            canvas.drawCircle(cx + 25f * scale * density, cy, 10f * scale * density, fxPaint)
        }

        // Flapping cartoon bird silhouettes flying gracefully left-to-right
        outlinePaint.strokeWidth = 1.9f * density
        outlinePaint.color = Color.argb((baseAlpha * 0.58f).toInt(), 255, 255, 255)
        for (b in 0 until 3) {
            val speed = (22f + b * 7f) * density
            val bx = left - 18f * density + (((elapsedSec * speed) + b * w * 0.38f) % (w + 36f * density))
            val by = top + h * (0.19f + b * 0.11f) + sin(elapsedSec * 2.2f + b * 1.7f) * 4.5f * density
            val span = (6.5f - b * 1.1f) * density
            val flap = sin(elapsedSec * (7.2f + b * 0.9f) + b * 1.3f) * (3.6f * density)
            birdPath.reset()
            birdPath.moveTo(bx - span, by - flap)
            birdPath.quadTo(bx - span * 0.45f, by - flap * 0.65f - 2.6f * density, bx, by)
            birdPath.quadTo(bx + span * 0.45f, by - flap * 0.65f - 2.6f * density, bx + span, by - flap)
            canvas.drawPath(birdPath, outlinePaint)
        }

        // Rolling double-layer liquid/ocean waves along bottom of lyric frame
        drawLiquidWaveLayer(
            canvas = canvas,
            left = left,
            right = right,
            bottom = bottom,
            baseY = bottom - h * 0.24f,
            amp = 6.5f * density,
            freq = 2.2f,
            phase = elapsedSec * 2.0f,
            color = Color.argb((baseAlpha * 0.26f).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
        )
        drawLiquidWaveLayer(
            canvas = canvas,
            left = left,
            right = right,
            bottom = bottom,
            baseY = bottom - h * 0.14f,
            amp = 5.2f * density,
            freq = 2.8f,
            phase = -elapsedSec * 2.5f + 1.4f,
            color = Color.argb((baseAlpha * 0.30f).toInt(), 56, 189, 248),
        )

        // Subtle cartoon radial pop lines on active word hit
        val popFrac = (1f - wordEnterFrac.coerceIn(0f, 1f))
        if (popFrac > 0.08f) {
            val midX = (left + right) / 2f
            val midY = (top + bottom) / 2f
            val innerR = (28f + (1f - popFrac) * 18f) * density
            val outerR = innerR + (10f + popFrac * 10f) * density
            outlinePaint.strokeWidth = 2.0f * density
            outlinePaint.color = Color.argb((baseAlpha * popFrac * 0.40f).toInt(), 255, 224, 51)
            for (i in 0 until 8) {
                val a = (i.toFloat() / 8f) * (2f * PI.toFloat())
                canvas.drawLine(
                    midX + cos(a) * innerR,
                    midY + sin(a) * innerR * 0.65f,
                    midX + cos(a) * outerR,
                    midY + sin(a) * outerR * 0.65f,
                    outlinePaint,
                )
            }
        }

        canvas.restore()
    }

    private fun drawLiquidWaveLayer(
        canvas: Canvas,
        left: Float,
        right: Float,
        bottom: Float,
        baseY: Float,
        amp: Float,
        freq: Float,
        phase: Float,
        color: Int,
    ) {
        val w = (right - left).coerceAtLeast(1f)
        val steps = 10
        backdropPath.reset()
        backdropPath.moveTo(left, bottom)
        for (i in 0..steps) {
            val frac = i.toFloat() / steps.toFloat()
            val x = left + w * frac
            val y = baseY + sin(frac * freq * PI.toFloat() * 2f + phase) * amp
            backdropPath.lineTo(x, y)
        }
        backdropPath.lineTo(right, bottom)
        backdropPath.close()
        fxPaint.color = color
        canvas.drawPath(backdropPath, fxPaint)
    }

    private fun pickPopColor(index: Int, accentColor: Int): Int = when (index % 5) {
        0 -> Color.rgb(255, 224, 51)  // Bright street yellow
        1 -> accentColor              // Active user accent
        2 -> Color.rgb(255, 92, 138)  // Bubblegum magenta
        3 -> Color.rgb(66, 245, 194)  // Mint spray cyan
        else -> Color.rgb(255, 138, 61) // Comic orange
    }

    private fun luminance(color: Int): Float {
        return (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
    }

    private fun drawTornPaperSurface(
        canvas: Canvas,
        path: Path,
        bmp: Bitmap?,
        stripW: Float,
        stripH: Float,
        alpha: Int,
        useDarkStrip: Boolean,
    ) {
        canvas.save()
        canvas.clipPath(path)
        dstRect.set(-stripW / 2f, -stripH / 2f, stripW / 2f, stripH / 2f)
        if (bmp != null && !bmp.isRecycled) {
            val bw = bmp.width
            val bh = bmp.height
            if (useDarkStrip) {
                srcRect.set(0, (bh * 0.02f).toInt(), bw, (bh * 0.68f).toInt().coerceAtLeast(12))
            } else {
                srcRect.set(0, (bh * 0.36f).toInt(), bw, bh)
            }
            bitmapPaint.alpha = alpha
            canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
            fxPaint.color = if (useDarkStrip) {
                Color.argb((alpha * 0.44f).toInt(), 8, 8, 10)
            } else {
                Color.argb((alpha * 0.25f).toInt(), 242, 242, 240)
            }
            canvas.drawRect(dstRect, fxPaint)
        } else {
            fxPaint.color = if (useDarkStrip) Color.argb(alpha, 16, 16, 19) else Color.argb(alpha, 224, 224, 222)
            canvas.drawRect(dstRect, fxPaint)
        }
        canvas.restore()
    }

    private fun drawEdgeFibers(canvas: Canvas, halfW: Float, halfH: Float, seed: Int, density: Float, alpha: Int, rough: Float) {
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

    private fun buildComicBurstPath(path: Path, rx: Float, ry: Float, rng: Random) {
        path.reset()
        val points = 14
        for (i in 0 until points) {
            val angle = (i.toFloat() / points) * (2f * PI.toFloat())
            val spike = if (i % 2 == 0) 1.08f + rng.nextFloat() * 0.14f else 0.88f + rng.nextFloat() * 0.07f
            val x = cos(angle) * rx * spike
            val y = sin(angle) * ry * spike
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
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
            val stripW = (textPaint.measureText(rows[i]) + padX * 2f).coerceAtMost(maxContentW)
            val rng = Random(key + i * 997)
            val p = Path()
            buildJaggedStripPath(p, -stripW / 2f, -stripH / 2f, stripW / 2f, stripH / 2f, roughPx * 4.2f, rng)
            cachedFiberPaths.add(p)
            cachedFiberAngles[i] = rng.nextFloat() * 4.6f - 2.3f
            cachedFiberShifts[i] = if (align == LyricTextAlign.CENTER) rng.nextFloat() * 8f - 4f else 0f
        }
    }

    private fun buildJaggedStripPath(path: Path, left: Float, top: Float, right: Float, bottom: Float, rough: Float, rng: Random) {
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
        val rot = rng.nextFloat() * 14f - 7f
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

    private fun computeRowsKey(lineStartMs: Long, rows: List<String>, roughness: Float, align: LyricTextAlign, maxWInt: Int): Int {
        var h = lineStartMs.toInt()
        h = 31 * h + (roughness * 100f).toInt()
        h = 31 * h + align.ordinal
        h = 31 * h + maxWInt
        for (i in rows.indices) h = 31 * h + rows[i].hashCode()
        return h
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
        val c1 = 1.35f
        val c3 = c1 + 1f
        val u = c - 1f
        return (1f + c3 * u * u * u + c1 * u * u).coerceIn(0f, 1.18f)
    }
}
