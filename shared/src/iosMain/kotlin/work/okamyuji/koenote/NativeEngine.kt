@file:OptIn(ExperimentalForeignApi::class)

package work.okamyuji.koenote

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKStringFromUtf8
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import work.okamyuji.koenote.core.ModelFiles
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.SpeechEngine
import work.okamyuji.koenote.core.Token
import work.okamyuji.koenote.native.kn_config
import work.okamyuji.koenote.native.kn_create
import work.okamyuji.koenote.native.kn_destroy
import work.okamyuji.koenote.native.kn_feed_speakers
import work.okamyuji.koenote.native.kn_finish_speakers
import work.okamyuji.koenote.native.kn_is_speech
import work.okamyuji.koenote.native.kn_next_speakers
import work.okamyuji.koenote.native.kn_punctuate
import work.okamyuji.koenote.native.kn_speakers
import work.okamyuji.koenote.native.kn_text
import work.okamyuji.koenote.native.kn_transcribe

private const val ERROR_BYTES = 512

class NativeEngine(files: ModelFiles, words: List<String> = emptyList()) : SpeechEngine {
    private val engine = memScoped {
        val error = allocArray<ByteVar>(ERROR_BYTES)
        val config = alloc<kn_config> {
            type = files.config.type.cstr.ptr
            encoder = files.asr("encoder").cstr.ptr
            decoder = files.asr("decoder").cstr.ptr
            joiner = files.asr("joiner").cstr.ptr
            model = files.asr("model").cstr.ptr
            tokens = files.asr("tokens").cstr.ptr
            vad = files.vadModel.cstr.ptr
            diarization = files.diarizationModel.cstr.ptr
            punctuation = files.punctuationModel.cstr.ptr
            punctuation_vocab = files.punctuationVocab.cstr.ptr
            this.words = words.joinToString("/").cstr.ptr
            word_score = files.config.wordScore.toFloat()
            feature_dim = files.config.featureDim
            threads = files.config.threads
            diarization_threads = files.diarization.threads
            diarization_chunk_ms = files.diarization.chunkMs
            speech_threshold = files.config.chunk.speechThreshold.toFloat()
        }
        checkNotNull(kn_create(config.ptr, error, ERROR_BYTES)) { error.toKStringFromUtf8() }
    }

    override fun isSpeech(window: FloatArray) = kn_is_speech(engine, window.refTo(0)) != 0

    override fun transcribe(pcm: FloatArray): List<Token> = memScoped {
        val text = alloc<kn_text>()
        check(kn_transcribe(engine, pcm.refTo(0), pcm.size, text.ptr) == 1) { "音声を文字にできませんでした" }
        List(text.count) { index ->
            Token(text.tokens!![index]!!.toKStringFromUtf8(), (text.times!![index] * SAMPLE_RATE).toLong())
        }
    }

    override fun punctuate(text: CharArray): ByteArray {
        val marks = ByteArray(text.size)
        val done = text.usePinned { chars ->
            marks.usePinned { kn_punctuate(engine, chars.addressOf(0).reinterpret(), text.size, it.addressOf(0).reinterpret()) }
        }
        check(done == 1) { "句読点を付けられませんでした" }
        return marks
    }

    override fun feedSpeakers(pcm: FloatArray) = kn_feed_speakers(engine, pcm.refTo(0), pcm.size)

    override fun finishSpeakers() = kn_finish_speakers(engine)

    override fun nextSpeakers(): ByteArray? = memScoped {
        val speakers = alloc<kn_speakers>()
        val status = kn_next_speakers(engine, speakers.ptr)
        check(status >= 0) { "話者を分けられませんでした" }
        if (status == 1) speakers.masks!!.readBytes(speakers.frames) else null
    }

    override fun close() = kn_destroy(engine)
}
