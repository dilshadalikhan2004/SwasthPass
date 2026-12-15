package com.nexa.demo.vault

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-Kotlin Health Vault operations: context ingestion, Stage 1-4 agentic vault
 * classification/routing/filing, inbox record saving, and markdown chunking.
 */
object VaultPipeline {

    val VAULT_ROUTES: Map<String, List<String>> = mapOf(
        "medication" to listOf("03_Protocols/Active_Medications.md"),
        "lab" to listOf("01_Body_Systems/00_Lab_Baselines.md"),
        "eye" to listOf("01_Body_Systems/01_Head_Eyes_ENT.md"),
        "cardio" to listOf("01_Body_Systems/02_Cardiovascular_Heart.md"),
        "gi" to listOf("01_Body_Systems/02_Metabolic_GI.md"),
        "ortho" to listOf("01_Body_Systems/03_Limbs_Ortho.md"),
        "skin" to listOf("01_Body_Systems/04_Skin_Derma.md"),
        "immune" to listOf("01_Body_Systems/05_Systemic_Immune.md"),
        "neuro" to listOf("01_Body_Systems/06_Neuro_Psych.md"),
        "genetics" to listOf("01_Body_Systems/07_Genetics_PGx.md"),
        "diet" to listOf("03_Protocols/Diet_Plan.md"),
        "exercise" to listOf("03_Protocols/Physio_Routine.md"),
        "inventory" to listOf("03_Protocols/Medicine_Inventory.md"),
        "visit" to listOf("02_Timeline/Medical_Timeline.md"),
        "therapy" to listOf("05_Therapy/Therapy_Log.md"),
        "insurance" to listOf("03_Protocols/Insurance_Reimbursement.md")
    )

    data class Stage1Result(
        val categories: List<String>,
        val summary: String,
        val entities: String,
        val isNotMedical: Boolean
    )

    data class VaultChunk(
        val relativePath: String,
        val chunkIndex: Int,
        val text: String
    )

    fun parseStage1(llmOutput: String): Stage1Result {
        val categoryLine = llmOutput.lines()
            .firstOrNull { it.trimStart().startsWith("CATEGORY:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()?.lowercase() ?: ""

        val summaryLine = llmOutput.lines()
            .firstOrNull { it.trimStart().startsWith("SUMMARY:", ignoreCase = true) }
            ?.substringAfter(":")?.trim() ?: ""

        val entitiesLine = llmOutput.lines()
            .firstOrNull { it.trimStart().startsWith("ENTITIES:", ignoreCase = true) }
            ?.substringAfter(":")?.trim() ?: ""

        val isNotMedical = categoryLine.contains("not_medical")
        val categories = if (isNotMedical) {
            emptyList()
        } else {
            categoryLine.split(",").map { it.trim() }.filter { it.isNotBlank() }
        }

        return Stage1Result(categories, summaryLine, entitiesLine, isNotMedical)
    }

    fun routeCategories(categories: List<String>): Set<String> {
        val routes = linkedSetOf<String>()
        for (cat in categories) {
            VAULT_ROUTES[cat]?.forEach { routes.add(it) }
        }
        return routes
    }

    fun listQueryableVaultFiles(healthVaultDir: File): List<File> {
        if (!healthVaultDir.exists()) return emptyList()
        return healthVaultDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
            .filter { !it.path.contains("04_System_Prompt") }
            .filter { !it.path.contains("04_System_Meta") }
            .filter { !it.path.contains("99_Archives") }
            .filter { !it.path.contains(".vault_trash") }
            .sortedBy { it.path }
            .toList()
    }

    fun loadFullVaultContext(healthVaultDir: File, maxChars: Int = 4500): String {
        val vaultFiles = listQueryableVaultFiles(healthVaultDir)
        if (vaultFiles.isEmpty()) return ""

        val contextBuilder = StringBuilder()
        contextBuilder.append("--- HEALTH VAULT (FULL CONTEXT) ---\n")
        var totalChars = 0

        for (file in vaultFiles) {
            if (totalChars >= maxChars) break
            val content = try {
                file.readText().trim()
            } catch (_: Exception) {
                ""
            }
            if (content.isBlank()) continue
            val relPath = file.relativeTo(healthVaultDir).path.replace('\\', '/')
            val remaining = maxChars - totalChars
            val truncated = if (content.length > remaining) {
                content.substring(0, remaining) + "\n[...truncated]"
            } else {
                content
            }
            contextBuilder.append("\n## FILE: $relPath\n")
            contextBuilder.append(truncated)
            contextBuilder.append("\n")
            totalChars += truncated.length + relPath.length + 12
        }
        contextBuilder.append("--- END HEALTH VAULT ---\n")
        return contextBuilder.toString()
    }

    fun buildRagPrompt(userQuery: String, vaultContext: String): String {
        if (vaultContext.isBlank()) return userQuery
        return """Based on the patient's complete health records below, answer their question accurately and concisely.

$vaultContext

Patient's question: $userQuery

Answer based on the health records above. If the records don't contain relevant information, say so."""
    }

    fun chunkVaultFiles(
        healthVaultDir: File,
        maxChunkChars: Int = 700
    ): List<VaultChunk> {
        val files = listQueryableVaultFiles(healthVaultDir)
        val chunks = mutableListOf<VaultChunk>()
        for (file in files) {
            val content = try {
                file.readText().trim()
            } catch (_: Exception) {
                ""
            }
            if (content.isBlank()) continue
            val relPath = file.relativeTo(healthVaultDir).path.replace('\\', '/')
            val parts = splitMarkdownIntoChunks(content, maxChunkChars)
            parts.forEachIndexed { idx, part ->
                chunks.add(VaultChunk(relPath, idx, part))
            }
        }
        return chunks
    }

    fun splitMarkdownIntoChunks(content: String, maxChunkChars: Int = 700): List<String> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= maxChunkChars) return listOf(trimmed)

        val paragraphs = trimmed.split(Regex("\n(?=##? )|\n\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (para in paragraphs) {
            if (para.length > maxChunkChars) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                var start = 0
                while (start < para.length) {
                    val end = minOf(start + maxChunkChars, para.length)
                    chunks.add(para.substring(start, end).trim())
                    start = end
                }
                continue
            }
            if (current.length + para.length + 2 > maxChunkChars && current.isNotEmpty()) {
                chunks.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(para)
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString().trim())
        }
        return chunks
    }

    fun saveInboxRecord(
        healthVaultDir: File,
        content: String,
        date: Date = Date()
    ): File {
        val inboxDir = File(healthVaultDir, "00_Inbox")
        if (!inboxDir.exists()) {
            inboxDir.mkdirs()
        }
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(date)
        var candidate = File(inboxDir, "health_record_$timestamp.md")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(inboxDir, "health_record_${timestamp}_$suffix.md")
            suffix++
        }
        candidate.writeText(content)
        return candidate
    }

    fun findOrCreateTimelineFile(healthVaultDir: File, today: String): File {
        val year = today.take(4)
        val timelineDir = File(healthVaultDir, "02_Timeline")
        if (!timelineDir.exists()) timelineDir.mkdirs()

        val existing = timelineDir.listFiles()?.firstOrNull {
            it.isFile && it.name.contains(year) && it.extension.equals("md", ignoreCase = true)
        }
        if (existing != null) return existing

        val generic = File(timelineDir, "Medical_Timeline.md")
        if (generic.exists()) return generic

        val newFile = File(timelineDir, "${year}_Health_Timeline.md")
        newFile.writeText("# $year Health Timeline\n")
        return newFile
    }
}
