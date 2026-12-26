package com.vozmusica.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vozmusica.app.ui.MainViewModel
import com.vozmusica.app.ui.VozMusicaScreen
import com.vozmusica.app.ui.theme.VozMusicaTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            VozMusicaTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.state.collectAsState()

                val songPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) vm.onSongSelected(uri)
                }

                val voiceSamplePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) vm.onVoiceSamplePicked(uri)
                }

                val voiceModelPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) vm.onVoiceModelPicked(uri)
                }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) vm.toggleRecording()
                }

                val storagePermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { _ ->
                    // MediaStore no API 29+ não requer permissão; API <= 28 já foi solicitada.
                }

                VozMusicaScreen(
                    state = state,
                    onSelectTab = vm::selectTab,
                    onPickSong = {
                        songPicker.launch(arrayOf("audio/*"))
                    },
                    onCreateVoice = vm::createVoiceProfile,
                    onSelectVoice = vm::selectVoice,
                    onToggleRecord = {
                        val hasMic = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            vm.toggleRecording()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onPickVoiceSample = {
                        voiceSamplePicker.launch(arrayOf("audio/*"))
                    },
                    onPickVoiceModel = {
                        voiceModelPicker.launch(arrayOf("*/*"))
                    },
                    onPitchChange = vm::setPitchShift,
                    onIndexRateChange = vm::setIndexRate,
                    onRmsMixChange = vm::setRmsMixRate,
                    onProtectChange = vm::setProtectVoiceless,
                    onReverbChange = vm::setPreserveReverb,
                    onStartConversion = vm::startConversion,
                    onCancelConversion = vm::cancelActiveJob,
                    onSwitchStem = vm::switchStem,
                    onTogglePlay = vm::togglePlayPause,
                    onSeek = vm::seekTo,
                    onExportMp3 = {
                        ensureLegacyWritePermission { storagePermissionLauncher.launch(it) }
                        vm.exportResult("mp3_320", "mp3", "audio/mpeg", "MP3 320 kbps")
                    },
                    onExportWav24 = {
                        ensureLegacyWritePermission { storagePermissionLauncher.launch(it) }
                        vm.exportResult("wav_24", "wav", "audio/wav", "WAV 24-bit")
                    },
                    onExportWav16 = {
                        ensureLegacyWritePermission { storagePermissionLauncher.launch(it) }
                        vm.exportResult("wav_16", "wav", "audio/wav", "WAV 16-bit")
                    },
                    onSaveServerConfig = vm::updateServerConfig,
                    onRefreshServer = vm::refreshServerStatus,
                    onDismissMessages = vm::clearMessages
                )
            }
        }
    }

    private fun ensureLegacyWritePermission(request: (String) -> Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                request(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
}
