package com.nexa.demo.health

import com.nexa.demo.docai.VerifiedVaultWriter
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Feature 1: Health Journey — extracts biomarkers across dated reports in the Health Vault,
 * validates unit compatibility, computes trends, highlights out-of-range values, preserves
 * links to original reports/images, and explains changes in plain language.
 */
object HealthJourneyEngine {

    private val jsonCodec = Json { ignoreUnknownKeys = true }

    enum class RangeStatus {
        NORMAL,
        LOW,
        HIGH,
        ABNORMAL_FLAGGED,
        UNKNOWN
    }

    enum class TrendDirection {
        INCREASED,
        DECREASED,
        STABLE,
        SINGLE_READING,
        INCOMPATIBLE_UNITS
    }

    data class BiomarkerPoint(
        val biomarkerKey: String,
        val displayName: String,
        val numericValue: Double,
        val rawValue: String,
        val unit: String,
        val referenceRange: String,
        val rangeStatus: RangeStatus,
        val dateLabel: String,
        val sortTimestampMs: Long,
        val sourceTitle: String,
        val sourceFilePath: String,
        val sourceRelativePath: String,
        val originalImagePath: String?,
        val isVerifiedRecord: Boolean
    )

    data class BiomarkerJourney(
        val biomarkerKey: String,
        val displayName: String,
        val points: List<BiomarkerPoint>,
        val latestPoint: BiomarkerPoint,
        val previousPoint: BiomarkerPoint?,
        val trendDirection: TrendDirection,
        val delta: Double?,
        val primaryUnit: String,
        val hasIncompatibleUnits: Boolean,
        val hasOutOfRange: Boolean,
        val plainLanguageExplanation: String
    )

    private val aliasMap = mapOf(
        "hb" to ("hemoglobin" to "Hemoglobin"),
        "hgb" to ("hemoglobin" to "Hemoglobin"),
        "hemoglobin" to ("hemoglobin" to "Hemoglobin"),
        "haemoglobin" to ("hemoglobin" to "Hemoglobin"),
        "rbc" to ("rbc" to "RBC"),
        "red blood cell" to ("rbc" to "RBC"),
        "wbc" to ("wbc" to "WBC"),
        "white blood cell" to ("wbc" to "WBC"),
        "platelets" to ("platelets" to "Platelets"),
        "platelet count" to ("platelets" to "Platelets"),
        "hematocrit" to ("hematocrit" to "Hematocrit"),
        "haematocrit" to ("hematocrit" to "Hematocrit"),
        "hct" to ("hematocrit" to "Hematocrit"),
        "pcv" to ("hematocrit" to "Hematocrit"),
        "hba1c" to ("hba1c" to "HbA1c"),
        "a1c" to ("hba1c" to "HbA1c"),
        "fasting glucose" to ("fasting_glucose" to "Fasting Glucose"),
        "fasting blood sugar" to ("fasting_glucose" to "Fasting Glucose"),
        "fbs" to ("fasting_glucose" to "Fasting Glucose"),
        "blood glucose" to ("glucose" to "Blood Glucose"),
        "glucose" to ("glucose" to "Blood Glucose"),
        "total cholesterol" to ("total_cholesterol" to "Total Cholesterol"),
        "cholesterol" to ("total_cholesterol" to "Total Cholesterol"),
        "ldl" to ("ldl" to "LDL Cholesterol"),
        "hdl" to ("hdl" to "HDL Cholesterol"),
        "triglycerides" to ("triglycerides" to "Triglycerides"),
        "tsh" to ("tsh" to "TSH"),
        "creatinine" to ("creatinine" to "Creatinine"),
        "vitamin d" to ("vitamin_d" to "Vitamin D"),
        "25-oh vitamin d" to ("vitamin_d" to "Vitamin D"),
        "vitamin b12" to ("vitamin_b12" to "Vitamin B12"),
        "bmi" to ("bmi" to "BMI"),
        "weight" to ("weight" to "Weight"),
        "pulse" to ("pulse" to "Pulse"),
        "heart rate" to ("pulse" to "Pulse"),
        "systolic bp" to ("systolic_bp" to "Systolic BP")
    )

    private val numberUnitRegex = Regex("""^\s*([-+]?\d+(?:\.\d+)?)\s*([a-zA-Z%/µμ^0-9]+(?:/[a-zA-Z0-9]+)?)?""")
    private val rangeRegex = Regex("""([-+]?\d+(?:\.\d+)?)\s*[-–to]+\s*([-+]?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    private val upperBoundRegex = Regex("""^<\s*=?\s*([-+]?\d+(?:\.\d+)?)""")
    private val lowerBoundRegex = Regex("""^>\s*=?\s*([-+]?\d+(?:\.\d+)?)""")

    fun collectJourneys(healthVaultDir: File): List<BiomarkerJourney> {
        if (!healthVaultDir.exists()) return emptyList()
        val points = mutableListOf<BiomarkerPoint>()
        val seenProvenance = mutableSetOf<String>()

        // 1. Ingest verified structured archive extractions first (highest provenance)
        val archivesDir = File(healthVaultDir, "99_Archives")
        if (archivesDir.exists()) {
            archivesDir.walkTopDown()
                .filter { it.isFile && it.name == "verified_extraction.json" }
                .forEach { jsonFile ->
                    parseVerifiedArchive(healthVaultDir, jsonFile, points, seenProvenance)
                }
        }

        // 2. Ingest markdown tables & structured bullets in Vault body systems / inbox
        healthVaultDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .filter { file ->
                val norm = file.path.replace('\\', '/')
                !norm.contains("/04_System_Prompt/") &&
                    !norm.contains("/99_Archives/") &&
                    !norm.contains("/.vault_trash/")
            }
            .forEach { mdFile ->
                parseMarkdownReport(healthVaultDir, mdFile, points, seenProvenance)
            }

        if (points.isEmpty()) return emptyList()

        return points.groupBy { it.biomarkerKey }
            .values
            .map { group -> buildJourney(group) }
            .sortedWith(
                compareByDescending<BiomarkerJourney> { it.hasOutOfRange }
                    .thenByDescending { it.points.size }
                    .thenBy { it.displayName }
            )
    }

    private fun parseVerifiedArchive(
        healthVaultDir: File,
        jsonFile: File,
        out: MutableList<BiomarkerPoint>,
        seenProvenance: MutableSet<String>
    ) {
        val record = try {
            jsonCodec.decodeFromString<VerifiedVaultWriter.VerifiedArchiveRecord>(jsonFile.readText())
        } catch (_: Exception) {
            return
        }
        val imagePath = record.sourceArchivePaths
            .firstOrNull()
            ?.let { rel -> File(healthVaultDir, rel).takeIf { it.exists() }?.absolutePath }
        val baseDate = record.documentDate.takeIf { it.isNotBlank() && it != "Not stated" }
            ?: record.createdAtIso.substringBefore('T')
        val dateTs = parseFlexibleDateMs(baseDate) ?: jsonFile.lastModified()
        val linkedPrimary = File(healthVaultDir, "01_Body_Systems/00_Lab_Baselines.md")
            .takeIf { it.exists() && it.readText().contains(record.documentId) }
            ?: jsonFile
        val relPath = linkedPrimary.safeRelPath(healthVaultDir)

        val rows = record.fields.groupBy { it.section }
        for ((section, fields) in rows) {
            if (!section.startsWith("Result #", ignoreCase = true) && record.documentTypeId != "lab_report") {
                continue
            }
            val testField = fields.firstOrNull { it.fieldKey.endsWith(".testName") } ?: continue
            val valField = fields.firstOrNull { it.fieldKey.endsWith(".resultValue") } ?: continue
            val rawTest = testField.effectiveValue.trim()
            val rawVal = valField.effectiveValue.trim()
            if (rawTest.isBlank() || rawVal.isBlank() || rawVal == "[UNREADABLE]") continue

            val (key, display) = normalizeBiomarkerName(rawTest)
            val parsed = parseNumericAndUnit(rawVal) ?: continue
            val unitField = fields.firstOrNull { it.fieldKey.endsWith(".unit") }?.effectiveValue.orEmpty().trim()
            val effectiveUnit = unitField.ifBlank { parsed.second }
            val refRange = fields.firstOrNull { it.fieldKey.endsWith(".referenceRange") }?.effectiveValue.orEmpty().trim()
            val flagText = fields.firstOrNull { it.fieldKey.endsWith(".abnormalFlag") }?.effectiveValue.orEmpty().trim()
            val sampleDate = fields.firstOrNull { it.fieldKey.endsWith("sampleDate") }?.effectiveValue?.takeIf { it.isNotBlank() }
                ?: baseDate

            val rangeStatus = evaluateRangeStatus(parsed.first, refRange, flagText)
            val dedup = "${key}|${sampleDate}|${parsed.first}|$effectiveUnit"
            if (seenProvenance.add(dedup)) {
                out.add(
                    BiomarkerPoint(
                        biomarkerKey = key,
                        displayName = display,
                        numericValue = parsed.first,
                        rawValue = if (effectiveUnit.isNotBlank() && !rawVal.contains(effectiveUnit)) "$rawVal $effectiveUnit" else rawVal,
                        unit = effectiveUnit,
                        referenceRange = refRange,
                        rangeStatus = rangeStatus,
                        dateLabel = sampleDate,
                        sortTimestampMs = parseFlexibleDateMs(sampleDate) ?: dateTs,
                        sourceTitle = "Verified Lab Report ($sampleDate)",
                        sourceFilePath = linkedPrimary.absolutePath,
                        sourceRelativePath = relPath,
                        originalImagePath = imagePath,
                        isVerifiedRecord = true
                    )
                )
            }
        }
    }

    private fun parseMarkdownReport(
        healthVaultDir: File,
        mdFile: File,
        out: MutableList<BiomarkerPoint>,
        seenProvenance: MutableSet<String>
    ) {
        val text = try {
            mdFile.readText()
        } catch (_: Exception) {
            return
        }
        val relPath = mdFile.safeRelPath(healthVaultDir)
        val lines = text.lines()

        var currentHeadingDate = extractDateFromLine(lines.take(8).joinToString(" "))
            ?: formatDate(mdFile.lastModified())
        var currentSectionTitle = mdFile.nameWithoutExtension.replace(Regex("^\\d+_"), "").replace('_', ' ')
        var currentArchivedImage: String? = null
        var sectionVerified = false

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx].trim()
            if (line.startsWith("## ") || line.startsWith("# ")) {
                currentSectionTitle = line.trimStart('#', ' ').trim()
                extractDateFromLine(currentSectionTitle)?.let { currentHeadingDate = it }
                sectionVerified = currentSectionTitle.contains("Verified", ignoreCase = true)
                currentArchivedImage = null
            } else if (line.contains("Document Date:", ignoreCase = true)) {
                extractDateFromLine(line)?.let { currentHeadingDate = it }
            } else if (line.contains("VERIFIED_EXTRACTION")) {
                sectionVerified = true
            } else if (line.contains("Original Source:", ignoreCase = true)) {
                val relMatch = Regex("""\(\.\./([^)]+)\)""").find(line)?.groupValues?.getOrNull(1)
                if (!relMatch.isNullOrBlank()) {
                    currentArchivedImage = File(healthVaultDir, relMatch).takeIf { it.exists() }?.absolutePath
                }
            }

            // Parse markdown tables: | Metric/Item/Test | Result | Unit/Ref | ... |
            if (line.startsWith("|") && idx + 1 < lines.size && lines[idx + 1].contains("---")) {
                val headers = splitTableRow(line).map { it.lowercase(Locale.US) }
                val testCol = headers.indexOfFirst { it.contains("test") || it.contains("item") || it.contains("metric") || it.contains("biomarker") }
                val resCol = headers.indexOfFirst { it.contains("result") || it.contains("value") }
                val unitCol = headers.indexOfFirst { it.contains("unit") }
                val refCol = headers.indexOfFirst { it.contains("ref") || it.contains("range") || it.contains("normal") }
                val statusCol = headers.indexOfFirst { it.contains("status") || it.contains("flag") || it.contains("note") }

                idx += 2 // skip header + separator
                while (idx < lines.size && lines[idx].trim().startsWith("|")) {
                    val cols = splitTableRow(lines[idx].trim())
                    if (testCol in cols.indices && resCol in cols.indices) {
                        val rawName = cols[testCol].replace("**", "").trim()
                        val rawVal = cols[resCol].replace("**", "").trim()
                        if (rawName.isNotBlank() && rawVal.isNotBlank() && rawName.lowercase(Locale.US) !in setOf("height", "bp")) {
                            val parsed = parseNumericAndUnit(rawVal)
                            if (parsed != null) {
                                val unit = if (unitCol in cols.indices && cols[unitCol].isNotBlank() && cols[unitCol] != "—") {
                                    cols[unitCol].trim()
                                } else {
                                    parsed.second
                                }
                                val ref = if (refCol in cols.indices) cols[refCol].trim().takeIf { it != "-" && it != "—" }.orEmpty() else ""
                                val statusText = if (statusCol in cols.indices) cols[statusCol].trim() else ""
                                val (key, display) = normalizeBiomarkerName(rawName)
                                val ts = parseFlexibleDateMs(currentHeadingDate) ?: mdFile.lastModified()
                                val dedup = "$key|$currentHeadingDate|${parsed.first}|$unit"
                                if (seenProvenance.add(dedup)) {
                                    out.add(
                                        BiomarkerPoint(
                                            biomarkerKey = key,
                                            displayName = display,
                                            numericValue = parsed.first,
                                            rawValue = rawVal,
                                            unit = unit,
                                            referenceRange = ref,
                                            rangeStatus = evaluateRangeStatus(parsed.first, ref, statusText),
                                            dateLabel = currentHeadingDate,
                                            sortTimestampMs = ts,
                                            sourceTitle = currentSectionTitle,
                                            sourceFilePath = mdFile.absolutePath,
                                            sourceRelativePath = relPath,
                                            originalImagePath = currentArchivedImage,
                                            isVerifiedRecord = sectionVerified
                                        )
                                    )
                                }
                            }
                        }
                    }
                    idx++
                }
                continue
            }

            // Also support VerifiedVaultWriter Result #N bullets (- **Test:** Hemoglobin / - **Result:** 12.1 ...)
            if (line.startsWith("### Result #", ignoreCase = true)) {
                var testName = ""
                var resultVal = ""
                var unitVal = ""
                var refVal = ""
                var flagVal = ""
                var j = idx + 1
                while (j < lines.size && !lines[j].trim().startsWith("#")) {
                    val b = lines[j].trim()
                    when {
                        b.startsWith("- **Test Name:**") -> testName = b.substringAfter(":**").trim()
                        b.startsWith("- **Result:**") -> resultVal = b.substringAfter(":**").trim()
                        b.startsWith("- **Unit:**") -> unitVal = b.substringAfter(":**").trim()
                        b.startsWith("- **Reference Range:**") -> refVal = b.substringAfter(":**").trim()
                        b.startsWith("- **Abnormal Flag:**") -> flagVal = b.substringAfter(":**").trim()
                    }
                    j++
                }
                val parsed = parseNumericAndUnit(resultVal)
                if (testName.isNotBlank() && parsed != null) {
                    val effectiveUnit = unitVal.ifBlank { parsed.second }
                    val (key, display) = normalizeBiomarkerName(testName)
                    val ts = parseFlexibleDateMs(currentHeadingDate) ?: mdFile.lastModified()
                    val dedup = "$key|$currentHeadingDate|${parsed.first}|$effectiveUnit"
                    if (seenProvenance.add(dedup)) {
                        out.add(
                            BiomarkerPoint(
                                biomarkerKey = key,
                                displayName = display,
                                numericValue = parsed.first,
                                rawValue = resultVal,
                                unit = effectiveUnit,
                                referenceRange = refVal,
                                rangeStatus = evaluateRangeStatus(parsed.first, refVal, flagVal),
                                dateLabel = currentHeadingDate,
                                sortTimestampMs = ts,
                                sourceTitle = currentSectionTitle,
                                sourceFilePath = mdFile.absolutePath,
                                sourceRelativePath = relPath,
                                originalImagePath = currentArchivedImage,
                                isVerifiedRecord = sectionVerified
                            )
                        )
                    }
                }
            }
            idx++
        }
    }

    private fun buildJourney(rawGroup: List<BiomarkerPoint>): BiomarkerJourney {
        val sorted = rawGroup.sortedBy { it.sortTimestampMs }
        val latest = sorted.last()
        val prev = if (sorted.size >= 2) sorted[sorted.size - 2] else null

        val distinctUnits = sorted.map { normalizeUnit(it.unit) }.filter { it.isNotBlank() }.distinct()
        val incompatibleUnits = distinctUnits.size > 1

        val (direction, delta) = when {
            incompatibleUnits -> TrendDirection.INCOMPATIBLE_UNITS to null
            prev == null -> TrendDirection.SINGLE_READING to null
            else -> {
                val diff = latest.numericValue - prev.numericValue
                val epsilon = maxOf(0.01, abs(prev.numericValue) * 0.01)
                val dir = when {
                    diff > epsilon -> TrendDirection.INCREASED
                    diff < -epsilon -> TrendDirection.DECREASED
                    else -> TrendDirection.STABLE
                }
                dir to diff
            }
        }

        val unitSuffix = if (latest.unit.isNotBlank()) " ${latest.unit}" else ""
        val explanation = buildString {
            when (direction) {
                TrendDirection.INCOMPATIBLE_UNITS -> {
                    append("${latest.displayName} was recorded using different units (${distinctUnits.joinToString(", ")}). ")
                    append("Direct comparison across dates is paused until units match — ask your doctor or lab to confirm.")
                }
                TrendDirection.SINGLE_READING -> {
                    append("Your latest ${latest.displayName} is ${formatNumber(latest.numericValue)}$unitSuffix (${latest.dateLabel}).")
                }
                TrendDirection.INCREASED -> {
                    append("Your ${latest.displayName} was ${formatNumber(prev!!.numericValue)}$unitSuffix in ${prev.dateLabel} ")
                    append("and ${formatNumber(latest.numericValue)}$unitSuffix in ${latest.dateLabel}. ")
                    append("This is an increase of ${formatNumber(abs(delta!!))}$unitSuffix.")
                }
                TrendDirection.DECREASED -> {
                    append("Your ${latest.displayName} was ${formatNumber(prev!!.numericValue)}$unitSuffix in ${prev.dateLabel} ")
                    append("and ${formatNumber(latest.numericValue)}$unitSuffix in ${latest.dateLabel}. ")
                    append("This is a decrease of ${formatNumber(abs(delta!!))}$unitSuffix.")
                }
                TrendDirection.STABLE -> {
                    append("Your ${latest.displayName} stayed stable around ${formatNumber(latest.numericValue)}$unitSuffix ")
                    append("between ${prev!!.dateLabel} and ${latest.dateLabel}.")
                }
            }
            when (latest.rangeStatus) {
                RangeStatus.LOW -> append(" It is below the report's reference range (${latest.referenceRange}). Discuss it with your doctor.")
                RangeStatus.HIGH -> append(" It is above the report's reference range (${latest.referenceRange}). Discuss it with your doctor.")
                RangeStatus.ABNORMAL_FLAGGED -> append(" Marked abnormal on your report. Discuss it with your doctor.")
                else -> if (direction == TrendDirection.INCREASED || direction == TrendDirection.DECREASED) {
                    append(" Discuss meaningful changes with your doctor.")
                }
            }
        }

        return BiomarkerJourney(
            biomarkerKey = latest.biomarkerKey,
            displayName = latest.displayName,
            points = sorted,
            latestPoint = latest,
            previousPoint = prev,
            trendDirection = direction,
            delta = delta,
            primaryUnit = latest.unit,
            hasIncompatibleUnits = incompatibleUnits,
            hasOutOfRange = sorted.any {
                it.rangeStatus == RangeStatus.LOW ||
                    it.rangeStatus == RangeStatus.HIGH ||
                    it.rangeStatus == RangeStatus.ABNORMAL_FLAGGED
            },
            plainLanguageExplanation = explanation
        )
    }

    fun normalizeBiomarkerName(raw: String): Pair<String, String> {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        val lower = cleaned.lowercase(Locale.US)
        aliasMap[lower]?.let { return it }
        for ((alias, mapped) in aliasMap) {
            if (lower == alias || (alias.length >= 4 && lower.contains(alias))) {
                return mapped
            }
        }
        val key = lower.replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "biomarker" }
        return key to cleaned
    }

    fun evaluateRangeStatus(value: Double, refRange: String, flagText: String): RangeStatus {
        val flagLower = flagText.lowercase(Locale.US)
        if (refRange.isNotBlank()) {
            rangeRegex.find(refRange)?.let { match ->
                val low = match.groupValues[1].toDoubleOrNull()
                val high = match.groupValues[2].toDoubleOrNull()
                if (low != null && high != null && low <= high) {
                    return when {
                        value < low -> RangeStatus.LOW
                        value > high -> RangeStatus.HIGH
                        else -> RangeStatus.NORMAL
                    }
                }
            }
            upperBoundRegex.find(refRange.trim())?.let { match ->
                val max = match.groupValues[1].toDoubleOrNull()
                if (max != null) return if (value > max) RangeStatus.HIGH else RangeStatus.NORMAL
            }
            lowerBoundRegex.find(refRange.trim())?.let { match ->
                val min = match.groupValues[1].toDoubleOrNull()
                if (min != null) return if (value < min) RangeStatus.LOW else RangeStatus.NORMAL
            }
        }
        return when {
            flagLower.contains("low") || flagLower == "l" -> RangeStatus.LOW
            flagLower.contains("high") || flagLower == "h" -> RangeStatus.HIGH
            flagLower.contains("abnormal") || flagLower.contains("out of range") || flagLower == "*" ->
                RangeStatus.ABNORMAL_FLAGGED
            flagLower.contains("normal") -> RangeStatus.NORMAL
            else -> RangeStatus.UNKNOWN
        }
    }

    private fun parseNumericAndUnit(raw: String): Pair<Double, String>? {
        val cleaned = raw.replace("**", "").replace(",", "").trim()
        val match = numberUnitRegex.find(cleaned) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues.getOrNull(2)?.trim().orEmpty()
        return value to unit
    }

    private fun normalizeUnit(unit: String): String =
        unit.trim().lowercase(Locale.US).replace(" ", "")

    private fun splitTableRow(row: String): List<String> =
        row.trim().trim('|').split('|').map { it.trim() }

    private fun extractDateFromLine(text: String): String? {
        Regex("""\b(\d{4}-\d{2}-\d{2})\b""").find(text)?.let { return it.groupValues[1] }
        Regex("""\b((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{1,2},?\s+\d{4})\b""", RegexOption.IGNORE_CASE)
            .find(text)?.let { return it.groupValues[1] }
        return null
    }

    private fun parseFlexibleDateMs(dateStr: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd",
            "MMM d, yyyy",
            "MMM dd, yyyy",
            "MMM d yyyy",
            "dd/MM/yyyy",
            "MM/dd/yyyy"
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply { isLenient = false }
                fmt.parse(dateStr.trim())?.let { return it.time }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun formatDate(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    private fun formatNumber(value: Double): String =
        if (abs(value - value.toLong()) < 0.001) value.toLong().toString()
        else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    private fun File.safeRelPath(root: File): String = try {
        relativeTo(root).path.replace('\\', '/')
    } catch (_: Exception) {
        name
    }
}
