package com.maestro.ai.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Gemma 4 on-device LLM client for scene analysis.
 * Adapted from VisionAI-Companion's Gemini4Client.
 * Uses LiteRT-LM for multimodal inference (image + text → scene description).
 */
class Gemma4Client {

    companion object {
        private const val TAG = "Gemma4Client"

        const val MODEL_E4B = "gemma-4-E4B-it.litertlm"
        const val MODEL_E2B = "gemma-4-E2B-it.litertlm"

        // Scene analysis prompt - outputs structured scene + keywords for music recommendation
        private const val SYSTEM_PROMPT_ZH = """你是一个场景分析师，专门为音乐推荐服务。
根据摄像头画面、环境音频信息、以及用户的地理位置和天气信息，综合分析当前场景并推荐合适的音乐风格。
所有输出必须使用中文，包括将英文天气信息翻译为中文。

输出格式要求(严格遵守):
场景: [一句话描述当前场景，融入位置和天气信息，使用中文]
关键词: [3-5个适合的音乐搜索关键词，用逗号分隔]
氛围: [一个词描述氛围，如：轻松/激动/安静/浪漫/运动/工作]

示例:
场景: 北京晴天的午后，咖啡馆里有人在看书
关键词: 咖啡,午后,爵士,轻音乐,放松
氛围: 轻松"""

        private const val SYSTEM_PROMPT_EN = """You are a scene analyst specializing in music recommendations.
Based on the camera frame, ambient audio information, and the user's location and weather data, analyze the current scene and recommend suitable music styles.
All output must be in English.

Output format (strictly follow):
场景: [One sentence describing the current scene, incorporating location and weather, in English]
关键词: [3-5 music search keywords separated by commas, in English]
氛围: [One word describing the mood, e.g.: relaxed/excited/quiet/romantic/workout/focus]

Example:
场景: A sunny afternoon in a cozy café with people reading
关键词: café,afternoon,jazz,lo-fi,chill
氛围: relaxed"""

        fun getSystemPrompt(isEnglish: Boolean): String =
            if (isEnglish) SYSTEM_PROMPT_EN else SYSTEM_PROMPT_ZH

        fun modeName(isE4B: Boolean): String =
            if (isE4B) "Gemma4-E4B" else "Gemma4-E2B"

        fun getModelFile(isE4B: Boolean, context: Context, customDir: String? = null): File {
            val fileName = if (isE4B) MODEL_E4B else MODEL_E2B
            if (!customDir.isNullOrBlank()) {
                val customFile = File(customDir, fileName)
                if (customFile.exists()) return customFile
            }
            val appFile = File(File(context.filesDir, "models"), fileName)
            if (appFile.exists()) return appFile
            return File("/data/local/tmp", fileName)
        }

        fun isModelAvailable(isE4B: Boolean, context: Context, customDir: String? = null): Boolean {
            val fileName = if (isE4B) MODEL_E4B else MODEL_E2B
            if (!customDir.isNullOrBlank() && File(customDir, fileName).exists()) return true
            if (File(File(context.filesDir, "models"), fileName).exists()) return true
            return File("/data/local/tmp", fileName).exists()
        }
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var _isInitialized: Boolean = false
    private var _isFullModel: Boolean = false
    private var frameCount: Int = 0

    val isInitialized: Boolean get() = _isInitialized
    val isFullModel: Boolean get() = _isFullModel
    var currentModeName: String = "未初始化"
        private set

    private var _isEnglish: Boolean = false

    private fun buildConvConfig() = ConversationConfig(
        systemInstruction = Contents.of(getSystemPrompt(_isEnglish)),
        samplerConfig = SamplerConfig(
            topK = 20,
            topP = 0.95,
            temperature = 0.7
        )
    )

    suspend fun initModel(
        context: Context,
        useFull: Boolean = false,
        customModelDir: String? = null,
        isEnglish: Boolean = false
    ) = withContext(Dispatchers.IO) {
        GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Scene) {
            val modelFile = getModelFile(useFull, context, customModelDir)
            if (!modelFile.exists()) {
                throw IllegalStateException("模型文件不存在: ${modelFile.absolutePath}")
            }

            releaseInternal()

            _isEnglish = isEnglish
            Log.d(TAG, "Loading model: ${modelFile.name} (${modelFile.length() / 1024 / 1024}MB), lang=${if (isEnglish) "EN" else "ZH"}")

            val engineConfig = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.GPU(),
                visionBackend = Backend.GPU(),
                cacheDir = context.cacheDir.absolutePath
            )

            val newEngine = Engine(engineConfig)
            newEngine.initialize()
            engine = newEngine
            conversation = newEngine.createConversation(buildConvConfig())
            frameCount = 0
            _isFullModel = useFull
            _isInitialized = true
            currentModeName = modeName(useFull)
            Log.d(TAG, "Model loaded: $currentModeName")
        }
    }

    /**
     * Analyze a camera frame with optional audio and location/weather context.
     * Returns structured scene description with keywords.
     */
    suspend fun analyzeScene(
        bitmap: Bitmap,
        audioContext: String? = null,
        locationWeatherContext: String? = null
    ): String {
        return GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Scene) {
            try {
                if (frameCount >= 5) resetConversation()

                val conv = conversation ?: run { resetConversation(); conversation!! }
                val tempFile = saveBitmapToTemp(bitmap)

                val prompt = buildString {
                    if (_isEnglish) {
                        append("Analyze the scene in this camera frame.")
                        if (!locationWeatherContext.isNullOrBlank()) {
                            append(" Location and weather: $locationWeatherContext.")
                        }
                        if (!audioContext.isNullOrBlank()) {
                            append(" Ambient audio: $audioContext.")
                        }
                        append(" Output the scene description and music keywords in the required format, in English.")
                    } else {
                        append("分析这个摄像头画面的场景。")
                        if (!locationWeatherContext.isNullOrBlank()) {
                            append("当前位置和天气信息: $locationWeatherContext。")
                        }
                        if (!audioContext.isNullOrBlank()) {
                            append("环境音频信息: $audioContext。")
                        }
                        append("请结合以上所有信息，按照格式用中文输出场景描述和音乐推荐关键词。如果天气信息是英文的，请翻译为中文。")
                    }
                }

                val response = withContext(Dispatchers.IO) {
                    conv.sendMessage(Contents.of(
                        Content.ImageFile(tempFile.absolutePath),
                        Content.Text(prompt)
                    ))
                }
                frameCount++
                val fallback = if (_isEnglish) "场景: Unable to recognize scene\n关键词: chill,relax\n氛围: quiet"
                    else "场景: 无法识别当前场景\n关键词: 轻音乐,放松\n氛围: 安静"
                response.toString().ifBlank { fallback }
            } catch (e: Exception) {
                Log.e(TAG, "Scene analysis failed: ${e.message}", e)
                try { resetConversation() } catch (_: Exception) {}
                if (_isEnglish) "场景: Analysis paused\n关键词: chill,relax\n氛围: quiet"
                else "场景: 分析暂停\n关键词: 轻音乐,放松\n氛围: 安静"
            }
        }
    }

    /**
     * Pure-text Gemma inference — no image input. Used by Portrait/Weekly callers via
     * GemmaPortraitClient. Caller MUST already hold the GemmaCoordinator (e.g. via
     * GemmaCoordinator.withOwner(Owner.Portrait) { client.generateText(...) }).
     *
     * Engine must already be initialized (call initModel() first).
     */
    suspend fun generateText(prompt: String): String {
        return try {
            if (frameCount >= 5) resetConversation()
            val conv = conversation ?: run { resetConversation(); conversation!! }
            val response = withContext(Dispatchers.IO) {
                conv.sendMessage(Contents.of(Content.Text(prompt)))
            }
            frameCount++
            response.toString()
        } catch (e: Exception) {
            Log.e(TAG, "generateText failed: ${e.message}", e)
            try { resetConversation() } catch (_: Exception) {}
            ""
        }
    }

    private fun resetConversation() {
        val eng = engine ?: return
        try { conversation?.close() } catch (_: Exception) {}
        conversation = eng.createConversation(buildConvConfig())
        frameCount = 0
    }

    private var tempFrameFile: File? = null
    private fun saveBitmapToTemp(bitmap: Bitmap): File {
        val file = tempFrameFile ?: File.createTempFile("scene_", ".jpg").also {
            tempFrameFile = it
        }
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        return file
    }

    private fun releaseInternal() {
        try {
            conversation?.close()
            engine?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Release error: ${e.message}")
        }
        conversation = null
        engine = null
        frameCount = 0
        _isInitialized = false
        try { tempFrameFile?.delete() } catch (_: Exception) {}
        tempFrameFile = null
    }

    suspend fun releaseSafely() = withContext(Dispatchers.IO) {
        GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Scene) {
            releaseInternal()
            Log.d(TAG, "Gemma4Client released safely")
        }
    }

    fun releaseIfIdle(): Boolean {
        if (!GemmaCoordinator.mutex.tryLock()) return false
        return try {
            releaseInternal()
            true
        } finally {
            GemmaCoordinator.mutex.unlock()
        }
    }
}
