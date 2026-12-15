package com.nexa.demo.activity

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.FragmentActivity
import com.nexa.demo.R
import com.nexa.demo.health.DoctorVisitAssistant
import com.nexa.demo.health.EmergencyHealthCardStore
import com.nexa.demo.health.HealthJourneyEngine
import com.nexa.demo.health.HealthRecordChecker
import com.nexa.demo.health.MedicineCompanionEngine
import com.nexa.demo.ui.BiomarkerTrendView
import com.nexa.demo.ui.ZoomableDocumentImageView
import java.io.File
import kotlin.math.roundToInt

/**
 * Unified Clinical Obsidian hub hosting the 5 on-device Personal Health Intelligence features:
 * 1. Health Journey (biomarker trends & range analysis)
 * 2. Medicine Companion (confirmed Rx schedules, plain explanations & reminders)
 * 3. Doctor Visit Assistant (pre-appointment summary, user concerns & PDF export)
 * 4. Emergency Health Card (offline Home-accessible critical info with verified badges)
 * 5. Health Record Checker (cross-document conflict audit & user resolution)
 */
class ClinicalHubActivity : FragmentActivity() {

    private lateinit var llContent: LinearLayout
    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView

    private lateinit var tabJourney: TextView
    private lateinit var tabMedicines: TextView
    private lateinit var tabVisit: TextView
    private lateinit var tabEmergency: TextView
    private lateinit var tabChecker: TextView

    private lateinit var healthVaultDir: File
    private var activeTab: Int = TAB_JOURNEY
    private var medFilter: MedicineCompanionEngine.MedStatus? = null
    private var visitLookbackMonths: Int = 6
    private var pendingReminderItemId: String? = null

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val targetId = pendingReminderItemId
            pendingReminderItemId = null
            if (granted && targetId != null) {
                MedicineCompanionEngine.toggleReminder(filesDir, targetId, true, 9, 0, this)
                Toast.makeText(this, "Daily medication reminder enabled (09:00)", Toast.LENGTH_SHORT).show()
                renderActiveTab()
            } else if (!granted) {
                Toast.makeText(this, "Notification permission denied â€” reminder saved off", Toast.LENGTH_SHORT).show()
                renderActiveTab()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clinical_hub)
        window.statusBarColor = Color.parseColor("#08090C")

        healthVaultDir = File(filesDir, "health_vault")
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_JOURNEY)

        llContent = findViewById(R.id.ll_hub_content)
        tvTitle = findViewById(R.id.tv_hub_title)
        tvSubtitle = findViewById(R.id.tv_hub_subtitle)

        tabJourney = findViewById(R.id.tab_journey)
        tabMedicines = findViewById(R.id.tab_medicines)
        tabVisit = findViewById(R.id.tab_visit)
        tabEmergency = findViewById(R.id.tab_emergency)
        tabChecker = findViewById(R.id.tab_checker)

        findViewById<ImageButton>(R.id.btn_hub_back).setOnClickListener { finish() }

        tabJourney.setOnClickListener { selectTab(TAB_JOURNEY) }
        tabMedicines.setOnClickListener { selectTab(TAB_MEDICINES) }
        tabVisit.setOnClickListener { selectTab(TAB_VISIT) }
        tabEmergency.setOnClickListener { selectTab(TAB_EMERGENCY) }
        tabChecker.setOnClickListener { selectTab(TAB_CHECKER) }

        selectTab(activeTab)
    }

    override fun onResume() {
        super.onResume()
        renderActiveTab()
    }

    private fun selectTab(tab: Int) {
        activeTab = tab
        val allTabs = listOf(
            TAB_JOURNEY to tabJourney,
            TAB_MEDICINES to tabMedicines,
            TAB_VISIT to tabVisit,
            TAB_EMERGENCY to tabEmergency,
            TAB_CHECKER to tabChecker
        )
        allTabs.forEach { (id, view) ->
            val selected = id == tab
            view.setBackgroundResource(if (selected) R.drawable.bg_obsidian_pill_white else R.drawable.bg_obsidian_pill_surface)
            view.setTextColor(Color.parseColor(if (selected) "#08090C" else "#9CA3AF"))
        }

        val (title, subtitle) = when (tab) {
            TAB_JOURNEY -> "Health Journey" to "Biomarker trends across dated reports"
            TAB_MEDICINES -> "Medicine Companion" to "Confirmed Rx schedules, plain guidance & reminders"
            TAB_VISIT -> "Doctor Visit Assistant" to "Appointment brief, questions & PDF export"
            TAB_EMERGENCY -> "Emergency Health Card" to "Offline critical profile Â· Verified vs unverified clearly marked"
            else -> "Health Record Checker" to "Detect conflicts across prescriptions & reports"
        }
        tvTitle.text = title
        tvSubtitle.text = subtitle
        renderActiveTab()
    }

    private fun renderActiveTab() {
        llContent.removeAllViews()
        when (activeTab) {
            TAB_JOURNEY -> renderHealthJourney()
            TAB_MEDICINES -> renderMedicineCompanion()
            TAB_VISIT -> renderDoctorVisitAssistant()
            TAB_EMERGENCY -> renderEmergencyCard()
            TAB_CHECKER -> renderRecordChecker()
        }
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // 1. HEALTH JOURNEY
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun renderHealthJourney() {
        val journeys = HealthJourneyEngine.collectJourneys(healthVaultDir)
        val outOfRangeCount = journeys.count { it.hasOutOfRange }

        val summaryCard = createCard(if (outOfRangeCount > 0) "#F87171" else "#1F2430")
        summaryCard.addView(makeHeading("${journeys.size} Tracked Biomarkers Â· $outOfRangeCount Flagged"))
        summaryCard.addView(
            makeBody(
                if (journeys.isEmpty()) {
                    "No lab test results found yet. Scan or save a lab report to track changes across dates."
                } else {
                    "Values outside report reference ranges are highlighted in red. Tap any reading to view the original report or scanned image."
                }
            )
        )
        llContent.addView(summaryCard)

        if (journeys.isEmpty()) return

        for (journey in journeys) {
            val border = when {
                journey.hasIncompatibleUnits -> "#FBBF24"
                journey.hasOutOfRange -> "#F87171"
                else -> "#1F2430"
            }
            val card = createCard(border)

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleView = TextView(this).apply {
                text = "${journey.displayName} Â· ${journey.latestPoint.rawValue}"
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            topRow.addView(titleView)

            val (badgeText, badgeFg, badgeBg) = when {
                journey.hasIncompatibleUnits -> Triple("MIXED UNITS", "#FBBF24", "#2B210A")
                journey.latestPoint.rangeStatus == HealthJourneyEngine.RangeStatus.LOW -> Triple("LOW", "#F87171", "#2A1215")
                journey.latestPoint.rangeStatus == HealthJourneyEngine.RangeStatus.HIGH -> Triple("HIGH", "#F87171", "#2A1215")
                journey.latestPoint.rangeStatus == HealthJourneyEngine.RangeStatus.ABNORMAL_FLAGGED -> Triple("ABNORMAL", "#F87171", "#2A1215")
                journey.latestPoint.rangeStatus == HealthJourneyEngine.RangeStatus.NORMAL -> Triple("IN RANGE", "#4EDEA3", "#092A20")
                else -> Triple("RECORDED", "#67E8F9", "#0B252E")
            }
            topRow.addView(makeBadge(badgeText, badgeFg, badgeBg))
            card.addView(topRow)

            // Visual trend graph when >= 1 points exist
            val chart = BiomarkerTrendView(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(110)).also {
                    it.topMargin = dp(8)
                }
                setData(journey.points, journey.hasIncompatibleUnits)
            }
            card.addView(chart)

            // Plain-language explanation
            card.addView(
                TextView(this).apply {
                    text = journey.plainLanguageExplanation
                    setTextColor(Color.parseColor("#E5E7EB"))
                    textSize = 13f
                    setPadding(0, dp(6), 0, dp(8))
                }
            )

            // Individual dated points with source links
            journey.points.reversed().forEach { pt ->
                val ptRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
                val info = TextView(this).apply {
                    val refPart = if (pt.referenceRange.isNotBlank()) " Â· Ref ${pt.referenceRange}" else ""
                    val vTag = if (pt.isVerifiedRecord) " Â· Verified" else ""
                    text = "${pt.dateLabel}: ${pt.rawValue}$refPart$vTag\n${pt.sourceRelativePath}"
                    setTextColor(Color.parseColor("#9CA3AF"))
                    textSize = 11.5f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                ptRow.addView(info)

                val btnReport = makeSmallButton("Report", "#67E8F9", "#0B252E") {
                    openVaultFile(File(pt.sourceFilePath), pt.sourceRelativePath)
                }
                ptRow.addView(btnReport)

                if (!pt.originalImagePath.isNullOrBlank() && File(pt.originalImagePath).exists()) {
                    val btnImg = makeSmallButton("Photo", "#4EDEA3", "#092A20") {
                        showImageDialog(pt.originalImagePath, "${journey.displayName} Â· ${pt.dateLabel}")
                    }.also {
                        (it.layoutParams as? LinearLayout.LayoutParams)?.marginStart = dp(6)
                    }
                    ptRow.addView(btnImg)
                }
                card.addView(ptRow)
            }

            llContent.addView(card)
        }
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // 2. MEDICINE COMPANION
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun renderMedicineCompanion() {
        val allMeds = MedicineCompanionEngine.syncAndLoadMedications(healthVaultDir, filesDir)

        // Filter row wrapped in HorizontalScrollView so all 5 status chips fit cleanly on one line
        val filterScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(10))
        }
        val filterBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val filters = listOf(
            null to "All (${allMeds.size})",
            MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION to "Pending (${allMeds.count { it.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION }})",
            MedicineCompanionEngine.MedStatus.ACTIVE to "Active (${allMeds.count { it.status == MedicineCompanionEngine.MedStatus.ACTIVE }})",
            MedicineCompanionEngine.MedStatus.COMPLETED to "Done (${allMeds.count { it.status == MedicineCompanionEngine.MedStatus.COMPLETED }})",
            MedicineCompanionEngine.MedStatus.DISCONTINUED to "Stopped (${allMeds.count { it.status == MedicineCompanionEngine.MedStatus.DISCONTINUED }})"
        )
        filters.forEach { (status, label) ->
            val selected = medFilter == status
            val pill = makeSmallButton(
                label = label,
                fg = if (selected) "#08090C" else "#9CA3AF",
                bg = if (selected) "#F9FAFB" else "#171B24"
            ) {
                medFilter = status
                renderActiveTab()
            }
            pill.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.marginEnd = dp(6) }
            filterBar.addView(pill)
        }
        filterScroll.addView(filterBar)
        llContent.addView(filterScroll)

        val addManualBtn = makeActionButton("+ Add & Confirm Medicine Manually", "#092A20", "#4EDEA3") {
            openConfirmScheduleDialog(
                MedicineCompanionEngine.MedicationScheduleItem(
                    id = "manual_${System.currentTimeMillis()}",
                    name = "",
                    status = MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION
                )
            )
        }
        llContent.addView(addManualBtn)

        val visible = allMeds.filter { medFilter == null || it.status == medFilter }
        if (visible.isEmpty()) {
            val empty = createCard()
            empty.addView(makeHeading("No medicines in this view"))
            empty.addView(makeBody("Scan a prescription or add a medicine manually. Extracted prescriptions stay Pending until you confirm the schedule."))
            llContent.addView(empty)
            return
        }

        visible.forEach { med ->
            val border = when {
                med.inconsistencyWarning != null -> "#F87171"
                med.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION -> "#FBBF24"
                med.status == MedicineCompanionEngine.MedStatus.ACTIVE -> "#10B981"
                else -> "#1F2430"
            }
            val card = createCard(border)

            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val title = TextView(this).apply {
                text = listOf(med.name, med.strength).filter { it.isNotBlank() }.joinToString(" ")
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            top.addView(title)

            val (stText, stFg, stBg) = when (med.status) {
                MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION -> Triple("CONFIRM RX", "#FBBF24", "#2B210A")
                MedicineCompanionEngine.MedStatus.ACTIVE -> Triple("ACTIVE", "#4EDEA3", "#092A20")
                MedicineCompanionEngine.MedStatus.COMPLETED -> Triple("COMPLETED", "#67E8F9", "#0B252E")
                MedicineCompanionEngine.MedStatus.DISCONTINUED -> Triple("DISCONTINUED", "#9CA3AF", "#171B24")
            }
            top.addView(makeBadge(stText, stFg, stBg))
            card.addView(top)

            if (med.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION) {
                card.addView(
                    TextView(this).apply {
                        text = "Extracted from ${med.sourceTitle}: ${med.plainLanguageExplanation}. Is this schedule correct? Confirm before activating."
                        setTextColor(Color.parseColor("#FBBF24"))
                        textSize = 12.5f
                        setPadding(0, dp(6), 0, dp(6))
                    }
                )
            } else {
                card.addView(
                    TextView(this).apply {
                        text = med.plainLanguageExplanation
                        setTextColor(Color.parseColor("#E5E7EB"))
                        textSize = 13f
                        setPadding(0, dp(6), 0, dp(4))
                    }
                )
            }

            if (!med.inconsistencyWarning.isNullOrBlank()) {
                val warn = TextView(this).apply {
                    text = "âš  ${med.inconsistencyWarning}"
                    setTextColor(Color.parseColor("#F87171"))
                    textSize = 12f
                    setPadding(0, dp(4), 0, dp(6))
                    setOnClickListener { selectTab(TAB_CHECKER) }
                }
                card.addView(warn)
            }

            if (med.status == MedicineCompanionEngine.MedStatus.ACTIVE && med.confirmedByUser) {
                val remRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                val remLabel = TextView(this).apply {
                    text = if (med.remindersEnabled) {
                        String.format("Daily reminder at %02d:%02d", med.reminderHour, med.reminderMinute)
                    } else {
                        "Enable daily reminder"
                    }
                    setTextColor(Color.parseColor("#9CA3AF"))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val sw = Switch(this).apply {
                    isChecked = med.remindersEnabled
                    setOnCheckedChangeListener { _, checked ->
                        if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(this@ClinicalHubActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingReminderItemId = med.id
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            MedicineCompanionEngine.toggleReminder(
                                filesDir,
                                med.id,
                                checked,
                                med.reminderHour,
                                med.reminderMinute,
                                this@ClinicalHubActivity
                            )
                            Toast.makeText(
                                this@ClinicalHubActivity,
                                if (checked) "Daily reminder enabled" else "Reminder turned off",
                                Toast.LENGTH_SHORT
                            ).show()
                            renderActiveTab()
                        }
                    }
                }
                remRow.addView(remLabel)
                remRow.addView(sw)
                card.addView(remRow)
            }

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            if (med.status == MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION) {
                btnRow.addView(
                    makeSmallButton("Confirm Schedule", "#4EDEA3", "#092A20") {
                        openConfirmScheduleDialog(med)
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
                )
            } else {
                btnRow.addView(
                    makeSmallButton("Edit", "#E5E7EB", "#171B24") {
                        openConfirmScheduleDialog(med)
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
                )
            }

            if (med.status == MedicineCompanionEngine.MedStatus.ACTIVE) {
                btnRow.addView(
                    makeSmallButton("Complete", "#67E8F9", "#0B252E") {
                        MedicineCompanionEngine.updateStatus(filesDir, med.id, MedicineCompanionEngine.MedStatus.COMPLETED, this)
                        renderActiveTab()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
                )
            }

            if (med.status != MedicineCompanionEngine.MedStatus.DISCONTINUED) {
                btnRow.addView(
                    makeSmallButton("Discontinue", "#F87171", "#2A1215") {
                        MedicineCompanionEngine.updateStatus(filesDir, med.id, MedicineCompanionEngine.MedStatus.DISCONTINUED, this)
                        renderActiveTab()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
                )
            } else {
                btnRow.addView(
                    makeSmallButton("Reactivate", "#4EDEA3", "#092A20") {
                        MedicineCompanionEngine.updateStatus(filesDir, med.id, MedicineCompanionEngine.MedStatus.ACTIVE, this)
                        renderActiveTab()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
                )
            }

            if (med.sourceFilePath.isNotBlank() && File(med.sourceFilePath).exists()) {
                btnRow.addView(
                    makeSmallButton("Source", "#9CA3AF", "#171B24") {
                        openVaultFile(File(med.sourceFilePath), med.sourceRelativePath)
                    }
                )
            }
            card.addView(btnRow)
            llContent.addView(card)
        }
    }

    private fun openConfirmScheduleDialog(med: MedicineCompanionEngine.MedicationScheduleItem) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
            setBackgroundColor(Color.parseColor("#111319"))
        }
        fun field(hint: String, initial: String): EditText = EditText(this).apply {
            this.hint = hint
            setText(initial)
            setTextColor(Color.parseColor("#F9FAFB"))
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 13f
        }
        val etName = field("Medicine Name", med.name)
        val etStrength = field("Strength (e.g. 500mg)", med.strength)
        val etDosage = field("Dosage (e.g. 1 tablet)", med.dosage)
        val etFreq = field("Frequency (e.g. Twice daily)", med.frequency)
        val etDur = field("Duration (e.g. 5 days)", med.duration)
        val etInstr = field("Instructions (e.g. After food)", med.instructions)
        val cbRem = CheckBox(this).apply {
            text = "Enable daily reminder (09:00)"
            isChecked = med.remindersEnabled
            setTextColor(Color.parseColor("#E5E7EB"))
        }
        listOf(etName, etStrength, etDosage, etFreq, etDur, etInstr, cbRem).forEach { box.addView(it) }

        val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Confirm Prescription Schedule")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm Schedule") { _, _ ->
                val name = etName.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(this, "Medicine name is required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (cbRem.isChecked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    MedicineCompanionEngine.confirmAndSaveSchedule(
                        filesDir, med.id, name,
                        etStrength.text.toString(), etDosage.text.toString(),
                        etFreq.text.toString(), etDur.text.toString(), etInstr.text.toString(),
                        false, med.reminderHour, med.reminderMinute, this
                    )
                    pendingReminderItemId = med.id
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    MedicineCompanionEngine.confirmAndSaveSchedule(
                        filesDir, med.id, name,
                        etStrength.text.toString(), etDosage.text.toString(),
                        etFreq.text.toString(), etDur.text.toString(), etInstr.text.toString(),
                        cbRem.isChecked, med.reminderHour, med.reminderMinute, this
                    )
                    renderActiveTab()
                }
            }
            .create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#10B981"))
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // 3. DOCTOR VISIT ASSISTANT
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun renderDoctorVisitAssistant() {
        val winBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        listOf(6 to "Last 6 Months", 0 to "All History").forEach { (months, label) ->
            val sel = visitLookbackMonths == months
            val pill = makeSmallButton(
                label,
                if (sel) "#08090C" else "#9CA3AF",
                if (sel) "#F9FAFB" else "#171B24"
            ) {
                visitLookbackMonths = months
                renderActiveTab()
            }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(8) } }
            winBar.addView(pill)
        }
        llContent.addView(winBar)

        val prep = DoctorVisitAssistant.buildVisitPrep(healthVaultDir, filesDir, visitLookbackMonths)

        val sumCard = createCard("#10B981")
        sumCard.addView(makeHeading("Appointment Summary (${prep.generatedDateLabel})"))
        val etSummary = EditText(this).apply {
            setText(prep.historySummary)
            setTextColor(Color.parseColor("#E5E7EB"))
            textSize = 12.5f
            setBackgroundColor(Color.parseColor("#171B24"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        sumCard.addView(etSummary)
        llContent.addView(sumCard)

        llContent.addView(createListCard("Recent Labs & Trends (${prep.recentLabHighlights.size})", prep.recentLabHighlights, "No labs found in window."))
        llContent.addView(createListCard("Current Medicines (${prep.currentMedicines.size})", prep.currentMedicines, "No active medicines listed."))
        llContent.addView(createListCard("Blood Group, Allergies & Conditions", prep.allergiesAndConditions, "None recorded yet."))
        if (prep.conflictAlerts.isNotEmpty()) {
            llContent.addView(createListCard("Conflicts Requiring Clarification", prep.conflictAlerts, "", borderColor = "#F87171"))
        }
        llContent.addView(createListCard("Questions Generated From Your Records", prep.suggestedQuestions, "No automated questions."))

        // User's own concerns editor
        val concernCard = createCard("#67E8F9")
        concernCard.addView(makeHeading("Your Own Concerns (${prep.userConcerns.size})"))
        val concerns = prep.userConcerns.toMutableList()
        concerns.forEachIndexed { idx, c ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(
                TextView(this).apply {
                    text = "â€¢ $c"
                    setTextColor(Color.parseColor("#E5E7EB"))
                    textSize = 12.5f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            row.addView(
                makeSmallButton("Remove", "#F87171", "#2A1215") {
                    concerns.removeAt(idx)
                    DoctorVisitAssistant.saveUserConcerns(filesDir, concerns)
                    renderActiveTab()
                }
            )
            concernCard.addView(row)
        }
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val etConcern = EditText(this).apply {
            hint = "Add a symptom or question for the doctor..."
            setTextColor(Color.parseColor("#F9FAFB"))
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        addRow.addView(etConcern)
        addRow.addView(
            makeSmallButton("Add", "#4EDEA3", "#092A20") {
                val txt = etConcern.text.toString().trim()
                if (txt.isNotBlank()) {
                    concerns.add(txt)
                    DoctorVisitAssistant.saveUserConcerns(filesDir, concerns)
                    renderActiveTab()
                }
            }
        )
        concernCard.addView(addRow)
        llContent.addView(concernCard)

        llContent.addView(
            makeActionButton("Review & Export Shareable PDF", "#092A20", "#4EDEA3") {
                val reviewed = prep.copy(historySummary = etSummary.text.toString().trim())
                val pdfFile = DoctorVisitAssistant.exportVisitSummaryPdf(filesDir, reviewed)
                showPdfReadyDialog(pdfFile)
            }
        )
    }

    private fun showPdfReadyDialog(pdfFile: File) {
        val uri: Uri = FileProvider.getUriForFile(this, "${applicationContext.packageName}.fileprovider", pdfFile)
        val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Visit Summary PDF Ready")
            .setMessage("Saved offline to ${pdfFile.name}. Review carefully before sharing with your doctor.")
            .setNegativeButton("Close", null)
            .setNeutralButton("Open PDF") { _, _ ->
                try {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(viewIntent)
                } catch (_: Exception) {
                    Toast.makeText(this, "No PDF viewer installed â€” use Share PDF", Toast.LENGTH_SHORT).show()
                }
            }
            .setPositiveButton("Share PDF") { _, _ ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Swasthpass Doctor Visit Summary")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "Share Doctor Visit Summary"))
            }
            .create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#10B981"))
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // 4. EMERGENCY HEALTH CARD
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun renderEmergencyCard() {
        val cardData = EmergencyHealthCardStore.loadCard(healthVaultDir, filesDir)

        val banner = createCard("#F87171")
        banner.addView(makeHeading("OFFLINE EMERGENCY HEALTH CARD"))
        banner.addView(
            makeBody("Accessible directly from Home without internet. Items marked UNVERIFIED came from AI/Vault notes â€” confirm before relying on them clinically.")
        )
        llContent.addView(banner)

        val profileCard = createCard()
        profileCard.addView(makeHeading("Identity, Blood Group & Contact"))

        val etName = makeField("Full Name", cardData.fullName)
        val etBlood = makeField("Blood Group (e.g. O+, B-, AB+)", cardData.bloodGroup)
        val cbBloodVerified = CheckBox(this).apply {
            text = if (cardData.bloodGroupVerified) "Blood group VERIFIED by user" else "Mark blood group as user-verified"
            isChecked = cardData.bloodGroupVerified
            setTextColor(Color.parseColor(if (cardData.bloodGroupVerified) "#4EDEA3" else "#FBBF24"))
        }
        val etContactName = makeField("Emergency Contact Name", cardData.emergencyContactName)
        val etContactRel = makeField("Relationship (e.g. Spouse, Parent)", cardData.emergencyContactRelation)
        val etContactPhone = makeField("Emergency Phone", cardData.emergencyContactPhone)
        val etNotes = makeField("Important Medical Notes", cardData.importantNotes)

        listOf(etName, etBlood, cbBloodVerified, etContactName, etContactRel, etContactPhone, etNotes).forEach {
            profileCard.addView(it)
        }

        if (cardData.emergencyContactPhone.isNotBlank()) {
            profileCard.addView(
                makeSmallButton("Call ${cardData.emergencyContactName.ifBlank { "Emergency Contact" }}", "#4EDEA3", "#092A20") {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${cardData.emergencyContactPhone}")))
                }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.topMargin = dp(6) } }
            )
        }
        llContent.addView(profileCard)

        val mutableAllergies = cardData.allergies.toMutableList()
        val mutableMeds = cardData.currentMedicines.toMutableList()
        val mutableConditions = cardData.medicalConditions.toMutableList()

        fun buildCurrentPayload(): EmergencyHealthCardStore.EmergencyCardData = cardData.copy(
            fullName = etName.text.toString().trim(),
            bloodGroup = etBlood.text.toString().trim(),
            bloodGroupVerified = cbBloodVerified.isChecked && etBlood.text.toString().isNotBlank(),
            allergies = mutableAllergies,
            currentMedicines = mutableMeds,
            medicalConditions = mutableConditions,
            emergencyContactName = etContactName.text.toString().trim(),
            emergencyContactRelation = etContactRel.text.toString().trim(),
            emergencyContactPhone = etContactPhone.text.toString().trim(),
            importantNotes = etNotes.text.toString().trim()
        )

        llContent.addView(
            buildEditableVerifiedListCard("Known Allergies", mutableAllergies) {
                EmergencyHealthCardStore.saveCard(filesDir, buildCurrentPayload())
                renderActiveTab()
            }
        )
        llContent.addView(
            buildEditableVerifiedListCard("Current Medicines", mutableMeds) {
                EmergencyHealthCardStore.saveCard(filesDir, buildCurrentPayload())
                renderActiveTab()
            }
        )
        llContent.addView(
            buildEditableVerifiedListCard("Existing Medical Conditions", mutableConditions) {
                EmergencyHealthCardStore.saveCard(filesDir, buildCurrentPayload())
                renderActiveTab()
            }
        )

        llContent.addView(
            makeActionButton("Save Emergency Health Card Offline", "#092A20", "#4EDEA3") {
                EmergencyHealthCardStore.saveCard(filesDir, buildCurrentPayload())
                Toast.makeText(this, "Emergency Health Card saved offline", Toast.LENGTH_SHORT).show()
                renderActiveTab()
            }
        )
    }

    private fun buildEditableVerifiedListCard(
        title: String,
        items: MutableList<EmergencyHealthCardStore.CardItem>,
        onPersist: () -> Unit
    ): LinearLayout {
        val card = createCard()
        card.addView(makeHeading(title))
        if (items.isEmpty()) {
            card.addView(makeBody("None recorded."))
        }
        items.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val label = TextView(this).apply {
                text = "${item.text}\n(${item.sourceLabel})"
                setTextColor(Color.parseColor("#E5E7EB"))
                textSize = 12.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(label)

            row.addView(
                makeSmallButton(
                    label = if (item.verifiedByUser) "VERIFIED" else "UNVERIFIED",
                    fg = if (item.verifiedByUser) "#4EDEA3" else "#FBBF24",
                    bg = if (item.verifiedByUser) "#092A20" else "#2B210A"
                ) {
                    items[idx] = item.copy(verifiedByUser = !item.verifiedByUser, sourceLabel = if (!item.verifiedByUser) "Verified by user" else "Unverified")
                    onPersist()
                }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(6) } }
            )

            row.addView(
                makeSmallButton("Ã—", "#F87171", "#2A1215") {
                    items.removeAt(idx)
                    onPersist()
                }
            )
            card.addView(row)
        }

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        val etNew = EditText(this).apply {
            hint = "Add item..."
            setTextColor(Color.parseColor("#F9FAFB"))
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        addRow.addView(etNew)
        addRow.addView(
            makeSmallButton("Add Verified", "#4EDEA3", "#092A20") {
                val v = etNew.text.toString().trim()
                if (v.isNotBlank()) {
                    items.add(EmergencyHealthCardStore.CardItem(v, verifiedByUser = true, sourceLabel = "User-entered"))
                    onPersist()
                }
            }
        )
        card.addView(addRow)
        return card
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // 5. HEALTH RECORD CHECKER
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun renderRecordChecker() {
        val issues = HealthRecordChecker.runAudit(healthVaultDir, filesDir)
        val openCount = issues.count { !it.isResolved }

        val summary = createCard(if (openCount > 0) "#F87171" else "#10B981")
        summary.addView(makeHeading("$openCount Unresolved Issues Â· ${issues.size} Total Checked"))
        summary.addView(
            makeBody(
                if (issues.isEmpty()) {
                    "No inconsistencies detected across your Health Vault prescriptions, labs, or patient records."
                } else {
                    "Conflicting prescriptions, lab units, or patient details are listed with exact source files. Swasthpass never silently picks one â€” please confirm how to resolve each."
                }
            )
        )
        llContent.addView(summary)

        issues.forEach { issue ->
            val border = when {
                issue.isResolved -> "#10B981"
                issue.severity == HealthRecordChecker.IssueSeverity.HIGH -> "#F87171"
                else -> "#FBBF24"
            }
            val card = createCard(border)

            val headRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            headRow.addView(
                TextView(this).apply {
                    text = issue.title
                    setTextColor(Color.parseColor("#F9FAFB"))
                    textSize = 14.5f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            val badgeTriple = when {
                issue.isResolved -> Triple("RESOLVED", "#4EDEA3", "#092A20")
                issue.resolution?.status == "FLAGGED_FOR_DOCTOR" -> Triple("DOCTOR REVIEW", "#67E8F9", "#0B252E")
                issue.severity == HealthRecordChecker.IssueSeverity.HIGH -> Triple("CONFLICT", "#F87171", "#2A1215")
                else -> Triple("CHECK", "#FBBF24", "#2B210A")
            }
            headRow.addView(makeBadge(badgeTriple.first, badgeTriple.second, badgeTriple.third))
            card.addView(headRow)

            card.addView(makeBody("${issue.type.label}\n${issue.explanation}\n${issue.promptForUser}"))

            issue.sources.forEachIndexed { idx, src ->
                val srcRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                srcRow.addView(
                    TextView(this).apply {
                        text = "${idx + 1}. ${src.documentTitle} (${src.dateLabel})\n${src.detailValue}\nFile: ${src.relativePath}"
                        setTextColor(Color.parseColor("#9CA3AF"))
                        textSize = 11.5f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                )
                srcRow.addView(
                    makeSmallButton("Open", "#67E8F9", "#0B252E") {
                        openVaultFile(File(src.filePath), src.relativePath)
                    }
                )
                card.addView(srcRow)
            }

            val actionRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }
            if (issue.sources.size >= 2) {
                actionRow.addView(
                    makeSmallButton("Confirm #1 Current", "#4EDEA3", "#092A20") {
                        HealthRecordChecker.saveResolution(
                            filesDir,
                            HealthRecordChecker.IssueResolution(issue.id, "RESOLVED_KEEP_FIRST", issue.sources[0].relativePath)
                        )
                        renderActiveTab()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(6) } }
                )
                actionRow.addView(
                    makeSmallButton("Confirm #2 Current", "#4EDEA3", "#092A20") {
                        HealthRecordChecker.saveResolution(
                            filesDir,
                            HealthRecordChecker.IssueResolution(issue.id, "RESOLVED_KEEP_SECOND", issue.sources[1].relativePath)
                        )
                        renderActiveTab()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { lp -> lp.marginEnd = dp(6) } }
                )
            }
            actionRow.addView(
                makeSmallButton("Flag for Doctor", "#67E8F9", "#0B252E") {
                    HealthRecordChecker.saveResolution(
                        filesDir,
                        HealthRecordChecker.IssueResolution(issue.id, "FLAGGED_FOR_DOCTOR", "Ask doctor")
                    )
                    renderActiveTab()
                }
            )
            card.addView(actionRow)
            llContent.addView(card)
        }
    }

    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    // UI HELPERS
    // â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•â•
    private fun createCard(borderHex: String = "#1F2430"): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
            it.bottomMargin = dp(10)
        }
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#111319"))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor(borderHex))
        }
    }

    private fun createListCard(
        title: String,
        items: List<String>,
        emptyText: String,
        borderColor: String = "#1F2430"
    ): LinearLayout {
        val card = createCard(borderColor)
        card.addView(makeHeading(title))
        if (items.isEmpty()) {
            card.addView(makeBody(emptyText))
        } else {
            card.addView(makeBody(items.joinToString("\n") { "â€¢ $it" }))
        }
        return card
    }

    private fun makeHeading(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor("#F9FAFB"))
        textSize = 14f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(4))
    }

    private fun makeBody(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor("#9CA3AF"))
        textSize = 12.5f
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun makeField(hint: String, value: String): EditText = EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextColor(Color.parseColor("#F9FAFB"))
        setHintTextColor(Color.parseColor("#6B7280"))
        textSize = 13f
    }

    private fun makeBadge(text: String, fgHex: String, bgHex: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor(fgHex))
        textSize = 10f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(99).toFloat()
        }
    }

    private fun makeSmallButton(label: String, fg: String, bg: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.parseColor(fg))
        textSize = 11f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(bg))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor("#1F2430"))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun makeActionButton(label: String, bg: String, fg: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        setTextColor(Color.parseColor(fg))
        textSize = 13f
        isAllCaps = false
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        stateListAnimator = null
        background = GradientDrawable().apply {
            setColor(Color.parseColor(bg))
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), Color.parseColor(fg))
        }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).also {
            it.bottomMargin = dp(10)
        }
        setOnClickListener { onClick() }
    }

    private fun openVaultFile(file: File, relPath: String) {
        if (!file.exists()) {
            Toast.makeText(this, "Source file no longer exists", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(FileContentActivity.createIntent(this, file.absolutePath, relPath))
    }

    private fun showImageDialog(imagePath: String, title: String) {
        val bmp = android.graphics.BitmapFactory.decodeFile(imagePath)
        val zoomView = ZoomableDocumentImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420))
            setDocumentBitmap(bmp)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(zoomView)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        const val TAB_JOURNEY = 0
        const val TAB_MEDICINES = 1
        const val TAB_VISIT = 2
        const val TAB_EMERGENCY = 3
        const val TAB_CHECKER = 4

        fun createIntent(context: Context, initialTab: Int = TAB_JOURNEY): Intent =
            Intent(context, ClinicalHubActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_TAB, initialTab)
            }
    }
}
