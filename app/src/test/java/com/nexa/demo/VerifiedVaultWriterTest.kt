package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier.MedicalDocumentType
import com.nexa.demo.docai.ExtractionValidator.ExtractedField
import com.nexa.demo.docai.ExtractionValidator.FieldConfidenceState
import com.nexa.demo.docai.ExtractionValidator.SourceBoxRef
import com.nexa.demo.docai.ExtractionValidator.ValidatedDocument
import com.nexa.demo.docai.ExtractionValidator.ValidationStatus
import com.nexa.demo.docai.ExtractionValidator.VerificationStatus
import com.nexa.demo.docai.VerifiedVaultWriter
import com.nexa.demo.vault.VaultPipeline
import com.nexa.demo.vault.VaultUiHelper
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VerifiedVaultWriterTest {

    @Test
    fun `verified vault writer refuses unverified documents and preserves full provenance when verified`() {
        val vault = Files.createTempDirectory("vault_stage9_test").toFile()
        File(vault, "01_Body_Systems").mkdirs()
        File(vault, "02_Timeline").mkdirs()

        // Existing legacy record that must remain untouched
        val eyeFile = File(vault, "01_Body_Systems/01_Head_Eyes_ENT.md")
        eyeFile.writeText("# Head, Eyes & ENT\n\n- **History:** Baseline 2025")

        val sourceImg = File.createTempFile("scan_src_", ".jpg")
        sourceImg.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))

        val unverifiedDoc = ValidatedDocument(
            documentId = "doc_eye_99",
            documentTypeId = MedicalDocumentType.EYE_PRESCRIPTION.id,
            fields = listOf(
                ExtractedField(
                    fieldKey = "eye.examDate",
                    section = "Header",
                    label = "Examination Date",
                    extractedValue = "2026-04-12",
                    originalOcrText = "2026-04-12",
                    documentId = "doc_eye_99",
                    pageNumber = 1,
                    confidenceState = FieldConfidenceState.RECOGNIZED,
                    validationStatus = ValidationStatus.VALID,
                    verificationStatus = VerificationStatus.UNVERIFIED
                )
            ),
            recognizedCount = 1,
            needsConfirmationCount = 0,
            unreadableCount = 0
        )

        // Must refuse unverified document
        assertNull(
            VerifiedVaultWriter.saveVerifiedDocument(
                vault,
                unverifiedDoc,
                MedicalDocumentType.EYE_PRESCRIPTION,
                listOf(sourceImg.absolutePath)
            )
        )

        // User confirms date and corrects OD SPH
        val verifiedDoc = unverifiedDoc.copy(
            fields = listOf(
                unverifiedDoc.fields[0].copy(verificationStatus = VerificationStatus.USER_CONFIRMED),
                ExtractedField(
                    fieldKey = "eye.new.od.sph",
                    section = "New Rx · OD",
                    label = "SPH",
                    extractedValue = "1.25",
                    originalOcrText = "-1.25",
                    documentId = "doc_eye_99",
                    pageNumber = 1,
                    sourceBbox = SourceBoxRef(10f, 20f, 30f, 15f),
                    modelConfidence = 0.91f,
                    confidenceState = FieldConfidenceState.NEEDS_CONFIRMATION,
                    validationStatus = ValidationStatus.SIGN_OR_DECIMAL_MISMATCH,
                    verificationStatus = VerificationStatus.USER_CORRECTED,
                    correctedValue = "-1.25"
                )
            )
        )

        val firstSave = VerifiedVaultWriter.saveVerifiedDocument(
            vault,
            verifiedDoc,
            MedicalDocumentType.EYE_PRESCRIPTION,
            listOf(sourceImg.absolutePath)
        )
        assertNotNull(firstSave)
        assertFalse(firstSave!!.deduplicatedSkip)
        assertEquals("01_Body_Systems/01_Head_Eyes_ENT.md", firstSave.primaryRelativePath)
        assertTrue(firstSave.archiveMetadataFile.exists())
        assertEquals(1, firstSave.archivedSourceFiles.size)
        assertTrue(firstSave.archivedSourceFiles[0].exists())

        val eyeContent = eyeFile.readText()
        assertTrue(eyeContent.contains("Baseline 2025")) // existing content preserved
        assertTrue(eyeContent.contains("-1.25"))         // corrected value saved
        assertTrue(eyeContent.contains("User Corrections Log"))
        assertTrue(eyeContent.contains("VERIFIED_EXTRACTION"))

        val archiveJson = firstSave.archiveMetadataFile.readText()
        assertTrue(archiveJson.contains("\"originalOcrText\": \"-1.25\""))
        assertTrue(archiveJson.contains("\"correctedValue\": \"-1.25\""))
        assertTrue(archiveJson.contains("99_Archives/doc_eye_99/page_1.jpg"))

        // Idempotent re-save does not duplicate entries
        val secondSave = VerifiedVaultWriter.saveVerifiedDocument(
            vault,
            verifiedDoc,
            MedicalDocumentType.EYE_PRESCRIPTION,
            listOf(sourceImg.absolutePath)
        )
        assertTrue(secondSave!!.deduplicatedSkip)
        assertEquals(1, Regex("SWASTHPASS_DOC_ID:doc_eye_99").findAll(eyeFile.readText()).count())

        // RAG context includes verified markdown cleanly while excluding raw archive JSON
        val rag = VaultPipeline.loadFullVaultContext(vault)
        assertTrue(rag.contains("-1.25"))
        assertFalse(rag.contains("verified_extraction.json"))

        // Vault UI helper continues working cleanly with backward compatibility
        val records = VaultUiHelper.collectVaultRecords(vault)
        assertTrue(records.any { it.relativePath == "01_Body_Systems/01_Head_Eyes_ENT.md" })

        sourceImg.delete()
        vault.deleteRecursively()
    }
}
