package com.nexa.demo.docai

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs

/**
 * Stage 7: Deterministic field-level extraction validation, OCR provenance binding,
 * conflict detection, and mandatory three-state confidence classification.
 *
 * Safety invariants:
 * - Never lets an LLM invent confidence percentages.
 * - Never uses medical plausibility to upgrade a handwritten or low-confidence reading.
 * - Never auto-corrects medicine names, strengths, instructions, lab values, or units.
 * - An extraction with [FieldConfidenceState.RECOGNIZED] remains [VerificationStatus.UNVERIFIED]
 *   until explicitly confirmed by the user.
 */
object ExtractionValidator {

    /** Mandatory three confidence states from Part 7. */
    @Serializable
    enum class FieldConfidenceState {
        RECOGNIZED,
        NEEDS_CONFIRMATION,
        UNREADABLE
    }

    @Serializable
    enum class ValidationStatus {
        VALID,
        SUSPICIOUS_FORMAT,
        SIGN_OR_DECIMAL_MISMATCH,
        UNGROUNDED_IN_OCR,
        MISSING_UNIT,
        OD_OS_OR_SECTION_CONFLICT,
        DUPLICATE_OR_CONFLICT,
        ARITHMETIC_MISMATCH,
        HANDWRITTEN_REQUIRES_REVIEW,
        UNREADABLE_INPUT
    }

    @Serializable
    enum class VerificationStatus {
        UNVERIFIED,
        USER_CONFIRMED,
        USER_CORRECTED,
        USER_REJECTED
    }

    @Serializable
    data class SourceBoxRef(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float
    )

    @Serializable
    data class ExtractedField(
        val fieldKey: String,
        val section: String,
        val label: String,
        val extractedValue: String,
        val originalOcrText: String,
        val documentId: String,
        val pageNumber: Int,
        val sourceBbox: SourceBoxRef? = null,
        val modelConfidence: Float? = null,
        val alternativeReadings: List<String> = emptyList(),
        val confidenceState: FieldConfidenceState,
        val validationStatus: ValidationStatus,
        val validationReason: String? = null,
        val verificationStatus: VerificationStatus = VerificationStatus.UNVERIFIED,
        val correctedValue: String? = null
    ) {
        val effectiveValue: String
            get() = correctedValue?.takeIf { verificationStatus == VerificationStatus.USER_CORRECTED }
                ?: extractedValue

        val isVerifiedByUser: Boolean
            get() = verificationStatus == VerificationStatus.USER_CONFIRMED ||
                verificationStatus == VerificationStatus.USER_CORRECTED
    }

    @Serializable
    data class ValidatedDocument(
        val documentId: String,
        val documentTypeId: String,
        val fields: List<ExtractedField>,
        val structuralWarnings: List<String> = emptyList(),
        val recognizedCount: Int,
        val needsConfirmationCount: Int,
        val unreadableCount: Int
    ) {
        val unconfirmedCount: Int
            get() = fields.count {
                it.extractedValue.isNotBlank() &&
                    it.verificationStatus == VerificationStatus.UNVERIFIED
            }

        val canSaveAsVerified: Boolean
            get() = fields.any { it.isVerifiedByUser } &&
                fields.none {
                    it.confidenceState != FieldConfidenceState.RECOGNIZED &&
                        it.verificationStatus == VerificationStatus.UNVERIFIED
                }
    }

    private val unreadableMarkers = listOf("[unreadable]", "unreadable", "???", "---", "n/a")

    /**
     * Validates a parsed [DocumentSchemas.StructuredDocumentPayload] against the raw
     * [OcrLayoutEngine.OcrDocumentLayout] and [HandwritingAssessor.HandwritingAssessment].
     */
    fun validate(
        documentId: String,
        docType: DocumentClassifier.MedicalDocumentType,
        payload: DocumentSchemas.StructuredDocumentPayload,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        handwriting: HandwritingAssessor.HandwritingAssessment,
        existingVaultText: String = ""
    ): ValidatedDocument {
        val fields = mutableListOf<ExtractedField>()
        val warnings = mutableListOf<String>()
        val isHandwrittenDoc = docType == DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION ||
            handwriting.likelihood == HandwritingAssessor.ScriptLikelihood.LIKELY_HANDWRITTEN

        when (docType) {
            DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION,
            DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION -> {
                val rx = payload.medicationRx
                if (rx == null) {
                    warnings.add("No structured medication prescription payload parsed.")
                } else {
                    addSimpleField(fields, "rx.patientName", "Header", "Patient Name", rx.patientName, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "rx.doctorName", "Header", "Doctor Name", rx.doctorName, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "rx.facility", "Header", "Hospital / Clinic", rx.facility, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "rx.prescriptionDate", "Header", "Prescription Date", rx.prescriptionDate, documentId, layout, isHandwrittenDoc)

                    val seenMeds = mutableSetOf<String>()
                    rx.medications.forEachIndexed { idx, med ->
                        val section = "Medication ${idx + 1}"
                        val normKey = "${med.medicineName.trim().lowercase(Locale.US)}|${med.strength.trim().lowercase(Locale.US)}"
                        val isDuplicate = med.medicineName.isNotBlank() && !seenMeds.add(normKey)

                        addMedicationField(
                            fields, "rx.med[$idx].name", section, "Medicine Name",
                            med.medicineName, documentId, layout, isHandwrittenDoc || rx.isHandwritten,
                            extraWarning = if (isDuplicate) "Duplicate medication entry detected" else null
                        )
                        if (med.brandName.isNotBlank()) {
                            addMedicationField(fields, "rx.med[$idx].brand", section, "Brand Name", med.brandName, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        }
                        addMedicationField(fields, "rx.med[$idx].strength", section, "Strength", med.strength, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        addMedicationField(fields, "rx.med[$idx].dosage", section, "Dosage", med.dosage, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        if (med.route.isNotBlank()) {
                            addMedicationField(fields, "rx.med[$idx].route", section, "Route", med.route, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        }
                        addMedicationField(fields, "rx.med[$idx].frequency", section, "Frequency", med.frequency, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        if (med.duration.isNotBlank()) {
                            addMedicationField(fields, "rx.med[$idx].duration", section, "Duration", med.duration, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        }
                        if (med.instructions.isNotBlank()) {
                            addMedicationField(fields, "rx.med[$idx].instructions", section, "Instructions", med.instructions, documentId, layout, isHandwrittenDoc || rx.isHandwritten)
                        }
                        if (med.refills.isNotBlank()) {
                            addSimpleField(fields, "rx.med[$idx].refills", section, "Refills", med.refills, documentId, layout, isHandwrittenDoc, required = false)
                        }

                        if (isDuplicate) {
                            warnings.add("Duplicate medication detected: ${med.medicineName} ${med.strength}".trim())
                        }
                    }
                    if (rx.medications.isEmpty()) {
                        warnings.add("No medications extracted from prescription.")
                    }
                }
            }

            DocumentClassifier.MedicalDocumentType.EYE_PRESCRIPTION -> {
                val eye = payload.eyeRx
                if (eye == null) {
                    warnings.add("No structured eye prescription payload parsed.")
                } else {
                    addSimpleField(fields, "eye.patient", "Header", "Patient", eye.patientDetails, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "eye.examDate", "Header", "Examination Date", eye.examinationDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "eye.doctor", "Header", "Doctor", eye.doctorName, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "eye.facility", "Header", "Facility", eye.facility, documentId, layout, isHandwrittenDoc, required = false)

                    val prevAndNewIdentical = hasAnyEyeValues(eye.newPrescription) &&
                        eye.previousPrescription == eye.newPrescription &&
                        layout.combinedText.contains(Regex("""\b(prev|previous|old)\b""", RegexOption.IGNORE_CASE))
                    if (prevAndNewIdentical) {
                        warnings.add("Previous and New prescriptions look identical despite 'previous' section in OCR; verify separation.")
                    }

                    validateEyeSection(fields, "Previous Rx", "eye.prev", eye.previousPrescription, documentId, layout, isHandwrittenDoc, forceConfirm = prevAndNewIdentical)
                    validateEyeSection(fields, "New Rx", "eye.new", eye.newPrescription, documentId, layout, isHandwrittenDoc, forceConfirm = prevAndNewIdentical)

                    if (eye.examinationFindings.isNotBlank()) {
                        addSimpleField(fields, "eye.findings", "Findings", "Examination Findings", eye.examinationFindings, documentId, layout, isHandwrittenDoc, required = false)
                    }
                    if (eye.otherObservations.isNotBlank()) {
                        addSimpleField(fields, "eye.observations", "Findings", "Other Observations", eye.otherObservations, documentId, layout, isHandwrittenDoc, required = false)
                    }
                }
            }

            DocumentClassifier.MedicalDocumentType.LABORATORY_REPORT -> {
                val lab = payload.labReport
                if (lab == null) {
                    warnings.add("No structured laboratory report payload parsed.")
                } else {
                    addSimpleField(fields, "lab.patientName", "Header", "Patient Name", lab.patientName, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "lab.sampleDate", "Header", "Sample Date", lab.sampleDate, documentId, layout, isHandwrittenDoc)
                    addDateField(fields, "lab.reportDate", "Header", "Report Date", lab.reportDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "lab.labInfo", "Header", "Laboratory", lab.laboratoryInfo, documentId, layout, isHandwrittenDoc, required = false)

                    val seenTests = mutableSetOf<String>()
                    lab.tests.forEachIndexed { idx, test ->
                        val section = test.testName.ifBlank { "Lab Test ${idx + 1}" }
                        val normTest = test.testName.trim().lowercase(Locale.US)
                        val isDup = normTest.isNotBlank() && !seenTests.add(normTest)
                        if (isDup) {
                            warnings.add("Duplicate lab test extracted: ${test.testName}")
                        }

                        addSimpleField(fields, "lab.test[$idx].name", section, "Test Name", test.testName, documentId, layout, isHandwrittenDoc, required = true)
                        addLabResultField(fields, "lab.test[$idx].result", section, "Result", test.result, test.unit, documentId, layout, isHandwrittenDoc, isDup)
                        addLabUnitField(fields, "lab.test[$idx].unit", section, "Unit", test.unit, test.result, documentId, layout, isHandwrittenDoc)
                        if (test.referenceRange.isNotBlank()) {
                            addSimpleField(fields, "lab.test[$idx].refRange", section, "Reference Range", test.referenceRange, documentId, layout, isHandwrittenDoc, required = false)
                        }
                        if (test.abnormalFlag.isNotBlank()) {
                            addSimpleField(fields, "lab.test[$idx].flag", section, "Abnormal Flag", test.abnormalFlag, documentId, layout, isHandwrittenDoc, required = false)
                        }
                    }
                }
            }

            DocumentClassifier.MedicalDocumentType.DISCHARGE_SUMMARY -> {
                val ds = payload.dischargeSummary
                if (ds == null) {
                    warnings.add("No structured discharge summary payload parsed.")
                } else {
                    addSimpleField(fields, "ds.patient", "Header", "Patient Name", ds.patientName, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "ds.facility", "Header", "Facility", ds.facility, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "ds.admissionDate", "Header", "Admission Date", ds.admissionDate, documentId, layout, isHandwrittenDoc)
                    addDateField(fields, "ds.dischargeDate", "Header", "Discharge Date", ds.dischargeDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "ds.diagnosis", "Clinical", "Documented Diagnosis", ds.documentedDiagnosis, documentId, layout, isHandwrittenDoc, required = true)
                    if (ds.procedures.isNotEmpty()) {
                        addSimpleField(fields, "ds.procedures", "Clinical", "Procedures", ds.procedures.joinToString("; "), documentId, layout, isHandwrittenDoc, required = false)
                    }
                    if (ds.hospitalCourse.isNotBlank()) {
                        addSimpleField(fields, "ds.course", "Clinical", "Hospital Course", ds.hospitalCourse, documentId, layout, isHandwrittenDoc, required = false)
                    }
                    if (ds.followUpInstructions.isNotBlank()) {
                        addSimpleField(fields, "ds.followup", "Clinical", "Follow-Up Instructions", ds.followUpInstructions, documentId, layout, isHandwrittenDoc, required = false)
                    }
                    ds.medicines.forEachIndexed { idx, med ->
                        addMedicationField(fields, "ds.med[$idx].name", "Discharge Med ${idx + 1}", "Medicine Name", med.medicineName, documentId, layout, isHandwrittenDoc)
                        if (med.dosage.isNotBlank()) {
                            addMedicationField(fields, "ds.med[$idx].dosage", "Discharge Med ${idx + 1}", "Dosage", med.dosage, documentId, layout, isHandwrittenDoc)
                        }
                    }
                }
            }

            DocumentClassifier.MedicalDocumentType.MEDICAL_BILL_INVOICE -> {
                val bill = payload.medicalBill
                if (bill == null) {
                    warnings.add("No structured medical bill payload parsed.")
                } else {
                    addSimpleField(fields, "bill.provider", "Header", "Provider", bill.provider, documentId, layout, isHandwrittenDoc, required = true)
                    addDateField(fields, "bill.date", "Header", "Bill Date", bill.billDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "bill.invoiceNo", "Header", "Invoice Number", bill.invoiceNumber, documentId, layout, isHandwrittenDoc, required = false)

                    var sumLineTotals = 0.0
                    var allLineTotalsNumeric = bill.items.isNotEmpty()
                    bill.items.forEachIndexed { idx, item ->
                        val sec = "Item ${idx + 1}"
                        addSimpleField(fields, "bill.item[$idx].desc", sec, "Description", item.description, documentId, layout, isHandwrittenDoc, required = true)
                        if (item.quantity.isNotBlank()) {
                            addSimpleField(fields, "bill.item[$idx].qty", sec, "Quantity", item.quantity, documentId, layout, isHandwrittenDoc, required = false)
                        }
                        if (item.unitPrice.isNotBlank()) {
                            addNumericAmountField(fields, "bill.item[$idx].unitPrice", sec, "Unit Price", item.unitPrice, documentId, layout, isHandwrittenDoc)
                        }
                        if (item.lineTotal.isNotBlank()) {
                            addNumericAmountField(fields, "bill.item[$idx].total", sec, "Line Total", item.lineTotal, documentId, layout, isHandwrittenDoc)
                            val parsedLine = parseCurrencyNumber(item.lineTotal)
                            if (parsedLine != null) sumLineTotals += parsedLine else allLineTotalsNumeric = false
                        } else {
                            allLineTotalsNumeric = false
                        }
                    }

                    if (bill.taxes.isNotBlank()) {
                        addNumericAmountField(fields, "bill.taxes", "Totals", "Taxes", bill.taxes, documentId, layout, isHandwrittenDoc)
                    }
                    val taxVal = parseCurrencyNumber(bill.taxes) ?: 0.0
                    val totalVal = parseCurrencyNumber(bill.totalAmount)
                    val arithmeticMismatch = allLineTotalsNumeric && totalVal != null &&
                        abs((sumLineTotals + taxVal) - totalVal) > 1.0 &&
                        abs(sumLineTotals - totalVal) > 1.0

                    if (arithmeticMismatch) {
                        warnings.add("Invoice line items + tax (${"%.2f".format(sumLineTotals + taxVal)}) do not match stated total (${bill.totalAmount}).")
                    }
                    addNumericAmountField(
                        fields, "bill.totalAmount", "Totals", "Total Amount",
                        bill.totalAmount, documentId, layout, isHandwrittenDoc,
                        forceArithmeticMismatch = arithmeticMismatch
                    )
                    if (bill.paymentStatus.isNotBlank()) {
                        addSimpleField(fields, "bill.paymentStatus", "Totals", "Payment Status", bill.paymentStatus, documentId, layout, isHandwrittenDoc, required = false)
                    }
                }
            }

            DocumentClassifier.MedicalDocumentType.MEDICAL_CERTIFICATE -> {
                val cert = payload.medicalCertificate
                if (cert != null) {
                    addSimpleField(fields, "cert.patient", "Certificate", "Patient Name", cert.patientName, documentId, layout, isHandwrittenDoc, required = true)
                    addSimpleField(fields, "cert.doctor", "Certificate", "Doctor Name", cert.doctorName, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "cert.issueDate", "Certificate", "Issue Date", cert.issueDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "cert.status", "Certificate", "Fitness Status", cert.fitnessStatus, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "cert.rest", "Certificate", "Rest Period", cert.restPeriod, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "cert.remarks", "Certificate", "Remarks", cert.remarks, documentId, layout, isHandwrittenDoc, required = false)
                }
            }

            DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD -> {
                val rec = payload.genericRecord
                if (rec != null) {
                    addSimpleField(fields, "other.title", "Record", "Document Title", rec.documentTitle, documentId, layout, isHandwrittenDoc, required = false)
                    addDateField(fields, "other.date", "Record", "Document Date", rec.documentDate, documentId, layout, isHandwrittenDoc)
                    addSimpleField(fields, "other.patient", "Record", "Patient Name", rec.patientName, documentId, layout, isHandwrittenDoc, required = false)
                    addSimpleField(fields, "other.provider", "Record", "Provider / Doctor", rec.providerOrDoctor, documentId, layout, isHandwrittenDoc, required = false)
                    if (rec.keyFindings.isNotEmpty()) {
                        addSimpleField(fields, "other.findings", "Record", "Key Findings", rec.keyFindings.joinToString("; "), documentId, layout, isHandwrittenDoc, required = false)
                    }
                }
            }
        }

        // Check potential conflict against existing vault text (never resolve silently)
        if (existingVaultText.isNotBlank()) {
            detectVaultConflicts(fields, existingVaultText, warnings)
        }

        return ValidatedDocument(
            documentId = documentId,
            documentTypeId = docType.id,
            fields = fields,
            structuralWarnings = warnings,
            recognizedCount = fields.count { it.confidenceState == FieldConfidenceState.RECOGNIZED },
            needsConfirmationCount = fields.count { it.confidenceState == FieldConfidenceState.NEEDS_CONFIRMATION },
            unreadableCount = fields.count { it.confidenceState == FieldConfidenceState.UNREADABLE }
        )
    }

    private fun validateEyeSection(
        fields: MutableList<ExtractedField>,
        sectionPrefix: String,
        keyPrefix: String,
        sectionData: DocumentSchemas.EyePrescriptionSection,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        forceConfirm: Boolean
    ) {
        if (!hasAnyEyeSideValues(sectionData.od) && !hasAnyEyeSideValues(sectionData.os)) return

        val odOsIdentical = hasAnyEyeSideValues(sectionData.od) &&
            sectionData.od == sectionData.os &&
            Regex("""\bOD\b.*\bOS\b""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(layout.combinedText)

        validateEyeSide(fields, "$sectionPrefix · OD (Right)", "$keyPrefix.od", sectionData.od, documentId, layout, isHandwritten, forceConfirm || odOsIdentical)
        validateEyeSide(fields, "$sectionPrefix · OS (Left)", "$keyPrefix.os", sectionData.os, documentId, layout, isHandwritten, forceConfirm || odOsIdentical)
    }

    private fun validateEyeSide(
        fields: MutableList<ExtractedField>,
        section: String,
        keyPrefix: String,
        eye: DocumentSchemas.EyeMeasure,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        sideConflict: Boolean
    ) {
        if (eye.sph.isNotBlank()) addEyeDiopterField(fields, "$keyPrefix.sph", section, "SPH", eye.sph, documentId, layout, isHandwritten, sideConflict)
        if (eye.cyl.isNotBlank()) addEyeDiopterField(fields, "$keyPrefix.cyl", section, "CYL", eye.cyl, documentId, layout, isHandwritten, sideConflict)
        if (eye.axis.isNotBlank()) addEyeAxisField(fields, "$keyPrefix.axis", section, "AXIS", eye.axis, documentId, layout, isHandwritten, sideConflict)
        if (eye.add.isNotBlank()) addEyeDiopterField(fields, "$keyPrefix.add", section, "ADD", eye.add, documentId, layout, isHandwritten, sideConflict)
        if (eye.dv.isNotBlank()) addSimpleField(fields, "$keyPrefix.dv", section, "DV", eye.dv, documentId, layout, isHandwritten, required = false)
        if (eye.nv.isNotBlank()) addSimpleField(fields, "$keyPrefix.nv", section, "NV", eye.nv, documentId, layout, isHandwritten, required = false)
        if (eye.visualAcuity.isNotBlank()) addSimpleField(fields, "$keyPrefix.va", section, "Visual Acuity", eye.visualAcuity, documentId, layout, isHandwritten, required = false)
    }

    private fun addMedicationField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        extraWarning: String? = null
    ) {
        val trimmed = value.trim()
        val match = findBestOcrMatch(trimmed, layout)
        if (isUnreadableValue(trimmed)) {
            out.add(
                ExtractedField(
                    fieldKey = key, section = section, label = label, extractedValue = trimmed,
                    originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                    sourceBbox = match.box, modelConfidence = match.confidence,
                    confidenceState = FieldConfidenceState.UNREADABLE,
                    validationStatus = ValidationStatus.UNREADABLE_INPUT,
                    validationReason = "$label is missing or marked unreadable"
                )
            )
            return
        }

        val signIssue = detectSignOrDecimalMismatch(trimmed, match.ocrText)
        val (state, status, reason) = when {
            isHandwritten -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Handwritten or low-clarity prescription — verify $label visually"
            )
            extraWarning != null -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.DUPLICATE_OR_CONFLICT,
                extraWarning
            )
            signIssue != null -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.SIGN_OR_DECIMAL_MISMATCH,
                signIssue
            )
            !match.isGrounded -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.UNGROUNDED_IN_OCR,
                "Value not matched verbatim in OCR text — confirm against scan"
            )
            match.isLowConfidence -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Low OCR region confidence — verify spelling and strength"
            )
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }

        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addEyeDiopterField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        sideConflict: Boolean
    ) {
        val trimmed = value.trim()
        val match = findBestOcrMatch(trimmed, layout)
        if (isUnreadableValue(trimmed)) {
            out.add(
                ExtractedField(
                    fieldKey = key, section = section, label = label, extractedValue = trimmed,
                    originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                    sourceBbox = match.box, modelConfidence = match.confidence,
                    confidenceState = FieldConfidenceState.UNREADABLE,
                    validationStatus = ValidationStatus.UNREADABLE_INPUT,
                    validationReason = "$label unreadable"
                )
            )
            return
        }

        val isPlano = trimmed.equals("pl", true) || trimmed.equals("plano", true)
        val numeric = trimmed.replace("+", "").toDoubleOrNull()
        val validRange = isPlano || (numeric != null && numeric in -25.0..25.0)
        val signOrDecMismatch = detectSignOrDecimalMismatch(trimmed, match.ocrText)

        val (state, status, reason) = when {
            !validRange -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.SUSPICIOUS_FORMAT,
                "Unusual diopter format/range ($trimmed)"
            )
            sideConflict -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.OD_OS_OR_SECTION_CONFLICT,
                "Check OD/OS and Previous/New separation"
            )
            signOrDecMismatch != null -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                ValidationStatus.SIGN_OR_DECIMAL_MISMATCH,
                signOrDecMismatch
            )
            isHandwritten || match.isLowConfidence || !match.isGrounded -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                if (!match.isGrounded) ValidationStatus.UNGROUNDED_IN_OCR else ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Confirm exact +/- sign and decimal against eye Rx"
            )
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }

        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addEyeAxisField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        sideConflict: Boolean
    ) {
        val trimmed = value.trim().removeSuffix("°").trim()
        val match = findBestOcrMatch(trimmed, layout)
        val axisInt = trimmed.toIntOrNull()
        val validAxis = axisInt != null && axisInt in 0..180

        val (state, status, reason) = when {
            isUnreadableValue(trimmed) -> Triple(FieldConfidenceState.UNREADABLE, ValidationStatus.UNREADABLE_INPUT, "Axis unreadable")
            !validAxis -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.SUSPICIOUS_FORMAT, "Axis must be an integer 0–180 (got '$value')")
            sideConflict -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.OD_OS_OR_SECTION_CONFLICT, "Verify OD/OS axis assignment")
            isHandwritten || match.isLowConfidence || !match.isGrounded -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                if (!match.isGrounded) ValidationStatus.UNGROUNDED_IN_OCR else ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Confirm axis against scan"
            )
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }

        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = value.trim(),
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addLabResultField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        unit: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        isDuplicate: Boolean
    ) {
        val trimmed = value.trim()
        val match = findBestOcrMatch(trimmed, layout)
        if (isUnreadableValue(trimmed)) {
            out.add(
                ExtractedField(
                    fieldKey = key, section = section, label = label, extractedValue = trimmed,
                    originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                    sourceBbox = match.box, modelConfidence = match.confidence,
                    confidenceState = FieldConfidenceState.UNREADABLE,
                    validationStatus = ValidationStatus.UNREADABLE_INPUT,
                    validationReason = "Lab result unreadable"
                )
            )
            return
        }

        val signOrDec = detectSignOrDecimalMismatch(trimmed, match.ocrText)
        val numericVal = trimmed.replace(",", "").toDoubleOrNull()
        val (state, status, reason) = when {
            isDuplicate -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.DUPLICATE_OR_CONFLICT, "Duplicate test row extracted")
            signOrDec != null -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.SIGN_OR_DECIMAL_MISMATCH, signOrDec)
            numericVal != null && unit.isBlank() -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.MISSING_UNIT, "Numeric lab value is missing a unit — verify before comparing")
            isHandwritten || match.isLowConfidence || !match.isGrounded -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                if (!match.isGrounded) ValidationStatus.UNGROUNDED_IN_OCR else ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Confirm reported lab value against scan"
            )
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }

        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addLabUnitField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        unit: String,
        resultValue: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean
    ) {
        val trimmed = unit.trim()
        val resultIsNumeric = resultValue.trim().replace(",", "").toDoubleOrNull() != null
        if (trimmed.isBlank()) {
            if (resultIsNumeric) {
                out.add(
                    ExtractedField(
                        fieldKey = key, section = section, label = label, extractedValue = "",
                        originalOcrText = "", documentId = documentId, pageNumber = 1,
                        confidenceState = FieldConfidenceState.NEEDS_CONFIRMATION,
                        validationStatus = ValidationStatus.MISSING_UNIT,
                        validationReason = "Unit missing for numeric test value"
                    )
                )
            }
            return
        }
        addSimpleField(out, key, section, label, trimmed, documentId, layout, isHandwritten, required = false)
    }

    private fun addDateField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean
    ) {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return
        val match = findBestOcrMatch(trimmed, layout)
        val validDate = isPlausibleDateString(trimmed)
        val (state, status, reason) = when {
            isUnreadableValue(trimmed) -> Triple(FieldConfidenceState.UNREADABLE, ValidationStatus.UNREADABLE_INPUT, "$label unreadable")
            !validDate -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.SUSPICIOUS_FORMAT, "Date format looks invalid ($trimmed)")
            isHandwritten || match.isLowConfidence -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW, "Verify date against document")
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }
        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addNumericAmountField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        forceArithmeticMismatch: Boolean = false
    ) {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return
        val match = findBestOcrMatch(trimmed, layout)
        val parsed = parseCurrencyNumber(trimmed)
        val signOrDec = detectSignOrDecimalMismatch(trimmed, match.ocrText)

        val (state, status, reason) = when {
            isUnreadableValue(trimmed) -> Triple(FieldConfidenceState.UNREADABLE, ValidationStatus.UNREADABLE_INPUT, "$label unreadable")
            parsed == null -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.SUSPICIOUS_FORMAT, "Non-numeric monetary value ($trimmed)")
            forceArithmeticMismatch -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.ARITHMETIC_MISMATCH, "Does not match sum of item totals + taxes")
            signOrDec != null -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.SIGN_OR_DECIMAL_MISMATCH, signOrDec)
            isHandwritten || match.isLowConfidence || !match.isGrounded -> Triple(
                FieldConfidenceState.NEEDS_CONFIRMATION,
                if (!match.isGrounded) ValidationStatus.UNGROUNDED_IN_OCR else ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW,
                "Confirm amount against bill"
            )
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }
        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private fun addSimpleField(
        out: MutableList<ExtractedField>,
        key: String,
        section: String,
        label: String,
        value: String,
        documentId: String,
        layout: OcrLayoutEngine.OcrDocumentLayout,
        isHandwritten: Boolean,
        required: Boolean
    ) {
        val trimmed = value.trim()
        if (trimmed.isBlank() && !required) return
        val match = findBestOcrMatch(trimmed, layout)

        if (isUnreadableValue(trimmed)) {
            out.add(
                ExtractedField(
                    fieldKey = key, section = section, label = label, extractedValue = trimmed,
                    originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                    sourceBbox = match.box, modelConfidence = match.confidence,
                    confidenceState = FieldConfidenceState.UNREADABLE,
                    validationStatus = ValidationStatus.UNREADABLE_INPUT,
                    validationReason = "$label is missing or unreadable"
                )
            )
            return
        }

        val (state, status, reason) = when {
            isHandwritten -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW, "Verify handwritten/uncertain field")
            match.isLowConfidence -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.HANDWRITTEN_REQUIRES_REVIEW, "Low OCR confidence — confirm reading")
            !match.isGrounded -> Triple(FieldConfidenceState.NEEDS_CONFIRMATION, ValidationStatus.UNGROUNDED_IN_OCR, "Verify against source scan")
            else -> Triple(FieldConfidenceState.RECOGNIZED, ValidationStatus.VALID, null)
        }

        out.add(
            ExtractedField(
                fieldKey = key, section = section, label = label, extractedValue = trimmed,
                originalOcrText = match.ocrText, documentId = documentId, pageNumber = match.pageNumber,
                sourceBbox = match.box, modelConfidence = match.confidence,
                alternativeReadings = match.alternatives, confidenceState = state,
                validationStatus = status, validationReason = reason
            )
        )
    }

    private data class OcrMatch(
        val ocrText: String,
        val pageNumber: Int,
        val box: SourceBoxRef?,
        val confidence: Float?,
        val isGrounded: Boolean,
        val isLowConfidence: Boolean,
        val alternatives: List<String>
    )

    private fun findBestOcrMatch(
        value: String,
        layout: OcrLayoutEngine.OcrDocumentLayout
    ): OcrMatch {
        if (value.isBlank() || layout.pages.isEmpty()) {
            return OcrMatch("", 1, null, null, isGrounded = false, isLowConfidence = false, emptyList())
        }

        val normTarget = value.lowercase(Locale.US).replace(Regex("\\s+"), " ").trim()
        val numericTokens = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(normTarget).map { it.value }.toList()

        // 1. Track best matching line AND best matching region independently so exact region bbox wins
        var bestRegion: OcrLayoutEngine.OcrRegion? = null
        var bestRegionScore = 0
        var bestLine: OcrLayoutEngine.OcrLine? = null
        var bestLineScore = 0

        for (page in layout.pages) {
            for (line in page.lines) {
                val lineNorm = line.formattedText.lowercase(Locale.US)
                val lineScore = if (lineNorm.contains(normTarget)) 100 else 0
                if (lineScore > bestLineScore) {
                    bestLineScore = lineScore
                    bestLine = line
                }
                for (region in line.regions) {
                    val rNorm = region.text.lowercase(Locale.US)
                    val score = when {
                        rNorm == normTarget -> 120
                        rNorm.contains(normTarget) || (normTarget.contains(rNorm) && rNorm.length >= 3) -> 90
                        numericTokens.isNotEmpty() && numericTokens.all { tok -> rNorm.contains(tok) } -> 80
                        else -> 0
                    }
                    if (score > bestRegionScore) {
                        bestRegionScore = score
                        bestRegion = region
                        if (bestLine == null) bestLine = line
                    }
                }
            }
        }
        val bestScore = maxOf(bestRegionScore, bestLineScore)

        // Fallback: check multi-token match across normalized combined OCR text (e.g. dates or multi-word names)
        val combinedNorm = layout.combinedText.lowercase(Locale.US).replace("|", " ").replace(Regex("\\s+"), " ")
        val words = normTarget.split(" ").filter { it.length >= 2 }
        val tokenGrounded = words.isNotEmpty() && words.count { combinedNorm.contains(it) } >= ((words.size + 1) / 2)

        val matchedText = bestRegion?.text ?: bestLine?.formattedText ?: ""
        val pageNum = bestRegion?.pageNumber ?: bestLine?.pageNumber ?: 1
        val box = bestRegion?.box?.let { SourceBoxRef(it.x, it.y, it.width, it.height) }
            ?: bestLine?.regions?.firstOrNull { it.box != null }?.box?.let { SourceBoxRef(it.x, it.y, it.width, it.height) }

        val conf = if (layout.hasConfidenceScores) {
            bestRegion?.confidence ?: bestLine?.minConfidence
        } else {
            null
        }
        val lowConf = conf != null && conf < OcrLayoutEngine.LOW_CONFIDENCE_THRESHOLD

        // Collect nearby numeric/text alternatives if sign/decimal differs
        val alts = if (bestLine != null && bestLine.formattedText != value) {
            listOf(bestLine.formattedText)
        } else {
            emptyList()
        }

        return OcrMatch(
            ocrText = matchedText,
            pageNumber = pageNum,
            box = box,
            confidence = conf,
            isGrounded = bestScore > 0 || tokenGrounded,
            isLowConfidence = lowConf,
            alternatives = alts
        )
    }

    /**
     * Checks whether a negative sign or decimal point present in OCR was altered or dropped.
     */
    internal fun detectSignOrDecimalMismatch(extracted: String, ocrText: String): String? {
        if (ocrText.isBlank()) return null
        val extNums = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(extracted).map { it.value }.toList()
        val ocrNums = Regex("""[+-]?\d+(?:\.\d+)?""").findAll(ocrText).map { it.value }.toList()
        if (extNums.isEmpty() || ocrNums.isEmpty()) return null

        for (e in extNums) {
            val eAbs = e.removePrefix("+").removePrefix("-")
            for (o in ocrNums) {
                val oAbs = o.removePrefix("+").removePrefix("-")
                if (eAbs == oAbs && ((o.startsWith("-") && !e.startsWith("-")) || (o.startsWith("+") && e.startsWith("-")))) {
                    return "Sign mismatch: OCR had '$o' while extracted value has '$e'"
                }
                if (o.contains(".") && !e.contains(".") && o.replace(".", "") == e) {
                    return "Decimal point may have been dropped: OCR had '$o' vs '$e'"
                }
            }
        }
        return null
    }

    internal fun isPlausibleDateString(raw: String): Boolean {
        val iso = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").matchEntire(raw)
        if (iso != null) {
            val y = iso.groupValues[1].toIntOrNull() ?: return false
            val m = iso.groupValues[2].toIntOrNull() ?: return false
            val d = iso.groupValues[3].toIntOrNull() ?: return false
            return y in 1900..2100 && m in 1..12 && d in 1..31
        }
        val slash = Regex("""^(\d{1,2})[/\-](\d{1,2})[/\-](\d{2,4})$""").matchEntire(raw)
        if (slash != null) {
            val a = slash.groupValues[1].toIntOrNull() ?: return false
            val b = slash.groupValues[2].toIntOrNull() ?: return false
            return (a in 1..31 && b in 1..12) || (a in 1..12 && b in 1..31)
        }
        // Month-name dates like "Jan 05, 2026" or "February 16, 2026"
        return Regex("""\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+\d{1,2},?\s+\d{4}\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(raw) || Regex("""^\d{4}$""").matches(raw)
    }

    internal fun parseCurrencyNumber(raw: String): Double? {
        val cleaned = raw.replace(Regex("""[₹₱$,\sA-Za-z]"""), "").trim()
        return cleaned.toDoubleOrNull()
    }

    private fun detectVaultConflicts(
        fields: MutableList<ExtractedField>,
        existingVaultText: String,
        warnings: MutableList<String>
    ) {
        // Detect if an existing vault medication has the same drug name with a different strength
        val existingLower = existingVaultText.lowercase(Locale.US)
        val medNames = fields.filter { it.fieldKey.endsWith(".name") && it.extractedValue.isNotBlank() }
        for (medField in medNames) {
            val prefix = medField.fieldKey.removeSuffix(".name")
            val strengthField = fields.firstOrNull { it.fieldKey == "$prefix.strength" } ?: continue
            val medToken = medField.extractedValue.lowercase(Locale.US).split(" ").firstOrNull()?.takeIf { it.length >= 4 } ?: continue
            val strengthToken = strengthField.extractedValue.lowercase(Locale.US)
            if (strengthToken.isNotBlank() && existingLower.contains(medToken) && !existingLower.contains(strengthToken)) {
                warnings.add("Possible strength change for ${medField.extractedValue} (${strengthField.extractedValue}) compared with existing Health Vault.")
            }
        }
    }

    private fun isUnreadableValue(value: String): Boolean {
        if (value.isBlank()) return true
        val lower = value.lowercase(Locale.US).trim()
        return unreadableMarkers.any { lower == it || lower.contains("[unreadable]") }
    }

    private fun hasAnyEyeValues(section: DocumentSchemas.EyePrescriptionSection): Boolean =
        hasAnyEyeSideValues(section.od) || hasAnyEyeSideValues(section.os)

    private fun hasAnyEyeSideValues(side: DocumentSchemas.EyeMeasure): Boolean =
        side.sph.isNotBlank() || side.cyl.isNotBlank() || side.axis.isNotBlank() ||
            side.add.isNotBlank() || side.dv.isNotBlank() || side.nv.isNotBlank() ||
            side.visualAcuity.isNotBlank()
}
