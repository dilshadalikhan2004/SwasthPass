package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier
import com.nexa.demo.docai.ExtractionValidator
import com.nexa.demo.docai.VerifiedVaultWriter
import com.nexa.demo.health.DoctorVisitAssistant
import com.nexa.demo.health.EmergencyHealthCardStore
import com.nexa.demo.health.HealthJourneyEngine
import com.nexa.demo.health.HealthRecordChecker
import com.nexa.demo.health.MedicineCompanionEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FiveCoreHealthFeaturesTest {

    @Test
    fun `health journey tracks biomarker decreases across dates and warns on incompatible units`() {
        val root = Files.createTempDirectory("hj_test").toFile()
        val vault = File(root, "health_vault").apply { mkdirs() }
        val labDir = File(vault, "01_Body_Systems").apply { mkdirs() }
        File(labDir, "00_Lab_Baselines.md").writeText(
            """
            # Lab Baselines

            ## CBC (2026-01-15)
            | Test | Result | Unit | Ref Range | Status |
            | --- | --- | --- | --- | --- |
            | Hemoglobin | 12.1 | g/dL | 13.0-17.0 | Low |

            ## CBC (2026-06-20)
            | Test | Result | Unit | Ref Range | Status |
            | --- | --- | --- | --- | --- |
            | Hemoglobin | 11.4 | g/dL | 13.0-17.0 | Low |
            | Glucose | 5.5 | mmol/L | 3.9-5.5 | Normal |

            ## Metabolic (2026-06-25)
            | Test | Result | Unit | Ref Range | Status |
            | --- | --- | --- | --- | --- |
            | Glucose | 110 | mg/dL | 70-99 | High |
            """.trimIndent()
        )

        val journeys = HealthJourneyEngine.collectJourneys(vault)
        val hb = journeys.first { it.biomarkerKey == "hemoglobin" }
        assertEquals(2, hb.points.size)
        assertEquals(HealthJourneyEngine.TrendDirection.DECREASED, hb.trendDirection)
        assertEquals(-0.7, hb.delta!!, 0.05)
        assertTrue(hb.hasOutOfRange)
        assertTrue(hb.plainLanguageExplanation.contains("12.1 g/dL"))
        assertTrue(hb.plainLanguageExplanation.contains("11.4 g/dL"))
        assertTrue(hb.plainLanguageExplanation.contains("decrease"))

        val glu = journeys.first { it.biomarkerKey == "glucose" }
        assertTrue(glu.hasIncompatibleUnits)
        assertEquals(HealthJourneyEngine.TrendDirection.INCOMPATIBLE_UNITS, glu.trendDirection)

        root.deleteRecursively()
    }

    @Test
    fun `medicine companion requires explicit user confirmation before activating schedule or reminders`() {
        val root = Files.createTempDirectory("med_comp_test").toFile()
        val vault = File(root, "health_vault").apply { mkdirs() }
        val files = File(root, "app_files").apply { mkdirs() }
        val protoDir = File(vault, "03_Protocols").apply { mkdirs() }
        File(protoDir, "Active_Medications.md").writeText(
            """
            # Active Medications
            - **Amoxicillin 500mg:** Twice daily for 5 days after food
            """.trimIndent()
        )

        val discovered = MedicineCompanionEngine.syncAndLoadMedications(vault, files)
        assertEquals(1, discovered.size)
        val item = discovered.first()
        assertEquals(MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION, item.status)
        assertFalse(item.confirmedByUser)

        // Reminders must NOT activate for unconfirmed entries
        MedicineCompanionEngine.toggleReminder(files, item.id, enabled = true)
        assertFalse(MedicineCompanionEngine.loadStoredMedications(files).first().remindersEnabled)

        // Confirm explicitly
        MedicineCompanionEngine.confirmAndSaveSchedule(
            appFilesDir = files,
            itemId = item.id,
            editedName = "Amoxicillin",
            editedStrength = "500mg",
            editedDosage = "1 capsule",
            editedFrequency = "Twice daily",
            editedDuration = "5 days",
            editedInstructions = "After food",
            enableReminders = true,
            reminderHour = 9,
            reminderMinute = 0,
            context = null
        )
        val confirmed = MedicineCompanionEngine.loadStoredMedications(files).first()
        assertEquals(MedicineCompanionEngine.MedStatus.ACTIVE, confirmed.status)
        assertTrue(confirmed.confirmedByUser)
        assertTrue(confirmed.remindersEnabled)
        assertTrue(confirmed.plainLanguageExplanation.contains("twice a day", ignoreCase = true))

        root.deleteRecursively()
    }

    @Test
    fun `record checker detects conflicting medicine strengths and patient names and stores resolution`() {
        val root = Files.createTempDirectory("checker_test").toFile()
        val vault = File(root, "health_vault").apply { mkdirs() }
        val files = File(root, "app_files").apply { mkdirs() }
        File(vault, "03_Protocols").apply { mkdirs() }
            .resolve("Rx_Jan.md").writeText("- **Metformin 500mg:** Once daily\n")
        File(vault, "00_Inbox").apply { mkdirs() }
            .resolve("Rx_Jun.md").writeText("- **Metformin 850mg:** Twice daily\n")

        // Also save two verified archives with different patient names
        val doc1 = ExtractionValidator.ValidatedDocument(
            documentId = "doc_a",
            documentTypeId = DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION.id,
            fields = listOf(
                ExtractionValidator.ExtractedField(
                    fieldKey = "patientName",
                    section = "Patient",
                    label = "Patient Name",
                    extractedValue = "Rahul Sharma",
                    originalOcrText = "Rahul Sharma",
                    documentId = "doc_a",
                    pageNumber = 1,
                    confidenceState = ExtractionValidator.FieldConfidenceState.RECOGNIZED,
                    validationStatus = ExtractionValidator.ValidationStatus.VALID,
                    verificationStatus = ExtractionValidator.VerificationStatus.USER_CONFIRMED
                )
            ),
            recognizedCount = 1,
            needsConfirmationCount = 0,
            unreadableCount = 0
        )
        val doc2 = ExtractionValidator.ValidatedDocument(
            documentId = "doc_b",
            documentTypeId = DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION.id,
            fields = listOf(
                ExtractionValidator.ExtractedField(
                    fieldKey = "patientName",
                    section = "Patient",
                    label = "Patient Name",
                    extractedValue = "Anita Sharma",
                    originalOcrText = "Anita Sharma",
                    documentId = "doc_b",
                    pageNumber = 1,
                    confidenceState = ExtractionValidator.FieldConfidenceState.RECOGNIZED,
                    validationStatus = ExtractionValidator.ValidationStatus.VALID,
                    verificationStatus = ExtractionValidator.VerificationStatus.USER_CONFIRMED
                )
            ),
            recognizedCount = 1,
            needsConfirmationCount = 0,
            unreadableCount = 0
        )
        VerifiedVaultWriter.saveVerifiedDocument(vault, doc1, DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION, emptyList())
        VerifiedVaultWriter.saveVerifiedDocument(vault, doc2, DocumentClassifier.MedicalDocumentType.GENERAL_PRESCRIPTION, emptyList())

        val issues = HealthRecordChecker.runAudit(vault, files)
        val strengthIssue = issues.firstOrNull { it.type == HealthRecordChecker.IssueType.MEDICATION_STRENGTH_CONFLICT }
        assertNotNull(strengthIssue)
        assertTrue(strengthIssue!!.sources.size >= 2)
        assertNotNull(issues.firstOrNull { it.type == HealthRecordChecker.IssueType.INCONSISTENT_PATIENT_DETAIL })

        HealthRecordChecker.saveResolution(
            files,
            HealthRecordChecker.IssueResolution(strengthIssue.id, "RESOLVED_KEEP_SECOND", "Rx_Jun.md")
        )
        val rechecked = HealthRecordChecker.runAudit(vault, files)
        assertTrue(rechecked.first { it.id == strengthIssue.id }.isResolved)

        root.deleteRecursively()
    }

    @Test
    fun `emergency card and doctor visit assistant preserve verified flags and user concerns`() {
        val root = Files.createTempDirectory("ec_visit_test").toFile()
        val vault = File(root, "health_vault").apply { mkdirs() }
        val files = File(root, "app_files").apply { mkdirs() }
        File(vault, "00_Inbox").apply { mkdirs() }.resolve("notes.md")
            .writeText("- Allergic to Penicillin\n")

        val card = EmergencyHealthCardStore.loadCard(vault, files)
        assertFalse(card.bloodGroupVerified)
        assertTrue(card.allergies.any { it.text.contains("Penicillin") && !it.verifiedByUser })

        val saved = EmergencyHealthCardStore.saveCard(
            files,
            card.copy(bloodGroup = "O+", bloodGroupVerified = true, emergencyContactPhone = "+919999999999")
        )
        assertTrue(saved.bloodGroupVerified)

        DoctorVisitAssistant.saveUserConcerns(files, listOf("Mild fatigue in evenings"))
        val prep = DoctorVisitAssistant.buildVisitPrep(vault, files, lookbackMonths = 6)
        assertTrue(prep.userConcerns.contains("Mild fatigue in evenings"))
        assertTrue(prep.allergiesAndConditions.any { it.contains("O+") && it.contains("Verified") })
        assertTrue(prep.suggestedQuestions.isNotEmpty())

        root.deleteRecursively()
    }
}
