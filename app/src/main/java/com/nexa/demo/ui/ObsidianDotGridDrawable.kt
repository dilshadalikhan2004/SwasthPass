package com.nexa.demo.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders the tiled 16dp dotted obsidian matrix background matching
 * bg-[#08090C] + radial-gradient(#1F2430 1px, transparent 1px) [background-size:16px_16px].
 */
class ObsidianDotGridDrawable(
    density: Float,
    private val backgroundColor: Int = 0xFF08090C.toInt(),
    dotColor: Int = 0xFF1F2430.toInt()
) : Drawable() {

    private val bgPaint = Paint().apply {
        color = backgroundColor
        style = Paint.Style.FILL
    }

    private val tilePaint: Paint

    init {
        val tileSizePx = max(8, (16f * density).roundToInt())
        val tile = Bitmap.createBitmap(tileSizePx, tileSizePx, Bitmap.Config.ARGB_8888)
        val tileCanvas = Canvas(tile)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dotColor
            style = Paint.Style.FILL
        }
        val dotRadius = max(0.85f, 0.75f * density)
        val center = tileSizePx / 2f
        tileCanvas.drawCircle(center, center, dotRadius, dotPaint)

        tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, bgPaint)
        canvas.drawRect(bounds, tilePaint)
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
        tilePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
        tilePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
