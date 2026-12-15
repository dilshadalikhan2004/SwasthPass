package com.nexa.demo.docai

import com.nexa.sdk.bean.CVResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Stage 6: Reconstructs reading order, visual rows, table column alignment, section breaks,
 * and multi-page aggregation from raw OCR bounding boxes and confidence scores.
 */
object OcrLayoutEngine {

    const val LOW_CONFIDENCE_THRESHOLD = 0.72f
    const val UNREADABLE_CONFIDENCE_THRESHOLD = 0.40f

    data class NormalizedBox(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float
    ) {
        val right: Float get() = x + width
        val bottom: Float get() = y + height
        val centerY: Float get() = y + (height / 2f)
    }

    data class OcrRegion(
        val text: String,
        val confidence: Float,
        val box: NormalizedBox?,
        val pageNumber: Int = 1
    )

    data class OcrLine(
        val pageNumber: Int,
        val regions: List<OcrRegion>,
        val isTableRow: Boolean,
        val formattedText: String,
        val minConfidence: Float,
        val meanConfidence: Float
    )

    data class OcrPageLayout(
        val pageNumber: Int,
        val lines: List<OcrLine>,
        val structuredText: String,
        val regionCount: Int,
        val hasConfidenceScores: Boolean,
        val meanConfidence: Float,
        val lowConfidenceCount: Int,
        val unreadableCount: Int
    )

    data class OcrDocumentLayout(
        val pages: List<OcrPageLayout>,
        val combinedText: String,
        val totalRegions: Int,
        val hasConfidenceScores: Boolean,
        val meanConfidence: Float,
        val lowConfidenceRatio: Float
    )

    /**
     * Converts Nexa SDK [CVResult] items into layout-ready [OcrRegion] entries while
     * preserving bounding boxes and confidence scores.
     */
    fun fromNexaResults(
        results: List<CVResult>,
        pageNumber: Int = 1
    ): List<OcrRegion> {
        return results.mapNotNull { res ->
            val cleanText = res.text?.trim() ?: return@mapNotNull null
            if (cleanText.isEmpty()) return@mapNotNull null
            val box = res.bbox?.let {
                NormalizedBox(
                    x = it.x,
                    y = it.y,
                    width = it.width,
                    height = it.height
                )
            }
            OcrRegion(
                text = cleanText,
                confidence = res.confidence.coerceIn(0f, 1f),
                box = box,
                pageNumber = pageNumber
            )
        }
    }

    /**
     * Reconstructs reading order, table rows, and section breaks for a single page.
     */
    fun reconstructPageLayout(
        regions: List<OcrRegion>,
        pageNumber: Int = 1
    ): OcrPageLayout {
        val nonEmpty = regions.filter { it.text.isNotBlank() }
        if (nonEmpty.isEmpty()) {
            return OcrPageLayout(
                pageNumber = pageNumber,
                lines = emptyList(),
                structuredText = "",
                regionCount = 0,
                hasConfidenceScores = false,
                meanConfidence = 0f,
                lowConfidenceCount = 0,
                unreadableCount = 0
            )
        }

        val hasConfidenceScores = nonEmpty.any { it.confidence > 0f }
        val meanConf = if (hasConfidenceScores) {
            nonEmpty.map { it.confidence }.average().toFloat()
        } else {
            0f
        }
        val lowConfCount = if (hasConfidenceScores) {
            nonEmpty.count { it.confidence < LOW_CONFIDENCE_THRESHOLD }
        } else {
            0
        }
        val unreadableCount = if (hasConfidenceScores) {
            nonEmpty.count { it.confidence < UNREADABLE_CONFIDENCE_THRESHOLD }
        } else {
            0
        }

        val boxed = nonEmpty.filter { it.box != null && it.box.width > 0f && it.box.height > 0f }
        val unboxed = nonEmpty.filter { it.box == null || it.box.width <= 0f || it.box.height <= 0f }

        val rowGroups = clusterIntoVisualRows(boxed)
        val lines = mutableListOf<OcrLine>()
        val heights = boxed.mapNotNull { it.box?.height }.filter { it > 0f }.sorted()
        val medianHeight = if (heights.isNotEmpty()) heights[heights.size / 2] else 16f

        for (row in rowGroups) {
            val sortedRow = row.sortedBy { it.box!!.x }
            val (formatted, isTable) = formatRowWithColumns(sortedRow, medianHeight)
            val confs = sortedRow.map { it.confidence }
            lines.add(
                OcrLine(
                    pageNumber = pageNumber,
                    regions = sortedRow,
                    isTableRow = isTable,
                    formattedText = formatted,
                    minConfidence = confs.minOrNull() ?: 0f,
                    meanConfidence = if (confs.isNotEmpty()) confs.average().toFloat() else 0f
                )
            )
        }

        // Preserve any unboxed regions at the end without dropping text
        for (region in unboxed) {
            lines.add(
                OcrLine(
                    pageNumber = pageNumber,
                    regions = listOf(region),
                    isTableRow = false,
                    formattedText = region.text,
                    minConfidence = region.confidence,
                    meanConfidence = region.confidence
                )
            )
        }

        val structuredText = buildStructuredPageText(lines, medianHeight)

        return OcrPageLayout(
            pageNumber = pageNumber,
            lines = lines,
            structuredText = structuredText,
            regionCount = nonEmpty.size,
            hasConfidenceScores = hasConfidenceScores,
            meanConfidence = meanConf,
            lowConfidenceCount = lowConfCount,
            unreadableCount = unreadableCount
        )
    }

    /**
     * Aggregates multiple pages in explicit page order (1..N).
     */
    fun reconstructDocumentLayout(pagesRegions: List<List<OcrRegion>>): OcrDocumentLayout {
        val pages = pagesRegions.mapIndexed { idx, regions ->
            reconstructPageLayout(regions, pageNumber = idx + 1)
        }
        val nonEmptyPages = pages.filter { it.structuredText.isNotBlank() }
        val combinedText = if (nonEmptyPages.size <= 1) {
            nonEmptyPages.firstOrNull()?.structuredText.orEmpty()
        } else {
            nonEmptyPages.joinToString("\n\n") { page ->
                "--- PAGE ${page.pageNumber} ---\n${page.structuredText}"
            }
        }

        val totalRegions = pages.sumOf { it.regionCount }
        val hasConf = pages.any { it.hasConfidenceScores }
        val totalLow = pages.sumOf { it.lowConfidenceCount }
        val weightedConf = if (hasConf && totalRegions > 0) {
            pages.sumOf { (it.meanConfidence * it.regionCount).toDouble() }.toFloat() / totalRegions.toFloat()
        } else {
            0f
        }
        val lowRatio = if (hasConf && totalRegions > 0) {
            totalLow.toFloat() / totalRegions.toFloat()
        } else {
            0f
        }

        return OcrDocumentLayout(
            pages = pages,
            combinedText = combinedText,
            totalRegions = totalRegions,
            hasConfidenceScores = hasConf,
            meanConfidence = weightedConf,
            lowConfidenceRatio = lowRatio
        )
    }

    private fun clusterIntoVisualRows(boxed: List<OcrRegion>): List<List<OcrRegion>> {
        if (boxed.isEmpty()) return emptyList()
        val sortedByY = boxed.sortedBy { it.box!!.centerY }
        val rows = mutableListOf<MutableList<OcrRegion>>()

        for (region in sortedByY) {
            val box = region.box!!
            val targetRow = rows.lastOrNull()?.takeIf { row ->
                val anchor = row.first().box!!
                val avgCy = row.map { it.box!!.centerY }.average().toFloat()
                val avgH = row.map { it.box!!.height }.average().toFloat()
                val verticalOverlap = min(anchor.bottom, box.bottom) - max(anchor.y, box.y)
                val minH = min(avgH, box.height).coerceAtLeast(1f)
                val overlapRatio = verticalOverlap / minH
                val centerThreshold = max(avgH, box.height) * 0.55f
                overlapRatio >= 0.42f || abs(box.centerY - avgCy) <= centerThreshold
            }

            if (targetRow != null) {
                targetRow.add(region)
            } else {
                rows.add(mutableListOf(region))
            }
        }
        return rows
    }

    private fun formatRowWithColumns(
        sortedRow: List<OcrRegion>,
        medianHeight: Float
    ): Pair<String, Boolean> {
        if (sortedRow.size == 1) {
            return sortedRow.first().text to false
        }

        val sb = StringBuilder()
        var hasColumnGap = false
        for (i in sortedRow.indices) {
            val current = sortedRow[i]
            if (i > 0) {
                val prev = sortedRow[i - 1]
                val prevBox = prev.box!!
                val curBox = current.box!!
                val gap = curBox.x - prevBox.right
                val prevCharW = (prevBox.width / prev.text.length.coerceAtLeast(1)).coerceAtLeast(1f)
                val curCharW = (curBox.width / current.text.length.coerceAtLeast(1)).coerceAtLeast(1f)
                val charW = min(prevCharW, curCharW)
                val columnThreshold = max(charW * 2.5f, medianHeight * 1.15f)

                if (gap >= columnThreshold) {
                    sb.append(" | ")
                    hasColumnGap = true
                } else {
                    sb.append(' ')
                }
            }
            sb.append(current.text)
        }
        return sb.toString().trim() to hasColumnGap
    }

    private fun buildStructuredPageText(
        lines: List<OcrLine>,
        medianHeight: Float
    ): String {
        if (lines.isEmpty()) return ""
        val sb = StringBuilder()
        var prevBottom: Float? = null

        for (line in lines) {
            val lineBoxes = line.regions.mapNotNull { it.box }
            val lineTop = lineBoxes.minOfOrNull { it.y }
            val lineBottom = lineBoxes.maxOfOrNull { it.bottom }

            if (sb.isNotEmpty()) {
                val verticalGap = if (prevBottom != null && lineTop != null) lineTop - prevBottom else 0f
                if (verticalGap > medianHeight * 1.75f) {
                    sb.append("\n\n")
                } else {
                    sb.append('\n')
                }
            }
            sb.append(line.formattedText)
            if (lineBottom != null) prevBottom = lineBottom
        }
        return sb.toString().trim()
    }
}
