package com.nexa.demo.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.nexa.demo.vault.VaultUiHelper
import kotlin.math.min

/**
 * Renders the 14-column Clinical Obsidian dot-matrix chart inside the Home Dashboard hero card.
 */
class ObsidianDotMatrixView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var columns: List<VaultUiHelper.DotColumn> = listOf(
        VaultUiHelper.DotColumn(dots = 0, tone = VaultUiHelper.DotTone.EMERALD),
        VaultUiHelper.DotColumn(dots = 0, tone = VaultUiHelper.DotTone.EMERALD),
        VaultUiHelper.DotColumn(dots = 0, tone = VaultUiHelper.DotTone.NEUTRAL),
        VaultUiHelper.DotColumn(dots = 0, tone = VaultUiHelper.DotTone.CYAN)
    )

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun setColumns(newColumns: List<VaultUiHelper.DotColumn>) {
        if (newColumns.isNotEmpty()) {
            columns = newColumns
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (columns.isEmpty() || width <= 0 || height <= 0) return

        val colCount = columns.size
        val colWidth = width.toFloat() / colCount
        val maxDots = 7
        val rowHeight = height.toFloat() / maxDots
        val radiusFactor = if (colCount <= 6) 0.30f else 0.24f
        val radius = min(colWidth, rowHeight) * radiusFactor

        columns.forEachIndexed { colIdx, col ->
            val cx = (colIdx + 0.5f) * colWidth
            val lit = col.dots.coerceIn(0, maxDots)
            for (step in 0 until maxDots) {
                val cy = height - ((step + 0.5f) * rowHeight)
                if (step >= lit) {
                    dotPaint.color = 0xFF1F2430.toInt()
                } else {
                    val ratio = (step + 1).toFloat() / lit.coerceAtLeast(1).toFloat()
                    dotPaint.color = when (col.tone) {
                        VaultUiHelper.DotTone.EMERALD -> when {
                            ratio < 0.4f -> 0x7710B981
                            ratio < 0.7f -> 0xBF10B981.toInt()
                            else -> 0xFF10B981.toInt()
                        }
                        VaultUiHelper.DotTone.CYAN -> when {
                            ratio < 0.4f -> 0x7706B6D4
                            ratio < 0.7f -> 0xBF06B6D4.toInt()
                            else -> 0xFF06B6D4.toInt()
                        }
                        VaultUiHelper.DotTone.NEUTRAL -> when {
                            ratio < 0.4f -> 0x669CA3AF
                            ratio < 0.7f -> 0xB39CA3AF.toInt()
                            else -> 0xFFF9FAFB.toInt()
                        }
                    }
                }
                canvas.drawCircle(cx, cy, radius, dotPaint)
            }
        }
    }
}
