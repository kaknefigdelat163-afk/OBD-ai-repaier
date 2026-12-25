package ru.obdai.scanner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

class VoiceController internal constructor(
    private val context: Context,
    private val onRequestPermission: () -> Unit,
    private val onLaunchFallbackIntent: () -> Unit,
    private val onAppendCallback: () -> ((String) -> Unit)
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var keepListening = false
    private var released = false
    private var lastSpeechAtMs = 0L
    private var busyRetries = 0
    private var clientRetries = 0
    private var flushedPartialOnStop = false

    private var restartRunnable: Runnable? = null
    private var stopFlushRunnable: Runnable? = null

    var isListening by mutableStateOf(false)
        private set
    var partialText by mutableStateOf("")
        private set
    var hintText by mutableStateOf("")
        private set
    var isError by mutableStateOf(false)
        private set

    fun toggle() {
        if (released) return
        if (isListening) {
            stop()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            onRequestPermission()
            return
        }
        startAfterPermission()
    }

    internal fun onPermissionResult(granted: Boolean) {
        if (released) return
        if (granted) {
            startAfterPermission()
        } else {
            isError = true
            hintText = "Нужно разрешение на микрофон — включите его в настройках приложения."
        }
    }

    internal fun onFallbackResult(text: String) {
        if (released) return
        val clean = text.trim()
        if (clean.isNotEmpty()) {
            onAppendCallback().invoke(clean)
            isError = false
            hintText = "Текст добавлен. Нажмите на микрофон снова, чтобы дописать в конец."
        }
    }

    private fun startAfterPermission() {
        if (released) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onLaunchFallbackIntent()
            return
        }
        cancelPending()
        keepListening = true
        isListening = true
        isError = false
        hintText = "Слушаю... нажмите «Стоп», когда закончите."
        partialText = ""
        lastSpeechAtMs = System.currentTimeMillis()
        busyRetries = 0
        clientRetries = 0
        flushedPartialOnStop = false
        beginSession()
    }

    fun stop() {
        cancelPending()
        val hadPartial = partialText.trim()
        keepListening = false
        isListening = false
        if (hadPartial.isNotEmpty()) {
            flushedPartialOnStop = false
            runCatching { recognizer?.stopListening() }
            val r = Runnable {
                if (!released && !flushedPartialOnStop && partialText.isNotBlank()) {
                    flushedPartialOnStop = true
                    val tail = partialText.trim()
                    partialText = ""
                    onAppendCallback().invoke(tail)
                    isError = false
                    hintText = "Текст добавлен. Нажмите на микрофон снова, чтобы дописать в конец."
                }
            }
            stopFlushRunnable = r
            mainHandler.postDelayed(r, 350L)
        } else {
            runCatching { recognizer?.cancel() }
            if (!isError && hintText.startsWith("Слушаю")) {
                hintText = ""
            }
        }
    }

    fun clearHint() {
        hintText = ""
        isError = false
        partialText = ""
    }

    fun setUnavailableMessage() {
        isListening = false
        keepListening = false
        isError = true
        hintText = "Голосовой ввод не поддерживается на этом устройстве."
    }

    fun release() {
        if (released) return
        released = true
        keepListening = false
        isListening = false
        partialText = ""
        cancelPending()
        mainHandler.post {
            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
            }
            recognizer = null
        }
    }

    private fun cancelPending() {
        restartRunnable?.let { mainHandler.removeCallbacks(it) }
        restartRunnable = null
        stopFlushRunnable?.let { mainHandler.removeCallbacks(it) }
        stopFlushRunnable = null
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (released) return null
        if (recognizer == null) {
            recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
            }.getOrNull()
        }
        return recognizer
    }

    private fun recreateRecognizer() {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8_000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3_000L)
    }

    private fun beginSession() {
        mainHandler.post {
            if (released || !keepListening) return@post
            val sr = ensureRecognizer()
            if (sr == null) {
                keepListening = false
                isListening = false
                onLaunchFallbackIntent()
                return@post
            }
            runCatching {
                sr.startListening(buildIntent())
            }.onFailure {
                recreateRecognizer()
                scheduleRestart(350L)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelPending()
        if (released || !keepListening) return
        val r = Runnable {
            restartRunnable = null
            if (!released && keepListening) {
                beginSession()
            }
        }
        restartRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun finishWithError(message: String) {
        cancelPending()
        keepListening = false
        isListening = false
        partialText = ""
        isError = true
        hintText = message
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            busyRetries = 0
            clientRetries = 0
        }

        override fun onBeginningOfSpeech() {
            lastSpeechAtMs = System.currentTimeMillis()
        }

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (released) return
            if (!keepListening) return
            val silentMs = System.currentTimeMillis() - lastSpeechAtMs
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    if (silentMs >= 12_000L) {
                        keepListening = false
                        isListening = false
                        partialText = ""
                        isError = false
                        hintText = "Пауза больше 12 сек — запись остановлена. Нажмите на микрофон, чтобы продолжить."
                    } else {
                        scheduleRestart(250L)
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    busyRetries += 1
                    if (busyRetries <= 3) {
                        recreateRecognizer()
                        scheduleRestart(450L)
                    } else {
                        finishWithError("Голосовой сервис занят — попробуйте через пару секунд.")
                    }
                }
                SpeechRecognizer.ERROR_CLIENT -> {
                    clientRetries += 1
                    if (clientRetries <= 1) {
                        recreateRecognizer()
                        scheduleRestart(350L)
                    } else {
                        keepListening = false
                        isListening = false
                        partialText = ""
                        if (!isError) hintText = ""
                    }
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    finishWithError("Нужно разрешение на микрофон — включите его в настройках приложения.")
                SpeechRecognizer.ERROR_AUDIO ->
                    finishWithError("Не удалось получить доступ к микрофону. Возможно, он занят другим приложением.")
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    finishWithError("Нет связи с сервисом распознавания речи. Проверьте интернет.")
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    finishWithError("Русский голосовой пакет недоступен на этом устройстве.")
                else ->
                    finishWithError("Не удалось распознать речь — попробуйте снова.")
            }
        }

        override fun onResults(results: Bundle?) {
            if (released) return
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val spoken = list?.firstOrNull()?.trim().orEmpty()
            partialText = ""
            flushedPartialOnStop = true
            stopFlushRunnable?.let { mainHandler.removeCallbacks(it) }
            stopFlushRunnable = null
            if (spoken.isNotEmpty()) {
                lastSpeechAtMs = System.currentTimeMillis()
                busyRetries = 0
                clientRetries = 0
                onAppendCallback().invoke(spoken)
                isError = false
                hintText = if (keepListening) {
                    "Слушаю... нажмите «Стоп», когда закончите."
                } else {
                    "Текст добавлен. Нажмите на микрофон снова, чтобы дописать в конец."
                }
            }
            if (keepListening) {
                scheduleRestart(180L)
            } else {
                isListening = false
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (released || !keepListening) return
            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = list?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                lastSpeechAtMs = System.currentTimeMillis()
                partialText = text
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

@Composable
fun rememberContinuousVoice(onAppendText: (String) -> Unit): VoiceController {
    val context = LocalContext.current
    val latestAppend by rememberUpdatedState(onAppendText)
    var controllerRef by remember { mutableStateOf<VoiceController?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        controllerRef?.onPermissionResult(granted)
    }

    val fallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                controllerRef?.onFallbackResult(spoken)
            }
        }
    }

    val controller = remember(context) {
        VoiceController(
            context = context,
            onRequestPermission = { permLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            onLaunchFallbackIntent = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Надиктуйте текст")
                }
                if (intent.resolveActivity(context.packageManager) != null) {
                    fallbackLauncher.launch(intent)
                } else {
                    controllerRef?.setUnavailableMessage()
                }
            },
            onAppendCallback = { latestAppend }
        )
    }

    controllerRef = controller

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}

@Composable
fun VoiceMicButton(
    controller: VoiceController,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val active = controller.isListening
    val bg = when {
        !enabled -> RemDocColors.InputFill
        active -> Color(0xFFFEE2E2)
        else -> RemDocColors.TintBlue
    }
    val border = when {
        !enabled -> RemDocColors.Border
        active -> Color(0xFFFCA5A5)
        else -> Color(0xFFBFDBFE)
    }
    val tint = when {
        !enabled -> RemDocColors.Muted
        active -> Color(0xFFDC2626)
        else -> RemDocColors.Primary
    }

    if (active) {
        Surface(
            shape = RoundedCornerShape(50),
            color = bg,
            border = BorderStroke(1.dp, border),
            modifier = modifier
                .height(36.dp)
                .clip(RoundedCornerShape(50))
                .clickable(enabled = enabled, role = Role.Button) { controller.toggle() }
                .semantics { contentDescription = "Остановить голосовой ввод" }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_mic),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    "Стоп",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tint,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button) { controller.toggle() }
                .semantics { contentDescription = "Голосовой ввод" }
        ) {
            Surface(
                shape = CircleShape,
                color = bg,
                border = BorderStroke(1.dp, border),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
