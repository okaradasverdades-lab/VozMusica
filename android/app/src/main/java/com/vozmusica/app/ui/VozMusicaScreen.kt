package com.vozmusica.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vozmusica.app.audio.AudioUriHelper
import com.vozmusica.app.audio.StemTrack
import com.vozmusica.app.data.local.LocalVoiceSample
import com.vozmusica.app.ui.theme.StudioAmber
import com.vozmusica.app.ui.theme.StudioBorder
import com.vozmusica.app.ui.theme.StudioCard
import com.vozmusica.app.ui.theme.StudioEmerald
import com.vozmusica.app.ui.theme.StudioObsidian
import com.vozmusica.app.ui.theme.StudioRed
import com.vozmusica.app.ui.theme.StudioSurface
import com.vozmusica.app.ui.theme.StudioTextPrimary
import com.vozmusica.app.ui.theme.StudioTextSecondary
import com.vozmusica.app.ui.theme.StudioViolet
import com.vozmusica.app.ui.theme.StudioVioletLight
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun VozMusicaScreen(
    state: MainUiState,
    onSelectTab: (AppTab) -> Unit,
    onPickSong: () -> Unit,
    onCreateVoice: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onDeleteLocalVoice: (String) -> Unit,
    onPlayLocalSample: (LocalVoiceSample) -> Unit,
    onToggleRecord: () -> Unit,
    onPickVoiceSample: () -> Unit,
    onPickVoiceModel: () -> Unit,
    onPickOnnxModel: () -> Unit,
    onOpenColabGpu: () -> Unit,
    onPitchChange: (Int) -> Unit,
    onIndexRateChange: (Float) -> Unit,
    onRmsMixChange: (Float) -> Unit,
    onProtectChange: (Float) -> Unit,
    onReverbChange: (Boolean) -> Unit,
    onStartConversion: () -> Unit,
    onCancelConversion: () -> Unit,
    onSwitchStem: (StemTrack) -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onExportMp3: () -> Unit,
    onExportWav24: () -> Unit,
    onExportWav16: () -> Unit,
    onExportLocalRecording: () -> Unit,
    onSaveServerConfig: (String, String) -> Unit,
    onRefreshServer: () -> Unit,
    onDismissMessages: () -> Unit
) {
    var showServerDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioObsidian),
        containerColor = StudioObsidian,
        topBar = {
            StudioTopBar(
                serverConnected = state.serverConnected,
                localReady = state.localModelsStatus?.readyForOfflineAiConversion == true,
                statusText = state.serverStatusText,
                onOpenSettings = { showServerDialog = true }
            )
        },
        bottomBar = {
            StudioBottomBar(
                activeTab = state.activeTab,
                onSelectTab = onSelectTab
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            state.errorMessage?.let { msg ->
                BannerCard(text = msg, accent = StudioRed, onDismiss = onDismissMessages)
                Spacer(Modifier.height(10.dp))
            }
            state.infoMessage?.let { msg ->
                BannerCard(text = msg, accent = StudioEmerald, onDismiss = onDismissMessages)
                Spacer(Modifier.height(10.dp))
            }
            state.busyMessage?.let { msg ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = StudioVioletLight
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(msg, color = StudioTextSecondary, fontSize = 13.sp)
                }
            }

            when (state.activeTab) {
                AppTab.SONG -> SongTab(state, onPickSong, onSelectTab)
                AppTab.VOICE -> VoiceTab(
                    state,
                    onCreateVoice,
                    onSelectVoice,
                    onDeleteLocalVoice,
                    onPlayLocalSample,
                    onToggleRecord,
                    onPickVoiceSample,
                    onPickVoiceModel
                )
                AppTab.CONVERT -> ConvertTab(
                    state,
                    onPitchChange,
                    onIndexRateChange,
                    onRmsMixChange,
                    onProtectChange,
                    onReverbChange,
                    onStartConversion,
                    onCancelConversion,
                    onOpenColabGpu,
                    onPickOnnxModel
                )
                AppTab.LISTEN -> ListenTab(state, onSwitchStem, onTogglePlay, onSeek)
                AppTab.EXPORT -> ExportTab(state, onExportMp3, onExportWav24, onExportWav16, onExportLocalRecording)
            }
        }
    }

    if (showServerDialog) {
        ServerConfigDialog(
            currentUrl = state.serverUrl,
            currentApiKey = state.apiKey,
            deviceSummary = state.deviceReport?.let {
                "Android ${it.androidVersion} (API ${it.apiLevel}) • ${it.primaryAbi} • ${it.totalRamMb} MB RAM"
            } ?: "",
            localModelsSummary = state.localModelsStatus?.let { m ->
                "Modelos ONNX no aparelho: HuBERT=${if (m.hasHubertOnnx) "OK" else "falta"}, " +
                    "RMVPE=${if (m.hasRmvpeOnnx) "OK" else "falta"}, " +
                    "Separador=${if (m.hasSeparatorOnnx) "OK" else "falta"}, " +
                    "Vozes=${m.installedVoiceModels.size} (%.1f MB)".format(m.totalSizeMb)
            } ?: "",
            missingComponents = state.capabilities?.missingComponents ?: emptyList(),
            onOpenColab = {
                showServerDialog = false
                onOpenColabGpu()
            },
            onImportOnnx = {
                showServerDialog = false
                onPickOnnxModel()
            },
            onDismiss = { showServerDialog = false },
            onSave = { url, key ->
                onSaveServerConfig(url, key)
                showServerDialog = false
            },
            onRefresh = onRefreshServer
        )
    }
}

@Composable
private fun StudioTopBar(
    serverConnected: Boolean,
    localReady: Boolean,
    statusText: String,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(StudioViolet, Color(0xFF4F46E5)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "VozMusica",
                color = StudioTextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (serverConnected) Icons.Rounded.CloudDone else Icons.Rounded.Smartphone,
                    contentDescription = null,
                    tint = if (serverConnected || localReady) StudioEmerald else StudioAmber,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = statusText,
                    color = StudioTextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = "Configurações do motor IA", tint = StudioTextSecondary)
        }
    }
}

@Composable
private fun StudioBottomBar(
    activeTab: AppTab,
    onSelectTab: (AppTab) -> Unit
) {
    val icons = mapOf(
        AppTab.SONG to Icons.Rounded.LibraryMusic,
        AppTab.VOICE to Icons.Rounded.Mic,
        AppTab.CONVERT to Icons.Rounded.AutoAwesome,
        AppTab.LISTEN to Icons.Rounded.Headphones,
        AppTab.EXPORT to Icons.Rounded.Download
    )
    NavigationBar(
        modifier = Modifier.navigationBarsPadding(),
        containerColor = StudioSurface,
        tonalElevation = 0.dp
    ) {
        AppTab.entries.forEach { tab ->
            val selected = tab == activeTab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                icon = { Icon(icons.getValue(tab), contentDescription = tab.label) },
                label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.White,
                    selectedTextColor = StudioVioletLight,
                    indicatorColor = StudioViolet,
                    unselectedIconColor = StudioTextSecondary,
                    unselectedTextColor = StudioTextSecondary
                )
            )
        }
    }
}

@Composable
private fun SongTab(
    state: MainUiState,
    onPickSong: () -> Unit,
    onSelectTab: (AppTab) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Importar Música",
                subtitle = "Escolha a faixa original (MP3, WAV, FLAC, M4A ou OGG). O app lê e analisa a forma de onda localmente."
            )
        }
        item {
            StudioCardContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(StudioViolet.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.UploadFile,
                            contentDescription = null,
                            tint = StudioVioletLight,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = state.importedSong?.displayName ?: "Nenhuma música selecionada",
                        color = StudioTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    state.importedSong?.let { song ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${AudioUriHelper.formatSize(song.sizeBytes)} • ${song.mimeType}",
                            color = StudioTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (state.isExtractingWaveform) {
                        Spacer(Modifier.height(10.dp))
                        Text("Lendo forma de onda real...", color = StudioAmber, fontSize = 11.sp)
                    } else if (state.waveformBars.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        WaveformBarPreview(
                            bars = state.waveformBars,
                            progress = 0f,
                            isConverted = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onPickSong,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.importedSong == null) "Selecionar Música" else "Trocar Música")
                    }
                }
            }
        }
        if (state.importedSong != null) {
            item {
                OutlinedButton(
                    onClick = { onSelectTab(AppTab.VOICE) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, StudioVioletLight.copy(alpha = 0.5f))
                ) {
                    Text("Próximo passo: Cadastrar Voz", color = StudioVioletLight)
                }
            }
        }
        item {
            state.deviceReport?.let { rep ->
                StudioCardContainer {
                    Text("Execução no Aparelho", color = StudioTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Android ${rep.androidVersion} (API ${rep.apiLevel}) • ${rep.primaryAbi} • ${rep.totalRamMb} MB RAM",
                        color = StudioAmber,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Gravação WAV, análise F0/SNR, forma de onda e reprodução funcionam 100% offline. " +
                            "Para conversão neural pesada (Demucs + RVC v2), use modelos ONNX locais ou GPU grátis no Colab.",
                        color = StudioTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceTab(
    state: MainUiState,
    onCreateVoice: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onDeleteLocalVoice: (String) -> Unit,
    onPlayLocalSample: (LocalVoiceSample) -> Unit,
    onToggleRecord: () -> Unit,
    onPickVoiceSample: () -> Unit,
    onPickVoiceModel: () -> Unit
) {
    var newVoiceName by remember { mutableStateOf("") }
    val tel = state.recordingTelemetry

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Cadastrar Minha Voz",
                subtitle = "Funciona 100% offline: grave frases limpas, analise seu alcance vocal (F0/SNR) e ouça suas amostras."
            )
        }
        item {
            StudioCardContainer {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newVoiceName,
                        onValueChange = { newVoiceName = it },
                        label = { Text("Nome do perfil") },
                        placeholder = { Text("Ex.: Minha Voz") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            onCreateVoice(newVoiceName)
                            newVoiceName = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Criar")
                    }
                }
            }
        }
        item {
            StudioCardContainer {
                Text("Gravação Vocal Offline (44.1 kHz WAV)", color = StudioTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0E111A))
                ) {
                    val barColor by animateColorAsState(
                        targetValue = when {
                            tel.isClipping -> StudioRed
                            tel.normalizedLevel > 0.72f -> StudioAmber
                            else -> StudioEmerald
                        },
                        label = "vu_color"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(tel.normalizedLevel.coerceIn(0f, 1f))
                            .height(14.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(barColor)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (tel.isRecording) {
                        "Gravando: %.1fs • %.0f dBFS %s".format(
                            tel.elapsedSec,
                            tel.rmsDbfs,
                            if (tel.isClipping) "• CLIPPING" else ""
                        )
                    } else {
                        "Toque em Gravar para capturar sua voz (salva localmente no aparelho)"
                    },
                    color = if (tel.isClipping) StudioRed else StudioTextSecondary,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onToggleRecord,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (tel.isRecording) StudioRed else StudioViolet
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            if (tel.isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (tel.isRecording) "Parar" else "Gravar")
                    }
                    OutlinedButton(
                        onClick = onPickVoiceSample,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Importar WAV")
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onPickVoiceModel, modifier = Modifier.fillMaxWidth()) {
                    Text("Importar modelo vocal (.onnx local ou .pth no servidor)", color = StudioVioletLight, fontSize = 12.sp)
                }
            }
        }
        if (state.localVoices.isNotEmpty()) {
            item {
                Text(
                    "Perfis Salvos no Celular",
                    color = StudioTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            items(state.localVoices, key = { it.voiceId }) { voice ->
                val selected = voice.voiceId == state.selectedVoiceId
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectVoice(voice.voiceId) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = StudioCard),
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) StudioViolet else StudioBorder
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (voice.hasLocalModel) Icons.Rounded.CheckCircle else Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = if (voice.hasLocalModel) StudioEmerald else StudioAmber
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(voice.name, color = StudioTextPrimary, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${voice.sampleCount} amostras (%.1fs)".format(voice.totalDurationSec) +
                                        if (voice.hasLocalModel) " • ONNX local pronto" else " • Análise offline concluída",
                                    color = StudioTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { onDeleteLocalVoice(voice.voiceId) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remover perfil", tint = StudioTextSecondary)
                            }
                        }
                        if (selected && voice.samples.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            voice.samples.forEach { sample ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF101420))
                                        .clickable { onPlayLocalSample(sample) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Ouvir", tint = StudioVioletLight, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sample.filename, color = StudioTextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "%.1fs • Tom: %s (%.0f Hz) • SNR %.0f dB".format(
                                                sample.durationSec,
                                                sample.vocalRangeLabel,
                                                sample.medianF0Hz,
                                                sample.snrDb
                                            ),
                                            color = if (sample.qualityOk) StudioEmerald else StudioAmber,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ConvertTab(
    state: MainUiState,
    onPitchChange: (Int) -> Unit,
    onIndexRateChange: (Float) -> Unit,
    onRmsMixChange: (Float) -> Unit,
    onProtectChange: (Float) -> Unit,
    onReverbChange: (Boolean) -> Unit,
    onStartConversion: () -> Unit,
    onCancelConversion: () -> Unit,
    onOpenColabGpu: () -> Unit,
    onPickOnnxModel: () -> Unit
) {
    val activeJob = state.activeJob
    val isRunning = activeJob?.status in listOf(
        "queued", "validating", "separating", "extracting_pitch",
        "converting_voice", "recombining", "exporting"
    )
    val selectedVoiceName = state.localVoices.firstOrNull { it.voiceId == state.selectedVoiceId }?.name
        ?: state.voices.firstOrNull { it.voiceId == state.selectedVoiceId }?.name

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Converter Voz",
                subtitle = "Pipeline neural real: Demucs → Pitch F0 (RMVPE) → RVC v2 → Mix fiel ao instrumental."
            )
        }
        if (!state.serverConnected) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1F1936)),
                    border = BorderStroke(1.dp, StudioViolet.copy(alpha = 0.6f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Motor de IA pronto para ativar em 1 clique", color = StudioTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Sem servidor local e sem modelos ONNX (~600 MB–1 GB) no celular, você pode usar o Google Colab GPU GRÁTIS (NVIDIA T4) sem instalar nada no computador.",
                            color = StudioTextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Button(
                            onClick = onOpenColabGpu,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = StudioAmber, contentColor = Color(0xFF1A1200)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Abrir GPU Grátis (Google Colab)", fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = onPickOnnxModel, modifier = Modifier.fillMaxWidth()) {
                            Text("Ou importar modelo .onnx para o celular", color = StudioVioletLight, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        item {
            StudioCardContainer {
                SummaryRow("Música", state.importedSong?.displayName ?: "Não selecionada")
                Spacer(Modifier.height(6.dp))
                SummaryRow("Voz", selectedVoiceName ?: "Não selecionada")
                Spacer(Modifier.height(6.dp))
                SummaryRow("Separação", state.separatorModel)
                Spacer(Modifier.height(6.dp))
                SummaryRow("Extração F0", state.f0Method.uppercase())
            }
        }
        item {
            StudioCardContainer {
                LabeledSlider(
                    title = "Transposição de Tom (Semitons)",
                    valueLabel = "%+d st".format(state.pitchShift),
                    value = state.pitchShift.toFloat(),
                    range = -12f..12f,
                    steps = 23,
                    onValueChange = { onPitchChange(it.toInt()) }
                )
                Spacer(Modifier.height(10.dp))
                LabeledSlider(
                    title = "Fidelidade do Timbre (Index Rate)",
                    valueLabel = "${(state.indexRate * 100).toInt()}%",
                    value = state.indexRate,
                    range = 0f..1f,
                    steps = 0,
                    onValueChange = onIndexRateChange
                )
                Spacer(Modifier.height(10.dp))
                LabeledSlider(
                    title = "Dinâmica e Respiração Original (RMS Mix)",
                    valueLabel = "${(state.rmsMixRate * 100).toInt()}%",
                    value = state.rmsMixRate,
                    range = 0f..1f,
                    steps = 0,
                    onValueChange = onRmsMixChange
                )
                Spacer(Modifier.height(10.dp))
                LabeledSlider(
                    title = "Proteção de Consoantes/Respirações",
                    valueLabel = "%.2f".format(state.protectVoiceless),
                    value = state.protectVoiceless,
                    range = 0f..0.5f,
                    steps = 0,
                    onValueChange = onProtectChange
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ambiência sutil no vocal", color = StudioTextPrimary, fontSize = 13.sp)
                        Text("Aplicada somente à voz; instrumental intocado.", color = StudioTextSecondary, fontSize = 11.sp)
                    }
                    Switch(checked = state.preserveReverb, onCheckedChange = onReverbChange)
                }
            }
        }
        if (activeJob != null) {
            item {
                StudioCardContainer {
                    Text(activeJob.stageMessage, color = StudioTextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { activeJob.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = if (activeJob.status == "failed") StudioRed else StudioViolet,
                        trackColor = Color(0xFF0E111A)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("${(activeJob.progress * 100).toInt()}% • Status: ${activeJob.status}", color = StudioTextSecondary, fontSize = 12.sp)
                    if (isRunning) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onCancelConversion, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancelar Conversão", color = StudioRed)
                        }
                    }
                }
            }
        }
        item {
            Button(
                onClick = onStartConversion,
                enabled = !state.isSubmittingJob && !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioViolet),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.isSubmittingJob) "Enviando..." else "Iniciar Conversão IA",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun ListenTab(
    state: MainUiState,
    onSwitchStem: (StemTrack) -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val dur = state.playbackDurationMs.coerceAtLeast(1L)
    val pos = state.playbackPositionMs.coerceIn(0L, dur)
    val progress = pos.toFloat() / dur.toFloat()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Ouvir e Comparar",
                subtitle = "Forma de onda real da música importada com troca A/B sincronizada entre stems."
            )
        }
        item {
            StudioCardContainer {
                WaveformBarPreview(
                    bars = state.waveformBars,
                    progress = progress,
                    isConverted = state.activeStem == StemTrack.CONVERTED || state.activeStem == StemTrack.VOCAL_CONVERTED,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                )
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = progress,
                    onValueChange = { onSeek((it * dur).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = StudioVioletLight, activeTrackColor = StudioViolet)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(AudioUriHelper.formatDuration(pos), color = StudioTextSecondary, fontSize = 12.sp)
                    Text(state.activeStem.label, color = StudioVioletLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(AudioUriHelper.formatDuration(dur), color = StudioTextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(StudioViolet)
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Reproduzir / Pausar",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StemButton(StemTrack.ORIGINAL, state.activeStem == StemTrack.ORIGINAL, state.importedSong != null, Modifier.weight(1f)) {
                    onSwitchStem(StemTrack.ORIGINAL)
                }
                StemButton(StemTrack.CONVERTED, state.activeStem == StemTrack.CONVERTED, state.downloadedStems.containsKey(StemTrack.CONVERTED), Modifier.weight(1f)) {
                    onSwitchStem(StemTrack.CONVERTED)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StemButton(StemTrack.INSTRUMENTAL, state.activeStem == StemTrack.INSTRUMENTAL, state.downloadedStems.containsKey(StemTrack.INSTRUMENTAL), Modifier.weight(1f)) {
                    onSwitchStem(StemTrack.INSTRUMENTAL)
                }
                StemButton(StemTrack.VOCAL_CONVERTED, state.activeStem == StemTrack.VOCAL_CONVERTED, state.downloadedStems.containsKey(StemTrack.VOCAL_CONVERTED), Modifier.weight(1f)) {
                    onSwitchStem(StemTrack.VOCAL_CONVERTED)
                }
            }
        }
        state.activeJob?.metrics?.get("instrumental_preservation_corr")?.let { corr ->
            item {
                StudioCardContainer {
                    SummaryRow("Fidelidade do instrumental", "%.4f".format(corr))
                    state.activeJob.metrics["peak_after_dbfs"]?.let { peak ->
                        Spacer(Modifier.height(6.dp))
                        SummaryRow("Pico final (sem clipping)", "%.2f dBFS".format(peak))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportTab(
    state: MainUiState,
    onExportMp3: () -> Unit,
    onExportWav24: () -> Unit,
    onExportWav16: () -> Unit,
    onExportLocalRecording: () -> Unit
) {
    val completed = state.activeJob?.status == "completed"
    val hasLocalRec = state.localVoices.any { it.samples.isNotEmpty() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Exportar Resultado",
                subtitle = "Salve diretamente na pasta Music/VozMusica do aparelho com qualidade máxima."
            )
        }
        item {
            ExportOptionCard(
                title = "MP3 • 320 kbps CBR",
                subtitle = "Máxima qualidade MP3 (LAME). Ideal para compartilhar e ouvir em qualquer lugar.",
                enabled = completed && !state.isExporting,
                primary = true,
                onClick = onExportMp3
            )
        }
        item {
            ExportOptionCard(
                title = "WAV • 24-bit Lossless",
                subtitle = "Qualidade de estúdio sem compressão (44.1 kHz / 24-bit PCM).",
                enabled = completed && !state.isExporting,
                primary = false,
                onClick = onExportWav24
            )
        }
        item {
            ExportOptionCard(
                title = "WAV • 16-bit CD Quality",
                subtitle = "PCM sem perdas compatível com todos os players e editores.",
                enabled = completed && !state.isExporting,
                primary = false,
                onClick = onExportWav16
            )
        }
        if (hasLocalRec) {
            item {
                ExportOptionCard(
                    title = "Minha Última Gravação (WAV Offline)",
                    subtitle = "Salva a amostra gravada localmente no microfone em Music/VozMusica.",
                    enabled = !state.isExporting,
                    primary = false,
                    onClick = onExportLocalRecording
                )
            }
        }
        state.lastExportMessage?.let { msg ->
            item { BannerCard(text = msg, accent = StudioEmerald, onDismiss = {}) }
        }
    }
}

@Composable
private fun ExportOptionCard(
    title: String,
    subtitle: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit
) {
    StudioCardContainer {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(title, color = StudioTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = StudioTextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = if (primary) StudioViolet else StudioBorder),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Salvar no Dispositivo")
            }
        }
    }
}

@Composable
private fun StemButton(
    track: StemTrack,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(46.dp)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = when {
            selected -> StudioViolet
            enabled -> StudioCard
            else -> StudioCard.copy(alpha = 0.45f)
        },
        border = BorderStroke(1.dp, if (selected) StudioVioletLight else StudioBorder)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = track.label,
                color = if (enabled) StudioTextPrimary else StudioTextSecondary.copy(alpha = 0.5f),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

@Composable
private fun WaveformBarPreview(
    bars: List<Float>,
    progress: Float,
    isConverted: Boolean,
    modifier: Modifier = Modifier
) {
    val activeColor = if (isConverted) StudioVioletLight else StudioAmber
    Canvas(modifier = modifier) {
        val barCount = if (bars.isNotEmpty()) bars.size else 52
        val gap = 4f
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(1f)
        for (i in 0 until barCount) {
            val normAmp = if (bars.isNotEmpty()) {
                bars[i].coerceIn(0.08f, 1.0f)
            } else {
                0.22f + 0.55f * abs(sin(i * 0.42)).toFloat()
            }
            val barH = size.height * normAmp
            val x = i * (barWidth + gap)
            val y = (size.height - barH) / 2f
            val passed = (i.toFloat() / barCount) <= progress
            drawRoundRect(
                color = if (passed) activeColor else Color(0xFF2D354C),
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(4f, 4f)
            )
        }
    }
}

@Composable
private fun LabeledSlider(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = StudioTextPrimary, fontSize = 13.sp)
            Text(valueLabel, color = StudioVioletLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(thumbColor = StudioVioletLight, activeTrackColor = StudioViolet)
        )
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = StudioTextSecondary, fontSize = 13.sp)
        Text(value, color = StudioTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)) {
        Text(title, color = StudioTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = StudioTextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun StudioCardContainer(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = StudioCard),
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Box(modifier = Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun BannerCard(text: String, accent: Color, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss),
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Text(text = text, color = StudioTextPrimary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

@Composable
private fun ServerConfigDialog(
    currentUrl: String,
    currentApiKey: String,
    deviceSummary: String,
    localModelsSummary: String,
    missingComponents: List<String>,
    onOpenColab: () -> Unit,
    onImportOnnx: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onRefresh: () -> Unit
) {
    var url by remember { mutableStateOf(currentUrl) }
    var key by remember { mutableStateOf(currentApiKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioSurface,
        title = { Text("Motor de IA (Local / Nuvem)", color = StudioTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(deviceSummary, color = StudioTextSecondary, fontSize = 12.sp)
                Text(localModelsSummary, color = StudioAmber, fontSize = 11.sp)
                OutlinedButton(onClick = onOpenColab, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Abrir GPU Grátis (Colab)")
                }
                OutlinedButton(onClick = onImportOnnx, modifier = Modifier.fillMaxWidth()) {
                    Text("Importar modelo .onnx local")
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL do Servidor GPU / Colab") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API Key (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (missingComponents.isNotEmpty()) {
                    Text(
                        text = "Pendentes no servidor:\n• " + missingComponents.joinToString("\n• "),
                        color = StudioAmber,
                        fontSize = 11.sp
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { onRefresh(); onDismiss() }) { Text("Testar") }
        },
        confirmButton = {
            Button(onClick = { onSave(url, key) }) { Text("Salvar") }
        }
    )
}
