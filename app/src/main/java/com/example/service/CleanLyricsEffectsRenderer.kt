package com.example.service

import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.LyricAnimationStyle
import com.example.data.LyricLine
import com.example.data.LyricTextAlign
import com.example.data.LyricWord
import com.example.data.LyricsSyncEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure GPU-vector renderer for the 13 clean, atmospheric, and kinetic lyric animations.
 * Zero offscreen bitmaps, lightweight reused scratch objects, API 24+ safe, and strictly
 * aligned to the main VSync zero-delay playback clock.
 */
class CleanLyricsEffectsRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val reflectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val pillRect = RectF()
    private val path = Path()
    private val flipCamera = Camera()
    private val flipMatrix = Matrix()

    fun supports(style: LyricAnimationStyle): Boolean = when (style) {
        LyricAnimationStyle.KARAOKE_WIPE,
        LyricAnimationStyle.FROSTED_GLASS_PILL,
        LyricAnimationStyle.MINIMAL_UNDERLINE,
        LyricAnimationStyle.EDITORIAL_HIGHLIGHT,
        LyricAnimationStyle.FOCUS_BLUR_REVEAL,
        LyricAnimationStyle.RAINDROP_GLASS,
        LyricAnimationStyle.CHERRY_BLOSSOM,
        LyricAnimationStyle.MIRROR_REFLECTION,
        LyricAnimationStyle.FLIP_CARD_3D,
        LyricAnimationStyle.CINEMA_SUBTITLE,
        LyricAnimationStyle.ELASTIC_SNAP,
        LyricAnimationStyle.LIQUID_WAVE,
        LyricAnimationStyle.SPLIT_CURTAIN -> true
        else -> false
    }

    fun hasAmbientBackdrop(style: LyricAnimationStyle): Boolean =
        style == LyricAnimationStyle.RAINDROP_GLASS ||
            style == LyricAnimationStyle.CHERRY_BLOSSOM ||
            style == LyricAnimationStyle.LIQUID_WAVE

    fun draw(
        style: LyricAnimationStyle,
        canvas: Canvas,
        activeLine: LyricLine,
        words: List<LyricWord>,
        activeWordIdx: Int,
        fullTargetText: String,
        displayText: String,
        lineProgress: Float,
        lineEnterFrac: Float,
        wordEnterFrac: Float,
        textPaint: Paint,
        fontSizeSp: Float,
        viewW: Float,
        viewH: Float,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        accentColor: Int,
        baseAlpha: Int,
        elapsedSec: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
        wordByWord: Boolean,
        typewriterOn: Boolean,
        useNonLatinFallback: Boolean,
    ): Float {
        val safeBaseSize = (fontSizeSp * (if (singleWordMode) 1.24f else 1.0f) * density)
            .coerceIn(13f * density, viewH * 0.36f)
        val rawText = if (typewriterOn) displayText else fullTargetText
        val fitted = fitWrappedRows(
            text = rawText.ifEmpty { activeLine.text },
            paint = textPaint,
            startSizePx = safeBaseSize,
            maxWidth = (maxContentW - 20f * density).coerceAtLeast(80f * density),
            maxHeight = (viewH * 0.72f).coerceAtLeast(52f * density),
            maxLines = if (singleWordMode) 2 else 3,
            minSizePx = (if (useNonLatinFallback) 13f else 12f) * density,
        )
        val rows = fitted.rows
        val fontSizePx = fitted.fontSizePx
        textPaint.textSize = fontSizePx
        textPaint.textAlign = toPaintAlign(align)
        val fm = textPaint.fontMetrics
        val lineH = (fm.descent - fm.ascent) * 1.16f
        val blockH = rows.size * lineH
        val topY = cy - blockH / 2f
        val bottomY = topY + blockH
        val blockW = rows.maxOfOrNull { textPaint.measureText(it) }?.coerceAtLeast(44f * density) ?: 44f * density

        val baseX = when (align) {
            LyricTextAlign.LEFT -> cx - maxContentW / 2f + 10f * density
            LyricTextAlign.RIGHT -> cx + maxContentW / 2f - 10f * density
            LyricTextAlign.CENTER -> cx
        }

        // Dispatch exact clean/estetik renderer
        return when (style) {
            LyricAnimationStyle.KARAOKE_WIPE -> drawKaraokeWipe(
                canvas, rows, topY, lineH, fm, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineProgress, lineEnterFrac, density,
            )
            LyricAnimationStyle.FROSTED_GLASS_PILL -> drawFrostedGlass(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, maxContentW, textPaint, accentColor, baseAlpha, lineEnterFrac, elapsedSec, density,
            )
            LyricAnimationStyle.MINIMAL_UNDERLINE -> drawMinimalUnderline(
                canvas, rows, topY, bottomY, lineH, fm, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineProgress, lineEnterFrac, density,
            )
            LyricAnimationStyle.EDITORIAL_HIGHLIGHT -> drawEditorialHighlight(
                canvas, words, activeWordIdx, rawText, rows, topY, lineH, fm, baseX, align, blockW, maxContentW, textPaint, accentColor, baseAlpha, lineEnterFrac, wordEnterFrac, singleWordMode, wordByWord, typewriterOn, density,
            )
            LyricAnimationStyle.FOCUS_BLUR_REVEAL -> drawFocusBlurReveal(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, textPaint, accentColor, baseAlpha, lineEnterFrac, density,
            )
            LyricAnimationStyle.RAINDROP_GLASS -> drawRaindropGlass(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, blockW, maxContentW, viewW, viewH, textPaint, accentColor, baseAlpha, lineEnterFrac, elapsedSec, activeLine.startMs, density,
            )
            LyricAnimationStyle.CHERRY_BLOSSOM -> drawCherryBlossom(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, blockW, viewW, viewH, textPaint, accentColor, baseAlpha, lineEnterFrac, elapsedSec, activeLine.startMs, density,
            )
            LyricAnimationStyle.MIRROR_REFLECTION -> drawMirrorReflection(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineEnterFrac, density,
            )
            LyricAnimationStyle.FLIP_CARD_3D -> drawFlipCard3D(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineEnterFrac, density,
            )
            LyricAnimationStyle.CINEMA_SUBTITLE -> drawCinemaSubtitle(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, maxContentW, textPaint, accentColor, baseAlpha, lineEnterFrac, density,
            )
            LyricAnimationStyle.ELASTIC_SNAP -> drawElasticSnap(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, textPaint, accentColor, baseAlpha, if (singleWordMode || wordByWord) wordEnterFrac else lineEnterFrac, density,
            )
            LyricAnimationStyle.LIQUID_WAVE -> drawLiquidWave(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineProgress, lineEnterFrac, elapsedSec, density,
            )
            LyricAnimationStyle.SPLIT_CURTAIN -> drawSplitCurtain(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, textPaint, accentColor, baseAlpha, lineEnterFrac, density,
            )
            else -> bottomY
        }
    }

    // 1. Karaoke Wipe — smooth left-to-right color sweep locked to vocal progress
    private fun drawKaraokeWipe(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineProgress: Float,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val yShift = (1f - enter) * 6f * density
        val totalChars = rows.sumOf { it.length }.coerceAtLeast(1)
        val globalSweepChars = (totalChars * lineProgress.coerceIn(0f, 1f))
        var consumedChars = 0f

        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + yShift
            val rowW = textPaint.measureText(row)
            val rowLeft = rowLeftX(baseX, rowW, align)

            // Soft crisp shadow for game readability
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.65f * enter).toInt(), density)

            // Base unsung layer
            textPaint.color = Color.argb((baseAlpha * 0.46f * enter).toInt(), 245, 248, 255)
            canvas.drawText(row, baseX, baseline, textPaint)

            // Swept active karaoke layer clipped cleanly left-to-right
            val rowFrac = ((globalSweepChars - consumedChars) / row.length.coerceAtLeast(1)).coerceIn(0f, 1f)
            consumedChars += row.length
            if (rowFrac > 0.005f) {
                val clipRight = rowLeft + rowW * rowFrac
                canvas.save()
                canvas.clipRect(rowLeft - 4f * density, baseline + fm.ascent - 6f * density, clipRight, baseline + fm.descent + 6f * density)
                textPaint.color = withAlpha(blendTowardWhite(accentColor, 0.25f), (baseAlpha * enter).toInt())
                canvas.drawText(row, baseX, baseline, textPaint)
                canvas.restore()
            }
        }
        return topY + rows.size * lineH + 4f * density
    }

    // 2. Frosted Glass Pill — sleek minimal translucent glass capsule
    private fun drawFrostedGlass(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        maxContentW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        elapsedSec: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val scale = 0.94f + 0.06f * enter
        val padH = 18f * density
        val padV = 11f * density
        val pillW = (blockW + padH * 2f).coerceAtMost(maxContentW)
        val pillLeft = when (align) {
            LyricTextAlign.LEFT -> cx - maxContentW / 2f + 2f * density
            LyricTextAlign.RIGHT -> cx + maxContentW / 2f - 2f * density - pillW
            LyricTextAlign.CENTER -> cx - pillW / 2f
        }
        pillRect.set(pillLeft, topY - padV, pillLeft + pillW, bottomY + padV)
        val corner = min(pillRect.height() / 2f, 22f * density)

        canvas.save()
        canvas.scale(scale, scale, pillRect.centerX(), pillRect.centerY())

        // Outer soft elevation shadow
        shadowPaint.color = Color.argb((baseAlpha * 0.28f * enter).toInt(), 0, 0, 0)
        rect.set(pillRect.left, pillRect.top + 3f * density, pillRect.right, pillRect.bottom + 5f * density)
        canvas.drawRoundRect(rect, corner, corner, shadowPaint)

        // Frosted glass body gradient
        bgPaint.shader = LinearGradient(
            pillRect.left, pillRect.top, pillRect.right, pillRect.bottom,
            intArrayOf(
                Color.argb((baseAlpha * 0.56f * enter).toInt(), 24, 30, 44),
                Color.argb((baseAlpha * 0.42f * enter).toInt(), 16, 20, 30),
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        bgPaint.shader = null

        // Subtle moving top glass sheen highlight
        val sheenPos = ((elapsedSec * 0.22f) % 1.8f) - 0.4f
        val sheenX = pillRect.left + pillRect.width() * sheenPos
        bgPaint.shader = LinearGradient(
            sheenX - 36f * density, pillRect.top, sheenX + 36f * density, pillRect.bottom,
            intArrayOf(Color.TRANSPARENT, Color.argb((baseAlpha * 0.14f * enter).toInt(), 255, 255, 255), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        bgPaint.shader = null

        // Hairline specular rim tinted subtly with accent
        strokePaint.strokeWidth = 1.15f * density
        strokePaint.color = withAlpha(blendTowardWhite(accentColor, 0.55f), (baseAlpha * 0.42f * enter).toInt())
        canvas.drawRoundRect(pillRect, corner, corner, strokePaint)

        // Crisp text inside pill
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.35f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 250, 252, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        canvas.restore()
        return pillRect.bottom
    }

    // 3. Minimal Underline — ultra-clean text + sliding thin accent progress line
    private fun drawMinimalUnderline(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineProgress: Float,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val yShift = (1f - enter) * 5f * density
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + yShift
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.65f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }

        val trackY = bottomY + 3f * density + yShift
        val trackLeft = rowLeftX(baseX, blockW, align)
        val trackRight = trackLeft + blockW
        val trackH = 2.4f * density

        // Faint full-width track
        bgPaint.color = Color.argb((baseAlpha * 0.24f * enter).toInt(), 255, 255, 255)
        rect.set(trackLeft, trackY, trackRight, trackY + trackH)
        canvas.drawRoundRect(rect, trackH, trackH, bgPaint)

        // Glowing progress underline
        val progRight = trackLeft + blockW * lineProgress.coerceIn(0.06f, 1f)
        bgPaint.color = withAlpha(blendTowardWhite(accentColor, 0.18f), (baseAlpha * enter).toInt())
        rect.set(trackLeft, trackY, progRight, trackY + trackH)
        canvas.drawRoundRect(rect, trackH, trackH, bgPaint)

        // Tiny bright dot head right on vocal edge
        decoPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 255, 255)
        canvas.drawCircle(progRight, trackY + trackH / 2f, 2.6f * density, decoPaint)
        return trackY + trackH + 4f * density
    }

    // 4. Editorial Highlight — slanted soft pastel marker highlight behind active word
    private fun drawEditorialHighlight(
        canvas: Canvas,
        words: List<LyricWord>,
        activeWordIdx: Int,
        rawText: String,
        rows: List<String>,
        topY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        maxContentW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        wordEnterFrac: Float,
        singleWordMode: Boolean,
        wordByWord: Boolean,
        typewriterOn: Boolean,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val wordReveal = easeOutCubic(wordEnterFrac)
        val activeWord = words.getOrNull(activeWordIdx)?.text.orEmpty()
        val pastel = blendTowardWhite(accentColor, 0.42f)

        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            val rowW = textPaint.measureText(row)
            val rowLeft = rowLeftX(baseX, rowW, align)

            // Draw pastel highlighter behind active word (or whole line in single-word mode)
            if (singleWordMode || (activeWord.isNotEmpty() && row.contains(activeWord, ignoreCase = true))) {
                val hlStart: Float
                val hlWidth: Float
                if (singleWordMode) {
                    hlStart = rowLeft - 8f * density
                    hlWidth = (rowW + 16f * density) * wordReveal
                } else {
                    val matchIdx = row.indexOf(activeWord, ignoreCase = true).coerceAtLeast(0)
                    val prefixW = textPaint.measureText(row.substring(0, matchIdx))
                    val targetW = textPaint.measureText(row.substring(matchIdx, (matchIdx + activeWord.length).coerceAtMost(row.length)))
                    hlStart = rowLeft + prefixW - 5f * density
                    hlWidth = (targetW + 10f * density) * (0.35f + 0.65f * wordReveal)
                }
                val hTop = baseline + fm.ascent * 0.72f
                val hBot = baseline + fm.descent * 0.80f
                val skew = 4.5f * density
                path.reset()
                path.moveTo(hlStart + skew, hTop)
                path.lineTo(hlStart + hlWidth + skew, hTop)
                path.lineTo(hlStart + hlWidth - skew, hBot)
                path.lineTo(hlStart - skew, hBot)
                path.close()
                bgPaint.color = withAlpha(pastel, (baseAlpha * 0.78f * enter).toInt())
                canvas.drawPath(path, bgPaint)
            }

            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.55f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        return topY + rows.size * lineH + 4f * density
    }

    // 5. Focus Blur Reveal — API-24 safe lens bokeh convergence to crisp sharp focus
    private fun drawFocusBlurReveal(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        cy: Float,
        baseX: Float,
        align: LyricTextAlign,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val defocus = (1f - enter)
        val scale = 1f + defocus * 0.08f
        val origSpacing = textPaint.letterSpacing
        textPaint.letterSpacing = defocus * 0.06f

        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            if (defocus > 0.03f) {
                val spread = defocus * 4.2f * density
                val echoAlpha = (baseAlpha * 0.28f * defocus).toInt()
                textPaint.color = withAlpha(blendTowardWhite(accentColor, 0.5f), echoAlpha)
                canvas.drawText(row, baseX - spread, baseline, textPaint)
                canvas.drawText(row, baseX + spread, baseline, textPaint)
                canvas.drawText(row, baseX, baseline - spread * 0.6f, textPaint)
                canvas.drawText(row, baseX, baseline + spread * 0.6f, textPaint)
            }
            val crispAlpha = (baseAlpha * (0.45f + 0.55f * enter)).toInt()
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (crispAlpha * 0.6f).toInt(), density)
            textPaint.color = Color.argb(crispAlpha, 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        canvas.restore()
        textPaint.letterSpacing = origSpacing
        return bottomY + 4f * density
    }

    // 6. Raindrop Glass — tranquil falling rain streaks & ripples on soft glass veil
    private fun drawRaindropGlass(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        cy: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        maxContentW: Float,
        viewW: Float,
        viewH: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        elapsedSec: Float,
        lineStartMs: Long,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val padH = 16f * density
        val padV = 12f * density
        val boxW = (blockW + padH * 2f).coerceAtMost(maxContentW)
        val left = rowLeftX(baseX, boxW, align)
        pillRect.set(left, topY - padV, left + boxW, bottomY + padV)
        val corner = 18f * density

        // Tranquil tinted rain-glass backdrop
        bgPaint.color = Color.argb((baseAlpha * 0.44f * enter).toInt(), 16, 26, 40)
        canvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        strokePaint.strokeWidth = 1f * density
        strokePaint.color = Color.argb((baseAlpha * 0.30f * enter).toInt(), 190, 224, 255)
        canvas.drawRoundRect(pillRect, corner, corner, strokePaint)

        // Clipped delicate raindrops & tiny expanding ripples inside the glass
        canvas.save()
        path.reset()
        path.addRoundRect(pillRect, corner, corner, Path.Direction.CW)
        canvas.clipPath(path)

        strokePaint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 10) {
            val seed = (i * 0.37f + 0.13f) % 1f
            val speed = 0.55f + (i % 4) * 0.16f
            val prog = (elapsedSec * speed + seed * 3.1f) % 1f
            val rx = pillRect.left + pillRect.width() * ((i * 0.618f + 0.08f) % 1f)
            val ry = pillRect.top - 10f * density + prog * (pillRect.height() + 20f * density)
            val dropLen = (7f + (i % 3) * 3.5f) * density
            strokePaint.strokeWidth = 1.2f * density
            strokePaint.color = Color.argb((baseAlpha * 0.30f * (1f - abs(prog - 0.5f) * 1.4f)).toInt().coerceAtLeast(0), 196, 232, 255)
            canvas.drawLine(rx, ry, rx - 1.4f * density, ry + dropLen, strokePaint)
        }
        // Calm glass ripples
        for (r in 0 until 3) {
            val rProg = (elapsedSec * 0.52f + r * 0.33f) % 1f
            val cxR = pillRect.left + pillRect.width() * (0.22f + r * 0.28f)
            val cyR = pillRect.top + pillRect.height() * (0.36f + (r % 2) * 0.34f)
            strokePaint.strokeWidth = 1.0f * density
            strokePaint.color = withAlpha(blendTowardWhite(accentColor, 0.72f), (baseAlpha * 0.28f * (1f - rProg)).toInt())
            canvas.drawCircle(cxR, cyR, (3f + rProg * 16f) * density, strokePaint)
        }
        canvas.restore()

        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.62f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 240, 248, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        return pillRect.bottom
    }

    // 7. Cherry Blossom — gentle sakura petals drifting diagonally around warm-white text
    private fun drawCherryBlossom(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        cy: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        viewW: Float,
        viewH: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        elapsedSec: Float,
        lineStartMs: Long,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val areaW = max(blockW + 70f * density, viewW * 0.85f)
        val areaH = max(bottomY - topY + 60f * density, viewH * 0.72f)
        val leftEdge = cx - areaW / 2f
        val topEdge = cy - areaH / 2f

        // 9 calm drifting sakura petals behind lyrics
        for (i in 0 until 9) {
            val speed = 0.17f + (i % 4) * 0.045f
            val phase = (elapsedSec * speed + i * 0.29f) % 1f
            val sway = sin(elapsedSec * (1.2f + (i % 3) * 0.35f) + i * 1.7f) * 14f * density
            val px = leftEdge + areaW * ((i * 0.37f + phase * 0.55f) % 1f) + sway
            val py = topEdge + phase * areaH
            val pSize = (5.0f + (i % 3) * 2.2f) * density
            val angle = elapsedSec * (35f + i * 9f) + i * 48f
            val alpha = (baseAlpha * (0.48f + (i % 2) * 0.22f) * sin(phase * PI.toFloat())).toInt().coerceIn(0, 255)
            drawSakuraPetal(canvas, px, py, pSize, angle, if (i % 2 == 0) Color.rgb(255, 196, 214) else Color.rgb(255, 224, 234), alpha)
        }

        // Soft warm shadow + crisp warm-white text
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + (1f - enter) * 5f * density
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.68f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 248, 250)
            canvas.drawText(row, baseX, baseline, textPaint)
        }

        // 2 delicate foreground petals for atmospheric depth
        for (i in 0 until 2) {
            val phase = (elapsedSec * (0.24f + i * 0.06f) + i * 0.55f) % 1f
            val px = leftEdge + areaW * ((0.18f + i * 0.52f + phase * 0.45f) % 1f)
            val py = topEdge + phase * areaH
            val alpha = (baseAlpha * 0.62f * sin(phase * PI.toFloat())).toInt().coerceIn(0, 255)
            drawSakuraPetal(canvas, px, py, 6.2f * density, -elapsedSec * 42f + i * 80f, Color.rgb(255, 182, 204), alpha)
        }
        return bottomY + 6f * density
    }

    private fun drawSakuraPetal(canvas: Canvas, x: Float, y: Float, size: Float, angleDeg: Float, color: Int, alpha: Int) {
        if (alpha <= 4) return
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)
        path.reset()
        path.moveTo(0f, -size)
        path.cubicTo(size * 0.9f, -size * 0.6f, size * 0.85f, size * 0.7f, 0f, size)
        path.cubicTo(-size * 0.85f, size * 0.7f, -size * 0.9f, -size * 0.6f, 0f, -size)
        path.close()
        decoPaint.color = withAlpha(color, alpha)
        canvas.drawPath(path, decoPaint)
        canvas.restore()
    }

    // 8. Mirror Reflection — crisp headline lyric + soft fading mirror below horizon
    private fun drawMirrorReflection(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val yShift = (1f - enter) * 5f * density
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + yShift
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.62f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }

        // Delicate horizon accent line
        val horizonY = bottomY + 2f * density
        val hLeft = rowLeftX(baseX, blockW, align)
        strokePaint.strokeWidth = 1f * density
        strokePaint.shader = LinearGradient(
            hLeft, horizonY, hLeft + blockW, horizonY,
            intArrayOf(Color.TRANSPARENT, withAlpha(accentColor, (baseAlpha * 0.55f * enter).toInt()), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawLine(hLeft - 10f * density, horizonY, hLeft + blockW + 10f * density, horizonY, strokePaint)
        strokePaint.shader = null

        // Vertically mirrored reflection of the bottom row fading smoothly into darkness
        val mirrorRow = rows.last()
        val mirrorHeight = lineH * 0.76f
        canvas.save()
        canvas.translate(0f, horizonY + 2f * density)
        canvas.scale(1f, -0.62f)
        val origShader = textPaint.shader
        textPaint.shader = LinearGradient(
            0f, 0f, 0f, lineH,
            intArrayOf(
                Color.argb((baseAlpha * 0.34f * enter).toInt(), 230, 238, 255),
                Color.TRANSPARENT,
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawText(mirrorRow, baseX, -fm.descent, textPaint)
        textPaint.shader = origShader
        canvas.restore()

        return horizonY + mirrorHeight * 0.72f
    }

    // 9. Flip Card 3D — crisp horizontal card-flip reveal per line transition
    private fun drawFlipCard3D(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        cy: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val rotX = (1f - enter) * -76f
        val shade = (0.45f + 0.55f * enter).coerceIn(0.45f, 1f)

        canvas.save()
        flipCamera.save()
        flipCamera.setLocation(0f, 0f, -11f)
        flipCamera.rotateX(rotX)
        flipCamera.getMatrix(flipMatrix)
        flipCamera.restore()
        flipMatrix.preTranslate(-cx, -cy)
        flipMatrix.postTranslate(cx, cy)
        canvas.concat(flipMatrix)

        // Subtle sleek thin card backing
        val padH = 14f * density
        val padV = 9f * density
        val cLeft = rowLeftX(baseX, blockW + padH * 2f, align)
        pillRect.set(cLeft, topY - padV, cLeft + blockW + padH * 2f, bottomY + padV)
        bgPaint.color = Color.argb((baseAlpha * 0.52f * shade).toInt(), 18, 22, 32)
        canvas.drawRoundRect(pillRect, 12f * density, 12f * density, bgPaint)
        strokePaint.strokeWidth = 1f * density
        strokePaint.color = withAlpha(accentColor, (baseAlpha * 0.55f * shade).toInt())
        canvas.drawRoundRect(pillRect, 12f * density, 12f * density, strokePaint)

        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            textPaint.color = Color.argb((baseAlpha * shade).toInt(), 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        canvas.restore()
        return pillRect.bottom
    }

    // 10. Cinema Subtitle — widescreen theater elegance
    private fun drawCinemaSubtitle(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        maxContentW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val yShift = (1f - enter) * 6f * density
        val origSpacing = textPaint.letterSpacing
        textPaint.letterSpacing = 0.045f

        // Soft feathered horizontal widescreen backing bar
        val barH = (bottomY - topY) + 16f * density
        val barTop = topY - 8f * density + yShift
        bgPaint.shader = LinearGradient(
            cx - maxContentW * 0.56f, 0f, cx + maxContentW * 0.56f, 0f,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((baseAlpha * 0.42f * enter).toInt(), 0, 0, 0),
                Color.argb((baseAlpha * 0.42f * enter).toInt(), 0, 0, 0),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.22f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(cx - maxContentW * 0.56f, barTop, cx + maxContentW * 0.56f, barTop + barH, bgPaint)
        bgPaint.shader = null

        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + yShift
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.85f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 250, 232)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        textPaint.letterSpacing = origSpacing
        return barTop + barH
    }

    // 11. Elastic Snap — snappy overshoot spring pop right on the beat
    private fun drawElasticSnap(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        cy: Float,
        baseX: Float,
        align: LyricTextAlign,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        enterFrac: Float,
        density: Float,
    ): Float {
        val t = enterFrac.coerceIn(0f, 1f)
        val elastic = easeOutBack(t, overshoot = 1.65f)
        val scale = (0.76f + 0.24f * elastic).coerceIn(0.76f, 1.18f)
        val alpha = (baseAlpha * (0.4f + 0.6f * easeOutCubic(t))).toInt().coerceIn(0, 255)

        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (alpha * 0.72f).toInt(), density)
            textPaint.color = if (t < 0.35f) {
                withAlpha(blendTowardWhite(accentColor, 0.38f), alpha)
            } else {
                Color.argb(alpha, 255, 255, 255)
            }
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        canvas.restore()
        return bottomY + 4f * density
    }

    // 12. Liquid Wave — flowing water wave ribbon + subtle wave-crest bob
    private fun drawLiquidWave(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineProgress: Float,
        lineEnterFrac: Float,
        elapsedSec: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val wLeft = rowLeftX(baseX, blockW, align) - 8f * density
        val wRight = wLeft + blockW + 16f * density
        val waveBaseY = bottomY + 5f * density
        val amp = 4.2f * density

        // Subtle dual flowing sine ribbons below lyrics
        for (layer in 0..1) {
            val freq = if (layer == 0) 0.045f else 0.062f
            val speed = if (layer == 0) 3.4f else -2.3f
            val phaseOffset = if (layer == 0) 0f else 1.9f
            path.reset()
            var x = wLeft
            val step = max(6f * density, (wRight - wLeft) / 28f)
            path.moveTo(x, waveBaseY + sin(x * freq + elapsedSec * speed + phaseOffset) * amp)
            while (x < wRight) {
                x = min(wRight, x + step)
                val y = waveBaseY + sin(x * freq + elapsedSec * speed + phaseOffset) * amp
                path.lineTo(x, y)
            }
            strokePaint.strokeWidth = (if (layer == 0) 2.4f else 1.6f) * density
            strokePaint.color = withAlpha(
                if (layer == 0) blendTowardWhite(accentColor, 0.22f) else blendTowardWhite(accentColor, 0.62f),
                (baseAlpha * (if (layer == 0) 0.78f else 0.45f) * enter).toInt(),
            )
            canvas.drawPath(path, strokePaint)
        }

        // Gently cresting text aligned to the wave motion
        rows.forEachIndexed { idx, row ->
            val bob = sin(elapsedSec * 2.8f + idx * 0.9f) * 2.2f * density
            val baseline = topY + idx * lineH - fm.ascent + bob
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.65f * enter).toInt(), density)
            textPaint.color = Color.argb((baseAlpha * enter).toInt(), 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        return waveBaseY + amp + 4f * density
    }

    // 13. Split Curtain — symmetrical center-out stage reveal with edge glints
    private fun drawSplitCurtain(
        canvas: Canvas,
        rows: List<String>,
        topY: Float,
        bottomY: Float,
        lineH: Float,
        fm: Paint.FontMetrics,
        cx: Float,
        baseX: Float,
        align: LyricTextAlign,
        blockW: Float,
        textPaint: Paint,
        accentColor: Int,
        baseAlpha: Int,
        lineEnterFrac: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val halfOpen = (blockW / 2f + 12f * density) * enter
        val clipLeft = cx - halfOpen
        val clipRight = cx + halfOpen
        val clipTop = topY - 8f * density
        val clipBottom = bottomY + 8f * density

        canvas.save()
        canvas.clipRect(clipLeft, clipTop, clipRight, clipBottom)
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (baseAlpha * 0.65f).toInt(), density)
            textPaint.color = Color.argb(baseAlpha, 255, 255, 255)
            canvas.drawText(row, baseX, baseline, textPaint)
        }
        canvas.restore()

        // Thin sliding stage-curtain glint bars that fade cleanly once opened
        if (enter < 0.96f) {
            val glintAlpha = (baseAlpha * (1f - enter)).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = 2f * density
            strokePaint.color = withAlpha(blendTowardWhite(accentColor, 0.45f), glintAlpha)
            canvas.drawLine(clipLeft, clipTop + 4f * density, clipLeft, clipBottom - 4f * density, strokePaint)
            canvas.drawLine(clipRight, clipTop + 4f * density, clipRight, clipBottom - 4f * density, strokePaint)
        }
        return bottomY + 4f * density
    }

    private fun drawRowShadow(canvas: Canvas, text: String, x: Float, baseline: Float, textPaint: Paint, alpha: Int, density: Float) {
        if (alpha <= 4) return
        val savedColor = textPaint.color
        textPaint.color = Color.argb(alpha, 0, 0, 0)
        canvas.drawText(text, x + 1.2f * density, baseline + 1.8f * density, textPaint)
        textPaint.color = savedColor
    }

    private fun rowLeftX(baseX: Float, rowW: Float, align: LyricTextAlign): Float = when (align) {
        LyricTextAlign.LEFT -> baseX
        LyricTextAlign.RIGHT -> baseX - rowW
        LyricTextAlign.CENTER -> baseX - rowW / 2f
    }

    private fun toPaintAlign(align: LyricTextAlign): Paint.Align = when (align) {
        LyricTextAlign.LEFT -> Paint.Align.LEFT
        LyricTextAlign.RIGHT -> Paint.Align.RIGHT
        LyricTextAlign.CENTER -> Paint.Align.CENTER
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blendTowardWhite(color: Int, frac: Float): Int {
        val f = frac.coerceIn(0f, 1f)
        val r = (Color.red(color) + (255 - Color.red(color)) * f).toInt()
        val g = (Color.green(color) + (255 - Color.green(color)) * f).toInt()
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun easeOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return 1f - (1f - c).pow(3)
    }

    private fun easeOutBack(t: Float, overshoot: Float): Float {
        val c = t.coerceIn(0f, 1f) - 1f
        return 1f + (overshoot + 1f) * c * c * c + overshoot * c * c
    }

    private data class FittedLayout(val rows: List<String>, val fontSizePx: Float)

    private fun fitWrappedRows(
        text: String,
        paint: Paint,
        startSizePx: Float,
        maxWidth: Float,
        maxHeight: Float,
        maxLines: Int,
        minSizePx: Float,
    ): FittedLayout {
        var size = startSizePx
        while (size > minSizePx) {
            paint.textSize = size
            val wrapped = wrapWords(text, paint, maxWidth, maxLines)
            val fm = paint.fontMetrics
            val totalH = wrapped.size * (fm.descent - fm.ascent) * 1.16f
            val widest = wrapped.maxOfOrNull { paint.measureText(it) } ?: 0f
            if (wrapped.size <= maxLines && totalH <= maxHeight && widest <= maxWidth * 1.04f) {
                return FittedLayout(wrapped, size)
            }
            size *= 0.90f
        }
        paint.textSize = minSizePx
        return FittedLayout(wrapWords(text, paint, maxWidth, maxLines), minSizePx)
    }

    private fun wrapWords(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf("")
        val words = clean.split(SPACE_REGEX).filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf(clean)
        val rows = ArrayList<String>(maxLines)
        var cur = ""
        for (w in words) {
            val candidate = if (cur.isEmpty()) w else "$cur $w"
            if (cur.isNotEmpty() && paint.measureText(candidate) > maxWidth && rows.size < maxLines - 1) {
                rows.add(cur)
                cur = w
            } else {
                cur = candidate
            }
        }
        if (cur.isNotEmpty()) rows.add(cur)
        return rows
    }

    companion object {
        private val SPACE_REGEX = Regex("\\s+")
    }
}
