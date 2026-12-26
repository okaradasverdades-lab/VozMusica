package com.vozmusica.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.google.gson.Gson
import com.vozmusica.app.audio.AudioExporter
import com.vozmusica.app.audio.AudioStemPlayer
import com.vozmusica.app.audio.AudioUriHelper
import com.vozmusica.app.audio.ImportedAudioInfo
import com.vozmusica.app.audio.RecordingTelemetry
import com.vozmusica.app.audio.StemTrack
import com.vozmusica.app.audio.WavRecorder
import com.vozmusica.app.data.local.PreferencesStore
import com.vozmusica.app.data.model.ConversionJob
import com.vozmusica.app.data.model.ConversionOptions
import com.vozmusica.app.data.model.CreateVoiceRequest
import com.vozmusica.app.data.model.EngineCapabilities
import com.vozmusica.app.data.model.VoiceProfile
import com.vozmusica.app.data.remote.ApiClientFactory
import com.vozmusica.app.data.remote.VozMusicaApi
import com.vozmusica.app.engine.DeviceCapabilityEvaluator
import com.vozmusica.app.engine.DeviceCapabilityReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream

enum class AppTab(val label: String) {
    SONG("Música"),
    VOICE("Voz"),
    CONVERT("Converter"),
    LISTEN("Ouvir"),
    EXPORT("Exportar")
}

data class MainUiState(
    val activeTab: AppTab = AppTab.SONG,
    val serverUrl: String = "",
    val apiKey: String = "",
    val serverConnected: Boolean = false,
    val serverStatusText: String = "Verificando conexão...",
    val capabilities: EngineCapabilities? = null,
    val deviceReport: DeviceCapabilityReport? = null,

    // 1. Música importada
    val importedSong: ImportedAudioInfo? = null,

    // 2. Perfis de voz
    val voices: List<VoiceProfile> = emptyList(),
    val selectedVoiceId: String? = null,
    val localRecordings: List<File> = emptyList(),
    val recordingTelemetry: RecordingTelemetry = RecordingTelemetry(),

    // 3. Parâmetros de conversão
    val pitchShift: Int = 0,
    val indexRate: Float = 0.75f,
    val rmsMixRate: Float = 0.25f,
    val protectVoiceless: Float = 0.33f,
    val preserveReverb: Boolean = true,
    val separatorModel: String = "htdemucs_ft",
    val f0Method: String = "rmvpe",
    val activeJob: ConversionJob? = null,
    val isSubmittingJob: Boolean = false,

    // 4. Player A/B sincronizado
    val activeStem: StemTrack = StemTrack.ORIGINAL,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0L,
    val playbackDurationMs: Long = 0L,
    val downloadedStems: Map<StemTrack, File> = emptyMap(),

    // 5. Exportação
    val isExporting: Boolean = false,
    val lastExportMessage: String? = null,

    // Feedback
    val busyMessage: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = PreferencesStore(application)
    private val gson = Gson()
    private val recorder = WavRecorder()
    private val player = AudioStemPlayer(application)
    private var api: VozMusicaApi = ApiClientFactory.create(prefs.serverUrl, prefs.apiKey)
    private var pollingJob: Job? = null
    private var recordingJob: Job? = null
    private var progressTickJob: Job? = null

    private val _state = MutableStateFlow(
        MainUiState(
            serverUrl = prefs.serverUrl,
            apiKey = prefs.apiKey,
            deviceReport = DeviceCapabilityEvaluator.evaluate(application)
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(
                    playbackDurationMs = player.durationMs,
                    playbackPositionMs = player.currentPositionMs
                )
            }
        }
    }

    init {
        player.addListener(playerListener)
        viewModelScope.launch {
            recorder.telemetry.collect { tel ->
                _state.update { it.copy(recordingTelemetry = tel) }
            }
        }
        startPlaybackTicker()
        refreshServerStatus()
    }

    private fun startPlaybackTicker() {
        progressTickJob?.cancel()
        progressTickJob = viewModelScope.launch {
            while (isActive) {
                if (player.isPlaying || player.durationMs > 0L) {
                    _state.update {
                        it.copy(
                            playbackPositionMs = player.currentPositionMs,
                            playbackDurationMs = player.durationMs
                        )
                    }
                }
                delay(200)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun clearMessages() {
        _state.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun updateServerConfig(url: String, apiKey: String) {
        prefs.serverUrl = url
        prefs.apiKey = apiKey
        api = ApiClientFactory.create(url, apiKey)
        _state.update { it.copy(serverUrl = url.trim(), apiKey = apiKey.trim()) }
        refreshServerStatus()
    }

    fun refreshServerStatus() {
        viewModelScope.launch {
            _state.update { it.copy(serverStatusText = "Conectando ao motor de IA...") }
            runCatching {
                val health = api.health()
                val caps = api.capabilities()
                val voices = api.listVoices()
                Triple(health, caps, voices)
            }.onSuccess { (_, caps, voices) ->
                val msg = if (caps.readyForFullConversion) {
                    "Servidor pronto (${caps.gpuName ?: caps.device.uppercase()})"
                } else {
                    "Servidor conectado • faltam pesos de IA"
                }
                _state.update { st ->
                    st.copy(
                        serverConnected = true,
                        serverStatusText = msg,
                        capabilities = caps,
                        voices = voices,
                        selectedVoiceId = st.selectedVoiceId ?: voices.firstOrNull()?.voiceId
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        serverConnected = false,
                        serverStatusText = "Servidor offline (${err.localizedMessage ?: "verifique o endereço"})",
                        capabilities = null
                    )
                }
            }
        }
    }

    // 1. Música
    fun onSongSelected(uri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val info = AudioUriHelper.inspect(ctx, uri)
        player.setTrackUri(StemTrack.ORIGINAL, uri)
        player.loadAndSwitch(StemTrack.ORIGINAL, keepPosition = false, autoPlay = false)
        _state.update {
            it.copy(
                importedSong = info,
                activeStem = StemTrack.ORIGINAL,
                infoMessage = "Música importada: ${info.displayName}",
                errorMessage = null
            )
        }
    }

    // 2. Voz
    fun createVoiceProfile(name: String) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            _state.update { it.copy(errorMessage = "Informe um nome com pelo menos 2 caracteres.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Criando perfil vocal...") }
            runCatching {
                api.createVoice(CreateVoiceRequest(cleanName))
            }.onSuccess { created ->
                _state.update {
                    it.copy(
                        voices = listOf(created) + it.voices,
                        selectedVoiceId = created.voiceId,
                        busyMessage = null,
                        infoMessage = "Perfil '${created.name}' criado!"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busyMessage = null,
                        errorMessage = "Não foi possível criar perfil no servidor: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun selectVoice(voiceId: String) {
        _state.update { it.copy(selectedVoiceId = voiceId) }
    }

    fun toggleRecording() {
        if (_state.value.recordingTelemetry.isRecording) {
            val saved = recorder.stop()
            recordingJob = null
            if (saved != null && saved.exists()) {
                _state.update {
                    it.copy(
                        localRecordings = listOf(saved) + it.localRecordings,
                        infoMessage = "Gravação salva: ${saved.name}"
                    )
                }
                // Envia automaticamente ao perfil selecionado se conectado
                val voiceId = _state.value.selectedVoiceId
                if (voiceId != null && _state.value.serverConnected) {
                    uploadVoiceSampleFile(voiceId, saved)
                }
            }
        } else {
            val ctx = getApplication<Application>()
            val recDir = File(ctx.filesDir, "voice_recordings").apply { mkdirs() }
            val out = File(recDir, "voz_${System.currentTimeMillis()}.wav")
            recordingJob = viewModelScope.launch {
                runCatching {
                    recorder.start(out)
                }.onFailure { err ->
                    _state.update {
                        it.copy(errorMessage = "Erro ao gravar áudio: ${err.localizedMessage}")
                    }
                }
            }
        }
    }

    fun onVoiceSamplePicked(uri: Uri) {
        val ctx = getApplication<Application>()
        val info = AudioUriHelper.inspect(ctx, uri)
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                AudioUriHelper.copyToCache(ctx, uri, info.displayName)
            }
            _state.update { it.copy(localRecordings = listOf(cached) + it.localRecordings) }
            val voiceId = _state.value.selectedVoiceId
            if (voiceId == null) {
                _state.update {
                    it.copy(infoMessage = "Amostra salva localmente. Selecione ou crie um perfil de voz para enviar.")
                }
                return@launch
            }
            uploadVoiceSampleFile(voiceId, cached)
        }
    }

    private fun uploadVoiceSampleFile(voiceId: String, file: File) {
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Analisando e enviando gravação...") }
            runCatching {
                val body = file.asRequestBody("audio/*".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("file", file.name, body)
                api.uploadVoiceSample(voiceId, part)
            }.onSuccess { updated ->
                _state.update { st ->
                    st.copy(
                        voices = st.voices.map { if (it.voiceId == updated.voiceId) updated else it },
                        busyMessage = null,
                        infoMessage = "Amostra enviada! Total: ${updated.sampleCount} (${updated.totalDurationSec.toInt()}s)."
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busyMessage = null,
                        errorMessage = "Erro ao enviar gravação: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun onVoiceModelPicked(modelUri: Uri) {
        val voiceId = _state.value.selectedVoiceId ?: run {
            _state.update { it.copy(errorMessage = "Selecione um perfil de voz primeiro.") }
            return
        }
        val ctx = getApplication<Application>()
        val info = AudioUriHelper.inspect(ctx, modelUri)
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Enviando modelo RVC (${info.displayName})...") }
            runCatching {
                val cached = withContext(Dispatchers.IO) {
                    AudioUriHelper.copyToCache(ctx, modelUri, info.displayName)
                }
                val part = MultipartBody.Part.createFormData(
                    "model_file",
                    info.displayName,
                    cached.asRequestBody("application/octet-stream".toMediaTypeOrNull())
                )
                api.uploadVoiceModel(voiceId, part)
            }.onSuccess { updated ->
                _state.update { st ->
                    st.copy(
                        voices = st.voices.map { if (it.voiceId == updated.voiceId) updated else it },
                        busyMessage = null,
                        infoMessage = "Modelo neural vinculado ao perfil '${updated.name}'!"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busyMessage = null,
                        errorMessage = "Falha ao enviar modelo: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    // 3. Parâmetros & Conversão
    fun setPitchShift(value: Int) = _state.update { it.copy(pitchShift = value.coerceIn(-24, 24)) }
    fun setIndexRate(value: Float) = _state.update { it.copy(indexRate = value.coerceIn(0f, 1f)) }
    fun setRmsMixRate(value: Float) = _state.update { it.copy(rmsMixRate = value.coerceIn(0f, 1f)) }
    fun setProtectVoiceless(value: Float) = _state.update { it.copy(protectVoiceless = value.coerceIn(0f, 0.5f)) }
    fun setPreserveReverb(value: Boolean) = _state.update { it.copy(preserveReverb = value) }

    fun startConversion() {
        val st = _state.value
        val song = st.importedSong ?: run {
            _state.update { it.copy(errorMessage = "Importe uma música antes de converter.") }
            return
        }
        val voiceId = st.selectedVoiceId ?: run {
            _state.update { it.copy(errorMessage = "Cadastre ou selecione uma voz primeiro.") }
            return
        }

        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _state.update { it.copy(isSubmittingJob = true, errorMessage = null) }
            runCatching {
                val songFile = withContext(Dispatchers.IO) {
                    AudioUriHelper.copyToCache(ctx, song.uri, song.displayName)
                }
                val options = ConversionOptions(
                    pitchShift = st.pitchShift,
                    indexRate = st.indexRate.toDouble(),
                    rmsMixRate = st.rmsMixRate.toDouble(),
                    protectVoiceless = st.protectVoiceless.toDouble(),
                    f0Method = st.f0Method,
                    separatorModel = st.separatorModel,
                    preserveReverb = st.preserveReverb
                )
                val voiceBody = voiceId.toRequestBody("text/plain".toMediaTypeOrNull())
                val optionsBody = gson.toJson(options).toRequestBody("application/json".toMediaTypeOrNull())
                val filePart = MultipartBody.Part.createFormData(
                    "song_file",
                    song.displayName,
                    songFile.asRequestBody((song.mimeType.ifBlank { "audio/*" }).toMediaTypeOrNull())
                )
                api.createJob(voiceBody, optionsBody, filePart)
            }.onSuccess { createdJob ->
                _state.update { it.copy(isSubmittingJob = false, activeJob = createdJob) }
                pollJob(createdJob.jobId)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isSubmittingJob = false,
                        errorMessage = "Falha ao iniciar conversão: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    private fun pollJob(jobId: String) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                delay(1500)
                val job = runCatching { api.getJob(jobId) }.getOrNull() ?: continue
                _state.update { it.copy(activeJob = job) }
                when (job.status) {
                    "completed" -> {
                        downloadCompletedStems(job)
                        _state.update {
                            it.copy(
                                infoMessage = "Conversão concluída! Ouça o resultado na aba Ouvir.",
                                activeTab = AppTab.LISTEN
                            )
                        }
                        break
                    }
                    "failed" -> {
                        _state.update {
                            it.copy(errorMessage = job.errorMessage ?: "Falha na conversão.")
                        }
                        break
                    }
                    "cancelled" -> break
                }
            }
        }
    }

    fun cancelActiveJob() {
        val jobId = _state.value.activeJob?.jobId ?: return
        viewModelScope.launch {
            runCatching { api.cancelJob(jobId) }.onSuccess { updated ->
                pollingJob?.cancel()
                _state.update { it.copy(activeJob = updated, infoMessage = "Conversão cancelada.") }
            }
        }
    }

    private suspend fun downloadCompletedStems(job: ConversionJob) {
        val ctx = getApplication<Application>()
        val jobDir = File(ctx.cacheDir, "stems/${job.jobId}").apply { mkdirs() }
        val mapping = listOf(
            StemTrack.CONVERTED to Pair("wav_24", "converted_24bit.wav"),
            StemTrack.INSTRUMENTAL to Pair("instrumental", "instrumental.wav"),
            StemTrack.VOCAL_CONVERTED to Pair("vocals_converted", "vocals_converted.wav")
        )
        val resultMap = mutableMapOf<StemTrack, File>()
        withContext(Dispatchers.IO) {
            for ((track, spec) in mapping) {
                runCatching {
                    val body = api.downloadArtifact(job.jobId, spec.first)
                    val dst = File(jobDir, spec.second)
                    body.byteStream().use { input ->
                        FileOutputStream(dst).use { out -> input.copyTo(out) }
                    }
                    dst
                }.onSuccess { file ->
                    resultMap[track] = file
                }
            }
        }
        resultMap.forEach { (track, file) ->
            player.setTrackUri(track, Uri.fromFile(file))
        }
        _state.update { it.copy(downloadedStems = resultMap) }
        if (resultMap.containsKey(StemTrack.CONVERTED)) {
            player.loadAndSwitch(StemTrack.CONVERTED, keepPosition = false, autoPlay = false)
            _state.update { it.copy(activeStem = StemTrack.CONVERTED) }
        }
    }

    // 4. Player A/B
    fun switchStem(track: StemTrack) {
        if (!player.hasTrack(track)) {
            _state.update { it.copy(infoMessage = "Faixa '${track.label}' ainda não disponível.") }
            return
        }
        player.loadAndSwitch(track, keepPosition = true)
        _state.update { it.copy(activeStem = track) }
    }

    fun togglePlayPause() = player.togglePlayPause()

    fun seekTo(ms: Long) {
        player.seekTo(ms)
        _state.update { it.copy(playbackPositionMs = ms) }
    }

    // 5. Exportar (MP3 320 kbps / WAV 24-bit / WAV 16-bit)
    fun exportResult(artifactKey: String, ext: String, mimeType: String, label: String) {
        val job = _state.value.activeJob ?: run {
            _state.update { it.copy(errorMessage = "Nenhuma conversão concluída para exportar.") }
            return
        }
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _state.update { it.copy(isExporting = true, lastExportMessage = null, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tempFile = File(ctx.cacheDir, "export_${job.jobId}.$ext")
                    val body = api.downloadArtifact(job.jobId, artifactKey)
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { out -> input.copyTo(out) }
                    }
                    val baseName = job.originalFilename.substringBeforeLast(".")
                        .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    val fileName = "${baseName}_VozMusica.$ext"
                    AudioExporter.saveAudioToMusicFolder(ctx, tempFile, fileName, mimeType).getOrThrow()
                    fileName
                }
            }
            result.onSuccess { fileName ->
                _state.update {
                    it.copy(
                        isExporting = false,
                        lastExportMessage = "$label exportado com sucesso em Music/VozMusica/$fileName"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isExporting = false,
                        errorMessage = "Erro ao exportar $label: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        pollingJob?.cancel()
        recordingJob?.cancel()
        progressTickJob?.cancel()
        recorder.stop()
        player.removeListener(playerListener)
        player.release()
        super.onCleared()
    }
}
