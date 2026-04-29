package com.maestro.ai.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Microphone audio analyzer.
 * Captures audio via AudioRecord, computes RMS, ZCR, and spectral features
 * to describe the ambient sound environment.
 */
class AudioAnalyzer(private val context: Context) {

    companion object {
        private const val TAG = "AudioAnalyzer"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        private const val ANALYSIS_DURATION_MS = 2000L // Capture 2 seconds of audio
    }

    data class AudioContext(
        val rmsDb: Double,        // Volume level in dB
        val zeroCrossingRate: Double,
        val description: String   // Human-readable description
    )

    /**
     * Capture and analyze a short audio snippet.
     * Returns AudioContext describing the ambient sound.
     */
    suspend fun analyze(): AudioContext = withContext(Dispatchers.IO) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext AudioContext(0.0, 0.0, "无麦克风权限")
        }

        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
            .coerceAtLeast(SAMPLE_RATE * 2) // At least 1 second buffer

        var recorder: AudioRecord? = null
        try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufferSize
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                return@withContext AudioContext(0.0, 0.0, "录音器初始化失败")
            }

            recorder.startRecording()
            val samples = ShortArray(SAMPLE_RATE * ANALYSIS_DURATION_MS.toInt() / 1000)
            var offset = 0
            val startTime = System.currentTimeMillis()

            while (offset < samples.size && System.currentTimeMillis() - startTime < ANALYSIS_DURATION_MS + 500) {
                val read = recorder.read(samples, offset, minOf(bufferSize / 2, samples.size - offset))
                if (read > 0) offset += read
                else break
            }

            recorder.stop()

            if (offset < SAMPLE_RATE / 2) {
                return@withContext AudioContext(0.0, 0.0, "采集音频过短")
            }

            val actualSamples = samples.copyOf(offset)
            analyzeSignal(actualSamples)
        } catch (e: Exception) {
            Log.e(TAG, "Audio analysis failed: ${e.message}")
            AudioContext(0.0, 0.0, "音频分析失败: ${e.message?.take(30)}")
        } finally {
            try { recorder?.release() } catch (_: Exception) {}
        }
    }

    private fun analyzeSignal(samples: ShortArray): AudioContext {
        // RMS (Root Mean Square) -> dB
        var sumSquares = 0.0
        for (s in samples) {
            val normalized = s.toDouble() / Short.MAX_VALUE
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / samples.size)
        val rmsDb = if (rms > 0) 20 * log10(rms) else -100.0

        // Zero Crossing Rate
        var crossings = 0
        for (i in 1 until samples.size) {
            if ((samples[i] >= 0 && samples[i - 1] < 0) || (samples[i] < 0 && samples[i - 1] >= 0)) {
                crossings++
            }
        }
        val zcr = crossings.toDouble() / samples.size

        // Build description
        val description = buildDescription(rmsDb, zcr)
        return AudioContext(rmsDb, zcr, description)
    }

    private fun buildDescription(rmsDb: Double, zcr: Double): String {
        val volume = when {
            rmsDb < -50 -> "非常安静"
            rmsDb < -35 -> "安静"
            rmsDb < -20 -> "中等音量"
            rmsDb < -10 -> "较为嘈杂"
            else -> "非常嘈杂"
        }

        val soundType = when {
            zcr > 0.15 -> "有高频声音(可能有音乐或人声)"
            zcr > 0.08 -> "有中频声音(可能有对话)"
            zcr > 0.03 -> "有低频背景声"
            else -> "几乎无声"
        }

        return "环境$volume，$soundType"
    }
}
