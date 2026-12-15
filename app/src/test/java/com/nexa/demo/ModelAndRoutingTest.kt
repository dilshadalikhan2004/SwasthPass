package com.nexa.demo

import com.nexa.demo.bean.ModelData
import com.nexa.demo.bean.getNonExistModelFile
import com.nexa.demo.bean.getSupportPluginIds
import com.nexa.demo.bean.isNpuModel
import com.nexa.demo.engine.Gemma4Engine
import com.nexa.demo.pipeline.PipelineRouter
import com.nexa.demo.utils.ModelFileListingUtil
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ModelAndRoutingTest {

    @Test
    fun `npu directory model requires complete marker`() {
        val modelDir = Files.createTempDirectory("npu_model_dir").toFile()
        val model = ModelData(
            id = "Qwen3-4B-Instruct-NPU",
            displayName = "Qwen3-4B Instruct",
            modelName = "Qwen3-4B-Instruct-2507",
            type = "chat",
            versionCode = 1,
            pluginIds = 273,
            baseUrl = "https://huggingface.co/NexaAI/Qwen3-4B-Instruct-2507-npu-mobile"
        )

        assertTrue(model.isNpuModel())
        // Partial file without .complete marker must be treated as missing/incomplete
        File(modelDir, "weights.nexa").writeText("partial")
        assertNotNull(model.getNonExistModelFile(modelDir))

        // Writing .complete marker marks download complete
        File(modelDir, ".complete").writeText("done")
        assertNull(model.getNonExistModelFile(modelDir))

        modelDir.deleteRecursively()
    }

    @Test
    fun `single-file litertlm model requires file existence, non-zero size, and complete marker`() {
        val modelDir = Files.createTempDirectory("gemma4_dir").toFile()
        val model = ModelData(
            id = "gemma4-e2b",
            displayName = "Gemma 4 E2B (Google AI Edge)",
            modelName = "gemma-4-E2B-it-litert-lm.litertlm",
            type = "litert-lm",
            versionCode = 1,
            pluginIds = 16,
            sizeGb = 2.58,
            modelUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it-litert-lm.litertlm"
        )

        assertNotNull(model.getNonExistModelFile(modelDir))
        val target = File(modelDir, model.modelName)
        target.writeBytes(byteArrayOf()) // 0-byte empty file
        assertNotNull(model.getNonExistModelFile(modelDir))

        // Partial file without .complete marker must still be reported incomplete
        target.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertNotNull(model.getNonExistModelFile(modelDir))

        // Writing .complete marker finalizes download
        File(modelDir, ".complete").writeText("done")
        assertNull(model.getNonExistModelFile(modelDir))

        modelDir.deleteRecursively()
    }

    @Test
    fun `gemma4 validateModelFile rejects truncated, invalid-header, and incomplete files`() {
        val rootDir = Files.createTempDirectory("gemma_validate_test").toFile()
        val modelsRoot = File(rootDir, "models").apply { mkdirs() }
        val gemmaDir = File(modelsRoot, "gemma4-e2b").apply { mkdirs() }
        val file = File(gemmaDir, Gemma4Engine.MODEL_FILENAME)

        assertNotNull(Gemma4Engine.validateModelFile(file))

        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertNotNull(Gemma4Engine.validateModelFile(file))

        // Large file with wrong header must fail
        val badBytes = ByteArray(1024 * 1024 + 64) { 0x41 }
        file.writeBytes(badBytes)
        assertNotNull(Gemma4Engine.validateModelFile(file))

        // Valid LITERTLM header without .complete inside models/ must fail
        "LITERTLM".toByteArray().copyInto(badBytes, destinationOffset = 0)
        file.writeBytes(badBytes)
        assertNotNull(Gemma4Engine.validateModelFile(file))

        // Adding .complete satisfies validation
        File(gemmaDir, ".complete").writeText("done")
        assertNull(Gemma4Engine.validateModelFile(file))

        rootDir.deleteRecursively()
    }

    @Test
    fun `pluginIds bitmask decodes npu gpu cpu correctly`() {
        val all = ModelData(id = "a", displayName = "a", modelName = "a", pluginIds = 273)
        assertEquals(listOf("npu", "gpu", "cpu"), all.getSupportPluginIds())

        val gpuOnly = ModelData(id = "b", displayName = "b", modelName = "b", pluginIds = 16)
        assertEquals(listOf("gpu"), gpuOnly.getSupportPluginIds())

        val cpuGpu = ModelData(id = "c", displayName = "c", modelName = "c", pluginIds = 17)
        assertEquals(listOf("gpu", "cpu"), cpuGpu.getSupportPluginIds())
    }

    @Test
    fun `hf repo extraction handles version dots in repo names`() {
        val hfUrl = "https://huggingface.co/NexaAI/Llama3.2-3B-NPU-Turbo-NPU-mobile"
        assertEquals("NexaAI/Llama3.2-3B-NPU-Turbo-NPU-mobile", ModelFileListingUtil.extractHfRepoId(hfUrl))
        assertEquals("NexaAI/Llama3.2-3B-NPU-Turbo-NPU-mobile", ModelFileListingUtil.getHfRepoId(hfUrl))
    }

    @Test
    fun `nexa plugin binding maps cpu and gpu to cpu_gpu with proper device_id`() {
        val cpu = PipelineRouter.resolveNexaPluginBinding("cpu", 35)
        assertEquals("cpu_gpu", cpu.pluginId)
        assertNull(cpu.deviceId)
        assertEquals(0, cpu.nGpuLayers)

        val gpu = PipelineRouter.resolveNexaPluginBinding("gpu", 35)
        assertEquals("cpu_gpu", gpu.pluginId)
        assertEquals("gpu", gpu.deviceId)
        assertEquals(35, gpu.nGpuLayers)

        val npu = PipelineRouter.resolveNexaPluginBinding("npu", 0)
        assertEquals("npu", npu.pluginId)
        assertNull(npu.deviceId)
        assertEquals(0, npu.nGpuLayers)
    }

    @Test
    fun `model_list json decodes configured models with valid gemma4 filename`() {
        val assetFile = File("src/main/assets/model_list.json").takeIf { it.exists() }
            ?: File("app/src/main/assets/model_list.json")
        assertTrue("model_list.json should exist", assetFile.exists())

        val models = Json { ignoreUnknownKeys = true }
            .decodeFromString<List<ModelData>>(assetFile.readText())
        assertEquals(6, models.size)
        assertTrue(models.map { it.id }.containsAll(
            listOf("gemma4-e2b", "Qwen3-4B-Instruct-NPU", "paddleocr-npu", "OmniNeural-4B", "parakeet-tdt-npu", "embeddinggemma-npu")
        ))

        val gemma4 = models.first { it.id == "gemma4-e2b" }
        assertEquals("gemma-4-E2B-it.litertlm", gemma4.modelName)
        assertTrue(gemma4.modelUrl!!.endsWith("/gemma-4-E2B-it.litertlm"))
    }

    @Test
    fun `snapdragon detection recognizes OnePlus 13s and iQOO 16 even without sysfs`() {
        // OnePlus 13s (Snapdragon 8 Elite SM8750, board sun) with SELinux-blocked /sys/devices/soc0
        assertTrue(
            PipelineRouter.isSnapdragonHardware(
                hardware = "qcom",
                board = "sun",
                socMachine = "",
                socManufacturer = "QTI",
                socModel = "SM8750"
            )
        )
        // iQOO 16 / next-gen Snapdragon flagship where hardware/board string alone might be generic
        assertTrue(
            PipelineRouter.isSnapdragonHardware(
                hardware = "android",
                board = "canoe",
                socMachine = "",
                socManufacturer = "QTI",
                socModel = "SM8850"
            )
        )
        // Non-Snapdragon devices (MediaTek / Google Tensor) fall back to GPU/CPU
        assertFalse(
            PipelineRouter.isSnapdragonHardware(
                hardware = "mt6989",
                board = "k6989v1_64",
                socMachine = "",
                socManufacturer = "Mediatek",
                socModel = "MT6989"
            )
        )
        assertFalse(
            PipelineRouter.isSnapdragonHardware(
                hardware = "tokay",
                board = "tokay",
                socMachine = "",
                socManufacturer = "Google",
                socModel = "Tensor G4"
            )
        )
    }

    @Test
    fun `gemma4 token limit error detection and prompt clamping keep question intact`() {
        val statusCode3 = IllegalStateException("Status code 3: input token ids are too long exceeding the maximum no. of tokens allowed")
        assertTrue(Gemma4Engine.isTokenLimitError(statusCode3))
        assertFalse(Gemma4Engine.isTokenLimitError(IllegalStateException("Network unavailable")))

        val hugeContext = "Patient record line. ".repeat(400)
        val query = "\n\nPatient's question: What medications am I taking?"
        val clamped = Gemma4Engine.clampUserMessage(hugeContext + query, maxChars = 1500)
        assertTrue(clamped.length <= 1500)
        assertTrue(clamped.contains("Patient's question: What medications am I taking?"))
    }

    @Test
    fun `npu vlm dynamic repo ignores optional gguf mmproj field and relies on complete marker`() {
        val modelDir = Files.createTempDirectory("omnineural_dir").toFile()
        val omni = ModelData(
            id = "OmniNeural-4B",
            displayName = "OmniNeural-4B Vision",
            modelName = "omni-neural",
            mmprojOrTokenName = "mmproj-omni-neural.gguf",
            mmprojOrTokenUrl = "mmproj-omni-neural.gguf",
            type = "multimodal",
            versionCode = 1,
            pluginIds = 273,
            baseUrl = "https://huggingface.co/NexaAI/OmniNeural-4B-mobile"
        )

        assertTrue(omni.isNpuModel())
        File(modelDir, "files-1-1.nexa").writeText("weights")
        assertNotNull("Must report missing before .complete marker", omni.getNonExistModelFile(modelDir))

        File(modelDir, ".complete").writeText("done")
        assertNull("Must be treated as downloaded with .complete even without mmproj gguf", omni.getNonExistModelFile(modelDir))

        modelDir.deleteRecursively()
    }
}
