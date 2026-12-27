package work.okamyuji.koenote.core

const val WINDOW_SAMPLES = 512
private const val LEAD_SAMPLES = 4800
private const val TAIL_SAMPLES = 1600

/** 録音の先頭からの標本数で表す区間。[end]は含まない。[continues]は、話の途中で切ったことを表す */
data class SampleRange(val start: Long, val end: Long, val continues: Boolean = false)

/**
 * 発話の区間を切り出す。無音で区切り、長く続く話は後ろの静かな所で切る。
 * 音声そのものは持たず、上限時に切る位置を選ぶための音量だけを覚える。
 */
class Chunker(config: ChunkConfig, origin: Long) {
    private val maxSamples = samplesOf(config.maxSeconds)
    private val silenceSamples = samplesOf(config.silenceSeconds)
    private val searchWindows = (samplesOf(config.searchSeconds) / WINDOW_SAMPLES).toInt()
    private val energies = ArrayDeque<Double>()
    private var position = origin
    private var previousEnd = origin
    private var start: Long? = null
    private var speechEnd = origin

    fun accept(window: FloatArray, speech: Boolean): SampleRange? {
        remember(window)
        val windowStart = position
        position += WINDOW_SAMPLES
        if (speech) {
            start = start ?: maxOf(previousEnd, windowStart - LEAD_SAMPLES)
            speechEnd = position
        }
        val from = start ?: return null
        return when {
            position - speechEnd > silenceSamples -> emit(from, minOf(position, speechEnd + TAIL_SAMPLES), next = null)
            position - from >= maxSamples -> quietest().let { emit(from, it, next = it) }
            else -> null
        }
    }

    fun finish(): SampleRange? = start?.let { emit(it, position, next = null) }

    private fun emit(from: Long, to: Long, next: Long?): SampleRange {
        previousEnd = to
        start = next
        return SampleRange(from, to, continues = next != null)
    }

    private fun remember(window: FloatArray) {
        energies.addLast(window.sumOf { (it * it).toDouble() })
        if (energies.size > searchWindows) energies.removeFirst()
    }

    /** 連続する3つの窓の音量の和が最も小さい所の中央 */
    private fun quietest(): Long {
        val sums = energies.windowed(3) { it.sum() }
        val center = sums.indexOf(sums.min()) + 1
        return position - (energies.size - center).toLong() * WINDOW_SAMPLES + WINDOW_SAMPLES / 2
    }

    private fun samplesOf(seconds: Double) = (seconds * SAMPLE_RATE).toLong()
}
