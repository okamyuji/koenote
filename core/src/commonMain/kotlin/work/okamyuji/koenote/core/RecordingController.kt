package work.okamyuji.koenote.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

private const val MIN_FREE_BYTES = 500L * 1024 * 1024
private const val NO_SPACE = "空き容量が足りないため録音を止めました。500MB以上空けてください"

enum class RecordingStatus { Stopped, Recording, Interrupted, Transcribing }

/** [id]は録音中の録音、[transcribing]は文字にしている録音 */
data class RecordingState(
    val id: String? = null,
    val samples: Long = 0,
    val interrupted: Boolean = false,
    val transcribing: String? = null,
    val error: String? = null,
) {
    val status: RecordingStatus
        get() = when {
            id != null && interrupted -> RecordingStatus.Interrupted
            id != null -> RecordingStatus.Recording
            transcribing != null -> RecordingStatus.Transcribing
            else -> RecordingStatus.Stopped
        }
}

/** 16kHz、モノラル、16ビットの音声を届いた順に渡す。使えなければ[start]が例外を投げる */
interface Microphone {
    fun start(listener: Listener)

    /** 始めていないときや、すでに止めたときに呼んでもよい */
    fun stop()

    interface Listener {
        /** [samples]の先頭から[count]個が有効。呼び出しのあとは使い回される */
        fun onPcm(samples: ShortArray, count: Int)

        /** 電話などで中断するとtrue、再開するとfalse */
        fun onInterrupted(started: Boolean)
    }
}

/**
 * 録音の状態を画面の外で1つだけ持つ。画面が作り直されても録音は続く。
 * 文字起こしは録音中のものも前回の残りも1本の列に並べ、モデルを同時に2つ読み込まない。
 */
class RecordingController(
    private val store: RecordingStore,
    private val microphone: Microphone,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val freeBytes: () -> Long,
    private val newWorker: (String) -> TranscriptionWorker,
) {
    private sealed interface Event {
        class Pcm(val samples: ShortArray) : Event

        class Interrupted(val started: Boolean) : Event

        data object Stop : Event
    }

    private class Forwarder(private val channel: Channel<Event>) : Microphone.Listener {
        override fun onPcm(samples: ShortArray, count: Int) {
            channel.trySend(Event.Pcm(samples.copyOf(count)))
        }

        override fun onInterrupted(started: Boolean) {
            channel.trySend(Event.Interrupted(started))
        }
    }

    private class Live(val id: String) {
        val recording = MutableStateFlow(true)
    }

    private val current = MutableStateFlow(RecordingState())
    private val events = MutableStateFlow<Channel<Event>?>(null)
    private val workers = MutableStateFlow(emptyMap<String, TranscriptionWorker>())
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var live: Live? = null

    val state: StateFlow<RecordingState> = current.asStateFlow()

    init {
        scope.launch { for (signal in wake) transcribePending() }
    }

    fun start() {
        val channel = Channel<Event>(Channel.UNLIMITED)
        if (!events.compareAndSet(null, channel)) return
        scope.launch {
            try {
                record(channel)
            } finally {
                events.value = null
            }
        }
    }

    fun stop() {
        events.value?.trySend(Event.Stop)
    }

    /** 前回の終わりに残った録音を文字にする */
    fun resumePending() {
        current.update { it.copy(error = null) }
        wake.trySend(Unit)
    }

    /** 文字起こしを読み書きする窓口。同じ録音には必ず同じものを返す */
    fun open(id: String): TranscriptionWorker {
        workers.update { if (id in it) it else it + (id to newWorker(id)) }
        return workers.value.getValue(id)
    }

    /** 録音中か文字にしている間は消さずにfalseを返す */
    fun delete(id: String): Boolean {
        if (id == current.value.id || id == current.value.transcribing) return false
        workers.update { it - id }
        store.delete(id)
        return true
    }

    fun releaseMemory() {
        current.value.transcribing?.let { open(it).releaseEngine() }
    }

    private suspend fun record(channel: Channel<Event>) {
        val error = capture(channel)
        current.update { RecordingState(transcribing = it.transcribing, error = error ?: it.error) }
    }

    /** 止めるまで録音する。途中でやめたときは理由を返す */
    private suspend fun capture(channel: Channel<Event>): String? = try {
        if (freeBytes() < MIN_FREE_BYTES) {
            NO_SPACE
        } else {
            microphone.start(Forwarder(channel))
            save(channel)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "録音できませんでした: ${e.message}"
    } finally {
        microphone.stop()
    }

    private suspend fun save(channel: Channel<Event>): String? {
        // マイクを使えると分かってから作る。それまでの音声は列に溜まっている
        val session = Live(store.create(now(), modelId = "").id)
        live = session
        current.update { RecordingState(id = session.id, transcribing = it.transcribing) }
        try {
            return store.createAudio(session.id).use {
                // 音声のファイルがない録音は文字起こしの列に入らないので、作ってから知らせる
                wake.trySend(Unit)
                write(it, session.id, channel)
            }
        } finally {
            session.recording.value = false
            wake.trySend(Unit)
        }
    }

    private suspend fun write(writer: WavWriter, id: String, channel: Channel<Event>): String? {
        for (event in channel) {
            when (event) {
                is Event.Pcm -> {
                    writer.append(event.samples, event.samples.size)
                    current.update { it.copy(samples = writer.samples) }
                    if (freeBytes() < MIN_FREE_BYTES) return NO_SPACE
                }
                is Event.Interrupted -> {
                    val gaps = gapsOf(event, writer.samples)
                    open(id).edit { it.copy(gaps = it.gaps + gaps) }
                    current.update { it.copy(interrupted = event.started) }
                }
                Event.Stop -> return null
            }
        }
        return null
    }

    private fun gapsOf(event: Event.Interrupted, at: Long): List<Gap> =
        if (event.started) listOf(Gap(at, now())) else emptyList()

    private suspend fun transcribePending() {
        val failed = mutableSetOf<String>()
        while (true) {
            val pending = store.list().filter { !it.finished && it.id !in failed && store.hasAudio(it.id) }.map { it.id }
            // 残りがある間に一度でもnullにすると、Androidのサービスが止まる
            val next = pending.find { it == live?.id } ?: pending.lastOrNull()
            current.update { it.copy(transcribing = next) }
            if (next == null) return
            if (!transcribe(next)) failed += next
        }
    }

    private suspend fun transcribe(id: String): Boolean {
        val recording = live?.takeIf { it.id == id }?.recording ?: MutableStateFlow(false)
        return try {
            if (!recording.value) store.repairAudio(id)
            open(id).run(recording)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            current.update { it.copy(error = "文字起こしができませんでした: ${e.message}") }
            false
        }
    }
}
