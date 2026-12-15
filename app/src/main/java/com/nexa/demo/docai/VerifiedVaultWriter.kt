package com.nexa.demo.docai

import com.nexa.demo.vault.VaultPipeline
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stage 9: Saves user-verified structured document extractions into the existing
 * Health Vault Markdown + Archive layout without breaking backward compatibility
 * or duplicating records.
 */
object VerifiedVaultWriter {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    data class VerifiedArchiveRecord(
        val documentId: String,
        val documentTypeId: String,
        val documentDate: String,
        val createdAtIso: String,
        val extractionStatus: String,
        val verificationSummary: String,
        val sourceArchivePaths: List<String>,
        val userCorrectionsCount: Int,
        val fields: List<ExtractionValidator.ExtractedField>
    )

    data class VaultSaveResult(
        val primaryVaultFile: File,
        val primaryRelativePath: String,
        val timelineFile: File?,
        val archiveMetadataFile: File,
        val archivedSourceFiles: List<File>,
        val deduplicatedSkip: Boolean
    )

    /**
     * Persists [validatedDoc] only when [ExtractionValidator.ValidatedDocument.canSaveAsVerified]
     * is satisfied. Returns null if verification requirements are incomplete.
     */
    fun saveVerifiedDocument(
        healthVaultDir: File,
        validatedDoc: ExtractionValidator.ValidatedDocument,
        docType: DocumentClassifier.MedicalDocumentType,
        sourceImagePaths: List<String>,
        now: Date = Date()
    ): VaultSaveResult? {
        if (!validatedDoc.canSaveAsVerified) return null

        val safeDocId = validatedDoc.documentId.replace(Regex("[^A-Za-z0-9_\\-]"), "_")
        val createdIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(now)
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        val docDate = extractDocumentDate(validatedDoc) ?: "Not stated"

        // 1. Archive untouched original source images into 99_Archives/<docId>/
        val archiveDir = File(healthVaultDir, "99_Archives/$safeDocId").apply {
            if (!exists()) mkdirs()
        }
        val archivedSources = mutableListOf<File>()
        val archiveRelPaths = mutableListOf<String>()
        sourceImagePaths.forEachIndexed { idx, path ->
            val src = File(path)
            if (src.exists() && src.isFile) {
                val ext = src.extension.ifBlank { "jpg" }
                val dest = File(archiveDir, "page_${idx + 1}.$ext")
                try {
                    if (!dest.exists()) {
                        src.copyTo(dest, overwrite = false)
                    }
                    archivedSources.add(dest)
                    archiveRelPaths.add("99_Archives/$safeDocId/${dest.name}")
                } catch (_: Exception) {
                }
            }
        }

        val activeFields = validatedDoc.fields.filter {
            it.verificationStatus != ExtractionValidator.VerificationStatus.USER_REJECTED &&
                it.effectiveValue.isNotBlank()
        }
        val confirmedCount = activeFields.count {
            it.verificationStatus == ExtractionValidator.VerificationStatus.USER_CONFIRMED
        }
        val correctedFields = activeFields.filter {
            it.verificationStatus == ExtractionValidator.VerificationStatus.USER_CORRECTED
        }
        val rejectedCount = validatedDoc.fields.count {
            it.verificationStatus == ExtractionValidator.VerificationStatus.USER_REJECTED
        }
        val verificationSummary =
            "USER_VERIFIED ($confirmedCount confirmed, ${correctedFields.size} edited, $rejectedCount excluded)"

        // 2. Write canonical provenance JSON into 99_Archives/<docId>/verified_extraction.json
        val archiveRecord = VerifiedArchiveRecord(
            documentId = safeDocId,
            documentTypeId = docType.id,
            documentDate = docDate,
            createdAtIso = createdIso,
            extractionStatus = "VERIFIED_EXTRACTION",
            verificationSummary = verificationSummary,
            sourceArchivePaths = archiveRelPaths,
            userCorrectionsCount = correctedFields.size,
            fields = validatedDoc.fields
        )
        val archiveJsonFile = File(archiveDir, "verified_extraction.json")
        archiveJsonFile.writeText(jsonCodec.encodeToString(archiveRecord))

        // 3. Determine primary Markdown file in existing Health Vault structure
        val primaryTarget = when (docType) {
            DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD ->
                File(healthVaultDir, "00_Inbox/verified_${safeDocId}.md")
            else ->
                File(healthVaultDir, docType.defaultVaultFolder)
        }
        primaryTarget.parentFile?.mkdirs()

        val dedupMarker = "<!-- SWASTHPASS_DOC_ID:$safeDocId -->"
        val existingPrimary = if (primaryTarget.exists()) primaryTarget.readText() else ""
        val alreadyFiled = existingPrimary.contains(dedupMarker)

        if (!alreadyFiled) {
            val sectionMd = renderVerifiedMarkdownSection(
                docId = safeDocId,
                docType = docType,
                docDate = docDate,
                createdIso = createdIso,
                verificationSummary = verificationSummary,
                activeFields = activeFields,
                correctedFields = correctedFields,
                archiveRelPaths = archiveRelPaths,
                dedupMarker = dedupMarker
            )
            if (primaryTarget.exists() && primaryTarget.readText().isNotBlank()) {
                primaryTarget.appendText("\n\n$sectionMd")
            } else {
                val heading = "# ${primaryTarget.nameWithoutExtension.replace(Regex("^\\d+_"), "").replace('_', ' ')}"
                primaryTarget.writeText("$heading\n\n$sectionMd")
            }
        }

        // 4. Append a concise dated bullet to Timeline (unless primary file IS the timeline)
        val timelineFile = if (docType != DocumentClassifier.MedicalDocumentType.DISCHARGE_SUMMARY &&
            docType != DocumentClassifier.MedicalDocumentType.MEDICAL_CERTIFICATE
        ) {
            val tl = VaultPipeline.findOrCreateTimelineFile(healthVaultDir, todayIso)
            val tlText = if (tl.exists()) tl.readText() else ""
            if (!tlText.contains(dedupMarker)) {
                val eventDate = if (docDate != "Not stated") docDate else todayIso
                val headlineBits = activeFields.take(3).joinToString("; ") { "${it.label}: ${it.effectiveValue}" }
                val bullet = "$dedupMarker\n- **$eventDate:** ${docType.displayName} (Verified) — $headlineBits"
                if (tl.exists() && tlText.isNotBlank()) {
                    tl.appendText("\n$bullet")
                } else {
                    tl.writeText("# Medical Timeline\n\n$bullet")
                }
            }
            tl
        } else {
            null
        }

        val relPrimary = try {
            primaryTarget.relativeTo(healthVaultDir).path.replace('\\', '/')
        } catch (_: Exception) {
            primaryTarget.name
        }

        return VaultSaveResult(
            primaryVaultFile = primaryTarget,
            primaryRelativePath = relPrimary,
            timelineFile = timelineFile,
            archiveMetadataFile = archiveJsonFile,
            archivedSourceFiles = archivedSources,
            deduplicatedSkip = alreadyFiled
        )
    }

    private fun extractDocumentDate(doc: ExtractionValidator.ValidatedDocument): String? {
        return doc.fields.firstOrNull {
            it.verificationStatus != ExtractionValidator.VerificationStatus.USER_REJECTED &&
                (it.fieldKey.endsWith("Date") || it.fieldKey.endsWith(".date")) &&
                it.effectiveValue.isNotBlank()
        }?.effectiveValue
    }

    private fun renderVerifiedMarkdownSection(
        docId: String,
        docType: DocumentClassifier.MedicalDocumentType,
        docDate: String,
        createdIso: String,
        verificationSummary: String,
        activeFields: List<ExtractionValidator.ExtractedField>,
        correctedFields: List<ExtractionValidator.ExtractedField>,
        archiveRelPaths: List<String>,
        dedupMarker: String
    ): String = buildString {
        append(dedupMarker).append('\n')
        append("## ${docType.displayName} ($docDate)\n\n")
        append("- **Document ID:** `$docId`\n")
        append("- **Document Date:** $docDate\n")
        append("- **Recorded:** $createdIso\n")
        append("- **Extraction Status:** VERIFIED_EXTRACTION\n")
        append("- **Verification:** $verificationSummary\n")
        if (archiveRelPaths.isNotEmpty()) {
            val links = archiveRelPaths.mapIndexed { idx, rel ->
                "[Page ${idx + 1}](../$rel)"
            }.joinToString(", ")
            append("- **Original Source:** $links\n")
        }
        append('\n')

        val grouped = activeFields.groupBy { it.section }
        for ((section, items) in grouped) {
            append("### $section\n")
            for (item in items) {
                val sourceTag = when (item.verificationStatus) {
                    ExtractionValidator.VerificationStatus.USER_CORRECTED ->
                        if (item.originalOcrText.isNotBlank()) " *(edited from scan: `${item.originalOcrText}`)*"
                        else " *(user-entered)*"
                    else -> ""
                }
                append("- **${item.label}:** ${item.effectiveValue}$sourceTag\n")
            }
            append('\n')
        }

        if (correctedFields.isNotEmpty()) {
            append("### User Corrections Log\n")
            for (c in correctedFields) {
                append("- **${c.label}:** `${c.originalOcrText}` → `${c.effectiveValue}`\n")
            }
        }
    }.trimEnd()
}
