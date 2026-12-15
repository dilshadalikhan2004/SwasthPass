package com.nexa.demo.health

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.nexa.demo.docai.VerifiedVaultWriter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * Feature 2: Medicine Companion — manages prescription discoveries from Vault & verified scans,
 * requires explicit user confirmation before activating a medication schedule, explains Rx
 * shorthand in plain language, flags inconsistencies, and schedules offline local reminders.
 *
 * Safety rules:
 * - Never auto-activates an unconfirmed extracted prescription as an active schedule.
 * - Never alters a prescribed dose or recommends stopping a medicine on its own.
 */
object MedicineCompanionEngine {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    enum class MedStatus(val label: String) {
        PENDING_CONFIRMATION("Pending Confirmation"),
        ACTIVE("Active"),
        COMPLETED("Completed"),
        DISCONTINUED("Discontinued")
    }

    @Serializable
    data class MedicationScheduleItem(
        val id: String,
        val name: String,
        val strength: String = "",
        val dosage: String = "",
        val frequency: String = "",
        val duration: String = "",
        val instructions: String = "",
        val plainLanguageExplanation: String = "",
        val prescribedDate: String = "",
        val sourceTitle: String = "",
        val sourceFilePath: String = "",
        val sourceRelativePath: String = "",
        val originalImagePath: String? = null,
        val status: MedStatus = MedStatus.PENDING_CONFIRMATION,
        val confirmedByUser: Boolean = false,
        val remindersEnabled: Boolean = false,
        val reminderHour: Int = 9,
        val reminderMinute: Int = 0,
        val inconsistencyWarning: String? = null
    )

    private const val STORE_REL_PATH = "health_data/medicine_companion.json"

    fun syncAndLoadMedications(healthVaultDir: File, appFilesDir: File): List<MedicationScheduleItem> {
        val existing = loadStoredMedications(appFilesDir).associateBy { it.id }.toMutableMap()
        val discovered = discoverCandidateMedications(healthVaultDir)

        for (candidate in discovered) {
            if (!existing.containsKey(candidate.id)) {
                existing[candidate.id] = candidate
            }
        }

        // Cross-check prescription inconsistencies via Feature 5 (HealthRecordChecker)
        val issues = HealthRecordChecker.runAudit(healthVaultDir, appFilesDir)
        val medIssues = issues.filter {
            !it.isResolved && (
                it.type == HealthRecordChecker.IssueType.MEDICATION_STRENGTH_CONFLICT ||
                    it.type == HealthRecordChecker.IssueType.MEDICATION_INSTRUCTION_CONFLICT ||
                    it.type == HealthRecordChecker.IssueType.DUPLICATE_OR_OVERLAPPING_MED
                )
        }

        val updated = existing.values.map { item ->
            val medKey = HealthRecordChecker.normalizeMedicineKey(item.name)
            val warning = medIssues.firstOrNull { issue ->
                issue.id.endsWith("_$medKey") || issue.title.lowercase(Locale.US).contains(medKey)
            }?.let { "${it.title} — ${it.promptForUser}" }

            item.copy(
                plainLanguageExplanation = item.plainLanguageExplanation.ifBlank {
                    explainPrescriptionPlainly(item.name, item.strength, item.dosage, item.frequency, item.duration, item.instructions)
                },
                inconsistencyWarning = warning
            )
        }.sortedWith(
            compareBy<MedicationScheduleItem> {
                when (it.status) {
                    MedStatus.PENDING_CONFIRMATION -> 0
                    MedStatus.ACTIVE -> 1
                    MedStatus.COMPLETED -> 2
                    MedStatus.DISCONTINUED -> 3
                }
            }.thenBy { it.name.lowercase(Locale.US) }
        )

        saveMedications(appFilesDir, updated)
        return updated
    }

    fun confirmAndSaveSchedule(
        appFilesDir: File,
        itemId: String,
        editedName: String,
        editedStrength: String,
        editedDosage: String,
        editedFrequency: String,
        editedDuration: String,
        editedInstructions: String,
        enableReminders: Boolean,
        reminderHour: Int,
        reminderMinute: Int,
        context: Context? = null
    ): List<MedicationScheduleItem> {
        val list = loadStoredMedications(appFilesDir).toMutableList()
        val idx = list.indexOfFirst { it.id == itemId }
        val plain = explainPrescriptionPlainly(
            editedName,
            editedStrength,
            editedDosage,
            editedFrequency,
            editedDuration,
            editedInstructions
        )
        val confirmed = if (idx >= 0) {
            list[idx].copy(
                name = editedName.trim(),
                strength = editedStrength.trim(),
                dosage = editedDosage.trim(),
                frequency = editedFrequency.trim(),
                duration = editedDuration.trim(),
                instructions = editedInstructions.trim(),
                plainLanguageExplanation = plain,
                status = MedStatus.ACTIVE,
                confirmedByUser = true,
                remindersEnabled = enableReminders,
                reminderHour = reminderHour.coerceIn(0, 23),
                reminderMinute = reminderMinute.coerceIn(0, 59)
            )
        } else {
            MedicationScheduleItem(
                id = itemId,
                name = editedName.trim(),
                strength = editedStrength.trim(),
                dosage = editedDosage.trim(),
                frequency = editedFrequency.trim(),
                duration = editedDuration.trim(),
                instructions = editedInstructions.trim(),
                plainLanguageExplanation = plain,
                status = MedStatus.ACTIVE,
                confirmedByUser = true,
                remindersEnabled = enableReminders,
                reminderHour = reminderHour.coerceIn(0, 23),
                reminderMinute = reminderMinute.coerceIn(0, 59)
            )
        }

        if (idx >= 0) list[idx] = confirmed else list.add(confirmed)
        saveMedications(appFilesDir, list)

        if (context != null) {
            if (confirmed.remindersEnabled) {
                scheduleDailyReminder(context, confirmed)
            } else {
                cancelReminder(context, confirmed.id)
            }
        }
        return list
    }

    fun updateStatus(
        appFilesDir: File,
        itemId: String,
        newStatus: MedStatus,
        context: Context? = null
    ): List<MedicationScheduleItem> {
        val list = loadStoredMedications(appFilesDir).toMutableList()
        val idx = list.indexOfFirst { it.id == itemId }
        if (idx >= 0) {
            val disableReminders = newStatus != MedStatus.ACTIVE
            val updated = list[idx].copy(
                status = newStatus,
                confirmedByUser = list[idx].confirmedByUser || newStatus == MedStatus.ACTIVE,
                remindersEnabled = if (disableReminders) false else list[idx].remindersEnabled
            )
            list[idx] = updated
            saveMedications(appFilesDir, list)
            if (context != null && disableReminders) {
                cancelReminder(context, updated.id)
            }
        }
        return list
    }

    fun toggleReminder(
        appFilesDir: File,
        itemId: String,
        enabled: Boolean,
        hour: Int = 9,
        minute: Int = 0,
        context: Context? = null
    ): List<MedicationScheduleItem> {
        val list = loadStoredMedications(appFilesDir).toMutableList()
        val idx = list.indexOfFirst { it.id == itemId }
        if (idx >= 0) {
            val item = list[idx]
            if (!item.confirmedByUser) return list // Never schedule reminders on unconfirmed extractions
            val updated = item.copy(
                remindersEnabled = enabled,
                reminderHour = hour.coerceIn(0, 23),
                reminderMinute = minute.coerceIn(0, 59)
            )
            list[idx] = updated
            saveMedications(appFilesDir, list)
            if (context != null) {
                if (enabled && updated.status == MedStatus.ACTIVE) {
                    scheduleDailyReminder(context, updated)
                } else {
                    cancelReminder(context, updated.id)
                }
            }
        }
        return list
    }

    fun explainPrescriptionPlainly(
        name: String,
        strength: String,
        dosage: String,
        frequency: String,
        duration: String,
        instructions: String
    ): String {
        val combined = "$dosage $frequency $instructions".lowercase(Locale.US)
        val freqMeaning = when {
            Regex("""\b(1-0-1|bd|bid|twice\s*daily)\b""").containsMatchIn(combined) ->
                "Take twice a day (typically morning and evening)"
            Regex("""\b(1-1-1|tds|tid|thrice|three\s*times)\b""").containsMatchIn(combined) ->
                "Take three times a day (morning, afternoon, and night)"
            Regex("""\b(1-0-0|od|once\s*daily|daily)\b""").containsMatchIn(combined) ->
                "Take once a day"
            Regex("""\b(0-0-1|hs|bedtime|night)\b""").containsMatchIn(combined) ->
                "Take once daily at bedtime"
            Regex("""\b(qid|four\s*times|1-1-1-1)\b""").containsMatchIn(combined) ->
                "Take four times a day"
            Regex("""\b(sos|prn|as\s*needed|when\s*needed)\b""").containsMatchIn(combined) ->
                "Take only as needed for symptoms"
            else -> frequency.ifBlank { "Follow your doctor's timing schedule" }
        }
        val mealTiming = when {
            Regex("""\b(pc|after\s*food|after\s*meals?)\b""").containsMatchIn(combined) ->
                "Take after food."
            Regex("""\b(ac|before\s*food|empty\s*stomach|before\s*meals?)\b""").containsMatchIn(combined) ->
                "Take before food / on an empty stomach."
            else -> ""
        }
        val parts = buildList {
            add("${name.trim()} ${strength.trim()}".trim())
            if (dosage.isNotBlank()) add("Dose: ${dosage.trim()}")
            add(freqMeaning)
            if (duration.isNotBlank()) add("For ${duration.trim()}")
            if (mealTiming.isNotBlank()) add(mealTiming)
            else if (instructions.isNotBlank()) add("Note: ${instructions.trim()}")
        }
        return parts.joinToString(" · ")
    }

    private fun discoverCandidateMedications(healthVaultDir: File): List<MedicationScheduleItem> {
        if (!healthVaultDir.exists()) return emptyList()
        val found = mutableListOf<MedicationScheduleItem>()

        // 1. Discover verified Rx scans from 99_Archives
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

                    val imagePath = rec.sourceArchivePaths.firstOrNull()
                        ?.let { rel -> File(healthVaultDir, rel).takeIf { it.exists() }?.absolutePath }
                    val relPath = safeRelPath(healthVaultDir, jsonFile)
                    val groups = rec.fields.groupBy { it.section }
                    groups.forEach { (section, fields) ->
                        if (!section.startsWith("Medication #", ignoreCase = true) &&
                            !section.startsWith("Medicine", ignoreCase = true)
                        ) return@forEach
                        val name = fields.firstOrNull { it.fieldKey.endsWith(".name") || it.fieldKey.endsWith(".medicine") }
                            ?.effectiveValue?.trim().orEmpty()
                        if (name.isBlank() || name == "[UNREADABLE]") return@forEach
                        val strength = fields.firstOrNull { it.fieldKey.endsWith(".strength") }?.effectiveValue.orEmpty().trim()
                        val dosage = fields.firstOrNull { it.fieldKey.endsWith(".dosage") }?.effectiveValue.orEmpty().trim()
                        val freq = fields.firstOrNull { it.fieldKey.endsWith(".frequency") }?.effectiveValue.orEmpty().trim()
                        val duration = fields.firstOrNull { it.fieldKey.endsWith(".duration") }?.effectiveValue.orEmpty().trim()
                        val instr = fields.firstOrNull { it.fieldKey.endsWith(".instructions") }?.effectiveValue.orEmpty().trim()
                        val stableId = "rx_${rec.documentId}_${HealthRecordChecker.normalizeMedicineKey(name)}"
                        found.add(
                            MedicationScheduleItem(
                                id = stableId,
                                name = name,
                                strength = strength,
                                dosage = dosage,
                                frequency = freq,
                                duration = duration,
                                instructions = instr,
                                plainLanguageExplanation = explainPrescriptionPlainly(name, strength, dosage, freq, duration, instr),
                                prescribedDate = rec.documentDate,
                                sourceTitle = "${rec.documentTypeId.replace('_', ' ')} (${rec.documentDate})",
                                sourceFilePath = jsonFile.absolutePath,
                                sourceRelativePath = relPath,
                                originalImagePath = imagePath,
                                status = MedStatus.PENDING_CONFIRMATION,
                                confirmedByUser = false
                            )
                        )
                    }
                }
        }

        // 2. Discover candidate medicines from 03_Protocols/*.md (still Pending Confirmation until confirmed!)
        val protocolsDir = File(healthVaultDir, "03_Protocols")
        if (protocolsDir.exists()) {
            protocolsDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
                .filter { !it.path.contains(".vault_trash") }
                .forEach { mdFile ->
                    val text = try { mdFile.readText() } catch (_: Exception) { return@forEach }
                    val rel = safeRelPath(healthVaultDir, mdFile)
                    for (rawLine in text.lines()) {
                        val line = rawLine.trim()
                        if (!line.startsWith("- **")) continue
                        val keyPart = line.substringAfter("- **").substringBefore(":**").substringBefore("**").trim()
                        val valPart = line.substringAfter(":**", "").trim()
                        if (keyPart.isBlank() ||
                            keyPart.equals("None recently", ignoreCase = true) ||
                            keyPart.contains("Document ", ignoreCase = true) ||
                            keyPart.contains("Recorded", ignoreCase = true) ||
                            keyPart.contains("Extraction", ignoreCase = true) ||
                            keyPart.contains("Verification", ignoreCase = true) ||
                            keyPart.contains("Original Source", ignoreCase = true)
                        ) continue

                        val strength = Regex("""(\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%))""", RegexOption.IGNORE_CASE)
                            .find("$keyPart $valPart")?.groupValues?.getOrNull(1).orEmpty()
                        val cleanName = keyPart.replace(Regex("""\b\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu|%)\b""", RegexOption.IGNORE_CASE), "").trim()
                            .ifBlank { keyPart }
                        val medKey = HealthRecordChecker.normalizeMedicineKey(cleanName)
                        if (medKey.length < 3) continue
                        val stableId = "vault_${mdFile.nameWithoutExtension}_$medKey"
                        found.add(
                            MedicationScheduleItem(
                                id = stableId,
                                name = cleanName,
                                strength = strength,
                                dosage = "",
                                frequency = "",
                                duration = "",
                                instructions = valPart,
                                plainLanguageExplanation = explainPrescriptionPlainly(cleanName, strength, "", "", "", valPart),
                                prescribedDate = "From Vault",
                                sourceTitle = mdFile.nameWithoutExtension.replace('_', ' '),
                                sourceFilePath = mdFile.absolutePath,
                                sourceRelativePath = rel,
                                status = MedStatus.PENDING_CONFIRMATION,
                                confirmedByUser = false
                            )
                        )
                    }
                }
        }
        return found
    }

    fun loadStoredMedications(appFilesDir: File): List<MedicationScheduleItem> {
        val file = File(appFilesDir, STORE_REL_PATH)
        if (!file.exists()) return emptyList()
        return try {
            jsonCodec.decodeFromString(file.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMedications(appFilesDir: File, items: List<MedicationScheduleItem>) {
        val file = File(appFilesDir, STORE_REL_PATH).apply { parentFile?.mkdirs() }
        file.writeText(jsonCodec.encodeToString(items))
    }

    fun scheduleDailyReminder(context: Context, item: MedicationScheduleItem) {
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, MedicationReminderReceiver::class.java).apply {
            putExtra(MedicationReminderReceiver.EXTRA_MED_ID, item.id)
            putExtra(MedicationReminderReceiver.EXTRA_MED_TITLE, "${item.name} ${item.strength}".trim())
            putExtra(
                MedicationReminderReceiver.EXTRA_MED_BODY,
                item.plainLanguageExplanation.ifBlank { "Scheduled medication reminder" }
            )
        }
        val reqCode = item.id.hashCode()
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, item.reminderHour)
            set(Calendar.MINUTE, item.reminderMinute)
            set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        alarmMgr.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pi
        )
    }

    fun cancelReminder(context: Context, itemId: String) {
        val alarmMgr = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, MedicationReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            itemId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmMgr.cancel(pi)
        pi.cancel()
    }

    private fun safeRelPath(root: File, file: File): String = try {
        file.relativeTo(root).path.replace('\\', '/')
    } catch (_: Exception) {
        file.name
    }
}
