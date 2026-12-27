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
    val mergedSpeakers: Map<Int, Int> = emptyMap(),
)
