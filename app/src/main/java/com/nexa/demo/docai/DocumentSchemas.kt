package com.nexa.demo.docai

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Stage 5: Document-type-specific structured extraction schemas, strict non-hallucination
 * LLM prompts, resilient JSON parsing, and Markdown summary rendering.
 */
object DocumentSchemas {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    data class MedicationItem(
        val medicineName: String = "",
        val brandName: String = "",
        val strength: String = "",
        val dosage: String = "",
        val route: String = "",
        val frequency: String = "",
        val duration: String = "",
        val instructions: String = "",
        val refills: String = ""
    )

    @Serializable
    data class MedicationPrescriptionData(
        val patientName: String = "",
        val doctorName: String = "",
        val facility: String = "",
        val prescriptionDate: String = "",
        val isHandwritten: Boolean = false,
        val medications: List<MedicationItem> = emptyList(),
        val notes: String = ""
    )

    @Serializable
    data class EyeMeasure(
        val sph: String = "",
        val cyl: String = "",
        val axis: String = "",
        val add: String = "",
        val dv: String = "",
        val nv: String = "",
        val visualAcuity: String = ""
    )

    @Serializable
    data class EyePrescriptionSection(
        val od: EyeMeasure = EyeMeasure(),
        val os: EyeMeasure = EyeMeasure()
    )

    @Serializable
    data class EyePrescriptionData(
        val patientDetails: String = "",
        val examinationDate: String = "",
        val doctorName: String = "",
        val facility: String = "",
        val previousPrescription: EyePrescriptionSection = EyePrescriptionSection(),
        val newPrescription: EyePrescriptionSection = EyePrescriptionSection(),
        val examinationFindings: String = "",
        val otherObservations: String = ""
    )

    @Serializable
    data class LabTestItem(
        val testName: String = "",
        val result: String = "",
        val unit: String = "",
        val referenceRange: String = "",
        val abnormalFlag: String = ""
    )

    @Serializable
    data class LaboratoryReportData(
        val patientName: String = "",
        val sampleDate: String = "",
        val reportDate: String = "",
        val laboratoryInfo: String = "",
        val tests: List<LabTestItem> = emptyList(),
        val comments: String = ""
    )

    @Serializable
    data class DischargeSummaryData(
        val patientName: String = "",
        val facility: String = "",
        val admissionDate: String = "",
        val dischargeDate: String = "",
        val documentedDiagnosis: String = "",
        val procedures: List<String> = emptyList(),
        val hospitalCourse: String = "",
        val medicines: List<MedicationItem> = emptyList(),
        val followUpInstructions: String = "",
        val clinicalObservations: String = ""
    )

    @Serializable
    data class BillLineItem(
        val description: String = "",
        val quantity: String = "",
        val unitPrice: String = "",
        val lineTotal: String = ""
    )

    @Serializable
    data class MedicalBillData(
        val provider: String = "",
        val billDate: String = "",
        val invoiceNumber: String = "",
        val items: List<BillLineItem> = emptyList(),
        val taxes: String = "",
        val totalAmount: String = "",
        val paymentStatus: String = ""
    )

    @Serializable
    data class MedicalCertificateData(
        val patientName: String = "",
        val doctorName: String = "",
        val facility: String = "",
        val issueDate: String = "",
        val diagnosisOrReason: String = "",
        val fitnessStatus: String = "",
        val restPeriod: String = "",
        val remarks: String = ""
    )

    @Serializable
    data class GenericMedicalRecordData(
        val documentTitle: String = "",
        val documentDate: String = "",
        val patientName: String = "",
        val providerOrDoctor: String = "",
        val keyFindings: List<String> = emptyList(),
        val rawSummary: String = ""
    )

    @Serializable
    data class StructuredDocumentPayload(
        val documentTypeId: String,
        val medicationRx: MedicationPrescriptionData? = null,
        val eyeRx: EyePrescriptionData? = null,
        val labReport: LaboratoryReportData? = null,
        val dischargeSummary: DischargeSummaryData? = null,
        val medicalBill: MedicalBillData? = null,
        val medicalCertificate: MedicalCertificateData? = null,
        val genericRecord: GenericMedicalRecordData? = null
    )

    /**
     * Builds a strict, document-specific extraction prompt asking for ONLY valid JSON
     * adhering to the matching schema and explicit safety rules.
     */
    fun buildExtractionPrompt(
        docType: DocumentClassifier.MedicalDocumentType,
        ocrText: String,
        todayIso: String
    ): String {
        val clippedOcr = if (ocrText.length > 3200) {
            ocrText.take(3200) + "\n[...truncated...]"
        } else {
            ocrText
        }

        val commonRules = """STRICT SAFETY RULES:
1. Extract ONLY what is explicitly present in the document text. Leave missing or illegible fields as "" (empty string) or [] (empty array).
2. NEVER guess or infer missing doses, durations, units, dates, prices, or confidence percentages.
3. Preserve exact signs (- or +), decimals (e.g. -1.25), units (e.g. mg/dL, mmol/L), and spellings.
4. If a handwritten or printed word is unclear, copy the exact literal characters or write "[UNREADABLE]" rather than guessing a plausible drug name.
5. Output ONLY a single valid JSON object (no markdown commentary outside JSON). Reference date: $todayIso."""

        val schemaInstruction = when (docType) {
            DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION,
            DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION -> {
                val hwFlag = docType == DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION
                """DOCUMENT TYPE: ${docType.displayName}
Return JSON matching this exact structure:
{
  "patientName": "",
  "doctorName": "",
  "facility": "",
  "prescriptionDate": "",
  "isHandwritten": $hwFlag,
  "medications": [
    {
      "medicineName": "",
      "brandName": "",
      "strength": "",
      "dosage": "",
      "route": "",
      "frequency": "",
      "duration": "",
      "instructions": "",
      "refills": ""
    }
  ],
  "notes": ""
}
Do NOT infer missing doses or duration."""
            }

            DocumentClassifier.MedicalDocumentType.EYE_PRESCRIPTION -> """DOCUMENT TYPE: Eye / Vision Prescription
Return JSON matching this exact structure:
{
  "patientDetails": "",
  "examinationDate": "",
  "doctorName": "",
  "facility": "",
  "previousPrescription": {
    "od": { "sph": "", "cyl": "", "axis": "", "add": "", "dv": "", "nv": "", "visualAcuity": "" },
    "os": { "sph": "", "cyl": "", "axis": "", "add": "", "dv": "", "nv": "", "visualAcuity": "" }
  },
  "newPrescription": {
    "od": { "sph": "", "cyl": "", "axis": "", "add": "", "dv": "", "nv": "", "visualAcuity": "" },
    "os": { "sph": "", "cyl": "", "axis": "", "add": "", "dv": "", "nv": "", "visualAcuity": "" }
  },
  "examinationFindings": "",
  "otherObservations": ""
}
CRITICAL: Preserve +/- signs and decimals exactly. Keep OD (right eye) and OS (left eye) strictly separate. Never mix previous and new prescriptions."""

            DocumentClassifier.MedicalDocumentType.LABORATORY_REPORT -> """DOCUMENT TYPE: Laboratory Report
Return JSON matching this exact structure:
{
  "patientName": "",
  "sampleDate": "",
  "reportDate": "",
  "laboratoryInfo": "",
  "tests": [
    {
      "testName": "",
      "result": "",
      "unit": "",
      "referenceRange": "",
      "abnormalFlag": ""
    }
  ],
  "comments": ""
}
CRITICAL: Never alter, convert, or round reported test values or units."""

            DocumentClassifier.MedicalDocumentType.DISCHARGE_SUMMARY -> """DOCUMENT TYPE: Discharge Summary
Return JSON matching this exact structure:
{
  "patientName": "",
  "facility": "",
  "admissionDate": "",
  "dischargeDate": "",
  "documentedDiagnosis": "",
  "procedures": [],
  "hospitalCourse": "",
  "medicines": [
    {
      "medicineName": "",
      "brandName": "",
      "strength": "",
      "dosage": "",
      "route": "",
      "frequency": "",
      "duration": "",
      "instructions": "",
      "refills": ""
    }
  ],
  "followUpInstructions": "",
  "clinicalObservations": ""
}
CRITICAL: Record only documented diagnoses; do not add speculative interpretations."""

            DocumentClassifier.MedicalDocumentType.MEDICAL_BILL_INVOICE -> """DOCUMENT TYPE: Medical Bill / Invoice
Return JSON matching this exact structure:
{
  "provider": "",
  "billDate": "",
  "invoiceNumber": "",
  "items": [
    {
      "description": "",
      "quantity": "",
      "unitPrice": "",
      "lineTotal": ""
    }
  ],
  "taxes": "",
  "totalAmount": "",
  "paymentStatus": ""
}
CRITICAL: Do not invent missing prices, quantities, taxes, or payment status."""

            DocumentClassifier.MedicalDocumentType.MEDICAL_CERTIFICATE -> """DOCUMENT TYPE: Medical Certificate
Return JSON matching this exact structure:
{
  "patientName": "",
  "doctorName": "",
  "facility": "",
  "issueDate": "",
  "diagnosisOrReason": "",
  "fitnessStatus": "",
  "restPeriod": "",
  "remarks": ""
}"""

            DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD -> """DOCUMENT TYPE: Other Medical Record
Return JSON matching this exact structure:
{
  "documentTitle": "",
  "documentDate": "",
  "patientName": "",
  "providerOrDoctor": "",
  "keyFindings": [],
  "rawSummary": ""
}"""
        }

        return """$commonRules

$schemaInstruction

--- DOCUMENT OCR TEXT ---
$clippedOcr
--- END DOCUMENT OCR TEXT ---"""
    }

    /**
     * Extracts and parses the first valid JSON object from LLM output into a typed
     * [StructuredDocumentPayload] for [docType]. Returns null if JSON is malformed.
     */
    fun parseStructuredExtractionJson(
        docType: DocumentClassifier.MedicalDocumentType,
        rawLlmOutput: String
    ): StructuredDocumentPayload? {
        val jsonText = extractJsonObject(rawLlmOutput) ?: return null
        return try {
            when (docType) {
                DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION,
                DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION -> {
                    val parsed = jsonCodec.decodeFromString<MedicationPrescriptionData>(jsonText)
                    val normalized = if (docType == DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION && !parsed.isHandwritten) {
                        parsed.copy(isHandwritten = true)
                    } else {
                        parsed
                    }
                    StructuredDocumentPayload(docType.id, medicationRx = normalized)
                }
                DocumentClassifier.MedicalDocumentType.EYE_PRESCRIPTION -> {
                    val parsed = jsonCodec.decodeFromString<EyePrescriptionData>(jsonText)
                    StructuredDocumentPayload(docType.id, eyeRx = parsed)
                }
                DocumentClassifier.MedicalDocumentType.LABORATORY_REPORT -> {
                    val parsed = jsonCodec.decodeFromString<LaboratoryReportData>(jsonText)
                    StructuredDocumentPayload(docType.id, labReport = parsed)
                }
                DocumentClassifier.MedicalDocumentType.DISCHARGE_SUMMARY -> {
                    val parsed = jsonCodec.decodeFromString<DischargeSummaryData>(jsonText)
                    StructuredDocumentPayload(docType.id, dischargeSummary = parsed)
                }
                DocumentClassifier.MedicalDocumentType.MEDICAL_BILL_INVOICE -> {
                    val parsed = jsonCodec.decodeFromString<MedicalBillData>(jsonText)
                    StructuredDocumentPayload(docType.id, medicalBill = parsed)
                }
                DocumentClassifier.MedicalDocumentType.MEDICAL_CERTIFICATE -> {
                    val parsed = jsonCodec.decodeFromString<MedicalCertificateData>(jsonText)
                    StructuredDocumentPayload(docType.id, medicalCertificate = parsed)
                }
                DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD -> {
                    val parsed = jsonCodec.decodeFromString<GenericMedicalRecordData>(jsonText)
                    StructuredDocumentPayload(docType.id, genericRecord = parsed)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun serializePayload(payload: StructuredDocumentPayload): String = jsonCodec.encodeToString(payload)

    /**
     * Extracts the balanced top-level `{ ... }` JSON object from raw LLM output,
     * tolerating markdown code fences or explanatory lead-in text.
     */
    internal fun extractJsonObject(raw: String): String? {
        val stripped = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = stripped.indexOf('{')
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until stripped.length) {
            val ch = stripped[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return stripped.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }
}
