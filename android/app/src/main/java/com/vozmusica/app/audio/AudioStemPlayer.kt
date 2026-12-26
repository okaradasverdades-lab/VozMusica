package com.vozmusica.app.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

enum class StemTrack(val label: String) {
    ORIGINAL("Original"),
    CONVERTED("Convertida"),
    INSTRUMENTAL("Instrumental"),
    VOCAL_CONVERTED("Voz Convertida")
}

/**
 * Player real baseado em Media3 ExoPlayer (API 21+) com troca A/B sincronizada
 * entre a música original, o resultado convertido, o instrumental isolado e o vocal convertido.
 */
class AudioStemPlayer(context: Context) {
    private val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private val trackUris = mutableMapOf<StemTrack, Uri>()
    var activeTrack: StemTrack = StemTrack.ORIGINAL
        private set

    fun setTrackUri(track: StemTrack, uri: Uri) {
        trackUris[track] = uri
    }

    fun hasTrack(track: StemTrack): Boolean = trackUris.containsKey(track)

    fun loadAndSwitch(track: StemTrack, keepPosition: Boolean = true, autoPlay: Boolean? = null) {
        val uri = trackUris[track] ?: return
        val prevPos = if (keepPosition) player.currentPosition else 0L
        val wasPlaying = autoPlay ?: player.isPlaying

        activeTrack = track
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        if (prevPos > 0L) {
            player.seekTo(prevPos)
        }
        player.playWhenReady = wasPlaying
    }

    fun play() {
        player.play()
    }

    fun pause() {
        player.pause()
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    val isPlaying: Boolean get() = player.isPlaying
    val currentPositionMs: Long get() = player.currentPosition.coerceAtLeast(0L)
    val durationMs: Long get() = player.duration.coerceAtLeast(0L)

    fun addListener(listener: Player.Listener) = player.addListener(listener)
    fun removeListener(listener: Player.Listener) = player.removeListener(listener)

    fun release() {
        player.release()
    }
}
