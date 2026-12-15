package com.nexa.demo.pipeline

/**
 * Central Smart Pipeline Router for Health Passport.
 * Determines the inference route based on attached media, prompt intent, and loaded models.
 */
object PipelineRouter {

    data class NexaPluginBinding(
        val pluginId: String,
        val deviceId: String?,
        val nGpuLayers: Int
    )

    /**
     * Maps UI hardware selection ("cpu", "gpu", "npu", or "cpu_gpu") to the
     * exact plugin_id + device_id + nGpuLayers expected by ai.nexa:core:0.0.24.
     */
    fun resolveNexaPluginBinding(selection: String, requestedGpuLayers: Int = 0): NexaPluginBinding {
        return when (selection.lowercase()) {
            "npu" -> NexaPluginBinding(pluginId = "npu", deviceId = null, nGpuLayers = 0)
            "gpu" -> NexaPluginBinding(
                pluginId = "cpu_gpu",
                deviceId = "gpu",
                nGpuLayers = requestedGpuLayers.coerceIn(1, 99)
            )
            "cpu_gpu" -> NexaPluginBinding(
                pluginId = "cpu_gpu",
                deviceId = if (requestedGpuLayers > 0) "gpu" else null,
                nGpuLayers = if (requestedGpuLayers > 0) requestedGpuLayers.coerceIn(1, 99) else 0
            )
            else -> NexaPluginBinding(pluginId = "cpu_gpu", deviceId = null, nGpuLayers = 0)
        }
    }

    data class LoadedCapabilities(
        val hasGemma: Boolean = false,
        val hasNexaLlm: Boolean = false,
        val hasOcr: Boolean = false,
        val hasVlm: Boolean = false,
        val hasAsr: Boolean = false,
        val hasEmbedder: Boolean = false,
        val hasReranker: Boolean = false
    ) {
        val hasAnyLlm: Boolean get() = hasGemma || hasNexaLlm
        val hasAnyModel: Boolean
            get() = hasGemma || hasNexaLlm || hasOcr || hasVlm || hasAsr || hasEmbedder || hasReranker
    }

    enum class Route {
        AUDIO_ASR_TO_LLM,
        IMAGE_OCR_TO_LLM,
        IMAGE_VLM_VISION,
        IMAGE_NEED_MODEL_AUTO_VLM,
        IMAGE_MOCK_SCAN_DEMO,
        TEXT_LLM_RAG,
        TEXT_EMBEDDER_UTILITY,
        TEXT_RERANKER_UTILITY,
        TEXT_VLM_REDIRECT_TO_LLM,
        TEXT_OCR_REDIRECT_TO_LLM,
        TEXT_PRELOADED_VAULT_FALLBACK
    }

    private val visualIntentKeywords = listOf(
        "x-ray", "xray", "rash", "photo", "picture", "look at",
        "describe this image", "what is this", "skin", "pill", "wound", "vision"
    )

    fun resolveRoute(
        hasAudio: Boolean,
        hasImages: Boolean,
        userText: String,
        caps: LoadedCapabilities
    ): Route {
        if (!caps.hasAnyModel) {
            return if (hasImages) Route.IMAGE_MOCK_SCAN_DEMO else Route.TEXT_PRELOADED_VAULT_FALLBACK
        }

        if (hasAudio && caps.hasAsr) {
            return Route.AUDIO_ASR_TO_LLM
        }

        if (hasImages) {
            val lower = userText.lowercase()
            val prefersVlm = caps.hasVlm && visualIntentKeywords.any { lower.contains(it) }
            if (prefersVlm) {
                return Route.IMAGE_VLM_VISION
            }
            if (caps.hasOcr) {
                return Route.IMAGE_OCR_TO_LLM
            }
            if (caps.hasVlm) {
                return Route.IMAGE_VLM_VISION
            }
            return Route.IMAGE_NEED_MODEL_AUTO_VLM
        }

        if (caps.hasAnyLlm) {
            return Route.TEXT_LLM_RAG
        }
        if (caps.hasEmbedder) {
            return Route.TEXT_EMBEDDER_UTILITY
        }
        if (caps.hasReranker) {
            return Route.TEXT_RERANKER_UTILITY
        }
        if (caps.hasVlm) {
            return Route.TEXT_VLM_REDIRECT_TO_LLM
        }
        if (caps.hasOcr) {
            return Route.TEXT_OCR_REDIRECT_TO_LLM
        }

        return Route.TEXT_PRELOADED_VAULT_FALLBACK
    }

    private val snapdragonBoards = listOf(
        "taro", "kalama", "pineapple", "sun", "canoe", "pakala", "volcano", "cliffs"
    )

    /**
     * Detects Qualcomm Snapdragon hardware using Android 12+ SoC metadata (Build.SOC_MANUFACTURER /
     * Build.SOC_MODEL — reliable on OnePlus 13s SM8750 and flagship iQOO devices even when sysfs is blocked)
     * plus legacy /sys/devices/soc0 and Build.HARDWARE / Build.BOARD signals.
     */
    fun isSnapdragonHardware(
        hardware: String,
        board: String,
        socMachine: String,
        socManufacturer: String = "",
        socModel: String = ""
    ): Boolean {
        val hw = hardware.lowercase()
        val brd = board.lowercase()
        val soc = socMachine.lowercase()
        val mfg = socManufacturer.lowercase()
        val model = socModel.lowercase()

        if (mfg.contains("qti") || mfg.contains("qualcomm")) {
            return true
        }
        if (model.startsWith("sm8") || model.startsWith("sm7") || model.startsWith("sm6") ||
            model.startsWith("sm4") || model.contains("qcom") || model.contains("qualcomm") ||
            model.contains("snapdragon")
        ) {
            return true
        }
        if (hw.contains("qcom") || hw.contains("qualcomm") || hw.contains("snapdragon")) {
            return true
        }
        if (snapdragonBoards.any { brd.contains(it) }) {
            return true
        }
        return soc.contains("snapdragon") || soc.contains("qrd") || soc.contains("qualcomm") ||
            soc.startsWith("sm8") || soc.startsWith("sm7")
    }
}
