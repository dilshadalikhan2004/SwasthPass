package com.nexa.demo.docai

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Stage 8: Pure-Kotlin verification state transitions and fallback structured mapping
 * for [com.nexa.demo.activity.DocumentReviewActivity].
 */
object DocumentReviewState {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeValidatedDocument(doc: ExtractionValidator.ValidatedDocument): String =
        jsonCodec.encodeToString(doc)

    fun decodeValidatedDocument(raw: String): ExtractionValidator.ValidatedDocument? = try {
        jsonCodec.decodeFromString<ExtractionValidator.ValidatedDocument>(raw)
    } catch (_: Exception) {
        null
    }

    fun acceptField(
        doc: ExtractionValidator.ValidatedDocument,
        fieldKey: String
    ): ExtractionValidator.ValidatedDocument {
        val updated = doc.fields.map { f ->
            if (f.fieldKey == fieldKey) {
                f.copy(
                    verificationStatus = ExtractionValidator.VerificationStatus.USER_CONFIRMED,
                    correctedValue = null
                )
            } else {
                f
            }
        }
        return doc.copy(fields = updated)
    }

    fun correctField(
        doc: ExtractionValidator.ValidatedDocument,
        fieldKey: String,
        newValue: String
    ): ExtractionValidator.ValidatedDocument {
        val trimmed = newValue.trim()
        val updated = doc.fields.map { f ->
            if (f.fieldKey == fieldKey) {
                if (trimmed == f.extractedValue) {
                    f.copy(
                        verificationStatus = ExtractionValidator.VerificationStatus.USER_CONFIRMED,
                        correctedValue = null
                    )
                } else {
                    f.copy(
                        verificationStatus = ExtractionValidator.VerificationStatus.USER_CORRECTED,
                        correctedValue = trimmed
                    )
                }
            } else {
                f
            }
        }
        return doc.copy(fields = updated)
    }

    fun rejectField(
        doc: ExtractionValidator.ValidatedDocument,
        fieldKey: String
    ): ExtractionValidator.ValidatedDocument {
        val updated = doc.fields.map { f ->
            if (f.fieldKey == fieldKey) {
                f.copy(
                    verificationStatus = ExtractionValidator.VerificationStatus.USER_REJECTED,
                    correctedValue = null
                )
            } else {
                f
            }
        }
        return doc.copy(fields = updated)
    }

    /**
     * One-tap convenience action: confirms all fields that already have
     * [ExtractionValidator.FieldConfidenceState.RECOGNIZED] and are still unverified,
     * so users only need to manually inspect uncertain or unreadable items.
     */
    fun acceptAllClearFields(
        doc: ExtractionValidator.ValidatedDocument
    ): ExtractionValidator.ValidatedDocument {
        val updated = doc.fields.map { f ->
            if (f.confidenceState == ExtractionValidator.FieldConfidenceState.RECOGNIZED &&
                f.verificationStatus == ExtractionValidator.VerificationStatus.UNVERIFIED
            ) {
                f.copy(verificationStatus = ExtractionValidator.VerificationStatus.USER_CONFIRMED)
            } else {
                f
            }
        }
        return doc.copy(fields = updated)
    }

    /**
     * Plain-English status badge text (avoids technical OCR jargon).
     */
    fun userFriendlyStatusLabel(field: ExtractionValidator.ExtractedField): String {
        return when (field.verificationStatus) {
            ExtractionValidator.VerificationStatus.USER_CONFIRMED -> "Confirmed"
            ExtractionValidator.VerificationStatus.USER_CORRECTED -> "Edited"
            ExtractionValidator.VerificationStatus.USER_REJECTED -> "Excluded"
            ExtractionValidator.VerificationStatus.UNVERIFIED -> when (field.confidenceState) {
                ExtractionValidator.FieldConfidenceState.RECOGNIZED -> "Looks clear"
                ExtractionValidator.FieldConfidenceState.NEEDS_CONFIRMATION -> "Please check"
                ExtractionValidator.FieldConfidenceState.UNREADABLE -> "Couldn't read"
            }
        }
    }

    fun remainingRequiredReviewCount(doc: ExtractionValidator.ValidatedDocument): Int {
        return doc.fields.count {
            it.confidenceState != ExtractionValidator.FieldConfidenceState.RECOGNIZED &&
                it.verificationStatus == ExtractionValidator.VerificationStatus.UNVERIFIED
        }
    }

    /**
     * Deterministic fallback payload builder used when no LLM is loaded or LLM JSON
     * parsing fails, ensuring the user still gets structured, editable items to verify.
     */
    fun buildDeterministicFallbackPayload(
        docType: DocumentClassifier.MedicalDocumentType,
        layout: OcrLayoutEngine.OcrDocumentLayout
    ): DocumentSchemas.StructuredDocumentPayload {
        val lines = layout.pages.flatMap { it.lines }.map { it.formattedText.trim() }.filter { it.isNotEmpty() }
        return when (docType) {
            DocumentClassifier.MedicalDocumentType.LABORATORY_REPORT -> {
                val tests = lines.mapNotNull { line ->
                    val cols = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
                    if (cols.size >= 2 && cols[1].any(Char::isDigit)) {
                        DocumentSchemas.LabTestItem(
                            testName = cols[0],
                            result = cols[1],
                            unit = cols.getOrElse(2) { "" },
                            referenceRange = cols.getOrElse(3) { "" },
                            abnormalFlag = cols.getOrElse(4) { "" }
                        )
                    } else null
                }
                DocumentSchemas.StructuredDocumentPayload(
                    documentTypeId = docType.id,
                    labReport = DocumentSchemas.LaboratoryReportData(tests = tests)
                )
            }

            DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION,
            DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION -> {
                val meds = lines.filter { line ->
                    Regex("""\b(tab|cap|syrup|mg|mcg|ml|od|bd|bid|tid|daily)\b""", RegexOption.IGNORE_CASE)
                        .containsMatchIn(line)
                }.map { line ->
                    DocumentSchemas.MedicationItem(
                        medicineName = line,
                        instructions = ""
                    )
                }
                DocumentSchemas.StructuredDocumentPayload(
                    documentTypeId = docType.id,
                    medicationRx = DocumentSchemas.MedicationPrescriptionData(
                        isHandwritten = docType == DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION,
                        medications = meds
                    )
                )
            }

            DocumentClassifier.MedicalDocumentType.MEDICAL_BILL_INVOICE -> {
                val items = lines.mapNotNull { line ->
                    val cols = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
                    if (cols.size >= 2 && cols.last().any(Char::isDigit)) {
                        DocumentSchemas.BillLineItem(
                            description = cols.first(),
                            lineTotal = cols.last()
                        )
                    } else null
                }
                DocumentSchemas.StructuredDocumentPayload(
                    documentTypeId = docType.id,
                    medicalBill = DocumentSchemas.MedicalBillData(
                        provider = lines.firstOrNull().orEmpty(),
                        items = items
                    )
                )
            }

            else -> {
                DocumentSchemas.StructuredDocumentPayload(
                    documentTypeId = docType.id,
                    genericRecord = DocumentSchemas.GenericMedicalRecordData(
                        documentTitle = docType.displayName,
                        keyFindings = lines.take(8),
                        rawSummary = layout.combinedText.take(600)
                    )
                )
            }
        }
    }

    fun formatTypeHint(docType: DocumentClassifier.MedicalDocumentType): String =
        docType.displayName.lowercase(Locale.US)
}
