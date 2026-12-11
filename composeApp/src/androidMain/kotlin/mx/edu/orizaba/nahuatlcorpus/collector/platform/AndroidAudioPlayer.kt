package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Plays a take file with MediaPlayer; [positionMs] ticks every 50 ms and returns to null at the end. */
class AndroidAudioPlayer(private val scope: CoroutineScope) : AudioPlayer {
    private val position = MutableStateFlow<Long?>(null)
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var paused = false

    override val positionMs: StateFlow<Long?> = position.asStateFlow()

    override suspend fun play(filePath: String) {
        stop()
        val media = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            setDataSource(filePath)
        }
        player = media
        val prepared = suspendCancellableCoroutine { continuation ->
            media.setOnPreparedListener { if (continuation.isActive) continuation.resume(true) }
            media.setOnErrorListener { _, _, _ -> if (continuation.isActive) continuation.resume(false); true }
            media.prepareAsync()
        }
        if (!prepared || player !== media) {
            if (player === media) stop()
            return
        }
        media.setOnCompletionListener { if (player === it) stop() }
        media.start()
        position.value = 0
        track(media)
    }

    override fun pause(): Boolean {
        val media = player ?: return false
        if (position.value == null || paused || runCatching { media.pause() }.isFailure) return false
        ticker?.cancel()
        ticker = null
        paused = true
        return true
    }

    override fun resume(): Boolean {
        val media = player ?: return false
        if (!paused || runCatching { media.start() }.isFailure) return false
        paused = false
        track(media)
        return true
    }

    private fun track(media: MediaPlayer) {
        ticker = scope.launch(Dispatchers.Main) {
            while (player === media) {
                position.value = runCatching { media.currentPosition.toLong() }.getOrNull()
                delay(50)
            }
        }
    }

    override fun stop() {
        ticker?.cancel()
        ticker = null
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        paused = false
        position.value = null
    }
}
