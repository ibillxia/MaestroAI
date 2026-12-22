package com.maestro.ai.ui.discover

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.ChatRecommender
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatMessage(
    val role: String, // "user", "assistant", "songs"
    val text: String = "",
    val songs: List<Song> = emptyList()
)

class PromptedRecViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val messages: List<ChatMessage> = listOf(ChatMessage("assistant", S.chatWelcome)),
        val inputText: String = "",
        val isLoading: Boolean = false,
        val isListening: Boolean = false
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val chatRecommender = ChatRecommender()
    private val speechRecognizer: SpeechRecognizer =
        SpeechRecognizer.createSpeechRecognizer(application)

    fun onInputChange(value: String) {
        _uiState.update { it.copy(inputText = value) }
    }

    fun clearChat() {
        chatRecommender.clearHistory()
        _uiState.update {
            it.copy(messages = listOf(ChatMessage("assistant", S.chatWelcome)))
        }
    }

    fun sendMessage() {
        val text = _uiState.value.inputText
        if (text.isBlank() || _uiState.value.isLoading) return
        _uiState.update {
            it.copy(messages = it.messages + ChatMessage("user", text),
                inputText = "", isLoading = true)
        }
        viewModelScope.launch {
            val result = chatRecommender.chat(text)
            _uiState.update { state ->
                var msgs = state.messages + ChatMessage("assistant", result.reply)
                if (result.songs.isNotEmpty()) {
                    msgs = msgs + ChatMessage("songs", songs = result.songs)
                }
                state.copy(messages = msgs, isLoading = false)
            }
        }
    }

    fun startVoiceInput() {
        val context = getApplication<Application>()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        _uiState.update { it.copy(isListening = true) }

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                _uiState.update {
                    it.copy(
                        inputText = matches?.firstOrNull() ?: it.inputText,
                        isListening = false
                    )
                }
            }
            override fun onError(error: Int) {
                _uiState.update { it.copy(isListening = false) }
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer.startListening(intent)
        } catch (e: Exception) {
            _uiState.update { it.copy(isListening = false) }
            Log.e("PromptedRec", "Speech error: ${e.message}")
        }
    }

    fun play(song: Song, playlist: List<Song>) = MusicPlayerManager.play(song, playlist)

    override fun onCleared() {
        speechRecognizer.destroy()
    }
}
