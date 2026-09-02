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
import com.maestro.ai.data.PrefsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Which inference backend the user wants. Persisted under PrefsManager.gemmaBackend.
 *
 * - [AUTO] — try GPU, silently fall back to CPU when the device can't do it
 *   (no OpenCL driver is the common case).
 * - [GPU] — GPU only, for devices known to work; a failure is reported, not hidden.
 * - [CPU] — CPU only, skipping a GPU attempt that is known to be pointless.
 */
enum class BackendPreference(val storageKey: String) {
    AUTO("auto"),
    GPU("gpu"),
    CPU("cpu");

    companion object {
        fun from(storageKey: String?): BackendPreference =
            entries.firstOrNull { it.storageKey == storageKey } ?: AUTO
    }
}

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

        // Scene analysis prompt - outputs structured scene + keywords for music recommendation.
        // 场景 line asks for a rich 2-3 sentence description (bounded to keep decode fast).
        private const val SYSTEM_PROMPT_ZH = """你是一个场景分析师，专门为音乐推荐服务。
根据摄像头画面、环境音频信息、以及用户的地理位置和天气信息，综合分析当前场景并推荐合适的音乐风格。
所有输出必须使用中文，包括将英文天气信息翻译为中文。

输出格式要求(严格遵守):
场景: [用2-3句中文具体描述当前场景：地点环境、可见的物体或陈设、人物及其正在做的事、光线和时间氛围，并自然融入位置和天气。不要只写标签]
关键词: [3-5个适合的音乐搜索关键词，用逗号分隔]
氛围: [一个词描述氛围，如：轻松/激动/安静/浪漫/运动/工作]

示例:
场景: 北京晴朗的午后，一家临街咖啡馆里阳光洒在木质桌面上，几个人各自看着书或笔记本电脑，气氛悠闲安静。
关键词: 咖啡,午后,爵士,轻音乐,放松
氛围: 轻松"""

        private const val SYSTEM_PROMPT_EN = """You are a scene analyst specializing in music recommendations.
Based on the camera frame, ambient audio information, and the user's location and weather data, analyze the current scene and recommend suitable music styles.
All output must be in English.

Output format (strictly follow):
场景: [Describe the current scene concretely in 2-3 sentences: the place and setting, visible objects or furnishings, people and what they are doing, lighting and time of day — weave in the location and weather naturally. Do not just write short labels]
关键词: [3-5 music search keywords separated by commas, in English]
氛围: [One word describing the mood, e.g.: relaxed/excited/quiet/romantic/workout/focus]

Example:
场景: A sunny afternoon on a quiet side street café in Beijing, sunlight falling across wooden tables while a few people read or work on laptops in a calm, unhurried atmosphere.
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

        /**
         * Set once the GPU backend proves unusable in this process, so we stop paying
         * the multi-second cost of a doomed GPU attempt on every later init.
         * Mirrored into PrefsManager so the next launch skips GPU too.
         */
        @Volatile
        private var gpuUnavailable = false

        /** True when the last auto-detection concluded this device can't run GPU. */
        fun isGpuMarkedBroken(): Boolean =
            gpuUnavailable || runCatching { PrefsManager.gemmaGpuBroken }.getOrDefault(false)

        /** Clears a previously detected GPU failure so [AUTO] will try GPU again. */
        fun resetGpuDetection() {
            gpuUnavailable = false
            PrefsManager.gemmaGpuBroken = false
            Log.d(TAG, "GPU backend detection reset")
        }

        /** Backends to attempt, in order, for a fresh engine. */
        private fun backendCandidates(): List<Backend> = when (BackendPreference.from(PrefsManager.gemmaBackend)) {
            // An explicit choice wins over the remembered failure.
            BackendPreference.CPU -> listOf(Backend.CPU())
            BackendPreference.GPU -> listOf(Backend.GPU())
            BackendPreference.AUTO ->
                if (isGpuMarkedBroken()) listOf(Backend.CPU()) else listOf(Backend.GPU(), Backend.CPU())
        }

        private fun markGpuBroken() {
            gpuUnavailable = true
            runCatching { PrefsManager.gemmaGpuBroken = true }
        }

        fun isModelAvailable(isE4B: Boolean, context: Context, customDir: String? = null): Boolean {
            val fileName = if (isE4B) MODEL_E4B else MODEL_E2B
            if (!customDir.isNullOrBlank() && File(customDir, fileName).exists()) return true
            if (File(File(context.filesDir, "models"), fileName).exists()) return true
            return File("/data/local/tmp", fileName).exists()
        }
    }

    /** Backends tried in order — plenty of devices ship no OpenCL driver at all. */
    private enum class ActiveBackend { GPU, CPU }

    /** Everything needed to (re)build the engine without going back to the caller. */
    private data class InitParams(
        val context: Context,
        val useFull: Boolean,
        val customModelDir: String?,
        val isEnglish: Boolean
    )

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var _isInitialized: Boolean = false
    private var _isFullModel: Boolean = false
    private var frameCount: Int = 0

    @Volatile
    private var activeBackend = ActiveBackend.GPU
    private var lastInit: InitParams? = null

    val isInitialized: Boolean get() = _isInitialized
    val isFullModel: Boolean get() = _isFullModel
    var currentModeName: String = "未初始化"
        private set

    /** "GPU" / "CPU" — surfaced in [currentModeName] so logs make backend issues obvious. */
    val backendName: String get() = activeBackend.name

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
            val params = InitParams(
                context = context.applicationContext,
                useFull = useFull,
                customModelDir = customModelDir,
                isEnglish = isEnglish
            )
            lastInit = params

            val modelFile = getModelFile(useFull, context, customModelDir)
            if (!modelFile.exists()) {
                throw IllegalStateException("模型文件不存在: ${modelFile.absolutePath}")
            }

            releaseInternal()
            _isEnglish = isEnglish
            Log.d(TAG, "Loading model: ${modelFile.name} (${modelFile.length() / 1024 / 1024}MB), lang=${if (isEnglish) "EN" else "ZH"}")

            loadWithFallback(params, backendCandidates())
        }
    }

    /**
     * Tries each backend in order until one initializes.
     *
     * NOTE: does **not** acquire [GemmaCoordinator] — callers already hold it during
     * inference, and the mutex is not reentrant.
     */
    private fun loadWithFallback(params: InitParams, candidates: List<Backend>) {
        var lastError: Exception? = null
        for (backend in candidates) {
            try {
                loadEngine(params, backend)
                return
            } catch (e: Exception) {
                lastError = e
                if (backend !is Backend.CPU) markGpuBroken()
                Log.w(TAG, "${backend.name} backend unavailable: ${e.message}")
            }
        }
        val hint = if (candidates.size == 1 && candidates.first() is Backend.GPU)
            " — 该设备可能缺少 OpenCL 驱动，可在设置里改用「自动」或「仅 CPU」" else ""
        throw IllegalStateException(
            "模型加载失败，已尝试 ${candidates.joinToString { it.name }}$hint: ${lastError?.message}",
            lastError
        )
    }

    /** Builds and initializes a fresh engine on [backend], replacing any current one. */
    private fun loadEngine(params: InitParams, backend: Backend) {
        releaseInternal()
        val modelFile = getModelFile(params.useFull, params.context, params.customModelDir)
        val engineConfig = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = backend,
            visionBackend = backend,
            cacheDir = params.context.cacheDir.absolutePath
        )
        val newEngine = Engine(engineConfig)
        newEngine.initialize()
        engine = newEngine
        conversation = newEngine.createConversation(buildConvConfig())
        frameCount = 0
        _isFullModel = params.useFull
        _isInitialized = true
        activeBackend = if (backend is Backend.CPU) ActiveBackend.CPU else ActiveBackend.GPU
        currentModeName = "${modeName(params.useFull)} (${activeBackend.name})"
        Log.d(TAG, "Model loaded: $currentModeName")
    }

    /**
     * Rebuilds the engine on CPU after the GPU backend blew up mid-inference.
     *
     * LiteRT's GPU delegate often initializes fine and only fails on the first real
     * `sendMessage` with "Can not find OpenCL library on this device", so the backend
     * can't be validated up front — it has to be recovered at call time.
     *
     * @return true when the engine is now on CPU and the caller should retry once.
     */
    private suspend fun fallbackToCpu(): Boolean = withContext(Dispatchers.IO) {
        val params = lastInit ?: return@withContext false
        if (activeBackend == ActiveBackend.CPU) return@withContext false
        // Loading the model is a multi-second native call — callers (DjBrain) run on
        // the Main dispatcher, so this must never happen on the calling thread.
        Log.w(TAG, "GPU backend failed at runtime; rebuilding on CPU")
        markGpuBroken()
        try {
            loadEngine(params, Backend.CPU())
            true
        } catch (e: Exception) {
            Log.e(TAG, "CPU fallback failed: ${e.message}")
            false
        }
    }

    /**
     * Analyze a camera frame with optional audio and location/weather context.
     * Returns structured scene description with keywords (waits for full generation).
     */
    suspend fun analyzeScene(
        bitmap: Bitmap,
        audioContext: String? = null,
        locationWeatherContext: String? = null
    ): String {
        val text = StringBuilder()
        analyzeSceneStream(bitmap, audioContext, locationWeatherContext).collect { text.append(it) }
        return text.toString()
    }

    /**
     * Streaming variant of [analyzeScene] — emits cumulative output as tokens are
     * decoded, so callers can render partial results while generation is in flight.
     * Holds GemmaCoordinator.Owner.Scene for the whole generation.
     */
    fun analyzeSceneStream(
        bitmap: Bitmap,
        audioContext: String? = null,
        locationWeatherContext: String? = null
    ): Flow<String> = flow {
        GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Scene) {
            try {
                emitSceneGeneration(bitmap, audioContext, locationWeatherContext) { emit(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scene analysis failed: ${e.message}", e)
                try { resetConversation() } catch (_: Exception) {}
                if (fallbackToCpu()) {
                    try {
                        emitSceneGeneration(bitmap, audioContext, locationWeatherContext) { emit(it) }
                    } catch (e2: CancellationException) {
                        throw e2
                    } catch (e2: Exception) {
                        Log.e(TAG, "Scene retry on CPU failed: ${e2.message}", e2)
                        emit(fallbackText(recognizeFailed = false))
                    }
                } else {
                    emit(fallbackText(recognizeFailed = false))
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** One attempt at streaming a scene description; throws on backend/pipeline errors. */
    private suspend fun emitSceneGeneration(
        bitmap: Bitmap,
        audioContext: String?,
        locationWeatherContext: String?,
        emit: suspend (String) -> Unit
    ) {
        // Images dominate KV-cache size; resetting every 2 frames keeps prefill fast
        if (frameCount >= 2) resetConversation()

        val conv = conversation ?: run {
            resetConversation()
            conversation ?: throw IllegalStateException("Gemma engine not initialized")
        }
        val tempFile = saveBitmapToTemp(bitmap)
        val prompt = buildScenePrompt(audioContext, locationWeatherContext)

        val accumulated = StringBuilder()
        var lastRaw = ""
        conv.sendMessageAsync(Contents.of(
            Content.ImageFile(tempFile.absolutePath),
            Content.Text(prompt)
        )).collect { msg ->
            // Defensive: handle both delta and cumulative callback semantics
            val raw = msg.toString()
            val chunk = if (raw.length > lastRaw.length && raw.startsWith(lastRaw)) {
                raw.substring(lastRaw.length)
            } else raw
            lastRaw = raw
            accumulated.append(chunk)
            emit(accumulated.toString())
        }
        frameCount++
        if (accumulated.isBlank()) emit(fallbackText(recognizeFailed = true))
    }

    private fun buildScenePrompt(audioContext: String?, locationWeatherContext: String?): String = buildString {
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
            append("请结合以上所有信息，按照格式用中文输出具体详细的场景描述和音乐推荐关键词。如果天气信息是英文的，请翻译为中文。")
        }
    }

    private fun fallbackText(recognizeFailed: Boolean): String =
        if (_isEnglish) "场景: Unable to recognize scene\n关键词: chill,relax\n氛围: quiet"
        else if (recognizeFailed) "场景: 无法识别当前场景\n关键词: 轻音乐,放松\n氛围: 安静"
        else "场景: 分析暂停\n关键词: 轻音乐,放松\n氛围: 安静"

    /** Interrupt an in-flight streaming generation (safe to call anytime). */
    fun cancelActiveProcess() {
        try { conversation?.cancelProcess() } catch (_: Exception) {}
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
            generateTextOnce(prompt)
        } catch (e: Exception) {
            Log.e(TAG, "generateText failed: ${e.message}")
            // Backend-level failures are permanent on this device — rebuild on CPU
            // and give the request exactly one more chance.
            if (fallbackToCpu()) {
                try {
                    return generateTextOnce(prompt)
                } catch (e2: Exception) {
                    Log.e(TAG, "generateText retry on CPU failed: ${e2.message}")
                }
            }
            try { resetConversation() } catch (_: Exception) {}
            ""
        }
    }

    private suspend fun generateTextOnce(prompt: String): String {
        if (frameCount >= 5) resetConversation()
        val conv = conversation ?: run {
            resetConversation()
            conversation ?: throw IllegalStateException("Gemma engine not initialized")
        }
        val response = withContext(Dispatchers.IO) {
            conv.sendMessage(Contents.of(Content.Text(prompt)))
        }
        frameCount++
        return response.toString()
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
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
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
