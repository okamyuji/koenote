package work.okamyuji.koenote.core

fun Transcript.renameSpeaker(id: Int, name: String): Transcript {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return this
    return copy(speakers = speakers.map { if (it.id == id) it.copy(name = trimmed) else it })
}

fun Transcript.assignSpeaker(utteranceId: Int, speakerId: Int): Transcript {
    if (speakers.none { it.id == speakerId }) return this
    return updateUtterance(utteranceId) { it.copy(speakerId = speakerId, speakerEdited = true) }
}

fun Transcript.addSpeaker(utteranceId: Int): Transcript {
    if (utterances.none { it.id == utteranceId }) return this
    val id = nextSpeakerId()
    return copy(speakers = speakers + defaultSpeaker(id)).assignSpeaker(utteranceId, id)
}

fun Transcript.mergeSpeakers(from: Int, into: Int): Transcript {
    val ids = speakers.map { it.id }
    if (from == into || from !in ids || into !in ids) return this
    return copy(
        speakers = speakers.filter { it.id != from },
        utterances = utterances.map { if (it.speakerId == from) it.copy(speakerId = into, speakerEdited = true) else it },
        mergedSpeakers = mergedSpeakers.mapValues { if (it.value == from) into else it.value } + (from to into),
    )
}

/** 本文の[at]文字目の前で2つに分ける */
fun Transcript.splitUtterance(utteranceId: Int, at: Int): Transcript {
    val index = utterances.indexOfFirst { it.id == utteranceId }
    val target = utterances.getOrNull(index) ?: return this
    if (at !in 1 until target.text.length) return this
    val tokenIndex = target.tokens.indexAtLength(at)
    val boundary = tokenIndex?.let { target.tokens[it].start }
        ?: (target.start + (target.end - target.start) * at / target.text.length)
    val first = target.copy(
        end = boundary,
        text = target.text.take(at),
        tokens = target.tokens.take(tokenIndex ?: 0),
        textEdited = true,
    )
    val second = target.copy(
        id = nextUtteranceId(),
        start = boundary,
        text = target.text.drop(at),
        tokens = tokenIndex?.let { target.tokens.drop(it) }.orEmpty(),
        textEdited = true,
    )
    return copy(utterances = utterances.take(index) + first + second + utterances.drop(index + 1))
}

fun Transcript.editText(utteranceId: Int, text: String): Transcript = updateUtterance(utteranceId) {
    if (it.text == text) it else it.copy(text = text, tokens = emptyList(), textEdited = true)
}

internal fun defaultSpeaker(id: Int) = Speaker(id, "話者$id")

internal fun Transcript.nextUtteranceId(): Int = (utterances.maxOfOrNull { it.id } ?: 0) + 1

private fun Transcript.nextSpeakerId(): Int = (speakers.map { it.id } + mergedSpeakers.keys + 0).max() + 1

private fun Transcript.updateUtterance(id: Int, change: (Utterance) -> Utterance): Transcript {
    val changed = utterances.map { if (it.id == id) change(it) else it }
    return if (changed == utterances) this else copy(utterances = changed)
}

/** 先頭からの文字数がちょうど[length]になる単語の位置。単語の途中ならnull */
private fun List<Token>.indexAtLength(length: Int): Int? {
    val ends = runningFold(0) { sum, token -> sum + token.text.length }
    return ends.indexOf(length).takeIf { it in 1 until size }
}
