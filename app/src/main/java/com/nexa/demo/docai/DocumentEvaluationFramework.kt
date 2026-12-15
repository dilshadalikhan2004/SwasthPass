package com.nexa.demo.docai

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Stage 10: Isolated evaluation framework measuring CER, WER, field-level accuracy,
 * critical-field accuracy, table extraction accuracy, uncertainty detection,
 * false-confidence rate, processing time, and memory delta across document types
 * and printed vs. handwritten scripts.
 */
object DocumentEvaluationFramework {

    enum class ScriptType {
        PRINTED,
        HANDWRITTEN
    }

    data class GroundTruthField(
        val fieldKey: String,
        val expectedValue: String,
        val isCritical: Boolean = false,
        val expectUncertain: Boolean = false
    )

    data class EvaluationCase(
        val caseId: String,
        val docType: DocumentClassifier.MedicalDocumentType,
        val scriptType: ScriptType,
        val language: String,
        val pageCount: Int,
        val expectedOrderedText: String,
        val expectedTableRows: List<String>,
        val expectedFields: List<GroundTruthField>,
        val pagesRegions: List<List<OcrLayoutEngine.OcrRegion>>,
        val extractedPayload: DocumentSchemas.StructuredDocumentPayload,
        val userHint: String = "",
        val qualityReport: ImagePreprocessor.ImageQualityReport? = null
    )

    data class CaseMetrics(
        val caseId: String,
        val docType: DocumentClassifier.MedicalDocumentType,
        val scriptType: ScriptType,
        val baselineCer: Double,
        val upgradedCer: Double,
        val baselineWer: Double,
        val upgradedWer: Double,
        val fieldAccuracy: Double,
        val criticalFieldAccuracy: Double,
        val tableAccuracy: Double,
        val uncertaintyDetectionRate: Double,
        val falseConfidenceRate: Double,
        val processingTimeMs: Double,
        val memoryDeltaKb: Long
    )

    data class AggregateMetrics(
        val label: String,
        val caseCount: Int,
        val meanBaselineCer: Double,
        val meanUpgradedCer: Double,
        val meanBaselineWer: Double,
        val meanUpgradedWer: Double,
        val meanFieldAccuracy: Double,
        val meanCriticalFieldAccuracy: Double,
        val meanTableAccuracy: Double,
        val meanUncertaintyDetection: Double,
        val meanFalseConfidenceRate: Double,
        val totalProcessingTimeMs: Double
    )

    private val criticalSuffixes = listOf(
        ".name", ".strength", ".dosage", ".frequency",
        ".sph", ".cyl", ".axis", ".add",
        ".result", ".unit", ".totalAmount", ".diagnosis"
    )

    fun isCriticalKey(fieldKey: String): Boolean =
        criticalSuffixes.any { fieldKey.endsWith(it) }

    fun evaluateCase(case: EvaluationCase): CaseMetrics {
        val runtime = Runtime.getRuntime()
        val memBefore = runtime.totalMemory() - runtime.freeMemory()
        val startNs = System.nanoTime()

        // Baseline: raw text order as emitted without layout reconstruction
        val baselineText = case.pagesRegions.flatten().joinToString("\n") { it.text.trim() }

        // Upgraded pipeline: LayoutEngine + Classifier + HandwritingAssessor + ExtractionValidator
        val layout = OcrLayoutEngine.reconstructDocumentLayout(case.pagesRegions)
        val hw = HandwritingAssessor.assess(layout, case.userHint, case.qualityReport)
        val cls = DocumentClassifier.classify(
            ocrText = layout.combinedText,
            userHint = case.userHint,
            lowConfidenceRegionRatio = layout.lowConfidenceRatio,
            ocrRegionCount = layout.totalRegions
        )
        val validated = ExtractionValidator.validate(
            documentId = case.caseId,
            docType = cls.documentType,
            payload = case.extractedPayload,
            layout = layout,
            handwriting = hw
        )

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val memAfter = runtime.totalMemory() - runtime.freeMemory()
        val memDeltaKb = max(0L, (memAfter - memBefore) / 1024L)

        val baselineCer = computeCer(baselineText, case.expectedOrderedText)
        val upgradedCer = computeCer(layout.combinedText, case.expectedOrderedText)
        val baselineWer = computeWer(baselineText, case.expectedOrderedText)
        val upgradedWer = computeWer(layout.combinedText, case.expectedOrderedText)

        // Field & critical-field accuracy
        val fieldMap = validated.fields.associateBy { it.fieldKey }
        val totalFields = case.expectedFields.size
        val matchedFields = case.expectedFields.count { gt ->
            normalize(fieldMap[gt.fieldKey]?.effectiveValue) == normalize(gt.expectedValue)
        }
        val fieldAcc = if (totalFields > 0) matchedFields.toDouble() / totalFields else 1.0

        val critFields = case.expectedFields.filter { it.isCritical || isCriticalKey(it.fieldKey) }
        val critMatched = critFields.count { gt ->
            normalize(fieldMap[gt.fieldKey]?.effectiveValue) == normalize(gt.expectedValue)
        }
        val critAcc = if (critFields.isNotEmpty()) critMatched.toDouble() / critFields.size else 1.0

        // Table extraction accuracy
        val actualTableRows = layout.pages.flatMap { it.lines }
            .filter { it.isTableRow }
            .map { normalize(it.formattedText) }
        val tableAcc = if (case.expectedTableRows.isNotEmpty()) {
            val hits = case.expectedTableRows.count { expectedRow ->
                actualTableRows.contains(normalize(expectedRow))
            }
            hits.toDouble() / case.expectedTableRows.size
        } else {
            1.0
        }

        // Uncertainty detection & false-confidence rate
        val expectedUncertain = case.expectedFields.filter { it.expectUncertain }
        val uncertainDetected = expectedUncertain.count { gt ->
            val state = fieldMap[gt.fieldKey]?.confidenceState
            state == ExtractionValidator.FieldConfidenceState.NEEDS_CONFIRMATION ||
                state == ExtractionValidator.FieldConfidenceState.UNREADABLE
        }
        val uncertaintyRate = if (expectedUncertain.isNotEmpty()) {
            uncertainDetected.toDouble() / expectedUncertain.size
        } else {
            1.0
        }

        val falseConfidentCount = case.expectedFields.count { gt ->
            val field = fieldMap[gt.fieldKey]
            val isRecognized = field?.confidenceState == ExtractionValidator.FieldConfidenceState.RECOGNIZED
            val valueMismatch = normalize(field?.effectiveValue) != normalize(gt.expectedValue)
            isRecognized && (valueMismatch || gt.expectUncertain)
        }
        val falseConfRate = if (totalFields > 0) {
            falseConfidentCount.toDouble() / totalFields
        } else {
            0.0
        }

        return CaseMetrics(
            caseId = case.caseId,
            docType = case.docType,
            scriptType = case.scriptType,
            baselineCer = baselineCer,
            upgradedCer = upgradedCer,
            baselineWer = baselineWer,
            upgradedWer = upgradedWer,
            fieldAccuracy = fieldAcc,
            criticalFieldAccuracy = critAcc,
            tableAccuracy = tableAcc,
            uncertaintyDetectionRate = uncertaintyRate,
            falseConfidenceRate = falseConfRate,
            processingTimeMs = elapsedMs,
            memoryDeltaKb = memDeltaKb
        )
    }

    fun aggregate(label: String, metrics: List<CaseMetrics>): AggregateMetrics {
        if (metrics.isEmpty()) {
            return AggregateMetrics(label, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
        return AggregateMetrics(
            label = label,
            caseCount = metrics.size,
            meanBaselineCer = metrics.map { it.baselineCer }.average(),
            meanUpgradedCer = metrics.map { it.upgradedCer }.average(),
            meanBaselineWer = metrics.map { it.baselineWer }.average(),
            meanUpgradedWer = metrics.map { it.upgradedWer }.average(),
            meanFieldAccuracy = metrics.map { it.fieldAccuracy }.average(),
            meanCriticalFieldAccuracy = metrics.map { it.criticalFieldAccuracy }.average(),
            meanTableAccuracy = metrics.map { it.tableAccuracy }.average(),
            meanUncertaintyDetection = metrics.map { it.uncertaintyDetectionRate }.average(),
            meanFalseConfidenceRate = metrics.map { it.falseConfidenceRate }.average(),
            totalProcessingTimeMs = metrics.sumOf { it.processingTimeMs }
        )
    }

    fun computeCer(hypothesis: String, reference: String): Double {
        val hyp = hypothesis.trim()
        val ref = reference.trim()
        if (ref.isEmpty()) return if (hyp.isEmpty()) 0.0 else 1.0
        val dist = levenshteinChars(hyp, ref)
        return (dist.toDouble() / ref.length.toDouble()).coerceAtMost(1.0)
    }

    fun computeWer(hypothesis: String, reference: String): Double {
        val hypWords = hypothesis.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val refWords = reference.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (refWords.isEmpty()) return if (hypWords.isEmpty()) 0.0 else 1.0
        val dist = levenshteinTokens(hypWords, refWords)
        return (dist.toDouble() / refWords.size.toDouble()).coerceAtMost(1.0)
    }

    private fun levenshteinChars(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun levenshteinTokens(a: List<String>, b: List<String>): Int {
        val dp = IntArray(b.size + 1) { it }
        for (i in 1..a.size) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.size) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[b.size]
    }

    private fun normalize(value: String?): String =
        value.orEmpty().trim().replace(Regex("\\s+"), " ").lowercase(Locale.US)
}
