package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier.MedicalDocumentType
import com.nexa.demo.docai.DocumentSchemas.BillLineItem
import com.nexa.demo.docai.DocumentSchemas.EyeMeasure
import com.nexa.demo.docai.DocumentSchemas.EyePrescriptionData
import com.nexa.demo.docai.DocumentSchemas.EyePrescriptionSection
import com.nexa.demo.docai.DocumentSchemas.LabTestItem
import com.nexa.demo.docai.DocumentSchemas.LaboratoryReportData
import com.nexa.demo.docai.DocumentSchemas.MedicalBillData
import com.nexa.demo.docai.DocumentSchemas.MedicationItem
import com.nexa.demo.docai.DocumentSchemas.MedicationPrescriptionData
import com.nexa.demo.docai.DocumentSchemas.StructuredDocumentPayload
import com.nexa.demo.docai.ExtractionValidator
import com.nexa.demo.docai.ExtractionValidator.FieldConfidenceState
import com.nexa.demo.docai.ExtractionValidator.ValidationStatus
import com.nexa.demo.docai.ExtractionValidator.VerificationStatus
import com.nexa.demo.docai.HandwritingAssessor
import com.nexa.demo.docai.HandwritingAssessor.HandwritingAssessment
import com.nexa.demo.docai.HandwritingAssessor.ScriptLikelihood
import com.nexa.demo.docai.OcrLayoutEngine
import com.nexa.demo.docai.OcrLayoutEngine.NormalizedBox
import com.nexa.demo.docai.OcrLayoutEngine.OcrRegion
import org.junit.Assert.*
import org.junit.Test

class ExtractionValidatorTest {

    private val printedAssessment = HandwritingAssessment(
        likelihood = ScriptLikelihood.PRINTED,
        reasons = emptyList(),
        recommendVisualReview = false,
        userNotice = null
    )

    @Test
    fun `eye prescription validation detects sign drops, invalid axis, and preserves provenance`() {
        val layout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("OD", 0.96f, NormalizedBox(20f, 40f, 30f, 20f)),
                    OcrRegion("-1.25", 0.95f, NormalizedBox(100f, 40f, 50f, 20f)),
                    OcrRegion("-0.50", 0.94f, NormalizedBox(180f, 40f, 50f, 20f)),
                    OcrRegion("80", 0.97f, NormalizedBox(260f, 40f, 30f, 20f)),
                    OcrRegion("OS", 0.96f, NormalizedBox(20f, 80f, 30f, 20f)),
                    OcrRegion("-0.75", 0.95f, NormalizedBox(100f, 80f, 50f, 20f)),
                    OcrRegion("210", 0.92f, NormalizedBox(260f, 80f, 40f, 20f))
                )
            )
        )

        val payload = StructuredDocumentPayload(
            documentTypeId = MedicalDocumentType.EYE_PRESCRIPTION.id,
            eyeRx = EyePrescriptionData(
                examinationDate = "2026-02-16",
                newPrescription = EyePrescriptionSection(
                    od = EyeMeasure(sph = "1.25", cyl = "-0.50", axis = "80"), // dropped minus on OD SPH!
                    os = EyeMeasure(sph = "-0.75", axis = "210")                // invalid axis > 180!
                )
            )
        )

        val validated = ExtractionValidator.validate(
            documentId = "doc_eye_1",
            docType = MedicalDocumentType.EYE_PRESCRIPTION,
            payload = payload,
            layout = layout,
            handwriting = printedAssessment
        )

        val odSph = validated.fields.first { it.fieldKey == "eye.new.od.sph" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, odSph.confidenceState)
        assertEquals(ValidationStatus.SIGN_OR_DECIMAL_MISMATCH, odSph.validationStatus)
        assertEquals("-1.25", odSph.originalOcrText)
        assertNotNull(odSph.sourceBbox)
        assertEquals("doc_eye_1", odSph.documentId)
        assertEquals(VerificationStatus.UNVERIFIED, odSph.verificationStatus)

        val odAxis = validated.fields.first { it.fieldKey == "eye.new.od.axis" }
        assertEquals(FieldConfidenceState.RECOGNIZED, odAxis.confidenceState)
        assertEquals(VerificationStatus.UNVERIFIED, odAxis.verificationStatus) // Recognized != Verified

        val osAxis = validated.fields.first { it.fieldKey == "eye.new.os.axis" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, osAxis.confidenceState)
        assertEquals(ValidationStatus.SUSPICIOUS_FORMAT, osAxis.validationStatus)
    }

    @Test
    fun `lab report validation flags missing unit on numeric result and duplicate tests`() {
        val layout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Hemoglobin", 0.96f, NormalizedBox(20f, 50f, 100f, 20f)),
                    OcrRegion("14.7", 0.97f, NormalizedBox(160f, 50f, 40f, 20f)),
                    OcrRegion("WBC", 0.95f, NormalizedBox(20f, 90f, 50f, 20f)),
                    OcrRegion("7.8", 0.94f, NormalizedBox(160f, 90f, 35f, 20f)),
                    OcrRegion("k/uL", 0.93f, NormalizedBox(240f, 90f, 45f, 20f))
                )
            )
        )

        val payload = StructuredDocumentPayload(
            documentTypeId = MedicalDocumentType.LABORATORY_REPORT.id,
            labReport = LaboratoryReportData(
                reportDate = "2026-13-45", // invalid date!
                tests = listOf(
                    LabTestItem(testName = "Hemoglobin", result = "14.7", unit = ""), // missing unit!
                    LabTestItem(testName = "WBC", result = "7.8", unit = "k/uL"),
                    LabTestItem(testName = "WBC", result = "7.8", unit = "k/uL")     // duplicate!
                )
            )
        )

        val validated = ExtractionValidator.validate(
            documentId = "doc_lab_1",
            docType = MedicalDocumentType.LABORATORY_REPORT,
            payload = payload,
            layout = layout,
            handwriting = printedAssessment
        )

        val dateField = validated.fields.first { it.fieldKey == "lab.reportDate" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, dateField.confidenceState)
        assertEquals(ValidationStatus.SUSPICIOUS_FORMAT, dateField.validationStatus)

        val hbResult = validated.fields.first { it.fieldKey == "lab.test[0].result" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, hbResult.confidenceState)
        assertEquals(ValidationStatus.MISSING_UNIT, hbResult.validationStatus)

        val dupWbc = validated.fields.first { it.fieldKey == "lab.test[2].result" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, dupWbc.confidenceState)
        assertEquals(ValidationStatus.DUPLICATE_OR_CONFLICT, dupWbc.validationStatus)
    }

    @Test
    fun `handwritten prescription never auto-marks medications as recognized and flags unreadable`() {
        val layout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Amoxicillin", 0.95f, NormalizedBox(20f, 40f, 100f, 20f)),
                    OcrRegion("500mg", 0.95f, NormalizedBox(140f, 40f, 60f, 20f))
                )
            )
        )
        val hwAssessment = HandwritingAssessment(
            likelihood = ScriptLikelihood.LIKELY_HANDWRITTEN,
            reasons = listOf("User indicated handwritten"),
            recommendVisualReview = true,
            userNotice = "Verify handwritten fields"
        )
        val payload = StructuredDocumentPayload(
            documentTypeId = MedicalDocumentType.HANDWRITTEN_PRESCRIPTION.id,
            medicationRx = MedicationPrescriptionData(
                isHandwritten = true,
                medications = listOf(
                    MedicationItem(
                        medicineName = "Amoxicillin",
                        strength = "500mg",
                        dosage = "[UNREADABLE]",
                        frequency = "BID"
                    )
                )
            )
        )

        val validated = ExtractionValidator.validate(
            documentId = "doc_rx_hw",
            docType = MedicalDocumentType.HANDWRITTEN_PRESCRIPTION,
            payload = payload,
            layout = layout,
            handwriting = hwAssessment,
            existingVaultText = "- **Amoxicillin 250mg** twice daily"
        )

        val nameField = validated.fields.first { it.fieldKey == "rx.med[0].name" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, nameField.confidenceState)
        assertEquals(ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW, nameField.validationStatus)

        val dosageField = validated.fields.first { it.fieldKey == "rx.med[0].dosage" }
        assertEquals(FieldConfidenceState.UNREADABLE, dosageField.confidenceState)

        assertTrue(validated.structuralWarnings.any { it.contains("strength change") })
        assertFalse(validated.canSaveAsVerified)
    }

    @Test
    fun `medical bill validation detects arithmetic mismatch and verification gate unlocks once confirmed`() {
        val layout = OcrLayoutEngine.reconstructDocumentLayout(
            listOf(
                listOf(
                    OcrRegion("Metro Lab", 0.95f, NormalizedBox(20f, 20f, 100f, 20f)),
                    OcrRegion("CBC Panel", 0.95f, NormalizedBox(20f, 60f, 100f, 20f)),
                    OcrRegion("450.00", 0.95f, NormalizedBox(200f, 60f, 60f, 20f)),
                    OcrRegion("900.00", 0.95f, NormalizedBox(200f, 100f, 60f, 20f))
                )
            )
        )
        val payload = StructuredDocumentPayload(
            documentTypeId = MedicalDocumentType.MEDICAL_BILL_INVOICE.id,
            medicalBill = MedicalBillData(
                provider = "Metro Lab",
                items = listOf(BillLineItem(description = "CBC Panel", lineTotal = "450.00")),
                totalAmount = "900.00" // mismatch: 450 != 900
            )
        )

        val validated = ExtractionValidator.validate(
            documentId = "doc_bill_1",
            docType = MedicalDocumentType.MEDICAL_BILL_INVOICE,
            payload = payload,
            layout = layout,
            handwriting = printedAssessment
        )
        val totalField = validated.fields.first { it.fieldKey == "bill.totalAmount" }
        assertEquals(FieldConfidenceState.NEEDS_CONFIRMATION, totalField.confidenceState)
        assertEquals(ValidationStatus.ARITHMETIC_MISMATCH, totalField.validationStatus)
        assertFalse(validated.canSaveAsVerified)

        // Simulate user confirming/correcting the uncertain field
        val updatedFields = validated.fields.map { f ->
            if (f.fieldKey == "bill.totalAmount") {
                f.copy(verificationStatus = VerificationStatus.USER_CORRECTED, correctedValue = "450.00")
            } else {
                f.copy(verificationStatus = VerificationStatus.USER_CONFIRMED)
            }
        }
        val afterReview = validated.copy(fields = updatedFields)
        assertTrue(afterReview.canSaveAsVerified)
        assertEquals("450.00", afterReview.fields.first { it.fieldKey == "bill.totalAmount" }.effectiveValue)
    }
}
