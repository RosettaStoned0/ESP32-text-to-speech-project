package com.rosettastoned.esp32cam

import android.app.Application
import android.content.Intent
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)
    private val analyzer = VisionAnalyzer()
    private var server: Esp32ImageServer? = null
    private var latestBytes: ByteArray? = null

    private val tts = TtsSpeaker(application)
    private val provisioner = BleProvisioner(application)

    init {
        provisioner.onResult = { result ->
            viewModelScope.launch(Dispatchers.Main) {
                isProvisioning = false
                result.fold(
                    onSuccess = { bleStatus = it },
                    onFailure = { e -> bleStatus = e.message ?: "프로비저닝 실패" }
                )
            }
        }
    }

    var serverStatus by mutableStateOf("stopped")
        private set
    var latestImage by mutableStateOf<Bitmap?>(null)
        private set
    var analysisText by mutableStateOf("")
        private set
    var isAnalyzing by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var apiKey by mutableStateOf(settings.apiKey)
    var port by mutableStateOf(settings.port)
    var prompt by mutableStateOf(settings.prompt)
    var autoAnalyze by mutableStateOf(settings.autoAnalyze)

    companion object {
        const val DETAIL_PROMPT =
            "시각장애인용 보조 앱입니다. 이전에 요약 안내를 받은 사진을 다시 보내드립니다. " +
                "장면을 더 자세히, 순서대로 5문장 이내의 한국어로 설명해주세요. " +
                "사람이 있다면 위치와 행동을, 사물이 있다면 거리감을 담아주세요."
        const val ASK_PROMPT_PREFIX =
            "시각장애인용 보조 앱입니다. 사용자가 방금 촬영한 사진에 대해 다음 질문을 했습니다: "
        const val OCR_PROMPT =
            "시각장애인용 보조 앱입니다. 사진 속에 보이는 모든 글자(표지판, 상품 라벨, 화면, 서류 등)를 " +
                "그대로 순서대로 한국어로 읽어주세요. 글자가 없다면 '글자가 보이지 않는다'고 말해주세요."
    }

    var bleSsid by mutableStateOf(settings.bleSsid)
    var blePass by mutableStateOf(settings.blePass)
    var apiBaseUrl by mutableStateOf(settings.apiBaseUrl)
    var apiModel by mutableStateOf(settings.apiModel)

    fun applyProviderPreset(provider: String) {
        when (provider) {
            "openai" -> {
                apiBaseUrl = "https://api.openai.com/v1"
                apiModel = "gpt-4o-mini"
            }
            "mistral" -> {
                apiBaseUrl = "https://api.mistral.ai/v1"
                apiModel = "pixtral-12b-2409"
            }
            "google" -> {
                apiBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai"
                apiModel = "gemini-2.0-flash"
            }
        }
    }
    var isProvisioning by mutableStateOf(false)
        private set
    var bleStatus by mutableStateOf<String?>(null)
        private set

    fun requiredPermissions(): Array<String> = provisioner.requiredPermissions()

    fun hasBlePermissions(): Boolean = provisioner.hasPermissions()

    fun onPermissionDenied() {
        bleStatus = "Bluetooth 권한이 필요합니다"
    }

    fun startProvision() {
        if (bleSsid.isBlank() || blePass.isBlank()) {
            bleStatus = "핫스팟 이름과 비밀번호를 입력하세요"
            return
        }
        settings.bleSsid = bleSsid
        settings.blePass = blePass
        settings.apiBaseUrl = apiBaseUrl
        settings.apiModel = apiModel

        val payload = buildString {
            append("SSID:").append(bleSsid).append('\n')
            append("PASS:").append(blePass).append('\n')
        }
        isProvisioning = true
        bleStatus = "ESP32 검색 중..."
        provisioner.provision(payload)
    }

    fun startServer() {
        settings.apiKey = apiKey
        settings.port = port
        settings.prompt = prompt
        settings.autoAnalyze = autoAnalyze

        val newServer = Esp32ImageServer(
            onImage = ::handleImage,
            onActionButton = ::handleActionButton,
            onStatus = ::handleServerStatus
        )
        server?.stop()
        newServer.start(port)
        server = newServer
        KeepAliveService.start(getApplication())
    }

    fun stopServer() {
        server?.stop()
        server = null
        serverStatus = "stopped"
        KeepAliveService.stop(getApplication())
    }

    private fun handleServerStatus(status: String) {
        viewModelScope.launch(Dispatchers.Main) { serverStatus = status }
    }

    private fun handleImage(bytes: ByteArray) {
        viewModelScope.launch(Dispatchers.Main) {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap == null) {
                errorMessage = "이미지 디코딩 실패"
                tts.speak("사진을 해석하지 못했습니다. 다시 촬영해 주세요.")
                return@launch
            }
            latestBytes = bytes
            latestImage = bitmap
            errorMessage = null
            if (autoAnalyze && apiKey.isNotBlank() && !isAnalyzing) {
                analyzeBytes(bytes)
            }
        }
    }

    fun analyzeCurrentImage() {
        val bytes = latestBytes ?: return
        if (apiKey.isBlank()) {
            errorMessage = "API 키를 먼저 입력하세요"
            return
        }
        viewModelScope.launch(Dispatchers.Main) {
            if (!isAnalyzing) analyzeBytes(bytes)
        }
    }

    private suspend fun analyzeBytes(bytes: ByteArray, promptOverride: String? = null) {
        isAnalyzing = true
        analysisText = ""
        val result = withContext(Dispatchers.IO) {
            analyzer.analyze(apiKey, apiBaseUrl, apiModel, bytes, promptOverride ?: prompt)
        }
        isAnalyzing = false
        result.fold(
            onSuccess = { text ->
                analysisText = text
                tts.speak(text)
            },
            onFailure = { e ->
                errorMessage = e.message ?: "분석 실패"
                tts.speak("분석에 실패했습니다.")
            }
        )
    }

    var button2Action by mutableStateOf(settings.button2Action)

    var hapticsEnabled by mutableStateOf(settings.hapticsEnabled)

    fun updateButton2Action(action: String) {
        button2Action = action
        settings.button2Action = action
    }

    fun updateHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
        settings.hapticsEnabled = enabled
    }

    private var speechRecognizer: SpeechRecognizer? = null
    var isListening by mutableStateOf(false)
        private set

    fun hasMicPermission(): Boolean =
        getApplication<Application>().checkSelfPermission(
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun startVoiceQuestion(bytes: ByteArray) {
        if (!SpeechRecognizer.isRecognitionAvailable(getApplication())) {
            tts.speak("이 폰에서는 음성 인식을 사용할 수 없습니다.")
            return
        }
        val recognizer = speechRecognizer ?: SpeechRecognizer
            .createSpeechRecognizer(getApplication())
            .also { it.setRecognitionListener(voiceListener); speechRecognizer = it }

        isListening = true
        ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80)
            .startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        recognizer.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
        )
        pendingQuestionBytes = bytes
    }

    private var pendingQuestionBytes: ByteArray? = null

    private val voiceListener = object : RecognitionListener {
        override fun onResults(results: Bundle) {
            isListening = false
            val question = results
                .getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            val bytes = pendingQuestionBytes
            pendingQuestionBytes = null
            if (question.isNullOrBlank() || bytes == null) {
                tts.speak("음성을 인식하지 못했습니다. 여분 버튼을 다시 눌러주세요.")
                return
            }
            viewModelScope.launch(Dispatchers.Main) {
                analyzeBytes(bytes, ASK_PROMPT_PREFIX + question)
            }
        }

        override fun onError(error: Int) {
            isListening = false
            pendingQuestionBytes = null
            tts.speak("음성을 인식하지 못했습니다. 여분 버튼을 다시 눌러주세요.")
        }

        override fun onEndOfSpeech() {}
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleActionButton() {
        viewModelScope.launch(Dispatchers.Main) {
            when (button2Action) {
                "replay" -> {
                    if (analysisText.isBlank()) {
                        tts.speak("아직 안내된 내용이 없습니다.")
                    } else {
                        tts.speak(analysisText)
                    }
                }
                "ask" -> {
                    val bytes = latestBytes
                    when {
                        !hasMicPermission() ->
                            tts.speak("마이크 권한이 필요합니다. 앱 설정에서 권한을 허용해주세요.")
                        bytes == null ->
                            tts.speak("촬영된 사진이 없습니다. 촬영 버튼을 먼저 눌러주세요.")
                        else -> startVoiceQuestion(bytes)
                    }
                }
                "detail", "ocr" -> {
                    val bytes = latestBytes
                    if (bytes == null) {
                        tts.speak("촬영된 사진이 없습니다. 촬영 버튼을 먼저 눌러주세요.")
                    } else {
                        analyzeBytes(bytes, if (button2Action == "detail") DETAIL_PROMPT else OCR_PROMPT)
                    }
                }
                else -> tts.speak("설정되지 않은 버튼입니다.")
            }
        }
    }

    fun replayTts() {
        if (analysisText.isNotBlank()) tts.speak(analysisText)
    }

    fun stopTts() {
        tts.stop()
    }

    override fun onCleared() {
        speechRecognizer?.destroy()
        saveSettings()
        stopServer()
        provisioner.disconnect()
        tts.shutdown()
        super.onCleared()
    }

    private fun saveSettings() {
        settings.apiKey = apiKey
        settings.port = port
        settings.prompt = prompt
        settings.autoAnalyze = autoAnalyze
        settings.apiBaseUrl = apiBaseUrl
        settings.apiModel = apiModel
        settings.bleSsid = bleSsid
        settings.blePass = blePass
    }
}
