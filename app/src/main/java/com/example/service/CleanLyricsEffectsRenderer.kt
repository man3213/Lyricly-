package com.example.service

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.LyricAnimationStyle
import com.example.data.LyricLine
import com.example.data.LyricTextAlign
import com.example.data.ResolvedLyricColors
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Slim GPU-vector renderer for the 2 retained clean/atmospheric styles
 * (`FROSTED_GLASS_PILL` and `CHERRY_BLOSSOM`), fully synced to [ResolvedLyricColors].
 */
class CleanLyricsEffectsRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val pillRect = RectF()
    private val path = Path()

    fun hasAmbientBackdrop(style: LyricAnimationStyle): Boolean =
        style == LyricAnimationStyle.CHERRY_BLOSSOM

    fun draw(
        style: LyricAnimationStyle,
        canvas: Canvas,
        activeLine: LyricLine,
        fullTargetText: String,
        displayText: String,
        lineEnterFrac: Float,
        textPaint: Paint,
        fontSizeSp: Float,
        viewW: Float,
        viewH: Float,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        resolvedColors: ResolvedLyricColors,
        baseAlpha: Int,
        elapsedSec: Float,
        align: LyricTextAlign,
        singleWordMode: Boolean,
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
        textPaint.textSize = fitted.fontSizePx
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

        return when (style) {
            LyricAnimationStyle.FROSTED_GLASS_PILL -> drawFrostedGlass(
                canvas, rows, topY, bottomY, lineH, fm, cx, baseX, align, blockW, maxContentW,
                textPaint, resolvedColors, baseAlpha, lineEnterFrac, elapsedSec, density,
            )
            LyricAnimationStyle.CHERRY_BLOSSOM -> drawCherryBlossom(
                canvas, rows, topY, bottomY, lineH, fm, cx, cy, baseX, align, blockW, viewW, viewH,
                textPaint, resolvedColors, baseAlpha, lineEnterFrac, elapsedSec, density,
            )
            else -> bottomY
        }
    }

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
        colors: ResolvedLyricColors,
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

        shadowPaint.color = Color.argb((baseAlpha * 0.28f * enter).toInt(), 0, 0, 0)
        rect.set(pillRect.left, pillRect.top + 3f * density, pillRect.right, pillRect.bottom + 5f * density)
        canvas.drawRoundRect(rect, corner, corner, shadowPaint)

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

        strokePaint.strokeWidth = 1.15f * density
        strokePaint.color = withAlpha(blendTowardWhite(colors.activeInk, 0.35f), (baseAlpha * 0.48f * enter).toInt())
        canvas.drawRoundRect(pillRect, corner, corner, strokePaint)

        val textAlpha = (baseAlpha * enter).toInt()
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent
            val rowW = textPaint.measureText(row)
            val rowLeft = rowLeftX(baseX, rowW, align)
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (textAlpha * 0.42f).toInt(), density)
            applyTextFill(textPaint, colors, rowLeft, rowW, textAlpha)
            canvas.drawText(row, baseX, baseline, textPaint)
            textPaint.shader = null
        }
        canvas.restore()
        return pillRect.bottom
    }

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
        colors: ResolvedLyricColors,
        baseAlpha: Int,
        lineEnterFrac: Float,
        elapsedSec: Float,
        density: Float,
    ): Float {
        val enter = easeOutCubic(lineEnterFrac)
        val areaW = max(blockW + 70f * density, viewW * 0.85f)
        val areaH = max(bottomY - topY + 60f * density, viewH * 0.72f)
        val leftEdge = cx - areaW / 2f
        val topEdge = cy - areaH / 2f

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

        val textAlpha = (baseAlpha * enter).toInt()
        rows.forEachIndexed { idx, row ->
            val baseline = topY + idx * lineH - fm.ascent + (1f - enter) * 5f * density
            val rowW = textPaint.measureText(row)
            val rowLeft = rowLeftX(baseX, rowW, align)
            drawRowShadow(canvas, row, baseX, baseline, textPaint, (textAlpha * 0.68f).toInt(), density)
            applyTextFill(textPaint, colors, rowLeft, rowW, textAlpha)
            canvas.drawText(row, baseX, baseline, textPaint)
            textPaint.shader = null
        }

        for (i in 0 until 2) {
            val phase = (elapsedSec * (0.24f + i * 0.06f) + i * 0.55f) % 1f
            val px = leftEdge + areaW * ((0.18f + i * 0.52f + phase * 0.45f) % 1f)
            val py = topEdge + phase * areaH
            val alpha = (baseAlpha * 0.62f * sin(phase * PI.toFloat())).toInt().coerceIn(0, 255)
            drawSakuraPetal(canvas, px, py, 6.2f * density, -elapsedSec * 42f + i * 80f, Color.rgb(255, 182, 204), alpha)
        }
        return bottomY + 6f * density
    }

    private fun applyTextFill(paint: Paint, colors: ResolvedLyricColors, leftX: Float, width: Float, alpha: Int) {
        if (colors.useHorizontalGradient && width > 8f) {
            paint.shader = LinearGradient(
                leftX, 0f, leftX + width, 0f,
                intArrayOf(
                    withAlpha(colors.primaryInk, alpha),
                    withAlpha(colors.activeInk, alpha),
                    withAlpha(colors.secondaryInk, alpha),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            paint.color = Color.argb(alpha, 255, 255, 255)
        } else {
            paint.shader = null
            paint.color = withAlpha(colors.activeInk, alpha)
        }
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

    private fun drawRowShadow(canvas: Canvas, text: String, x: Float, baseline: Float, textPaint: Paint, alpha: Int, density: Float) {
        if (alpha <= 4) return
        val savedColor = textPaint.color
        val savedShader = textPaint.shader
        textPaint.shader = null
        textPaint.color = Color.argb(alpha, 0, 0, 0)
        canvas.drawText(text, x + 1.2f * density, baseline + 1.8f * density, textPaint)
        textPaint.color = savedColor
        textPaint.shader = savedShader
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
        return Color.rgb(
            (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255),
            (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255),
            (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255),
        )
    }

    private fun easeOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return 1f - (1f - c).pow(3)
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
