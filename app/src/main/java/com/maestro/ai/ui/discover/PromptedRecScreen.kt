package com.maestro.ai.ui.discover

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.maestro.ai.ai.ChatRecommender
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.launch

private data class ChatMessage(
    val role: String, // "user", "assistant", "songs"
    val text: String = "",
    val songs: List<Song> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptedRecScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val chatRecommender = remember { ChatRecommender() }
    var messages by remember { mutableStateOf(listOf(ChatMessage("assistant", S.chatWelcome))) }
    var inputText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }

    // Speech recognizer
    val speechRecognizer = remember { SpeechRecognizer.createSpeechRecognizer(context) }
    DisposableEffect(Unit) { onDispose { speechRecognizer.destroy() } }

    fun sendMessage(text: String) {
        if (text.isBlank() || isLoading) return
        val userMsg = ChatMessage("user", text)
        messages = messages + userMsg
        inputText = ""
        isLoading = true

        scope.launch {
            val result = chatRecommender.chat(text)
            messages = messages + ChatMessage("assistant", result.reply)
            if (result.songs.isNotEmpty()) {
                messages = messages + ChatMessage("songs", songs = result.songs)
            }
            isLoading = false
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun startVoiceInput() {
        // Used to return silently when recognition was unavailable, which looked
        // exactly like a dead button — the same failure mode that hid the TTS bug.
        voiceError = null
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.w("PromptedRec", "Speech recognition unavailable on this device")
            voiceError = S.voiceUnavailable
            return
        }
        isListening = true

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    inputText = matches[0]
                }
                isListening = false
            }
            override fun onError(error: Int) {
                // Swallowing the code here is what made voice input undebuggable.
                Log.e("PromptedRec", "Speech recognition error: $error")
                voiceError = S.voiceError(error)
                isListening = false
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
        try { speechRecognizer.startListening(intent) }
        catch (e: Exception) { isListening = false; Log.e("PromptedRec", "Speech error: ${e.message}") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.promptedRec, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, S.back)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        chatRecommender.clearHistory()
                        messages = listOf(ChatMessage("assistant", S.chatWelcome))
                    }) { Icon(Icons.Filled.DeleteSweep, S.clearChat) }
                }
            )
        },
        bottomBar = {
            // Input bar
            Surface(tonalElevation = 3.dp) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    // Voice input used to fail without a word; say what went wrong.
                    if (voiceError != null) {
                        Text(
                            voiceError!!,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Voice button
                        IconButton(onClick = { startVoiceInput() }, enabled = !isListening) {
                            Icon(
                                if (isListening) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                                S.voiceInput,
                                tint = if (isListening) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedTextField(
                            value = if (isListening) S.listening else inputText,
                            onValueChange = { inputText = it; voiceError = null },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(S.chatPlaceholder, fontSize = 14.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            enabled = !isListening,
                            textStyle = MaterialTheme.typography.bodyMedium
                        )

                        Spacer(Modifier.width(8.dp))

                        FilledIconButton(
                            onClick = { sendMessage(inputText) },
                            enabled = inputText.isNotBlank() && !isLoading,
                            shape = CircleShape
                        ) {
                            if (isLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(Icons.Filled.Send, "Send", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            itemsIndexed(messages) { _, msg ->
                when (msg.role) {
                    "user" -> UserBubble(msg.text)
                    "assistant" -> AssistantBubble(msg.text)
                    "songs" -> SongCards(msg.songs)
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
        ) {
            Text(text, modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun AssistantBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
        ) {
            Text(text, modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SongCards(songs: List<Song>) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(vertical = 6.dp)
    ) {
        items(songs) { song ->
            Card(
                modifier = Modifier.width(150.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                onClick = { MusicPlayerManager.play(song, songs) }
            ) {
                Column {
                    if (song.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = song.coverUrl, contentDescription = null,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
                            contentScale = ContentScale.Crop)
                    } else {
                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(song.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(song.artist, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
