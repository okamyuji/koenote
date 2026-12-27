package work.okamyuji.koenote

import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val UPDATE_MS = 500L

class AndroidPlayer : Player {
    private val current = MutableStateFlow<Long?>(null)
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    override val position: StateFlow<Long?> = current.asStateFlow()

    override fun play(path: String, fromMs: Long) {
        stop()
        player = MediaPlayer().apply {
            setDataSource(path)
            setOnCompletionListener { this@AndroidPlayer.stop() }
            prepare()
            seekTo(fromMs, MediaPlayer.SEEK_CLOSEST)
            start()
        }
        update()
    }

    private fun update() {
        val playing = player ?: return
        current.value = playing.currentPosition.toLong()
        handler.postDelayed(::update, UPDATE_MS)
    }

    override fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        current.value = null
    }
}
