package com.vozmusica.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Extrai a forma de onda (envelope real de amplitudes normalizadas) diretamente do arquivo de áudio
 * usando MediaExtractor + MediaCodec nativo do Android (API 21+).
 */
object WaveformExtractor {

    suspend fun extract(
        context: Context,
        uri: Uri,
        barCount: Int = 60
    ): List<Float> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return@withContext emptyList()

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext emptyList()
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                0L
            }
            extractor.selectTrack(audioTrack)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val peaks = FloatArray(barCount)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxSamplesRead = 2500
            var chunkCounter = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    size,
                                    extractor.sampleTime,
                                    0
                                )
                                // Salta um trecho proporcional em faixas longas para extrair rápido
                                if (durationUs > 20_000_000L) {
                                    val step = durationUs / 350L
                                    extractor.seekTo(
                                        extractor.sampleTime + step,
                                        MediaExtractor.SEEK_TO_CLOSEST_SYNC
                                    )
                                } else {
                                    extractor.advance()
                                }
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.asShortBuffer()
                        var maxAmp = 0f
                        val count = shortBuf.remaining()
                        val stride = max(1, count / 64)
                        var i = 0
                        while (i < count) {
                            val a = abs(shortBuf.get(i).toFloat() / 32768f)
                            if (a > maxAmp) maxAmp = a
                            i += stride
                        }
                        val barIdx = if (durationUs > 0L) {
                            ((info.presentationTimeUs.toDouble() / durationUs.toDouble()) * (barCount - 1))
                                .toInt()
                                .coerceIn(0, barCount - 1)
                        } else {
                            (chunkCounter % barCount)
                        }
                        if (maxAmp > peaks[barIdx]) peaks[barIdx] = maxAmp
                        chunkCounter++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || chunkCounter >= maxSamplesRead) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    outputDone = true
                }
            }

            val globalMax = peaks.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
            peaks.map { (it / globalMax).coerceIn(0.08f, 1.0f) }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
