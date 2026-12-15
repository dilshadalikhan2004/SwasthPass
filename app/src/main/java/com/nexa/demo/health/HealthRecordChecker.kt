package com.nexa.demo.health

import com.nexa.demo.docai.VerifiedVaultWriter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Feature 5: Health Record Checker — scans saved Health Vault records and verified extractions
 * across documents to surface conflicting medication strengths/instructions, duplicates,
 * incompatible lab units, and inconsistent dates or patient details for explicit user resolution.
 */
object HealthRecordChecker {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    enum class IssueType(val label: String) {
        MEDICATION_STRENGTH_CONFLICT("Conflicting Medicine Strengths"),
        MEDICATION_INSTRUCTION_CONFLICT("Conflicting Dosage Instructions"),
        DUPLICATE_OR_OVERLAPPING_MED("Duplicate / Overlapping Medicine"),
        LAB_UNIT_MISMATCH("Incompatible Lab Units"),
        INCONSISTENT_PATIENT_DETAIL("Inconsistent Patient Details"),
        INCONSISTENT_DATE("Date Anomaly / Mismatch")
    }

    enum class IssueSeverity {
        HIGH,
        MEDIUM
    }

    data class ConflictingSource(
        val documentTitle: String,
        val filePath: String,
        val relativePath: String,
        val detailValue: String,
        val dateLabel: String
    )

    @Serializable
    data class IssueResolution(
        val issueId: String,
        val status: String, // "RESOLVED_KEEP_FIRST", "RESOLVED_KEEP_SECOND", "FLAGGED_FOR_DOCTOR"
        val note: String = "",
        val updatedAtMs: Long = System.currentTimeMillis()
    )

    data class RecordIssue(
        val id: String,
        val type: IssueType,
        val severity: IssueSeverity,
        val title: String,
        val explanation: String,
        val promptForUser: String,
        val sources: List<ConflictingSource>,
        val resolution: IssueResolution? = null
    ) {
        val isResolved: Boolean
            get() = resolution != null && resolution.status != "FLAGGED_FOR_DOCTOR"
    }

    private data class MedMention(
        val normalizedName: String,
        val displayName: String,
        val strength: String,
        val instruction: String,
        val dateLabel: String,
        val source: ConflictingSource
    )

    private val resolutionFileName = "health_data/record_checker_resolutions.json"

    fun runAudit(healthVaultDir: File, appFilesDir: File): List<RecordIssue> {
        if (!healthVaultDir.exists()) return emptyList()
        val resolutions = loadResolutions(appFilesDir).associateBy { it.issueId }
        val issues = mutableListOf<RecordIssue>()

        val medMentions = mutableListOf<MedMention>()
        val patientNames = mutableListOf<ConflictingSource>()

        // 1. Inspect verified extractions in 99_Archives
        val archivesDir = File(healthVaultDir, "99_Archives")
        if (archivesDir.exists()) {
            archivesDir.walkTopDown()
                .filter { it.isFile && it.name == "verified_extraction.json" }
                .forEach { jsonFile ->
                    val rec = try {
                        jsonCodec.decodeFromString<VerifiedVaultWriter.VerifiedArchiveRecord>(jsonFile.readText())
                    } catch (_: Exception) {
                        null
                    } ?: return@forEach

                    val docDate = rec.documentDate
                    val title = "${rec.documentTypeId.replace('_', ' ')} (${rec.documentId.takeLast(8)})"
                    val rel = safeRelPath(healthVaultDir, jsonFile)

                    rec.fields.firstOrNull {
                        it.fieldKey.endsWith("patientName") && it.effectiveValue.isNotBlank() && it.effectiveValue != "[UNREADABLE]"
                    }?.let { pField ->
                        patientNames.add(
                            ConflictingSource(
                                documentTitle = title,
                                filePath = jsonFile.absolutePath,
                                relativePath = rel,
                                detailValue = pField.effectiveValue.trim(),
                                dateLabel = docDate
                            )
                        )
                    }

                    // Extract medicines by section
                    val medGroups = rec.fields.groupBy { it.section }
                    for ((section, fields) in medGroups) {
                        if (!section.startsWith("Medication #", ignoreCase = true) && !section.startsWith("Medicine", ignoreCase = true)) {
                            continue
                        }
                        val name = fields.firstOrNull { it.fieldKey.endsWith(".name") || it.fieldKey.endsWith(".medicine") }
                            ?.effectiveValue?.trim().orEmpty()
                        if (name.isBlank() || name == "[UNREADABLE]") continue
                        val strength = fields.firstOrNull { it.fieldKey.endsWith(".strength") }?.effectiveValue?.trim().orEmpty()
                        val freq = fields.firstOrNull { it.fieldKey.endsWith(".frequency") }?.effectiveValue?.trim().orEmpty()
                        val dosage = fields.firstOrNull { it.fieldKey.endsWith(".dosage") }?.effectiveValue?.trim().orEmpty()
                        val instr = listOf(dosage, freq).filter { it.isNotBlank() }.joinToString(" · ")
                        val norm = normalizeMedicineKey(name)
                        medMentions.add(
                            MedMention(
                                normalizedName = norm,
                                displayName = name,
                                strength = strength,
                                instruction = instr,
                                dateLabel = docDate,
                                source = ConflictingSource(
                                    documentTitle = title,
                                    filePath = jsonFile.absolutePath,
                                    relativePath = rel,
                                    detailValue = listOf(name, strength, instr).filter { it.isNotBlank() }.joinToString(" · "),
                                    dateLabel = docDate
                                )
                            )
                        )
                    }

                    // Check future / anomalous document dates (year < 1950 or > 2035)
                    val year = Regex("""\b(\d{4})\b""").find(docDate)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (year != null && (year < 1950 || year > 2035)) {
                        val id = "date_${rec.documentId}"
                        issues.add(
                            RecordIssue(
                                id = id,
                                type = IssueType.INCONSISTENT_DATE,
                                severity = IssueSeverity.MEDIUM,
                                title = "Unusual document date ($docDate)",
                                explanation = "The recorded date \"$docDate\" looks outside expected clinical years. Confirm the exact date on the original document.",
                                promptForUser = "Please check the date printed on the original document.",
                                sources = listOf(ConflictingSource(title, jsonFile.absolutePath, rel, docDate, docDate)),
                                resolution = resolutions[id]
                            )
                        )
                    }
                }
        }

        // 2. Inspect Markdown Vault medication & inbox files (excluding trash & system prompt)
        healthVaultDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .filter { file ->
                val norm = file.path.replace('\\', '/')
                !norm.contains("/04_System_Prompt/") &&
                    !norm.contains("/99_Archives/") &&
                    !norm.contains("/.vault_trash/")
            }
            .forEach { mdFile ->
                val text = try { mdFile.readText() } catch (_: Exception) { return@forEach }
                val rel = safeRelPath(healthVaultDir, mdFile)
                val title = mdFile.nameWithoutExtension.replace(Regex("^\\d+_"), "").replace('_', ' ')
                var curDate = "Vault record"

                for (rawLine in text.lines()) {
                    val line = rawLine.trim()
                    if (line.contains("Document Date:", ignoreCase = true) || line.startsWith("## ")) {
                        Regex("""\b(\d{4}-\d{2}-\d{2}|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{1,2},?\s+\d{4})\b""", RegexOption.IGNORE_CASE)
                            .find(line)?.let { curDate = it.groupValues[1] }
                    }
                    // Parse bullet medication entries like "- **Metformin 500mg:** Twice daily" or "- **Nexpro 40:** PPI — LPRD"
                    if (line.startsWith("- **") && (rel.startsWith("03_Protocols/") || rel.startsWith("00_Inbox/"))) {
                        val keyPart = line.substringAfter("- **").substringBefore(":**").substringBefore("**").trim()
                        val valPart = line.substringAfter(":**", "").trim()
                        if (keyPart.isBlank() ||
                            keyPart.equals("None recently", ignoreCase = true) ||
                            keyPart.contains("Document ID", ignoreCase = true) ||
                            keyPart.contains("Document Date", ignoreCase = true) ||
                            keyPart.contains("Recorded", ignoreCase = true) ||
                            keyPart.contains("Extraction Status", ignoreCase = true) ||
                            keyPart.contains("Verification", ignoreCase = true) ||
                            keyPart.contains("Original Source", ignoreCase = true)
                        ) continue

                        val strengthMatch = Regex("""(\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%))""", RegexOption.IGNORE_CASE)
                            .find("$keyPart $valPart")
                        val strength = strengthMatch?.groupValues?.getOrNull(1)?.replace(" ", "")?.lowercase(Locale.US).orEmpty()
                        val normMed = normalizeMedicineKey(keyPart)
                        if (normMed.length < 3) continue
                        medMentions.add(
                            MedMention(
                                normalizedName = normMed,
                                displayName = keyPart,
                                strength = strength,
                                instruction = valPart,
                                dateLabel = curDate,
                                source = ConflictingSource(
                                    documentTitle = title,
                                    filePath = mdFile.absolutePath,
                                    relativePath = rel,
                                    detailValue = "$keyPart — ${valPart.ifBlank { "No instructions" }}",
                                    dateLabel = curDate
                                )
                            )
                        )
                    }
                }
            }

        // 3. Compare medication mentions across documents
        medMentions.groupBy { it.normalizedName }.forEach { (normKey, mentions) ->
            val distinctSources = mentions.distinctBy { "${it.source.relativePath}|${it.source.detailValue}" }
            if (distinctSources.size < 2) return@forEach

            val distinctStrengths = distinctSources
                .map { normalizeStrength(it.strength) }
                .filter { it.isNotBlank() }
                .distinct()

            if (distinctStrengths.size >= 2) {
                val id = "med_strength_$normKey"
                issues.add(
                    RecordIssue(
                        id = id,
                        type = IssueType.MEDICATION_STRENGTH_CONFLICT,
                        severity = IssueSeverity.HIGH,
                        title = "${distinctSources.first().displayName}: conflicting strengths (${distinctStrengths.joinToString(" vs ")})",
                        explanation = "Multiple records list different strengths for the same medicine (${distinctStrengths.joinToString(" and ")}).",
                        promptForUser = "Please confirm with your doctor which prescription strength is currently active.",
                        sources = distinctSources.map { it.source },
                        resolution = resolutions[id]
                    )
                )
            } else {
                val distinctFiles = distinctSources.map { it.source.relativePath }.distinct()
                if (distinctFiles.size >= 2) {
                    val instrSet = distinctSources.map { it.instruction.lowercase(Locale.US).trim() }.filter { it.isNotBlank() }.distinct()
                    val isInstrConflict = instrSet.size >= 2
                    val id = if (isInstrConflict) "med_instr_$normKey" else "med_dup_$normKey"
                    issues.add(
                        RecordIssue(
                            id = id,
                            type = if (isInstrConflict) IssueType.MEDICATION_INSTRUCTION_CONFLICT else IssueType.DUPLICATE_OR_OVERLAPPING_MED,
                            severity = if (isInstrConflict) IssueSeverity.HIGH else IssueSeverity.MEDIUM,
                            title = if (isInstrConflict) {
                                "${distinctSources.first().displayName}: different instructions across records"
                            } else {
                                "${distinctSources.first().displayName}: listed across ${distinctFiles.size} documents"
                            },
                            explanation = if (isInstrConflict) {
                                "Different files describe conflicting dosing or usage instructions for ${distinctSources.first().displayName}."
                            } else {
                                "The same medicine appears in multiple Vault documents (${distinctFiles.joinToString(", ")})."
                            },
                            promptForUser = "Confirm whether one prescription replaced the other or if it is a duplicate entry.",
                            sources = distinctSources.map { it.source },
                            resolution = resolutions[id]
                        )
                    )
                }
            }
        }

        // 4. Check incompatible lab units across journeys
        val journeys = HealthJourneyEngine.collectJourneys(healthVaultDir)
        journeys.filter { it.hasIncompatibleUnits }.forEach { journey ->
            val id = "lab_unit_${journey.biomarkerKey}"
            val units = journey.points.map { it.unit }.filter { it.isNotBlank() }.distinct()
            issues.add(
                RecordIssue(
                    id = id,
                    type = IssueType.LAB_UNIT_MISMATCH,
                    severity = IssueSeverity.HIGH,
                    title = "${journey.displayName}: mixed units (${units.joinToString(" vs ")})",
                    explanation = "${journey.displayName} appears across reports with incompatible units (${units.joinToString(", ")}), so trend numbers cannot be compared directly.",
                    promptForUser = "Ask your doctor or lab to confirm the unit conversion before comparing these values.",
                    sources = journey.points.map {
                        ConflictingSource(it.sourceTitle, it.sourceFilePath, it.sourceRelativePath, "${it.rawValue} (${it.unit})", it.dateLabel)
                    },
                    resolution = resolutions[id]
                )
            )
        }

        // 5. Check inconsistent patient names across documents
        val distinctPatients = patientNames.distinctBy { it.detailValue.lowercase(Locale.US).replace(Regex("\\s+"), " ") }
        if (distinctPatients.size >= 2) {
            val id = "patient_name_mismatch"
            issues.add(
                RecordIssue(
                    id = id,
                    type = IssueType.INCONSISTENT_PATIENT_DETAIL,
                    severity = IssueSeverity.HIGH,
                    title = "Multiple patient names found (${distinctPatients.joinToString(" / ") { it.detailValue }})",
                    explanation = "Records in your Vault belong to different patient names. Confirm whether all documents belong to your profile.",
                    promptForUser = "Verify whether another family member's report was scanned into this Vault.",
                    sources = distinctPatients,
                    resolution = resolutions[id]
                )
            )
        }

        return issues.sortedWith(compareBy<RecordIssue> { it.isResolved }.thenBy { it.severity })
    }

    fun saveResolution(appFilesDir: File, resolution: IssueResolution) {
        val list = loadResolutions(appFilesDir).toMutableList()
        list.removeAll { it.issueId == resolution.issueId }
        list.add(resolution)
        val outFile = File(appFilesDir, resolutionFileName).apply { parentFile?.mkdirs() }
        outFile.writeText(jsonCodec.encodeToString(list))
    }

    fun loadResolutions(appFilesDir: File): List<IssueResolution> {
        val f = File(appFilesDir, resolutionFileName)
        if (!f.exists()) return emptyList()
        return try {
            jsonCodec.decodeFromString(f.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun normalizeMedicineKey(raw: String): String {
        val noDosage = raw.lowercase(Locale.US)
            .replace(Regex("""\b\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%)\b"""), "")
            .replace(Regex("""^(tab|cap|syp|inj|drops|ointment|gel)\.?\s+"""), "")
            .replace(Regex("""[^a-z]+"""), " ")
            .trim()
        return noDosage.split(" ").firstOrNull().orEmpty()
    }

    private fun normalizeStrength(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(" ", "")

    private fun safeRelPath(root: File, file: File): String = try {
        file.relativeTo(root).path.replace('\\', '/')
    } catch (_: Exception) {
        file.name
    }
}
