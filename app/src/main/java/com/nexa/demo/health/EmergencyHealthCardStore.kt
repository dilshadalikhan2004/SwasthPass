package com.nexa.demo.health

import com.nexa.demo.docai.VerifiedVaultWriter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Feature 4: Emergency Health Card — stores and renders critical emergency details
 * offline from the Home screen with explicit separation between user-verified facts
 * and unverified AI-extracted suggestions.
 */
object EmergencyHealthCardStore {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    data class CardItem(
        val text: String,
        val verifiedByUser: Boolean = false,
        val sourceLabel: String = "Manual entry"
    )

    @Serializable
    data class EmergencyCardData(
        val fullName: String = "",
        val bloodGroup: String = "",
        val bloodGroupVerified: Boolean = false,
        val allergies: List<CardItem> = emptyList(),
        val currentMedicines: List<CardItem> = emptyList(),
        val medicalConditions: List<CardItem> = emptyList(),
        val emergencyContactName: String = "",
        val emergencyContactRelation: String = "",
        val emergencyContactPhone: String = "",
        val importantNotes: String = "",
        val updatedAtIso: String = ""
    )

    private const val CARD_REL_PATH = "health_data/emergency_card.json"

    fun loadCard(healthVaultDir: File, appFilesDir: File): EmergencyCardData {
        val file = File(appFilesDir, CARD_REL_PATH)
        val stored = if (file.exists()) {
            try {
                jsonCodec.decodeFromString<EmergencyCardData>(file.readText())
            } catch (_: Exception) {
                EmergencyCardData()
            }
        } else {
            EmergencyCardData()
        }
        return enrichWithVaultDrafts(stored, healthVaultDir, appFilesDir)
    }

    fun saveCard(appFilesDir: File, data: EmergencyCardData): EmergencyCardData {
        val updated = data.copy(
            updatedAtIso = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        )
        val file = File(appFilesDir, CARD_REL_PATH).apply { parentFile?.mkdirs() }
        file.writeText(jsonCodec.encodeToString(updated))
        return updated
    }

    /**
     * Merges confirmed Active Medicine Companion items cleanly and surfaces Vault/AI-extracted
     * suggestions as explicitly UNVERIFIED unless the user has verified them.
     */
    private fun enrichWithVaultDrafts(
        card: EmergencyCardData,
        healthVaultDir: File,
        appFilesDir: File
    ): EmergencyCardData {
        val meds = card.currentMedicines.toMutableList()
        val seenMedNames = meds.map { it.text.lowercase(Locale.US) }.toMutableSet()

        val medItems = MedicineCompanionEngine.syncAndLoadMedications(healthVaultDir, appFilesDir)
        medItems.filter {
            it.status == MedicineCompanionEngine.MedStatus.ACTIVE && it.confirmedByUser
        }.forEach { active ->
            val label = listOf(active.name, active.strength).filter { it.isNotBlank() }.joinToString(" ")
            if (label.isNotBlank() && seenMedNames.add(label.lowercase(Locale.US))) {
                meds.add(
                    CardItem(
                        text = label,
                        verifiedByUser = true,
                        sourceLabel = "Confirmed schedule"
                    )
                )
            }
        }

        // Surface unverified active-med suggestions from Pending items ONLY if marked unverified
        medItems.filter { it.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION }
            .take(5)
            .forEach { pending ->
                val label = listOf(pending.name, pending.strength).filter { it.isNotBlank() }.joinToString(" ")
                if (label.isNotBlank() && seenMedNames.add(label.lowercase(Locale.US))) {
                    meds.add(
                        CardItem(
                            text = label,
                            verifiedByUser = false,
                            sourceLabel = "Extracted (${pending.sourceTitle}) · Unverified"
                        )
                    )
                }
            }

        val allergies = card.allergies.toMutableList()
        val conditions = card.medicalConditions.toMutableList()
        val seenAllergy = allergies.map { it.text.lowercase(Locale.US) }.toMutableSet()
        val seenCond = conditions.map { it.text.lowercase(Locale.US) }.toMutableSet()

        if (healthVaultDir.exists()) {
            // Pull unverified allergy / diagnosis hints from Vault & verified discharge summaries
            val archivesDir = File(healthVaultDir, "99_Archives")
            if (archivesDir.exists()) {
                archivesDir.walkTopDown()
                    .filter { it.isFile && it.name == "verified_extraction.json" }
                    .forEach { jsonFile ->
                        val rec = try {
                            jsonCodec.decodeFromString<VerifiedVaultWriter.VerifiedArchiveRecord>(jsonFile.readText())
                        } catch (_: Exception) { null } ?: return@forEach
                        rec.fields.filter {
                            it.fieldKey.contains("diagnosis", true) &&
                                it.effectiveValue.isNotBlank() &&
                                it.effectiveValue != "[UNREADABLE]"
                        }.forEach { f ->
                            if (seenCond.add(f.effectiveValue.lowercase(Locale.US))) {
                                conditions.add(
                                    CardItem(
                                        text = f.effectiveValue,
                                        verifiedByUser = f.isVerifiedByUser,
                                        sourceLabel = "Discharge summary"
                                    )
                                )
                            }
                        }
                    }
            }

            // Scan markdown for allergy / diagnosis hints without marking them medically verified
            healthVaultDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
                .filter { !it.path.contains(".vault_trash") && !it.path.contains("04_System_Prompt") }
                .forEach { mdFile ->
                    val text = try { mdFile.readText() } catch (_: Exception) { "" }
                    text.lines().forEach { line ->
                        val lower = line.lowercase(Locale.US)
                        if (lower.contains("allerg") && !lower.contains("no known") && line.trim().length in 6..120) {
                            val clean = line.trim().trimStart('-', '*', ' ').replace("**", "")
                            if (seenAllergy.add(clean.lowercase(Locale.US))) {
                                allergies.add(CardItem(clean, verifiedByUser = false, sourceLabel = "${mdFile.name} · Unverified"))
                            }
                        }
                    }
                }
        }

        return card.copy(
            allergies = allergies,
            currentMedicines = meds,
            medicalConditions = conditions
        )
    }
}
