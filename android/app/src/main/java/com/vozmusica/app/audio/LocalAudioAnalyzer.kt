package com.vozmusica.app.audio

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class LocalAudioQcResult(
    val durationSec: Double,
    val sampleRate: Int,
    val rmsDbfs: Double,
    val peakDbfs: Double,
    val clippingRatio: Double,
    val snrDb: Double,
    val medianF0Hz: Double,
    val minF0Hz: Double,
    val maxF0Hz: Double,
    val vocalRangeLabel: String,
    val qualityOk: Boolean,
    val warnings: List<String>
)

/**
 * Análise acústica real executada 100% offline no dispositivo:
 * - Duração, RMS dBFS, pico dBFS, taxa de clipping e SNR estimado
 * - Extração real de pitch (F0) via algoritmo YIN para detectar extensão vocal (Hz e nota musical)
 * Compatível com Android 5.0 (API 21) até Android 16 (API 36).
 */
object LocalAudioAnalyzer {

    private const val EPS = 1e-12
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun analyzeWavFile(file: File): LocalAudioQcResult {
        val (samples, sampleRate) = readPcm16MonoWav(file)
        if (samples.isEmpty()) {
            return LocalAudioQcResult(
                durationSec = 0.0,
                sampleRate = sampleRate,
                rmsDbfs = -60.0,
                peakDbfs = -60.0,
                clippingRatio = 0.0,
                snrDb = 0.0,
                medianF0Hz = 0.0,
                minF0Hz = 0.0,
                maxF0Hz = 0.0,
                vocalRangeLabel = "Indetectável",
                qualityOk = false,
                warnings = listOf("Arquivo WAV vazio ou formato não suportado.")
            )
        }

        val durationSec = samples.size.toDouble() / sampleRate.toDouble()
        var sumSq = 0.0
        var peak = 0f
        var clipped = 0
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
            if (a >= 0.99f) clipped++
            sumSq += s.toDouble() * s.toDouble()
        }

        val rms = sqrt(sumSq / samples.size + EPS)
        val rmsDbfs = 20.0 * log10(max(rms, EPS))
        val peakDbfs = 20.0 * log10(max(peak.toDouble(), EPS))
        val clippingRatio = clipped.toDouble() / samples.size.toDouble()
        val snrDb = estimateSnrDb(samples, sampleRate)

        val f0Values = estimateF0ContourYin(samples, sampleRate)
        val sortedF0 = f0Values.sorted()
        val medianF0 = if (sortedF0.isNotEmpty()) sortedF0[sortedF0.size / 2] else 0.0
        val minF0 = if (sortedF0.size >= 5) sortedF0[(sortedF0.size * 0.1).toInt()] else (sortedF0.firstOrNull() ?: 0.0)
        val maxF0 = if (sortedF0.size >= 5) sortedF0[(sortedF0.size * 0.9).toInt().coerceAtMost(sortedF0.lastIndex)] else (sortedF0.lastOrNull() ?: 0.0)
        val rangeLabel = if (minF0 > 0.0 && maxF0 > 0.0) {
            "${hzToNoteName(minF0)} – ${hzToNoteName(maxF0)}"
        } else {
            "Não detectada"
        }

        val warnings = mutableListOf<String>()
        if (durationSec < 3.0) warnings.add("Gravação curta (< 3s). Grave frases mais longas para melhor timbre.")
        if (rmsDbfs < -34.0) warnings.add("Volume muito baixo. Aproxime-se do microfone.")
        if (clippingRatio > 0.005) warnings.add("Distorção detectada (clipping). Fale um pouco mais distante.")
        if (snrDb < 14.0) warnings.add("Ruído de fundo percebido. Grave em ambiente mais silencioso.")

        val ok = durationSec >= 2.0 && clippingRatio <= 0.02 && rmsDbfs >= -42.0
        return LocalAudioQcResult(
            durationSec = durationSec,
            sampleRate = sampleRate,
            rmsDbfs = rmsDbfs,
            peakDbfs = peakDbfs,
            clippingRatio = clippingRatio,
            snrDb = snrDb,
            medianF0Hz = medianF0,
            minF0Hz = minF0,
            maxF0Hz = maxF0,
            vocalRangeLabel = rangeLabel,
            qualityOk = ok,
            warnings = warnings
        )
    }

    fun hzToNoteName(hz: Double): String {
        if (hz <= 0.0) return "—"
        val midi = (69.0 + 12.0 * (ln(hz / 440.0) / ln(2.0))).roundToInt()
        val note = NOTE_NAMES[((midi % 12) + 12) % 12]
        val octave = (midi / 12) - 1
        return "$note$octave"
    }

    private fun estimateSnrDb(samples: FloatArray, sampleRate: Int): Double {
        val frameLen = max(1, (sampleRate * 0.025).toInt())
        val nFrames = samples.size / frameLen
        if (nFrames < 4) return 0.0
        val rmsList = DoubleArray(nFrames)
        for (i in 0 until nFrames) {
            val base = i * frameLen
            var sq = 0.0
            for (j in 0 until frameLen) {
                val v = samples[base + j].toDouble()
                sq += v * v
            }
            rmsList[i] = sqrt(sq / frameLen + EPS)
        }
        rmsList.sort()
        val noise = rmsList[(nFrames * 0.15).toInt().coerceIn(0, nFrames - 1)]
        val speech = rmsList[(nFrames * 0.90).toInt().coerceIn(0, nFrames - 1)]
        if (speech <= noise + EPS) return 0.0
        return 20.0 * log10(max(speech, EPS) / max(noise, EPS))
    }

    /**
     * Estimador YIN compacto e rápido para voz cantada/falada (80 Hz – 900 Hz).
     */
    fun estimateF0ContourYin(
        samples: FloatArray,
        sampleRate: Int,
        fmin: Double = 65.0,
        fmax: Double = 900.0,
        threshold: Double = 0.15
    ): List<Double> {
        val decimation = max(1, sampleRate / 11025)
        val effSr = sampleRate.toDouble() / decimation
        val downLen = samples.size / decimation
        val down = FloatArray(downLen) { idx -> samples[idx * decimation] }

        val tauMin = max(2, (effSr / fmax).toInt())
        val tauMax = (effSr / fmin).toInt()
        val winLen = max(tauMax * 2, 512)
        val hop = max(1, (effSr * 0.02).toInt())
        if (downLen < winLen) return emptyList()

        // Limita a ~200 quadros distribuídos para execução rápida em qualquer celular
        val totalFrames = (downLen - winLen) / hop + 1
        val stride = max(1, totalFrames / 200)
        val diff = DoubleArray(tauMax + 1)
        val cmndf = DoubleArray(tauMax + 1)
        val f0List = mutableListOf<Double>()

        var frameIdx = 0
        while (frameIdx < totalFrames) {
            val start = frameIdx * hop
            var energy = 0.0
            for (i in 0 until winLen) {
                val v = down[start + i].toDouble()
                energy += v * v
            }
            if (sqrt(energy / winLen) >= 0.015) {
                diff[0] = 0.0
                for (tau in 1..tauMax) {
                    var sum = 0.0
                    val limit = winLen - tau
                    var i = 0
                    while (i < limit) {
                        val d = down[start + i].toDouble() - down[start + i + tau].toDouble()
                        sum += d * d
                        i += 2 // subamostragem no loop interno para agilidade
                    }
                    diff[tau] = sum
                }
                cmndf[0] = 1.0
                var runningSum = 0.0
                for (tau in 1..tauMax) {
                    runningSum += diff[tau]
                    cmndf[tau] = if (runningSum > EPS) diff[tau] * tau / runningSum else 1.0
                }
                var bestTau = -1
                for (tau in tauMin until tauMax) {
                    if (cmndf[tau] < threshold) {
                        var t = tau
                        while (t + 1 < tauMax && cmndf[t + 1] < cmndf[t]) t++
                        bestTau = t
                        break
                    }
                }
                if (bestTau in 1 until tauMax) {
                    val s0 = cmndf[bestTau - 1]
                    val s1 = cmndf[bestTau]
                    val s2 = cmndf[bestTau + 1]
                    val denom = s0 - 2.0 * s1 + s2
                    val delta = if (abs(denom) > EPS) (0.5 * (s0 - s2) / denom).coerceIn(-0.5, 0.5) else 0.0
                    val freq = effSr / (bestTau + delta)
                    if (freq in fmin..fmax) {
                        f0List.add(freq)
                    }
                }
            }
            frameIdx += stride
        }
        return f0List
    }

    private fun readPcm16MonoWav(file: File): Pair<FloatArray, Int> {
        if (!file.exists() || file.length() < 44L) return FloatArray(0) to 44100
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(44)
                raf.readFully(header)
                val riff = String(header, 0, 4)
                val wave = String(header, 8, 4)
                if (riff != "RIFF" || wave != "WAVE") return FloatArray(0) to 44100

                val channels = readShortLE(header, 22).toInt().coerceAtLeast(1)
                val sampleRate = readIntLE(header, 24).coerceAtLeast(8000)
                val bitsPerSample = readShortLE(header, 34).toInt()
                if (bitsPerSample != 16) return FloatArray(0) to sampleRate

                val dataBytesLen = (raf.length() - 44L).coerceAtLeast(0L).toInt()
                // Lê no máximo os primeiros 30 segundos (~2.6 MB em mono 44.1 kHz) para análise rápida
                val maxBytes = min(dataBytesLen, sampleRate * channels * 2 * 30)
                val raw = ByteArray(maxBytes)
                raf.readFully(raw)

                val totalFrames = maxBytes / (2 * channels)
                val out = FloatArray(totalFrames)
                var pos = 0
                for (i in 0 until totalFrames) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        val lo = raw[pos].toInt() and 0xFF
                        val hi = raw[pos + 1].toInt()
                        val s = ((hi shl 8) or lo).toShort().toFloat() / 32768f
                        sum += s
                        pos += 2
                    }
                    out[i] = sum / channels
                }
                out to sampleRate
            }
        }.getOrDefault(FloatArray(0) to 44100)
    }

    private fun readIntLE(buf: ByteArray, offset: Int): Int =
        (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16) or
            ((buf[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLE(buf: ByteArray, offset: Int): Short =
        ((buf[offset].toInt() and 0xFF) or ((buf[offset + 1].toInt() and 0xFF) shl 8)).toShort()
}
