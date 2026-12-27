package work.okamyuji.koenote.core

/** 読み込めるようになったモデル */
class SpeechModel(val config: ModelConfig, val newEngine: () -> SpeechEngine)

/** 端末内の推論。1つの録音に1つ作り、同時に複数の処理から使わない */
interface SpeechEngine : AutoCloseable {
    /** [WINDOW_SAMPLES]個の標本を順に渡す */
    fun isSpeech(window: FloatArray): Boolean

    /** 時刻は[pcm]の先頭からの標本数 */
    fun transcribe(pcm: FloatArray): List<Token>

    /** 文字ごとに、後ろへ付く記号を返す。0はなし、1は「、」、2は「。」、3は「？」 */
    fun punctuate(text: CharArray): ByteArray

    fun feedSpeakers(pcm: FloatArray)

    fun finishSpeakers()

    /** 前回の続きの結果。10ミリ秒ごとに、誰が話しているかをビットで表す */
    fun nextSpeakers(): ByteArray?
}
