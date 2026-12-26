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
import com.vozmusica.app.audio.LocalAudioAnalyzer
import com.vozmusica.app.audio.RecordingTelemetry
import com.vozmusica.app.audio.StemTrack
import com.vozmusica.app.audio.WavRecorder
import com.vozmusica.app.audio.WaveformExtractor
import com.vozmusica.app.data.local.LocalVoiceProfile
import com.vozmusica.app.data.local.LocalVoiceSample
import com.vozmusica.app.data.local.LocalVoiceStore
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
import com.vozmusica.app.engine.LocalModelManager
import com.vozmusica.app.engine.LocalModelsStatus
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
import java.util.UUID

const val COLAB_NOTEBOOK_URL =
    "https://colab.research.google.com/github/okaradasverdades-lab/VozMusica/blob/main/colab/VozMusica_Servidor_GPU_Gratis.ipynb"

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
    val serverStatusText: String = "Modo local (offline)",
    val capabilities: EngineCapabilities? = null,
    val deviceReport: DeviceCapabilityReport? = null,
    val localModelsStatus: LocalModelsStatus? = null,

    // 1. Música importada + forma de onda real
    val importedSong: ImportedAudioInfo? = null,
    val waveformBars: List<Float> = emptyList(),
    val isExtractingWaveform: Boolean = false,

    // 2. Perfis de voz (100% locais offline + sincronizáveis com servidor)
    val localVoices: List<LocalVoiceProfile> = emptyList(),
    val voices: List<VoiceProfile> = emptyList(),
    val selectedVoiceId: String? = null,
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
    private val localVoiceStore = LocalVoiceStore(application)
    private val localModelManager = LocalModelManager(application)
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
            deviceReport = DeviceCapabilityEvaluator.evaluate(application),
            localModelsStatus = localModelManager.status(),
            localVoices = localVoiceStore.loadAll(),
            selectedVoiceId = localVoiceStore.loadAll().firstOrNull()?.voiceId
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

    fun refreshLocalStatus() {
        _state.update {
            it.copy(
                deviceReport = DeviceCapabilityEvaluator.evaluate(getApplication()),
                localModelsStatus = localModelManager.status()
            )
        }
    }

    fun refreshServerStatus() {
        viewModelScope.launch {
            val localStatus = localModelManager.status()
            _state.update {
                it.copy(
                    serverStatusText = "Verificando motor IA...",
                    localModelsStatus = localStatus
                )
            }
            runCatching {
                val health = api.health()
                val caps = api.capabilities()
                val voices = api.listVoices()
                Triple(health, caps, voices)
            }.onSuccess { (_, caps, voices) ->
                val msg = if (caps.readyForFullConversion) {
                    "GPU Conectada (${caps.gpuName ?: caps.device.uppercase()})"
                } else {
                    "Servidor online • faltam pesos"
                }
                _state.update { st ->
                    st.copy(
                        serverConnected = true,
                        serverStatusText = msg,
                        capabilities = caps,
                        voices = voices,
                        selectedVoiceId = st.selectedVoiceId
                            ?: voices.firstOrNull()?.voiceId
                            ?: st.localVoices.firstOrNull()?.voiceId
                    )
                }
            }.onFailure {
                val offlineLabel = if (localStatus.readyForOfflineAiConversion) {
                    "Offline • Modelos ONNX prontos"
                } else {
                    "Modo local (sem servidor)"
                }
                _state.update {
                    it.copy(
                        serverConnected = false,
                        serverStatusText = offlineLabel,
                        capabilities = null
                    )
                }
            }
        }
    }

    // 1. Música + extração REAL da forma de onda no aparelho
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
                waveformBars = emptyList(),
                isExtractingWaveform = true,
                infoMessage = "Música importada: ${info.displayName}",
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val bars = WaveformExtractor.extract(ctx, uri, barCount = 56)
            _state.update {
                it.copy(
                    waveformBars = bars,
                    isExtractingWaveform = false
                )
            }
        }
    }

    // 2. Perfis de voz — funcionam 100% OFFLINE imediatamente!
    fun createVoiceProfile(name: String) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            _state.update { it.copy(errorMessage = "Informe um nome com pelo menos 2 caracteres.") }
            return
        }
        // Sempre salva localmente primeiro (funciona sem servidor!)
        val localCreated = localVoiceStore.create(cleanName)
        val allLocal = localVoiceStore.loadAll()
        _state.update {
            it.copy(
                localVoices = allLocal,
                selectedVoiceId = localCreated.voiceId,
                infoMessage = "Perfil '${localCreated.name}' criado localmente no aparelho!"
            )
        }

        // Se houver servidor GPU conectado, sincroniza também na nuvem
        if (_state.value.serverConnected) {
            viewModelScope.launch {
                runCatching { api.createVoice(CreateVoiceRequest(cleanName)) }
                    .onSuccess { remote ->
                        _state.update { st ->
                            st.copy(voices = listOf(remote) + st.voices)
                        }
                    }
            }
        }
    }

    fun selectVoice(voiceId: String) {
        _state.update { it.copy(selectedVoiceId = voiceId) }
    }

    fun deleteLocalVoice(voiceId: String) {
        val remaining = localVoiceStore.delete(voiceId)
        _state.update { st ->
            st.copy(
                localVoices = remaining,
                selectedVoiceId = if (st.selectedVoiceId == voiceId) remaining.firstOrNull()?.voiceId else st.selectedVoiceId,
                infoMessage = "Perfil removido."
            )
        }
    }

    fun playLocalSample(sample: LocalVoiceSample) {
        val f = File(sample.filePath)
        if (!f.exists()) {
            _state.update { it.copy(errorMessage = "Arquivo de gravação não encontrado.") }
            return
        }
        player.setTrackUri(StemTrack.VOCAL_CONVERTED, Uri.fromFile(f))
        player.loadAndSwitch(StemTrack.VOCAL_CONVERTED, keepPosition = false, autoPlay = true)
        _state.update {
            it.copy(
                activeStem = StemTrack.VOCAL_CONVERTED,
                infoMessage = "Ouvindo gravação: ${sample.filename} (${sample.vocalRangeLabel})"
            )
        }
    }

    fun toggleRecording() {
        val st = _state.value
        if (st.recordingTelemetry.isRecording) {
            val saved = recorder.stop()
            recordingJob = null
            if (saved != null && saved.exists()) {
                val targetVoiceId = st.selectedVoiceId ?: run {
                    val autoProfile = localVoiceStore.create("Minha Voz")
                    _state.update { it.copy(localVoices = localVoiceStore.loadAll(), selectedVoiceId = autoProfile.voiceId) }
                    autoProfile.voiceId
                }
                analyzeAndSaveLocalSample(targetVoiceId, saved, saved.name)
            }
        } else {
            // Garante um perfil local automaticamente se usuário apertar Gravar direto
            if (st.selectedVoiceId == null) {
                val autoProfile = localVoiceStore.create("Minha Voz")
                _state.update {
                    it.copy(
                        localVoices = localVoiceStore.loadAll(),
                        selectedVoiceId = autoProfile.voiceId
                    )
                }
            }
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
            val voiceId = _state.value.selectedVoiceId ?: run {
                val auto = localVoiceStore.create("Minha Voz")
                _state.update { it.copy(localVoices = localVoiceStore.loadAll(), selectedVoiceId = auto.voiceId) }
                auto.voiceId
            }
            analyzeAndSaveLocalSample(voiceId, cached, info.displayName)
        }
    }

    private fun analyzeAndSaveLocalSample(voiceId: String, file: File, displayName: String) {
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Analisando voz offline (RMS, SNR e Pitch F0)...") }
            val qc = withContext(Dispatchers.IO) {
                LocalAudioAnalyzer.analyzeWavFile(file)
            }
            val sample = LocalVoiceSample(
                sampleId = UUID.randomUUID().toString().take(8),
                filePath = file.absolutePath,
                filename = displayName,
                durationSec = qc.durationSec,
                rmsDbfs = qc.rmsDbfs,
                snrDb = qc.snrDb,
                medianF0Hz = qc.medianF0Hz,
                vocalRangeLabel = qc.vocalRangeLabel,
                qualityOk = qc.qualityOk,
                warnings = qc.warnings
            )
            localVoiceStore.addSample(voiceId, sample)
            _state.update {
                it.copy(
                    localVoices = localVoiceStore.loadAll(),
                    busyMessage = null,
                    infoMessage = "Gravação analisada no aparelho! Extensão: ${qc.vocalRangeLabel} • SNR: %.0f dB".format(qc.snrDb)
                )
            }
            // Sincroniza também com servidor GPU caso esteja online
            if (_state.value.serverConnected) {
                uploadSampleToRemoteIfExists(voiceId, file)
            }
        }
    }

    private fun uploadSampleToRemoteIfExists(localVoiceId: String, file: File) {
        val localProfile = _state.value.localVoices.firstOrNull { it.voiceId == localVoiceId } ?: return
        val remote = _state.value.voices.firstOrNull { it.voiceId == localVoiceId || it.name.equals(localProfile.name, ignoreCase = true) }
            ?: return
        viewModelScope.launch {
            runCatching {
                val body = file.asRequestBody("audio/*".toMediaTypeOrNull())
                val part = MultipartBody.Part.createFormData("file", file.name, body)
                api.uploadVoiceSample(remote.voiceId, part)
            }.onSuccess { updated ->
                _state.update { st ->
                    st.copy(voices = st.voices.map { if (it.voiceId == updated.voiceId) updated else it })
                }
            }
        }
    }

    fun onOnnxModelPicked(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Verificando modelo ONNX no aparelho...") }
            val result = localModelManager.importAndVerifyOnnx(uri)
            result.onSuccess { (file, summary) ->
                val voiceId = _state.value.selectedVoiceId
                val lower = file.name.lowercase()
                if (voiceId != null && !lower.contains("hubert") && !lower.contains("rmvpe") && !lower.contains("demucs") && !lower.contains("mdx")) {
                    localVoiceStore.attachModel(voiceId, file.absolutePath)
                }
                _state.update {
                    it.copy(
                        localVoices = localVoiceStore.loadAll(),
                        localModelsStatus = localModelManager.status(),
                        deviceReport = DeviceCapabilityEvaluator.evaluate(getApplication()),
                        busyMessage = null,
                        infoMessage = "Modelo verificado! $summary"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        busyMessage = null,
                        errorMessage = "Modelo inválido: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

    fun onVoiceModelPicked(modelUri: Uri) {
        val ctx = getApplication<Application>()
        val info = AudioUriHelper.inspect(ctx, modelUri)
        if (info.displayName.lowercase().endsWith(".onnx") && !_state.value.serverConnected) {
            onOnnxModelPicked(modelUri)
            return
        }
        val voiceId = _state.value.selectedVoiceId ?: run {
            _state.update { it.copy(errorMessage = "Selecione um perfil de voz primeiro.") }
            return
        }
        if (!_state.value.serverConnected) {
            _state.update {
                it.copy(
                    errorMessage = "Arquivos .pth requerem o servidor GPU (ou Google Colab grátis). Para uso local no celular, importe um arquivo .onnx."
                )
            }
            return
        }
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
        val selectedVoice = st.selectedVoiceId ?: run {
            _state.update { it.copy(errorMessage = "Cadastre ou selecione uma voz primeiro.") }
            return
        }

        if (!st.serverConnected) {
            val localOk = st.localModelsStatus?.readyForOfflineAiConversion == true
            val msg = if (localOk) {
                "Modelos ONNX encontrados localmente! Para qualidade de estúdio (Demucs + RVC v2), use também o servidor GPU grátis no Google Colab."
            } else {
                "Sem servidor GPU conectado e sem modelos neurais ONNX instalados neste aparelho (~600 MB–1 GB). Toque em 'Abrir GPU Grátis (Colab)' para ligar o processamento neural real em 2 minutos sem instalar nada no celular."
            }
            _state.update { it.copy(errorMessage = msg) }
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
                // Se o perfil foi criado offline, cria automaticamente no servidor antes de enviar o job
                var targetRemoteVoiceId = st.voices.firstOrNull { it.voiceId == selectedVoice }?.voiceId
                if (targetRemoteVoiceId == null) {
                    val localProf = st.localVoices.firstOrNull { it.voiceId == selectedVoice }
                        ?: error("Perfil de voz não encontrado.")
                    val created = api.createVoice(CreateVoiceRequest(localProf.name))
                    localProf.samples.forEach { s ->
                        val f = File(s.filePath)
                        if (f.exists()) {
                            val p = MultipartBody.Part.createFormData(
                                "file",
                                f.name,
                                f.asRequestBody("audio/*".toMediaTypeOrNull())
                            )
                            runCatching { api.uploadVoiceSample(created.voiceId, p) }
                        }
                    }
                    targetRemoteVoiceId = created.voiceId
                }

                val voiceBody = targetRemoteVoiceId.toRequestBody("text/plain".toMediaTypeOrNull())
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

    // 5. Exportar (MP3 320 kbps / WAV 24-bit / WAV 16-bit) + exportação local de gravação WAV
    fun exportLatestLocalRecording() {
        val voice = _state.value.localVoices.firstOrNull { it.voiceId == _state.value.selectedVoiceId }
        val sample = voice?.samples?.lastOrNull() ?: run {
            _state.update { it.copy(errorMessage = "Grave ou importe uma amostra de voz primeiro.") }
            return
        }
        val src = File(sample.filePath)
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _state.update { it.copy(isExporting = true, lastExportMessage = null) }
            val result = withContext(Dispatchers.IO) {
                AudioExporter.saveAudioToMusicFolder(
                    ctx,
                    src,
                    "VozMusica_gravacao_${sample.sampleId}.wav",
                    "audio/wav"
                )
            }
            result.onSuccess {
                _state.update {
                    it.copy(
                        isExporting = false,
                        lastExportMessage = "Gravação WAV salva em Music/VozMusica/VozMusica_gravacao_${sample.sampleId}.wav"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isExporting = false,
                        errorMessage = "Erro ao salvar gravação: ${err.localizedMessage}"
                    )
                }
            }
        }
    }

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
