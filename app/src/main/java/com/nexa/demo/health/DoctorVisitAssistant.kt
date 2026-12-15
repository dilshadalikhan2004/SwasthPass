package com.nexa.demo.health

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Feature 3: Doctor Visit Assistant — compiles a configurable pre-appointment clinical brief
 * (recent labs & trends, current medicines, allergies, symptoms/notes, suggested doctor
 * questions, and user concerns), supports full review before sharing, and generates a
 * clean offline PDF via Android's built-in PdfDocument API.
 */
object DoctorVisitAssistant {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Serializable
    data class VisitPrepData(
        val lookbackMonths: Int = 6,
        val generatedDateLabel: String = "",
        val patientHeader: String = "",
        val historySummary: String = "",
        val recentLabHighlights: List<String> = emptyList(),
        val currentMedicines: List<String> = emptyList(),
        val allergiesAndConditions: List<String> = emptyList(),
        val conflictAlerts: List<String> = emptyList(),
        val suggestedQuestions: List<String> = emptyList(),
        val userConcerns: List<String> = emptyList()
    )

    private const val CONCERNS_REL_PATH = "health_data/visit_concerns.json"

    fun buildVisitPrep(
        healthVaultDir: File,
        appFilesDir: File,
        lookbackMonths: Int = 6
    ): VisitPrepData {
        val nowMs = System.currentTimeMillis()
        val cutoffMs = if (lookbackMonths > 0) {
            nowMs - lookbackMonths.toLong() * 30L * 24L * 60L * 60L * 1000L
        } else {
            0L
        }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

        val journeys = HealthJourneyEngine.collectJourneys(healthVaultDir)
        val filteredJourneys = journeys.filter { journey ->
            cutoffMs == 0L || journey.points.any { it.sortTimestampMs >= cutoffMs }
        }.ifEmpty { journeys }

        val meds = MedicineCompanionEngine.syncAndLoadMedications(healthVaultDir, appFilesDir)
        val emergencyCard = EmergencyHealthCardStore.loadCard(healthVaultDir, appFilesDir)
        val issues = HealthRecordChecker.runAudit(healthVaultDir, appFilesDir).filter { !it.isResolved }

        val labHighlights = mutableListOf<String>()
        filteredJourneys.take(10).forEach { j ->
            val p = j.latestPoint
            val flagTag = when (p.rangeStatus) {
                HealthJourneyEngine.RangeStatus.LOW -> " [LOW vs ${p.referenceRange}]"
                HealthJourneyEngine.RangeStatus.HIGH -> " [HIGH vs ${p.referenceRange}]"
                HealthJourneyEngine.RangeStatus.ABNORMAL_FLAGGED -> " [ABNORMAL]"
                else -> ""
            }
            val trendTag = when (j.trendDirection) {
                HealthJourneyEngine.TrendDirection.INCREASED -> " (↑ from ${j.previousPoint?.rawValue})"
                HealthJourneyEngine.TrendDirection.DECREASED -> " (↓ from ${j.previousPoint?.rawValue})"
                HealthJourneyEngine.TrendDirection.INCOMPATIBLE_UNITS -> " (units vary)"
                else -> ""
            }
            labHighlights.add("${j.displayName}: ${p.rawValue} (${p.dateLabel})$flagTag$trendTag — ${p.sourceRelativePath}")
        }

        val medLines = meds.filter {
            it.status == MedicineCompanionEngine.MedStatus.ACTIVE ||
                it.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION
        }.map { m ->
            val verifyTag = if (m.confirmedByUser) "Confirmed" else "Unconfirmed extraction"
            val details = listOf(m.strength, m.frequency, m.duration, m.instructions)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            "${m.name}${if (details.isNotBlank()) " ($details)" else ""} [$verifyTag]"
        }

        val allergyCondLines = buildList {
            if (emergencyCard.bloodGroup.isNotBlank()) {
                val tag = if (emergencyCard.bloodGroupVerified) "Verified" else "Unverified"
                add("Blood Group: ${emergencyCard.bloodGroup} ($tag)")
            }
            emergencyCard.allergies.forEach {
                add("Allergy: ${it.text} (${if (it.verifiedByUser) "Verified" else "Unverified"})")
            }
            emergencyCard.medicalConditions.forEach {
                add("Condition: ${it.text} (${if (it.verifiedByUser) "Verified" else "Unverified"})")
            }
        }

        val conflictLines = issues.map { "${it.type.label}: ${it.title}" }

        val questions = generateQuestions(filteredJourneys, meds, issues)
        val concerns = loadUserConcerns(appFilesDir)

        val windowLabel = if (lookbackMonths > 0) "last $lookbackMonths months" else "all recorded history"
        val summary = buildString {
            append("On-device clinical summary covering $windowLabel as of $today. ")
            append("Includes ${filteredJourneys.size} tracked biomarker series, ")
            append("${meds.count { it.status == MedicineCompanionEngine.MedStatus.ACTIVE }} confirmed active medicines ")
            append("(${meds.count { it.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION }} pending review), ")
            append("and ${issues.size} flagged record inconsistencies.")
        }

        return VisitPrepData(
            lookbackMonths = lookbackMonths,
            generatedDateLabel = today,
            patientHeader = emergencyCard.fullName.ifBlank { "Patient Health Summary" },
            historySummary = summary,
            recentLabHighlights = labHighlights,
            currentMedicines = medLines,
            allergiesAndConditions = allergyCondLines,
            conflictAlerts = conflictLines,
            suggestedQuestions = questions,
            userConcerns = concerns
        )
    }

    private fun generateQuestions(
        journeys: List<HealthJourneyEngine.BiomarkerJourney>,
        meds: List<MedicineCompanionEngine.MedicationScheduleItem>,
        issues: List<HealthRecordChecker.RecordIssue>
    ): List<String> {
        val qs = linkedSetOf<String>()
        journeys.filter { it.hasOutOfRange }.take(3).forEach { j ->
            qs.add("My ${j.displayName} was ${j.latestPoint.rawValue} (${j.latestPoint.dateLabel}), which is outside reference (${j.latestPoint.referenceRange.ifBlank { "flagged" }}). What should we monitor or adjust?")
        }
        journeys.filter {
            !it.hasOutOfRange && (it.trendDirection == HealthJourneyEngine.TrendDirection.INCREASED || it.trendDirection == HealthJourneyEngine.TrendDirection.DECREASED)
        }.take(2).forEach { j ->
            val dir = if (j.trendDirection == HealthJourneyEngine.TrendDirection.INCREASED) "increased" else "decreased"
            qs.add("My ${j.displayName} $dir from ${j.previousPoint?.rawValue} to ${j.latestPoint.rawValue}. Is this trend expected?")
        }
        if (meds.any { it.status == MedicineCompanionEngine.MedStatus.ACTIVE }) {
            qs.add("Should I continue all my current active medications at the same dose and timing?")
        }
        issues.take(2).forEach { issue ->
            qs.add("Could you clarify this record difference: ${issue.title}?")
        }
        if (qs.isEmpty()) {
            qs.add("Are there any routine screening tests or follow-up labs recommended before my next visit?")
        }
        return qs.toList().take(6)
    }

    fun loadUserConcerns(appFilesDir: File): List<String> {
        val file = File(appFilesDir, CONCERNS_REL_PATH)
        if (!file.exists()) return emptyList()
        return try {
            jsonCodec.decodeFromString(file.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveUserConcerns(appFilesDir: File, concerns: List<String>) {
        val file = File(appFilesDir, CONCERNS_REL_PATH).apply { parentFile?.mkdirs() }
        file.writeText(jsonCodec.encodeToString(concerns.map { it.trim() }.filter { it.isNotBlank() }))
    }

    /**
     * Renders a reviewed [VisitPrepData] snapshot into an offline printable PDF inside `filesDir/doctor_briefs/`.
     */
    fun exportVisitSummaryPdf(appFilesDir: File, prep: VisitPrepData): File {
        val dir = File(appFilesDir, "doctor_briefs").apply { if (!exists()) mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val pdfFile = File(dir, "Swasthpass_Doctor_Visit_$stamp.pdf")

        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val maxLineWidth = pageWidth - margin * 2f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 18f
            isFakeBoldText = true
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(10, 110, 75)
            textSize = 13f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 10.5f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9f
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = margin + 10f

        fun nextPage() {
            doc.finishPage(page)
            pageNumber++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = margin + 10f
        }

        fun drawWrapped(text: String, paint: Paint, lineHeight: Float = 15f) {
            val words = text.split(Regex("\\s+"))
            var line = StringBuilder()
            for (word in words) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(candidate) > maxLineWidth && line.isNotEmpty()) {
                    if (y > pageHeight - margin) nextPage()
                    canvas.drawText(line.toString(), margin, y, paint)
                    y += lineHeight
                    line = StringBuilder(word)
                } else {
                    line = StringBuilder(candidate)
                }
            }
            if (line.isNotEmpty()) {
                if (y > pageHeight - margin) nextPage()
                canvas.drawText(line.toString(), margin, y, paint)
                y += lineHeight
            }
        }

        fun drawSection(title: String, items: List<String>, emptyText: String) {
            if (y > pageHeight - margin - 40f) nextPage()
            y += 8f
            canvas.drawText(title, margin, y, headingPaint)
            y += 16f
            if (items.isEmpty()) {
                drawWrapped("• $emptyText", mutedPaint, 14f)
            } else {
                items.forEach { item ->
                    drawWrapped("• $item", bodyPaint, 14f)
                }
            }
        }

        canvas.drawText("Swasthpass — Doctor Visit Summary", margin, y, titlePaint)
        y += 18f
        drawWrapped("${prep.patientHeader} · Generated ${prep.generatedDateLabel} (Offline Personal Health Record)", mutedPaint, 14f)
        y += 6f
        drawWrapped(prep.historySummary, bodyPaint, 15f)

        drawSection("Recent Labs & Biomarker Trends", prep.recentLabHighlights, "No lab records found in this window.")
        drawSection("Medications", prep.currentMedicines, "No medications recorded.")
        drawSection("Blood Group, Allergies & Conditions", prep.allergiesAndConditions, "None recorded.")
        if (prep.conflictAlerts.isNotEmpty()) {
            drawSection("Items Requiring Clarification / Conflicts", prep.conflictAlerts, "")
        }
        drawSection("Questions to Discuss with Your Doctor", prep.suggestedQuestions, "None.")
        drawSection("Patient's Own Concerns", prep.userConcerns, "No additional concerns added.")

        y += 10f
        drawWrapped("Note: Generated locally from on-device Swasthpass records. Values tagged 'Unverified' were extracted by AI/OCR and should be confirmed clinically.", mutedPaint, 13f)

        doc.finishPage(page)
        FileOutputStream(pdfFile).use { out ->
            doc.writeTo(out)
        }
        doc.close()
        return pdfFile
    }
}
