package com.nexa.demo.vault

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Computes real Health Vault summaries, categories, RAG source citations,
 * and dot-matrix metrics from files stored under `health_vault/`.
 */
object VaultUiHelper {

    enum class VaultCategory {
        ALL,
        LABS,
        RX,
        NOTES
    }

    enum class DotTone {
        NEUTRAL,
        EMERALD,
        CYAN
    }

    data class DotColumn(
        val dots: Int,
        val tone: DotTone
    )

    data class VaultRecordItem(
        val file: File,
        val relativePath: String,
        val title: String,
        val category: VaultCategory,
        val folderLabel: String,
        val summary: String,
        val modifiedLabel: String,
        val lastModifiedMs: Long,
        val sizeBytes: Long,
        val isInboxOrNew: Boolean
    )

    fun categorizeRelativePath(relativePath: String, contentHint: String = ""): VaultCategory {
        val norm = relativePath.replace('\\', '/').lowercase(Locale.US)
        val lowerContent = contentHint.lowercase(Locale.US)
        return when {
            norm.startsWith("03_protocols/") -> VaultCategory.RX
            norm.startsWith("00_inbox/") && (lowerContent.contains("audio transcription") || norm.contains("audio")) ->
                VaultCategory.NOTES
            norm.startsWith("02_timeline/") || norm.startsWith("99_archives/") || norm.startsWith("05_therapy/") ->
                VaultCategory.NOTES
            norm.startsWith("01_body_systems/") || norm.startsWith("00_inbox/") ->
                VaultCategory.LABS
            else -> VaultCategory.NOTES
        }
    }

    fun formatTitleFromFile(file: File, content: String = ""): String {
        if (file.parentFile?.name == "00_Inbox") {
            val heading = content.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("#") }
                ?.trimStart('#', ' ')
                ?.trim()
            if (!heading.isNullOrBlank()) return heading
        }
        val raw = file.nameWithoutExtension
            .replace(Regex("^\\d+_"), "")
            .replace('_', ' ')
            .trim()
        return raw.ifBlank { file.name }
    }

    fun extractSummarySnippet(content: String, maxChars: Int = 110): String {
        val meaningful = content.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                    !line.startsWith("#") &&
                    !line.startsWith("---") &&
                    !line.startsWith("|---") &&
                    !line.startsWith("<details") &&
                    !line.startsWith("<!--")
            }
            .map { line ->
                line.replace(Regex("<!--.*?-->"), "")
                    .replace("**", "")
                    .replace("*", "")
                    .replace("`", "")
                    .replace("|", " · ")
                    .trim(' ', '-', '·')
                    .replace(Regex("\\s+"), " ")
            }
            .filter { it.length >= 4 }
            .take(2)
            .joinToString(" · ")

        if (meaningful.isBlank()) return "Empty markdown note"
        return if (meaningful.length > maxChars) {
            meaningful.take(maxChars - 1).trimEnd() + "…"
        } else {
            meaningful
        }
    }

    data class TrashedVaultRecord(
        val trashFile: File,
        val metaFile: File,
        val originalRelativePath: String,
        val title: String,
        val summary: String,
        val deletedAtMs: Long,
        val deletedLabel: String
    )

    private const val TRASH_DIR_NAME = ".vault_trash"
    private val trashSeq = AtomicInteger(0)

    fun getTrashDir(healthVaultDir: File): File = File(healthVaultDir, TRASH_DIR_NAME)

    fun collectVaultRecords(healthVaultDir: File): List<VaultRecordItem> {
        if (!healthVaultDir.exists()) return emptyList()
        val dateFmt = SimpleDateFormat("MMM dd, yyyy", Locale.US)

        return healthVaultDir.walkTopDown()
            .filter { file ->
                file.isFile &&
                    (file.extension.equals("md", ignoreCase = true) ||
                        file.extension.equals("txt", ignoreCase = true)) &&
                    !file.name.startsWith(".") &&
                    !file.path.contains("04_System_Prompt") &&
                    !file.path.contains("04_System_Meta") &&
                    !file.path.contains(TRASH_DIR_NAME)
            }
            .map { file ->
                val rel = file.relativeTo(healthVaultDir).path.replace('\\', '/')
                val content = try {
                    file.readText()
                } catch (_: Exception) {
                    ""
                }
                val category = categorizeRelativePath(rel, content)
                val folderLabel = rel.substringBeforeLast('/', missingDelimiterValue = "Vault")
                val modifiedMs = file.lastModified()
                VaultRecordItem(
                    file = file,
                    relativePath = rel,
                    title = formatTitleFromFile(file, content),
                    category = category,
                    folderLabel = folderLabel,
                    summary = extractSummarySnippet(content),
                    modifiedLabel = dateFmt.format(Date(modifiedMs)),
                    lastModifiedMs = modifiedMs,
                    sizeBytes = file.length(),
                    isInboxOrNew = rel.startsWith("00_Inbox/")
                )
            }
            .sortedWith(
                compareByDescending<VaultRecordItem> { it.isInboxOrNew }
                    .thenByDescending { it.lastModifiedMs }
                    .thenBy { it.relativePath }
            )
            .toList()
    }

    data class VaultPulseSummary(
        val totalRecords: Int,
        val systemsCount: Int,
        val protocolsCount: Int,
        val timelineCount: Int,
        val inboxCount: Int,
        val activeMedCount: Int,
        val latestBp: String?,
        val latestPulseBpm: String?,
        val latestRecordTitle: String?,
        val statusHeadline: String
    )

    fun computeVaultCoverageScore(records: List<VaultRecordItem>): Int {
        if (records.isEmpty()) return 0
        val nonEmpty = records.count { it.sizeBytes > 20L }
        val distinctFolders = records.map { it.folderLabel }.toSet().size
        val base = (nonEmpty * 7) + (distinctFolders * 8)
        return base.coerceIn(12, 100)
    }

    fun buildVaultPulseSummary(
        healthVaultDir: File,
        records: List<VaultRecordItem>
    ): VaultPulseSummary {
        var systemsCount = 0
        var protocolsCount = 0
        var timelineCount = 0
        var inboxCount = 0

        for (record in records) {
            val norm = record.relativePath.replace('\\', '/').lowercase(Locale.US)
            when {
                norm.startsWith("01_body_systems/") -> systemsCount++
                norm.startsWith("03_protocols/") -> protocolsCount++
                norm.startsWith("00_inbox/") -> inboxCount++
                else -> timelineCount++
            }
        }

        val medsFile = File(healthVaultDir, "03_Protocols/Active_Medications.md")
        val activeMedCount = if (medsFile.exists()) {
            try {
                medsFile.readLines().count { line ->
                    val trimmed = line.trim()
                    trimmed.startsWith("- ") &&
                        !trimmed.contains("none recently", ignoreCase = true) &&
                        !trimmed.equals("-", ignoreCase = true)
                }
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        val bpRegex = Regex("""\bBP\b[^0-9]{0,10}(\d{2,3}/\d{2,3})""", RegexOption.IGNORE_CASE)
        val pulseRegex = Regex("""\bPulse\b[^0-9]{0,10}(\d{2,3})\s*bpm""", RegexOption.IGNORE_CASE)

        var latestBp: String? = null
        var latestPulseBpm: String? = null
        val baselineCandidates = listOf(
            File(healthVaultDir, "01_Body_Systems/00_Lab_Baselines.md"),
            File(healthVaultDir, "01_Body_Systems/02_Cardiovascular_Heart.md")
        )
        for (file in baselineCandidates) {
            if (!file.exists()) continue
            val text = try {
                file.readText()
            } catch (_: Exception) {
                ""
            }
            if (latestBp == null) {
                latestBp = bpRegex.find(text)?.groupValues?.getOrNull(1)
            }
            if (latestPulseBpm == null) {
                latestPulseBpm = pulseRegex.find(text)?.groupValues?.getOrNull(1)
            }
        }

        val latestTitle = records.firstOrNull()?.title
        val parts = mutableListOf<String>()
        if (inboxCount > 0) {
            parts.add("$inboxCount pending in Inbox")
        }
        if (activeMedCount > 0) {
            parts.add("$activeMedCount active meds")
        }
        if (latestBp != null) {
            parts.add("BP $latestBp")
        }
        if (latestPulseBpm != null) {
            parts.add("$latestPulseBpm bpm")
        }
        if (parts.isEmpty() && latestTitle != null) {
            parts.add("Latest: $latestTitle")
        }

        val statusHeadline = if (parts.isNotEmpty()) {
            parts.joinToString(" · ")
        } else {
            "Scan a record or record a note to populate your vault"
        }

        return VaultPulseSummary(
            totalRecords = records.size,
            systemsCount = systemsCount,
            protocolsCount = protocolsCount,
            timelineCount = timelineCount,
            inboxCount = inboxCount,
            activeMedCount = activeMedCount,
            latestBp = latestBp,
            latestPulseBpm = latestPulseBpm,
            latestRecordTitle = latestTitle,
            statusHeadline = statusHeadline
        )
    }

    fun buildRealPillarColumns(summary: VaultPulseSummary): List<DotColumn> {
        return listOf(
            DotColumn(dots = summary.systemsCount.coerceIn(0, 7), tone = DotTone.EMERALD),
            DotColumn(dots = summary.protocolsCount.coerceIn(0, 7), tone = DotTone.EMERALD),
            DotColumn(dots = summary.timelineCount.coerceIn(0, 7), tone = DotTone.NEUTRAL),
            DotColumn(
                dots = summary.inboxCount.coerceIn(0, 7),
                tone = if (summary.inboxCount > 0) DotTone.CYAN else DotTone.NEUTRAL
            )
        )
    }

    fun buildDotMatrixColumns(records: List<VaultRecordItem>, columnCount: Int = 14): List<DotColumn> {
        val bins = IntArray(columnCount)
        val tones = Array(columnCount) { DotTone.NEUTRAL }

        if (records.isEmpty()) {
            return List(columnCount) { DotColumn(dots = 2, tone = DotTone.NEUTRAL) }
        }

        records.forEachIndexed { idx, item ->
            val col = (idx + item.relativePath.hashCode().and(0x7FFFFFFF)) % columnCount
            val weight = (1 + (item.sizeBytes / 400L).toInt()).coerceIn(1, 3)
            bins[col] = (bins[col] + weight).coerceAtMost(7)
            if (item.category == VaultCategory.LABS) {
                tones[col] = DotTone.EMERALD
            } else if (item.category == VaultCategory.NOTES && tones[col] == DotTone.NEUTRAL) {
                tones[col] = DotTone.CYAN
            }
        }

        return List(columnCount) { idx ->
            val dots = if (bins[idx] == 0) 2 + (idx % 2) else bins[idx].coerceIn(2, 7)
            DotColumn(dots = dots, tone = tones[idx])
        }
    }

    fun moveRecordToTrash(healthVaultDir: File, targetFile: File): TrashedVaultRecord? {
        if (!targetFile.exists() || !targetFile.isFile) return null
        val vaultCanonical = try {
            healthVaultDir.canonicalFile
        } catch (_: Exception) {
            healthVaultDir.absoluteFile
        }
        val targetCanonical = try {
            targetFile.canonicalFile
        } catch (_: Exception) {
            targetFile.absoluteFile
        }
        val relPath = try {
            targetCanonical.relativeTo(vaultCanonical).path.replace('\\', '/')
        } catch (_: Exception) {
            return null
        }
        if (relPath.startsWith("..") ||
            relPath.contains("04_System_Prompt") ||
            relPath.contains("04_System_Meta") ||
            relPath.contains(TRASH_DIR_NAME)
        ) {
            return null
        }

        val content = try {
            targetFile.readText()
        } catch (_: Exception) {
            ""
        }
        val title = formatTitleFromFile(targetFile, content)
        val summary = extractSummarySnippet(content)
        val deletedAtMs = System.currentTimeMillis()
        val deletedLabel = SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(deletedAtMs))

        val trashDir = getTrashDir(healthVaultDir)
        if (!trashDir.exists()) trashDir.mkdirs()

        val seq = trashSeq.incrementAndGet()
        val ext = targetFile.extension.ifBlank { "md" }
        val baseId = "${deletedAtMs}_${seq}"
        val trashFile = File(trashDir, "$baseId.$ext")
        val metaFile = File(trashDir, "$baseId.meta")

        val moved = moveFileSafely(targetFile, trashFile)
        if (!moved) return null

        val metaContent = buildString {
            append("originalPath=").append(relPath).append('\n')
            append("title=").append(title.replace('\n', ' ').replace('\r', ' ')).append('\n')
            append("summary=").append(summary.replace('\n', ' ').replace('\r', ' ')).append('\n')
            append("deletedAtMs=").append(deletedAtMs).append('\n')
        }
        metaFile.writeText(metaContent)

        return TrashedVaultRecord(
            trashFile = trashFile,
            metaFile = metaFile,
            originalRelativePath = relPath,
            title = title,
            summary = summary,
            deletedAtMs = deletedAtMs,
            deletedLabel = deletedLabel
        )
    }

    fun listTrashedRecords(healthVaultDir: File): List<TrashedVaultRecord> {
        val trashDir = getTrashDir(healthVaultDir)
        if (!trashDir.exists() || !trashDir.isDirectory) return emptyList()
        val dateFmt = SimpleDateFormat("MMM dd, HH:mm", Locale.US)

        val metaFiles = trashDir.listFiles()?.filter {
            it.isFile && it.extension.equals("meta", ignoreCase = true)
        }.orEmpty()

        val items = mutableListOf<TrashedVaultRecord>()
        for (metaFile in metaFiles) {
            val props = parseMetaFile(metaFile)
            val originalPath = props["originalPath"] ?: continue
            val baseId = metaFile.nameWithoutExtension
            val dataFile = trashDir.listFiles()?.firstOrNull {
                it.isFile &&
                    !it.extension.equals("meta", ignoreCase = true) &&
                    it.nameWithoutExtension == baseId
            } ?: continue
            val deletedAtMs = props["deletedAtMs"]?.toLongOrNull() ?: dataFile.lastModified()
            val title = props["title"]?.takeIf { it.isNotBlank() }
                ?: formatTitleFromFile(File(originalPath))
            val summary = props["summary"]?.takeIf { it.isNotBlank() } ?: "Deleted record"
            items.add(
                TrashedVaultRecord(
                    trashFile = dataFile,
                    metaFile = metaFile,
                    originalRelativePath = originalPath,
                    title = title,
                    summary = summary,
                    deletedAtMs = deletedAtMs,
                    deletedLabel = dateFmt.format(Date(deletedAtMs))
                )
            )
        }
        return items.sortedByDescending { it.deletedAtMs }
    }

    fun restoreTrashedRecord(healthVaultDir: File, trashed: TrashedVaultRecord): File? {
        if (!trashed.trashFile.exists()) return null
        val requestedDest = File(healthVaultDir, trashed.originalRelativePath)
        requestedDest.parentFile?.let { if (!it.exists()) it.mkdirs() }

        val dest = if (!requestedDest.exists()) {
            requestedDest
        } else {
            val parent = requestedDest.parentFile ?: healthVaultDir
            val baseName = requestedDest.nameWithoutExtension
            val ext = requestedDest.extension
            var candidate = File(parent, if (ext.isNotBlank()) "${baseName}_restored.$ext" else "${baseName}_restored")
            var suffix = 2
            while (candidate.exists()) {
                candidate = File(
                    parent,
                    if (ext.isNotBlank()) "${baseName}_restored_$suffix.$ext" else "${baseName}_restored_$suffix"
                )
                suffix++
            }
            candidate
        }

        if (!moveFileSafely(trashed.trashFile, dest)) return null
        trashed.metaFile.delete()
        return dest
    }

    fun permanentlyDeleteTrashedRecord(trashed: TrashedVaultRecord): Boolean {
        val dataDeleted = !trashed.trashFile.exists() || trashed.trashFile.delete()
        val metaDeleted = !trashed.metaFile.exists() || trashed.metaFile.delete()
        return dataDeleted && metaDeleted
    }

    fun emptyTrash(healthVaultDir: File): Int {
        val items = listTrashedRecords(healthVaultDir)
        var removed = 0
        for (item in items) {
            if (permanentlyDeleteTrashedRecord(item)) removed++
        }
        return removed
    }

    private fun moveFileSafely(source: File, destination: File): Boolean {
        destination.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (source.renameTo(destination)) return true
        return try {
            source.copyTo(destination, overwrite = true)
            source.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun parseMetaFile(metaFile: File): Map<String, String> {
        val map = mutableMapOf<String, String>()
        try {
            metaFile.readLines().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    map[key] = value
                }
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun extractRetrievedSources(ragText: String): List<String> {
        if (ragText.isBlank()) return emptyList()
        return Regex("^##\\s*FILE:\\s*(.+?)(?:\\s*\\(relevance=.*)?$", RegexOption.MULTILINE)
            .findAll(ragText)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
    }
}
