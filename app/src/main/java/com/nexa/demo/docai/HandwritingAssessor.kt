package com.nexa.demo.docai

/**
 * Stage 6: Honest handwriting vs. printed script assessment and safe visual routing guidance.
 *
 * Per Part 5:
 * - Retains PaddleOCR (`paddleocr-npu`) for printed OCR and `OmniNeural-4B` (`VlmWrapper`)
 *   for visual inspection when already loaded in memory.
 * - Never pretends printed OCR solved handwriting; flags likely handwritten content for
 *   visual review and human confirmation.
 */
object HandwritingAssessor {

    enum class ScriptLikelihood {
        PRINTED,
        MIXED_OR_UNCERTAIN,
        LIKELY_HANDWRITTEN
    }

    data class HandwritingAssessment(
        val likelihood: ScriptLikelihood,
        val reasons: List<String>,
        val recommendVisualReview: Boolean,
        val userNotice: String?
    )

    private val handwritingCueRegex = Regex(
        """\b(handwrit|hand\s*written|doctor'?s?\s*note|cursive|scribbl)\b""",
        RegexOption.IGNORE_CASE
    )

    fun assess(
        layout: OcrLayoutEngine.OcrDocumentLayout,
        userHint: String = "",
        qualityReport: ImagePreprocessor.ImageQualityReport? = null
    ): HandwritingAssessment {
        val reasons = mutableListOf<String>()

        if (handwritingCueRegex.containsMatchIn(userHint)) {
            reasons.add("User indicated handwritten note/prescription")
        }

        if (layout.hasConfidenceScores) {
            if (layout.lowConfidenceRatio >= 0.45f) {
                reasons.add("High low-confidence OCR region ratio (${(layout.lowConfidenceRatio * 100).toInt()}%)")
            } else if (layout.meanConfidence in 0.01f..0.72f) {
                reasons.add("Low average OCR confidence (${"%.2f".format(layout.meanConfidence)})")
            }
        }

        val tokens = layout.combinedText
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() && it != "|" }
        if (tokens.isNotEmpty()) {
            val shortTokens = tokens.count { it.length <= 2 && !it.all(Char::isDigit) }
            val shortRatio = shortTokens.toFloat() / tokens.size.toFloat()
            if (tokens.size >= 6 && shortRatio >= 0.55f) {
                reasons.add("Fragmented short-token OCR output (${(shortRatio * 100).toInt()}% <=2 chars)")
            }
        }

        val cjkGarbleCount = Regex("[\u4E00-\u9FFF\u3400-\u4DBF\u3040-\u30FF]")
            .findAll(layout.combinedText)
            .count()
        val nonAsciiBurst = layout.combinedText.contains(Regex("[^\\x20-\\x7E\\n]{5,}"))
        if (nonAsciiBurst || cjkGarbleCount >= 1) {
            reasons.add("Unexpected CJK/garbled symbols in OCR output (typical of cursive handwriting in printed OCR)")
        }

        val tildeOrFragmentedNoise = layout.combinedText.contains(Regex("[~^]{1,}"))
        if (tildeOrFragmentedNoise) {
            reasons.add("Broken stroke symbols (~ / ^) detected in OCR text")
        }

        val isNormalResButSparse = layout.totalRegions in 1..4 &&
            layout.combinedText.length < 120 &&
            (qualityReport == null || !qualityReport.issues.contains(ImagePreprocessor.ImageQualityIssue.LOW_RESOLUTION))
        if (isNormalResButSparse) {
            reasons.add("Very sparse OCR regions extracted from full document")
        }

        val likelihood = when {
            reasons.any { it.startsWith("User indicated") } || reasons.size >= 2 ->
                ScriptLikelihood.LIKELY_HANDWRITTEN
            reasons.size == 1 ->
                ScriptLikelihood.MIXED_OR_UNCERTAIN
            else ->
                ScriptLikelihood.PRINTED
        }

        val recommendVisualReview = likelihood != ScriptLikelihood.PRINTED
        val notice = when (likelihood) {
            ScriptLikelihood.LIKELY_HANDWRITTEN ->
                "Handwriting or hard-to-read script detected. Printed OCR often misses cursive prescriptions—please verify every medicine, strength, and dose against the original image."
            ScriptLikelihood.MIXED_OR_UNCERTAIN ->
                "Some regions had low recognition clarity. Please confirm highlighted or uncertain values against the original scan."
            ScriptLikelihood.PRINTED -> null
        }

        return HandwritingAssessment(
            likelihood = likelihood,
            reasons = reasons,
            recommendVisualReview = recommendVisualReview,
            userNotice = notice
        )
    }

    /**
     * Focused visual prompt for `OmniNeural-4B` (when already loaded) to read handwritten
     * regions directly from the processed document image without guessing unknown words.
     */
    fun buildHandwritingVlmPrompt(
        docType: DocumentClassifier.MedicalDocumentType,
        ocrDraftText: String
    ): String {
        return """Inspect the attached medical document image (${docType.displayName}) carefully, including any handwritten text.
Draft OCR text (may contain errors or missing handwritten words):
${ocrDraftText.take(1200)}

Instructions:
1. Read handwritten medication names, strengths, frequencies, dates, and numbers directly from the image.
2. NEVER guess or substitute a drug name or dose based on medical plausibility.
3. If any handwritten word or number cannot be read reliably, write [UNREADABLE].
4. Output structured text preserving exact numbers, decimals, and +/- signs."""
    }

    /**
     * Multimodal JSON extraction prompt when Gemma 4 Vision inspects the document image directly
     * alongside noisy PaddleOCR draft text.
     */
    fun buildVisionSchemaExtractionPrompt(
        docType: DocumentClassifier.MedicalDocumentType,
        ocrDraftText: String,
        todayIso: String
    ): String {
        val baseSchemaPrompt = DocumentSchemas.buildExtractionPrompt(docType, ocrDraftText, todayIso)
        return """CRITICAL MULTIMODAL INSTRUCTION:
You are looking directly at the attached medical document image(s).
The OCR draft text at the bottom came from a printed-text OCR engine and MAY contain misread handwritten numbers, dropped decimals (e.g. 075 instead of -0.75), or CJK/symbol artifacts (e.g. 一, 一D, 以~, V~X) where cursive ink or minus signs appeared.

Trust what you VISUALLY READ IN THE IMAGE for all handwritten values, +/- signs, decimal points, OD/OS columns, medicine names, strengths, and frequencies.
If a handwritten entry in the image is genuinely illegible, write "[UNREADABLE]"—never guess.

$baseSchemaPrompt"""
    }
}
