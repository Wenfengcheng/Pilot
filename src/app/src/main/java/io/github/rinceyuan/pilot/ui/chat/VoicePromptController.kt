package io.github.rinceyuan.pilot.ui.chat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale

internal fun mergeVoiceTranscript(existingInput: String, spokenText: String): String {
    val spoken = spokenText.trim()
    if (spoken.isEmpty()) return existingInput
    val base = existingInput.trimEnd()
    if (base.isEmpty()) return spoken
    val lastChar = base.last()
    val firstSpoken = spoken.first()
    val needsSpace = lastChar.isLetterOrDigit() && firstSpoken.isLetterOrDigit() &&
        lastChar.code < 128 && firstSpoken.code < 128
    return if (needsSpace) "$base $spoken" else "$base$spoken"
}

internal class VoicePromptState(
    val isListening: Boolean,
    val statusHint: String?,
    val toggleListening: () -> Unit,
    val stopListening: () -> Unit
)

@Composable
internal fun rememberVoicePromptController(
    currentInputText: String,
    onInputTextChange: (String) -> Unit
): VoicePromptState {
    val context = LocalContext.current
    val latestInput by rememberUpdatedState(currentInputText)
    val latestOnChange by rememberUpdatedState(onInputTextChange)

    var isListening by remember { mutableStateOf(false) }
    var statusHint by remember { mutableStateOf<String?>(null) }
    var baseBeforeListening by remember { mutableStateOf("") }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    fun releaseRecognizer() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        isListening = false
    }

    val intentFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isListening = false
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                latestOnChange(mergeVoiceTranscript(baseBeforeListening, spoken))
                statusHint = null
            }
        }
    }

    fun launchSystemSpeechIntent() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出你的指令…")
        }
        val launched = runCatching {
            intentFallbackLauncher.launch(intent)
            true
        }.getOrDefault(false)
        if (!launched) {
            isListening = false
            statusHint = "当前设备未安装系统语音识别服务，可使用输入法语音键"
        }
    }

    fun startSpeechCapture() {
        baseBeforeListening = latestInput
        statusHint = null
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            launchSystemSpeechIntent()
            return
        }
        releaseRecognizer()
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (sr == null) {
            launchSystemSpeechIntent()
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                statusHint = "正在聆听… 点击麦克风结束"
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                statusHint = "正在识别…"
            }

            override fun onError(error: Int) {
                releaseRecognizer()
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        statusHint = "未识别到语音，请再试一次"
                    }
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        launchSystemSpeechIntent()
                    }
                    else -> {
                        statusHint = "语音识别暂不可用 (code=$error)，可尝试系统输入法语音"
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (spoken.isNotBlank()) {
                    latestOnChange(mergeVoiceTranscript(baseBeforeListening, spoken))
                }
                statusHint = null
                releaseRecognizer()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    latestOnChange(mergeVoiceTranscript(baseBeforeListening, partial))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        val started = runCatching {
            sr.startListening(intent)
            true
        }.getOrDefault(false)
        if (started) {
            isListening = true
            statusHint = "正在聆听… 点击麦克风结束"
        } else {
            releaseRecognizer()
            launchSystemSpeechIntent()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSpeechCapture()
        } else {
            statusHint = "需要麦克风权限才能使用语音输入"
        }
    }

    DisposableEffect(Unit) {
        onDispose { releaseRecognizer() }
    }

    return VoicePromptState(
        isListening = isListening,
        statusHint = statusHint,
        toggleListening = {
            if (isListening) {
                runCatching { recognizer?.stopListening() }
                isListening = false
                statusHint = null
            } else {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    startSpeechCapture()
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        },
        stopListening = {
            releaseRecognizer()
            statusHint = null
        }
    )
}
