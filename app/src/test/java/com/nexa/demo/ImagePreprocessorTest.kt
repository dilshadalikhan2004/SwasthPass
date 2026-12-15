package com.nexa.demo

import com.nexa.demo.docai.ImagePreprocessor
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tan

class ImagePreprocessorTest {

    @Test
    fun `computeInSampleSize scales down oversized images safely without oversampling`() {
        assertEquals(1, ImagePreprocessor.computeInSampleSize(1024, 768, 2048))
        assertEquals(1, ImagePreprocessor.computeInSampleSize(2048, 1536, 2048))
        assertEquals(2, ImagePreprocessor.computeInSampleSize(4096, 3072, 2048))
        assertEquals(4, ImagePreprocessor.computeInSampleSize(8192, 6144, 2048))
    }

    @Test
    fun `assessGrayscaleQuality accepts sharp document and rejects blurry or tiny scans`() {
        val w = 120
        val h = 160
        // Sharp synthetic document: white paper (235) with crisp dark text rows (25)
        val sharp = IntArray(w * h) { 235 }
        for (y in listOf(20, 40, 60, 80, 100, 120)) {
            for (x in 15 until 105) {
                if ((x / 3) % 2 == 0) {
                    sharp[y * w + x] = 25
                    sharp[(y + 1) * w + x] = 25
                }
            }
        }
        val sharpReport = ImagePreprocessor.assessGrayscaleQuality(sharp, w, h, 1200, 1600)
        assertFalse(sharpReport.shouldRetake)
        assertFalse(sharpReport.issues.contains(ImagePreprocessor.ImageQualityIssue.BLURRY))
        assertFalse(sharpReport.issues.contains(ImagePreprocessor.ImageQualityIssue.LOW_RESOLUTION))
        assertTrue(sharpReport.blurVariance > 35.0)

        // Tiny resolution scan
        val tinyReport = ImagePreprocessor.assessGrayscaleQuality(sharp, w, h, 240, 320)
        assertTrue(tinyReport.issues.contains(ImagePreprocessor.ImageQualityIssue.LOW_RESOLUTION))
        assertTrue(tinyReport.shouldRetake)

        // Blurred document: smooth low-frequency gradient across rows (same p5..p95 span, near-zero Laplacian)
        val blurred = IntArray(w * h) { idx ->
            val y = idx / w
            (40 + (y * 160 / h)).coerceIn(0, 255)
        }
        val blurReport = ImagePreprocessor.assessGrayscaleQuality(blurred, w, h, 1200, 1600)
        assertTrue(blurReport.issues.contains(ImagePreprocessor.ImageQualityIssue.BLURRY))
        assertTrue(blurReport.shouldRetake)
    }

    @Test
    fun `assessGrayscaleQuality flags dark underexposed scan`() {
        val w = 64
        val h = 64
        val dark = IntArray(w * h) { 12 }
        val report = ImagePreprocessor.assessGrayscaleQuality(dark, w, h, 1200, 1600)
        assertTrue(report.issues.contains(ImagePreprocessor.ImageQualityIssue.TOO_DARK))
        assertTrue(report.shouldRetake)
    }

    @Test
    fun `estimateSkewAngleDegrees detects horizontal vs tilted text lines`() {
        val w = 160
        val h = 160
        val flat = IntArray(w * h) { 240 }
        for (y in listOf(30, 50, 70, 90, 110, 130)) {
            for (x in 20 until 140) {
                flat[y * w + x] = 30
                flat[(y + 1) * w + x] = 30
            }
        }
        val flatSkew = ImagePreprocessor.estimateSkewAngleDegrees(flat, w, h)
        assertTrue("Expected near-zero skew for horizontal lines, got $flatSkew", abs(flatSkew) <= 1.0f)

        // Tilted lines at ~+5 degrees
        val tilted = IntArray(w * h) { 240 }
        val slope = tan(Math.toRadians(5.0))
        for (baseY in listOf(30, 50, 70, 90, 110, 130)) {
            for (x in 20 until 140) {
                val y = (baseY - (x - w / 2) * slope).roundToInt()
                if (y in 2 until h - 2) {
                    tilted[y * w + x] = 30
                    tilted[(y + 1) * w + x] = 30
                }
            }
        }
        val detected = ImagePreprocessor.estimateSkewAngleDegrees(tilted, w, h)
        assertTrue("Expected positive tilt around +5 deg, got $detected", detected in 3.0f..7.0f)
    }

    @Test
    fun `enhanceContrastNonDestructive expands faded dynamic range without binarizing ink`() {
        val w = 40
        val h = 40
        // Faded gray paper (150) and faded gray ink (115) — non-binary subtle contrast
        val argb = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val v = when {
                y == 20 && x in 10..15 -> 110 // minus sign / decimal stroke
                y == 20 && x == 18 -> 118     // fainter handwriting stroke
                else -> 150
            }
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val gray = IntArray(argb.size) { argb[it] and 0xFF }
        val report = ImagePreprocessor.assessGrayscaleQuality(gray, w, h, 1000, 1000)
        assertTrue(report.issues.contains(ImagePreprocessor.ImageQualityIssue.LOW_CONTRAST))

        val enhanced = ImagePreprocessor.enhanceContrastNonDestructive(argb, w, h, report)
        val stroke1 = enhanced[20 * w + 12] and 0xFF
        val stroke2 = enhanced[20 * w + 18] and 0xFF
        val bg = enhanced[5 * w + 5] and 0xFF

        // Background should be brighter, strokes preserved with distinct gray levels (not flattened together)
        assertTrue("Expected increased ink-to-paper separation", bg - stroke1 > 40)
        assertTrue("Expected distinct non-binary tonal levels preserved", stroke2 > stroke1)
    }
}
