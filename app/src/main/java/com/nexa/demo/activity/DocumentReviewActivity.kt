package com.nexa.demo.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.gyf.immersionbar.ktx.immersionBar
import com.nexa.demo.R
import com.nexa.demo.databinding.ActivityDocumentReviewBinding
import com.nexa.demo.docai.DocumentClassifier
import com.nexa.demo.docai.DocumentReviewState
import com.nexa.demo.docai.ExtractionValidator
import com.nexa.demo.docai.ImagePreprocessor
import com.nexa.demo.utils.inflate
import java.io.File

/**
 * Stage 8: Human-in-the-loop verification screen for medical document extractions.
 *
 * Displays the untouched original document (with pinch-to-zoom and source region focus),
 * groups extracted fields by section, highlights uncertain/unreadable fields, distinguishes
 * original scan readings from user edits, and gates verified saving until required review
 * items are confirmed or corrected.
 */
class DocumentReviewActivity : AppCompatActivity() {

    private val binding: ActivityDocumentReviewBinding by inflate()

    private lateinit var validatedDoc: ExtractionValidator.ValidatedDocument
    private var selectedDocType: DocumentClassifier.MedicalDocumentType =
        DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD
    private var docTypeUncertain: Boolean = false
    private var pageImagePaths: List<String> = emptyList()
    private var currentPageNumber: Int = 1
    private var loadedBitmap: Bitmap? = null
    private var isPreviewVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersionBar {
            statusBarColorInt(Color.parseColor("#08090C"))
            navigationBarColorInt(Color.parseColor("#08090C"))
            statusBarDarkFont(false)
            navigationBarDarkIcon(false)
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.reviewRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val rawDocJson = intent.getStringExtra(KEY_VALIDATED_DOC_JSON).orEmpty()
        val parsedDoc = DocumentReviewState.decodeValidatedDocument(rawDocJson)
        if (parsedDoc == null) {
            Toast.makeText(this, "Could not load document review data", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        validatedDoc = parsedDoc
        selectedDocType = DocumentClassifier.MedicalDocumentType.values()
            .firstOrNull { it.id == validatedDoc.documentTypeId }
            ?: DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD
        docTypeUncertain = intent.getBooleanExtra(KEY_TYPE_UNCERTAIN, false)
        pageImagePaths = intent.getStringArrayListExtra(KEY_IMAGE_PATHS).orEmpty()

        binding.btnReviewBack.setOnClickListener { finish() }
        binding.btnReviewRetake.setOnClickListener {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RETAKE_REQUESTED, true))
            finish()
        }
        binding.btnResetZoom.setOnClickListener { binding.zoomDocumentView.resetZoom() }
        binding.btnTogglePreview.setOnClickListener {
            isPreviewVisible = !isPreviewVisible
            binding.zoomDocumentView.visibility = if (isPreviewVisible) View.VISIBLE else View.GONE
            binding.btnTogglePreview.text = if (isPreviewVisible) "Hide" else "Show"
        }
        binding.tvReviewTypePill.setOnClickListener { showDocumentTypePicker() }
        binding.btnConfirmClearFields.setOnClickListener {
            validatedDoc = DocumentReviewState.acceptAllClearFields(validatedDoc)
            renderReviewUi()
        }
        binding.btnSaveVerified.setOnClickListener {
            if (!validatedDoc.canSaveAsVerified) {
                val rem = DocumentReviewState.remainingRequiredReviewCount(validatedDoc)
                Toast.makeText(
                    this,
                    "Please check $rem remaining item${if (rem != 1) "s" else ""} before saving.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            val resultIntent = Intent()
                .putExtra(EXTRA_VERIFIED_DOC_JSON, DocumentReviewState.encodeValidatedDocument(validatedDoc))
                .putExtra(EXTRA_SELECTED_DOC_TYPE_ID, selectedDocType.id)
            setResult(RESULT_OK, resultIntent)
            finish()
        }

        setupPageTabs()
        loadPageBitmap(1)
        renderReviewUi()

        if (docTypeUncertain) {
            showDocumentTypePicker()
        }
    }

    override fun onDestroy() {
        loadedBitmap?.let { if (!it.isRecycled) it.recycle() }
        loadedBitmap = null
        super.onDestroy()
    }

    private fun setupPageTabs() {
        if (pageImagePaths.size <= 1) {
            binding.hsvPageTabs.visibility = View.GONE
            return
        }
        binding.hsvPageTabs.visibility = View.VISIBLE
        binding.llPageTabs.removeAllViews()
        pageImagePaths.forEachIndexed { idx, _ ->
            val pageNum = idx + 1
            val pill = TextView(this).apply {
                text = "Page $pageNum"
                textSize = 11f
                typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_semibold)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = dp(6) }
                layoutParams = lp
                setTextColor(Color.parseColor(if (pageNum == currentPageNumber) "#002113" else "#9CA3AF"))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (pageNum == currentPageNumber) "#10B981" else "#171B24"))
                    cornerRadius = dp(8).toFloat()
                }
                setOnClickListener {
                    loadPageBitmap(pageNum)
                    setupPageTabs()
                }
            }
            binding.llPageTabs.addView(pill)
        }
    }

    private fun loadPageBitmap(pageNumber: Int) {
        val idx = (pageNumber - 1).coerceIn(0, (pageImagePaths.size - 1).coerceAtLeast(0))
        val path = pageImagePaths.getOrNull(idx) ?: return
        val file = File(path)
        if (!file.exists()) return
        currentPageNumber = idx + 1
        binding.tvPreviewLabel.text = if (pageImagePaths.size > 1) {
            "Original Scan (Page $currentPageNumber/${pageImagePaths.size}) · Pinch to zoom"
        } else {
            "Original Scan · Pinch to zoom"
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sample = ImagePreprocessor.computeInSampleSize(bounds.outWidth, bounds.outHeight, 2048)
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
        loadedBitmap?.let { if (!it.isRecycled) it.recycle() }
        loadedBitmap = bmp
        binding.zoomDocumentView.setDocumentBitmap(bmp)
    }

    private fun showDocumentTypePicker() {
        val types = DocumentClassifier.allSelectableTypes()
        val labels = types.map { it.displayName }.toTypedArray()
        val checked = types.indexOf(selectedDocType).coerceAtLeast(0)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (docTypeUncertain) "Select Document Type" else "Change Document Type")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                selectedDocType = types[which]
                docTypeUncertain = false
                validatedDoc = validatedDoc.copy(documentTypeId = selectedDocType.id)
                renderReviewUi()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderReviewUi() {
        binding.tvReviewTypePill.text = if (docTypeUncertain) {
            "${selectedDocType.displayName} (Confirm type ▾)"
        } else {
            "${selectedDocType.displayName} ▾"
        }

        val remainingRequired = DocumentReviewState.remainingRequiredReviewCount(validatedDoc)
        val clearUnconfirmed = validatedDoc.fields.count {
            it.confidenceState == ExtractionValidator.FieldConfidenceState.RECOGNIZED &&
                it.verificationStatus == ExtractionValidator.VerificationStatus.UNVERIFIED
        }

        binding.btnConfirmClearFields.visibility = if (clearUnconfirmed > 0) View.VISIBLE else View.GONE
        binding.btnConfirmClearFields.text = "Confirm $clearUnconfirmed Clear Field${if (clearUnconfirmed != 1) "s" else ""}"

        binding.tvReviewStatusBanner.text = when {
            validatedDoc.fields.isEmpty() -> "No structured fields extracted. Tap Retake or edit manually."
            remainingRequired > 0 -> "$remainingRequired detail${if (remainingRequired != 1) "s" else ""} need your check before saving"
            validatedDoc.canSaveAsVerified -> "Ready to save as verified Health Vault record"
            else -> "Confirm at least one extracted detail to save"
        }

        if (validatedDoc.structuralWarnings.isNotEmpty()) {
            binding.tvReviewWarnings.visibility = View.VISIBLE
            binding.tvReviewWarnings.text = validatedDoc.structuralWarnings.joinToString("\n• ", prefix = "• ")
        } else {
            binding.tvReviewWarnings.visibility = View.GONE
        }

        val readyToSave = validatedDoc.canSaveAsVerified
        binding.btnSaveVerified.isEnabled = readyToSave
        binding.btnSaveVerified.alpha = if (readyToSave) 1f else 0.55f
        binding.btnSaveVerified.text = if (readyToSave) {
            "Save Verified Record"
        } else if (remainingRequired > 0) {
            "Check $remainingRequired Remaining Item${if (remainingRequired != 1) "s" else ""}"
        } else {
            "Confirm Details to Save"
        }

        renderFieldCards()
    }

    private fun renderFieldCards() {
        val container = binding.llReviewFieldsContainer
        container.removeAllViews()

        val grouped = validatedDoc.fields.groupBy { it.section }
        for ((sectionName, sectionFields) in grouped) {
            val tvSection = TextView(this).apply {
                text = sectionName
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 12f
                typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_semibold)
                setPadding(dp(2), dp(8), dp(2), dp(6))
            }
            container.addView(tvSection)

            for (field in sectionFields) {
                container.addView(buildFieldCard(field))
            }
        }
    }

    private fun buildFieldCard(field: ExtractionValidator.ExtractedField): View {
        val needsAttention = field.verificationStatus == ExtractionValidator.VerificationStatus.UNVERIFIED &&
            field.confidenceState != ExtractionValidator.FieldConfidenceState.RECOGNIZED
        val borderColor = when {
            field.verificationStatus == ExtractionValidator.VerificationStatus.USER_REJECTED -> "#F87171"
            field.isVerifiedByUser -> "#10B981"
            field.confidenceState == ExtractionValidator.FieldConfidenceState.UNREADABLE -> "#F87171"
            needsAttention -> "#F59E0B"
            else -> "#1F2430"
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#111319"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor(borderColor))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.bottomMargin = dp(8) }
        }

        // Top row: label + plain-language status badge
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val tvLabel = TextView(this).apply {
            text = field.label
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_medium)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val statusColor = when {
            field.verificationStatus == ExtractionValidator.VerificationStatus.USER_REJECTED -> "#F87171"
            field.isVerifiedByUser -> "#10B981"
            field.confidenceState == ExtractionValidator.FieldConfidenceState.UNREADABLE -> "#F87171"
            needsAttention -> "#F59E0B"
            else -> "#9CA3AF"
        }
        val tvBadge = TextView(this).apply {
            text = DocumentReviewState.userFriendlyStatusLabel(field)
            setTextColor(Color.parseColor(statusColor))
            textSize = 11f
            typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_semibold)
        }
        topRow.addView(tvLabel)
        topRow.addView(tvBadge)
        card.addView(topRow)

        // Effective value
        val displayVal = when {
            field.verificationStatus == ExtractionValidator.VerificationStatus.USER_REJECTED -> "(Excluded by you)"
            field.effectiveValue.isBlank() -> "(Missing — tap Edit to enter)"
            else -> field.effectiveValue
        }
        val tvValue = TextView(this).apply {
            text = displayVal
            setTextColor(
                Color.parseColor(
                    if (field.verificationStatus == ExtractionValidator.VerificationStatus.USER_REJECTED) "#6B7280"
                    else "#F9FAFB"
                )
            )
            textSize = 15f
            typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_semibold)
            setPadding(0, dp(4), 0, dp(2))
        }
        card.addView(tvValue)

        // Distinguish original scan reading from corrected text
        if (field.verificationStatus == ExtractionValidator.VerificationStatus.USER_CORRECTED &&
            field.originalOcrText.isNotBlank()
        ) {
            val tvOriginal = TextView(this).apply {
                text = "From scan: ${field.originalOcrText}"
                setTextColor(Color.parseColor("#6B7280"))
                textSize = 11f
            }
            card.addView(tvOriginal)
        } else if (field.originalOcrText.isNotBlank() &&
            field.originalOcrText != field.extractedValue
        ) {
            val tvScanSource = TextView(this).apply {
                text = "Scan text: ${field.originalOcrText}"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 11f
            }
            card.addView(tvScanSource)
        }

        if (!field.validationReason.isNullOrBlank() && !field.isVerifiedByUser) {
            val tvReason = TextView(this).apply {
                text = field.validationReason
                setTextColor(Color.parseColor("#F59E0B"))
                textSize = 11f
                setPadding(0, dp(2), 0, 0)
            }
            card.addView(tvReason)
        }

        // Action row: Confirm, Edit, Reject, Show in scan
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        fun makeActionChip(label: String, textColor: String, bgColor: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(textColor))
                textSize = 11f
                typeface = ResourcesCompat.getFont(this@DocumentReviewActivity, R.font.doto_semibold)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(bgColor))
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = dp(8) }
                setOnClickListener { onClick() }
            }
        }

        if (field.extractedValue.isNotBlank() &&
            field.confidenceState != ExtractionValidator.FieldConfidenceState.UNREADABLE
        ) {
            actionRow.addView(
                makeActionChip("Accept", "#002113", "#10B981") {
                    validatedDoc = DocumentReviewState.acceptField(validatedDoc, field.fieldKey)
                    renderReviewUi()
                }
            )
        }
        actionRow.addView(
            makeActionChip("Edit", "#F9FAFB", "#171B24") {
                showEditFieldDialog(field)
            }
        )
        actionRow.addView(
            makeActionChip("Reject", "#F87171", "#171B24") {
                validatedDoc = DocumentReviewState.rejectField(validatedDoc, field.fieldKey)
                renderReviewUi()
            }
        )
        if (field.sourceBbox != null || pageImagePaths.size > 1) {
            actionRow.addView(
                makeActionChip("View in Scan", "#67E8F9", "#0B252E") {
                    if (!isPreviewVisible) {
                        isPreviewVisible = true
                        binding.zoomDocumentView.visibility = View.VISIBLE
                        binding.btnTogglePreview.text = "Hide"
                    }
                    if (field.pageNumber != currentPageNumber) {
                        loadPageBitmap(field.pageNumber)
                        setupPageTabs()
                    }
                    binding.zoomDocumentView.focusOnSourceBox(field.sourceBbox, needsAttention)
                }
            )
        }
        card.addView(actionRow)
        return card
    }

    private fun showEditFieldDialog(field: ExtractionValidator.ExtractedField) {
        val input = EditText(this).apply {
            setText(field.effectiveValue)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(Color.parseColor("#F9FAFB"))
            setHintTextColor(Color.parseColor("#6B7280"))
            setSelection(text.length)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Correct ${field.label}")
            .setMessage(
                if (field.originalOcrText.isNotBlank()) "Original scan text: ${field.originalOcrText}"
                else "Enter exact value from your document:"
            )
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                validatedDoc = DocumentReviewState.correctField(
                    validatedDoc,
                    field.fieldKey,
                    input.text?.toString().orEmpty()
                )
                renderReviewUi()
            }
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val KEY_VALIDATED_DOC_JSON = "validated_doc_json"
        const val KEY_IMAGE_PATHS = "image_paths"
        const val KEY_TYPE_UNCERTAIN = "type_uncertain"

        const val EXTRA_VERIFIED_DOC_JSON = "verified_doc_json"
        const val EXTRA_SELECTED_DOC_TYPE_ID = "selected_doc_type_id"
        const val EXTRA_RETAKE_REQUESTED = "retake_requested"

        fun createIntent(
            context: Context,
            validatedDoc: ExtractionValidator.ValidatedDocument,
            sourceImagePaths: List<String>,
            typeUncertain: Boolean
        ): Intent {
            return Intent(context, DocumentReviewActivity::class.java).apply {
                putExtra(KEY_VALIDATED_DOC_JSON, DocumentReviewState.encodeValidatedDocument(validatedDoc))
                putStringArrayListExtra(KEY_IMAGE_PATHS, ArrayList(sourceImagePaths))
                putExtra(KEY_TYPE_UNCERTAIN, typeUncertain)
            }
        }
    }
}
