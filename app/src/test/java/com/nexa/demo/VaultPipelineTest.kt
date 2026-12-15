package com.nexa.demo

import com.nexa.demo.pipeline.PipelineRouter
import com.nexa.demo.vault.SemanticVaultIndex
import com.nexa.demo.vault.VaultPipeline
import com.nexa.demo.vault.VaultUiHelper
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Date

class VaultPipelineTest {

    @Test
    fun `stage1 - parses single category correctly`() {
        val llmOutput = """
            CATEGORY: medication
            SUMMARY: New antibiotic prescription for sinus infection
            ENTITIES: Amoxicillin 500mg, 3x daily, 7 days
        """.trimIndent()

        val result = VaultPipeline.parseStage1(llmOutput)
        assertEquals(listOf("medication"), result.categories)
        assertEquals("New antibiotic prescription for sinus infection", result.summary)
        assertFalse(result.isNotMedical)
    }

    @Test
    fun `stage1 - parses multi-category correctly`() {
        val llmOutput = """
            CATEGORY: medication,visit
            SUMMARY: Doctor visit, prescribed Amoxicillin for sinus infection
            ENTITIES: Amoxicillin 500mg, Dr. Santos, sinus infection
        """.trimIndent()

        val result = VaultPipeline.parseStage1(llmOutput)
        assertTrue(result.categories.contains("medication"))
        assertTrue(result.categories.contains("visit"))
        assertEquals(2, result.categories.size)
    }

    @Test
    fun `stage1 - not_medical returns isNotMedical true with empty categories`() {
        val llmOutput = """
            CATEGORY: not_medical
            SUMMARY: Non-medical content
            ENTITIES: none
        """.trimIndent()

        val result = VaultPipeline.parseStage1(llmOutput)
        assertTrue(result.isNotMedical)
        assertTrue(result.categories.isEmpty())
    }

    @Test
    fun `stage1 - handles mixed case and extra whitespace`() {
        val llmOutput = """
            CATEGORY:   LAB, CARDIO
            SUMMARY:   Lipid panel results
            ENTITIES:   LDL 130, HDL 55, Triglycerides 140
        """.trimIndent()

        val result = VaultPipeline.parseStage1(llmOutput)
        assertTrue(result.categories.contains("lab"))
        assertTrue(result.categories.contains("cardio"))
    }

    @Test
    fun `stage1 - handles malformed output gracefully`() {
        val llmOutput = "Here are the lab results from today blah blah no format at all"
        val result = VaultPipeline.parseStage1(llmOutput)
        assertTrue(result.categories.isEmpty() || result.isNotMedical)
    }

    @Test
    fun `stage2 - all 16 categories have routes`() {
        for (cat in VaultPipeline.VAULT_ROUTES.keys) {
            val routes = VaultPipeline.routeCategories(listOf(cat))
            assertTrue("No route for category: $cat", routes.isNotEmpty())
        }
    }

    @Test
    fun `stage2 - unknown category produces empty routes`() {
        val routes = VaultPipeline.routeCategories(listOf("unknown_garbage_category"))
        assertTrue(routes.isEmpty())
    }

    @Test
    fun `vault context - excludes system prompt and archives while including scanned inbox records`() {
        val tmpVault = Files.createTempDirectory("vault_ctx_test").toFile()
        File(tmpVault, "01_Body_Systems").mkdirs()
        File(tmpVault, "00_Inbox").mkdirs()
        File(tmpVault, "04_System_Prompt").mkdirs()
        File(tmpVault, "99_Archives").mkdirs()

        File(tmpVault, "01_Body_Systems/01_Head_Eyes_ENT.md").writeText("OD -1.00 / OS -0.75")
        File(tmpVault, "00_Inbox/health_record_2026-04-01_10-00-00.md").writeText("Scanned Rx: Amoxicillin 500mg")
        File(tmpVault, "04_System_Prompt/hk_system_prompt.md").writeText("SECRET SYSTEM PROMPT")
        File(tmpVault, "99_Archives/old.md").writeText("ARCHIVED RECORD")

        val context = VaultPipeline.loadFullVaultContext(tmpVault)
        assertTrue(context.contains("OD -1.00 / OS -0.75"))
        assertTrue(context.contains("Amoxicillin 500mg"))
        assertFalse(context.contains("SECRET SYSTEM PROMPT"))
        assertFalse(context.contains("ARCHIVED RECORD"))

        tmpVault.deleteRecursively()
    }

    @Test
    fun `inbox - saves record to 00_Inbox with unique timestamped filename`() {
        val tmpVault = Files.createTempDirectory("vault_inbox_test").toFile()
        val now = Date()
        val f1 = VaultPipeline.saveInboxRecord(tmpVault, "Record 1", now)
        val f2 = VaultPipeline.saveInboxRecord(tmpVault, "Record 2", now)

        assertTrue(f1.exists())
        assertTrue(f2.exists())
        assertNotEquals(f1.name, f2.name)
        assertEquals("Record 1", f1.readText())
        assertEquals("Record 2", f2.readText())

        tmpVault.deleteRecursively()
    }

    @Test
    fun `timeline - finds or creates current year timeline file`() {
        val tmpVault = Files.createTempDirectory("vault_timeline_test").toFile()
        val file = VaultPipeline.findOrCreateTimelineFile(tmpVault, "2026-12-13")
        assertTrue(file.exists())
        assertTrue(file.name.contains("2026"))
        tmpVault.deleteRecursively()
    }

    @Test
    fun `chunking - splits large markdown into bounded chunks`() {
        val longText = (1..20).joinToString("\n\n") { idx ->
            "## Section $idx\n" + "Clinical observation value $idx. ".repeat(10)
        }
        val chunks = VaultPipeline.splitMarkdownIntoChunks(longText, maxChunkChars = 500)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 500 })
    }

    @Test
    fun `cosine similarity - computes exact, orthogonal, and mismatched vectors`() {
        val identical = SemanticVaultIndex.cosineSimilarity(floatArrayOf(1f, 2f, 3f), floatArrayOf(1f, 2f, 3f))
        assertEquals(1.0, identical, 1e-6)

        val orthogonal = SemanticVaultIndex.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        assertEquals(0.0, orthogonal, 1e-6)

        val mismatch = SemanticVaultIndex.cosineSimilarity(floatArrayOf(1f, 2f), floatArrayOf(1f))
        assertEquals(0.0, mismatch, 1e-6)
    }

    @Test
    fun `smart router - routes text, ocr, voice, vision, and redirects accurately`() {
        val fullCaps = PipelineRouter.LoadedCapabilities(
            hasGemma = true,
            hasOcr = true,
            hasVlm = true,
            hasAsr = true,
            hasEmbedder = true
        )

        assertEquals(
            PipelineRouter.Route.TEXT_LLM_RAG,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = false, userText = "List my active medications", caps = fullCaps)
        )
        assertEquals(
            PipelineRouter.Route.IMAGE_OCR_TO_LLM,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = true, userText = "Extract all text from this prescription", caps = fullCaps)
        )
        assertEquals(
            PipelineRouter.Route.IMAGE_VLM_VISION,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = true, userText = "Describe this skin rash photo", caps = fullCaps)
        )
        assertEquals(
            PipelineRouter.Route.AUDIO_ASR_TO_LLM,
            PipelineRouter.resolveRoute(hasAudio = true, hasImages = false, userText = "", caps = fullCaps)
        )

        val vlmOnly = PipelineRouter.LoadedCapabilities(hasVlm = true)
        assertEquals(
            PipelineRouter.Route.TEXT_VLM_REDIRECT_TO_LLM,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = false, userText = "What is my eye Rx?", caps = vlmOnly)
        )

        val noModels = PipelineRouter.LoadedCapabilities()
        assertEquals(
            PipelineRouter.Route.TEXT_PRELOADED_VAULT_FALLBACK,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = false, userText = "What is my eye Rx?", caps = noModels)
        )
        assertEquals(
            PipelineRouter.Route.IMAGE_MOCK_SCAN_DEMO,
            PipelineRouter.resolveRoute(hasAudio = false, hasImages = true, userText = "", caps = noModels)
        )
    }

    @Test
    fun `vault ui helper - categorizes real folders, extracts citations, and builds dot columns`() {
        assertEquals(VaultUiHelper.VaultCategory.RX, VaultUiHelper.categorizeRelativePath("03_Protocols/Active_Medications.md"))
        assertEquals(VaultUiHelper.VaultCategory.LABS, VaultUiHelper.categorizeRelativePath("01_Body_Systems/00_Lab_Baselines.md"))
        assertEquals(VaultUiHelper.VaultCategory.NOTES, VaultUiHelper.categorizeRelativePath("02_Timeline/Medical_Timeline.md"))
        assertEquals(
            VaultUiHelper.VaultCategory.NOTES,
            VaultUiHelper.categorizeRelativePath("00_Inbox/scan_123.md", "## Audio Transcription\nVitamin D")
        )

        val ragSample = """
            --- HEALTH VAULT (SEMANTIC RETRIEVAL) ---
            ## FILE: 01_Body_Systems/00_Lab_Baselines.md (relevance=0.91)
            Hemoglobin 12.8
            ## FILE: 03_Protocols/Active_Medications.md
            Vitamin D3 2000 IU
        """.trimIndent()
        assertEquals(
            listOf("01_Body_Systems/00_Lab_Baselines.md", "03_Protocols/Active_Medications.md"),
            VaultUiHelper.extractRetrievedSources(ragSample)
        )

        val vault = Files.createTempDirectory("vault_ui_test").toFile()
        File(vault, "01_Body_Systems").mkdirs()
        File(vault, "03_Protocols").mkdirs()
        File(vault, "01_Body_Systems/00_Lab_Baselines.md").writeText("# Lab Baselines\nVitamin D: 18 ng/mL")
        File(vault, "03_Protocols/Active_Medications.md").writeText("# Active Meds\nVitamin D3 2000 IU daily")

        val records = VaultUiHelper.collectVaultRecords(vault)
        assertEquals(2, records.size)
        assertTrue(VaultUiHelper.computeVaultCoverageScore(records) > 0)
        assertEquals(14, VaultUiHelper.buildDotMatrixColumns(records).size)

        val summary = VaultUiHelper.buildVaultPulseSummary(vault, records)
        assertEquals(2, summary.totalRecords)
        assertEquals(1, summary.systemsCount)
        assertEquals(1, summary.protocolsCount)
        assertEquals(0, summary.timelineCount)
        assertEquals(0, summary.inboxCount)
        val pillarCols = VaultUiHelper.buildRealPillarColumns(summary)
        assertEquals(4, pillarCols.size)
        assertEquals(1, pillarCols[0].dots)
        assertEquals(1, pillarCols[1].dots)
        assertEquals(0, pillarCols[2].dots)
        assertEquals(0, pillarCols[3].dots)

        vault.deleteRecursively()
    }

    @Test
    fun `vault pulse summary - extracts real vitals, active meds, and inbox counts`() {
        val vault = Files.createTempDirectory("vault_pulse_real_test").toFile()
        File(vault, "00_Inbox").mkdirs()
        File(vault, "01_Body_Systems").mkdirs()
        File(vault, "02_Timeline").mkdirs()
        File(vault, "03_Protocols").mkdirs()

        File(vault, "01_Body_Systems/00_Lab_Baselines.md").writeText(
            "| **BP** | 128/79 | <130/80 | Normal |\n| **Pulse** | 82 bpm | 60-100 | Normal |"
        )
        File(vault, "03_Protocols/Active_Medications.md").writeText(
            "# Active Medications\n- **Omega-3:** 1 Softgel\n- **Nexpro 40:** PPI\n- **None recently**\n"
        )
        File(vault, "02_Timeline/Medical_Timeline.md").writeText("# Medical Timeline\n- **Feb 16:** Annual physical")
        File(vault, "00_Inbox/health_record_1.md").writeText("# Scanned Rx\nAmoxicillin 500mg")

        val records = VaultUiHelper.collectVaultRecords(vault)
        val summary = VaultUiHelper.buildVaultPulseSummary(vault, records)

        assertEquals(4, summary.totalRecords)
        assertEquals(1, summary.systemsCount)
        assertEquals(1, summary.protocolsCount)
        assertEquals(1, summary.timelineCount)
        assertEquals(1, summary.inboxCount)
        assertEquals(2, summary.activeMedCount)
        assertEquals("128/79", summary.latestBp)
        assertEquals("82", summary.latestPulseBpm)
        assertTrue(summary.statusHeadline.contains("1 pending in Inbox"))
        assertTrue(summary.statusHeadline.contains("2 active meds"))
        assertTrue(summary.statusHeadline.contains("BP 128/79"))
        assertTrue(summary.statusHeadline.contains("82 bpm"))

        val cols = VaultUiHelper.buildRealPillarColumns(summary)
        assertEquals(listOf(1, 1, 1, 1), cols.map { it.dots })
        assertEquals(VaultUiHelper.DotTone.CYAN, cols[3].tone)

        vault.deleteRecursively()
    }

    @Test
    fun `vault trash - moves record to trash, excludes from vault and RAG, and restores safely`() {
        val vault = Files.createTempDirectory("vault_trash_test").toFile()
        File(vault, "01_Body_Systems").mkdirs()
        File(vault, "00_Inbox").mkdirs()

        val labFile = File(vault, "01_Body_Systems/00_Lab_Baselines.md")
        labFile.writeText("# Lab Baselines\nHemoglobin: 14.7")
        val inboxFile = File(vault, "00_Inbox/scan_1.md")
        inboxFile.writeText("# Scanned Rx\nVitamin D3 2000 IU")

        // Delete labFile -> moved to .vault_trash
        val trashedLab = VaultUiHelper.moveRecordToTrash(vault, labFile)
        assertNotNull(trashedLab)
        assertFalse(labFile.exists())
        assertTrue(trashedLab!!.trashFile.exists())
        assertEquals("01_Body_Systems/00_Lab_Baselines.md", trashedLab.originalRelativePath)

        // Excluded from active vault records and queryable RAG context
        val activeAfterDelete = VaultUiHelper.collectVaultRecords(vault)
        assertEquals(1, activeAfterDelete.size)
        assertEquals("00_Inbox/scan_1.md", activeAfterDelete.first().relativePath)
        val ragContext = VaultPipeline.loadFullVaultContext(vault)
        assertFalse(ragContext.contains("Hemoglobin: 14.7"))
        assertTrue(ragContext.contains("Vitamin D3 2000 IU"))

        // Listed in Recently Deleted
        val trashedList = VaultUiHelper.listTrashedRecords(vault)
        assertEquals(1, trashedList.size)
        assertEquals("Lab Baselines", trashedList.first().title)

        // Restore -> returns to exact original path
        val restored = VaultUiHelper.restoreTrashedRecord(vault, trashedList.first())
        assertNotNull(restored)
        assertEquals(labFile.canonicalPath, restored!!.canonicalPath)
        assertTrue(labFile.exists())
        assertTrue(VaultUiHelper.listTrashedRecords(vault).isEmpty())
        assertEquals(2, VaultUiHelper.collectVaultRecords(vault).size)

        // Restore collision safety: delete inboxFile, recreate same path, then restore -> non-clobbering name
        val trashedInbox = VaultUiHelper.moveRecordToTrash(vault, inboxFile)!!
        inboxFile.writeText("# Newer Scan\nFresh entry")
        val restoredCollision = VaultUiHelper.restoreTrashedRecord(vault, trashedInbox)
        assertNotNull(restoredCollision)
        assertTrue(restoredCollision!!.name.contains("scan_1_restored"))
        assertEquals("# Newer Scan\nFresh entry", inboxFile.readText())
        assertTrue(restoredCollision.readText().contains("Vitamin D3 2000 IU"))

        // Permanent delete & empty trash
        val trashedAgain = VaultUiHelper.moveRecordToTrash(vault, restoredCollision)!!
        assertEquals(1, VaultUiHelper.listTrashedRecords(vault).size)
        assertTrue(VaultUiHelper.permanentlyDeleteTrashedRecord(trashedAgain))
        assertTrue(VaultUiHelper.listTrashedRecords(vault).isEmpty())

        VaultUiHelper.moveRecordToTrash(vault, labFile)
        assertEquals(1, VaultUiHelper.emptyTrash(vault))
        assertTrue(VaultUiHelper.listTrashedRecords(vault).isEmpty())

        vault.deleteRecursively()
    }
}
