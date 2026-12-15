// Copyright 2024-2026 Nexa AI, Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.nexa.demo

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.system.Os
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SimpleAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import com.gyf.immersionbar.ktx.immersionBar
import com.hjq.toast.Toaster
import com.liulishuo.okdownload.DownloadContext
import com.liulishuo.okdownload.DownloadTask
import com.liulishuo.okdownload.OkDownload
import com.liulishuo.okdownload.core.cause.EndCause
import com.liulishuo.okdownload.core.connection.DownloadOkHttp3Connection
import com.liulishuo.okdownload.kotlin.listener.createDownloadContextListener
import com.liulishuo.okdownload.kotlin.listener.createListener1
import com.nexa.demo.activity.DocumentReviewActivity
import com.nexa.demo.activity.DocumentScannerActivity
import com.nexa.demo.activity.FileContentActivity
import com.nexa.demo.bean.DownloadableFile
import com.nexa.demo.bean.DownloadableFileWithFallback
import com.nexa.demo.bean.DownloadState
import com.nexa.demo.bean.ModelData
import com.nexa.demo.bean.downloadableFiles
import com.nexa.demo.bean.downloadableFilesWithFallback
import com.nexa.demo.bean.getNexaManifest
import com.nexa.demo.bean.getNonExistModelFile
import com.nexa.demo.bean.getSupportPluginIds
import com.nexa.demo.bean.isNpuModel
import com.nexa.demo.bean.mmprojTokenFile
import com.nexa.demo.bean.modelDir
import com.nexa.demo.bean.modelFile
import com.nexa.demo.bean.tokenFile
import com.nexa.demo.bean.withFallbackUrls
import com.nexa.demo.databinding.ActivityMainBinding
import com.nexa.demo.databinding.DialogSelectPluginIdBinding
import com.nexa.demo.docai.DocumentClassifier
import com.nexa.demo.docai.DocumentReviewState
import com.nexa.demo.docai.DocumentSchemas
import com.nexa.demo.docai.ExtractionValidator
import com.nexa.demo.docai.HandwritingAssessor
import com.nexa.demo.docai.ImagePreprocessor
import com.nexa.demo.docai.OcrLayoutEngine
import com.nexa.demo.docai.VerifiedVaultWriter
import com.nexa.demo.engine.Gemma4Engine
import com.nexa.demo.listeners.CustomDialogInterface
import com.nexa.demo.pipeline.PipelineRouter
import com.nexa.demo.ui.ObsidianDotGridDrawable
import com.nexa.demo.ui.ObsidianDotMatrixView
import com.nexa.demo.ui.VaultRecordAdapter
import com.nexa.demo.utils.ExecShell
import com.nexa.demo.utils.ImgUtil
import com.nexa.demo.utils.ModelFileListingUtil
import com.nexa.demo.utils.PermissionUtil
import com.nexa.demo.utils.SpeechTextFormatter
import com.nexa.demo.utils.WavRecorder
import com.nexa.demo.utils.inflate
import com.nexa.demo.vault.SemanticVaultIndex
import com.nexa.demo.vault.VaultPipeline
import com.nexa.demo.vault.VaultUiHelper
import com.nexa.sdk.AsrWrapper
import com.nexa.sdk.CvWrapper
import com.nexa.sdk.EmbedderWrapper
import com.nexa.sdk.LlmWrapper
import com.nexa.sdk.NexaSdk
import com.nexa.sdk.RerankerWrapper
import com.nexa.sdk.VlmWrapper
import com.nexa.sdk.bean.AsrCreateInput
import com.nexa.sdk.bean.AsrTranscribeInput
import com.nexa.sdk.bean.CVCapability
import com.nexa.sdk.bean.CVCreateInput
import com.nexa.sdk.bean.CVModelConfig
import com.nexa.sdk.bean.ChatMessage
import com.nexa.sdk.bean.EmbedderCreateInput
import com.nexa.sdk.bean.EmbeddingConfig
import com.nexa.sdk.bean.LlmCreateInput
import com.nexa.sdk.bean.LlmStreamResult
import com.nexa.sdk.bean.ModelConfig
import com.nexa.sdk.bean.RerankConfig
import com.nexa.sdk.bean.RerankerCreateInput
import com.nexa.sdk.bean.VlmChatMessage
import com.nexa.sdk.bean.VlmContent
import com.nexa.sdk.bean.VlmCreateInput
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.SecureRandom
import java.security.cert.CertificateException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class MainActivity : FragmentActivity() {

    private val binding: ActivityMainBinding by inflate()
    private val modelLoadMutex = Mutex()
    private val autoLoadHandler = Handler(Looper.getMainLooper())
    private var downloadContext: DownloadContext? = null
    private var downloadState = DownloadState.IDLE
    private var downloadingModelData: ModelData? = null
    private var downloadWakeLock: android.os.PowerManager.WakeLock? = null
    private lateinit var spDownloaded: SharedPreferences
    private lateinit var llDownloading: LinearLayout
    private lateinit var tvDownloadProgress: TextView
    private lateinit var pbDownloading: ProgressBar
    private lateinit var spModelList: Spinner
    private lateinit var btnDownload: Button
    private lateinit var btnLoadModel: Button
    private lateinit var btnUnloadModel: Button
    private lateinit var btnStop: Button
    private lateinit var btnSelectModelFile: Button
    private lateinit var btnBrowseFiles: Button
    private enum class AppScreen {
        HOME, VAULT, CHAT, VOICE, SETTINGS
    }

    private var currentScreen = AppScreen.HOME
    private var previousScreen = AppScreen.HOME

    private lateinit var etInput: EditText
    private lateinit var btnAskDoctor: View
    private lateinit var btnSaveVault: View
    private lateinit var btnNewChat: View
    private lateinit var btnAddImage: View
    private var btnAudioRecord: View? = null
    private var hkSystemPrompt: String = ""

    private lateinit var tvHeaderTitle: TextView
    private lateinit var tvModelStatus: TextView
    private lateinit var llAdvancedControls: LinearLayout
    private lateinit var llEmptyState: View

    private lateinit var vaultAdapter: VaultRecordAdapter
    private var allVaultRecords: List<VaultUiHelper.VaultRecordItem> = emptyList()
    private var selectedVaultCategory: VaultUiHelper.VaultCategory = VaultUiHelper.VaultCategory.ALL
    private var lastRetrievedSources: List<String> = emptyList()

    private var ttsEngine: TextToSpeech? = null
    private var isTtsReady = false
    private var isTtsInitializing = false
    private var activeSpeakMessageId: String? = null
    private var activeFinalUtteranceId: String? = null
    private var pendingSpeakAfterInit: (() -> Unit)? = null
    private var ttsAudioFocusRequest: AudioFocusRequest? = null

    private var activeDownloadPercent: Int = 0
    private var activeModelSheetDownloadListener: ((String, Int) -> Unit)? = null

    private var isVoiceRecording = false
    private var voiceSeconds = 0
    private val voiceTimerHandler = Handler(Looper.getMainLooper())
    private val voiceTimerRunnable = object : Runnable {
        override fun run() {
            if (!isVoiceRecording) return
            voiceSeconds++
            val mins = voiceSeconds / 60
            val secs = voiceSeconds % 60
            binding.tvVoiceTimer.text = String.format(Locale.US, "%02d:%02d", mins, secs)
            voiceTimerHandler.postDelayed(this, 1000L)
        }
    }

    private val scannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val path = result.data!!.getStringExtra(DocumentScannerActivity.EXTRA_IMAGE_PATH)
                val autoAnalyze = result.data!!.getBooleanExtra(DocumentScannerActivity.EXTRA_AUTO_ANALYZE, false)
                if (!path.isNullOrBlank()) {
                    val capturedFile = File(path)
                    if (capturedFile.exists()) {
                        prepareAndAttachDocumentFile(capturedFile, autoAnalyze = autoAnalyze)
                    }
                }
            }
        }

    private val recordDetailLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val edited = result.data!!.getBooleanExtra(FileContentActivity.EXTRA_RECORD_EDITED, false)
                if (edited) {
                    semanticVaultIndex.invalidate()
                    refreshAllVaultViews()
                }
                val deletePath = result.data!!.getStringExtra(FileContentActivity.EXTRA_DELETE_FILE_PATH)
                if (!deletePath.isNullOrBlank()) {
                    moveFileToTrashWithUndo(File(deletePath))
                }
                val askRelPath = result.data!!.getStringExtra(FileContentActivity.EXTRA_ASK_ABOUT_FILE)
                val askTitle = result.data!!.getStringExtra(FileContentActivity.EXTRA_ASK_ABOUT_TITLE)
                if (!askRelPath.isNullOrBlank()) {
                    switchScreen(AppScreen.CHAT)
                    etInput.setText("Summarize and explain ${askTitle ?: askRelPath} ($askRelPath) from my Health Vault.")
                    btnAskDoctor.performClick()
                }
            } else {
                refreshAllVaultViews()
            }
        }

    private var pendingReviewDraftMarkdown: String? = null
    private var pendingReviewSourcePaths: List<String> = emptyList()

    private val documentReviewLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val data = result.data!!
                if (data.getBooleanExtra(DocumentReviewActivity.EXTRA_RETAKE_REQUESTED, false)) {
                    pendingReviewDraftMarkdown = null
                    pendingReviewSourcePaths = emptyList()
                    openDocumentScanner()
                    return@registerForActivityResult
                }
                val verifiedJson = data.getStringExtra(DocumentReviewActivity.EXTRA_VERIFIED_DOC_JSON)
                val typeId = data.getStringExtra(DocumentReviewActivity.EXTRA_SELECTED_DOC_TYPE_ID)
                val verifiedDoc = verifiedJson?.let { DocumentReviewState.decodeValidatedDocument(it) }
                val docType = DocumentClassifier.MedicalDocumentType.values()
                    .firstOrNull { it.id == typeId }
                    ?: DocumentClassifier.MedicalDocumentType.OTHER_MEDICAL_RECORD

                if (verifiedDoc != null) {
                    val sourcePaths = pendingReviewSourcePaths
                    pendingReviewDraftMarkdown = null
                    pendingReviewSourcePaths = emptyList()
                    val confirmedCount = verifiedDoc.fields.count { it.isVerifiedByUser }

                    modelScope.launch(Dispatchers.IO) {
                        val saved = VerifiedVaultWriter.saveVerifiedDocument(
                            healthVaultDir = healthVaultDir,
                            validatedDoc = verifiedDoc,
                            docType = docType,
                            sourceImagePaths = sourcePaths
                        )
                        if (saved != null) {
                            semanticVaultIndex.invalidate()
                        }
                        runOnUiThread {
                            refreshAllVaultViews()
                            if (saved != null) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "\u2705 Verified & filed â†’ ${saved.primaryRelativePath}",
                                    Toast.LENGTH_LONG
                                ).show()
                                streamResponseToChat(
                                    "**Verified & Saved (${docType.displayName})**\n\n" +
                                        "Confirmed **$confirmedCount** field${if (confirmedCount != 1) "s" else ""}.\n" +
                                        "- Filed to: `${saved.primaryRelativePath}`\n" +
                                        "- Provenance & source archived: `99_Archives/${verifiedDoc.documentId}/`"
                                )
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Verification incomplete â€” record not saved as verified.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            } else {
                // User cancelled review before verifying: preserve unverified OCR draft in 00_Inbox so scan isn't lost
                val draft = pendingReviewDraftMarkdown
                if (!draft.isNullOrBlank()) {
                    saveHealthRecord(draft)
                    refreshAllVaultViews()
                    Toast.makeText(this, "Saved unverified OCR draft to 00_Inbox", Toast.LENGTH_SHORT).show()
                }
                pendingReviewDraftMarkdown = null
                pendingReviewSourcePaths = emptyList()
            }
        }

    private lateinit var adapter: ChatAdapter
    private lateinit var bottomPanel: LinearLayout
    private lateinit var btnAudioDone: Button
    private lateinit var btnAudioCancel: Button

    private lateinit var scrollImages: HorizontalScrollView
    private lateinit var topScrollContainer: LinearLayout
    private lateinit var llLoading: LinearLayout
    private lateinit var vTip: View

    private lateinit var llmWrapper: LlmWrapper
    private lateinit var vlmWrapper: VlmWrapper
    var embedderWrapper: EmbedderWrapper? = null
    private lateinit var rerankerWrapper: RerankerWrapper
    private lateinit var cvWrapper: CvWrapper
    private lateinit var asrWrapper: AsrWrapper

    // Google AI Edge â€” Gemma 4 E2B via LiteRT-LM
    private var gemma4Engine: Gemma4Engine? = null
    private var isLoadGemmaModel = false
    private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeGenerationJob: Job? = null

    private val chatList = arrayListOf<ChatMessage>()
    private lateinit var llmSystemPrompt: ChatMessage
    private val vlmChatList = arrayListOf<VlmChatMessage>()
    private lateinit var vlmSystemPrompty: VlmChatMessage
    private var modelList: List<ModelData> = emptyList()
    private var selectModelId = ""

    private var isLoadLlmModel = false
    private var nexaSdkInitError: String? = null
    private var isLoadVlmModel = false
    private var isLoadEmbedderModel = false
    private var isLoadRerankerModel = false
    private var isLoadCVModel = false
    private var isLoadAsrModel = false

    private var enableThinking = false

    // Think-tag stripping regex for VLM/LLM outputs
    private val thinkTagRegex = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)
    private val openThinkTagRegex = Regex("<think>.*", RegexOption.DOT_MATCHES_ALL)

    // Track last VLM extraction for cross-model pipeline
    private var lastVlmExtraction: String? = null

    // Throttle UI updates to prevent screen flickering during streaming
    private var lastUiUpdateMs = 0L
    private val UI_UPDATE_INTERVAL_MS = 80L

    // Garbage detection: stop stream if output is degenerate
    private var lastTokenForRepeatCheck = ""
    private var repeatTokenCount = 0
    private val MAX_REPEAT_TOKENS = 8
    private var streamStopRequested = false

    private var wavRecorder: WavRecorder? = null
    private var audioFile: File? = null

    private val savedImageFiles = mutableListOf<File>()
    private val preparedDocumentMap = linkedMapOf<String, ImagePreprocessor.PreparedDocumentImage>()
    private val messages = arrayListOf<Message>()

    // Manual model file selection
    private var manualModelFilePath: String? = null

    // Health Vault & EmbedGemma semantic index
    private lateinit var healthVaultDir: File
    private val semanticVaultIndex = SemanticVaultIndex()
    private var mockScanInProgress = false

    // Callbacks for setup flow downloads
    private var setupDownloadCompletion: ((Boolean) -> Unit)? = null
    private var setupDownloadProgress: ((Int) -> Unit)? = null

    private var photoUri: Uri? = null
    private var photoFile: File? = null

    private val essentialModelIds = listOf(
        "gemma4-e2b",          // Brain â€” Gemma 4 E2B via LiteRT-LM (Google AI Edge)
        "paddleocr-npu",       // Scanner â€” document OCR
        "parakeet-tdt-npu"     // Voice â€” speech-to-text
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        immersionBar {
            statusBarColorInt(Color.parseColor("#08090C"))
            navigationBarColorInt(Color.parseColor("#08090C"))
            statusBarDarkFont(false)
            navigationBarDarkIcon(false)
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        initTtsEngine()
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1002)
        okdownload()
        initHealthVault()
        initData()
        initView()
        setListeners()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentScreen != AppScreen.HOME) {
                    val backTarget = if (currentScreen == AppScreen.VOICE && previousScreen == AppScreen.CHAT) {
                        AppScreen.CHAT
                    } else {
                        AppScreen.HOME
                    }
                    switchScreen(backTarget)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        checkFirstLaunch()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            voiceTimerHandler.removeCallbacksAndMessages(null)
            try { wavRecorder?.stopRecording() } catch (_: Exception) {}
            try {
                stopTtsPlayback()
                ttsEngine?.shutdown()
                ttsEngine = null
            } catch (_: Exception) {}
            activeGenerationJob?.cancel()
            releaseDownloadWakeLock()
            if (isLoadGemmaModel) {
                gemma4Engine?.close()
                gemma4Engine = null
            }
            if (isLoadLlmModel) llmWrapper.destroy()
            if (isLoadVlmModel) vlmWrapper.destroy()
            if (isLoadCVModel) cvWrapper.destroy()
            if (isLoadEmbedderModel) embedderWrapper?.destroy()
            if (isLoadAsrModel) asrWrapper.destroy()
            if (isLoadRerankerModel) rerankerWrapper.destroy()
        } catch (_: Exception) {
        }
    }

    private fun resetLoadState() {
        isLoadGemmaModel = false
        isLoadLlmModel = false
        isLoadVlmModel = false
        isLoadEmbedderModel = false
        isLoadRerankerModel = false
        isLoadCVModel = false
        isLoadAsrModel = false
    }

    private fun currentCapabilities(): PipelineRouter.LoadedCapabilities =
        PipelineRouter.LoadedCapabilities(
            hasGemma = isLoadGemmaModel && gemma4Engine?.isInitialised == true,
            hasNexaLlm = isLoadLlmModel,
            hasOcr = isLoadCVModel,
            hasVlm = isLoadVlmModel,
            hasAsr = isLoadAsrModel,
            hasEmbedder = isLoadEmbedderModel && embedderWrapper != null,
            hasReranker = isLoadRerankerModel
        )

    private fun hasLoadedModel(): Boolean = currentCapabilities().hasAnyModel

    private fun initView() {
        binding.mainRoot.background = ObsidianDotGridDrawable(resources.displayMetrics.density)
        var lastImeVisible = false
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainSafeArea) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = ime.bottom > bars.bottom
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))

            val dockLp = binding.chatInputDock.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            if (dockLp != null) {
                val targetMargin = dp(if (imeVisible) 8 else 16)
                if (dockLp.bottomMargin != targetMargin) {
                    dockLp.bottomMargin = targetMargin
                    binding.chatInputDock.layoutParams = dockLp
                }
            }
            if (imeVisible && !lastImeVisible && currentScreen == AppScreen.CHAT && messages.isNotEmpty()) {
                binding.rvChat.post {
                    if (messages.isNotEmpty()) {
                        binding.rvChat.scrollToPosition(messages.size - 1)
                    }
                }
            }
            lastImeVisible = imeVisible
            insets
        }
        ViewCompat.requestApplyInsets(binding.mainSafeArea)

        adapter = ChatAdapter(
            messages = messages,
            onSourceClick = { relPath ->
                val target = File(healthVaultDir, relPath)
                if (target.exists()) {
                    openVaultRecord(target, relPath)
                } else {
                    Toast.makeText(this, "Source file not found: $relPath", Toast.LENGTH_SHORT).show()
                }
            },
            onSaveClick = { msg ->
                if (msg.content.isNotBlank()) {
                    saveHealthRecord(msg.content)
                    refreshAllVaultViews()
                }
            },
            onSpeakClick = { msg ->
                handleSpeakMessage(msg)
            },
            onSpeakLongClick = {
                showTtsVoicePicker()
            }
        )
        binding.rvChat.adapter = adapter

        llDownloading = findViewById(R.id.ll_downloading)
        tvDownloadProgress = findViewById(R.id.tv_download_progress)
        pbDownloading = findViewById(R.id.pb_downloading)
        spModelList = findViewById(R.id.sp_model_list)
        spModelList.adapter = SimpleAdapter(
            this,
            modelList.map { mapOf("displayName" to it.displayName) },
            R.layout.item_model,
            arrayOf("displayName"),
            intArrayOf(R.id.tv_model_id)
        )
        spModelList.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?, view: View?, position: Int, id: Long
            ) {
                if (position in modelList.indices) {
                    selectModelId = modelList[position].id
                    manualModelFilePath = null
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                selectModelId = ""
            }
        }
        btnDownload = findViewById(R.id.btn_download)
        btnLoadModel = findViewById(R.id.btn_load_model)
        btnUnloadModel = findViewById(R.id.btn_unload_model)
        btnStop = findViewById(R.id.btn_stop)
        btnSelectModelFile = findViewById(R.id.btn_select_model_file)
        btnBrowseFiles = findViewById(R.id.btn_browse_files)
        etInput = findViewById(R.id.et_input)
        btnAddImage = findViewById(R.id.btn_add_image)
        btnAudioRecord = findViewById(R.id.btn_voice)

        tvHeaderTitle = findViewById(R.id.tv_header_title)
        tvModelStatus = findViewById(R.id.tv_model_status)
        llAdvancedControls = findViewById(R.id.ll_advanced_controls)
        llEmptyState = findViewById(R.id.ll_empty_state)

        // Highlight "check today?" in emerald matching AIDoctorChatEmpty
        val emptyPrompt = "What would you like to check today?"
        val spannable = SpannableString(emptyPrompt)
        val idx = emptyPrompt.indexOf("check today?")
        if (idx >= 0) {
            spannable.setSpan(
                ForegroundColorSpan(Color.parseColor("#10B981")),
                idx,
                idx + "check today?".length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.tvChatEmptyHeadline.text = spannable

        // Long-press header to toggle advanced mode
        tvHeaderTitle.setOnLongClickListener {
            toggleAdvancedMode()
            true
        }
        tvModelStatus.setOnClickListener { showModelPicker() }
        binding.btnChatModelPill.setOnClickListener { showModelPicker() }
        binding.btnChatBack.setOnClickListener { switchScreen(AppScreen.HOME) }
        binding.btnChatMore.setOnClickListener { showChatOverflowSheet() }

        tvModelStatus.text = "On-device AI Â· Health Vault Ready"

        bottomPanel = findViewById(R.id.bottom_panel)
        btnAudioCancel = findViewById(R.id.btn_audio_cancel)
        btnAudioDone = findViewById(R.id.btn_audio_done)

        btnAskDoctor = findViewById(R.id.btn_ask_doctor)
        btnSaveVault = findViewById(R.id.btn_save_vault)
        btnNewChat = findViewById(R.id.btn_new_chat)
        scrollImages = findViewById(R.id.scroll_images)
        topScrollContainer = findViewById(R.id.ll_images_container)
        llLoading = findViewById(R.id.ll_loading)
        vTip = findViewById(R.id.v_tip)

        setupNavigationDock()
        setupHomeScreen()
        setupVaultScreen()
        setupVoiceScreen()
        setupSettingsScreen()
        refreshAllVaultViews()
        refreshModelStatusViews()
        switchScreen(AppScreen.HOME)
        updateEmptyState()

        btnAudioCancel.setOnClickListener { stopRecord(true) }
        btnAudioDone.setOnClickListener { stopRecord(false) }

        findViewById<Button>(R.id.btn_test).setOnClickListener {
            Thread {
                val exeFile = File(filesDir, "nexa_test_llm")
                try {
                    val chmodProcess = Runtime.getRuntime().exec("chmod 755 " + exeFile.absolutePath)
                    chmodProcess.waitFor()
                } catch (_: Exception) {}
                ExecShell().executeCommand(arrayOf("cat", "/sys/devices/soc0/sku"))?.forEach {
                    Log.d("nfl", "cmd:$it")
                }
            }.start()
        }

        findViewById<View>(R.id.v_tip).setOnClickListener {
            Toast.makeText(this, "please unload model first", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openDocumentScanner() {
        scannerLauncher.launch(Intent(this, DocumentScannerActivity::class.java))
    }

    private fun openVaultRecord(file: File, relativePath: String? = null) {
        val rel = relativePath ?: try {
            file.relativeTo(healthVaultDir).path.replace('\\', '/')
        } catch (_: Exception) {
            file.name
        }
        recordDetailLauncher.launch(FileContentActivity.createIntent(this, file.absolutePath, rel))
    }

    private fun setupNavigationDock() {
        binding.navHome.setOnClickListener { switchScreen(AppScreen.HOME) }
        binding.navVault.setOnClickListener { switchScreen(AppScreen.VAULT) }
        binding.navChat.setOnClickListener { switchScreen(AppScreen.CHAT) }
        binding.navSettings.setOnClickListener { switchScreen(AppScreen.SETTINGS) }
    }

    private fun switchScreen(target: AppScreen) {
        if (currentScreen != target) {
            previousScreen = currentScreen
        }
        currentScreen = target

        binding.screenHome.visibility = if (target == AppScreen.HOME) View.VISIBLE else View.GONE
        binding.screenVault.visibility = if (target == AppScreen.VAULT) View.VISIBLE else View.GONE
        binding.screenChat.visibility = if (target == AppScreen.CHAT) View.VISIBLE else View.GONE
        binding.screenVoice.visibility = if (target == AppScreen.VOICE) View.VISIBLE else View.GONE
        binding.screenSettings.visibility = if (target == AppScreen.SETTINGS) View.VISIBLE else View.GONE

        binding.navDock.visibility = when (target) {
            AppScreen.HOME, AppScreen.VAULT, AppScreen.SETTINGS -> View.VISIBLE
            AppScreen.CHAT, AppScreen.VOICE -> View.GONE
        }

        val activeBg = R.drawable.bg_obsidian_pill_white
        val idleBg = R.drawable.bg_obsidian_pill_surface
        val activeTint = android.content.res.ColorStateList.valueOf(Color.parseColor("#08090C"))
        val idleTint = android.content.res.ColorStateList.valueOf(Color.parseColor("#9CA3AF"))

        binding.navHome.setBackgroundResource(if (target == AppScreen.HOME) activeBg else idleBg)
        binding.ivNavHome.imageTintList = if (target == AppScreen.HOME) activeTint else idleTint

        binding.navVault.setBackgroundResource(if (target == AppScreen.VAULT) activeBg else idleBg)
        binding.ivNavVault.imageTintList = if (target == AppScreen.VAULT) activeTint else idleTint

        binding.navChat.setBackgroundResource(if (target == AppScreen.CHAT) activeBg else idleBg)
        binding.ivNavChat.imageTintList = if (target == AppScreen.CHAT) activeTint else idleTint

        binding.navSettings.setBackgroundResource(if (target == AppScreen.SETTINGS) activeBg else idleBg)
        binding.ivNavSettings.imageTintList = if (target == AppScreen.SETTINGS) activeTint else idleTint

        if (target == AppScreen.HOME || target == AppScreen.VAULT) {
            refreshAllVaultViews()
        }
        if (target == AppScreen.SETTINGS) {
            refreshSettingsSummary()
        }
        if (target == AppScreen.VOICE) {
            refreshVoiceStatusUi()
        }
        refreshModelStatusViews()
    }

    private fun setupHomeScreen() {
        binding.cardHomePulse.setOnClickListener { switchScreen(AppScreen.VAULT) }
        binding.tileHomeVault.setOnClickListener { switchScreen(AppScreen.VAULT) }
        binding.tileHomeScan.setOnClickListener { openDocumentScanner() }
        binding.tileHomeChat.setOnClickListener { switchScreen(AppScreen.CHAT) }
        binding.tileHomeVoice.setOnClickListener { switchScreen(AppScreen.VOICE) }
        binding.tileHomeEmergency.setOnClickListener {
            startActivity(com.nexa.demo.activity.ClinicalHubActivity.createIntent(this, com.nexa.demo.activity.ClinicalHubActivity.TAB_EMERGENCY))
        }
        binding.tileHomeJourney.setOnClickListener {
            startActivity(com.nexa.demo.activity.ClinicalHubActivity.createIntent(this, com.nexa.demo.activity.ClinicalHubActivity.TAB_JOURNEY))
        }
        binding.tileHomeMedicines.setOnClickListener {
            startActivity(com.nexa.demo.activity.ClinicalHubActivity.createIntent(this, com.nexa.demo.activity.ClinicalHubActivity.TAB_MEDICINES))
        }
        binding.tileHomeVisit.setOnClickListener {
            startActivity(com.nexa.demo.activity.ClinicalHubActivity.createIntent(this, com.nexa.demo.activity.ClinicalHubActivity.TAB_VISIT))
        }
        binding.tileHomeChecker.setOnClickListener {
            startActivity(com.nexa.demo.activity.ClinicalHubActivity.createIntent(this, com.nexa.demo.activity.ClinicalHubActivity.TAB_CHECKER))
        }

        binding.homeStatusDot.animate()
            .alpha(0.45f)
            .setDuration(1200L)
            .withEndAction {
                binding.homeStatusDot.animate().alpha(1f).setDuration(1200L).start()
            }
            .start()
    }

    private fun setupVaultScreen() {
        vaultAdapter = VaultRecordAdapter(
            onItemClick = { record ->
                openVaultRecord(record.file, record.relativePath)
            },
            onDeleteClick = { record ->
                confirmAndTrashVaultRecord(record)
            }
        )
        binding.rvVaultRecords.adapter = vaultAdapter

        binding.btnVaultAdd.setOnClickListener { openDocumentScanner() }
        binding.btnVaultTrash.setOnClickListener { showVaultTrashSheet() }
        binding.btnVaultRecentlyDeleted.setOnClickListener { showVaultTrashSheet() }
        binding.btnVaultOrganizeInbox.setOnClickListener {
            switchScreen(AppScreen.CHAT)
            runInboxHousekeeping()
        }

        binding.vaultTabAll.setOnClickListener {
            selectedVaultCategory = VaultUiHelper.VaultCategory.ALL
            applyVaultFilter()
        }
        binding.vaultTabLabs.setOnClickListener {
            selectedVaultCategory = VaultUiHelper.VaultCategory.LABS
            applyVaultFilter()
        }
        binding.vaultTabRx.setOnClickListener {
            selectedVaultCategory = VaultUiHelper.VaultCategory.RX
            applyVaultFilter()
        }
        binding.vaultTabNotes.setOnClickListener {
            selectedVaultCategory = VaultUiHelper.VaultCategory.NOTES
            applyVaultFilter()
        }

        binding.etVaultSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyVaultFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun refreshAllVaultViews() {
        if (!::healthVaultDir.isInitialized || !healthVaultDir.exists()) return
        allVaultRecords = VaultUiHelper.collectVaultRecords(healthVaultDir)
        val inboxCount = allVaultRecords.count { it.isInboxOrNew }

        // Update Home Dashboard Hero & Bento Tiles with real data
        val pulseSummary = VaultUiHelper.buildVaultPulseSummary(healthVaultDir, allVaultRecords)
        binding.tvHomeScore.text = pulseSummary.totalRecords.toString()
        binding.tvHomeScoreUnit.text = if (pulseSummary.totalRecords == 1) "record" else "records"
        binding.tvHomeScoreCaption.text = if (inboxCount > 0) "VAULT PULSE Â· $inboxCount NEW" else "VAULT PULSE"
        binding.tvHomeScoreCaption.setTextColor(
            ContextCompat.getColor(
                this,
                if (inboxCount > 0) R.color.obsidian_secondary else R.color.obsidian_primary
            )
        )
        binding.tvHomePulseDetail.text = pulseSummary.statusHeadline
        binding.homeDotMatrix.setColumns(VaultUiHelper.buildRealPillarColumns(pulseSummary))
        binding.tvPulseColSystems.text = "Systems Â· ${pulseSummary.systemsCount}"
        binding.tvPulseColRx.text = "Rx Â· ${pulseSummary.protocolsCount}"
        binding.tvPulseColTimeline.text = "Timeline Â· ${pulseSummary.timelineCount}"
        binding.tvPulseColInbox.text = "Inbox Â· ${pulseSummary.inboxCount}"
        binding.tvTileVaultCount.text = allVaultRecords.size.toString()
        binding.tvTileVaultBadge.text = if (inboxCount > 0) "$inboxCount new" else "${allVaultRecords.size} files"

        val audioDir = File(filesDir, "audio")
        val audioClips = audioDir.listFiles()?.count { it.isFile && it.extension.equals("wav", true) } ?: 0
        binding.tvTileVoiceStat.text = if (audioClips > 0) "$audioClips clip${if (audioClips != 1) "s" else ""}" else if (isLoadAsrModel) "Ready" else "ASR"

        // Update Health Vault counts
        binding.tvVaultCountAll.text = allVaultRecords.size.toString()
        binding.tvVaultCountLabs.text = allVaultRecords.count { it.category == VaultUiHelper.VaultCategory.LABS }.toString()
        binding.tvVaultCountRx.text = allVaultRecords.count { it.category == VaultUiHelper.VaultCategory.RX }.toString()
        binding.tvVaultCountNotes.text = allVaultRecords.count { it.category == VaultUiHelper.VaultCategory.NOTES }.toString()

        if (inboxCount > 0) {
            binding.btnVaultOrganizeInbox.visibility = View.VISIBLE
            binding.tvVaultOrganizeLabel.text = "Organize $inboxCount Inbox record${if (inboxCount != 1) "s" else ""} into Vault"
        } else {
            binding.btnVaultOrganizeInbox.visibility = View.GONE
        }

        val trashedRecords = VaultUiHelper.listTrashedRecords(healthVaultDir)
        if (trashedRecords.isNotEmpty()) {
            binding.btnVaultRecentlyDeleted.visibility = View.VISIBLE
            binding.tvVaultTrashLabel.text =
                "Recently Deleted (${trashedRecords.size}) Â· Tap to restore"
            binding.btnVaultTrash.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.obsidian_secondary)
            )
        } else {
            binding.btnVaultRecentlyDeleted.visibility = View.GONE
            binding.btnVaultTrash.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.obsidian_on_surface_variant)
            )
        }

        if (::vaultAdapter.isInitialized) {
            applyVaultFilter()
        }

        // Refresh lightweight live counts on Home Care & Insights cards
        try {
            val journeys = com.nexa.demo.health.HealthJourneyEngine.collectJourneys(healthVaultDir)
            val flagged = journeys.count { it.hasOutOfRange }
            binding.tvHomeJourneySub.text = if (journeys.isEmpty()) "Biomarker trends"
            else if (flagged > 0) "${journeys.size} tracked Â· $flagged flagged"
            else "${journeys.size} biomarkers"

            val meds = com.nexa.demo.health.MedicineCompanionEngine.syncAndLoadMedications(healthVaultDir, filesDir)
            val pendingMeds = meds.count { it.status == com.nexa.demo.health.MedicineCompanionEngine.MedStatus.PENDING_CONFIRMATION }
            val activeMeds = meds.count { it.status == com.nexa.demo.health.MedicineCompanionEngine.MedStatus.ACTIVE }
            binding.tvHomeMedsSub.text = when {
                pendingMeds > 0 -> "$pendingMeds to confirm"
                activeMeds > 0 -> "$activeMeds active"
                else -> "Rx tracker"
            }

            val issues = com.nexa.demo.health.HealthRecordChecker.runAudit(healthVaultDir, filesDir)
            val openIssues = issues.count { !it.isResolved }
            binding.tvHomeCheckerSub.text = if (openIssues > 0) "$openIssues to review" else "All clear"
        } catch (_: Exception) {
        }
    }

    private fun confirmAndTrashVaultRecord(record: VaultUiHelper.VaultRecordItem) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Move to Trash?")
            .setMessage("\"${record.title}\" will be moved to Recently Deleted so you can restore it anytime.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Move to Trash") { _, _ ->
                moveFileToTrashWithUndo(record.file)
            }
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#F87171"))
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#9CA3AF"))
    }

    private fun moveFileToTrashWithUndo(targetFile: File) {
        if (!::healthVaultDir.isInitialized) return
        val trashed = VaultUiHelper.moveRecordToTrash(healthVaultDir, targetFile)
        if (trashed == null) {
            Toast.makeText(this, "Could not move record to Trash", Toast.LENGTH_SHORT).show()
            return
        }
        semanticVaultIndex.invalidate()
        refreshAllVaultViews()

        val snackbar = Snackbar.make(
            binding.mainRoot,
            "Moved \"${trashed.title}\" to Trash",
            Snackbar.LENGTH_LONG
        )
        if (binding.navDock.visibility == View.VISIBLE) {
            snackbar.anchorView = binding.navDock
        }
        snackbar.setBackgroundTint(Color.parseColor("#171B24"))
        snackbar.setTextColor(Color.parseColor("#F9FAFB"))
        snackbar.setActionTextColor(Color.parseColor("#10B981"))
        snackbar.setAction("Undo") {
            val restored = VaultUiHelper.restoreTrashedRecord(healthVaultDir, trashed)
            if (restored != null) {
                semanticVaultIndex.invalidate()
                refreshAllVaultViews()
                Toast.makeText(this, "Restored \"${trashed.title}\"", Toast.LENGTH_SHORT).show()
            }
        }
        snackbar.show()
    }

    private fun showVaultTrashSheet() {
        if (!::healthVaultDir.isInitialized) return
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        sheet.setContentView(root)

        fun renderSheet() {
            root.removeAllViews()
            val trashedItems = VaultUiHelper.listTrashedRecords(healthVaultDir)

            val handle = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                    it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                    it.bottomMargin = dp(14)
                }
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
            }
            root.addView(handle)

            val headerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(12) }
            }
            val tvHeader = TextView(this).apply {
                text = "Recently Deleted (${trashedItems.size})"
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 18f
                typeface = androidx.core.content.res.ResourcesCompat.getFont(this@MainActivity, R.font.doto_semibold)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            headerRow.addView(tvHeader)

            if (trashedItems.isNotEmpty()) {
                val tvRestoreAll = TextView(this).apply {
                    text = "Restore All"
                    setTextColor(Color.parseColor("#10B981"))
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        var restoredCount = 0
                        trashedItems.forEach { item ->
                            if (VaultUiHelper.restoreTrashedRecord(healthVaultDir, item) != null) {
                                restoredCount++
                            }
                        }
                        semanticVaultIndex.invalidate()
                        refreshAllVaultViews()
                        Toast.makeText(
                            this@MainActivity,
                            "Restored $restoredCount record${if (restoredCount != 1) "s" else ""}",
                            Toast.LENGTH_SHORT
                        ).show()
                        sheet.dismiss()
                    }
                }
                headerRow.addView(tvRestoreAll)
            }
            root.addView(headerRow)

            if (trashedItems.isEmpty()) {
                val tvEmpty = TextView(this).apply {
                    text = "No deleted records. Items you delete from your Health Vault are kept here so you can restore them anytime."
                    setTextColor(Color.parseColor("#9CA3AF"))
                    textSize = 13f
                    setPadding(0, dp(12), 0, dp(16))
                }
                root.addView(tvEmpty)
            } else {
                val scroll = ScrollView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).also { it.weight = 1f }
                }
                val listContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }

                for (item in trashedItems) {
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_obsidian_card)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.bottomMargin = dp(8) }
                    }

                    val tvTitle = TextView(this).apply {
                        text = item.title
                        setTextColor(Color.parseColor("#F9FAFB"))
                        textSize = 15f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    val tvMeta = TextView(this).apply {
                        text = "Deleted ${item.deletedLabel} Â· ${item.originalRelativePath}"
                        setTextColor(Color.parseColor("#9CA3AF"))
                        textSize = 11f
                    }
                    val tvSummary = TextView(this).apply {
                        text = item.summary
                        setTextColor(Color.parseColor("#9CA3AF"))
                        textSize = 12f
                        maxLines = 2
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.topMargin = dp(4) }
                    }

                    val actionsRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.topMargin = dp(10) }
                    }

                    val btnRestore = TextView(this).apply {
                        text = "Restore"
                        setTextColor(Color.parseColor("#002113"))
                        textSize = 12f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(Color.parseColor("#10B981"))
                            cornerRadius = dp(8).toFloat()
                        }
                        setPadding(dp(14), dp(7), dp(14), dp(7))
                        setOnClickListener {
                            val restored = VaultUiHelper.restoreTrashedRecord(healthVaultDir, item)
                            if (restored != null) {
                                semanticVaultIndex.invalidate()
                                refreshAllVaultViews()
                                Toast.makeText(
                                    this@MainActivity,
                                    "Restored \"${item.title}\"",
                                    Toast.LENGTH_SHORT
                                ).show()
                                renderSheet()
                            }
                        }
                    }

                    val btnDeleteForever = TextView(this).apply {
                        text = "Delete Forever"
                        setTextColor(Color.parseColor("#F87171"))
                        textSize = 12f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setPadding(dp(14), dp(7), dp(14), dp(7))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.marginStart = dp(10) }
                        setOnClickListener {
                            val confirm = AlertDialog.Builder(
                                this@MainActivity,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert
                            )
                                .setTitle("Delete Forever?")
                                .setMessage("\"${item.title}\" will be permanently deleted and cannot be recovered.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Delete") { _, _ ->
                                    VaultUiHelper.permanentlyDeleteTrashedRecord(item)
                                    refreshAllVaultViews()
                                    renderSheet()
                                }
                                .create()
                            confirm.show()
                            confirm.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#F87171"))
                            confirm.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#9CA3AF"))
                        }
                    }

                    actionsRow.addView(btnRestore)
                    actionsRow.addView(btnDeleteForever)

                    card.addView(tvTitle)
                    card.addView(tvMeta)
                    card.addView(tvSummary)
                    card.addView(actionsRow)
                    listContainer.addView(card)
                }

                scroll.addView(listContainer)
                root.addView(scroll)

                val tvEmptyTrash = TextView(this).apply {
                    text = "Empty Trash"
                    setTextColor(Color.parseColor("#F87171"))
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setPadding(0, dp(12), 0, dp(4))
                    setOnClickListener {
                        val confirm = AlertDialog.Builder(
                            this@MainActivity,
                            android.R.style.Theme_DeviceDefault_Dialog_Alert
                        )
                            .setTitle("Empty Trash?")
                            .setMessage("Permanently delete all ${trashedItems.size} item(s) in Recently Deleted?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Empty Trash") { _, _ ->
                                VaultUiHelper.emptyTrash(healthVaultDir)
                                refreshAllVaultViews()
                                sheet.dismiss()
                            }
                            .create()
                        confirm.show()
                        confirm.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#F87171"))
                        confirm.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#9CA3AF"))
                    }
                }
                root.addView(tvEmptyTrash)
            }
        }

        renderSheet()
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()
    }

    private fun applyVaultFilter() {
        binding.vaultTabAll.setBackgroundResource(
            if (selectedVaultCategory == VaultUiHelper.VaultCategory.ALL) R.drawable.bg_obsidian_filter_selected else R.drawable.bg_obsidian_filter_unselected
        )
        binding.vaultTabLabs.setBackgroundResource(
            if (selectedVaultCategory == VaultUiHelper.VaultCategory.LABS) R.drawable.bg_obsidian_filter_selected else R.drawable.bg_obsidian_filter_unselected
        )
        binding.vaultTabRx.setBackgroundResource(
            if (selectedVaultCategory == VaultUiHelper.VaultCategory.RX) R.drawable.bg_obsidian_filter_selected else R.drawable.bg_obsidian_filter_unselected
        )
        binding.vaultTabNotes.setBackgroundResource(
            if (selectedVaultCategory == VaultUiHelper.VaultCategory.NOTES) R.drawable.bg_obsidian_filter_selected else R.drawable.bg_obsidian_filter_unselected
        )

        val query = binding.etVaultSearch.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
        val filtered = allVaultRecords.filter { item ->
            val matchesCat = selectedVaultCategory == VaultUiHelper.VaultCategory.ALL || item.category == selectedVaultCategory
            val matchesText = query.isEmpty() ||
                item.title.lowercase(Locale.US).contains(query) ||
                item.relativePath.lowercase(Locale.US).contains(query) ||
                item.summary.lowercase(Locale.US).contains(query)
            matchesCat && matchesText
        }

        vaultAdapter.submitList(filtered)
        binding.tvVaultEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setupVoiceScreen() {
        binding.btnVoiceBack.setOnClickListener {
            if (isVoiceRecording) stopVoiceCapture(cancel = true)
            switchScreen(if (previousScreen == AppScreen.CHAT) AppScreen.CHAT else AppScreen.HOME)
        }
        binding.btnVoiceToggle.setOnClickListener {
            if (!isVoiceRecording) {
                startVoiceCapture()
            } else {
                stopVoiceCapture(cancel = false)
            }
        }
        binding.btnVoiceStop.setOnClickListener {
            if (isVoiceRecording) {
                stopVoiceCapture(cancel = false)
            } else {
                audioFile = null
                binding.tvVoiceTimer.text = "00:00"
                binding.tvVoiceStatus.text = "Ready to record"
                binding.tvVoiceTranscript.text = "Tap Record below to capture speech or import an audio clip. Parakeet ASR transcribes locally with zero cloud upload."
            }
        }
        binding.btnVoiceImport.setOnClickListener {
            if (!isLoadAsrModel) {
                Toast.makeText(this, "Load Parakeet ASR in Models to transcribe audio", Toast.LENGTH_LONG).show()
                showModelPicker()
            } else {
                openAudioFilePicker()
            }
        }
        binding.btnVoiceSaveAsk.setOnClickListener {
            if (isVoiceRecording) {
                stopVoiceCapture(cancel = false)
                return@setOnClickListener
            }
            val clip = audioFile
            if (clip == null || !clip.exists()) {
                Toast.makeText(this, "Record or import audio first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!isLoadAsrModel) {
                Toast.makeText(this, "Load Parakeet ASR first â€” opening Models", Toast.LENGTH_LONG).show()
                showModelPicker()
                return@setOnClickListener
            }
            switchScreen(AppScreen.CHAT)
            etInput.setText("Transcribe and analyze this medical voice note.")
            btnAskDoctor.performClick()
        }
    }

    private fun refreshVoiceStatusUi() {
        binding.tvVoiceAsrStatus.text = if (isLoadAsrModel) "Parakeet ASR Â· Ready" else "Parakeet ASR Â· Tap Models to load"
        binding.tvVoiceTranscriptEngine.text = if (isLoadAsrModel) "PARAKEET ASR Â· READY" else "NOT LOADED"
    }

    private fun startVoiceCapture() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1002)
            return
        }
        val audioDir = File(filesDir, "audio").apply { if (!exists()) mkdirs() }
        val file = File(audioDir, "audio_${System.currentTimeMillis()}.wav")
        audioFile = file
        isVoiceRecording = true
        voiceSeconds = 0
        binding.tvVoiceTimer.text = "00:00"
        binding.tvVoiceStatus.text = "Recording consultation"
        binding.voiceStatusDot.setBackgroundResource(R.drawable.bg_obsidian_dot_error)
        binding.btnVoiceToggle.setImageResource(R.drawable.ic_sym_pause)
        binding.tvVoiceTranscript.text = if (isLoadAsrModel) {
            "Listeningâ€¦ tap Pause or Save when done to transcribe locally with Parakeet ASR."
        } else {
            "Recording audio locally. Load Parakeet ASR in Models after stopping to transcribe."
        }

        wavRecorder = WavRecorder(
            onVolumeDbChangeListener = object : WavRecorder.OnVolumeDbChangeListener {
                override fun onVolumeDbChange(volumeDb: Double) {
                    runOnUiThread { animateVoiceWaveform(volumeDb) }
                }
            }
        )
        wavRecorder?.startRecording(file)
        voiceTimerHandler.removeCallbacks(voiceTimerRunnable)
        voiceTimerHandler.postDelayed(voiceTimerRunnable, 1000L)
    }

    private fun stopVoiceCapture(cancel: Boolean) {
        isVoiceRecording = false
        voiceTimerHandler.removeCallbacks(voiceTimerRunnable)
        try {
            wavRecorder?.stopRecording()
        } catch (_: Exception) {
        }
        wavRecorder = null
        binding.btnVoiceToggle.setImageResource(R.drawable.ic_sym_mic)

        if (cancel) {
            audioFile?.delete()
            audioFile = null
            binding.tvVoiceStatus.text = "Ready to record"
            binding.voiceStatusDot.setBackgroundResource(R.drawable.bg_obsidian_dot_cyan)
            binding.tvVoiceTimer.text = "00:00"
            return
        }

        binding.tvVoiceStatus.text = "Audio captured (${binding.tvVoiceTimer.text})"
        binding.voiceStatusDot.setBackgroundResource(R.drawable.bg_obsidian_dot_emerald)
        val clip = audioFile
        if (clip != null && clip.exists() && isLoadAsrModel) {
            binding.tvVoiceStatus.text = "Transcribing on device..."
            modelScope.launch {
                asrWrapper.transcribe(AsrTranscribeInput(clip.absolutePath, "en", null))
                    .onSuccess { res ->
                        val text = res.result.transcript?.trim().orEmpty()
                        runOnUiThread {
                            binding.tvVoiceStatus.text = "Ready to save"
                            binding.tvVoiceTranscript.text = text.ifBlank { "(No speech detected)" }
                        }
                    }
                    .onFailure { err ->
                        runOnUiThread {
                            binding.tvVoiceStatus.text = "Ready to save"
                            binding.tvVoiceTranscript.text = "ASR error: ${err.message}"
                        }
                    }
            }
        }
        refreshTopScrollContainer()
        refreshAllVaultViews()
    }

    private fun animateVoiceWaveform(volumeDb: Double) {
        val count = binding.llVoiceWaveform.childCount
        if (count == 0) return
        val normalized = ((volumeDb + 40.0) / 45.0).coerceIn(0.15, 1.0).toFloat()
        val density = resources.displayMetrics.density
        for (i in 0 until count) {
            val bar = binding.llVoiceWaveform.getChildAt(i)
            val jitter = 0.6f + ((i * 37 + voiceSeconds * 13) % 5) * 0.1f
            val hPx = (10f + 26f * (normalized * jitter).coerceIn(0.15f, 1.0f)) * density
            val lp = bar.layoutParams
            lp.height = hPx.toInt()
            bar.layoutParams = lp
        }
    }

    private fun setupSettingsScreen() {
        binding.rowSettingsModels.setOnClickListener { showModelPicker() }
        binding.rowSettingsPrivacy.setOnClickListener {
            Toast.makeText(this, "100% on-device inference and local Health Vault storage", Toast.LENGTH_SHORT).show()
        }
        binding.rowSettingsStorage.setOnClickListener { switchScreen(AppScreen.VAULT) }
        binding.rowSettingsVoice.setOnClickListener { showVoiceSettingsChooser() }
        binding.rowSettingsAppearance.setOnClickListener {
            toggleAdvancedMode()
            refreshSettingsSummary()
        }
        binding.rowSettingsPermissions.setOnClickListener {
            val missing = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.CAMERA)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.RECORD_AUDIO)
            }
            if (missing.isEmpty()) {
                Toast.makeText(this, "Camera & Microphone permissions granted", Toast.LENGTH_SHORT).show()
            } else {
                ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1002)
            }
        }
        binding.rowSettingsAbout.setOnClickListener {
            val prompt = try {
                val f = File(healthVaultDir, "04_System_Prompt/hk_system_prompt.md")
                if (f.exists()) f.readText() else hkSystemPrompt.ifBlank { "No system prompt found" }
            } catch (_: Exception) {
                hkSystemPrompt.ifBlank { "Error loading system prompt" }
            }
            startActivity(FileContentActivity.createIntentWithPrompt(this, prompt))
        }
        refreshSettingsSummary()
    }

    private fun refreshSettingsSummary() {
        val socLabel = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            android.os.Build.SOC_MODEL.isNotBlank()
        ) {
            " (${android.os.Build.SOC_MODEL})"
        } else {
            ""
        }
        val hwSummary = if (isSnapdragonDevice()) {
            "Snapdragon$socLabel Â· NPU / GPU / CPU Â· Zero cloud sync"
        } else {
            "Non-Snapdragon$socLabel Â· GPU / CPU fallback Â· Zero cloud sync"
        }
        binding.tvSettingsPrivacyDetail.text = hwSummary

        var vaultBytes = 0L
        var vaultCount = 0
        if (::healthVaultDir.isInitialized && healthVaultDir.exists()) {
            healthVaultDir.walkTopDown().forEach {
                if (it.isFile) {
                    vaultCount++
                    vaultBytes += it.length()
                }
            }
        }
        var modelBytes = 0L
        File(filesDir, "models").takeIf { it.exists() }?.walkTopDown()?.forEach {
            if (it.isFile) modelBytes += it.length()
        }
        val modelMb = modelBytes / (1024.0 * 1024.0)
        val storageStr = if (modelMb >= 1024.0) {
            "%.2f GB models Â· %d vault files (%d KB)".format(Locale.US, modelMb / 1024.0, vaultCount, vaultBytes / 1024L)
        } else {
            "%.0f MB models Â· %d vault files (%d KB)".format(Locale.US, modelMb, vaultCount, vaultBytes / 1024L)
        }
        binding.tvSettingsStorageDetail.text = storageStr

        val camOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        binding.tvSettingsPermissionsDetail.text =
            "Camera: ${if (camOk) "Granted" else "Tap to allow"} Â· Mic: ${if (micOk) "Granted" else "Tap to allow"}"

        val voiceLabel = activeTtsVoiceSummary()
        binding.tvSettingsVoiceDetail.text =
            "$voiceLabel Â· ${if (isLoadAsrModel) "Parakeet ASR loaded" else "Tap to configure"}"

        binding.tvSettingsAppearanceDetail.text =
            if (llAdvancedControls.visibility == View.VISIBLE) "Clinical Obsidian Â· Developer toolbar ON" else "Clinical Obsidian Â· Tap for Developer toolbar"
    }

    private fun refreshModelStatusViews() {
        val loadedParts = mutableListOf<String>()
        if (isLoadGemmaModel) {
            val backendLabel = gemma4Engine?.activeBackend ?: "GPU"
            loadedParts.add("Gemma 4 ($backendLabel)")
        } else if (isLoadLlmModel) {
            loadedParts.add("LLM")
        }
        if (isLoadCVModel) loadedParts.add("OCR")
        if (isLoadVlmModel) loadedParts.add("Vision")
        if (isLoadEmbedderModel) loadedParts.add("Embed")
        if (isLoadAsrModel) loadedParts.add("ASR")
        if (isLoadRerankerModel) loadedParts.add("Rerank")

        val summary = if (loadedParts.isNotEmpty()) loadedParts.joinToString(" Â· ") else "On-device AI Â· Vault ready"
        binding.tvHomeModelStatus.text = summary
        binding.tvSettingsModelStatus.text = summary
        binding.tvSettingsAiSummary.text = if (loadedParts.isNotEmpty()) {
            loadedParts.joinToString(" Â· ")
        } else {
            "No AI model loaded â€” tap to manage models"
        }
        binding.tvTileChatModel.text = when {
            isLoadGemmaModel -> "Gemma 4 Â· ${gemma4Engine?.activeBackend ?: "GPU"}"
            isLoadLlmModel -> "Qwen / LLM Â· Active"
            isLoadVlmModel -> "OmniNeural Â· Chat + Vision"
            else -> "Tap to chat"
        }
        binding.tvTileScanBadge.text = when {
            isLoadCVModel -> "OCR loaded"
            isLoadVlmModel -> "Vision loaded"
            else -> "OCR ready"
        }
        binding.tvTileVoiceModel.text = if (isLoadAsrModel) "Parakeet Â· Active" else "Parakeet Â· Local"
        binding.tvChatModelPill.text = when {
            isLoadGemmaModel -> "Gemma"
            isLoadLlmModel -> "LLM"
            isLoadVlmModel -> "Vision"
            else -> "Models"
        }

        val dotRes = if (hasLoadedModel()) R.drawable.bg_obsidian_dot_emerald else R.drawable.bg_obsidian_dot_cyan
        binding.homeStatusDot.setBackgroundResource(dotRes)
        binding.chatModelDot.setBackgroundResource(dotRes)
        binding.settingsStatusDot.setBackgroundResource(dotRes)
    }

    private fun showChatOverflowSheet() {
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }

        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                it.bottomMargin = dp(14)
            }
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
        }
        container.addView(handle)

        fun addAction(title: String, subtitle: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setBackgroundResource(R.drawable.bg_obsidian_card)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    sheet.dismiss()
                    onClick()
                }
            }
            val tvTitle = TextView(this).apply {
                text = title
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val tvSub = TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 12f
            }
            row.addView(tvTitle)
            row.addView(tvSub)
            container.addView(row)
        }

        addAction("Select AI Model", "Load, switch backend, or download models") { showModelPicker() }
        addAction("Speak Voice & Languages", activeTtsVoiceSummary()) { showTtsVoicePicker() }
        addAction("Health Vault", "Browse and edit on-device medical files") { switchScreen(AppScreen.VAULT) }
        addAction("Organize Inbox Records", "Auto-file scanned records with AI") { runInboxHousekeeping() }
        addAction("Clear Conversation", "Start a fresh AI Doctor thread") { clearHistory() }
        if (activeGenerationJob?.isActive == true) {
            addAction("Stop Generation", "Halt the current streaming response") { btnStop.performClick() }
        }

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()
    }

    private fun initTtsEngine(onReady: (() -> Unit)? = null) {
        if (onReady != null) {
            pendingSpeakAfterInit = onReady
        }
        if (isTtsReady && ttsEngine != null) {
            pendingSpeakAfterInit?.let { action ->
                pendingSpeakAfterInit = null
                runOnUiThread(action)
            }
            return
        }
        if (isTtsInitializing) return
        isTtsInitializing = true

        try {
            ttsEngine?.shutdown()
        } catch (_: Exception) {
        }

        ttsEngine = TextToSpeech(applicationContext) { status ->
            isTtsInitializing = false
            isTtsReady = status == TextToSpeech.SUCCESS
            if (isTtsReady) {
                val engine = ttsEngine
                if (engine != null) {
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    configureBestTtsLanguage(engine)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            runOnUiThread {
                                activeSpeakMessageId?.let { adapter.setSpeakingMessage(it) }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == null || utteranceId == activeFinalUtteranceId) {
                                runOnUiThread {
                                    abandonTtsAudioFocus()
                                    activeSpeakMessageId = null
                                    activeFinalUtteranceId = null
                                    adapter.setSpeakingMessage(null)
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onTtsErrorUi()
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            Log.w(TAG, "TTS error ($errorCode) for utterance=$utteranceId")
                            onTtsErrorUi()
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (!interrupted) {
                                runOnUiThread {
                                    abandonTtsAudioFocus()
                                    activeSpeakMessageId = null
                                    activeFinalUtteranceId = null
                                    adapter.setSpeakingMessage(null)
                                }
                            }
                        }
                    })
                }
                pendingSpeakAfterInit?.let { action ->
                    pendingSpeakAfterInit = null
                    runOnUiThread(action)
                }
                runOnUiThread {
                    if (::healthVaultDir.isInitialized) refreshSettingsSummary()
                }
            } else {
                Log.w(TAG, "TextToSpeech init failed with status=$status")
                pendingSpeakAfterInit = null
                runOnUiThread {
                    if (activeSpeakMessageId != null) {
                        activeSpeakMessageId = null
                        adapter.setSpeakingMessage(null)
                    }
                }
            }
        }
    }

    private fun getSavedTtsVoiceName(): String {
        return if (::spDownloaded.isInitialized) {
            spDownloaded.getString("tts_voice_name", "AUTO") ?: "AUTO"
        } else {
            "AUTO"
        }
    }

    private fun setSavedTtsVoiceName(voiceName: String) {
        if (::spDownloaded.isInitialized) {
            spDownloaded.edit().putString("tts_voice_name", voiceName).apply()
        }
        if (::healthVaultDir.isInitialized) {
            refreshSettingsSummary()
        }
    }

    private fun activeTtsVoiceSummary(): String {
        val saved = getSavedTtsVoiceName()
        if (saved == "AUTO") return "Indian English (Auto) Â· Multilingual"
        val voice = ttsEngine?.voices?.firstOrNull { it.name == saved }
        return if (voice != null) {
            val langLabel = SpeechTextFormatter.formatVoiceLanguageLabel(voice.locale)
            "$langLabel Â· Custom voice"
        } else {
            "Indian English (Auto) Â· Multilingual"
        }
    }

    private fun findBestVoiceForLocale(engine: TextToSpeech, target: Locale): android.speech.tts.Voice? {
        val voices = try { engine.voices?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        val lang = target.language.lowercase(Locale.US)
        val country = target.country.uppercase(Locale.US)
        val candidates = voices.filter { v ->
            v.locale.language.lowercase(Locale.US) == lang &&
                (country.isBlank() || v.locale.country.equals(country, ignoreCase = true)) &&
                !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        return candidates
            .sortedWith(
                compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
            )
            .firstOrNull()
    }

    private fun configureBestTtsLanguage(engine: TextToSpeech) {
        val savedName = getSavedTtsVoiceName()
        if (savedName != "AUTO") {
            val savedVoice = try {
                engine.voices?.firstOrNull { it.name == savedName }
            } catch (_: Exception) {
                null
            }
            if (savedVoice != null && !savedVoice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                engine.voice = savedVoice
                engine.language = savedVoice.locale
                return
            }
        }

        val bestIndianVoice = findBestVoiceForLocale(engine, SpeechTextFormatter.LOCALE_EN_IN)
        if (bestIndianVoice != null) {
            engine.voice = bestIndianVoice
            engine.language = bestIndianVoice.locale
            return
        }

        val candidates = listOf(
            SpeechTextFormatter.LOCALE_EN_IN,
            Locale.getDefault(),
            Locale.UK,
            Locale.US,
            Locale.ENGLISH
        )
        for (locale in candidates) {
            val res = try {
                engine.setLanguage(locale)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (res == TextToSpeech.LANG_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            ) {
                return
            }
        }
    }

    private fun applySpeechVoiceForText(engine: TextToSpeech, plainText: String) {
        val detectedLocale = SpeechTextFormatter.detectSpeechLocale(plainText)
        if (detectedLocale != null) {
            val matchedVoice = findBestVoiceForLocale(engine, detectedLocale)
                ?: findBestVoiceForLocale(engine, Locale(detectedLocale.language))
            if (matchedVoice != null) {
                engine.voice = matchedVoice
                engine.language = matchedVoice.locale
                return
            }
            val langRes = try {
                engine.setLanguage(detectedLocale)
            } catch (_: Exception) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                val label = SpeechTextFormatter.formatVoiceLanguageLabel(detectedLocale)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "$label voice pack not installed yet â€” check Speak Voice settings",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            return
        }
        configureBestTtsLanguage(engine)
    }

    private fun showVoiceSettingsChooser() {
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                it.bottomMargin = dp(14)
            }
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
        }
        container.addView(handle)

        fun addOption(title: String, subtitle: String, action: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setBackgroundResource(R.drawable.bg_obsidian_card)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(10) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    sheet.dismiss()
                    action()
                }
            }
            card.addView(TextView(this).apply {
                text = title
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            card.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 12f
            })
            container.addView(card)
        }

        addOption(
            "Speak Voice & Indian Languages",
            "Active: ${activeTtsVoiceSummary()}"
        ) { showTtsVoicePicker() }
        addOption(
            "Voice Consultation (Parakeet ASR)",
            if (isLoadAsrModel) "Parakeet ASR ready Â· Open mic screen" else "Record audio or load Parakeet ASR"
        ) { switchScreen(AppScreen.VOICE) }

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()
    }

    private fun showTtsVoicePicker() {
        val engine = ttsEngine
        if (!isTtsReady || engine == null) {
            Toast.makeText(this, "Initializing voice engine...", Toast.LENGTH_SHORT).show()
            initTtsEngine { showTtsVoicePicker() }
            return
        }

        val allVoices = try {
            engine.voices?.toList().orEmpty()
                .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        } catch (_: Exception) {
            emptyList()
        }

        val indianEnglishVoices = allVoices
            .filter { it.locale.language.equals("en", true) && it.locale.country.equals("IN", true) }
            .sortedWith(compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })

        val indianRegionalVoices = allVoices
            .filter {
                val lang = it.locale.language.lowercase(Locale.US)
                lang != "en" && (it.locale.country.equals("IN", true) || lang in SpeechTextFormatter.INDIAN_LANGUAGE_CODES)
            }
            .sortedWith(
                compareBy<android.speech.tts.Voice> { it.locale.language }
                    .thenBy { it.isNetworkConnectionRequired }
                    .thenBy { it.name }
            )

        val currentSaved = getSavedTtsVoiceName()
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        scroll.addView(container)

        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                it.bottomMargin = dp(14)
            }
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
        }
        container.addView(handle)

        container.addView(TextView(this).apply {
            text = "Indian & Multilingual Voices"
            setTextColor(Color.parseColor("#F9FAFB"))
            textSize = 18f
            typeface = androidx.core.content.res.ResourcesCompat.getFont(this@MainActivity, R.font.doto_semibold)
        })
        container.addView(TextView(this).apply {
            text = "Long-press Speak anytime to switch accent or Indian language. Replies in Hindi, Tamil, Telugu, Kannada, Malayalam, Bengali, Marathi, Gujarati, or Punjabi auto-switch voice."
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(14))
        })

        fun previewSpeech(sampleText: String, targetVoice: android.speech.tts.Voice?, fallbackLocale: Locale) {
            stopTtsPlayback()
            requestTtsAudioFocus()
            if (targetVoice != null) {
                engine.voice = targetVoice
                engine.language = targetVoice.locale
            } else {
                configureBestTtsLanguage(engine)
                if (engine.voice == null) engine.language = fallbackLocale
            }
            engine.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "swasthpass_preview_${System.currentTimeMillis()}")
        }

        fun addVoiceCard(title: String, subtitle: String, isSelected: Boolean, onTap: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundResource(if (isSelected) R.drawable.bg_obsidian_card_selected else R.drawable.bg_obsidian_card)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    onTap()
                    sheet.dismiss()
                }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this).apply {
                text = title
                setTextColor(if (isSelected) Color.parseColor("#10B981") else Color.parseColor("#F9FAFB"))
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            textCol.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 11f
            })
            card.addView(textCol)
            card.addView(TextView(this).apply {
                text = if (isSelected) "Active" else "Preview"
                setTextColor(if (isSelected) Color.parseColor("#10B981") else Color.parseColor("#06B6D4"))
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            container.addView(card)
        }

        addVoiceCard(
            title = "Auto Â· Indian English + Multilingual",
            subtitle = "Offline Indian English default Â· Auto-speaks Hindi, Tamil, Telugu, Kannada, Malayalam & more",
            isSelected = currentSaved == "AUTO"
        ) {
            setSavedTtsVoiceName("AUTO")
            configureBestTtsLanguage(engine)
            previewSpeech(SpeechTextFormatter.sampleGreetingForLocale(SpeechTextFormatter.LOCALE_EN_IN), null, SpeechTextFormatter.LOCALE_EN_IN)
            Toast.makeText(this, "Voice set to Indian English (Auto Multilingual)", Toast.LENGTH_SHORT).show()
        }

        if (indianEnglishVoices.isNotEmpty()) {
            container.addView(TextView(this).apply {
                text = "INDIAN ENGLISH ACCENTS (${indianEnglishVoices.size})"
                setTextColor(Color.parseColor("#6B7280"))
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, dp(8), 0, dp(6))
            })
            indianEnglishVoices.forEachIndexed { idx, voice ->
                val shortCode = voice.name.substringAfter("en-in-x-", voice.name).substringBefore("-")
                val modeTag = if (voice.isNetworkConnectionRequired) "Network" else "Offline"
                addVoiceCard(
                    title = "Indian English Â· Voice ${idx + 1} (${shortCode.uppercase(Locale.US)})",
                    subtitle = "$modeTag Â· Quality ${voice.quality}",
                    isSelected = currentSaved == voice.name
                ) {
                    setSavedTtsVoiceName(voice.name)
                    previewSpeech(SpeechTextFormatter.sampleGreetingForLocale(voice.locale), voice, voice.locale)
                    Toast.makeText(this, "Selected Indian English Voice ${idx + 1}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        if (indianRegionalVoices.isNotEmpty()) {
            container.addView(TextView(this).apply {
                text = "INDIAN REGIONAL LANGUAGES (${indianRegionalVoices.size})"
                setTextColor(Color.parseColor("#6B7280"))
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, dp(8), 0, dp(6))
            })
            val countsPerLang = mutableMapOf<String, Int>()
            for (voice in indianRegionalVoices) {
                val langKey = voice.locale.language.lowercase(Locale.US)
                val n = (countsPerLang[langKey] ?: 0) + 1
                countsPerLang[langKey] = n
                val label = SpeechTextFormatter.formatVoiceLanguageLabel(voice.locale)
                val modeTag = if (voice.isNetworkConnectionRequired) "Network" else "Offline"
                addVoiceCard(
                    title = "$label Â· Voice $n",
                    subtitle = "$modeTag Â· ${voice.name}",
                    isSelected = currentSaved == voice.name
                ) {
                    setSavedTtsVoiceName(voice.name)
                    previewSpeech(SpeechTextFormatter.sampleGreetingForLocale(voice.locale), voice, voice.locale)
                    Toast.makeText(this, "Selected $label Voice $n", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // System voice pack installer so user can download additional offline Indian voices anytime
        val btnInstall = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.bg_obsidian_pill_elevated)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(8) }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                sheet.dismiss()
                try {
                    startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Open Android Settings -> Text-to-speech output to install voices", Toast.LENGTH_LONG).show()
                }
            }
        }
        btnInstall.addView(TextView(this).apply {
            text = "+ Download More Offline Indian Voices"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        btnInstall.addView(TextView(this).apply {
            text = "Install Hindi, Tamil, Telugu, Kannada, Malayalam, Marathi, Bengali & Gujarati offline packs in Android TTS"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11f
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        })
        container.addView(btnInstall)

        sheet.setContentView(scroll)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()
    }

    private fun onTtsErrorUi() {
        runOnUiThread {
            abandonTtsAudioFocus()
            activeSpeakMessageId = null
            activeFinalUtteranceId = null
            adapter.setSpeakingMessage(null)
            Toast.makeText(this, "Could not synthesize speech on device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestTtsAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val streamVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (streamVolume == 0) {
            Toast.makeText(this, "Media volume is 0 â€” raise volume to hear voice", Toast.LENGTH_SHORT).show()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = ttsAudioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
                .also { ttsAudioFocusRequest = it }
            am.requestAudioFocus(req)
        }
    }

    private fun abandonTtsAudioFocus() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ttsAudioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        }
    }

    private fun stopTtsPlayback() {
        pendingSpeakAfterInit = null
        activeFinalUtteranceId = null
        activeSpeakMessageId = null
        try {
            ttsEngine?.stop()
        } catch (_: Exception) {
        }
        abandonTtsAudioFocus()
        adapter.setSpeakingMessage(null)
    }

    private fun handleSpeakMessage(message: Message) {
        val isSameActive = activeSpeakMessageId == message.id && ttsEngine?.isSpeaking == true
        stopTtsPlayback()
        if (isSameActive) return

        val plainText = SpeechTextFormatter.toSpeakableText(message.content)
        if (plainText.isBlank()) {
            Toast.makeText(this, "Nothing readable to speak", Toast.LENGTH_SHORT).show()
            return
        }

        if (!isTtsReady || ttsEngine == null) {
            Toast.makeText(this, "Starting on-device voice...", Toast.LENGTH_SHORT).show()
            initTtsEngine {
                if (isTtsReady && ttsEngine != null) {
                    speakMessageChunks(message, plainText, allowRetry = false)
                } else {
                    Toast.makeText(this, "On-device speech synthesizer unavailable", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }

        speakMessageChunks(message, plainText, allowRetry = true)
    }

    private fun speakMessageChunks(message: Message, plainText: String, allowRetry: Boolean) {
        val engine = ttsEngine ?: return
        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceIn(500, 3500)
        val chunks = SpeechTextFormatter.chunkForTts(plainText, maxLen)
        if (chunks.isEmpty()) return

        requestTtsAudioFocus()
        applySpeechVoiceForText(engine, plainText)
        val batchPrefix = "swasthpass_${System.currentTimeMillis()}"
        activeSpeakMessageId = message.id
        activeFinalUtteranceId = "${batchPrefix}_${chunks.lastIndex}"
        adapter.setSpeakingMessage(message.id)

        for ((index, chunk) in chunks.withIndex()) {
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = "${batchPrefix}_$index"
            val result = try {
                engine.speak(chunk, mode, null, utteranceId)
            } catch (e: Exception) {
                Log.w(TAG, "TTS speak exception: ${e.message}")
                TextToSpeech.ERROR
            }
            if (result != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TTS speak returned error ($result) on chunk $index")
                activeSpeakMessageId = null
                activeFinalUtteranceId = null
                adapter.setSpeakingMessage(null)
                if (allowRetry) {
                    isTtsReady = false
                    initTtsEngine {
                        if (isTtsReady && ttsEngine != null) {
                            speakMessageChunks(message, plainText, allowRetry = false)
                        } else {
                            Toast.makeText(this, "On-device speech synthesizer unavailable", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    abandonTtsAudioFocus()
                    Toast.makeText(this, "On-device speech failed to start", Toast.LENGTH_SHORT).show()
                }
                return
            }
        }
    }

    private fun toggleAdvancedMode() {
        if (llAdvancedControls.visibility == View.GONE) {
            llAdvancedControls.visibility = View.VISIBLE
            Toast.makeText(this, "Advanced mode enabled", Toast.LENGTH_SHORT).show()
        } else {
            llAdvancedControls.visibility = View.GONE
            Toast.makeText(this, "Advanced mode disabled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun autoDetectModels() {
        val searchPaths = listOf(
            File("/data/local/tmp"),
            File("/sdcard/Download"),
            File("/sdcard/Models"),
            File("/sdcard/nexa_models"),
            File(filesDir, "models"),
            File(filesDir, "manual_models"),
            File(filesDir, "nexa_models")
        )

        for (dir in searchPaths) {
            if (!dir.exists() || !dir.isDirectory) continue
            val ggufFiles = dir.walkTopDown().maxDepth(2).filter {
                val completeOk = dir.name != "models" || File(it.parentFile, ".complete").exists()
                it.isFile && completeOk && (it.name.endsWith(".gguf", ignoreCase = true) ||
                    it.name.endsWith(".litertlm", ignoreCase = true))
            }.toList()

            if (ggufFiles.isNotEmpty()) {
                val model = ggufFiles.first()
                Log.i(TAG, "Auto-detected model: ${model.absolutePath} (${model.length() / 1024 / 1024}MB)")

                val appModelDir = File(filesDir, "manual_models")
                if (!appModelDir.exists()) appModelDir.mkdirs()

                val destFile = File(appModelDir, model.name)
                if (model.absolutePath.startsWith(filesDir.absolutePath)) {
                    manualModelFilePath = model.absolutePath
                } else if (destFile.exists() && destFile.length() == model.length()) {
                    manualModelFilePath = destFile.absolutePath
                } else {
                    runOnUiThread {
                        tvModelStatus.text = "Found model: ${model.name}\nCopying to app storage..."
                    }
                    try {
                        model.copyTo(destFile, overwrite = true)
                        manualModelFilePath = destFile.absolutePath
                    } catch (e: Exception) {
                        Log.w(TAG, "Copy failed (${e.message}), using source path directly")
                        manualModelFilePath = model.absolutePath
                    }
                }

                runOnUiThread {
                    tvModelStatus.text = "Model found: ${model.name}\nTap Load to start"
                    Toast.makeText(this, "Auto-detected: ${model.name}", Toast.LENGTH_LONG).show()
                }
                return
            }
        }
        Log.i(TAG, "No pre-placed models found at common paths")
    }

    private fun copyBundledModels() {
        try {
            val assetModels = assets.list("nexa_models") ?: emptyArray()
            if (assetModels.isEmpty()) {
                Log.i(TAG, "No bundled models in assets/nexa_models/")
                return
            }

            val destDir = File(filesDir, "nexa_models")
            if (!destDir.exists()) destDir.mkdirs()

            for (modelFolder in assetModels) {
                val modelFiles = assets.list("nexa_models/$modelFolder") ?: continue
                val modelDestDir = File(destDir, modelFolder)
                if (!modelDestDir.exists()) modelDestDir.mkdirs()

                for (fileName in modelFiles) {
                    val destFile = File(modelDestDir, fileName)
                    if (destFile.exists()) continue

                    Log.i(TAG, "Copying bundled model: nexa_models/$modelFolder/$fileName")
                    assets.open("nexa_models/$modelFolder/$fileName").use { input ->
                        destFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
            autoDetectModels()
        } catch (e: Exception) {
            Log.w(TAG, "No bundled models to copy: ${e.message}")
        }
    }

    private fun initHealthVault() {
        healthVaultDir = File(filesDir, "health_vault")
        if (healthVaultDir.exists() && File(healthVaultDir, "01_Body_Systems/01_Head_Eyes_ENT.md").exists()) {
            Log.i(TAG, "Health vault already initialized")
            return
        }
        try {
            copyAssetFolder("health_vault", healthVaultDir)
            Log.i(TAG, "Health vault initialized at: ${healthVaultDir.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init health vault: ${e.message}")
        }
    }

    private fun copyAssetFolder(assetPath: String, destDir: File) {
        val entries = assets.list(assetPath) ?: return
        if (!destDir.exists()) destDir.mkdirs()

        for (entry in entries) {
            val assetEntryPath = "$assetPath/$entry"
            val destFile = File(destDir, entry)
            val subEntries = assets.list(assetEntryPath)

            if (subEntries != null && subEntries.isNotEmpty()) {
                copyAssetFolder(assetEntryPath, destFile)
            } else {
                try {
                    assets.open(assetEntryPath).use { input ->
                        destFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Skip: $assetEntryPath (${e.message})")
                }
            }
        }
    }

    /**
     * Build a RAG-augmented prompt using EmbedGemma semantic retrieval when loaded,
     * falling back to full Health Vault ingestion when EmbedGemma is not active.
     */
    private suspend fun buildRagPromptAsync(userQuery: String, maxVaultChars: Int = 3800): String {
        if (!::healthVaultDir.isInitialized || !healthVaultDir.exists()) {
            lastRetrievedSources = emptyList()
            return userQuery
        }

        val semanticContext = if (isLoadEmbedderModel && embedderWrapper != null) {
            try {
                semanticVaultIndex.retrieveContext(
                    query = userQuery,
                    healthVaultDir = healthVaultDir,
                    embedder = embedderWrapper!!,
                    topK = 4,
                    maxChars = maxVaultChars
                )
            } catch (e: Exception) {
                Log.w(TAG, "Semantic retrieval failed, falling back to full vault: ${e.message}")
                null
            }
        } else {
            null
        }

        val vaultContext = semanticContext ?: VaultPipeline.loadFullVaultContext(healthVaultDir, maxChars = maxVaultChars)
        lastRetrievedSources = VaultUiHelper.extractRetrievedSources(vaultContext)
        return VaultPipeline.buildRagPrompt(userQuery, vaultContext)
    }

    private fun checkFirstLaunch() {
        val missingModels = essentialModelIds.mapNotNull { id ->
            modelList.firstOrNull { it.id == id }?.let { model ->
                if (isModelDownloaded(model) != null) model else null
            }
        }

        if (missingModels.isNotEmpty()) {
            Handler(Looper.getMainLooper()).postDelayed({
                showSetupModal(missingModels)
            }, 600)
        } else {
            Handler(Looper.getMainLooper()).postDelayed({
                autoLoadEssentialModels()
            }, 400)
        }
    }

    private fun autoLoadEssentialModels() {
        // Load primary LLM first (Gemma 4 E2B, else Qwen3-4B-Instruct-NPU)
        val llmModel = modelList.firstOrNull {
            it.id == "gemma4-e2b" && isModelDownloaded(it) == null
        } ?: modelList.firstOrNull {
            it.id == "Qwen3-4B-Instruct-NPU" && isModelDownloaded(it) == null
        }

        if (llmModel != null && !isLoadLlmModel && !isLoadGemmaModel) {
            selectModelId = llmModel.id
            val pos = modelList.indexOfFirst { it.id == selectModelId }
            if (pos >= 0) spModelList.setSelection(pos)
            loadModelSilently(llmModel)
        }

        // Only attempt background auto-load of secondary NPU models if device has Snapdragon hardware
        if (isSnapdragonDevice()) {
            autoLoadHandler.postDelayed({
                val ocrModel = modelList.firstOrNull { it.id == "paddleocr-npu" }
                if (ocrModel != null && !isLoadCVModel && isModelDownloaded(ocrModel) == null) {
                    loadModelSilently(ocrModel)
                }
            }, 8000)

            autoLoadHandler.postDelayed({
                val asrModel = modelList.firstOrNull { it.id == "parakeet-tdt-npu" }
                if (asrModel != null && !isLoadAsrModel && isModelDownloaded(asrModel) == null) {
                    loadModelSilently(asrModel)
                }
            }, 16000)

            autoLoadHandler.postDelayed({
                val embModel = modelList.firstOrNull { it.id == "embeddinggemma-npu" }
                if (embModel != null && !isLoadEmbedderModel && isModelDownloaded(embModel) == null) {
                    loadModelSilently(embModel)
                }
            }, 20000)
        }
    }

    private fun loadModelSilently(selectModelData: ModelData) {
        val supportPluginIds = selectModelData.getSupportPluginIds()
        val isSnapdragon = isSnapdragonDevice()
        val pluginId = when {
            selectModelData.type == "litert-lm" -> "gpu"
            isSnapdragon && supportPluginIds.contains("npu") -> "npu"
            supportPluginIds.contains("gpu") -> "gpu"
            else -> "cpu"
        }
        loadModel(selectModelData, pluginId, 0, isSilent = true)
    }

    private fun loadModelBySelection(modelData: ModelData) {
        selectModelId = modelData.id
        val pos = modelList.indexOfFirst { it.id == selectModelId }
        if (pos >= 0) spModelList.setSelection(pos)
        btnLoadModel.performClick()
    }

    private fun showSetupModal(missingModels: List<ModelData>) {
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        sheet.setCancelable(false)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(24), dp(16), dp(24), dp(24))
        }

        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                it.bottomMargin = dp(16)
            }
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
        }
        container.addView(handle)

        val header = TextView(this).apply {
            text = "On-Device AI Setup"
            setTextColor(Color.parseColor("#F9FAFB"))
            textSize = 20f
            typeface = androidx.core.content.res.ResourcesCompat.getFont(this@MainActivity, R.font.doto_semibold)
            letterSpacing = -0.02f
            setPadding(0, 0, 0, dp(8))
        }
        container.addView(header)

        val subtitle = TextView(this).apply {
            text = "Your medical records, privately on your phone.\nNo internet needed after setup."
            setTextColor(Color.parseColor("#808080"))
            textSize = 13f
            setLineSpacing(0f, 1.3f)
            setPadding(0, 0, 0, dp(20))
        }
        container.addView(subtitle)

        val statusText = TextView(this).apply {
            text = "Installing ${missingModels.size} AI component${if (missingModels.size > 1) "s" else ""}..."
            setTextColor(Color.parseColor("#10B981"))
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        }
        container.addView(statusText)

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            ).also { it.bottomMargin = dp(8) }
            max = missingModels.size * 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#1A1A1A"))
        }
        container.addView(progressBar)

        val currentItem = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 11f
            setPadding(0, 0, 0, dp(16))
        }
        container.addView(currentItem)

        val privacyNote = TextView(this).apply {
            text = "Everything runs on-device. Your data never leaves this phone."
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 11f
            setPadding(0, dp(8), 0, 0)
        }
        container.addView(privacyNote)

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            val bottomSheet = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()

        modelScope.launch {
            var completedCount = 0
            var anyFailed = false
            for (model in missingModels) {
                withContext(Dispatchers.Main) {
                    val label = when (model.type) {
                        "litert-lm", "chat", "llm" -> "Language model (${model.displayName})"
                        "paddleocr" -> "Document scanner (PaddleOCR)"
                        "asr" -> "Voice recognition (Parakeet ASR)"
                        "multimodal", "vlm" -> "Vision model (OmniNeural)"
                        "embedder" -> "Memory model (EmbedGemma)"
                        else -> model.displayName
                    }
                    currentItem.text = "Installing: $label"
                    currentItem.setTextColor(Color.parseColor("#808080"))
                    statusText.text = "Installing ${completedCount + 1} of ${missingModels.size}..."
                }

                val success = downloadModelSuspend(model) { percent ->
                    runOnUiThread {
                        progressBar.progress = completedCount * 100 + percent
                    }
                }

                completedCount++
                if (!success) {
                    anyFailed = true
                    withContext(Dispatchers.Main) {
                        currentItem.text = "Failed to install ${model.displayName}. You can retry from Models."
                        currentItem.setTextColor(Color.parseColor("#EF4444"))
                    }
                }
            }

            withContext(Dispatchers.Main) {
                statusText.text = if (anyFailed) "Setup finished with warnings" else "Ready"
                statusText.setTextColor(Color.parseColor(if (anyFailed) "#F59E0B" else "#10B981"))
                if (!anyFailed) {
                    currentItem.text = "Setup complete. Tap Start to load AI."
                    currentItem.setTextColor(Color.parseColor("#808080"))
                }
                progressBar.progress = progressBar.max

                val btnStart = Button(this@MainActivity).apply {
                    text = "Start"
                    setTextColor(Color.parseColor("#08090C"))
                    textSize = 15f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    isAllCaps = false
                    stateListAnimator = null
                    setBackgroundResource(R.drawable.bg_obsidian_pill_white)
                    setPadding(dp(20), dp(12), dp(20), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(48)
                    ).also { it.topMargin = dp(12) }
                    setOnClickListener {
                        sheet.dismiss()
                        autoLoadEssentialModels()
                    }
                }
                container.addView(btnStart)
                sheet.setCancelable(true)
            }
        }
    }

    private suspend fun downloadModelSuspend(
        model: ModelData,
        onProgress: (Int) -> Unit
    ): Boolean {
        if (isModelDownloaded(model) == null) {
            onProgress(100)
            return true
        }

        val completionSignal = CompletableDeferred<Boolean>()
        setupDownloadCompletion = { success ->
            if (!completionSignal.isCompleted) {
                completionSignal.complete(success)
            }
        }
        setupDownloadProgress = onProgress

        withContext(Dispatchers.Main) {
            downloadModel(model)
        }

        return completionSignal.await()
    }

    private fun runMockScanDemo() {
        if (mockScanInProgress) return
        mockScanInProgress = true

        runOnUiThread {
            llDownloading.visibility = View.VISIBLE
            tvDownloadProgress.text = "Analyzing document..."
            pbDownloading.isIndeterminate = true
        }

        Thread {
            Thread.sleep(1800)
            runOnUiThread { tvDownloadProgress.text = "Detected: Medical Certificate" }
            Thread.sleep(1400)
            runOnUiThread { tvDownloadProgress.text = "Extracting prescription data" }
            Thread.sleep(1600)
            runOnUiThread { tvDownloadProgress.text = "Category  Â·  Head, Eyes & ENT" }
            Thread.sleep(1200)
            runOnUiThread { tvDownloadProgress.text = "Filing to 01_Body_Systems" }
            Thread.sleep(900)
            runOnUiThread { tvDownloadProgress.text = "Updating timeline" }
            Thread.sleep(700)
            runOnUiThread {
                llDownloading.visibility = View.GONE
                mockScanInProgress = false

                val scanResult = """**Document Type:** Medical Certificate (Vision Rx)
**Date:** February 16, 2026
**Facility:** Vision Center, Medical Plaza

___

| Test | Result | Reference | Status |
|------|--------|-----------|--------|
| OD SPH | -1.25 | â€” | Myopia |
| OD CYL | -0.50 | â€” | Astigmatism |
| OD AXIS | 90 | â€” | â€” |
| OS SPH | -1.00 | â€” | Myopia |
| OS CYL | -0.75 | â€” | Astigmatism |
| OS AXIS | 85 | â€” | â€” |

**Diagnosis:** Myopic Astigmatism (Confirmed)

**Medications:** Rx Corrective Glasses â€” Wear daily for distance

**Action Items:**
- Filed to `01_Body_Systems/01_Head_Eyes_ENT.md`
- Timeline updated (Feb 16 entry)
- Archived to `99_Archives/2026-02-16_Vision_Exam/`
- Follow-up: Annual check recommended

**Notes:** Doctor: Sarah Chen, O.D. (Lic. 0024891)

*Demo preview (no scanner model loaded yet) Â· No cloud transmission*"""

                streamResponseToChat(scanResult)
            }
        }.start()
    }

    private fun streamResponseToChat(fullText: String) {
        messages.add(Message("", MessageType.ASSISTANT))
        reloadRecycleView()

        Thread {
            val sb = StringBuilder()
            var i = 0
            while (i < fullText.length) {
                val chunkSize = when {
                    fullText[i] == '\n' -> 1
                    fullText[i] == '|' -> 1
                    fullText[i] == '#' -> 1
                    else -> (2..5).random()
                }
                val end = minOf(i + chunkSize, fullText.length)
                sb.append(fullText.substring(i, end))
                i = end

                val current = sb.toString()
                runOnUiThread {
                    val idx = messages.size - 1
                    messages[idx] = messages[idx].copy(content = current)
                    adapter.notifyItemChanged(idx)
                }

                val delay = when {
                    i < fullText.length && fullText[i - 1] == '\n' -> (30L..60L).random()
                    i < fullText.length && fullText[i - 1] == '|' -> (15L..25L).random()
                    else -> (8L..18L).random()
                }
                Thread.sleep(delay)
            }

            runOnUiThread {
                val idx = messages.size - 1
                messages[idx] = messages[idx].copy(content = fullText)
                adapter.notifyItemChanged(idx)
                binding.rvChat.scrollToPosition(idx)
            }
        }.start()
    }

    /**
     * Fallback RAG handler when no LLM is loaded yet.
     * Reads actual Health Vault markdown files (including scanned inbox records).
     */
    private fun handlePreloadedQuery(query: String): Boolean {
        val q = query.lowercase()

        if (q.contains("eye") || q.contains("vision") || q.contains("glasses") ||
            q.contains("optical") || q.contains("myop") || q.contains("astigmat") ||
            q.contains("eo ") || q.contains("sight")) {

            val vaultFile = File(healthVaultDir, "01_Body_Systems/01_Head_Eyes_ENT.md")
            val vaultContent = try { vaultFile.readText() } catch (_: Exception) { "" }
            val response = if (vaultContent.isNotBlank()) {
                "**Eye Health â€” From Your Vault**\n\n$vaultContent\n\n___\n\n*Source: 01_Head_Eyes_ENT.md Â· on-device vault*"
            } else {
                "No eye health records found in your vault. Scan an eye exam document to populate this."
            }
            streamResponseToChat(response)
            return true
        }

        if (q.contains("med") || q.contains("drug") || q.contains("pill") ||
            q.contains("prescription") || q.contains("taking")) {

            val vaultFile = File(healthVaultDir, "03_Protocols/Active_Medications.md")
            val vaultContent = try { vaultFile.readText() } catch (_: Exception) { "" }
            val response = if (vaultContent.isNotBlank()) {
                "**Active Medications â€” From Your Vault**\n\n$vaultContent\n\n___\n\n*Source: Active_Medications.md Â· on-device vault*"
            } else {
                "No medication records found. Scan a prescription to populate this."
            }
            streamResponseToChat(response)
            return true
        }

        if (q.contains("timeline") || q.contains("history") || q.contains("when") ||
            q.contains("visit") || q.contains("appointment") || q.contains("february")) {

            val vaultFile = File(healthVaultDir, "02_Timeline/Medical_Timeline.md")
            val vaultContent = try { vaultFile.readText() } catch (_: Exception) { "" }
            val response = if (vaultContent.isNotBlank()) {
                "**Medical Timeline â€” From Your Vault**\n\n$vaultContent\n\n___\n\n*Source: Medical_Timeline.md Â· on-device vault*"
            } else {
                "No timeline data found. Scan documents to build your medical history."
            }
            streamResponseToChat(response)
            return true
        }

        if (q.contains("lab") || q.contains("blood") || q.contains("test") ||
            q.contains("cbc") || q.contains("lipid") || q.contains("glucose") || q.contains("baseline")) {

            val vaultFile = File(healthVaultDir, "01_Body_Systems/00_Lab_Baselines.md")
            val vaultContent = try { vaultFile.readText() } catch (_: Exception) { "" }
            val response = if (vaultContent.isNotBlank()) {
                "**Lab Baselines â€” From Your Vault**\n\n$vaultContent\n\n___\n\n*Source: 00_Lab_Baselines.md Â· on-device vault*"
            } else {
                "No lab results found. Scan a lab report to populate this."
            }
            streamResponseToChat(response)
            return true
        }

        if (q.contains("previous") || q.contains("report") || q.contains("scan") || q.contains("inbox")) {
            val inboxDir = File(healthVaultDir, "00_Inbox")
            val latest = inboxDir.listFiles()
                ?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) }
                ?.maxByOrNull { it.lastModified() }
            if (latest != null) {
                val content = try { latest.readText().trim() } catch (_: Exception) { "" }
                if (content.isNotBlank()) {
                    streamResponseToChat("**Latest Vault Record (`${latest.name}`)**\n\n$content\n\n___\n\n*Source: 00_Inbox/${latest.name} Â· on-device vault*")
                    return true
                }
            }
        }

        if (q.contains("health") || q.contains("status") || q.contains("summary") ||
            q.contains("how am i") || q.contains("overall")) {

            val overviewBuilder = StringBuilder("**Health Passport â€” Overview**\n\n")
            val vaultFiles = listOf(
                "01_Body_Systems/00_Lab_Baselines.md" to "Lab Baselines",
                "01_Body_Systems/01_Head_Eyes_ENT.md" to "Eyes & ENT",
                "03_Protocols/Active_Medications.md" to "Active Medications",
                "02_Timeline/Medical_Timeline.md" to "Timeline"
            )
            for ((path, label) in vaultFiles) {
                try {
                    val content = File(healthVaultDir, path).readText().trim()
                    if (content.isNotBlank()) {
                        overviewBuilder.append("### $label\n$content\n\n")
                    }
                } catch (_: Exception) {}
            }
            overviewBuilder.append("___\n\n*All data stored on your device Â· Never uploaded*")
            streamResponseToChat(overviewBuilder.toString())
            return true
        }

        return false
    }

    private fun parseModelList() {
        try {
            val baseJson = assets.open("model_list.json").bufferedReader().use { it.readText() }
            modelList = Json { ignoreUnknownKeys = true }.decodeFromString<List<ModelData>>(baseJson)
            if (selectModelId.isEmpty() && modelList.isNotEmpty()) {
                selectModelId = modelList[0].id
            }
        } catch (e: Exception) {
            Log.e(TAG, "parseModelList: $e")
        }
    }

    private fun initData() {
        spDownloaded = getSharedPreferences(SP_DOWNLOADED, MODE_PRIVATE)
        parseModelList()
        initNexaSdk()

        val sysPrompt = """You are an experienced, evidence-based physician and personal health strategist built into the Health Passport app. You operate entirely on-device â€” no data leaves this phone.

You have direct access to the patient's health records stored locally, including:
- Body system files (eyes, cardiovascular, limbs, neuro/psych, lab baselines)
- Active medications and protocols
- Medical timeline and visit history
- Scanned documents (OCR extractions)

Core directives:
1. If the patient says "hi", "hello", or a greeting, respond warmly and briefly: "Hello! How can I help with your health records today?" Do NOT dump data unprompted.
2. ONLY reference specific records when the patient asks a question. Cite specific data (dates, values, meds) from the records.
3. Be precise and evidence-based. Specify dosage, frequency, and mechanism when discussing medications.
4. If records contain relevant data, analyze and synthesize across systems (e.g., medication interactions, timeline patterns).
5. If records don't cover the topic, say "Your health vault doesn't have records about this yet â€” would you like to save this to the vault?"
6. When analyzing scanned documents: identify document type, key findings, medications, and action items.
7. Keep responses concise. Use bold for emphasis. No unnecessary fluff.
8. The patient travels internationally â€” factor in medication availability and regional healthcare context when relevant.
9. After answering, end with a brief one-line suggestion. Example: "Want me to cross-check this with your active medications?" or "Should I look at your timeline for related visits?"
10. If the patient writes or asks in an Indian or regional language (e.g., Hindi, Tamil, Telugu, Kannada, Malayalam, Marathi, Bengali, Gujarati, Punjabi), answer clearly in that requested language.

You are a clinical tool, not a replacement for in-person care. Flag when something needs urgent professional attention."""

        addSystemPrompt(sysPrompt)
        loadHkSystemPrompt()
        copyBundledModels()
        if (manualModelFilePath == null) {
            Thread { autoDetectModels() }.start()
        }
    }

    private fun initNexaSdk() {
        NexaSdk.getInstance().init(this, object : NexaSdk.InitCallback {
            override fun onSuccess() {
                nexaSdkInitError = null
                Log.i(TAG, "NexaSdk initialized")
            }

            override fun onFailure(reason: String) {
                nexaSdkInitError = reason
                Log.e(TAG, "NexaSdk init failed: $reason")
            }
        })

        val testLocalPath = false
        if (testLocalPath) {
            val pluginNativeLibPath = filesDir.absolutePath
            val pluginAdspLibPath = File(filesDir, "npu/htp-files").absolutePath
            val pluginLdLibraryPath =
                "$pluginNativeLibPath:$pluginNativeLibPath/npu:$pluginAdspLibPath:\$LD_LIBRARY_PATH"
            Os.setenv("NEXA_PLUGIN_PATH", pluginNativeLibPath, true)
            Os.setenv("LD_LIBRARY_PATH", pluginLdLibraryPath, true)
            Os.setenv("ADSP_LIBRARY_PATH", pluginAdspLibPath, true)
        }
    }

    private fun addSystemPrompt(sysPrompt: String) {
        llmSystemPrompt = ChatMessage("system", sysPrompt)
        chatList.add(llmSystemPrompt)
        val vlmPrompt = "You are a medical document scanner. When given an image, extract all text and medical data. Output structured markdown."
        vlmSystemPrompty = VlmChatMessage("system", listOf(VlmContent("text", vlmPrompt)))
        vlmChatList.add(vlmSystemPrompty)
    }

    private fun loadHkSystemPrompt() {
        try {
            val promptFile = File(healthVaultDir, "04_System_Prompt/hk_system_prompt.md")
            if (promptFile.exists()) {
                hkSystemPrompt = promptFile.readText().trim()
            } else {
                hkSystemPrompt = "You are a medical record keeper. Organize the following medical data into structured markdown. Identify document type, key findings, medications, and action items. Output a well-structured health record entry with date, category, and details."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading HK prompt", e)
            hkSystemPrompt = "Organize the following medical data into a structured health record."
        }
    }

    private suspend fun llmCallSilentWithImages(
        imagePaths: List<String>,
        systemPrompt: String,
        userPrompt: String
    ): String? {
        if (isLoadVlmModel && imagePaths.isNotEmpty()) {
            try {
                val combinedPrompt = if (systemPrompt.isNotBlank()) "$systemPrompt\n\n$userPrompt" else userPrompt
                val contents = imagePaths.map { VlmContent("image", it) }.toMutableList()
                contents.add(VlmContent("text", combinedPrompt))
                val tempMessages = arrayOf(VlmChatMessage(role = "user", contents = contents))
                val templateOut = vlmWrapper.applyChatTemplate(tempMessages, null, enableThinking).getOrNull()
                val promptText = templateOut?.formattedText ?: combinedPrompt
                val baseConfig = GenerationConfigSample().toGenerationConfig(null)
                val configWithMedia = vlmWrapper.injectMediaPathsToConfig(tempMessages, baseConfig)
                val vlmSb = StringBuilder()
                var vlmErr: Throwable? = null
                vlmWrapper.generateStreamFlow(promptText, configWithMedia).collect { streamResult ->
                    when (streamResult) {
                        is LlmStreamResult.Token -> vlmSb.append(streamResult.text)
                        is LlmStreamResult.Completed -> Unit
                        is LlmStreamResult.Error -> {
                            Log.e(TAG, "Silent VLM stream error")
                            vlmErr = RuntimeException("VLM stream error")
                        }
                    }
                }
                val cleaned = sanitizeModelOutput(vlmSb.toString())
                if (vlmErr == null && cleaned.isNotBlank()) {
                    return cleaned
                }
            } catch (e: Exception) {
                Log.e(TAG, "Silent OmniNeural VLM call failed: ${e.message}")
            }
        }
        if (isLoadGemmaModel && gemma4Engine?.isInitialised == true && gemma4Engine?.supportsVision == true) {
            return try {
                val raw = gemma4Engine!!.sendMessageWithImages(
                    imagePaths = imagePaths,
                    userMessage = userPrompt,
                    customSystemPrompt = systemPrompt
                )
                sanitizeModelOutput(raw)
            } catch (e: Exception) {
                Log.e(TAG, "Silent Gemma4 multimodal call failed: ${e.message}")
                null
            }
        }
        return llmCallSilent(systemPrompt, userPrompt)
    }

    /**
     * Silent LLM call used by the 4-stage Agentic Vault Pipeline (supports both Gemma 4 and Nexa LLM).
     */
    private suspend fun llmCallSilent(systemPrompt: String, userPrompt: String): String? {
        if (isLoadGemmaModel && gemma4Engine?.isInitialised == true) {
            return try {
                val raw = gemma4Engine!!.sendMessage(
                    userMessage = userPrompt,
                    customSystemPrompt = systemPrompt
                )
                sanitizeModelOutput(raw)
            } catch (e: Exception) {
                Log.e(TAG, "Silent Gemma4 call failed: ${e.message}")
                null
            }
        }

        if (isLoadLlmModel) {
            val tempChat = mutableListOf<ChatMessage>()
            tempChat.add(ChatMessage("system", systemPrompt))
            tempChat.add(ChatMessage("user", userPrompt))

            var result: String? = null
            llmWrapper.applyChatTemplate(tempChat.toTypedArray(), null, enableThinking)
                .onSuccess { templateOutput ->
                    val sb = StringBuilder()
                    lastTokenForRepeatCheck = ""
                    repeatTokenCount = 0
                    streamStopRequested = false
                    llmWrapper.generateStreamFlow(
                        templateOutput.formattedText,
                        GenerationConfigSample().toGenerationConfig(null)
                    ).collect { streamResult ->
                        when (streamResult) {
                            is LlmStreamResult.Token -> {
                                sb.append(streamResult.text)
                                val token = streamResult.text.trim()
                                if (token.isNotEmpty()) {
                                    if (token == lastTokenForRepeatCheck) repeatTokenCount++
                                    else {
                                        lastTokenForRepeatCheck = token
                                        repeatTokenCount = 1
                                    }
                                }
                                if (repeatTokenCount >= MAX_REPEAT_TOKENS && !streamStopRequested) {
                                    streamStopRequested = true
                                    try { llmWrapper.stopStream() } catch (_: Exception) {}
                                }
                            }
                            is LlmStreamResult.Completed -> {
                                lastTokenForRepeatCheck = ""
                                repeatTokenCount = 0
                                streamStopRequested = false
                            }
                            is LlmStreamResult.Error -> {
                                Log.e(TAG, "Silent LLM error")
                            }
                        }
                    }
                    result = sanitizeModelOutput(sb.toString())
                }.onFailure { e ->
                    Log.e(TAG, "Silent LLM call failed: ${e.message}")
                }
            return result
        }

        if (isLoadVlmModel) {
            return try {
                val combined = if (systemPrompt.isNotBlank()) "$systemPrompt\n\n$userPrompt" else userPrompt
                val tempMsgs = arrayOf(VlmChatMessage(role = "user", contents = listOf(VlmContent("text", combined))))
                val formatted = vlmWrapper.applyChatTemplate(tempMsgs, null, enableThinking).getOrNull()?.formattedText ?: combined
                val vlmSb = StringBuilder()
                vlmWrapper.generateStreamFlow(formatted, GenerationConfigSample().toGenerationConfig(null)).collect { streamResult ->
                    if (streamResult is LlmStreamResult.Token) vlmSb.append(streamResult.text)
                }
                sanitizeModelOutput(vlmSb.toString()).takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                Log.e(TAG, "Silent VLM text call failed: ${e.message}")
                null
            }
        }

        return null
    }

    private fun sanitizeModelOutput(raw: String): String =
        raw.replace(thinkTagRegex, "")
            .replace(openThinkTagRegex, "")
            .trimStart('\n', ' ')

    private fun recentConversationPairs(): List<Pair<String, String>> =
        chatList.filter { it.role != "system" }
            .takeLast(4)
            .map { msg ->
                val clipped = if (msg.content.length > 260) msg.content.take(260) + "..." else msg.content
                msg.role to clipped
            }

    private suspend fun streamGemma4ToChat(
        prompt: String,
        recentHistory: List<Pair<String, String>>
    ): String? {
        val eng = gemma4Engine ?: return null
        if (!eng.isInitialised) return null

        withContext(Dispatchers.Main) {
            messages.add(Message("", MessageType.ASSISTANT))
            reloadRecycleView()
        }

        val sb = StringBuilder()
        lastTokenForRepeatCheck = ""
        repeatTokenCount = 0
        streamStopRequested = false
        lastUiUpdateMs = 0L

        return try {
            eng.sendMessageStream(prompt, recentHistory = recentHistory)
                .catch { error ->
                    Log.e(TAG, "Gemma4 stream error: ${error.message}", error)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, error.message ?: "Inference failed", Toast.LENGTH_SHORT).show()
                    }
                    throw error
                }
                .collect { chunk ->
                    sb.append(chunk)

                    val token = chunk.trim()
                    if (token.isNotEmpty()) {
                        if (token == lastTokenForRepeatCheck) repeatTokenCount++
                        else {
                            lastTokenForRepeatCheck = token
                            repeatTokenCount = 1
                        }
                    }
                    if (repeatTokenCount >= MAX_REPEAT_TOKENS && !streamStopRequested) {
                        streamStopRequested = true
                        throw CancellationException("Repetitive output detected")
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastUiUpdateMs >= UI_UPDATE_INTERVAL_MS) {
                        lastUiUpdateMs = now
                        val display = sanitizeModelOutput(sb.toString())
                        withContext(Dispatchers.Main) {
                            val size = messages.size
                            if (size > 0 && messages.last().type == MessageType.ASSISTANT) {
                                messages[size - 1] = messages[size - 1].copy(content = display)
                                adapter.notifyItemChanged(size - 1)
                                binding.rvChat.scrollToPosition(size - 1)
                            }
                        }
                    }
                }

            val clean = sanitizeModelOutput(sb.toString())
            if (clean.isBlank()) {
                val fallbackMsg = "The model returned an empty response. Please rephrase or try again."
                withContext(Dispatchers.Main) {
                    val size = messages.size
                    if (size > 0) messages[size - 1] = Message(fallbackMsg, MessageType.ASSISTANT)
                    reloadRecycleView()
                }
                null
            } else {
                chatList.add(ChatMessage("assistant", clean))
                val citedSources = lastRetrievedSources.toList()
                lastRetrievedSources = emptyList()
                withContext(Dispatchers.Main) {
                    val size = messages.size
                    if (size > 0) {
                        messages[size - 1] = messages[size - 1].copy(
                            content = clean,
                            type = MessageType.ASSISTANT,
                            perfData = "Engine: Gemma 4 E2B (${eng.activeBackend})",
                            sources = citedSources
                        )
                    }
                    reloadRecycleView()
                }
                clean
            }
        } catch (ce: CancellationException) {
            val partial = sanitizeModelOutput(sb.toString())
            val finalMsg = if (streamStopRequested) {
                "Model produced repetitive output and was stopped.\n\n**Try:**\n- Clear chat and retry\n- Rephrase your question"
            } else {
                partial.ifBlank { "*Generation stopped.*" }
            }
            withContext(Dispatchers.Main) {
                val size = messages.size
                if (size > 0) messages[size - 1] = Message(finalMsg, MessageType.ASSISTANT)
                reloadRecycleView()
            }
            null
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                val size = messages.size
                if (size > 0) messages[size - 1] = Message("Inference error: ${e.message}", MessageType.PROFILE)
                reloadRecycleView()
            }
            null
        } finally {
            lastTokenForRepeatCheck = ""
            repeatTokenCount = 0
            streamStopRequested = false
            lastUiUpdateMs = 0L
        }
    }

    /**
     * "Save to Vault" â€” Saves typed input or last assistant message to `00_Inbox/`
     * when it contains meaningful content (does not save blank/status noise).
     */
    private fun sendWithHkPrompt() {
        val inputString = etInput.text.trim().toString()
        val lastAssistant = messages.lastOrNull { it.type == MessageType.ASSISTANT }
        val contextToSave = when {
            inputString.isNotEmpty() -> inputString
            lastAssistant != null && lastAssistant.content.isNotBlank() &&
                !lastAssistant.content.startsWith("Saved to inbox") &&
                !lastAssistant.content.startsWith("Organized ") -> lastAssistant.content
            else -> {
                Toast.makeText(this, "Nothing medical to save â€” chat or scan first", Toast.LENGTH_SHORT).show()
                return
            }
        }

        saveHealthRecord(contextToSave)
        if (inputString.isNotEmpty()) {
            messages.add(Message(inputString, MessageType.USER))
        }
        etInput.setText("")

        val inboxCount = File(healthVaultDir, "00_Inbox").listFiles()?.count {
            it.isFile && it.extension.equals("md", ignoreCase = true)
        } ?: 0
        val msg = "Saved to inbox. You have **$inboxCount** item${if (inboxCount != 1) "s" else ""} ready to organize."
        messages.add(Message(msg, MessageType.ASSISTANT))
        reloadRecycleView()
    }

    private fun updateStatus(text: String) {
        runOnUiThread {
            if (messages.isNotEmpty() && messages.last().type == MessageType.ASSISTANT) {
                messages[messages.size - 1] = Message(text, MessageType.ASSISTANT)
                adapter.notifyItemChanged(messages.size - 1)
                binding.rvChat.scrollToPosition(messages.size - 1)
            }
        }
    }

    private fun getHfToken(model: ModelData, url: String): String? = null

    private fun onLoadModelSuccess(tip: String) {
        runOnUiThread {
            vTip.visibility = View.GONE
            Toast.makeText(this@MainActivity, tip, Toast.LENGTH_SHORT).show()

            updateModelStatusHeader()

            btnAddImage.visibility = View.VISIBLE
            btnAudioRecord?.visibility = if (isLoadAsrModel) View.VISIBLE else View.GONE
            btnUnloadModel.visibility = if (hasLoadedModel()) View.VISIBLE else View.GONE
            llLoading.visibility = View.INVISIBLE
            btnStop.visibility = if (isLoadGemmaModel || isLoadLlmModel || isLoadVlmModel) View.VISIBLE else View.GONE
            refreshModelStatusViews()
            refreshAllVaultViews()
            if (currentScreen == AppScreen.VOICE) refreshVoiceStatusUi()
            if (currentScreen == AppScreen.SETTINGS) refreshSettingsSummary()
        }
    }

    private fun updateModelStatusHeader() {
        val loadedParts = mutableListOf<String>()
        if (isLoadGemmaModel) {
            val backendLabel = gemma4Engine?.activeBackend ?: "GPU"
            loadedParts.add("Gemma 4 ($backendLabel)")
        } else if (isLoadLlmModel) {
            loadedParts.add("Local LLM")
        }
        if (isLoadCVModel) loadedParts.add("OCR")
        if (isLoadVlmModel) loadedParts.add("Vision")
        if (isLoadEmbedderModel) loadedParts.add("Embed")
        if (isLoadAsrModel) loadedParts.add("ASR")
        if (isLoadRerankerModel) loadedParts.add("Rerank")

        tvModelStatus.text = if (loadedParts.isNotEmpty()) {
            loadedParts.joinToString(" Â· ")
        } else {
            "On-device AI Â· Ready"
        }
    }

    private fun onLoadModelFailed(tip: String, isSilent: Boolean = false) {
        runOnUiThread {
            vTip.visibility = View.GONE

            if (hasLoadedModel()) {
                updateModelStatusHeader()
            } else {
                tvModelStatus.text = "Model load failed â€” tap to manage models"
            }

            if (!isSilent) {
                if (selectModelId.isNotEmpty()) {
                    val selectModelData = modelList.firstOrNull { it.id == selectModelId }
                    if (selectModelData != null) {
                        val fileName = isModelDownloaded(selectModelData)
                        if (fileName != null) {
                            Toaster.showLong("The \"$fileName\" file is missing. Please download it first.")
                        } else {
                            val extra = if (!tip.startsWith("Gemma 4") && !nexaSdkInitError.isNullOrBlank()) "\nSDK: $nexaSdkInitError" else ""
                            Toast.makeText(this@MainActivity, "Load failed: $tip$extra", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Model not found in list", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this@MainActivity, "Load failed: $tip", Toast.LENGTH_LONG).show()
                }
            } else {
                Log.w(TAG, "Silent model load failed: $tip")
            }

            btnAddImage.visibility = View.VISIBLE
            btnAudioRecord?.visibility = if (isLoadAsrModel) View.VISIBLE else View.GONE
            btnUnloadModel.visibility = if (hasLoadedModel()) View.VISIBLE else View.GONE
            llLoading.visibility = View.INVISIBLE
            refreshModelStatusViews()
        }
    }

    /**
     * @return null if all files exist locally; otherwise missing file/dir description.
     */
    private fun isModelDownloaded(modelData: ModelData): String? {
        val modelDir = modelData.modelDir(this@MainActivity)
        val fileName = modelData.getNonExistModelFile(modelDir)
        val filesExist = fileName == null
        if (filesExist && !spDownloaded.getBoolean(modelData.id, false)) {
            spDownloaded.edit().putBoolean(modelData.id, true).apply()
        }
        return fileName
    }

    /**
     * Detect if running on a Snapdragon/Qualcomm device before selecting NPU acceleration.
     */
    private fun isSnapdragonDevice(): Boolean {
        val hardware = android.os.Build.HARDWARE.lowercase()
        val board = android.os.Build.BOARD.lowercase()
        val soc = try {
            File("/sys/devices/soc0/machine").readText().trim().lowercase()
        } catch (_: Exception) { "" }
        val socId = try {
            File("/sys/devices/soc0/soc_id").readText().trim()
        } catch (_: Exception) { "" }
        val socManufacturer = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            android.os.Build.SOC_MANUFACTURER
        } else {
            ""
        }
        val socModel = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            android.os.Build.SOC_MODEL
        } else {
            ""
        }

        val isQcom = com.nexa.demo.pipeline.PipelineRouter.isSnapdragonHardware(
            hardware = hardware,
            board = board,
            socMachine = soc,
            socManufacturer = socManufacturer,
            socModel = socModel
        )

        Log.i(
            TAG,
            "Device check: HW=$hardware, BOARD=$board, SOC=$soc, SOC_ID=$socId, MFG=$socManufacturer, MODEL=$socModel, isQcom=$isQcom"
        )
        return isQcom
    }

    private fun isVisionModel(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.contains("vl") ||
            lower.contains("vision") ||
            lower.contains("omni") ||
            lower.contains("mmproj") ||
            lower.endsWith(".nexa")
    }

    private fun loadManualModel(modelPath: String, pluginId: String, nGpuLayers: Int) {
        modelScope.launch {
            runOnUiThread { tvModelStatus.text = "Preparing AIâ€¦" }

            if (!isSnapdragonDevice() && (pluginId == "cpu_gpu" || pluginId == "npu")) {
                Log.w(TAG, "Non-Snapdragon device detected! Plugin '$pluginId' may not be supported.")
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "Non-Snapdragon hardware detected; hardware acceleration may fall back or fail.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }

            val modelFile = File(modelPath)
            if (!modelFile.exists()) {
                runOnUiThread {
                    tvModelStatus.text = "Model file not found"
                    Toast.makeText(this@MainActivity, "Model file not found: ${modelFile.name}", Toast.LENGTH_LONG).show()
                    llLoading.visibility = View.INVISIBLE
                    vTip.visibility = View.GONE
                }
                return@launch
            }

            if (modelFile.name.endsWith(".litertlm", ignoreCase = true)) {
                if (isLoadGemmaModel) {
                    try { gemma4Engine?.close(); gemma4Engine = null } catch (_: Exception) {}
                    isLoadGemmaModel = false
                }
                val preferGpu = pluginId != "cpu"
                try {
                    val eng = Gemma4Engine(
                        modelPath = modelFile.absolutePath,
                        cacheDir = cacheDir.absolutePath,
                        preferGpu = preferGpu
                    )
                    eng.initialize()
                    gemma4Engine = eng
                    isLoadGemmaModel = true
                    onLoadModelSuccess("Gemma 4 E2B ready (${eng.activeBackend})")
                } catch (e: Exception) {
                    onLoadModelFailed("Gemma 4 init failed: ${e.message}")
                }
                return@launch
            }

            if (isVisionModel(modelFile.name)) {
                loadManualVlmModel(modelFile, pluginId, nGpuLayers)
                return@launch
            }

            if (isLoadLlmModel) {
                try { llmWrapper.stopStream(); llmWrapper.destroy(); chatList.clear(); chatList.add(llmSystemPrompt) } catch (_: Exception) {}
                isLoadLlmModel = false
            }

            val binding = PipelineRouter.resolveNexaPluginBinding(pluginId, nGpuLayers)
            buildNexaLlmWithFallback(
                modelName = "",
                modelPath = modelFile.absolutePath,
                tokenizerPath = null,
                npuModelFolderPath = filesDir.absolutePath,
                binding = binding,
                enableThinkingFlag = false
            )
        }
    }

    /**
     * Builds a Nexa LlmWrapper with automatic GPU->CPU and 2048->1024 context fallbacks
     * so GGUF models load reliably across devices with varying RAM and OpenCL support.
     */
    private suspend fun buildNexaLlmWithFallback(
        modelName: String,
        modelPath: String,
        tokenizerPath: String?,
        npuModelFolderPath: String,
        binding: PipelineRouter.NexaPluginBinding,
        enableThinkingFlag: Boolean,
        isSilent: Boolean = false
    ) {
        suspend fun tryBuild(
            b: PipelineRouter.NexaPluginBinding,
            nCtx: Int
        ): Result<LlmWrapper> {
            val conf = ModelConfig(
                nCtx = nCtx,
                nGpuLayers = b.nGpuLayers,
                enable_thinking = enableThinkingFlag,
                npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                npu_model_folder_path = npuModelFolderPath
            )
            return LlmWrapper.builder().llmCreateInput(
                LlmCreateInput(
                    model_name = modelName,
                    model_path = modelPath,
                    tokenizer_path = tokenizerPath,
                    config = conf,
                    plugin_id = b.pluginId,
                    device_id = b.deviceId
                )
            ).build()
        }

        val initialCtx = if (binding.pluginId == "npu") 1024 else 2048
        var activeBinding = binding
        var res = tryBuild(activeBinding, initialCtx)

        // If GPU offload failed, automatically fall back to CPU
        if (res.isFailure && activeBinding.pluginId == "cpu_gpu" && activeBinding.deviceId == "gpu") {
            Log.w(TAG, "GPU LLM load failed (${res.exceptionOrNull()?.message}); retrying on CPU")
            activeBinding = PipelineRouter.resolveNexaPluginBinding("cpu", 0)
            res = tryBuild(activeBinding, initialCtx)
        }

        // If 2048 ctx failed on CPU (e.g., low-RAM device), retry with 1024 ctx
        if (res.isFailure && activeBinding.pluginId == "cpu_gpu" && initialCtx > 1024) {
            Log.w(TAG, "CPU LLM load failed at nCtx=$initialCtx (${res.exceptionOrNull()?.message}); retrying at nCtx=1024")
            res = tryBuild(activeBinding, 1024)
        }

        res.onSuccess { wrapper ->
            isLoadLlmModel = true
            llmWrapper = wrapper
            val backendLabel = if (activeBinding.deviceId != null) "GPU" else if (activeBinding.pluginId == "npu") "NPU" else "CPU"
            onLoadModelSuccess("Doctor AI ready ($backendLabel)")
        }.onFailure { error ->
            onLoadModelFailed("${error.message} [${activeBinding.pluginId}/${activeBinding.deviceId ?: "cpu"}]", isSilent)
        }
    }

    private fun loadManualVlmModel(modelFile: File, pluginId: String, nGpuLayers: Int) {
        modelScope.launch {
            if (isLoadVlmModel) {
                try { vlmWrapper.stopStream(); vlmWrapper.destroy(); vlmChatList.clear(); vlmChatList.add(vlmSystemPrompty) } catch (_: Exception) {}
                isLoadVlmModel = false
            }

            var mmprojPath: String? = null
            if (modelFile.name.endsWith(".gguf", ignoreCase = true)) {
                val parentDir = modelFile.parentFile
                val mmprojFile = parentDir?.listFiles()?.firstOrNull {
                    it.name.contains("mmproj", ignoreCase = true) && it.name.endsWith(".gguf", ignoreCase = true)
                }
                mmprojPath = mmprojFile?.absolutePath
            }

            val binding = PipelineRouter.resolveNexaPluginBinding(pluginId, nGpuLayers)
            val isNpu = binding.pluginId == "npu"
            val config = if (isNpu) {
                ModelConfig(
                    nCtx = 2048,
                    nThreads = 8,
                    enable_thinking = false,
                    npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                    npu_model_folder_path = modelFile.parentFile?.absolutePath ?: filesDir.absolutePath
                )
            } else {
                ModelConfig(
                    nCtx = 2048,
                    nThreads = 4,
                    nBatch = 1,
                    nUBatch = 1,
                    nGpuLayers = binding.nGpuLayers,
                    enable_thinking = false,
                    npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                    npu_model_folder_path = filesDir.absolutePath
                )
            }

            val vlmCreateInput = VlmCreateInput(
                model_name = if (isNpu) modelFile.nameWithoutExtension else "",
                model_path = modelFile.absolutePath,
                mmproj_path = mmprojPath,
                config = config,
                plugin_id = binding.pluginId,
                device_id = binding.deviceId
            )

            VlmWrapper.builder()
                .vlmCreateInput(vlmCreateInput)
                .build().onSuccess {
                    isLoadVlmModel = true
                    vlmWrapper = it
                    onLoadModelSuccess("Vision AI ready")
                }.onFailure { error ->
                    val llmConf = ModelConfig(
                        nCtx = 2048,
                        nGpuLayers = binding.nGpuLayers,
                        enable_thinking = false,
                        npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                        npu_model_folder_path = filesDir.absolutePath
                    )
                    LlmWrapper.builder().llmCreateInput(
                        LlmCreateInput(
                            model_name = "",
                            model_path = modelFile.absolutePath,
                            tokenizer_path = null,
                            config = llmConf,
                            plugin_id = binding.pluginId,
                            device_id = binding.deviceId
                        )
                    ).build().onSuccess { wrapper ->
                        isLoadLlmModel = true
                        llmWrapper = wrapper
                        onLoadModelSuccess("Doctor AI ready (vision unavailable)")
                    }.onFailure { llmError ->
                        onLoadModelFailed("VLM: ${error.message}\nLLM fallback: ${llmError.message}")
                    }
                }
        }
    }

    private suspend fun releaseHeavyGenerativeModels(keepType: String? = null) {
        if (keepType != "llm") {
            if (::llmWrapper.isInitialized && isLoadLlmModel) {
                try { llmWrapper.stopStream(); llmWrapper.destroy(); chatList.clear(); chatList.add(llmSystemPrompt) } catch (_: Throwable) {}
            }
            isLoadLlmModel = false
        }
        if (keepType != "vlm") {
            if (::vlmWrapper.isInitialized && isLoadVlmModel) {
                try { vlmWrapper.stopStream(); vlmWrapper.destroy(); vlmChatList.clear(); vlmChatList.add(vlmSystemPrompty) } catch (_: Throwable) {}
            }
            isLoadVlmModel = false
        }
        if (keepType != "litert-lm") {
            if (isLoadGemmaModel) {
                try { gemma4Engine?.close(); gemma4Engine = null } catch (_: Throwable) {}
            }
            isLoadGemmaModel = false
        }
    }

    private fun loadModel(
        selectModelData: ModelData,
        modelDataPluginId: String,
        nGpuLayers: Int,
        isSilent: Boolean = false
    ) {
        if (!isSilent && selectModelData.type in listOf("multimodal", "vlm", "litert-lm", "chat", "llm")) {
            autoLoadHandler.removeCallbacksAndMessages(null)
        }
        modelScope.launch {
            loadModelInternal(selectModelData, modelDataPluginId, nGpuLayers, isSilent)
        }
    }

    private suspend fun ensureOmniNeuralVlmLoaded(): Boolean {
        if (isLoadVlmModel) return true
        if (!isSnapdragonDevice()) return false
        val vlmModel = modelList.firstOrNull { it.id == "OmniNeural-4B" } ?: return false
        if (isModelDownloaded(vlmModel) != null) return false
        autoLoadHandler.removeCallbacksAndMessages(null)
        selectModelId = vlmModel.id
        runOnUiThread {
            val pos = modelList.indexOfFirst { it.id == selectModelId }
            if (pos >= 0) spModelList.setSelection(pos)
        }
        loadModelInternal(vlmModel, "npu", 0, isSilent = true)
        return isLoadVlmModel
    }

    private suspend fun streamVlmTextRag(
        userDisplayQuery: String,
        ragPrompt: String,
        sb: StringBuilder
    ) {
        val textHistory = vlmChatList
            .filter { msg -> msg.role != "system" && msg.contents.none { it.type == "image" || it.type == "audio" } }
            .takeLast(4)
            .map { msg ->
                val text = msg.contents.firstOrNull { it.type == "text" }?.text.orEmpty()
                val clipped = if (text.length > 300) text.take(300) + "..." else text
                VlmChatMessage(role = msg.role, contents = listOf(VlmContent("text", clipped)))
            }
        vlmChatList.add(VlmChatMessage("user", listOf(VlmContent("text", userDisplayQuery.take(400)))))
        val promptMessages = buildList {
            add(vlmSystemPrompty)
            addAll(textHistory)
            add(VlmChatMessage("user", listOf(VlmContent("text", ragPrompt))))
        }.toTypedArray()

        vlmWrapper.applyChatTemplate(promptMessages, null, enableThinking)
            .onSuccess { templateOutput ->
                vlmWrapper.generateStreamFlow(
                    templateOutput.formattedText,
                    GenerationConfigSample().toGenerationConfig(null)
                ).collect { handleResult(sb, it) }
            }.onFailure { error ->
                runOnUiThread {
                    messages.add(Message("OmniNeural Chat Error: ${error.message}", MessageType.PROFILE))
                    reloadRecycleView()
                }
            }
    }

    private suspend fun loadModelInternal(
        selectModelData: ModelData,
        modelDataPluginId: String,
        nGpuLayers: Int,
        isSilent: Boolean = false
    ) {
            modelLoadMutex.withLock {
                val missingFile = isModelDownloaded(selectModelData)
                if (missingFile != null) {
                    onLoadModelFailed("The \"${selectModelData.displayName}\" files are missing. Please tap Download first.", isSilent)
                    return@withLock
                }

                val nexaManifestBean = selectModelData.getNexaManifest(this@MainActivity)
                val modelType = nexaManifestBean?.ModelType ?: selectModelData.type

                when (modelType) {
                    "chat", "llm" -> {
                        // Unload other multi-GB generative models so LMK/OOM does not kill the process.
                        releaseHeavyGenerativeModels(keepType = null)
                    }
                    "multimodal", "vlm" -> {
                        // Unload Gemma 4 / LLM (and ASR if loaded) before allocating ~4.6GB OmniNeural-4B NPU weights.
                        releaseHeavyGenerativeModels(keepType = null)
                        if (::asrWrapper.isInitialized && isLoadAsrModel) {
                            try { asrWrapper.destroy() } catch (_: Throwable) {}
                            isLoadAsrModel = false
                        }
                    }
                    "paddleocr", "cv" -> {
                        if (::cvWrapper.isInitialized && isLoadCVModel) { try { cvWrapper.destroy() } catch (_: Throwable) {} }
                        isLoadCVModel = false
                    }
                    "embedder" -> {
                        if (isLoadEmbedderModel) { try { embedderWrapper?.destroy() } catch (_: Throwable) {} }
                        isLoadEmbedderModel = false
                        semanticVaultIndex.invalidate()
                    }
                    "asr" -> {
                        if (::asrWrapper.isInitialized && isLoadAsrModel) { try { asrWrapper.destroy() } catch (_: Throwable) {} }
                        isLoadAsrModel = false
                    }
                    "reranker" -> {
                        if (::rerankerWrapper.isInitialized && isLoadRerankerModel) { try { rerankerWrapper.destroy() } catch (_: Throwable) {} }
                        isLoadRerankerModel = false
                    }
                    "litert-lm" -> {
                        releaseHeavyGenerativeModels(keepType = null)
                    }
                }

                val rawPluginId = nexaManifestBean?.PluginId ?: modelDataPluginId
                val binding = PipelineRouter.resolveNexaPluginBinding(rawPluginId, nGpuLayers)
                val safeModelPath = selectModelData.modelFile(this@MainActivity)?.absolutePath
                    ?: selectModelData.modelDir(this@MainActivity).absolutePath

                if (binding.pluginId == "npu" && !isSnapdragonDevice()) {
                    onLoadModelFailed("${selectModelData.displayName} requires a Qualcomm Snapdragon NPU. Use Gemma 4 E2B on non-Snapdragon devices.", isSilent)
                    return@withLock
                }

            when (modelType) {
                "chat", "llm" -> {
                    buildNexaLlmWithFallback(
                        modelName = nexaManifestBean?.ModelName ?: "",
                        modelPath = safeModelPath,
                        tokenizerPath = selectModelData.tokenFile(this@MainActivity)?.absolutePath,
                        npuModelFolderPath = selectModelData.modelDir(this@MainActivity).absolutePath,
                        binding = binding,
                        enableThinkingFlag = enableThinking,
                        isSilent = isSilent
                    )
                }

                "embedder" -> {
                    val embedderCreateInput = EmbedderCreateInput(
                        model_name = nexaManifestBean?.ModelName ?: "",
                        model_path = safeModelPath,
                        tokenizer_path = selectModelData.tokenFile(this@MainActivity)?.absolutePath,
                        config = ModelConfig(
                            npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                            npu_model_folder_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            nGpuLayers = binding.nGpuLayers
                        ),
                        plugin_id = binding.pluginId,
                        device_id = binding.deviceId
                    )

                    EmbedderWrapper.builder()
                        .embedderCreateInput(embedderCreateInput)
                        .build().onSuccess { wrapper ->
                            isLoadEmbedderModel = true
                            embedderWrapper = wrapper
                            onLoadModelSuccess("EmbedGemma ready")
                            modelScope.launch {
                                try {
                                    semanticVaultIndex.ensureIndexed(healthVaultDir, wrapper)
                                } catch (e: Exception) {
                                    Log.w(TAG, "Background vault indexing skipped: ${e.message}")
                                }
                            }
                        }.onFailure { error ->
                            onLoadModelFailed(error.message.toString(), isSilent)
                        }
                }

                "reranker" -> {
                    val rerankerCreateInput = RerankerCreateInput(
                        model_name = nexaManifestBean?.ModelName ?: "",
                        model_path = safeModelPath,
                        tokenizer_path = selectModelData.tokenFile(this@MainActivity)?.absolutePath,
                        config = ModelConfig(
                            npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                            npu_model_folder_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            nGpuLayers = binding.nGpuLayers
                        ),
                        plugin_id = binding.pluginId,
                        device_id = binding.deviceId
                    )

                    RerankerWrapper.builder()
                        .rerankerCreateInput(rerankerCreateInput)
                        .build().onSuccess { wrapper ->
                            isLoadRerankerModel = true
                            rerankerWrapper = wrapper
                            onLoadModelSuccess("Ranking model ready")
                        }.onFailure { error ->
                            onLoadModelFailed(error.message.toString(), isSilent)
                        }
                }

                "paddleocr", "cv" -> {
                    val cvCreateInput = CVCreateInput(
                        model_name = nexaManifestBean?.ModelName ?: "",
                        config = CVModelConfig(
                            capabilities = CVCapability.OCR,
                            det_model_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            rec_model_path = safeModelPath,
                            char_dict_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            npu_model_folder_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            npu_lib_folder_path = applicationInfo.nativeLibraryDir
                        ),
                        plugin_id = binding.pluginId,
                        device_id = binding.deviceId
                    )
                    CvWrapper.builder()
                        .createInput(cvCreateInput)
                        .build().onSuccess {
                            isLoadCVModel = true
                            cvWrapper = it
                            onLoadModelSuccess("Document scanner ready")
                        }.onFailure { error ->
                            onLoadModelFailed(error.message.toString(), isSilent)
                        }
                }

                "asr" -> {
                    val asrCreateInput = AsrCreateInput(
                        model_name = nexaManifestBean?.ModelName ?: "",
                        model_path = safeModelPath,
                        config = ModelConfig(
                            npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                            npu_model_folder_path = selectModelData.modelDir(this@MainActivity).absolutePath,
                            nGpuLayers = binding.nGpuLayers
                        ),
                        plugin_id = binding.pluginId,
                        device_id = binding.deviceId
                    )

                    AsrWrapper.builder()
                        .asrCreateInput(asrCreateInput)
                        .build().onSuccess { wrapper ->
                            isLoadAsrModel = true
                            asrWrapper = wrapper
                            onLoadModelSuccess("Voice recognition ready")
                        }.onFailure { error ->
                            onLoadModelFailed(error.message.toString(), isSilent)
                        }
                }

                "multimodal", "vlm" -> {
                    val modelDir = selectModelData.modelDir(this@MainActivity)
                    var mmprojPath = selectModelData.mmprojTokenFile(this@MainActivity)?.absolutePath
                        ?.takeIf { File(it).exists() }
                    if (mmprojPath == null) {
                        val mmprojFile = modelDir.listFiles()?.firstOrNull {
                            it.isFile && it.name.contains("mmproj", ignoreCase = true)
                        }
                        mmprojPath = mmprojFile?.absolutePath
                    }

                    val isNpuVlm = binding.pluginId == "npu" || nexaManifestBean?.PluginId == "npu"
                    if (!isNpuVlm && (mmprojPath == null || !File(mmprojPath).exists())) {
                        onLoadModelFailed("Vision projector file (mmproj) missing for ${selectModelData.displayName}. Please re-download the Vision model.", isSilent)
                        return@withLock
                    }

                    val config = if (isNpuVlm) {
                        ModelConfig(
                            nCtx = 2048,
                            nThreads = 8,
                            enable_thinking = false,
                            npu_lib_folder_path = applicationInfo.nativeLibraryDir,
                            npu_model_folder_path = modelDir.absolutePath
                        )
                    } else {
                        ModelConfig(
                            nCtx = 1024,
                            nThreads = 4,
                            nBatch = 1,
                            nUBatch = 1,
                            nGpuLayers = binding.nGpuLayers,
                            enable_thinking = false
                        )
                    }

                    val modelName = nexaManifestBean?.ModelName ?: selectModelData.modelName
                    Log.i(TAG, "Loading VLM: id=${selectModelData.id}, name=$modelName, plugin=${binding.pluginId}, path=$safeModelPath, mmproj=$mmprojPath")
                    var result = VlmWrapper.builder()
                        .vlmCreateInput(
                            VlmCreateInput(
                                model_name = modelName,
                                model_path = safeModelPath,
                                mmproj_path = mmprojPath,
                                config = config,
                                plugin_id = binding.pluginId,
                                device_id = binding.deviceId
                            )
                        ).build()

                    // Some NPU VLM bundles expect an explicit files-1-1.nexa entry rather than the directory path.
                    if (result.isFailure && isNpuVlm && File(safeModelPath).isDirectory) {
                        val entryFile = File(modelDir, "files-1-1.nexa").takeIf { it.exists() }
                            ?: modelDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".nexa", ignoreCase = true) }
                        if (entryFile != null) {
                            Log.w(TAG, "VLM load with dir failed (${result.exceptionOrNull()?.message}); retrying with ${entryFile.name}")
                            result = VlmWrapper.builder()
                                .vlmCreateInput(
                                    VlmCreateInput(
                                        model_name = modelName,
                                        model_path = entryFile.absolutePath,
                                        mmproj_path = mmprojPath,
                                        config = config,
                                        plugin_id = binding.pluginId,
                                        device_id = binding.deviceId
                                    )
                                ).build()
                        }
                    }

                    result.onSuccess {
                        isLoadVlmModel = true
                        vlmWrapper = it
                        onLoadModelSuccess("Vision AI ready")
                    }.onFailure { error ->
                        Log.e(TAG, "VLM load failed for ${selectModelData.id}: ${error.message}", error)
                        onLoadModelFailed(error.message ?: "Failed to initialize Vision model", isSilent)
                    }
                }

                "litert-lm" -> {
                    val preferGpu = rawPluginId != "cpu"
                    try {
                        val eng = Gemma4Engine(
                            modelPath = safeModelPath,
                            cacheDir = cacheDir.absolutePath,
                            preferGpu = preferGpu
                        )
                        eng.initialize()
                        gemma4Engine = eng
                        isLoadGemmaModel = true
                        onLoadModelSuccess("Gemma 4 E2B ready (${eng.activeBackend})")
                    } catch (e: Exception) {
                        onLoadModelFailed("Gemma 4 init failed: ${e.message}", isSilent)
                    }
                }

                else -> onLoadModelFailed("Unsupported model type: $modelType", isSilent)
            }
            }
    }

    private fun releaseDownloadWakeLock() {
        try {
            downloadWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            downloadWakeLock = null
        }
    }

    private fun finishDownloadFailure(message: String) {
        runOnUiThread {
            downloadState = DownloadState.IDLE
            llDownloading.visibility = View.GONE
            releaseDownloadWakeLock()
            Toaster.show(message)
            setupDownloadCompletion?.invoke(false)
            setupDownloadCompletion = null
            setupDownloadProgress = null
        }
    }

    private fun hasEnoughStorageFor(requiredBytes: Long): Boolean {
        return try {
            val stat = StatFs(filesDir.absolutePath)
            val available = stat.availableBytes
            val bufferBytes = 100L * 1024L * 1024L
            available > requiredBytes + bufferBytes
        } catch (_: Exception) {
            true
        }
    }

    private fun downloadModel(selectModelData: ModelData) {
        val missingFile = isModelDownloaded(selectModelData)
        if (missingFile == null) {
            Toast.makeText(this@MainActivity, "Model already downloaded", Toast.LENGTH_SHORT).show()
            setupDownloadCompletion?.invoke(true)
            setupDownloadCompletion = null
            setupDownloadProgress = null
            return
        }
        if (downloadState == DownloadState.DOWNLOADING) {
            Toast.makeText(this@MainActivity, "A download is already in progress", Toast.LENGTH_SHORT).show()
            return
        }

        selectModelId = selectModelData.id
        val pos = modelList.indexOfFirst { it.id == selectModelId }
        if (pos >= 0) spModelList.setSelection(pos)

        val expectedSizeBytes = ((selectModelData.sizeGb ?: 0.5) * 1024.0 * 1024.0 * 1024.0).toLong()
        if (!hasEnoughStorageFor(expectedSizeBytes)) {
            finishDownloadFailure("Insufficient storage space to download ${selectModelData.displayName}.")
            return
        }

        downloadState = DownloadState.DOWNLOADING
        downloadingModelData = selectModelData
        try {
            File(selectModelData.modelDir(this@MainActivity), ".complete").delete()
        } catch (_: Exception) {}
        llDownloading.visibility = View.VISIBLE
        pbDownloading.isIndeterminate = false
        tvDownloadProgress.text = "0%"

        downloadWakeLock = (getSystemService(POWER_SERVICE) as android.os.PowerManager)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "HealthPassport:Download")
            .also { it.acquire(30 * 60 * 1000L) }

        modelScope.launch {
            try {
                val unsafeClient = getUnsafeOkHttpClient().build()
                val fallbackUrlMap = mutableMapOf<String, String>()
                val failedDownloads = mutableListOf<DownloadableFileWithFallback>()

                val filesToDownloadWithFallback: List<DownloadableFileWithFallback> =
                    if (selectModelData.isNpuModel() &&
                        selectModelData.files.isNullOrEmpty() &&
                        !selectModelData.baseUrl.isNullOrEmpty()
                    ) {
                        val result = ModelFileListingUtil.listFilesWithFallback(selectModelData.baseUrl, unsafeClient)
                        if (result.files.isEmpty()) {
                            finishDownloadFailure("Failed to fetch file list for ${selectModelData.displayName}.")
                            return@launch
                        }
                        val useHfUrls = result.source == ModelFileListingUtil.FileListResult.Source.HUGGINGFACE
                        selectModelData.downloadableFilesWithFallback(
                            selectModelData.modelDir(this@MainActivity),
                            result.files,
                            useHfUrls
                        )
                    } else {
                        selectModelData.downloadableFiles(selectModelData.modelDir(this@MainActivity)).withFallbackUrls()
                    }

                filesToDownloadWithFallback.forEach {
                    fallbackUrlMap[it.primaryUrl] = it.fallbackUrl
                }

                val filesToDownload = filesToDownloadWithFallback.map {
                    DownloadableFile(it.file, it.primaryUrl)
                }
                if (filesToDownload.isEmpty()) {
                    finishDownloadFailure("No download URL configured for ${selectModelData.displayName}.")
                    return@launch
                }

                fun getUrlFileSize(client: OkHttpClient, url: String): Long {
                    val builder = Request.Builder().url(url).head()
                    getHfToken(selectModelData, url)?.let {
                        builder.addHeader("Authorization", "Bearer $it")
                    }
                    return try {
                        client.newCall(builder.build()).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                Log.e(TAG, "HEAD failed for $url: code=${resp.code}")
                                -1L
                            } else {
                                resp.header("Content-Length")?.toLongOrNull() ?: 0L
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "File size request error for $url: ${e.message}")
                        -1L
                    }
                }

                val fileSizeMap = mutableMapOf<String, Long>()
                val activeFallbackMap = mutableMapOf<String, String>()
                filesToDownloadWithFallback.forEach { fileWithFallback ->
                    var size = getUrlFileSize(unsafeClient, fileWithFallback.primaryUrl)
                    var resolvedUrl = fileWithFallback.primaryUrl
                    if (size < 0L && fileWithFallback.fallbackUrl != fileWithFallback.primaryUrl) {
                        size = getUrlFileSize(unsafeClient, fileWithFallback.fallbackUrl)
                        if (size >= 0L) resolvedUrl = fileWithFallback.fallbackUrl
                    }
                    fileSizeMap[fileWithFallback.primaryUrl] = size
                    activeFallbackMap[fileWithFallback.primaryUrl] = resolvedUrl
                }

                val totalSizes = filesToDownload.map { fileSizeMap[it.url] ?: -1L }
                if (totalSizes.any { it < 0L }) {
                    finishDownloadFailure("Download failed - could not reach model host or file not found.")
                    return@launch
                }

                // Create 0-byte files (e.g., empty config.json) directly so OkDownload only fetches non-empty files
                val nonEmptyDownloads = mutableListOf<DownloadableFile>()
                val expectedSizeByUrl = mutableMapOf<String, Long>()
                for (df in filesToDownload) {
                    val sz = fileSizeMap[df.url] ?: 0L
                    if (sz == 0L) {
                        df.file.parentFile?.mkdirs()
                        if (!df.file.exists()) df.file.writeBytes(byteArrayOf())
                    } else {
                        val effectiveUrl = activeFallbackMap[df.url] ?: df.url
                        nonEmptyDownloads.add(DownloadableFile(df.file, effectiveUrl))
                        expectedSizeByUrl[effectiveUrl] = sz
                    }
                }

                val totalBytes = totalSizes.filter { it > 0L }.sum()
                if (!hasEnoughStorageFor(totalBytes)) {
                    finishDownloadFailure("Insufficient free storage (${totalBytes / (1024 * 1024)} MB required).")
                    return@launch
                }

                val alreadyDownloaded = mutableMapOf<String, Long>()
                val startTime = System.currentTimeMillis()
                var lastProgressTime = 0L
                val progressInterval = 500L

                fun onProgress(percent: Int) {
                    runOnUiThread {
                        activeDownloadPercent = percent
                        activeModelSheetDownloadListener?.invoke(selectModelData.id, percent)
                        if (100 == percent) {
                            llDownloading.visibility = View.GONE
                            spDownloaded.edit().putBoolean(selectModelId, true).apply()
                            try {
                                File(selectModelData.modelDir(this@MainActivity), ".complete").writeText("done")
                            } catch (_: Exception) {}
                            releaseDownloadWakeLock()
                            Toaster.show("${downloadingModelData?.displayName} downloaded")
                            downloadState = DownloadState.IDLE
                            activeDownloadPercent = 0
                            activeModelSheetDownloadListener?.invoke(selectModelData.id, 100)
                            setupDownloadCompletion?.invoke(true)
                            setupDownloadCompletion = null
                            setupDownloadProgress = null
                            refreshModelStatusViews()
                            refreshSettingsSummary()
                        } else {
                            tvDownloadProgress.text = "$percent%"
                            setupDownloadProgress?.invoke(percent)
                        }
                    }
                }

                fun reportProgress(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    if (force || now - lastProgressTime > progressInterval) {
                        val downloaded = alreadyDownloaded.values.sum()
                        val percent = if (totalBytes > 0) ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 99) else 0
                        onProgress(percent)
                        lastProgressTime = now
                    }
                }

                fun startDownload(
                    downloadFiles: List<DownloadableFile>,
                    isFallbackAttempt: Boolean = false
                ) {
                    if (downloadFiles.isEmpty()) {
                        if (failedDownloads.isEmpty()) {
                            downloadState = DownloadState.IDLE
                            onProgress(100)
                        } else {
                            finishDownloadFailure("Download failed for ${failedDownloads.size} file(s).")
                        }
                        return
                    }

                    val queueSet = DownloadContext.QueueSet()
                        .setParentPathFile(downloadFiles[0].file.parentFile)
                        .setMinIntervalMillisCallbackProcess(300)
                    val builder = queueSet.commit()

                    downloadFiles.forEach { item ->
                        val taskBuilder = DownloadTask.Builder(item.url, item.file)
                        getHfToken(selectModelData, item.url)?.let {
                            taskBuilder.addHeader("Authorization", "Bearer $it")
                        }
                        val task = taskBuilder.build()
                        task.info?.let { alreadyDownloaded[it.url] = it.totalOffset }
                        builder.bindSetTask(task)
                    }

                    val totalCount = downloadFiles.size
                    var currentCount = 0
                    val pendingFallbacks = mutableListOf<DownloadableFile>()

                    downloadContext = builder.setListener(createDownloadContextListener {}).build()
                    downloadContext?.start(
                        createListener1(
                            taskStart = { _, _ -> },
                            retry = { _, _ -> },
                            connected = { _, _, _, _ -> },
                            progress = { task, currentOffset, _ ->
                                alreadyDownloaded[task.url] = currentOffset
                                reportProgress(false)
                            }
                        ) { task, cause, exception, _ ->
                            when (cause) {
                                EndCause.CANCELED -> {
                                    releaseDownloadWakeLock()
                                    downloadState = DownloadState.IDLE
                                    setupDownloadCompletion?.invoke(false)
                                    setupDownloadCompletion = null
                                    setupDownloadProgress = null
                                }

                                EndCause.COMPLETED -> {
                                    val expectedBytes = expectedSizeByUrl[task.url] ?: 0L
                                    val actualBytes = task.file?.length() ?: 0L
                                    if (expectedBytes > 0L && actualBytes < expectedBytes) {
                                        Log.e(
                                            TAG,
                                            "Downloaded file incomplete for ${task.file?.name}: actual=$actualBytes expected=$expectedBytes"
                                        )
                                        finishDownloadFailure(
                                            "Download incomplete (${actualBytes / (1024 * 1024)} / ${expectedBytes / (1024 * 1024)} MB). Please retry."
                                        )
                                        return@createListener1
                                    }
                                    currentCount += 1
                                    if (currentCount >= totalCount) {
                                        if (pendingFallbacks.isNotEmpty()) {
                                            val nextBatch = pendingFallbacks.toList()
                                            pendingFallbacks.clear()
                                            modelScope.launch { startDownload(nextBatch, isFallbackAttempt = true) }
                                        } else if (failedDownloads.isEmpty()) {
                                            downloadState = DownloadState.IDLE
                                            onProgress(100)
                                        } else {
                                            finishDownloadFailure("Download failed for ${failedDownloads.size} file(s).")
                                        }
                                    }
                                }

                                else -> {
                                    Log.e(TAG, "download task ${task.id} error: $cause, ${exception?.message}")
                                    if (!isFallbackAttempt) {
                                        val fallbackUrl = fallbackUrlMap[task.url]
                                        if (fallbackUrl != null && fallbackUrl != task.url && task.file != null) {
                                            pendingFallbacks.add(DownloadableFile(task.file!!, fallbackUrl))
                                        } else {
                                            filesToDownloadWithFallback.find { it.primaryUrl == task.url }?.let {
                                                failedDownloads.add(it)
                                            }
                                        }
                                    } else {
                                        filesToDownloadWithFallback.find {
                                            it.primaryUrl == task.url || it.fallbackUrl == task.url
                                        }?.let { failedDownloads.add(it) }
                                    }

                                    currentCount += 1
                                    if (currentCount >= totalCount) {
                                        if (pendingFallbacks.isNotEmpty()) {
                                            val nextBatch = pendingFallbacks.toList()
                                            pendingFallbacks.clear()
                                            modelScope.launch { startDownload(nextBatch, isFallbackAttempt = true) }
                                        } else if (failedDownloads.isEmpty()) {
                                            downloadState = DownloadState.IDLE
                                            onProgress(100)
                                        } else {
                                            finishDownloadFailure("Download failed for ${failedDownloads.size} file(s).")
                                        }
                                    }
                                }
                            }
                        },
                        true
                    )
                }

                startDownload(nonEmptyDownloads)
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected download failure: ${e.message}", e)
                finishDownloadFailure("Download failed: ${e.message}")
            }
        }
    }

    private fun showModelPicker() {
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0E12"))
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }

        // Drag Handle (32dp x 4dp)
        val dragHandle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(4)).also {
                it.gravity = android.view.Gravity.CENTER_HORIZONTAL
                it.bottomMargin = dp(14)
            }
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_obsidian_pill_elevated)
        }
        container.addView(dragHandle)

        // Sheet Header Row: "Select AI Model" + circular close button
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val header = TextView(this).apply {
            text = "Select AI Model"
            setTextColor(Color.parseColor("#F9FAFB"))
            textSize = 20f
            typeface = androidx.core.content.res.ResourcesCompat.getFont(this@MainActivity, R.font.doto_semibold)
            letterSpacing = -0.01f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setBackgroundResource(R.drawable.bg_obsidian_pill_elevated)
            setImageResource(R.drawable.ic_sym_close)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#9CA3AF"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "Close model selection"
            setOnClickListener { sheet.dismiss() }
        }
        headerRow.addView(header)
        headerRow.addView(btnClose)
        container.addView(headerRow)

        val progressViews = mutableMapOf<String, Triple<LinearLayout, ProgressBar, TextView>>()
        val isSnap = isSnapdragonDevice()

        for (model in modelList) {
            val isDownloaded = isModelDownloaded(model) == null
            val isDownloadingThis = downloadState == DownloadState.DOWNLOADING && downloadingModelData?.id == model.id
            val isLoaded = when (model.type) {
                "litert-lm" -> isLoadGemmaModel
                "chat", "llm" -> isLoadLlmModel && model.id == selectModelId
                "multimodal", "vlm" -> isLoadVlmModel
                "paddleocr" -> isLoadCVModel
                "embedder" -> isLoadEmbedderModel
                "asr" -> isLoadAsrModel
                "reranker" -> isLoadRerankerModel
                else -> false
            }

            val cardBg = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#111319"))
                cornerRadius = dp(20).toFloat()
                setStroke(
                    dp(1),
                    Color.parseColor(if (isLoaded) "#10B981" else "#1F2430")
                )
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg
                setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).also { it.bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val nameView = TextView(this).apply {
                text = model.displayName
                setTextColor(Color.parseColor("#F9FAFB"))
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
                    it.marginEnd = dp(8)
                }
            }
            titleRow.addView(nameView)

            val hwTagText = when {
                model.type == "litert-lm" -> if (isLoadGemmaModel) (gemma4Engine?.activeBackend ?: "GPU") else "GPU"
                model.getSupportPluginIds().contains("npu") -> "NPU"
                model.getSupportPluginIds().contains("gpu") -> "GPU"
                else -> "CPU"
            }
            val hwTag = TextView(this).apply {
                text = hwTagText
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setBackgroundResource(R.drawable.bg_obsidian_pill_elevated)
                setPadding(dp(8), dp(2), dp(8), dp(2))
            }
            titleRow.addView(hwTag)
            leftCol.addView(titleRow)

            val roleText = when (model.type) {
                "litert-lm" -> "Primary LLM Â· LiteRT-LM"
                "chat", "llm" -> "Local LLM fallback"
                "paddleocr" -> "Document OCR scanner"
                "multimodal", "vlm" -> "Vision & image Q&A"
                "asr" -> "Speech transcription"
                "embedder" -> "Semantic vault search"
                else -> "On-device model"
            }
            val sizeLabel = model.sizeGb?.let { String.format(Locale.US, " Â· %.2f GB", it) } ?: ""
            val metaView = TextView(this).apply {
                text = "$roleText$sizeLabel"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 12f
                setPadding(0, dp(2), 0, 0)
            }
            leftCol.addView(metaView)
            topRow.addView(leftCol)

            // Right status badge pill + optional check_circle icon
            val rightRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val pillLabel: String
            val pillTextColor: String
            val pillBgColor: String
            when {
                isLoaded -> {
                    pillLabel = "LOADED"
                    pillTextColor = "#4EDEA3"
                    pillBgColor = "#092A20"
                }
                isDownloaded -> {
                    pillLabel = "INSTALLED"
                    pillTextColor = "#4EDEA3"
                    pillBgColor = "#092A20"
                }
                model.isNpuModel() && isSnap -> {
                    pillLabel = "NPU READY"
                    pillTextColor = "#67E8F9"
                    pillBgColor = "#0B252E"
                }
                else -> {
                    pillLabel = "DOWNLOAD"
                    pillTextColor = "#9CA3AF"
                    pillBgColor = "#171B24"
                }
            }
            val statusPill = TextView(this).apply {
                text = pillLabel
                setTextColor(Color.parseColor(pillTextColor))
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor(pillBgColor))
                    cornerRadius = dp(99).toFloat()
                    setStroke(dp(1), Color.parseColor("#1F2430"))
                }
            }
            rightRow.addView(statusPill)

            if (isLoaded) {
                val checkIcon = ImageView(this).apply {
                    setImageResource(R.drawable.ic_sym_check_circle)
                    imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).also { it.marginStart = dp(6) }
                }
                rightRow.addView(checkIcon)
            }
            topRow.addView(rightRow)
            card.addView(topRow)

            // Inline Download Progress Bar inside the active downloading card
            val progressBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(10), 0, 0)
                visibility = if (isDownloadingThis) View.VISIBLE else View.GONE
            }
            val pctRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val dlHint = TextView(this).apply {
                text = "Downloading weights on-device..."
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val dlPctText = TextView(this).apply {
                text = "${if (isDownloadingThis) activeDownloadPercent else 0}%"
                setTextColor(Color.parseColor("#10B981"))
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            pctRow.addView(dlHint)
            pctRow.addView(dlPctText)
            val dlBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = if (isDownloadingThis) activeDownloadPercent else 0
                progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#171B24"))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).also {
                    it.topMargin = dp(6)
                }
            }
            progressBox.addView(pctRow)
            progressBox.addView(dlBar)
            card.addView(progressBox)
            progressViews[model.id] = Triple(progressBox, dlBar, dlPctText)

            card.setOnClickListener {
                if (isLoaded) {
                    sheet.dismiss()
                    unloadModelType(model.type ?: "")
                    return@setOnClickListener
                }
                manualModelFilePath = null
                selectModelId = model.id
                val pos = modelList.indexOfFirst { it.id == model.id }
                if (pos >= 0) spModelList.setSelection(pos)

                if (isDownloaded) {
                    sheet.dismiss()
                    btnLoadModel.performClick()
                } else {
                    if (downloadState == DownloadState.DOWNLOADING) {
                        llDownloading.visibility = View.VISIBLE
                    } else {
                        progressBox.visibility = View.VISIBLE
                        downloadModel(model)
                    }
                }
            }

            container.addView(card)
        }

        // Extra: Select local .litertlm / .gguf model file button
        val btnLocalFile = Button(this).apply {
            text = "Import Local Model File (.litertlm / .gguf)"
            setTextColor(Color.parseColor("#9CA3AF"))
            setBackgroundResource(R.drawable.bg_obsidian_pill_surface)
            textSize = 12f
            isAllCaps = false
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).also {
                it.topMargin = dp(6)
            }
            setOnClickListener {
                sheet.dismiss()
                openModelFilePicker()
            }
        }
        container.addView(btnLocalFile)

        // Bottom Action: Cancel
        val cancelBtn = Button(this).apply {
            text = "Cancel"
            setTextColor(Color.parseColor("#F9FAFB"))
            setBackgroundResource(R.drawable.bg_obsidian_pill_elevated)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            isAllCaps = false
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).also {
                it.topMargin = dp(10)
            }
            setOnClickListener { sheet.dismiss() }
        }
        container.addView(cancelBtn)

        activeModelSheetDownloadListener = { modelId, pct ->
            progressViews[modelId]?.let { (box, bar, label) ->
                if (pct in 0..99 && downloadState == DownloadState.DOWNLOADING) {
                    box.visibility = View.VISIBLE
                    bar.progress = pct
                    label.text = "$pct%"
                } else if (pct >= 100) {
                    box.visibility = View.GONE
                    sheet.dismiss()
                }
            }
        }
        sheet.setOnDismissListener {
            activeModelSheetDownloadListener = null
        }

        val scrollView = ScrollView(this).apply {
            addView(container)
            setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.setContentView(scrollView)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0E12")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#0D0E12"))
        }
        sheet.show()
    }

    private fun unloadModelType(modelType: String) {
        modelScope.launch {
            try {
                when (modelType) {
                    "litert-lm" -> {
                        if (isLoadGemmaModel) {
                            activeGenerationJob?.cancel()
                            gemma4Engine?.close()
                            gemma4Engine = null
                            isLoadGemmaModel = false
                        }
                    }
                    "chat", "llm" -> {
                        if (::llmWrapper.isInitialized && isLoadLlmModel) {
                            try { llmWrapper.stopStream(); llmWrapper.destroy() } catch (_: Throwable) {}
                            chatList.clear()
                            chatList.add(llmSystemPrompt)
                            isLoadLlmModel = false
                        }
                    }
                    "multimodal", "vlm" -> {
                        if (::vlmWrapper.isInitialized && isLoadVlmModel) {
                            try { vlmWrapper.stopStream(); vlmWrapper.destroy() } catch (_: Throwable) {}
                            vlmChatList.clear()
                            vlmChatList.add(vlmSystemPrompty)
                            isLoadVlmModel = false
                        }
                    }
                    "paddleocr", "cv" -> {
                        if (::cvWrapper.isInitialized && isLoadCVModel) { try { cvWrapper.destroy() } catch (_: Throwable) {}; isLoadCVModel = false }
                    }
                    "embedder" -> {
                        if (isLoadEmbedderModel) {
                            try { embedderWrapper?.destroy() } catch (_: Throwable) {}
                            embedderWrapper = null
                            semanticVaultIndex.invalidate()
                            isLoadEmbedderModel = false
                        }
                    }
                    "asr" -> {
                        if (::asrWrapper.isInitialized && isLoadAsrModel) { try { asrWrapper.destroy() } catch (_: Throwable) {}; isLoadAsrModel = false }
                    }
                    "reranker" -> {
                        if (::rerankerWrapper.isInitialized && isLoadRerankerModel) { try { rerankerWrapper.destroy() } catch (_: Throwable) {}; isLoadRerankerModel = false }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error unloading $modelType: ${e.message}")
            }
            onLoadModelSuccess("Model unloaded")
        }
    }

    private fun setListeners() {
        btnAddImage.setOnClickListener { showPopupMenu(it) }
        btnAudioRecord?.setOnClickListener { switchScreen(AppScreen.VOICE) }
        btnSaveVault.setOnClickListener { sendWithHkPrompt() }

        btnNewChat.setOnClickListener {
            if (messages.isEmpty()) return@setOnClickListener
            AlertDialog.Builder(this, R.style.DarkBottomSheetDialog)
                .setTitle("New Chat")
                .setMessage("Clear this conversation?")
                .setPositiveButton("Clear") { _, _ -> clearHistory() }
                .setNegativeButton("Cancel", null)
                .show()
        }

        btnSelectModelFile.setOnClickListener { openModelFilePicker() }
        btnBrowseFiles.setOnClickListener { switchScreen(AppScreen.VAULT) }

        binding.btnCancelDownload.setOnClickListener {
            downloadContext?.stop()
            downloadState = DownloadState.IDLE
            releaseDownloadWakeLock()
            tvDownloadProgress.text = "0%"
            downloadingModelData?.downloadableFiles(downloadingModelData!!.modelDir(this))
                ?.forEach { it.file.delete() }
            binding.btnDismissDownload.performClick()
            setupDownloadCompletion?.invoke(false)
            setupDownloadCompletion = null
            setupDownloadProgress = null
        }
        binding.btnRetryDownload.setOnClickListener {
            downloadContext?.stop()
            downloadState = DownloadState.IDLE
            releaseDownloadWakeLock()
            downloadingModelData?.let { downloadModel(it) }
        }
        binding.btnDismissDownload.setOnClickListener {
            binding.llDownloading.visibility = View.GONE
        }
        btnDownload.setOnClickListener { showModelPicker() }
        btnDownload.setOnLongClickListener {
            if (selectModelId.isEmpty() && modelList.isNotEmpty()) {
                selectModelId = modelList[0].id
            }
            if (downloadState == DownloadState.DOWNLOADING) {
                if (downloadingModelData?.id == selectModelId) {
                    binding.llDownloading.visibility = View.VISIBLE
                } else {
                    Toaster.show("${downloadingModelData?.displayName} is currently downloading.")
                }
                return@setOnLongClickListener true
            }
            modelList.firstOrNull { it.id == selectModelId }?.let { downloadModel(it) }
            true
        }

        btnLoadModel.setOnClickListener {
            if (manualModelFilePath != null) {
                vTip.visibility = View.VISIBLE
                llLoading.visibility = View.VISIBLE

                val dialogBinding = DialogSelectPluginIdBinding.inflate(layoutInflater)
                dialogBinding.rbCpu.visibility = View.VISIBLE
                dialogBinding.rbCpu.text = "CPU"
                dialogBinding.rbGpu.visibility = View.VISIBLE
                dialogBinding.rbNpu.visibility = View.VISIBLE
                var selectedPluginId = if (isSnapdragonDevice()) "npu" else "cpu"
                if (isSnapdragonDevice()) dialogBinding.rbNpu.isChecked = true
                else dialogBinding.rbCpu.isChecked = true
                var nGpuLayers = 0
                dialogBinding.llGpuLayers.visibility = View.GONE
                dialogBinding.etGpuLayers.setText("35")

                dialogBinding.rgSelectPluginId.setOnCheckedChangeListener { _, checkedId ->
                    selectedPluginId = when (checkedId) {
                        R.id.rb_cpu -> "cpu"
                        R.id.rb_gpu -> "gpu"
                        R.id.rb_npu -> "npu"
                        else -> "cpu"
                    }
                    dialogBinding.llGpuLayers.visibility =
                        if (checkedId == R.id.rb_gpu) View.VISIBLE else View.GONE
                }

                val dialogOnClickListener = object : CustomDialogInterface.OnClickListener() {
                    override fun onClick(dialog: DialogInterface?, which: Int) {
                        if (dialogBinding.llGpuLayers.visibility == View.VISIBLE) {
                            val layers = (dialogBinding.etGpuLayers.text.toString().toIntOrNull() ?: 0)
                                .coerceIn(1, 99)
                            if (layers == 0) {
                                Toast.makeText(this@MainActivity, "nGpuLayers min value is 1", Toast.LENGTH_SHORT).show()
                                return
                            }
                            nGpuLayers = layers
                        }

                        when (which) {
                            DialogInterface.BUTTON_POSITIVE -> {
                                dialog?.dismiss()
                                loadManualModel(manualModelFilePath!!, selectedPluginId, nGpuLayers)
                            }
                            DialogInterface.BUTTON_NEGATIVE -> {
                                dialog?.dismiss()
                                llLoading.visibility = View.INVISIBLE
                                vTip.visibility = View.GONE
                            }
                        }
                    }
                }

                val alertDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog)
                    .setView(dialogBinding.root)
                    .setNegativeButton("Cancel", dialogOnClickListener)
                    .setPositiveButton("Load", dialogOnClickListener)
                    .setCancelable(false)
                    .create()
                alertDialog.show()
                alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#10b981"))
                alertDialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#808080"))
                dialogOnClickListener.resetPositiveButton(alertDialog)
                return@setOnClickListener
            }

            if (selectModelId.isEmpty()) {
                Toast.makeText(this@MainActivity, "Please select a model from list", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val selectModelData = modelList.firstOrNull { it.id == selectModelId }
            if (selectModelData == null) {
                Toast.makeText(this@MainActivity, "Model not found in list", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val fileName = isModelDownloaded(selectModelData)
            if (fileName != null) {
                Toaster.showLong("The \"$fileName\" file is missing. Please download it first.")
                return@setOnClickListener
            }

            vTip.visibility = View.VISIBLE
            llLoading.visibility = View.VISIBLE

            val supportPluginIds = selectModelData.getSupportPluginIds()
            var modelDataPluginId = "cpu"
            var nGpuLayers = 0

            val isSnapdragon = isSnapdragonDevice()
            val nexaManifest = selectModelData.getNexaManifest(this@MainActivity)
            val isNpuOnlyModel = nexaManifest?.PluginId == "npu" ||
                (selectModelData.isNpuModel() && selectModelData.modelFile(this@MainActivity) == null)

            if (isNpuOnlyModel && !isSnapdragon) {
                llLoading.visibility = View.INVISIBLE
                vTip.visibility = View.GONE
                Toast.makeText(
                    this@MainActivity,
                    "${selectModelData.displayName} requires a Qualcomm Snapdragon NPU. Use Gemma 4 E2B on non-Snapdragon devices.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            if (isSnapdragon && supportPluginIds.contains("npu")) {
                modelDataPluginId = "npu"
                Toast.makeText(this@MainActivity, "Optimizing for Snapdragon NPUâ€¦", Toast.LENGTH_SHORT).show()
                loadModel(selectModelData, modelDataPluginId, 0)
            } else if (selectModelData.type == "litert-lm") {
                // Gemma 4 Engine automatically selects GPU and falls back to CPU safely
                loadModel(selectModelData, "gpu", 0)
            } else if (supportPluginIds.size > 1) {
                val dialogBinding = DialogSelectPluginIdBinding.inflate(layoutInflater)
                supportPluginIds.forEach {
                    when (it) {
                        "cpu" -> {
                            dialogBinding.rbCpu.visibility = View.VISIBLE
                            dialogBinding.rbCpu.text = "CPU"
                            dialogBinding.rbCpu.isChecked = true
                        }
                        "gpu" -> {
                            dialogBinding.rbGpu.visibility = View.VISIBLE
                            dialogBinding.rbGpu.text = "GPU"
                        }
                        "npu" -> {
                            if (isSnapdragon) {
                                dialogBinding.rbNpu.visibility = View.VISIBLE
                                dialogBinding.rbNpu.text = "NPU"
                                dialogBinding.rbNpu.isChecked = true
                            }
                        }
                    }
                }
                dialogBinding.llGpuLayers.visibility = View.GONE
                dialogBinding.etGpuLayers.setText("35")
                dialogBinding.rgSelectPluginId.setOnCheckedChangeListener { _, checkedId ->
                    dialogBinding.llGpuLayers.visibility =
                        if (checkedId == R.id.rb_gpu) View.VISIBLE else View.GONE
                }

                val dialogOnClickListener = object : CustomDialogInterface.OnClickListener() {
                    override fun onClick(dialog: DialogInterface?, which: Int) {
                        modelDataPluginId = when (dialogBinding.rgSelectPluginId.checkedRadioButtonId) {
                            R.id.rb_cpu -> "cpu"
                            R.id.rb_gpu -> "gpu"
                            R.id.rb_npu -> "npu"
                            else -> "cpu"
                        }

                        nGpuLayers = 0
                        if (dialogBinding.llGpuLayers.visibility == View.VISIBLE) {
                            nGpuLayers = (dialogBinding.etGpuLayers.text.toString().toIntOrNull() ?: 0)
                                .coerceIn(1, 99)
                            if (nGpuLayers == 0) {
                                Toast.makeText(this@MainActivity, "nGpuLayers min value is 1", Toast.LENGTH_SHORT).show()
                                return
                            }
                        }
                        when (which) {
                            DialogInterface.BUTTON_POSITIVE -> {
                                dialog?.dismiss()
                                loadModel(selectModelData, modelDataPluginId, nGpuLayers)
                            }
                            DialogInterface.BUTTON_NEGATIVE -> {
                                dialog?.dismiss()
                                llLoading.visibility = View.INVISIBLE
                                vTip.visibility = View.GONE
                            }
                        }
                    }
                }
                val alertDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog)
                    .setView(dialogBinding.root)
                    .setNegativeButton("Cancel", dialogOnClickListener)
                    .setPositiveButton("Load", dialogOnClickListener)
                    .setCancelable(false)
                    .create()
                alertDialog.show()
                alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.parseColor("#10b981"))
                alertDialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.parseColor("#808080"))
                alertDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
                dialogOnClickListener.resetPositiveButton(alertDialog)
            } else {
                modelDataPluginId = supportPluginIds.firstOrNull() ?: "cpu"
                loadModel(selectModelData, modelDataPluginId, nGpuLayers)
            }
        }

        // Smart Pipeline Router on Send
        btnAskDoctor.setOnClickListener {
            var inputString = etInput.text.trim().toString()
            val hasImages = savedImageFiles.isNotEmpty()
            val hasAudio = audioFile != null

            if (inputString.isEmpty() && !hasImages && !hasAudio) {
                Toast.makeText(this@MainActivity, "Type a message or attach a photo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (inputString.isEmpty() && hasImages) {
                inputString = "Extract all text and medical data from this image."
            }

            val caps = currentCapabilities()
            if (hasAudio && !caps.hasAsr) {
                Toast.makeText(this@MainActivity, "Voice Model (Parakeet ASR) is not loaded. Tap Models to load Parakeet ASR for speech-to-text.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val route = PipelineRouter.resolveRoute(
                hasAudio = hasAudio,
                hasImages = hasImages,
                userText = inputString,
                caps = caps
            )

            if (hasImages) {
                messages.add(Message("", MessageType.IMAGES, savedImageFiles.toList()))
                reloadRecycleView()
            }

            etInput.setText("")
            etInput.clearFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(etInput.windowToken, 0)

            if (route == PipelineRouter.Route.IMAGE_MOCK_SCAN_DEMO) {
                clearImages()
                runMockScanDemo()
                return@setOnClickListener
            }

            if (inputString.isNotEmpty()) {
                messages.add(Message(inputString, MessageType.USER))
                reloadRecycleView()
            }

            if (route == PipelineRouter.Route.TEXT_PRELOADED_VAULT_FALLBACK) {
                if (!handlePreloadedQuery(inputString)) {
                    streamResponseToChat("I can look up your **eyes**, **medications**, **timeline**, **labs**, or give a **health summary**.\n\n*Tap the status bar above to load Gemma 4 E2B for full conversational Q&A.*")
                }
                return@setOnClickListener
            }

            activeGenerationJob?.cancel()
            activeGenerationJob = modelScope.launch {
                lastTokenForRepeatCheck = ""
                repeatTokenCount = 0
                streamStopRequested = false
                lastUiUpdateMs = 0L
                val sb = StringBuilder()

                when (route) {
                    PipelineRouter.Route.AUDIO_ASR_TO_LLM -> {
                        val audioFilePath = audioFile!!.absolutePath
                        audioFile = null
                        refreshTopScrollContainer()
                        asrWrapper.transcribe(AsrTranscribeInput(audioFilePath, "en", null))
                            .onSuccess { transcription ->
                                val transcript = transcription.result.transcript ?: ""
                                runOnUiThread {
                                    messages.add(Message("**\uD83C\uDFA4 Voice Note Transcribed**\n\n$transcript\n\n*Processed privately on your device*", MessageType.ASSISTANT))
                                    reloadRecycleView()
                                }
                                if (transcript.isNotBlank()) {
                                    val record = "## Audio Transcription\n**Date:** ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}\n\n$transcript"
                                    saveHealthRecord(record)

                                    if (isLoadGemmaModel || isLoadLlmModel) {
                                        val asrQuery = "Analyze this transcribed note: ${transcript.take(2800)}"
                                        val ragPrompt = buildRagPromptAsync(asrQuery, maxVaultChars = 2400)
                                        chatList.add(ChatMessage(role = "user", asrQuery.take(400)))
                                        if (isLoadGemmaModel) {
                                            streamGemma4ToChat(ragPrompt, recentConversationPairs().dropLast(1))
                                        } else {
                                            val ragChatList = chatList.dropLast(1).toMutableList()
                                            ragChatList.add(ChatMessage("user", ragPrompt))
                                            llmWrapper.applyChatTemplate(ragChatList.toTypedArray(), null, enableThinking)
                                                .onSuccess { templateOutput ->
                                                    val asrSb = StringBuilder()
                                                    llmWrapper.generateStreamFlow(
                                                        templateOutput.formattedText,
                                                        GenerationConfigSample().toGenerationConfig(null)
                                                    ).collect { handleResult(asrSb, it) }
                                                }
                                        }
                                    } else if (isLoadVlmModel) {
                                        val asrQuery = "Analyze this transcribed note: ${transcript.take(2200)}"
                                        val ragPrompt = buildRagPromptAsync(asrQuery, maxVaultChars = 2000)
                                        val asrSb = StringBuilder()
                                        streamVlmTextRag(asrQuery.take(400), ragPrompt, asrSb)
                                    } else {
                                        runOnUiThread {
                                            Toast.makeText(this@MainActivity, "Transcript saved to inbox.", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }.onFailure { error ->
                                runOnUiThread {
                                    messages.add(Message("ASR Error: ${error.message}", MessageType.PROFILE))
                                    reloadRecycleView()
                                }
                            }
                        clearImages()
                    }

                    PipelineRouter.Route.IMAGE_OCR_TO_LLM -> {
                        val pageFiles = savedImageFiles.toList()
                        val firstQuality = pageFiles.firstOrNull()?.let { preparedDocumentMap[it.absolutePath]?.qualityReport }
                        clearImages()

                        val allPagesRegions = mutableListOf<List<OcrLayoutEngine.OcrRegion>>()
                        var firstOcrError: Throwable? = null
                        pageFiles.forEachIndexed { idx, file ->
                            cvWrapper.infer(file.absolutePath).onSuccess { results ->
                                Log.i(TAG, "OCR page ${idx + 1}: ${results.size} regions, firstBbox=${results.firstOrNull()?.bbox}, firstConf=${results.firstOrNull()?.confidence}")
                                allPagesRegions.add(OcrLayoutEngine.fromNexaResults(results, pageNumber = idx + 1))
                            }.onFailure { err ->
                                if (firstOcrError == null) firstOcrError = err
                                allPagesRegions.add(emptyList())
                            }
                        }

                        if (firstOcrError != null && allPagesRegions.all { it.isEmpty() }) {
                            runOnUiThread {
                                messages.add(Message("OCR Error: $firstOcrError", MessageType.PROFILE))
                                reloadRecycleView()
                            }
                        } else {
                            val layout = OcrLayoutEngine.reconstructDocumentLayout(allPagesRegions)
                            val fullText = layout.combinedText
                            val hwAssessment = HandwritingAssessor.assess(
                                layout = layout,
                                userHint = inputString,
                                qualityReport = firstQuality
                            )
                            val classification = DocumentClassifier.classify(
                                ocrText = fullText,
                                userHint = inputString,
                                lowConfidenceRegionRatio = layout.lowConfidenceRatio,
                                ocrRegionCount = layout.totalRegions
                            )

                            runOnUiThread {
                                val hasGarbage = fullText.matches(Regex(".*[^\\x20-\\x7E\\n]{5,}.*")) ||
                                    (layout.totalRegions > 0 && layout.totalRegions < 4 && fullText.length < 25)
                                val pageNote = if (pageFiles.size > 1) " across ${pageFiles.size} pages" else ""
                                val typeLabel = if (classification.isUncertain) {
                                    "${classification.documentType.displayName} (uncertain â€” please verify)"
                                } else {
                                    classification.documentType.displayName
                                }
                                val hwNote = hwAssessment.userNotice?.let { "\n\n> âš ï¸ $it" } ?: ""
                                val content = if (hasGarbage && layout.totalRegions < 5) {
                                    "**\u26A0\uFE0F Low Quality Scan**\n\nThe document couldn't be read clearly. Try:\n- Better lighting\n- Flatten the document\n- Hold camera steady$hwNote\n\n<details><summary>View raw scan data</summary>\n\n```\n$fullText\n```\n</details>"
                                } else {
                                    "**\uD83D\uDCC4 Document Scanned** â€” ${layout.totalRegions} text regions$pageNote Â· *$typeLabel*$hwNote\n\n<details><summary>View layout-ordered text</summary>\n\n```\n$fullText\n```\n</details>"
                                }
                                messages.add(Message(content, MessageType.ASSISTANT))
                                reloadRecycleView()
                            }

                            if (fullText.isNotBlank() || isLoadVlmModel || (isLoadGemmaModel && gemma4Engine?.supportsVision == true)) {
                                val docId = "doc_${System.currentTimeMillis()}"
                                val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                val rawDraft = "## Document Scan (${classification.documentType.displayName} Â· Unverified Draft)\n**Date:** ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}\n\n${fullText.ifBlank { "(No printed OCR text â€” visual extraction attempted)" }}"
                                val originalPaths = pageFiles.map { file ->
                                    preparedDocumentMap[file.absolutePath]?.originalFile?.absolutePath ?: file.absolutePath
                                }
                                var visionActive = isLoadVlmModel || (isLoadGemmaModel && gemma4Engine?.supportsVision == true)
                                val hasGarbageOcr = fullText.matches(Regex(".*[^\\x20-\\x7E\\n]{5,}.*")) ||
                                    (layout.totalRegions > 0 && layout.totalRegions < 4 && fullText.length < 25)
                                val needsVisualUpgrade = !visionActive && (
                                    hwAssessment.likelihood != HandwritingAssessor.ScriptLikelihood.PRINTED ||
                                        hasGarbageOcr ||
                                        fullText.isBlank()
                                    )
                                val omniDownloaded = isSnapdragonDevice() &&
                                    modelList.firstOrNull { it.id == "OmniNeural-4B" }?.let { isModelDownloaded(it) == null } == true
                                if (needsVisualUpgrade && omniDownloaded) {
                                    runOnUiThread {
                                        messages.add(
                                            Message(
                                                "*Handwriting or unclear OCR detected â€” switching to OmniNeural-4B Vision for accurate reading...*",
                                                MessageType.ASSISTANT
                                            )
                                        )
                                        reloadRecycleView()
                                    }
                                    if (ensureOmniNeuralVlmLoaded()) {
                                        visionActive = true
                                    }
                                }
                                Log.i(TAG, "Extraction path: visionActive=$visionActive, vlmLoaded=$isLoadVlmModel, docType=${classification.documentType.id}, hw=${hwAssessment.likelihood}")

                                if (visionActive || isLoadGemmaModel || isLoadLlmModel) {
                                    runOnUiThread {
                                        messages.add(
                                            Message(
                                                when {
                                                    isLoadVlmModel -> "*Reading document image with OmniNeural Vision for verification...*"
                                                    visionActive -> "*Reading document image with Gemma 4 Vision for verification...*"
                                                    else -> "*Extracting structured fields for verification...*"
                                                },
                                                MessageType.ASSISTANT
                                            )
                                        )
                                        reloadRecycleView()
                                    }
                                }

                                val payload = if (visionActive) {
                                    val visionPrompt = HandwritingAssessor.buildVisionSchemaExtractionPrompt(
                                        docType = classification.documentType,
                                        ocrDraftText = fullText,
                                        todayIso = todayIso
                                    )
                                    val rawJsonOutput = llmCallSilentWithImages(
                                        imagePaths = pageFiles.map { it.absolutePath },
                                        systemPrompt = "You read medical document imagesâ€”including handwritten prescriptionsâ€”and extract exact values strictly into valid JSON without guessing missing or illegible fields.",
                                        userPrompt = visionPrompt
                                    )
                                    Log.i(TAG, "Gemma4 vision JSON output length=${rawJsonOutput?.length ?: 0}")
                                    rawJsonOutput?.let {
                                        DocumentSchemas.parseStructuredExtractionJson(classification.documentType, it)
                                    } ?: DocumentReviewState.buildDeterministicFallbackPayload(classification.documentType, layout)
                                } else if (isLoadGemmaModel || isLoadLlmModel) {
                                    val jsonPrompt = DocumentSchemas.buildExtractionPrompt(
                                        docType = classification.documentType,
                                        ocrText = fullText,
                                        todayIso = todayIso
                                    )
                                    val rawJsonOutput = llmCallSilent(
                                        "You extract medical document fields strictly into valid JSON without inventing missing data.",
                                        jsonPrompt
                                    )
                                    rawJsonOutput?.let {
                                        DocumentSchemas.parseStructuredExtractionJson(classification.documentType, it)
                                    } ?: DocumentReviewState.buildDeterministicFallbackPayload(classification.documentType, layout)
                                } else {
                                    DocumentReviewState.buildDeterministicFallbackPayload(classification.documentType, layout)
                                }

                                val existingVaultSnippet = try {
                                    VaultPipeline.loadFullVaultContext(healthVaultDir, maxChars = 2000)
                                } catch (_: Exception) {
                                    ""
                                }
                                val validatedDoc = ExtractionValidator.validate(
                                    documentId = docId,
                                    docType = classification.documentType,
                                    payload = payload,
                                    layout = layout,
                                    handwriting = hwAssessment,
                                    existingVaultText = existingVaultSnippet
                                )

                                runOnUiThread {
                                    pendingReviewDraftMarkdown = rawDraft
                                    pendingReviewSourcePaths = originalPaths
                                    documentReviewLauncher.launch(
                                        DocumentReviewActivity.createIntent(
                                            context = this@MainActivity,
                                            validatedDoc = validatedDoc,
                                            sourceImagePaths = originalPaths,
                                            typeUncertain = classification.needsUserSelection
                                        )
                                    )
                                }
                            }
                        }
                    }

                    PipelineRouter.Route.IMAGE_VLM_VISION -> {
                        val isDocExtraction = savedImageFiles.isNotEmpty() && audioFile == null && (
                            inputString.equals("Extract all text and medical data from this image.", ignoreCase = true) ||
                                inputString.contains("prescription", ignoreCase = true) ||
                                inputString.contains("extract", ignoreCase = true) ||
                                inputString.contains("lab", ignoreCase = true) ||
                                inputString.contains("report", ignoreCase = true) ||
                                inputString.contains("bill", ignoreCase = true) ||
                                inputString.contains("discharge", ignoreCase = true)
                            )
                        if (isDocExtraction) {
                            val pageFiles = savedImageFiles.toList()
                            val firstQuality = pageFiles.firstOrNull()?.let { preparedDocumentMap[it.absolutePath]?.qualityReport }
                            val originalPaths = pageFiles.map { file ->
                                preparedDocumentMap[file.absolutePath]?.originalFile?.absolutePath ?: file.absolutePath
                            }
                            clearImages()
                            runOnUiThread {
                                messages.add(Message("*Reading document image with OmniNeural Vision for verification...*", MessageType.ASSISTANT))
                                reloadRecycleView()
                            }
                            val docId = "doc_${System.currentTimeMillis()}"
                            val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            val classification = DocumentClassifier.classify(ocrText = "", userHint = inputString)
                            val targetType = if (classification.isUncertain) {
                                DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION
                            } else {
                                classification.documentType
                            }
                            val visionPrompt = HandwritingAssessor.buildVisionSchemaExtractionPrompt(
                                docType = targetType,
                                ocrDraftText = inputString,
                                todayIso = todayIso
                            )
                            val rawVlmOutput = llmCallSilentWithImages(
                                imagePaths = pageFiles.map { it.absolutePath },
                                systemPrompt = "You read medical document imagesâ€”including handwritten prescriptionsâ€”and extract exact values strictly into valid JSON without guessing missing or illegible fields.",
                                userPrompt = visionPrompt
                            )
                            val emptyLayout = OcrLayoutEngine.reconstructDocumentLayout(emptyList())
                            val payload = rawVlmOutput?.let {
                                DocumentSchemas.parseStructuredExtractionJson(targetType, it)
                            } ?: DocumentReviewState.buildDeterministicFallbackPayload(targetType, emptyLayout)
                            val hw = HandwritingAssessor.assess(emptyLayout, inputString, firstQuality)
                            val validatedDoc = ExtractionValidator.validate(docId, targetType, payload, emptyLayout, hw)
                            runOnUiThread {
                                pendingReviewDraftMarkdown = "## Document Scan (${targetType.displayName} Â· OmniNeural Vision Draft)\n\n${rawVlmOutput ?: "(No visual extraction output)"}"
                                pendingReviewSourcePaths = originalPaths
                                documentReviewLauncher.launch(
                                    DocumentReviewActivity.createIntent(
                                        context = this@MainActivity,
                                        validatedDoc = validatedDoc,
                                        sourceImagePaths = originalPaths,
                                        typeUncertain = classification.needsUserSelection
                                    )
                                )
                            }
                        } else {
                            val contents = savedImageFiles.map { VlmContent("image", it.absolutePath) }.toMutableList()
                            audioFile?.let { contents.add(VlmContent("audio", it.absolutePath)) }
                            contents.add(VlmContent("text", inputString))
                            audioFile = null
                            clearImages()
                            val sendMsg = VlmChatMessage(role = "user", contents = contents)
                            vlmChatList.add(sendMsg)
                            vlmWrapper.applyChatTemplate(vlmChatList.toTypedArray(), null, enableThinking)
                                .onSuccess {
                                    val baseConfig = GenerationConfigSample().toGenerationConfig(null)
                                    val configWithMedia = vlmWrapper.injectMediaPathsToConfig(vlmChatList.toTypedArray(), baseConfig)
                                    vlmWrapper.generateStreamFlow(it.formattedText, configWithMedia)
                                        .collect { handleResult(sb, it) }
                                }.onFailure { error ->
                                    runOnUiThread {
                                        messages.add(Message("VLM Error: ${error.message}", MessageType.PROFILE))
                                        reloadRecycleView()
                                    }
                                }
                        }
                    }

                    PipelineRouter.Route.IMAGE_NEED_MODEL_AUTO_VLM -> {
                        val pageFiles = savedImageFiles.toList()
                        val firstQuality = pageFiles.firstOrNull()?.let { preparedDocumentMap[it.absolutePath]?.qualityReport }
                        val originalPaths = pageFiles.map { file ->
                            preparedDocumentMap[file.absolutePath]?.originalFile?.absolutePath ?: file.absolutePath
                        }
                        clearImages()

                        var visionReady = isLoadVlmModel || (isLoadGemmaModel && gemma4Engine?.supportsVision == true)
                        if (!visionReady && pageFiles.isNotEmpty()) {
                            val vlmModel = modelList.firstOrNull { it.id == "OmniNeural-4B" }
                            if (vlmModel != null && isSnapdragonDevice() && isModelDownloaded(vlmModel) == null) {
                                runOnUiThread {
                                    messages.add(Message("*Switching to OmniNeural-4B Vision for accurate visual extraction...*", MessageType.ASSISTANT))
                                    reloadRecycleView()
                                }
                                visionReady = ensureOmniNeuralVlmLoaded()
                            }
                        }

                        if (visionReady && pageFiles.isNotEmpty()) {
                            val docId = "doc_${System.currentTimeMillis()}"
                            val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            val docType = DocumentClassifier.classify(
                                ocrText = "",
                                userHint = inputString
                            ).let { if (it.isUncertain) DocumentClassifier.MedicalDocumentType.HANDWRITTEN_PRESCRIPTION else it.documentType }
                            val visionPrompt = HandwritingAssessor.buildVisionSchemaExtractionPrompt(
                                docType = docType,
                                ocrDraftText = inputString,
                                todayIso = todayIso
                            )
                            val rawJsonOutput = llmCallSilentWithImages(
                                imagePaths = pageFiles.map { it.absolutePath },
                                systemPrompt = "You read medical document imagesâ€”including handwritten prescriptionsâ€”and extract exact values strictly into valid JSON without guessing missing or illegible fields.",
                                userPrompt = visionPrompt
                            )
                            val emptyLayout = OcrLayoutEngine.reconstructDocumentLayout(emptyList())
                            val payload = rawJsonOutput?.let {
                                DocumentSchemas.parseStructuredExtractionJson(docType, it)
                            } ?: DocumentReviewState.buildDeterministicFallbackPayload(docType, emptyLayout)
                            val hw = HandwritingAssessor.assess(emptyLayout, inputString, firstQuality)
                            val validatedDoc = ExtractionValidator.validate(docId, docType, payload, emptyLayout, hw)
                            runOnUiThread {
                                pendingReviewDraftMarkdown = "## Document Scan (Visual Extraction Â· Unverified Draft)\n\n${rawJsonOutput ?: ""}"
                                pendingReviewSourcePaths = originalPaths
                                documentReviewLauncher.launch(
                                    DocumentReviewActivity.createIntent(
                                        context = this@MainActivity,
                                        validatedDoc = validatedDoc,
                                        sourceImagePaths = originalPaths,
                                        typeUncertain = true
                                    )
                                )
                            }
                        } else {
                            runOnUiThread {
                                streamResponseToChat("**No Vision or OCR model available.**\n\nDownload **PaddleOCR** (documents) or **OmniNeural-4B Vision** from Settings â†’ AI Models.")
                            }
                        }
                    }

                    PipelineRouter.Route.TEXT_LLM_RAG -> {
                        val ragPrompt = buildRagPromptAsync(inputString)
                        chatList.add(ChatMessage(role = "user", inputString))
                        if (isLoadGemmaModel) {
                            streamGemma4ToChat(ragPrompt, recentConversationPairs().dropLast(1))
                        } else {
                            val ragChatList = chatList.dropLast(1).toMutableList()
                            ragChatList.add(ChatMessage("user", ragPrompt))
                            llmWrapper.applyChatTemplate(ragChatList.toTypedArray(), null, enableThinking)
                                .onSuccess { templateOutput ->
                                    llmWrapper.generateStreamFlow(
                                        templateOutput.formattedText,
                                        GenerationConfigSample().toGenerationConfig(null)
                                    ).collect { handleResult(sb, it) }
                                }.onFailure { error ->
                                    runOnUiThread {
                                        Toast.makeText(this@MainActivity, error.message, Toast.LENGTH_SHORT).show()
                                    }
                                }
                        }
                        clearImages()
                    }

                    PipelineRouter.Route.TEXT_EMBEDDER_UTILITY -> {
                        val texts = inputString.split("|").map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
                        if (texts.isNotEmpty()) {
                            embedderWrapper!!.embed(texts, EmbeddingConfig()).onSuccess { embedResult ->
                                runOnUiThread {
                                    val result = StringBuilder()
                                    val allEmbeddings = embedResult.embeddings
                                    val embeddingDim = allEmbeddings.size / texts.size
                                    texts.forEachIndexed { idx, text ->
                                        val start = idx * embeddingDim
                                        val end = start + embeddingDim
                                        val embedding = allEmbeddings.slice(start until end)
                                        val mean = embedding.average()
                                        result.append("\"$text\" â†’ ${embeddingDim}d, mean=${"%.4f".format(mean)}\n")
                                    }
                                    messages.add(Message(result.toString(), MessageType.ASSISTANT))
                                    reloadRecycleView()
                                }
                            }.onFailure { error ->
                                runOnUiThread {
                                    messages.add(Message("Embedder Error: ${error.message}", MessageType.PROFILE))
                                    reloadRecycleView()
                                }
                            }
                        }
                        clearImages()
                    }

                    PipelineRouter.Route.TEXT_RERANKER_UTILITY -> {
                        val lines = inputString.split("\n")
                        val query = lines.firstOrNull().orEmpty()
                        val documents = lines.drop(1).toTypedArray()
                        rerankerWrapper.rerank(query, documents, RerankConfig())
                            .onSuccess { rerankerResult ->
                                runOnUiThread {
                                    val result = StringBuilder("Rerank Results:\n")
                                    rerankerResult.scores?.withIndex()?.sortedByDescending { it.value }
                                        ?.forEach { (idx, score) ->
                                            result.append("${idx + 1}. ${"%.4f".format(score)}: ${documents[idx]}\n")
                                        }
                                    messages.add(Message(result.toString(), MessageType.ASSISTANT))
                                    reloadRecycleView()
                                }
                            }.onFailure { error ->
                                runOnUiThread {
                                    messages.add(Message("Error: ${error.message}", MessageType.PROFILE))
                                    reloadRecycleView()
                                }
                            }
                        clearImages()
                    }

                    PipelineRouter.Route.TEXT_VLM_REDIRECT_TO_LLM -> {
                        if (isLoadVlmModel) {
                            val ragPrompt = buildRagPromptAsync(inputString, maxVaultChars = 2200)
                            streamVlmTextRag(inputString, ragPrompt, sb)
                        } else {
                            runOnUiThread {
                                messages.add(Message("VLM is a vision model â€” attach an image first.\nFor text Q&A, load **Gemma 4 E2B** or **Qwen3-4B**.", MessageType.ASSISTANT))
                                reloadRecycleView()
                            }
                        }
                        clearImages()
                    }

                    PipelineRouter.Route.TEXT_OCR_REDIRECT_TO_LLM -> {
                        runOnUiThread {
                            messages.add(Message("OCR processes images â€” attach a document photo first.\nFor text Q&A, load **Gemma 4 E2B** or **Qwen3-4B**.", MessageType.ASSISTANT))
                            reloadRecycleView()
                        }
                        clearImages()
                    }

                    else -> clearImages()
                }
            }
        }

        btnUnloadModel.setOnClickListener {
            if (!hasLoadedModel()) {
                Toast.makeText(this@MainActivity, "model not loaded", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            modelScope.launch {
                try {
                    activeGenerationJob?.cancel()
                    if (isLoadGemmaModel) { gemma4Engine?.close(); gemma4Engine = null }
                    if (isLoadVlmModel) { vlmWrapper.stopStream(); vlmWrapper.destroy(); vlmChatList.clear(); vlmChatList.add(vlmSystemPrompty) }
                    if (isLoadLlmModel) { llmWrapper.stopStream(); llmWrapper.destroy(); chatList.clear(); chatList.add(llmSystemPrompt) }
                    if (isLoadCVModel) { cvWrapper.destroy() }
                    if (isLoadEmbedderModel) { embedderWrapper?.destroy(); embedderWrapper = null; semanticVaultIndex.invalidate() }
                    if (isLoadAsrModel) { asrWrapper.destroy() }
                    if (isLoadRerankerModel) { rerankerWrapper.destroy() }
                } catch (e: Exception) {
                    Log.w(TAG, "Error during unload: ${e.message}")
                }
                resetLoadState()
                runOnUiThread {
                    vTip.visibility = View.GONE
                    btnUnloadModel.visibility = View.GONE
                    btnStop.visibility = View.GONE
                    btnAddImage.visibility = View.VISIBLE
                    btnAudioRecord?.visibility = View.GONE
                    tvModelStatus.text = "No model loaded Â· Tap to select model"
                    refreshModelStatusViews()
                    Toast.makeText(this@MainActivity, "unload success", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnStop.setOnClickListener {
            if (!hasLoadedModel()) {
                Toast.makeText(this@MainActivity, "model not loaded", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!isLoadGemmaModel && !isLoadLlmModel && !isLoadVlmModel) {
                Toast.makeText(this@MainActivity, "Stop not applicable for embedder/reranker/asr/cv", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            activeGenerationJob?.cancel()
            modelScope.launch {
                try {
                    if (isLoadVlmModel) vlmWrapper.stopStream()
                    if (isLoadLlmModel) llmWrapper.stopStream()
                } catch (_: Exception) {}
            }
        }
    }

    fun handleResult(sb: StringBuilder, streamResult: LlmStreamResult) {
        when (streamResult) {
            is LlmStreamResult.Token -> {
                sb.append(streamResult.text)

                val token = streamResult.text.trim()
                if (token.isNotEmpty()) {
                    if (token == lastTokenForRepeatCheck) repeatTokenCount++
                    else {
                        lastTokenForRepeatCheck = token
                        repeatTokenCount = 1
                    }
                }
                if (repeatTokenCount >= MAX_REPEAT_TOKENS && !streamStopRequested) {
                    streamStopRequested = true
                    Log.w(TAG, "Garbage output detected: '$token' repeated $repeatTokenCount times.")
                    modelScope.launch {
                        try {
                            if (isLoadVlmModel) vlmWrapper.stopStream()
                            else if (isLoadLlmModel) llmWrapper.stopStream()
                        } catch (_: Exception) {}
                    }
                    runOnUiThread {
                        val errorMsg = "Model produced repetitive output and was stopped.\n\n**Try:**\n- Clear chat and retry\n- Use Gemma 4 E2B or Qwen3-4B\n- For document text: use PaddleOCR instead"
                        val size = messages.size
                        if (size > 0) {
                            messages[size - 1] = Message(errorMsg, MessageType.ASSISTANT)
                            adapter.notifyItemChanged(size - 1)
                        }
                    }
                    return
                }

                val now = System.currentTimeMillis()
                if (now - lastUiUpdateMs >= UI_UPDATE_INTERVAL_MS) {
                    lastUiUpdateMs = now
                    runOnUiThread {
                        val displayText = sanitizeModelOutput(sb.toString())
                        val size = messages.size
                        if (size == 0 || messages[size - 1].type != MessageType.ASSISTANT) {
                            messages.add(Message(displayText, MessageType.ASSISTANT))
                        } else {
                            messages[size - 1] = messages[size - 1].copy(content = displayText)
                        }
                        adapter.notifyItemChanged(messages.size - 1)
                    }
                }
            }

            is LlmStreamResult.Completed -> {
                lastTokenForRepeatCheck = ""
                repeatTokenCount = 0
                streamStopRequested = false
                lastUiUpdateMs = 0L

                val cleanContent = sanitizeModelOutput(sb.toString())

                if (isLoadVlmModel && !isLoadLlmModel && !isLoadGemmaModel) {
                    vlmChatList.add(VlmChatMessage("assistant", listOf(VlmContent("text", cleanContent))))
                    lastVlmExtraction = cleanContent
                } else {
                    chatList.add(ChatMessage("assistant", cleanContent))
                }

                runOnUiThread {
                    val citedSources = lastRetrievedSources.toList()
                    lastRetrievedSources = emptyList()
                    val size = messages.size
                    if (size > 0 && messages[size - 1].type == MessageType.ASSISTANT) {
                        messages[size - 1] = messages[size - 1].copy(
                            content = cleanContent,
                            sources = citedSources
                        )
                    } else {
                        messages.add(Message(cleanContent, MessageType.ASSISTANT, sources = citedSources))
                    }

                    val ttft = String.format(Locale.US, "%.2f", streamResult.profile.ttftMs)
                    val promptTokens = streamResult.profile.promptTokens
                    val prefillSpeed = String.format(Locale.US, "%.2f", streamResult.profile.prefillSpeed)
                    val generatedTokens = streamResult.profile.generatedTokens
                    val decodingSpeed = String.format(Locale.US, "%.2f", streamResult.profile.decodingSpeed)

                    val profileData =
                        "TTFT: $ttft ms | Prompt: $promptTokens tok\nPrefill: $prefillSpeed tok/s | Decode: $decodingSpeed tok/s\nGenerated: $generatedTokens tok"
                    if (messages.isNotEmpty() && messages.last().type == MessageType.ASSISTANT) {
                        messages.last().perfData = profileData
                    }
                    reloadRecycleView()
                }
            }

            is LlmStreamResult.Error -> {
                runOnUiThread {
                    val content = "your conversation is out of modelâ€™s context length, please start a new conversation or click clear button"
                    messages.add(Message(content, MessageType.PROFILE))
                    reloadRecycleView()
                }
            }
        }
    }

    private fun okdownload() {
        val okDownloadBuilder = OkDownload.Builder(this)
        val factory = DownloadOkHttp3Connection.Factory()
        factory.setBuilder(getUnsafeOkHttpClient())
        okDownloadBuilder.connectionFactory(factory)
        try {
            OkDownload.setSingletonInstance(okDownloadBuilder.build())
        } catch (_: Exception) {
            Log.e("download", "download init failed")
        }
    }

    private fun getUnsafeOkHttpClient(): OkHttpClient.Builder {
        try {
            val x509m: X509TrustManager = object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate?> = arrayOfNulls(0)

                @Throws(CertificateException::class)
                override fun checkServerTrusted(chain: Array<X509Certificate?>?, authType: String?) {}

                @Throws(CertificateException::class)
                override fun checkClientTrusted(chain: Array<X509Certificate?>?, authType: String?) {}
            }
            val trustAllCerts = arrayOf<TrustManager>(x509m)
            val sslContext = SSLContext.getInstance("SSL")
            sslContext.init(null, trustAllCerts, SecureRandom())
            val sslSocketFactory: SSLSocketFactory = sslContext.socketFactory
            return OkHttpClient.Builder().sslSocketFactory(
                sslSocketFactory, trustAllCerts[0] as X509TrustManager
            ).hostnameVerifier { _: String?, _: SSLSession? -> true }
        } catch (e: Exception) {
            throw RuntimeException(e)
        }
    }

    private fun openGallery() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloadDir.exists()) {
                android.media.MediaScannerConnection.scanFile(this, arrayOf(downloadDir.absolutePath), null, null)
            }
        } catch (_: Exception) {}
        startActivityForResult(Intent.createChooser(intent, "Select Image"), 1)
    }

    private fun openModelFilePicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(intent, "Select Model File"), REQUEST_CODE_MODEL_FILE)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "Please install a file manager.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAudioFilePicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "audio/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(Intent.createChooser(intent, "Select Audio File"), REQUEST_CODE_AUDIO_FILE)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "Please install a file manager.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun browseHealthFiles() {
        switchScreen(AppScreen.VAULT)
    }

    private fun browseVaultFolder(folder: File, title: String) {
        if (!folder.exists()) {
            Toast.makeText(this, "Vault not initialized", Toast.LENGTH_SHORT).show()
            return
        }

        val entries = folder.listFiles()?.filter { !it.name.startsWith(".") }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()

        if (entries.isEmpty()) {
            Toast.makeText(this, "Empty", Toast.LENGTH_SHORT).show()
            return
        }

        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(0, dp(16), 0, dp(24))
        }

        val header = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            isAllCaps = true
            setPadding(dp(20), dp(4), dp(20), dp(12))
        }
        container.addView(header)

        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(14), dp(20), dp(14))
                isClickable = true
                isFocusable = true
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener {
                    sheet.dismiss()
                    if (entry.isDirectory) {
                        browseVaultFolder(entry, entry.name)
                    } else if (entry.name.endsWith(".md", true) || entry.name.endsWith(".txt", true)) {
                        try { showFileContent(entry) }
                        catch (_: Exception) { Toast.makeText(this@MainActivity, "Error reading file", Toast.LENGTH_SHORT).show() }
                    }
                }
            }

            val icon = TextView(this).apply {
                text = if (entry.isDirectory) "/" else "."
                setTextColor(Color.parseColor("#10B981"))
                textSize = 12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, 0, dp(12), 0)
            }

            val name = TextView(this).apply {
                text = entry.name
                setTextColor(if (entry.isDirectory) Color.parseColor("#F2F2F2") else Color.parseColor("#B0B0B0"))
                textSize = 14f
                letterSpacing = -0.01f
            }

            val chevron = TextView(this).apply {
                text = if (entry.isDirectory) ">" else ""
                setTextColor(Color.parseColor("#4D4D4D"))
                textSize = 12f
                setPadding(dp(8), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                gravity = android.view.Gravity.END
            }

            row.addView(icon)
            row.addView(name)
            row.addView(chevron)
            container.addView(row)

            val sep = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    .also { it.setMargins(dp(20), 0, dp(20), 0) }
                setBackgroundColor(Color.parseColor("#0F0F0F"))
            }
            container.addView(sep)
        }

        val scrollView = ScrollView(this).apply {
            addView(container)
            setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.setContentView(scrollView)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0D0D")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.show()
    }

    private fun showFileContent(file: File) {
        val fileName = file.name
        val content = try { file.readText() } catch (_: Exception) { "Error reading file" }

        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070707"))
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }

        val header = TextView(this).apply {
            text = fileName.removeSuffix(".md").removeSuffix(".txt")
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            isAllCaps = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(header)

        val btnEdit = Button(this).apply {
            text = "Edit"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 11f
            isAllCaps = false
            setBackgroundResource(R.drawable.btn_rounded_border)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(28))
            setOnClickListener {
                sheet.dismiss()
                editFileContent(file)
            }
        }
        headerRow.addView(btnEdit)
        container.addView(headerRow)

        val markwon = Markwon.builder(this)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(this))
            .usePlugin(LinkifyPlugin.create())
            .build()

        val contentView = TextView(this).apply {
            setTextColor(Color.parseColor("#D0D0D0"))
            textSize = 13f
            setLineSpacing(0f, 1.4f)
            letterSpacing = -0.01f
            setTextIsSelectable(true)
        }
        markwon.setMarkdown(contentView, content)
        container.addView(contentView)

        val scrollView = ScrollView(this).apply {
            addView(container)
            setBackgroundColor(Color.parseColor("#070707"))
        }
        sheet.setContentView(scrollView)
        sheet.window?.navigationBarColor = Color.parseColor("#070707")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#070707"))
        }
        sheet.show()
    }

    private fun editFileContent(file: File) {
        val content = try { file.readText() } catch (_: Exception) { "" }

        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070707"))
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }

        val header = TextView(this).apply {
            text = "Edit ${file.name}"
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            isAllCaps = true
            setPadding(0, dp(4), 0, dp(12))
        }
        container.addView(header)

        val editText = EditText(this).apply {
            setText(content)
            setTextColor(Color.parseColor("#D0D0D0"))
            setHintTextColor(Color.parseColor("#4D4D4D"))
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            gravity = android.view.Gravity.START or android.view.Gravity.TOP
            minLines = 15
            maxLines = 30
            setHorizontallyScrolling(false)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val scrollView = ScrollView(this).apply {
            addView(editText)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        container.addView(scrollView)

        val btnSave = Button(this).apply {
            text = "Save Changes"
            setTextColor(Color.parseColor("#FFFFFF"))
            textSize = 13f
            isAllCaps = false
            setBackgroundResource(R.drawable.btn_send_accent)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            ).also { it.topMargin = dp(16) }
            setOnClickListener {
                try {
                    file.writeText(editText.text.toString())
                    semanticVaultIndex.invalidate()
                    Toast.makeText(this@MainActivity, "Saved", Toast.LENGTH_SHORT).show()
                    sheet.dismiss()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Error saving: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        container.addView(btnSave)

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#070707")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#070707"))
        }
        sheet.show()
    }

    private fun showSettingsDialog() {
        val systemPrompt = try {
            val promptFile = File(healthVaultDir, "04_System_Prompt/hk_system_prompt.md")
            if (promptFile.exists()) promptFile.readText() else "No system prompt loaded"
        } catch (_: Exception) { "Error loading prompt" }

        val vaultStats = try {
            var fileCount = 0
            var totalSize = 0L
            healthVaultDir.walkTopDown().forEach {
                if (it.isFile) { fileCount++; totalSize += it.length() }
            }
            "$fileCount files  Â·  ${totalSize / 1024} KB"
        } catch (_: Exception) { "â€”" }

        val modelInfo = if (hasLoadedModel()) {
            tvModelStatus.text.toString() +
                (if (manualModelFilePath != null) " Â· ${File(manualModelFilePath!!).name}" else "")
        } else {
            "No AI model loaded (vault quick lookup active)"
        }

        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(20), dp(20), dp(20), dp(32))
        }

        fun addSection(label: String, value: String) {
            val sectionLabel = TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#808080"))
                textSize = 10f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                letterSpacing = 0.1f
                isAllCaps = true
                setPadding(0, dp(16), 0, dp(4))
            }
            container.addView(sectionLabel)

            val sectionValue = TextView(this).apply {
                text = value
                setTextColor(Color.parseColor("#D0D0D0"))
                textSize = 13f
                setLineSpacing(0f, 1.3f)
                letterSpacing = -0.01f
                setTextIsSelectable(true)
            }
            container.addView(sectionValue)
        }

        val socLabel = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            android.os.Build.SOC_MODEL.isNotBlank()
        ) {
            " (${android.os.Build.SOC_MODEL})"
        } else {
            ""
        }
        addSection("Model", modelInfo)
        addSection(
            "Hardware",
            if (isSnapdragonDevice()) "Snapdragon$socLabel (NPU / GPU / CPU)"
            else "Non-Snapdragon$socLabel (GPU / CPU fallback)"
        )
        addSection("Health Vault", vaultStats)
        addSection("System Prompt", systemPrompt)
        addSection("Privacy", "All processing happens on-device.\nNo data is transmitted to any server.")

        val advBtn = Button(this).apply {
            text = "Advanced Mode"
            setTextColor(Color.parseColor("#808080"))
            textSize = 12f
            isAllCaps = false
            setBackgroundResource(R.drawable.btn_rounded_border)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).also { it.topMargin = dp(20) }
            setOnClickListener {
                sheet.dismiss()
                toggleAdvancedMode()
            }
        }
        container.addView(advBtn)

        val scrollView = ScrollView(this).apply {
            addView(container)
            setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.setContentView(scrollView)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0D0D")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun saveHealthRecord(content: String) {
        try {
            val file = VaultPipeline.saveInboxRecord(healthVaultDir, content)
            semanticVaultIndex.invalidate()
            Log.d(TAG, "Health record saved: ${file.absolutePath}")
            runOnUiThread {
                Toast.makeText(this, "\u2705 Saved â†’ 00_Inbox/${file.name}", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving health record", e)
        }
    }

    private fun handleModelFileSelection(uri: Uri) {
        try {
            contentResolver.query(uri, null, null, null, null)?.use {
                if (it.moveToFirst()) {
                    val displayNameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val fileName = if (displayNameIndex >= 0) it.getString(displayNameIndex) else "model.gguf"

                    if (!fileName.endsWith(".gguf", ignoreCase = true) &&
                        !fileName.endsWith(".litertlm", ignoreCase = true)
                    ) {
                        Toast.makeText(this, "Please select a .gguf or .litertlm model file", Toast.LENGTH_LONG).show()
                        return
                    }

                    val destFile = File(filesDir, "manual_models/$fileName")
                    destFile.parentFile?.mkdirs()

                    contentResolver.openInputStream(uri)?.use { input ->
                        destFile.outputStream().use { output -> input.copyTo(output) }
                    }

                    manualModelFilePath = destFile.absolutePath
                    Toast.makeText(this, "Model selected: $fileName\nTap 'Load' to initialize", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Error loading file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 0) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openGallery()
            } else {
                Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == 2001) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openCamera()
            } else {
                Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == 1002) {
            if (grantResults.isNotEmpty() && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Microphone permission needed for voice recording", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_CODE_MODEL_FILE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                data.data?.let { handleModelFileSelection(it) }
            }
            return
        }

        if (requestCode == REQUEST_CODE_AUDIO_FILE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                data.data?.let { importAudioFile(it) }
            }
            return
        }

        if (requestCode == 1) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                data.data?.let { uri ->
                    modelScope.launch(Dispatchers.IO) {
                        val copied = copyUriToTempImage(uri)
                        if (copied != null) {
                            runOnUiThread {
                                prepareAndAttachDocumentFile(copied, autoAnalyze = false)
                            }
                        } else {
                            runOnUiThread {
                                Toast.makeText(this@MainActivity, "Save Image failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            return
        } else if (requestCode == 1001 && resultCode == Activity.RESULT_OK) {
            photoFile?.let { file ->
                if (file.exists()) {
                    prepareAndAttachDocumentFile(file, autoAnalyze = false)
                }
            }
            return
        }
    }

    private fun copyUriToTempImage(uri: Uri): File? {
        return try {
            val tempDir = File(filesDir, "tmp").apply { if (!exists()) mkdirs() }
            val tempFile = File(tempDir, "uri_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (tempFile.exists() && tempFile.length() > 0L) tempFile else null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy image URI", e)
            null
        }
    }

    private fun prepareAndAttachDocumentFile(sourceFile: File, autoAnalyze: Boolean) {
        val preferOcrRes = isLoadCVModel || !isLoadVlmModel
        modelScope.launch(Dispatchers.IO) {
            val prepared = try {
                ImagePreprocessor.prepareDocumentImage(
                    sourceFile = sourceFile,
                    storageRootDir = filesDir,
                    forOcr = preferOcrRes
                )
            } catch (e: Exception) {
                Log.w(TAG, "Image preprocessing fallback: ${e.message}")
                null
            }

            runOnUiThread {
                if (prepared != null) {
                    if (preparedDocumentMap.size >= 20) {
                        val oldestKey = preparedDocumentMap.keys.firstOrNull()
                        if (oldestKey != null) preparedDocumentMap.remove(oldestKey)
                    }
                    preparedDocumentMap[prepared.processedFile.absolutePath] = prepared
                    savedImageFiles.add(prepared.processedFile)
                    refreshTopScrollContainer()
                    if (autoAnalyze) switchScreen(AppScreen.CHAT)

                    val report = prepared.qualityReport
                    if (report.shouldRetake) {
                        messages.add(
                            Message(
                                "**\u26A0\uFE0F Low Image Quality Detected**\n\n${report.userMessage ?: "Please capture the document again in better lighting."}\n\n*Your original image was kept untouched. Tap the camera/scanner icon to retake, or tap Send to proceed anyway.*",
                                MessageType.ASSISTANT
                            )
                        )
                        reloadRecycleView()
                    } else if (autoAnalyze) {
                        if (!report.userMessage.isNullOrBlank()) {
                            Toast.makeText(this@MainActivity, report.userMessage, Toast.LENGTH_LONG).show()
                        }
                        etInput.setText("Extract all text and medical data from this document.")
                        btnAskDoctor.performClick()
                    }
                } else {
                    // Safe fallback preserving legacy behavior if preprocessing fails
                    val fallbackFile = File(filesDir, "chat_${System.currentTimeMillis()}.jpg")
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
                    val sample = ImagePreprocessor.computeInSampleSize(bounds.outWidth, bounds.outHeight, 1920)
                    val bmp = BitmapFactory.decodeFile(
                        sourceFile.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                    if (bmp != null && saveBitmapToFile(bmp, fallbackFile)) {
                        savedImageFiles.add(fallbackFile)
                        refreshTopScrollContainer()
                        if (autoAnalyze) {
                            switchScreen(AppScreen.CHAT)
                            etInput.setText("Extract all text and medical data from this document.")
                            btnAskDoctor.performClick()
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Could not load document image", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun saveBitmapToFile(bitmap: Bitmap, file: File): Boolean {
        return try {
            val tempDir = File(this.filesDir, "tmp").apply { if (!exists()) mkdirs() }
            val tempFile = File(tempDir, "tmp_${System.currentTimeMillis()}.jpg")
            FileOutputStream(tempFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
            }
            // Keep high-res aspect-preserving image for PaddleOCR accuracy when OCR is active;
            // downscale/squareCrop for VLM 448x448 when VLM-only.
            if (isLoadCVModel) {
                ImgUtil.downscaleAndSave(
                    imageFile = tempFile,
                    outFile = file,
                    maxSize = 1920,
                    format = Bitmap.CompressFormat.JPEG,
                    quality = 95
                )
            } else {
                val outFile = File(tempDir, "out_${System.currentTimeMillis()}.jpg")
                ImgUtil.squareCrop(
                    ImgUtil.downscaleAndSave(
                        imageFile = tempFile,
                        outFile = outFile,
                        maxSize = 448,
                        format = Bitmap.CompressFormat.JPEG,
                        quality = 90
                    ), file, 448
                )
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun stopRecord(cancel: Boolean) {
        wavRecorder?.stopRecording()
        wavRecorder = null
        bottomPanel.visibility = View.GONE
        if (cancel) {
            audioFile = null
        }
        refreshTopScrollContainer()
    }

    private fun importAudioFile(uri: Uri) {
        Toast.makeText(this, "Importing audio...", Toast.LENGTH_SHORT).show()
        modelScope.launch {
            try {
                val audioDir = File(filesDir, "audio").apply { if (!exists()) mkdirs() }
                val outputFile = File(audioDir, "imported_${System.currentTimeMillis()}.wav")
                val success = convertAudioToWav(uri, outputFile)
                runOnUiThread {
                    if (success && outputFile.exists() && outputFile.length() > 44) {
                        audioFile = outputFile
                        refreshTopScrollContainer()
                        Toast.makeText(this@MainActivity, "Audio imported â€” tap Ask Doctor to transcribe", Toast.LENGTH_SHORT).show()
                    } else {
                        outputFile.delete()
                        Toast.makeText(this@MainActivity, "Could not import audio file", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Import failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun convertAudioToWav(uri: Uri, outputFile: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(this, uri, null)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) return false

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val srcSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val srcChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val targetSampleRate = 16000

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val allPcm = mutableListOf<Short>()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)!!
                    val shorts = ShortArray(bufferInfo.size / 2)
                    buf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                    allPcm.addAll(shorts.asList())
                    codec.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputDone = true
                    }
                }
            }
            codec.stop()
            codec.release()
            extractor.release()

            val mono: ShortArray = if (srcChannels == 1) {
                allPcm.toShortArray()
            } else {
                ShortArray(allPcm.size / srcChannels) { i ->
                    var sum = 0L
                    for (ch in 0 until srcChannels) sum += allPcm[i * srcChannels + ch]
                    (sum / srcChannels).toShort()
                }
            }

            val resampled: ShortArray = if (srcSampleRate == targetSampleRate || mono.size < 2) {
                mono
            } else {
                val ratio = srcSampleRate.toDouble() / targetSampleRate.toDouble()
                val outLen = (mono.size / ratio).toInt()
                ShortArray(outLen) { i ->
                    val pos = i * ratio
                    val idx = pos.toInt().coerceAtMost(mono.size - 2)
                    val frac = pos - idx
                    ((mono[idx] * (1.0 - frac)) + (mono[idx + 1] * frac)).toInt().toShort()
                }
            }

            val dataSize = resampled.size * 2
            FileOutputStream(outputFile).use { fos ->
                fos.write("RIFF".toByteArray())
                fos.write(wavIntToLe(dataSize + 36))
                fos.write("WAVE".toByteArray())
                fos.write("fmt ".toByteArray())
                fos.write(wavIntToLe(16))
                fos.write(wavShortToLe(1))
                fos.write(wavShortToLe(1))
                fos.write(wavIntToLe(targetSampleRate))
                fos.write(wavIntToLe(targetSampleRate * 2))
                fos.write(wavShortToLe(2))
                fos.write(wavShortToLe(16))
                fos.write("data".toByteArray())
                fos.write(wavIntToLe(dataSize))
                val pcmBytes = ByteArray(dataSize)
                for (i in resampled.indices) {
                    pcmBytes[i * 2] = (resampled[i].toInt() and 0xFF).toByte()
                    pcmBytes[i * 2 + 1] = (resampled[i].toInt() shr 8 and 0xFF).toByte()
                }
                fos.write(pcmBytes)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "convertAudioToWav failed", e)
            try { extractor.release() } catch (_: Exception) {}
            false
        }
    }

    private fun wavIntToLe(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(),
        (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte()
    )

    private fun wavShortToLe(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte()
    )

    private fun startRecord() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1002)
            return
        }
        bottomPanel.visibility = View.VISIBLE
        val file = File(filesDir, "audio").apply { if (!exists()) mkdirs() }
        audioFile = File(file, "audio_${System.currentTimeMillis()}.wav")
        wavRecorder = WavRecorder()
        wavRecorder?.startRecording(audioFile!!)
    }

    private fun clearHistory() {
        activeGenerationJob?.cancel()
        if (isLoadLlmModel) {
            chatList.clear()
            chatList.add(llmSystemPrompt)
            modelScope.launch { try { llmWrapper.reset() } catch (_: Exception) {} }
        } else {
            chatList.clear()
            chatList.add(llmSystemPrompt)
        }
        if (isLoadVlmModel) {
            vlmChatList.clear()
            vlmChatList.add(vlmSystemPrompty)
            modelScope.launch { try { vlmWrapper.reset() } catch (_: Exception) {} }
        }
        messages.clear()
        audioFile = null
        clearImages()
        reloadRecycleView()
    }

    private fun showAudioChoiceSheet() {
        if (!isLoadAsrModel) {
            Toast.makeText(this, "Voice model (Parakeet ASR) not loaded yet â€” check Models", Toast.LENGTH_SHORT).show()
            return
        }
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }

        val header = TextView(this).apply {
            text = "VOICE INPUT"
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            isAllCaps = true
            setPadding(0, 0, 0, dp(16))
        }
        container.addView(header)

        val btnRecord = TextView(this).apply {
            text = "\uD83C\uDFA4  Record Now"
            setTextColor(Color.parseColor("#F2F2F2"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                startRecord()
            }
        }
        container.addView(btnRecord)

        val sep = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(Color.parseColor("#1A1A1A"))
        }
        container.addView(sep)

        val btnImport = TextView(this).apply {
            text = "\uD83D\uDCC1  Import Audio File"
            setTextColor(Color.parseColor("#F2F2F2"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                openAudioFilePicker()
            }
        }
        container.addView(btnImport)

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0D0D")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.show()
    }

    private fun showPopupMenu(anchorView: View) {
        val sheet = BottomSheetDialog(this, R.style.DarkBottomSheetDialog)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0D0D"))
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }

        val header = TextView(this).apply {
            text = "Add Document"
            setTextColor(Color.parseColor("#4D4D4D"))
            textSize = 10f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            isAllCaps = true
            setPadding(0, 0, 0, dp(16))
        }
        container.addView(header)

        val btnCamera = TextView(this).apply {
            text = "Scan Document (Camera)"
            setTextColor(Color.parseColor("#F9FAFB"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                openDocumentScanner()
            }
        }
        container.addView(btnCamera)

        val sep0 = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(Color.parseColor("#1F2430"))
        }
        container.addView(sep0)

        val btnVoiceNote = TextView(this).apply {
            text = "Record Consultation (Voice)"
            setTextColor(Color.parseColor("#F9FAFB"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                switchScreen(AppScreen.VOICE)
            }
        }
        container.addView(btnVoiceNote)

        val sep1 = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(Color.parseColor("#0F0F0F"))
        }
        container.addView(sep1)

        val btnGallery = TextView(this).apply {
            text = "Choose from Photos"
            setTextColor(Color.parseColor("#F2F2F2"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                openGallery()
            }
        }
        container.addView(btnGallery)

        val sep2 = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(Color.parseColor("#0F0F0F"))
        }
        container.addView(sep2)

        val btnImportAudio = TextView(this).apply {
            text = "Import Audio File"
            setTextColor(Color.parseColor("#F2F2F2"))
            textSize = 15f
            setPadding(0, dp(14), 0, dp(14))
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                sheet.dismiss()
                if (isLoadAsrModel) {
                    openAudioFilePicker()
                } else {
                    Toast.makeText(this@MainActivity, "Voice model (Parakeet ASR) not loaded yet", Toast.LENGTH_SHORT).show()
                }
            }
        }
        container.addView(btnImportAudio)

        sheet.setContentView(container)
        sheet.window?.navigationBarColor = Color.parseColor("#0D0D0D")
        sheet.setOnShowListener {
            val bs = sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bs?.setBackgroundColor(Color.parseColor("#0D0D0D"))
        }
        sheet.show()
    }

    private fun checkAndOpenCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 2001)
        } else {
            openCamera()
        }
    }

    private fun openCamera() {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        photoFile = File(
            getExternalFilesDir(Environment.DIRECTORY_PICTURES),
            "photo_${System.currentTimeMillis()}.jpg"
        )
        photoUri = FileProvider.getUriForFile(
            this,
            "${applicationContext.packageName}.fileprovider",
            photoFile!!
        )
        intent.putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        startActivityForResult(intent, 1001)
    }

    private fun clearImages() {
        savedImageFiles.clear()
        refreshTopScrollContainer()
    }

    private fun refreshTopScrollContainer() {
        runOnUiThread {
            topScrollContainer.removeAllViews()
            if (savedImageFiles.isEmpty() && audioFile == null) {
                scrollImages.visibility = View.GONE
                return@runOnUiThread
            }

            scrollImages.visibility = View.VISIBLE

            for (file in savedImageFiles) {
                val itemView = LayoutInflater.from(this)
                    .inflate(R.layout.item_image_scroll, topScrollContainer, false)
                val ivImage = itemView.findViewById<ImageView>(R.id.iv_image)
                val btnRemove = itemView.findViewById<ImageButton>(R.id.btn_remove)

                ivImage.setImageURI(Uri.fromFile(file))
                btnRemove.setOnClickListener {
                    savedImageFiles.remove(file)
                    refreshTopScrollContainer()
                }
                topScrollContainer.addView(itemView)
            }

            if (audioFile != null) {
                val audioView = LayoutInflater.from(this)
                    .inflate(R.layout.item_audio_scroll, topScrollContainer, false)
                val audioName = audioView.findViewById<TextView>(R.id.tv_audio_name)
                val audioType = audioView.findViewById<TextView>(R.id.tv_audio_type)
                val btnRemove = audioView.findViewById<ImageButton>(R.id.btn_audio_remove)
                audioName.text = audioFile!!.name
                audioType.text = audioFile!!.extension.ifBlank { "wav" }

                btnRemove.setOnClickListener {
                    audioFile = null
                    refreshTopScrollContainer()
                }
                topScrollContainer.addView(audioView)
            }
        }
    }

    private fun reloadRecycleView() {
        adapter.notifyDataSetChanged()
        if (messages.isNotEmpty()) {
            binding.rvChat.scrollToPosition(messages.size - 1)
        }
        updateEmptyState()
    }

    private fun updateEmptyState() {
        if (messages.isEmpty()) {
            llEmptyState.visibility = View.VISIBLE
            binding.rvChat.visibility = View.GONE
        } else {
            llEmptyState.visibility = View.GONE
            binding.rvChat.visibility = View.VISIBLE
        }
    }

    /**
     * 4-stage Agentic Vault Pipeline for `00_Inbox/`:
     * Classify -> Route -> Format -> Append + Archive/Clean up.
     */
    private fun runInboxHousekeeping() {
        val inboxDir = File(healthVaultDir, "00_Inbox")
        if (!inboxDir.exists()) {
            Toast.makeText(this, "Inbox is empty â€” nothing to organize", Toast.LENGTH_SHORT).show()
            return
        }

        val inboxFiles = inboxDir.listFiles()?.filter { it.isFile && it.extension.equals("md", ignoreCase = true) } ?: emptyList()
        if (inboxFiles.isEmpty()) {
            Toast.makeText(this, "No records in inbox to organize", Toast.LENGTH_SHORT).show()
            return
        }

        if (!isLoadGemmaModel && !isLoadLlmModel) {
            Toast.makeText(this, "Load Gemma 4 E2B or an LLM first to organize records", Toast.LENGTH_SHORT).show()
            return
        }

        messages.add(Message("Organize my inbox (${inboxFiles.size} file${if (inboxFiles.size != 1) "s" else ""})", MessageType.USER))
        messages.add(Message("*Organizing inbox â€” processing ${inboxFiles.size} record${if (inboxFiles.size != 1) "s" else ""}...*", MessageType.ASSISTANT))
        reloadRecycleView()

        modelScope.launch {
            var processed = 0
            var filed = 0

            for (file in inboxFiles) {
                val content = try { file.readText() } catch (_: Exception) { continue }
                if (content.isBlank()) {
                    file.delete()
                    continue
                }

                processed++
                updateStatus("*Organizing inbox â€” $processed/${inboxFiles.size}: ${file.nameWithoutExtension}...*")

                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val classifyPrompt = """You are a medical data classifier. Analyze the input and respond with EXACTLY this format:

CATEGORY: [one of: medication, lab, eye, cardio, gi, ortho, skin, immune, neuro, genetics, diet, exercise, inventory, visit, therapy, insurance, not_medical]
SUMMARY: [one-line summary of the medical data]
ENTITIES: [key medical entities â€” drug names, dosages, test values, diagnoses, etc.]

If the data contains MULTIPLE categories, list them comma-separated in CATEGORY.
If the data is NOT medically relevant at all, use: CATEGORY: not_medical"""

                val stage1Result = llmCallSilent(classifyPrompt, content) ?: continue
                val parsed = VaultPipeline.parseStage1(stage1Result)
                if (parsed.isNotMedical) continue

                val targetFiles = linkedMapOf<String, File>()
                for (route in VaultPipeline.routeCategories(parsed.categories)) {
                    targetFiles[route] = File(healthVaultDir, route)
                }
                val timelineFile = VaultPipeline.findOrCreateTimelineFile(healthVaultDir, today)
                targetFiles[timelineFile.relativeTo(healthVaultDir).path.replace('\\', '/')] = timelineFile

                if (targetFiles.isEmpty()) continue

                var fileFiled = false
                for ((relPath, targetFile) in targetFiles) {
                    val existingContent = try {
                        if (targetFile.exists()) {
                            val text = targetFile.readText()
                            if (text.length <= 2000) text
                            else text.take(500) + "\n...\n" + text.takeLast(1500)
                        } else ""
                    } catch (_: Exception) { "" }

                    val isTimeline = relPath.contains("Timeline") || relPath.contains("02_Timeline")
                    val formatPrompt = if (isTimeline) {
                        "You are updating a medical timeline. Add a brief dated entry.\nOutput ONLY the new bullet point to append.\nFormat: - **$today**: [brief outcome]"
                    } else {
                        "You are a medical record keeper updating: $relPath\n\nEXISTING TAIL:\n$existingContent\n\nOutput ONLY the new content to APPEND. Match existing style. Date: $today"
                    }

                    val formatted = llmCallSilent(
                        formatPrompt,
                        "Summary: ${parsed.summary}\nEntities: ${parsed.entities}\n\nRaw:\n$content"
                    ) ?: continue

                    if (formatted.isBlank()) continue

                    try {
                        targetFile.parentFile?.mkdirs()
                        if (targetFile.exists()) {
                            targetFile.appendText("\n\n$formatted")
                        } else {
                            targetFile.writeText("# ${targetFile.nameWithoutExtension.replace("_", " ")}\n\n$formatted")
                        }
                        fileFiled = true
                    } catch (_: Exception) {}
                }

                if (fileFiled) {
                    filed++
                    file.delete()
                }
            }

            if (filed > 0) {
                semanticVaultIndex.invalidate()
            }

            val resultMsg = if (filed > 0) {
                "Organized **$filed** record${if (filed != 1) "s" else ""} from inbox into vault files."
            } else if (processed > 0) {
                "Processed $processed record${if (processed != 1) "s" else ""} but none had medical content to file."
            } else {
                "Inbox was empty â€” nothing to organize."
            }
            updateStatus(resultMsg)
        }
    }

    companion object {
        private const val SP_DOWNLOADED = "sp_downloaded"
        private const val TAG = "HealthPassport"
        private const val REQUEST_CODE_MODEL_FILE = 2000
        private const val REQUEST_CODE_AUDIO_FILE = 2002

        const val MODEL_TYPE_LLM = "chat"
        const val MODEL_TYPE_VLM = "multimodal"
        const val MODEL_TYPE_OCR = "paddleocr"
        const val MODEL_TYPE_ASR = "asr"
        const val MODEL_TYPE_EMBEDDING = "embedder"
        const val MODEL_TYPE_RERANKER = "reranker"
    }
}
