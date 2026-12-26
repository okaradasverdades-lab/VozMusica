package com.vozmusica.app

import com.vozmusica.app.audio.AudioUriHelper
import com.vozmusica.app.audio.LocalAudioAnalyzer
import com.vozmusica.app.audio.WavRecorder
import com.vozmusica.app.data.remote.ApiClientFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin

class VozMusicaUnitTest {

    @Test
    fun apiUrlNormalizationWorks() {
        assertEquals("http://192.168.0.10:8000/", ApiClientFactory.normalizeBaseUrl("192.168.0.10:8000"))
        assertEquals("https://api.vozmusica.app/", ApiClientFactory.normalizeBaseUrl("https://api.vozmusica.app"))
        assertEquals("http://10.0.2.2:8000/", ApiClientFactory.normalizeBaseUrl(""))
    }

    @Test
    fun durationFormattingIsAccurate() {
        assertEquals("0:00", AudioUriHelper.formatDuration(0L))
        assertEquals("3:45", AudioUriHelper.formatDuration(225_000L))
    }

    @Test
    fun noteConversionAndYinF0WorkAccurately() {
        assertEquals("A4", LocalAudioAnalyzer.hzToNoteName(440.0))
        assertEquals("A3", LocalAudioAnalyzer.hzToNoteName(220.0))

        val sr = 44100
        val durSec = 1.0
        val samples = FloatArray((sr * durSec).toInt()) { i ->
            (0.5 * sin(2.0 * PI * 220.0 * i / sr)).toFloat()
        }
        val f0 = LocalAudioAnalyzer.estimateF0ContourYin(samples, sr)
        assertTrue("Esperava frames voiced detectados", f0.isNotEmpty())
        val median = f0.sorted()[f0.size / 2]
        assertTrue("Esperava ~220 Hz, obtido $median", kotlin.math.abs(median - 220.0) < 8.0)
    }

    @Test
    fun wavHeaderHasValidRiffSignature() {
        val temp = File.createTempFile("wav_header_test", ".wav")
        try {
            RandomAccessFile(temp, "rw").use { raf ->
                raf.write(ByteArray(44 + 88200))
                WavRecorder.writeWavHeader(raf, 88200L, 44100, 1, 16)
                raf.seek(0)
                val header = ByteArray(44)
                raf.readFully(header)
                assertEquals("RIFF", String(header, 0, 4))
                assertEquals("WAVE", String(header, 8, 4))
                assertEquals("fmt ", String(header, 12, 4))
                assertEquals("data", String(header, 36, 4))
                assertTrue(temp.length() == 44L + 88200L)
            }
        } finally {
            temp.delete()
        }
    }
}
