// Health Passport — Gemma 4 Engine
//
// Wraps Google AI Edge LiteRT-LM (com.google.ai.edge.litertlm) to run
// Gemma 4 E2B on-device via GPU (or CPU fallback).
//
// Model: litert-community/gemma-4-E2B-it-litert-lm (~2.58 GB)
// HuggingFace: https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
//
// Licensed under the Apache License, Version 2.0.

package com.nexa.demo.engine

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages a single Gemma 4 E2B Engine instance via Google AI Edge LiteRT-LM.
 */
class Gemma4Engine(
    private val modelPath: String,
    private val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    private val cacheDir: String? = null,
    private val preferGpu: Boolean = true,
) : AutoCloseable {

    private var engine: Engine? = null

    /** Actual backend selected during [initialize] ("GPU" or "CPU"). */
    var activeBackend: String = "Uninitialized"
        private set

    /** True when LiteRT-LM vision encoder initialised cleanly for multimodal image prompts. */
    var supportsVision: Boolean = false
        private set

    companion object {
        private const val TAG = "Gemma4Engine"

        const val MODEL_FILENAME = "gemma-4-E2B-it.litertlm"
        const val DOWNLOAD_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        const val MODEL_ID = "gemma4-e2b"
        const val SIZE_GB = 2.58
        const val DEFAULT_MAX_NUM_TOKENS = 4096
        const val MAX_IMAGES_PER_PROMPT = 4
        const val MAX_USER_MESSAGE_CHARS = 5200
        const val MAX_SYSTEM_PROMPT_CHARS = 3800
        const val COMPACT_USER_MESSAGE_CHARS = 2200
        const val COMPACT_SYSTEM_PROMPT_CHARS = 1200
        private const val MIN_VALID_LITERTLM_BYTES = 1024L * 1024L
        private val LITERTLM_MAGIC = byteArrayOf(0x4C, 0x49, 0x54, 0x45, 0x52, 0x54, 0x4C, 0x4D) // "LITERTLM"

        /**
         * Validates that [file] is a complete, genuine `.litertlm` archive before calling
         * `Engine.initialize()`, preventing native SIGSEGV inside `liblitertlm_jni.so` on
         * truncated or invalid downloads.
         *
         * @return null if valid, or a descriptive error reason if invalid/incomplete.
         */
        internal fun validateModelFile(file: File): String? {
            if (!file.exists() || !file.isFile) {
                return "Gemma 4 model file missing at: ${file.absolutePath}"
            }
            if (file.length() < MIN_VALID_LITERTLM_BYTES) {
                return "Gemma 4 model file is too small (${file.length()} bytes); please re-download."
            }
            val header = ByteArray(LITERTLM_MAGIC.size)
            val bytesRead = try {
                file.inputStream().use { it.read(header) }
            } catch (e: Exception) {
                return "Cannot read Gemma 4 model file: ${e.message}"
            }
            if (bytesRead < LITERTLM_MAGIC.size || !header.contentEquals(LITERTLM_MAGIC)) {
                return "Invalid or corrupted Gemma 4 model header; please re-download."
            }
            val parentDir = file.parentFile
            if (parentDir?.parentFile?.name == "models" && !File(parentDir, ".complete").exists()) {
                return "Gemma 4 download is incomplete (missing .complete marker); please finish downloading."
            }
            return null
        }

        internal fun isTokenLimitError(error: Throwable): Boolean {
            val msg = error.message?.lowercase().orEmpty()
            return msg.contains("status code 3") ||
                msg.contains("too long") ||
                msg.contains("maxmum") ||
                msg.contains("maximum no. of tokens") ||
                msg.contains("max_num_tokens")
        }

        internal fun clampUserMessage(userMessage: String, maxChars: Int = MAX_USER_MESSAGE_CHARS): String {
            val trimmed = userMessage.trim()
            if (trimmed.length <= maxChars) return trimmed
            val marker = "\n\n[...middle trimmed for model context...]\n\n"
            val available = (maxChars - marker.length).coerceAtLeast(100)
            val headChars = (available * 0.45).toInt()
            val tailChars = (available - headChars).coerceAtLeast(1)
            return trimmed.take(headChars) + marker + trimmed.takeLast(tailChars)
        }

        private const val DEFAULT_SYSTEM_PROMPT =
            "You are a trusted medical record assistant for Health Passport. " +
            "You help users understand, retrieve, and summarize their personal health records. " +
            "Answer only from the provided health vault context. " +
            "If information is unavailable in the user's records, say so explicitly—never guess or invent medical facts. " +
            "Be concise, warm, and clinically accurate."
    }

    /**
     * Load the model file and initialise the LiteRT-LM engine.
     * Attempts GPU first when [preferGpu] is true; if GPU initialisation fails,
     * explicitly falls back to CPU and records [activeBackend] = "CPU".
     */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        check(engine == null) { "Gemma4Engine is already initialised. Call close() before re-initialising." }
        val file = File(modelPath)
        val validationError = validateModelFile(file)
        require(validationError == null) {
            validationError ?: "Invalid Gemma 4 model file at: $modelPath"
        }
        Log.i(TAG, "Initialising Gemma 4 E2B from: $modelPath")

        val attempts = buildList {
            if (preferGpu) {
                add(Triple(true, true, "GPU+VisionGPU"))
                add(Triple(true, false, "GPU+VisionCPU"))
                add(Triple(true, null, "GPU-TextOnly"))
            }
            add(Triple(false, false, "CPU+VisionCPU"))
            add(Triple(false, null, "CPU-TextOnly"))
        }

        var lastError: Exception? = null
        for ((useGpu, visionGpu, label) in attempts) {
            try {
                val cfg = buildEngineConfig(gpu = useGpu, visionGpu = visionGpu)
                val eng = Engine(cfg)
                eng.initialize()
                engine = eng
                activeBackend = if (useGpu) "GPU" else "CPU"
                supportsVision = visionGpu != null
                Log.i(TAG, "Gemma 4 E2B initialised ($label): backend=$activeBackend, supportsVision=$supportsVision")
                return@withContext
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Gemma 4 init attempt $label failed: ${e.message}")
            }
        }
        throw lastError ?: IllegalStateException("Unable to initialise Gemma 4 E2B")
    }

    /**
     * Stream a response to [userMessage] as a Kotlin Flow of token strings.
     */
    fun sendMessageStream(
        userMessage: String,
        contextSnippet: String? = null,
        recentHistory: List<Pair<String, String>> = emptyList(),
    ): Flow<String> = flow {
        val eng = checkNotNull(engine) {
            "Engine not initialised. Call initialize() before sendMessageStream()."
        }

        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(buildSystemContent(contextSnippet, recentHistory)),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7),
        )
        val boundedUser = clampUserMessage(userMessage)
        var emittedAny = false

        try {
            eng.createConversation(conversationConfig).use { conversation ->
                conversation.sendMessageAsync(boundedUser)
                    .catch { e -> Log.e(TAG, "Stream error: ${e.message}", e); throw e }
                    .collect { message ->
                        val chunk = message.toString()
                        if (chunk.isNotEmpty()) {
                            emittedAny = true
                            emit(chunk)
                        }
                    }
            }
        } catch (e: Throwable) {
            if (!emittedAny && isTokenLimitError(e)) {
                Log.w(TAG, "Input exceeded model token limit (${e.message}); retrying with compact context.")
                val compactConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt.take(COMPACT_SYSTEM_PROMPT_CHARS)),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7),
                )
                val compactUser = clampUserMessage(userMessage, COMPACT_USER_MESSAGE_CHARS)
                eng.createConversation(compactConfig).use { conversation ->
                    conversation.sendMessageAsync(compactUser)
                        .catch { retryErr -> Log.e(TAG, "Compact retry stream error: ${retryErr.message}", retryErr); throw retryErr }
                        .collect { message ->
                            val chunk = message.toString()
                            if (chunk.isNotEmpty()) emit(chunk)
                        }
                }
            } else {
                throw e
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Single-shot (non-streaming) inference, used for silent pipeline steps
     * (e.g., Stage 1 classification and Stage 3 vault formatting).
     */
    suspend fun sendMessage(
        userMessage: String,
        contextSnippet: String? = null,
        customSystemPrompt: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val eng = checkNotNull(engine) { "Engine not initialised." }
        val sysText = (customSystemPrompt ?: buildSystemContent(contextSnippet, emptyList()))
            .take(MAX_SYSTEM_PROMPT_CHARS)
        val boundedUser = clampUserMessage(userMessage)

        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(sysText),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
        )

        try {
            eng.createConversation(conversationConfig).use { conversation ->
                conversation.sendMessage(boundedUser).toString()
            }
        } catch (e: Throwable) {
            if (isTokenLimitError(e)) {
                Log.w(TAG, "Single-shot input exceeded token limit (${e.message}); retrying compact.")
                val compactConfig = ConversationConfig(
                    systemInstruction = Contents.of(sysText.take(COMPACT_SYSTEM_PROMPT_CHARS)),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
                )
                val compactUser = clampUserMessage(userMessage, COMPACT_USER_MESSAGE_CHARS)
                eng.createConversation(compactConfig).use { conversation ->
                    conversation.sendMessage(compactUser).toString()
                }
            } else {
                throw e
            }
        }
    }

    /**
     * Single-shot multimodal inference with attached local image files.
     * Falls back to text-only [sendMessage] if vision is unavailable or image list is empty.
     */
    suspend fun sendMessageWithImages(
        imagePaths: List<String>,
        userMessage: String,
        customSystemPrompt: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val validPaths = imagePaths.filter { File(it).exists() && File(it).length() > 0L }
            .take(MAX_IMAGES_PER_PROMPT)
        if (!supportsVision || validPaths.isEmpty()) {
            return@withContext sendMessage(userMessage, customSystemPrompt = customSystemPrompt)
        }

        val eng = checkNotNull(engine) { "Engine not initialised." }
        val sysText = (customSystemPrompt ?: DEFAULT_SYSTEM_PROMPT).take(MAX_SYSTEM_PROMPT_CHARS)
        val boundedUser = clampUserMessage(userMessage)

        val parts = buildList {
            validPaths.forEach { add(Content.ImageFile(it)) }
            add(Content.Text(boundedUser))
        }

        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(sysText),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2),
        )

        try {
            eng.createConversation(conversationConfig).use { conversation ->
                conversation.sendMessage(Contents.of(parts)).toString()
            }
        } catch (e: Throwable) {
            if (isTokenLimitError(e)) {
                Log.w(TAG, "Multimodal input exceeded token limit (${e.message}); retrying compact.")
                val compactConfig = ConversationConfig(
                    systemInstruction = Contents.of(sysText.take(COMPACT_SYSTEM_PROMPT_CHARS)),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2),
                )
                val compactParts = buildList {
                    validPaths.take(2).forEach { add(Content.ImageFile(it)) }
                    add(Content.Text(clampUserMessage(userMessage, COMPACT_USER_MESSAGE_CHARS)))
                }
                eng.createConversation(compactConfig).use { conversation ->
                    conversation.sendMessage(Contents.of(compactParts)).toString()
                }
            } else {
                Log.w(TAG, "Multimodal inference failed (${e.message}); falling back to text-only.")
                sendMessage(userMessage, customSystemPrompt = customSystemPrompt)
            }
        }
    }

    /** Release engine resources. Safe to call multiple times. */
    override fun close() {
        try {
            engine?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Exception while closing engine: ${e.message}")
        } finally {
            engine = null
            activeBackend = "Uninitialized"
            supportsVision = false
        }
    }

    val isInitialised: Boolean get() = engine != null

    private fun buildEngineConfig(gpu: Boolean, visionGpu: Boolean? = null): EngineConfig {
        val backend = if (gpu) Backend.GPU() else Backend.CPU()
        val visionBackend = when (visionGpu) {
            true -> Backend.GPU()
            false -> Backend.CPU()
            null -> null
        }
        return EngineConfig(
            modelPath = modelPath,
            backend = backend,
            visionBackend = visionBackend,
            maxNumTokens = DEFAULT_MAX_NUM_TOKENS,
            maxNumImages = if (visionBackend != null) MAX_IMAGES_PER_PROMPT else null,
            cacheDir = cacheDir,
        )
    }

    private fun buildSystemContent(
        contextSnippet: String?,
        recentHistory: List<Pair<String, String>>,
    ): String {
        val sb = StringBuilder(systemPrompt.take(1800))
        if (!contextSnippet.isNullOrBlank()) {
            sb.append("\n\n--- Health Vault Context (use only this for answering) ---\n")
            sb.append(contextSnippet.take(1400))
            sb.append("\n--- End of Health Vault Context ---")
        }
        if (recentHistory.isNotEmpty()) {
            sb.append("\n\n--- Recent Conversation ---\n")
            recentHistory.takeLast(4).forEach { (role, content) ->
                val clipped = if (content.length > 260) content.take(260) + "..." else content
                sb.append("$role: $clipped\n")
            }
            sb.append("--- End Recent Conversation ---")
        }
        return sb.toString().take(MAX_SYSTEM_PROMPT_CHARS)
    }
}
