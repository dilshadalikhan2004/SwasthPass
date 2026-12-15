package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier
import com.nexa.demo.docai.HandwritingAssessor
import com.nexa.demo.docai.OcrLayoutEngine
import com.nexa.demo.docai.OcrLayoutEngine.NormalizedBox
import com.nexa.demo.docai.OcrLayoutEngine.OcrRegion
import org.junit.Assert.*
import org.junit.Test

class OcrLayoutAndHandwritingTest {

    @Test
    fun `reconstructPageLayout sorts reading order, aligns table columns, and detects sections`() {
        // Deliberately shuffled regions from a lab report with header, section gap, and 4-column table
        val shuffledRegions = listOf(
            OcrRegion("g/dL", 0.96f, NormalizedBox(340f, 180f, 48f, 20f)),
            OcrRegion("13.0-18.0", 0.94f, NormalizedBox(470f, 180f, 95f, 20f)),
            OcrRegion("Hemoglobin", 0.97f, NormalizedBox(20f, 180f, 110f, 20f)),
            OcrRegion("14.7", 0.98f, NormalizedBox(210f, 180f, 45f, 20f)),

            OcrRegion("Clinic", 0.95f, NormalizedBox(85f, 20f, 60f, 22f)),
            OcrRegion("City", 0.95f, NormalizedBox(20f, 20f, 52f, 22f)),

            // Second table row
            OcrRegion("7.8", 0.93f, NormalizedBox(210f, 210f, 35f, 20f)),
            OcrRegion("WBC", 0.95f, NormalizedBox(20f, 210f, 50f, 20f)),
            OcrRegion("4.5-11.0", 0.92f, NormalizedBox(470f, 210f, 90f, 20f)),
            OcrRegion("k/uL", 0.91f, NormalizedBox(340f, 210f, 48f, 20f))
        )

        val page = OcrLayoutEngine.reconstructPageLayout(shuffledRegions, pageNumber = 1)
        assertEquals(3, page.lines.size)
        assertFalse(page.lines[0].isTableRow)
        assertEquals("City Clinic", page.lines[0].formattedText)

        assertTrue(page.lines[1].isTableRow)
        assertEquals("Hemoglobin | 14.7 | g/dL | 13.0-18.0", page.lines[1].formattedText)
        assertEquals("WBC | 7.8 | k/uL | 4.5-11.0", page.lines[2].formattedText)

        // Vertical gap from y=42 to y=180 (> 1.75 * 20) inserts a section blank line
        assertTrue(page.structuredText.contains("City Clinic\n\nHemoglobin | 14.7 | g/dL | 13.0-18.0"))
    }

    @Test
    fun `reconstructDocumentLayout preserves multi-page order and aggregates confidence`() {
        val page1 = listOf(
            OcrRegion("Page 1 Header", 0.95f, NormalizedBox(20f, 20f, 160f, 20f), pageNumber = 1)
        )
        val page2 = listOf(
            OcrRegion("Page 2 Meds", 0.55f, NormalizedBox(20f, 20f, 140f, 20f), pageNumber = 2),
            OcrRegion("500mg", 0.90f, NormalizedBox(220f, 20f, 60f, 20f), pageNumber = 2)
        )

        val doc = OcrLayoutEngine.reconstructDocumentLayout(listOf(page1, page2))
        assertEquals(2, doc.pages.size)
        assertEquals(3, doc.totalRegions)
        assertTrue(doc.hasConfidenceScores)
        assertTrue(doc.combinedText.contains("--- PAGE 1 ---"))
        assertTrue(doc.combinedText.contains("--- PAGE 2 ---"))
        assertEquals(1f / 3f, doc.lowConfidenceRatio, 0.01f)
    }

    @Test
    fun `reconstructPageLayout does not invent confidence issues when native scores are absent`() {
        val unpopulatedScores = listOf(
            OcrRegion("Hemoglobin", 0f, NormalizedBox(20f, 20f, 110f, 20f)),
            OcrRegion("14.7", 0f, NormalizedBox(200f, 20f, 45f, 20f))
        )
        val doc = OcrLayoutEngine.reconstructDocumentLayout(listOf(unpopulatedScores))
        assertFalse(doc.hasConfidenceScores)
        assertEquals(0f, doc.lowConfidenceRatio, 0.001f)
    }

    @Test
    fun `handwriting assessor distinguishes clean printed OCR from handwritten or degraded scans`() {
        val cleanPrinted = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Patient: Sample Patient", 0.95f, NormalizedBox(20f, 20f, 180f, 20f)),
                    OcrRegion("Tab. Omeprazole 20mg", 0.93f, NormalizedBox(20f, 50f, 220f, 20f)),
                    OcrRegion("Once daily before breakfast", 0.91f, NormalizedBox(20f, 80f, 260f, 20f)),
                    OcrRegion("Duration: 14 days", 0.94f, NormalizedBox(20f, 110f, 180f, 20f)),
                    OcrRegion("Dr. Vicente", 0.96f, NormalizedBox(20f, 140f, 120f, 20f))
                )
            )
        )
        val cleanRes = HandwritingAssessor.assess(cleanPrinted)
        assertEquals(HandwritingAssessor.ScriptLikelihood.PRINTED, cleanRes.likelihood)
        assertFalse(cleanRes.recommendVisualReview)

        val degradedHw = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Rx", 0.45f, NormalizedBox(20f, 20f, 30f, 20f)),
                    OcrRegion("Az", 0.35f, NormalizedBox(20f, 50f, 30f, 20f)),
                    OcrRegion("500", 0.50f, NormalizedBox(70f, 50f, 40f, 20f))
                )
            )
        )
        val hwRes = HandwritingAssessor.assess(degradedHw, userHint = "handwritten prescription")
        assertEquals(HandwritingAssessor.ScriptLikelihood.LIKELY_HANDWRITTEN, hwRes.likelihood)
        assertTrue(hwRes.recommendVisualReview)
        assertNotNull(hwRes.userNotice)

        val vlmPrompt = HandwritingAssessor.buildHandwritingVlmPrompt(
            DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION,
            "Rx Az 500"
        )
        assertTrue(vlmPrompt.contains("[UNREADABLE]"))
        assertTrue(vlmPrompt.contains("NEVER guess"))

        // Verify CJK/tilde misreads emitted by PaddleOCR on handwritten eye Rx trigger LIKELY_HANDWRITTEN
        val paddleCjkGarble = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("New Glass Prescription", 0.92f, NormalizedBox(20f, 20f, 180f, 20f)),
                    OcrRegion("一D", 0f, NormalizedBox(20f, 60f, 30f, 20f)),
                    OcrRegion("以~", 0f, NormalizedBox(20f, 90f, 30f, 20f)),
                    OcrRegion("V~X", 0f, NormalizedBox(20f, 120f, 30f, 20f))
                )
            )
        )
        val garbleRes = HandwritingAssessor.assess(paddleCjkGarble)
        assertEquals(HandwritingAssessor.ScriptLikelihood.LIKELY_HANDWRITTEN, garbleRes.likelihood)
        assertTrue(garbleRes.recommendVisualReview)
    }
}
