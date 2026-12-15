package com.nexa.demo.docai

import java.util.Locale

/**
 * Stage 5: Medical document type classification across 8 supported clinical document categories.
 *
 * Determines which structured extraction schema and validation rules apply.
 * Surfaces explicit uncertainty when signals are weak or conflicting so the pipeline
 * never forces a document into the wrong schema.
 */
object DocumentClassifier {

    enum class MedicalDocumentType(
        val id: String,
        val displayName: String,
        val defaultVaultFolder: String
    ) {
        GENERAL_PRESCRIPTION(
            id = "general_prescription",
            displayName = "General Medical Prescription",
            defaultVaultFolder = "03_Protocols/Active_Medications.md"
        ),
        HANDWRITTEN_PRESCRIPTION(
            id = "handwritten_prescription",
            displayName = "Handwritten Prescription",
            defaultVaultFolder = "03_Protocols/Active_Medications.md"
        ),
        EYE_PRESCRIPTION(
            id = "eye_prescription",
            displayName = "Eye / Vision Prescription",
            defaultVaultFolder = "01_Body_Systems/01_Head_Eyes_ENT.md"
        ),
        LABORATORY_REPORT(
            id = "laboratory_report",
            displayName = "Laboratory Report",
            defaultVaultFolder = "01_Body_Systems/00_Lab_Baselines.md"
        ),
        DISCHARGE_SUMMARY(
            id = "discharge_summary",
            displayName = "Discharge Summary",
            defaultVaultFolder = "02_Timeline/Medical_Timeline.md"
        ),
        MEDICAL_BILL_INVOICE(
            id = "medical_bill_invoice",
            displayName = "Medical Bill / Invoice",
            defaultVaultFolder = "03_Protocols/Insurance_Reimbursement.md"
        ),
        MEDICAL_CERTIFICATE(
            id = "medical_certificate",
            displayName = "Medical Certificate",
            defaultVaultFolder = "02_Timeline/Medical_Timeline.md"
        ),
        OTHER_MEDICAL_RECORD(
            id = "other_medical_record",
            displayName = "Other Medical Record",
            defaultVaultFolder = "00_Inbox"
        )
    }

    enum class ConfidenceBand {
        HIGH,
        MEDIUM,
        UNCERTAIN
    }

    data class ClassificationResult(
        val documentType: MedicalDocumentType,
        val confidenceBand: ConfidenceBand,
        val isUncertain: Boolean,
        val needsUserSelection: Boolean,
        val matchedSignals: List<String>,
        val runnerUpType: MedicalDocumentType?,
        val scores: Map<MedicalDocumentType, Int>
    )

    private data class Rule(val pattern: Regex, val weight: Int, val label: String)

    private val eyeRules = listOf(
        Rule(Regex("""\b(od|os|ou)\b""", RegexOption.IGNORE_CASE), 4, "eye_side_od_os"),
        Rule(Regex("""\b(sph|cyl|axis|prism|pupillary distance|ipd)\b""", RegexOption.IGNORE_CASE), 4, "refraction_terms"),
        Rule(Regex("""\b(right eye|left eye|optometr|ophthalm|myopi|astigmatism|visual acuity)\b""", RegexOption.IGNORE_CASE), 4, "ophthalmology_terms"),
        Rule(Regex("""\b(dv|nv|add)\b""", RegexOption.IGNORE_CASE), 2, "vision_add_dv_nv"),
        Rule(Regex("""[+-]\d+\.\d{2}\s*/\s*[+-]\d+\.\d{2}\s*[xX×]\s*\d{1,3}"""), 6, "rx_diopter_notation")
    )

    private val labRules = listOf(
        Rule(Regex("""\b(ref\.?\s*range|reference\s*range|reference\s*interval|normal\s*range|biological\s*ref)\b""", RegexOption.IGNORE_CASE), 5, "reference_range"),
        Rule(Regex("""\b(hemoglobin|hb|wbc|rbc|platelet|hematocrit|hba1c|cholesterol|triglyceride|creatinine|glucose|tsh|alt|ast|bilirubin|cbc)\b""", RegexOption.IGNORE_CASE), 4, "lab_analytes"),
        Rule(Regex("""\b(mg/dl|mmol/l|g/dl|u/l|iu/l|ng/ml|pg/ml|meq/l|x10\^|cells/ul|k/ul)\b""", RegexOption.IGNORE_CASE), 4, "lab_units"),
        Rule(Regex("""\b(sample\s*date|specimen|collected|report\s*date|pathology|diagnostics|laboratory|lab\s*no)\b""", RegexOption.IGNORE_CASE), 3, "lab_metadata"),
        Rule(Regex("""\b(high|low|abnormal|flag|critical|borderline)\b""", RegexOption.IGNORE_CASE), 1, "lab_flag")
    )

    private val rxRules = listOf(
        Rule(Regex("""(^|\s)(rx|℞)(\s|:|$)""", RegexOption.IGNORE_CASE), 5, "rx_symbol"),
        Rule(Regex("""\b(tab\.?|tablet|cap\.?|capsule|syrup|susp\.?|ointment|drops|inhaler|inj\.?|spray|gel)\b""", RegexOption.IGNORE_CASE), 4, "dosage_form"),
        Rule(Regex("""\b(mg|mcg|g|ml|iu)\b""", RegexOption.IGNORE_CASE), 2, "strength_unit"),
        Rule(Regex("""\b(od|bd|bid|tid|qid|tds|hs|sos|prn|stat|once\s+daily|twice\s+daily|thrice\s+daily|before\s+food|after\s+food|after\s+meals|for\s+\d+\s+days?)\b""", RegexOption.IGNORE_CASE), 4, "sig_frequency"),
        Rule(Regex("""\b(prescri|dispense|refill|dr\.|physician|reg\.?\s*no|lic\.?\s*no)\b""", RegexOption.IGNORE_CASE), 2, "prescriber_terms")
    )

    private val dischargeRules = listOf(
        Rule(Regex("""\b(discharge\s*summary|discharge\s*note|discharge\s*date|date\s*of\s*discharge)\b""", RegexOption.IGNORE_CASE), 6, "discharge_header"),
        Rule(Regex("""\b(admission\s*date|date\s*of\s*admission|admitted\s*on|doa|dod)\b""", RegexOption.IGNORE_CASE), 5, "admission_date"),
        Rule(Regex("""\b(hospital\s*course|course\s*in\s*hospital|clinical\s*summary|chief\s*complaints)\b""", RegexOption.IGNORE_CASE), 5, "hospital_course"),
        Rule(Regex("""\b(procedures?\s*performed|surgery|operative\s*notes|final\s*diagnosis|condition\s*at\s*discharge|follow[\s-]*up)\b""", RegexOption.IGNORE_CASE), 4, "discharge_sections")
    )

    private val billRules = listOf(
        Rule(Regex("""\b(invoice|receipt|tax\s*invoice|bill\s*no|billing\s*statement|cash\s*memo)\b""", RegexOption.IGNORE_CASE), 6, "invoice_header"),
        Rule(Regex("""\b(subtotal|sub[\s-]*total|grand\s*total|total\s*amount|amount\s*due|net\s*payable|balance\s*due)\b""", RegexOption.IGNORE_CASE), 5, "bill_totals"),
        Rule(Regex("""\b(gst|cgst|sgst|vat|tax|discount|qty|quantity|unit\s*price|paid|payment\s*mode|cash|card|upi|visa)\b""", RegexOption.IGNORE_CASE), 3, "bill_line_terms"),
        Rule(Regex("""(₹|₱|\$|rs\.?|inr|php|usd)\s*\d[\d,]*(\.\d{2})?""", RegexOption.IGNORE_CASE), 4, "currency_amounts")
    )

    private val certificateRules = listOf(
        Rule(Regex("""\b(medical\s*certificate|fitness\s*certificate|certificate\s*of\s*fitness|sick\s*leave)\b""", RegexOption.IGNORE_CASE), 7, "certificate_header"),
        Rule(Regex("""\b(this\s+is\s+to\s+certify|to\s+whom\s+it\s+may\s+concern|fit\s+to\s+(work|resume|return)|unfit\s+for\s+duty|rest\s+for\s+\d+\s+days?)\b""", RegexOption.IGNORE_CASE), 6, "certificate_phrasing")
    )

    private val handwritingHintPattern = Regex(
        """\b(handwrit|hand\s*written|doctor'?s?\s*note|cursive|illegible|scribbl)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Classifies a document deterministically from OCR text, optional user hint, and OCR quality signals.
     */
    fun classify(
        ocrText: String,
        userHint: String = "",
        lowConfidenceRegionRatio: Float = 0f,
        ocrRegionCount: Int = 0
    ): ClassificationResult {
        val combined = "$userHint\n$ocrText".trim()
        val scores = linkedMapOf<MedicalDocumentType, Int>()
        val signalsByType = linkedMapOf<MedicalDocumentType, MutableList<String>>()

        fun scoreType(type: MedicalDocumentType, rules: List<Rule>) {
            var total = 0
            val hits = mutableListOf<String>()
            for (rule in rules) {
                if (rule.pattern.containsMatchIn(combined)) {
                    total += rule.weight
                    hits.add(rule.label)
                }
            }
            scores[type] = total
            signalsByType[type] = hits
        }

        scoreType(MedicalDocumentType.EYE_PRESCRIPTION, eyeRules)
        scoreType(MedicalDocumentType.LABORATORY_REPORT, labRules)
        scoreType(MedicalDocumentType.GENERAL_PRESCRIPTION, rxRules)
        scoreType(MedicalDocumentType.DISCHARGE_SUMMARY, dischargeRules)
        scoreType(MedicalDocumentType.MEDICAL_BILL_INVOICE, billRules)
        scoreType(MedicalDocumentType.MEDICAL_CERTIFICATE, certificateRules)

        // Check handwritten prescription vs printed prescription signals
        val explicitHandwriting = handwritingHintPattern.containsMatchIn(userHint)
        val fragmentedOcrWithRx = (scores[MedicalDocumentType.GENERAL_PRESCRIPTION] ?: 0) >= 4 &&
            (lowConfidenceRegionRatio >= 0.45f || (ocrRegionCount in 1..6 && ocrText.length < 180))
        val sparseLowConfidenceNoStrongPrint = ocrText.trim().length < 80 && lowConfidenceRegionRatio >= 0.55f

        if (explicitHandwriting || fragmentedOcrWithRx) {
            val rxBase = scores[MedicalDocumentType.GENERAL_PRESCRIPTION] ?: 0
            val hwBoost = if (explicitHandwriting) 5 else 2
            scores[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = rxBase + hwBoost
            val hwHits = (signalsByType[MedicalDocumentType.GENERAL_PRESCRIPTION] ?: mutableListOf()).toMutableList()
            if (explicitHandwriting) hwHits.add("user_handwriting_hint")
            if (fragmentedOcrWithRx) hwHits.add("sparse_low_conf_ocr")
            signalsByType[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = hwHits
        } else if (sparseLowConfidenceNoStrongPrint) {
            scores[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = 3
            signalsByType[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = mutableListOf("low_conf_sparse_text")
        } else {
            scores[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = 0
            signalsByType[MedicalDocumentType.HANDWRITTEN_PRESCRIPTION] = mutableListOf()
        }

        // Rank excluding the intentional Rx/Handwritten sibling tie when both come from the same rxBase
        val ranked = scores.entries
            .sortedByDescending { it.value }
            .filter { it.value > 0 }

        if (ranked.isEmpty()) {
            return ClassificationResult(
                documentType = MedicalDocumentType.OTHER_MEDICAL_RECORD,
                confidenceBand = ConfidenceBand.UNCERTAIN,
                isUncertain = true,
                needsUserSelection = true,
                matchedSignals = emptyList(),
                runnerUpType = null,
                scores = scores
            )
        }

        val top = ranked[0]
        val second = ranked.getOrNull(1)?.takeUnless {
            // Do not treat GENERAL_PRESCRIPTION vs HANDWRITTEN_PRESCRIPTION as a cross-category conflict
            (top.key == MedicalDocumentType.HANDWRITTEN_PRESCRIPTION && it.key == MedicalDocumentType.GENERAL_PRESCRIPTION) ||
                (top.key == MedicalDocumentType.GENERAL_PRESCRIPTION && it.key == MedicalDocumentType.HANDWRITTEN_PRESCRIPTION)
        } ?: ranked.getOrNull(2)

        val topScore = top.value
        val secondScore = second?.value ?: 0
        val margin = topScore - secondScore

        val isWeak = topScore < 5
        val isAmbiguous = secondScore >= 5 && margin <= 2
        val uncertain = isWeak || isAmbiguous

        val confidenceBand = when {
            uncertain -> ConfidenceBand.UNCERTAIN
            topScore >= 9 && margin >= 4 -> ConfidenceBand.HIGH
            else -> ConfidenceBand.MEDIUM
        }

        return ClassificationResult(
            documentType = if (isWeak && topScore < 3) MedicalDocumentType.OTHER_MEDICAL_RECORD else top.key,
            confidenceBand = confidenceBand,
            isUncertain = uncertain,
            needsUserSelection = uncertain,
            matchedSignals = signalsByType[top.key].orEmpty(),
            runnerUpType = second?.key,
            scores = scores
        )
    }

    /**
     * Constrained LLM prompt used only as an optional tie-breaker when deterministic
     * classification is uncertain.
     */
    fun buildLlmTieBreakerPrompt(ocrText: String): String {
        val allowed = MedicalDocumentType.values().joinToString(", ") { it.id }
        return """Classify this medical document into EXACTLY ONE of: $allowed.
If the text is ambiguous or could belong to multiple types, reply: TYPE: uncertain
Otherwise reply in exact format:
TYPE: <one_id_from_list>
REASON: <brief one-line reason>

--- DOCUMENT TEXT ---
${ocrText.take(1800)}
--- END ---"""
    }

    fun parseLlmTieBreakerResponse(output: String): MedicalDocumentType? {
        val typeLine = output.lines()
            .firstOrNull { it.trimStart().startsWith("TYPE:", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
            ?.lowercase(Locale.US)
            ?: return null
        if (typeLine.contains("uncertain")) return null
        return MedicalDocumentType.values().firstOrNull { it.id == typeLine }
    }

    fun allSelectableTypes(): List<MedicalDocumentType> = MedicalDocumentType.values().toList()
}
