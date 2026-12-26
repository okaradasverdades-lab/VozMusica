package com.vozmusica.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class RecordingTelemetry(
    val isRecording: Boolean = false,
    val elapsedSec: Double = 0.0,
    val normalizedLevel: Float = 0f,
    val rmsDbfs: Double = -60.0,
    val isClipping: Boolean = false
)

/**
 * Gravador vocal real em PCM 44.1 kHz / 16-bit mono salvo diretamente em WAV sem perdas.
 * Compatível com Android 5.0 (API 21) até Android 16 (API 36).
 */
class WavRecorder {
    private val sampleRate = 44100
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private var audioRecord: AudioRecord? = null
    @Volatile private var recording = false
    private var outputFile: File? = null

    private val _telemetry = MutableStateFlow(RecordingTelemetry())
    val telemetry: StateFlow<RecordingTelemetry> = _telemetry.asStateFlow()

    @SuppressLint("MissingPermission")
    suspend fun start(targetFile: File) = withContext(Dispatchers.IO) {
        if (recording) return@withContext
        targetFile.parentFile?.mkdirs()
        outputFile = targetFile

        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        val bufferSize = maxOf(minBuf * 2, 8192)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            audioFormat,
            bufferSize
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            "Não foi possível inicializar o microfone."
        }

        audioRecord = recorder
        recording = true
        val startMs = System.currentTimeMillis()
        var totalDataBytes = 0L

        RandomAccessFile(targetFile, "rw").use { raf ->
            raf.setLength(0L)
            // Reserva cabeçalho RIFF/WAVE de 44 bytes
            raf.write(ByteArray(44))

            val pcmBuffer = ByteArray(bufferSize)
            recorder.startRecording()

            while (recording) {
                val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                if (read > 0) {
                    raf.write(pcmBuffer, 0, read)
                    totalDataBytes += read

                    var sumSq = 0.0
                    var peak = 0
                    val sampleCount = read / 2
                    var i = 0
                    while (i + 1 < read) {
                        val lo = pcmBuffer[i].toInt() and 0xFF
                        val hi = pcmBuffer[i + 1].toInt()
                        val sample = (hi shl 8) or lo
                        val absSample = abs(sample)
                        if (absSample > peak) peak = absSample
                        val norm = sample / 32768.0
                        sumSq += norm * norm
                        i += 2
                    }
                    val rms = if (sampleCount > 0) sqrt(sumSq / sampleCount) else 0.0
                    val dbfs = 20.0 * log10(maxOf(rms, 1e-6))
                    val normLevel = ((dbfs + 55.0) / 55.0).coerceIn(0.0, 1.0).toFloat()
                    val elapsed = (System.currentTimeMillis() - startMs) / 1000.0

                    _telemetry.value = RecordingTelemetry(
                        isRecording = true,
                        elapsedSec = elapsed,
                        normalizedLevel = normLevel,
                        rmsDbfs = dbfs,
                        isClipping = peak >= 32400
                    )
                }
            }

            try {
                recorder.stop()
            } catch (_: IllegalStateException) {
            }
            recorder.release()
            audioRecord = null

            // Escreve cabeçalho WAV definitivo
            writeWavHeader(raf, totalDataBytes, sampleRate, 1, 16)
        }

        _telemetry.value = _telemetry.value.copy(isRecording = false, normalizedLevel = 0f)
    }

    fun stop(): File? {
        recording = false
        return outputFile
    }

    companion object {
        fun writeWavHeader(
            raf: RandomAccessFile,
            totalAudioLen: Long,
            sampleRate: Int,
            channels: Int,
            bitsPerSample: Int
        ) {
            val totalDataLen = totalAudioLen + 36
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8

            val header = ByteArray(44)
            header[0] = 'R'.code.toByte()
            header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte()
            header[3] = 'F'.code.toByte()
            writeIntLE(header, 4, totalDataLen.toInt())
            header[8] = 'W'.code.toByte()
            header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte()
            header[11] = 'E'.code.toByte()
            header[12] = 'f'.code.toByte()
            header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte()
            header[15] = ' '.code.toByte()
            writeIntLE(header, 16, 16) // PCM chunk size
            writeShortLE(header, 20, 1) // AudioFormat = PCM
            writeShortLE(header, 22, channels.toShort())
            writeIntLE(header, 24, sampleRate)
            writeIntLE(header, 28, byteRate)
            writeShortLE(header, 32, blockAlign.toShort())
            writeShortLE(header, 34, bitsPerSample.toShort())
            header[36] = 'd'.code.toByte()
            header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte()
            header[39] = 'a'.code.toByte()
            writeIntLE(header, 40, totalAudioLen.toInt())

            raf.seek(0)
            raf.write(header, 0, 44)
        }

        private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
            buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
            buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }

        private fun writeShortLE(buf: ByteArray, offset: Int, value: Short) {
            buf[offset] = (value.toInt() and 0xFF).toByte()
            buf[offset + 1] = ((value.toInt() shr 8) and 0xFF).toByte()
        }
    }
}
