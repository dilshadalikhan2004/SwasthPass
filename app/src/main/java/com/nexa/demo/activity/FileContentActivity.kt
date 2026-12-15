package com.nexa.demo.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.gyf.immersionbar.ktx.immersionBar
import com.nexa.demo.databinding.ActivityFileContentBinding
import com.nexa.demo.ui.ObsidianDotGridDrawable
import com.nexa.demo.utils.inflate
import com.nexa.demo.vault.VaultUiHelper
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableTheme
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileContentActivity : Activity() {

    private val binding by inflate<ActivityFileContentBinding>()
    private var filePath: String? = null
    private var promptContent: String? = null
    private var relativePathLabel: String? = null
    private var currentRawText: String = ""
    private var isEditing = false
    private lateinit var markwon: Markwon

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

        binding.main.background = ObsidianDotGridDrawable(resources.displayMetrics.density)
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val tableTheme = TableTheme.Builder()
            .tableBorderColor(Color.parseColor("#1F2430"))
            .tableBorderWidth(resources.displayMetrics.density.toInt().coerceAtLeast(1))
            .tableCellPadding((10 * resources.displayMetrics.density).toInt())
            .tableHeaderRowBackgroundColor(Color.parseColor("#171B24"))
            .tableEvenRowBackgroundColor(Color.parseColor("#111319"))
            .tableOddRowBackgroundColor(Color.parseColor("#0E1016"))
            .build()

        markwon = Markwon.builder(this)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(tableTheme))
            .usePlugin(LinkifyPlugin.create())
            .build()

        filePath = intent.getStringExtra(KEY_FILE_PATH)
        promptContent = intent.getStringExtra(KEY_PROMPT_CONTENT)
        relativePathLabel = intent.getStringExtra(KEY_RELATIVE_PATH)

        binding.btnBack.setOnClickListener {
            finish()
        }

        if (promptContent != null) {
            currentRawText = promptContent!!
            binding.tvDetailTitle.text = intent.getStringExtra(KEY_TITLE) ?: "System Prompt"
            binding.tvDetailSubtitle.text = "On-device Clinical Prompt"
            binding.tvMetaPath.text = relativePathLabel ?: "04_System_Prompt/hk_system_prompt.md"
            binding.tvMetaStats.text = "${currentRawText.length} chars · Read-only"
            binding.btnEditToggle.visibility = View.GONE
            binding.btnDeleteRecord.visibility = View.GONE
            binding.btnAskAboutRecord.visibility = View.GONE
            markwon.setMarkdown(binding.tvContent, currentRawText)
        } else if (filePath != null) {
            val file = File(filePath!!)
            val displayRel = relativePathLabel ?: file.parentFile?.name?.let { "$it/${file.name}" } ?: file.name
            val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date(file.lastModified()))
            binding.tvMetaPath.text = displayRel
            binding.tvMetaStats.text = "$dateStr · ${(file.length().coerceAtLeast(1L) / 1024.0).let { "%.1f KB".format(it) }} · Private"
            binding.tvDetailSubtitle.text = "$dateStr · Markdown"

            CoroutineScope(Dispatchers.IO).launch {
                val text = try {
                    file.readText()
                } catch (e: Exception) {
                    "Unable to read file: ${e.message}"
                }
                currentRawText = text
                val formattedTitle = VaultUiHelper.formatTitleFromFile(file, text)
                runOnUiThread {
                    binding.tvDetailTitle.text = formattedTitle
                    markwon.setMarkdown(binding.tvContent, text.ifBlank { "*Empty file*" })
                }
            }
        }

        binding.btnEditToggle.setOnClickListener {
            val targetPath = filePath ?: return@setOnClickListener
            if (!isEditing) {
                isEditing = true
                binding.etContentEditor.setText(currentRawText)
                binding.tvContent.visibility = View.GONE
                binding.etContentEditor.visibility = View.VISIBLE
                binding.btnEditToggle.text = "Save"
            } else {
                val updated = binding.etContentEditor.text.toString()
                try {
                    File(targetPath).writeText(updated)
                    currentRawText = updated
                    isEditing = false
                    binding.etContentEditor.visibility = View.GONE
                    binding.tvContent.visibility = View.VISIBLE
                    binding.btnEditToggle.text = "Edit"
                    markwon.setMarkdown(binding.tvContent, updated.ifBlank { "*Empty file*" })
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_RECORD_EDITED, true))
                    Toast.makeText(this, "Saved to Health Vault", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Error saving: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnDeleteRecord.setOnClickListener {
            val targetPath = filePath ?: return@setOnClickListener
            val title = binding.tvDetailTitle.text?.toString() ?: "this record"
            val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Move to Trash?")
                .setMessage("\"$title\" will be moved to Recently Deleted so you can restore it anytime.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Move to Trash") { _, _ ->
                    setResult(
                        RESULT_OK,
                        Intent().putExtra(EXTRA_DELETE_FILE_PATH, targetPath)
                    )
                    finish()
                }
                .create()
            dialog.show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#F87171"))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#9CA3AF"))
        }

        binding.btnAskAboutRecord.setOnClickListener {
            val title = binding.tvDetailTitle.text?.toString() ?: "this report"
            val rel = binding.tvMetaPath.text?.toString() ?: ""
            setResult(
                RESULT_OK,
                Intent()
                    .putExtra(EXTRA_ASK_ABOUT_FILE, rel)
                    .putExtra(EXTRA_ASK_ABOUT_TITLE, title)
            )
            finish()
        }
    }

    companion object {
        const val KEY_FILE_PATH = "file_path"
        const val KEY_PROMPT_CONTENT = "prompt_content"
        const val KEY_RELATIVE_PATH = "relative_path"
        const val KEY_TITLE = "title"
        const val EXTRA_RECORD_EDITED = "record_edited"
        const val EXTRA_DELETE_FILE_PATH = "delete_file_path"
        const val EXTRA_ASK_ABOUT_FILE = "ask_about_file"
        const val EXTRA_ASK_ABOUT_TITLE = "ask_about_title"

        fun createIntent(
            context: android.content.Context,
            filePath: String,
            relativePath: String? = null
        ): Intent {
            return Intent(context, FileContentActivity::class.java).apply {
                putExtra(KEY_FILE_PATH, filePath)
                if (relativePath != null) putExtra(KEY_RELATIVE_PATH, relativePath)
            }
        }

        fun createIntentWithPrompt(context: android.content.Context, promptContent: String): Intent {
            return Intent(context, FileContentActivity::class.java).apply {
                putExtra(KEY_PROMPT_CONTENT, promptContent)
            }
        }
    }
}
