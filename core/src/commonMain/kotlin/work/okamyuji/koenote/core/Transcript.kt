package work.okamyuji.koenote.core

import kotlinx.serialization.Serializable

@Serializable
data class Speaker(val id: Int, val name: String)

/** [start]は録音の先頭からの標本数 */
@Serializable
data class Token(val text: String, val start: Long)

/** [speakerId]がnullの間は話者分離の結果を待っている */
@Serializable
data class Utterance(
    val id: Int,
    val start: Long,
    val end: Long,
    val speakerId: Int?,
    val text: String,
    val tokens: List<Token> = emptyList(),
    val textEdited: Boolean = false,
    val speakerEdited: Boolean = false,
)

/** [at]標本の位置で録音が中断した */
@Serializable
data class Gap(val at: Long, val epochMs: Long)

/** [slots]は、話者分離が付けた番号から[Speaker.id]への対応。統合した番号は統合先を指す */
@Serializable
data class Transcript(
    val id: String,
    val createdAt: Long,
    val modelId: String,
    val samples: Long = 0,
    val transcribed: Long = 0,
    val finished: Boolean = false,
    val speakers: List<Speaker> = emptyList(),
    val utterances: List<Utterance> = emptyList(),
    val gaps: List<Gap> = emptyList(),
    val slots: Map<Int, Int> = emptyMap(),
)

/**
 * 再生位置（ミリ秒）で話している発言の番目。始まる前なら-1。
 * 発言の頭から再生した直後に1つ前を指さないよう、ミリ秒の端数は切り上げる。
 */
fun Transcript.utteranceAt(positionMs: Long): Int = utterances.indexOfLast { it.start < (positionMs + 1) * SAMPLE_RATE / 1000 }
