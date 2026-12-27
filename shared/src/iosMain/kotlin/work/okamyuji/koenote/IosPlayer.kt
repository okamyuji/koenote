@file:OptIn(ExperimentalForeignApi::class)

package work.okamyuji.koenote

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.Foundation.NSURL

private const val UPDATE_MS = 500L

class IosPlayer(private val scope: CoroutineScope) : Player {
    private val current = MutableStateFlow<Long?>(null)
    private var job: Job? = null

    override val position: StateFlow<Long?> = current.asStateFlow()

    override fun play(path: String, fromMs: Long) {
        job?.cancel()
        job = scope.launch(Dispatchers.Main) {
            AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, null)
            AVAudioSession.sharedInstance().setActive(true, null)
            val player = AVAudioPlayer(NSURL.fileURLWithPath(path), null)
            try {
                player.currentTime = fromMs / 1000.0
                player.play()
                while (player.playing) {
                    current.value = (player.currentTime * 1000).toLong()
                    delay(UPDATE_MS)
                }
            } finally {
                player.stop()
                current.value = null
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }
}
