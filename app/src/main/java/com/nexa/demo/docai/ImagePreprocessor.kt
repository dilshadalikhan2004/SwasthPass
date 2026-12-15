package com.nexa.demo.docai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Isolated Stage 4 document image quality assessment and non-destructive preprocessing.
 *
 * Guarantees:
 * - Preserves the original source document untouched on disk.
 * - Reads EXIF orientation from the original source before any bitmap re-encoding.
 * - Uses content-aware enhancements (no destructive binary thresholding that breaks
 *   handwriting strokes, decimals, or negative signs).
 */
object ImagePreprocessor {

    private const val TAG = "ImagePreprocessor"
    private const val MAX_OCR_DIMENSION = 2048
    private const val MAX_VLM_DIMENSION = 1280
    private const val ANALYSIS_MAX_EDGE = 320
    private const val TEMP_RETENTION_MS = 24L * 60L * 60L * 1000L

    enum class ImageQualityIssue {
        LOW_RESOLUTION,
        BLURRY,
        TOO_DARK,
        OVEREXPOSED,
        LOW_CONTRAST,
        SKEWED
    }

    data class ImageQualityReport(
        val width: Int,
        val height: Int,
        val blurVariance: Double,
        val meanLuminance: Double,
        val contrastSpread: Double,
        val estimatedSkewDeg: Float,
        val issues: List<ImageQualityIssue>,
        val shouldRetake: Boolean,
        val userMessage: String?
    )

    data class PreparedDocumentImage(
        val originalFile: File,
        val processedFile: File,
        val qualityReport: ImageQualityReport,
        val appliedDeskewDeg: Float,
        val appliedContrastLift: Boolean
    )

    /**
     * Copies [sourceFile] untouched to `vault_sources/`, evaluates image quality, and writes
     * a recognition-optimized copy to `tmp/` without altering the original file.
     */
    fun prepareDocumentImage(
        sourceFile: File,
        storageRootDir: File,
        forOcr: Boolean = true
    ): PreparedDocumentImage? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null

        val ts = System.currentTimeMillis()
        val sourcesDir = File(storageRootDir, "vault_sources").apply { if (!exists()) mkdirs() }
        val tmpDir = File(storageRootDir, "tmp").apply { if (!exists()) mkdirs() }
        cleanupOldTempFiles(tmpDir)

        val archivedOriginal = File(
            sourcesDir,
            "src_${ts}_${sourceFile.nameWithoutExtension.take(32)}.${sourceFile.extension.ifBlank { "jpg" }}"
        )
        try {
            sourceFile.copyTo(archivedOriginal, overwrite = true)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to archive original copy; using source directly: ${e.message}")
        }
        val preservedOriginal = if (archivedOriginal.exists() && archivedOriginal.length() > 0L) {
            archivedOriginal
        } else {
            sourceFile
        }

        val maxDim = if (forOcr) MAX_OCR_DIMENSION else MAX_VLM_DIMENSION
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val inSample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val decodeOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = false
            inSampleSize = inSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        var bmp = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts) ?: return null
        try {
            bmp = applyExifOrientation(bmp, sourceFile)
            bmp = scaleDownIfNeeded(bmp, maxDim)

            val report = assessBitmapQuality(bmp, bounds.outWidth, bounds.outHeight)
            var appliedDeskew = 0f
            var appliedContrast = false

            // Deskew only when tilt is measurable and within safe phone-capture range
            if (abs(report.estimatedSkewDeg) in 1.5f..12.0f) {
                bmp = rotateBitmapWithPaperFill(bmp, -report.estimatedSkewDeg)
                appliedDeskew = -report.estimatedSkewDeg
            }

            // Gentle, non-destructive tonal lift only when dark or low contrast
            if (report.issues.contains(ImageQualityIssue.LOW_CONTRAST) ||
                report.issues.contains(ImageQualityIssue.TOO_DARK)
            ) {
                bmp = enhanceBitmapContrastNonDestructive(bmp, report)
                appliedContrast = true
            }

            val processedFile = File(tmpDir, "proc_${ts}.jpg")
            FileOutputStream(processedFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }
            if (!processedFile.exists() || processedFile.length() <= 0L) return null

            return PreparedDocumentImage(
                originalFile = preservedOriginal,
                processedFile = processedFile,
                qualityReport = report,
                appliedDeskewDeg = appliedDeskew,
                appliedContrastLift = appliedContrast
            )
        } finally {
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun applyExifOrientation(bitmap: Bitmap, sourceFile: File): Bitmap {
        val orientation = try {
            ExifInterface(sourceFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    postRotate(90f); postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    postRotate(270f); postScale(-1f, 1f)
                }
            }
        }
        if (matrix.isIdentity) return bitmap
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun rotateBitmapWithPaperFill(bitmap: Bitmap, degrees: Float): Bitmap {
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val fillColor = estimateBorderPaperColor(bitmap)
        canvas.drawColor(fillColor)
        val matrix = Matrix().apply {
            postRotate(degrees, bitmap.width / 2f, bitmap.height / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, matrix, paint)
        bitmap.recycle()
        return out
    }

    private fun estimateBorderPaperColor(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        val samples = listOf(
            bitmap.getPixel(0, 0),
            bitmap.getPixel(w - 1, 0),
            bitmap.getPixel(0, h - 1),
            bitmap.getPixel(w - 1, h - 1)
        )
        val r = samples.map { Color.red(it) }.sorted()[1]
        val g = samples.map { Color.green(it) }.sorted()[1]
        val b = samples.map { Color.blue(it) }.sorted()[1]
        return Color.rgb(r, g, b)
    }

    private fun assessBitmapQuality(
        bitmap: Bitmap,
        sourceWidth: Int,
        sourceHeight: Int
    ): ImageQualityReport {
        val longest = max(bitmap.width, bitmap.height)
        val scale = if (longest > ANALYSIS_MAX_EDGE) ANALYSIS_MAX_EDGE.toFloat() / longest else 1f
        val aw = (bitmap.width * scale).roundToInt().coerceAtLeast(16)
        val ah = (bitmap.height * scale).roundToInt().coerceAtLeast(16)
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, aw, ah, true)
        } else {
            bitmap
        }
        val argb = IntArray(aw * ah)
        small.getPixels(argb, 0, aw, 0, 0, aw, ah)
        if (small !== bitmap) small.recycle()

        val gray = IntArray(aw * ah) { idx ->
            val px = argb[idx]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
        }
        return assessGrayscaleQuality(gray, aw, ah, sourceWidth, sourceHeight)
    }

    private fun enhanceBitmapContrastNonDestructive(
        bitmap: Bitmap,
        report: ImageQualityReport
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val enhanced = enhanceContrastNonDestructive(pixels, w, h, report)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(enhanced, 0, w, 0, 0, w, h)
        bitmap.recycle()
        return out
    }

    /**
     * Pure-Kotlin document quality metrics (blur, brightness, contrast, resolution, skew).
     */
    fun assessGrayscaleQuality(
        gray: IntArray,
        width: Int,
        height: Int,
        sourceWidth: Int = width,
        sourceHeight: Int = height
    ): ImageQualityReport {
        require(gray.size >= width * height) { "Grayscale buffer smaller than width*height" }
        val total = width * height
        if (total == 0 || width < 3 || height < 3) {
            return ImageQualityReport(
                width = sourceWidth,
                height = sourceHeight,
                blurVariance = 0.0,
                meanLuminance = 0.0,
                contrastSpread = 0.0,
                estimatedSkewDeg = 0f,
                issues = listOf(ImageQualityIssue.LOW_RESOLUTION),
                shouldRetake = true,
                userMessage = "Image could not be decoded cleanly. Please capture again."
            )
        }

        val hist = IntArray(256)
        var sumLum = 0L
        for (i in 0 until total) {
            val v = gray[i].coerceIn(0, 255)
            hist[v]++
            sumLum += v
        }
        val meanLum = sumLum.toDouble() / total.toDouble()
        val p5 = percentileFromHist(hist, total, 0.05)
        val p95 = percentileFromHist(hist, total, 0.95)
        val contrastSpread = (p95 - p5).toDouble()

        // Laplacian variance for focus/sharpness
        var lapSum = 0.0
        var lapSqSum = 0.0
        var lapCount = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val c = gray[row + x]
                val lap = (4 * c - gray[row - width + x] - gray[row + width + x] - gray[row + x - 1] - gray[row + x + 1]).toDouble()
                lapSum += lap
                lapSqSum += lap * lap
                lapCount++
            }
        }
        val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
        val blurVariance = if (lapCount > 0) max(0.0, (lapSqSum / lapCount) - (lapMean * lapMean)) else 0.0

        val skewDeg = estimateSkewAngleDegrees(gray, width, height)

        val issues = mutableListOf<ImageQualityIssue>()
        val minEdge = min(sourceWidth, sourceHeight)
        if (minEdge < 480) issues.add(ImageQualityIssue.LOW_RESOLUTION)
        if (blurVariance < 35.0) issues.add(ImageQualityIssue.BLURRY)
        if (meanLum < 48.0) issues.add(ImageQualityIssue.TOO_DARK)
        if (meanLum > 238.0) issues.add(ImageQualityIssue.OVEREXPOSED)
        if (contrastSpread < 45.0) issues.add(ImageQualityIssue.LOW_CONTRAST)
        if (abs(skewDeg) >= 1.5f) issues.add(ImageQualityIssue.SKEWED)

        val severelySmall = minEdge < 320
        val severelyBlurry = blurVariance < 16.0 && contrastSpread >= 25.0
        val severelyExposed = meanLum < 22.0 || meanLum > 248.0
        val shouldRetake = severelySmall || severelyBlurry || severelyExposed

        val userMessage = when {
            severelySmall ->
                "Image resolution is too low (${sourceWidth}×${sourceHeight}) for small prescription text. Move closer and capture again."
            severelyBlurry ->
                "Image appears too blurry to reliably read numbers or decimals. Hold steady in good light and capture again."
            severelyExposed ->
                if (meanLum < 22.0) "Image is too dark to read clearly. Turn on flash or improve lighting and capture again."
                else "Image is heavily washed out / overexposed. Reduce glare and capture again."
            issues.contains(ImageQualityIssue.BLURRY) ->
                "Slight motion blur detected — please double-check extracted values carefully."
            issues.contains(ImageQualityIssue.LOW_RESOLUTION) ->
                "Low resolution scan — small decimal points or units may need confirmation."
            else -> null
        }

        return ImageQualityReport(
            width = sourceWidth,
            height = sourceHeight,
            blurVariance = blurVariance,
            meanLuminance = meanLum,
            contrastSpread = contrastSpread,
            estimatedSkewDeg = skewDeg,
            issues = issues,
            shouldRetake = shouldRetake,
            userMessage = userMessage
        )
    }

    /**
     * Estimates document skew angle in degrees (-8..+8) by maximizing horizontal
     * gradient-row projection variance.
     */
    internal fun estimateSkewAngleDegrees(gray: IntArray, width: Int, height: Int): Float {
        if (width < 24 || height < 24) return 0f

        // Compute binary-free vertical gradient magnitudes (horizontal text edges)
        val edgePointsX = IntArray(width * height)
        val edgePointsY = IntArray(width * height)
        var edgeCount = 0
        for (y in 1 until height - 1 step 2) {
            val row = y * width
            for (x in 1 until width - 1 step 2) {
                val dy = abs(gray[row + width + x] - gray[row - width + x])
                if (dy >= 22) {
                    edgePointsX[edgeCount] = x
                    edgePointsY[edgeCount] = y
                    edgeCount++
                }
            }
        }
        if (edgeCount < 40) return 0f

        val cx = width / 2.0
        val cy = height / 2.0
        var bestAngle = 0f
        var bestScore = -1.0

        var angle = -8.0
        while (angle <= 8.0) {
            val rad = Math.toRadians(angle)
            val cosA = cos(rad)
            val sinA = sin(rad)
            val rowBins = IntArray(height)
            for (i in 0 until edgeCount) {
                val dx = edgePointsX[i] - cx
                val dy = edgePointsY[i] - cy
                val ry = (dx * sinA + dy * cosA + cy).roundToInt()
                if (ry in 0 until height) {
                    rowBins[ry]++
                }
            }
            var sumSq = 0.0
            for (count in rowBins) {
                sumSq += count.toDouble() * count.toDouble()
            }
            if (sumSq > bestScore) {
                bestScore = sumSq
                bestAngle = angle.toFloat()
            }
            angle += 1.0
        }
        return bestAngle
    }

    /**
     * Gentle tonal stretch (p2..p98 capped at 2.2x gain) that improves readability of faded
     * ink or shadows without binary thresholding, preserving decimals, minus signs, and handwriting.
     */
    fun enhanceContrastNonDestructive(
        argb: IntArray,
        width: Int,
        height: Int,
        report: ImageQualityReport
    ): IntArray {
        val total = width * height
        if (argb.size < total || total == 0) return argb

        val hist = IntArray(256)
        for (i in 0 until total) {
            val px = argb[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val lum = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
            hist[lum]++
        }

        val minLum = percentileFromHist(hist, total, 0.001)
        val high = percentileFromHist(hist, total, 0.98)
        val span = (high - minLum).coerceAtLeast(1)
        val gain = min(2.2f, 225f / span.toFloat())
        val paperTarget = when {
            report.issues.contains(ImageQualityIssue.TOO_DARK) -> max(high + 45, 210).coerceAtMost(240)
            high < 225 -> 225
            else -> high
        }

        val out = IntArray(total)
        for (i in 0 until total) {
            val px = argb[i]
            val a = (px ushr 24) and 0xFF
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val nr = (paperTarget - (high - r) * gain).roundToInt().coerceIn(0, 255)
            val ng = (paperTarget - (high - g) * gain).roundToInt().coerceIn(0, 255)
            val nb = (paperTarget - (high - b) * gain).roundToInt().coerceIn(0, 255)
            out[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        return out
    }

    private fun percentileFromHist(hist: IntArray, total: Int, fraction: Double): Int {
        val target = (total * fraction).roundToInt().coerceIn(0, max(0, total - 1))
        var cumulative = 0
        for (i in hist.indices) {
            cumulative += hist[i]
            if (cumulative >= target) return i
        }
        return 255
    }

    private fun cleanupOldTempFiles(tmpDir: File) {
        val cutoff = System.currentTimeMillis() - TEMP_RETENTION_MS
        tmpDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }
}
