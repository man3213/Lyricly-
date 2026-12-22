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
 * - GRAFFITI_SPRAY (street graffiti outline + offset hard shadow + spray speckles + ink drips)
 * - COMIC_POP (comic-book starburst speech badge + bold ink stroke + punchy bounce)
 * - MARKER_TAG (diagonal brush/highlighter paint swipe + ink drips + bold tag lettering)
 * - STICKER_BOMB (thick white die-cut cartoon sticker outline + pop colors + hard shadow)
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
     * - GRAFFITI_SPRAY (street graffiti spray paint + drips + bold outlines)
     * - COMIC_POP (comic starburst speech bubble + thick black border + punchy pop)
     * - MARKER_TAG (diagonal marker paint swipe + ink streaks)
     * - STICKER_BOMB (die-cut white cartoon sticker border + vibrant pop colors)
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

        val fmBase = textPaint.fontMetrics
        val padX = when (style) {
            LyricAnimationStyle.COMIC_POP -> 15f * density
            LyricAnimationStyle.MARKER_TAG -> 14f * density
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
                LyricAnimationStyle.GRAFFITI_SPRAY, LyricAnimationStyle.MARKER_TAG -> rng.nextFloat() * 14f - 7f
                LyricAnimationStyle.COMIC_POP, LyricAnimationStyle.STICKER_BOMB -> rng.nextFloat() * 11f - 5.5f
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
            LyricAnimationStyle.MARKER_TAG -> drawMarkerTagBody(canvas, text, textPaint, stripW, stripH, alpha, wordIdx, seed, density, accentColor)
            LyricAnimationStyle.STICKER_BOMB -> drawStickerBombBody(canvas, text, textPaint, stripW, stripH, alpha, wordIdx, density, accentColor)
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
     * Street Marker: slanted highlighter/brush paint swipe streak behind bold outlined marker text.
     */
    private fun drawMarkerTagBody(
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
        val swipeColor = pickPopColor(wordIdx, accentColor)
        val rng = Random(seed)
        val hw = stripW * 0.54f
        val hh = stripH * 0.44f
        val skew = 7f * density

        scratchPath.reset()
        scratchPath.moveTo(-hw + skew, -hh + (rng.nextFloat() - 0.5f) * 3f * density)
        scratchPath.lineTo(hw + skew, -hh + (rng.nextFloat() - 0.5f) * 3f * density)
        scratchPath.lineTo(hw - skew + rng.nextFloat() * 4f * density, hh + (rng.nextFloat() - 0.5f) * 3f * density)
        scratchPath.lineTo(-hw - skew - rng.nextFloat() * 4f * density, hh + (rng.nextFloat() - 0.5f) * 3f * density)
        scratchPath.close()

        // Hard offset shadow swipe
        canvas.save()
        canvas.translate(2.8f * density, 3.5f * density)
        fxPaint.color = Color.argb((alpha * 0.72f).toInt(), 10, 10, 12)
        canvas.drawPath(scratchPath, fxPaint)
        canvas.restore()

        // Expressive marker swipe fill
        fxPaint.color = Color.argb((alpha * 0.94f).toInt(), Color.red(swipeColor), Color.green(swipeColor), Color.blue(swipeColor))
        canvas.drawPath(scratchPath, fxPaint)

        // Small dry-brush edge slashes
        fiberPaint.strokeWidth = 1.8f * density
        fiberPaint.color = fxPaint.color
        canvas.drawLine(hw + skew * 0.6f, -hh * 0.4f, hw + skew + 7f * density, -hh * 0.4f, fiberPaint)
        canvas.drawLine(-hw - skew * 0.6f, hh * 0.35f, -hw - skew - 6f * density, hh * 0.35f, fiberPaint)

        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        val useDarkText = luminance(swipeColor) > 0.56f

        outlinePaint.textSize = textPaint.textSize
        outlinePaint.typeface = textPaint.typeface
        outlinePaint.textAlign = Paint.Align.CENTER
        if (useDarkText) {
            textPaint.color = Color.argb(alpha, 14, 14, 16)
        } else {
            outlinePaint.strokeWidth = 3.6f * density
            outlinePaint.color = Color.argb(alpha, 10, 10, 12)
            canvas.drawText(text, 0f, baseline, outlinePaint)
            textPaint.color = Color.argb(alpha, 255, 255, 255)
        }
        canvas.drawText(text, 0f, baseline, textPaint)
    }

    /**
     * Cartoon Sticker: thick white die-cut sticker contour hugging bold pop-colored letters
     * with a crisp dark drop shadow underneath.
     */
    private fun drawStickerBombBody(
        canvas: Canvas,
        text: String,
        textPaint: Paint,
        stripW: Float,
        stripH: Float,
        alpha: Int,
        wordIdx: Int,
        density: Float,
        accentColor: Int,
    ) {
        val fillColor = pickPopColor(wordIdx, accentColor)
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        outlinePaint.textSize = textPaint.textSize
        outlinePaint.typeface = textPaint.typeface
        outlinePaint.textAlign = Paint.Align.CENTER

        // Soft hard shadow beneath sticker die-cut edge
        outlinePaint.strokeWidth = 9.5f * density
        outlinePaint.color = Color.argb((alpha * 0.55f).toInt(), 0, 0, 0)
        canvas.drawText(text, 2.5f * density, baseline + 3.8f * density, outlinePaint)

        // Thick crisp white vinyl sticker border
        outlinePaint.strokeWidth = 9.0f * density
        outlinePaint.color = Color.argb(alpha, 252, 252, 252)
        canvas.drawText(text, 0f, baseline, outlinePaint)

        // Inner dark cartoon ink line for contrast
        outlinePaint.strokeWidth = 3.4f * density
        outlinePaint.color = Color.argb(alpha, 16, 16, 20)
        canvas.drawText(text, 0f, baseline, outlinePaint)

        // Vibrant pop core fill
        textPaint.color = Color.argb(alpha, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor))
        canvas.drawText(text, 0f, baseline, textPaint)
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
