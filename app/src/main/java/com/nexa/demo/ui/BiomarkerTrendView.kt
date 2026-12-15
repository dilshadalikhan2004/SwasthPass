package com.nexa.demo.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.nexa.demo.health.HealthJourneyEngine

/**
 * Lightweight offline Canvas chart rendering biomarker values chronologically
 * with out-of-range dots highlighted in crimson and normal values in emerald.
 */
class BiomarkerTrendView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var points: List<HealthJourneyEngine.BiomarkerPoint> = emptyList()
    private var incompatibleUnits: Boolean = false

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1F2430")
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val normalDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.FILL
    }
    private val alertDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F87171")
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9CA3AF")
        textSize = 24f
    }

    fun setData(points: List<HealthJourneyEngine.BiomarkerPoint>, incompatibleUnits: Boolean) {
        this.points = points
        this.incompatibleUnits = incompatibleUnits
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty() || width <= 0 || height <= 0) return

        val padH = 44f
        val padTop = 30f
        val padBottom = 38f
        val plotW = (width - padH * 2f).coerceAtLeast(10f)
        val plotH = (height - padTop - padBottom).coerceAtLeast(10f)

        canvas.drawLine(padH, padTop + plotH * 0.5f, width - padH, padTop + plotH * 0.5f, gridPaint)

        if (incompatibleUnits) {
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(
                "Mixed units — direct trend line hidden",
                width / 2f,
                padTop + plotH / 2f - 8f,
                labelPaint
            )
            return
        }

        val values = points.map { it.numericValue }
        val minV = values.minOrNull() ?: 0.0
        val maxV = values.maxOrNull() ?: 0.0
        val span = (maxV - minV).takeIf { it > 1e-6 } ?: 1.0

        val coords = points.mapIndexed { idx, p ->
            val x = if (points.size == 1) {
                width / 2f
            } else {
                padH + (idx.toFloat() / (points.size - 1).toFloat()) * plotW
            }
            val normY = ((p.numericValue - minV) / span).toFloat()
            val y = padTop + plotH - (normY * plotH)
            x to y
        }

        if (coords.size >= 2) {
            for (i in 0 until coords.size - 1) {
                val (x1, y1) = coords[i]
                val (x2, y2) = coords[i + 1]
                canvas.drawLine(x1, y1, x2, y2, linePaint)
            }
        }

        labelPaint.textAlign = Paint.Align.CENTER
        coords.forEachIndexed { idx, (x, y) ->
            val p = points[idx]
            val isAlert = p.rangeStatus == HealthJourneyEngine.RangeStatus.LOW ||
                p.rangeStatus == HealthJourneyEngine.RangeStatus.HIGH ||
                p.rangeStatus == HealthJourneyEngine.RangeStatus.ABNORMAL_FLAGGED
            canvas.drawCircle(x, y, 9f, if (isAlert) alertDotPaint else normalDotPaint)

            if (points.size <= 5 || idx == 0 || idx == points.lastIndex) {
                canvas.drawText(p.numericValue.toString().removeSuffix(".0"), x, (y - 14f).coerceAtLeast(22f), labelPaint)
                canvas.drawText(p.dateLabel.take(10), x, height - 8f, labelPaint)
            }
        }
    }
}
