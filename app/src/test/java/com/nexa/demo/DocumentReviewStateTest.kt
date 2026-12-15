package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier.MedicalDocumentType
import com.nexa.demo.docai.DocumentReviewState
import com.nexa.demo.docai.ExtractionValidator.ExtractedField
import com.nexa.demo.docai.ExtractionValidator.FieldConfidenceState
import com.nexa.demo.docai.ExtractionValidator.SourceBoxRef
import com.nexa.demo.docai.ExtractionValidator.ValidatedDocument
import com.nexa.demo.docai.ExtractionValidator.ValidationStatus
import com.nexa.demo.docai.ExtractionValidator.VerificationStatus
import com.nexa.demo.docai.OcrLayoutEngine
import com.nexa.demo.docai.OcrLayoutEngine.NormalizedBox
import com.nexa.demo.docai.OcrLayoutEngine.OcrRegion
import org.junit.Assert.*
import org.junit.Test

class DocumentReviewStateTest {

    @Test
    fun `review state supports one-tap clear confirm, inline edits preserving OCR, and save gate`() {
        val doc = ValidatedDocument(
            documentId = "doc_rev_1",
            documentTypeId = MedicalDocumentType.EYE_PRESCRIPTION.id,
            fields = listOf(
                ExtractedField(
                    fieldKey = "eye.new.od.axis",
                    section = "New Rx · OD",
                    label = "AXIS",
                    extractedValue = "80",
                    originalOcrText = "80",
                    documentId = "doc_rev_1",
                    pageNumber = 1,
                    sourceBbox = SourceBoxRef(10f, 20f, 30f, 15f),
                    confidenceState = FieldConfidenceState.RECOGNIZED,
                    validationStatus = ValidationStatus.VALID
                ),
                ExtractedField(
                    fieldKey = "eye.new.od.sph",
                    section = "New Rx · OD",
                    label = "SPH",
                    extractedValue = "1.25",
                    originalOcrText = "-1.25",
                    documentId = "doc_rev_1",
                    pageNumber = 1,
                    sourceBbox = SourceBoxRef(50f, 20f, 40f, 15f),
                    confidenceState = FieldConfidenceState.NEEDS_CONFIRMATION,
                    validationStatus = ValidationStatus.SIGN_OR_DECIMAL_MISMATCH
                ),
                ExtractedField(
                    fieldKey = "eye.new.os.add",
                    section = "New Rx · OS",
                    label = "ADD",
                    extractedValue = "[UNREADABLE]",
                    originalOcrText = "??",
                    documentId = "doc_rev_1",
                    pageNumber = 1,
                    confidenceState = FieldConfidenceState.UNREADABLE,
                    validationStatus = ValidationStatus.UNREADABLE_INPUT
                )
            ),
            recognizedCount = 1,
            needsConfirmationCount = 1,
            unreadableCount = 1
        )

        assertFalse(doc.canSaveAsVerified)
        assertEquals(2, DocumentReviewState.remainingRequiredReviewCount(doc))
        assertEquals("Looks clear", DocumentReviewState.userFriendlyStatusLabel(doc.fields[0]))
        assertEquals("Please check", DocumentReviewState.userFriendlyStatusLabel(doc.fields[1]))
        assertEquals("Couldn't read", DocumentReviewState.userFriendlyStatusLabel(doc.fields[2]))

        // Accept all clear fields -> confirms AXIS, leaves SPH & ADD unverified
        val step1 = DocumentReviewState.acceptAllClearFields(doc)
        assertEquals(VerificationStatus.USER_CONFIRMED, step1.fields[0].verificationStatus)
        assertEquals(VerificationStatus.UNVERIFIED, step1.fields[1].verificationStatus)
        assertFalse(step1.canSaveAsVerified)

        // Correct SPH -> preserves originalOcrText "-1.25" while updating effectiveValue
        val step2 = DocumentReviewState.correctField(step1, "eye.new.od.sph", "-1.25")
        val sph = step2.fields.first { it.fieldKey == "eye.new.od.sph" }
        assertEquals(VerificationStatus.USER_CORRECTED, sph.verificationStatus)
        assertEquals("-1.25", sph.effectiveValue)
        assertEquals("-1.25", sph.originalOcrText)
        assertEquals("Edited", DocumentReviewState.userFriendlyStatusLabel(sph))
        assertFalse(step2.canSaveAsVerified) // ADD is still unverified

        // Reject unreadable ADD -> unlocks saving!
        val step3 = DocumentReviewState.rejectField(step2, "eye.new.os.add")
        assertTrue(step3.canSaveAsVerified)
        assertEquals(0, DocumentReviewState.remainingRequiredReviewCount(step3))

        // JSON round-trip preserves everything
        val encoded = DocumentReviewState.encodeValidatedDocument(step3)
        val decoded = DocumentReviewState.decodeValidatedDocument(encoded)
        assertEquals(step3, decoded)
    }

    @Test
    fun `deterministic fallback payload extracts lab rows and medications without LLM`() {
        val labLayout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Hemoglobin", 0.96f, NormalizedBox(20f, 50f, 100f, 20f)),
                    OcrRegion("14.7", 0.97f, NormalizedBox(180f, 50f, 45f, 20f)),
                    OcrRegion("g/dL", 0.95f, NormalizedBox(260f, 50f, 45f, 20f)),
                    OcrRegion("13.0-18.0", 0.94f, NormalizedBox(350f, 50f, 80f, 20f))
                )
            )
        )
        val labFallback = DocumentReviewState.buildDeterministicFallbackPayload(
            MedicalDocumentType.LABORATORY_REPORT,
            labLayout
        )
        assertEquals(1, labFallback.labReport?.tests?.size)
        assertEquals("Hemoglobin", labFallback.labReport?.tests?.first()?.testName)
        assertEquals("14.7", labFallback.labReport?.tests?.first()?.result)
        assertEquals("g/dL", labFallback.labReport?.tests?.first()?.unit)

        val rxLayout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Tab. Amoxicillin 500mg BID", 0.94f, NormalizedBox(20f, 50f, 220f, 20f))
                )
            )
        )
        val rxFallback = DocumentReviewState.buildDeterministicFallbackPayload(
            MedicalDocumentType.GENERAL_PRESCRIPTION,
            rxLayout
        )
        assertEquals(1, rxFallback.medicationRx?.medications?.size)
        assertTrue(rxFallback.medicationRx!!.medications.first().medicineName.contains("Amoxicillin"))
    }
}
