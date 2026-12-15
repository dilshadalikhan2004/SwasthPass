package com.nexa.demo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.nexa.demo.docai.ExtractionValidator
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive pinch-to-zoom and pan viewer for original medical document scans,
 * supporting source bounding-box highlighting and smooth focus onto uncertain fields.
 */
class ZoomableDocumentImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bitmap: Bitmap? = null
    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)

    private var baseScale = 1f
    private var currentScale = 1f
    private var maxScale = 6f
    private var translateX = 0f
    private var translateY = 0f

    private var highlightBox: RectF? = null
    private var highlightColor: Int = Color.parseColor("#06B6D4")

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val highlightStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val bmp = bitmap ?: return false
                val targetScale = (currentScale * detector.scaleFactor).coerceIn(1f, maxScale)
                val factor = targetScale / currentScale
                currentScale = targetScale

                val totalScale = baseScale * currentScale
                val focusX = detector.focusX
                val focusY = detector.focusY
                translateX = focusX - (focusX - translateX) * factor
                translateY = focusY - (focusY - translateY) * factor
                clampTranslation(bmp.width, bmp.height, totalScale)
                invalidate()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                val bmp = bitmap ?: return false
                translateX -= distanceX
                translateY -= distanceY
                clampTranslation(bmp.width, bmp.height, baseScale * currentScale)
                invalidate()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentScale > 1.2f) {
                    resetZoom()
                } else {
                    val bmp = bitmap ?: return true
                    val factor = 2.5f / currentScale
                    currentScale = 2.5f
                    translateX = e.x - (e.x - translateX) * factor
                    translateY = e.y - (e.y - translateY) * factor
                    clampTranslation(bmp.width, bmp.height, baseScale * currentScale)
                    invalidate()
                }
                return true
            }
        }
    )

    fun setDocumentBitmap(bmp: Bitmap?) {
        bitmap = bmp
        highlightBox = null
        resetZoom()
    }

    fun resetZoom() {
        val bmp = bitmap
        if (bmp == null || width <= 0 || height <= 0) {
            currentScale = 1f
            invalidate()
            return
        }
        baseScale = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        currentScale = 1f
        val drawnW = bmp.width * baseScale
        val drawnH = bmp.height * baseScale
        translateX = (width - drawnW) / 2f
        translateY = (height - drawnH) / 2f
        invalidate()
    }

    fun focusOnSourceBox(box: ExtractionValidator.SourceBoxRef?, isUncertain: Boolean) {
        val bmp = bitmap ?: return
        if (box == null || box.width <= 0f || box.height <= 0f) {
            highlightBox = null
            invalidate()
            return
        }

        // Handle normalized (0..1) vs pixel coordinates transparently
        val isNormalized = box.x <= 1.2f && box.y <= 1.2f && box.width <= 1.2f && box.height <= 1.2f
        val left = if (isNormalized) box.x * bmp.width else box.x
        val top = if (isNormalized) box.y * bmp.height else box.y
        val right = left + (if (isNormalized) box.width * bmp.width else box.width)
        val bottom = top + (if (isNormalized) box.height * bmp.height else box.height)

        highlightBox = RectF(
            left.coerceIn(0f, bmp.width.toFloat()),
            top.coerceIn(0f, bmp.height.toFloat()),
            right.coerceIn(0f, bmp.width.toFloat()),
            bottom.coerceIn(0f, bmp.height.toFloat())
        )
        highlightColor = if (isUncertain) Color.parseColor("#F59E0B") else Color.parseColor("#10B981")

        if (width > 0 && height > 0) {
            baseScale = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            currentScale = 2.6f
            val totalScale = baseScale * currentScale
            val cx = highlightBox!!.centerX()
            val cy = highlightBox!!.centerY()
            translateX = (width / 2f) - (cx * totalScale)
            translateY = (height / 2f) - (cy * totalScale)
            clampTranslation(bmp.width, bmp.height, totalScale)
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetZoom()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        var handled = scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            handled = gestureDetector.onTouchEvent(event) || handled
        }
        return handled || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (bmp.isRecycled) return

        val totalScale = baseScale * currentScale
        drawMatrix.reset()
        drawMatrix.postScale(totalScale, totalScale)
        drawMatrix.postTranslate(translateX, translateY)
        canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)

        val box = highlightBox ?: return
        val mapped = RectF()
        drawMatrix.mapRect(mapped, box)
        val pad = 6f * resources.displayMetrics.density
        mapped.inset(-pad, -pad)

        highlightFillPaint.color = Color.argb(
            48,
            Color.red(highlightColor),
            Color.green(highlightColor),
            Color.blue(highlightColor)
        )
        highlightStrokePaint.color = highlightColor
        canvas.drawRoundRect(mapped, 8f, 8f, highlightFillPaint)
        canvas.drawRoundRect(mapped, 8f, 8f, highlightStrokePaint)
    }

    private fun clampTranslation(bmpW: Int, bmpH: Int, totalScale: Float) {
        val drawnW = bmpW * totalScale
        val drawnH = bmpH * totalScale
        translateX = if (drawnW <= width) {
            (width - drawnW) / 2f
        } else {
            translateX.coerceIn(width - drawnW, 0f)
        }
        translateY = if (drawnH <= height) {
            (height - drawnH) / 2f
        } else {
            translateY.coerceIn(height - drawnH, 0f)
        }
    }
}
