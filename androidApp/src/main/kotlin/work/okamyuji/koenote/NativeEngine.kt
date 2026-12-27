package work.okamyuji.koenote

import work.okamyuji.koenote.core.ModelFiles
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.SpeechEngine
import work.okamyuji.koenote.core.Token

internal object NativeBridge {
    init {
        System.loadLibrary("koenote")
    }

    external fun create(strings: Array<String>, numbers: IntArray, threshold: Float, wordScore: Float): Long

    external fun destroy(handle: Long)

    external fun isSpeech(handle: Long, window: FloatArray): Boolean

    external fun transcribe(handle: Long, pcm: FloatArray, times: Array<FloatArray?>): ByteArray?

    external fun punctuate(handle: Long, text: CharArray): ByteArray?

    external fun feedSpeakers(handle: Long, pcm: FloatArray)

    external fun finishSpeakers(handle: Long)

    external fun nextSpeakers(handle: Long): ByteArray?
}

class NativeEngine(files: ModelFiles, words: List<String> = emptyList()) : SpeechEngine {
    private val handle = NativeBridge.create(
        arrayOf(
            files.config.type,
            files.asr("encoder"),
            files.asr("decoder"),
            files.asr("joiner"),
            files.asr("model"),
            files.asr("tokens"),
            files.vadModel,
            files.diarizationModel,
            files.punctuationModel,
            files.punctuationVocab,
            words.joinToString("/"),
        ),
        intArrayOf(files.config.featureDim, files.config.threads, files.diarization.threads, files.diarization.chunkMs),
        files.config.chunk.speechThreshold.toFloat(),
        files.config.wordScore.toFloat(),
    )

    override fun isSpeech(window: FloatArray) = NativeBridge.isSpeech(handle, window)

    override fun transcribe(pcm: FloatArray): List<Token> {
        val times = arrayOfNulls<FloatArray>(1)
        val joined = checkNotNull(NativeBridge.transcribe(handle, pcm, times)) { "音声を文字にできませんでした" }
        val words = joined.decodeToString().split('\u0000')
        return times[0]!!.mapIndexed { index, seconds -> Token(words[index], (seconds * SAMPLE_RATE).toLong()) }
    }

    override fun punctuate(text: CharArray): ByteArray =
        checkNotNull(NativeBridge.punctuate(handle, text)) { "句読点を付けられませんでした" }

    override fun feedSpeakers(pcm: FloatArray) = NativeBridge.feedSpeakers(handle, pcm)

    override fun finishSpeakers() = NativeBridge.finishSpeakers(handle)

    override fun nextSpeakers(): ByteArray? = NativeBridge.nextSpeakers(handle)

    override fun close() = NativeBridge.destroy(handle)
}
