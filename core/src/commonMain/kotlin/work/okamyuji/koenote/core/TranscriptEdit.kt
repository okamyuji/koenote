package work.okamyuji.koenote.core

/** いる人の名前にしたら、その人にまとめる */
fun Transcript.renameSpeaker(id: Int, name: String): Transcript {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return this
    speakers.firstOrNull { it.name == trimmed && it.id != id }?.let { return mergeSpeakers(from = id, into = it.id) }
    return copy(speakers = speakers.map { if (it.id == id) it.copy(name = trimmed) else it })
}

fun Transcript.assignSpeaker(utteranceId: Int, speakerId: Int): Transcript {
    if (speakers.none { it.id == speakerId }) return this
    return updateUtterance(utteranceId) { it.copy(speakerId = speakerId, speakerEdited = true) }
}

/** 1つの発言だけに名前を付ける。いる人の名前ならその人、いなければ新しい人になる */
fun Transcript.nameSpeaker(utteranceId: Int, name: String): Transcript {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || utterances.none { it.id == utteranceId }) return this
    speakers.firstOrNull { it.name == trimmed }?.let { return assignSpeaker(utteranceId, it.id) }
    val added = Speaker(nextSpeakerId(), trimmed)
    return copy(speakers = speakers + added).assignSpeaker(utteranceId, added.id)
}

fun Transcript.joinPrevious(utteranceId: Int): Transcript {
    val index = utterances.indexOfFirst { it.id == utteranceId }
    if (index < 1) return this
    val previous = utterances[index - 1]
    val next = utterances[index]
    // 片方の時刻が欠けていると、あとで分けるときに位置を誤る
    val tokens = listOf(previous, next).map { it.tokens }.takeIf { parts -> parts.all { it.isNotEmpty() } }.orEmpty().flatten()
    val whole = previous.copy(end = next.end, text = previous.text + next.text, tokens = tokens, textEdited = true)
    return copy(utterances = utterances.take(index - 1) + whole + utterances.drop(index + 1))
}

fun Transcript.mergeSpeakers(from: Int, into: Int): Transcript {
    val ids = speakers.map { it.id }
    if (from == into || from !in ids || into !in ids) return this
    return copy(
        speakers = speakers.filter { it.id != from },
        utterances = utterances.map { if (it.speakerId == from) it.copy(speakerId = into, speakerEdited = true) else it },
        slots = slots.mapValues { if (it.value == from) into else it.value },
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

/** 本文を空にした発言は取り除く */
fun Transcript.editText(utteranceId: Int, text: String): Transcript {
    if (text.isBlank() && utterances.any { it.id == utteranceId }) return copy(utterances = utterances.filter { it.id != utteranceId })
    return updateUtterance(utteranceId) {
        if (it.text == text) it else it.copy(text = text, tokens = emptyList(), textEdited = true)
    }
}

/** 編集を始めたときの発言[opened]の本文を直す。編集中に話者で分かれていれば、1つに戻してから直す */
fun Transcript.editText(opened: Utterance, text: String): Transcript =
    if (text == opened.text) this else rejoin(opened).editText(opened.id, text)

/** 本文を[text]に直し、[at]文字目の前で2つに分ける。端では分けない */
fun Transcript.splitUtterance(opened: Utterance, text: String, at: Int): Transcript =
    if (at !in 1 until text.length) editText(opened, text)
    else rejoin(opened).editText(opened.id, text).splitUtterance(opened.id, at)

/** 開いたときの範囲を1つの発言に戻す。前後の発言とつながっていれば、その部分は切り離す */
private fun Transcript.rejoin(opened: Utterance): Transcript {
    val covered = utterances.filter { it.start < opened.end && it.end > opened.start }
    val first = covered.firstOrNull() ?: return this
    val before = first.part { it.start < opened.start }?.copy(end = opened.start)
    val whole = opened.copy(speakerId = first.speakerId, speakerEdited = first.speakerEdited)
    val after = covered.last().part { it.start >= opened.end }
        ?.copy(id = maxOf(nextUtteranceId(), opened.id + 1), start = opened.end)
    val index = utterances.indexOf(first)
    val rest = utterances.drop(index + covered.size)
    return copy(utterances = utterances.take(index) + listOfNotNull(before, whole, after) + rest)
}

private fun Utterance.part(select: (Token) -> Boolean): Utterance? {
    val selected = tokens.filter(select)
    return if (selected.isEmpty()) null else copy(text = selected.joinToString("") { it.text }, tokens = selected)
}

internal fun defaultSpeaker(id: Int) = Speaker(id, "話者$id")

internal fun Transcript.nextUtteranceId(): Int = (utterances.map { it.id } + 0).max() + 1

internal fun Transcript.nextSpeakerId(): Int = (speakers.map { it.id } + 0).max() + 1

private fun Transcript.updateUtterance(id: Int, change: (Utterance) -> Utterance): Transcript {
    val changed = utterances.map { if (it.id == id) change(it) else it }
    return if (changed == utterances) this else copy(utterances = changed)
}

/** 先頭からの文字数がちょうど[length]になる単語の位置。単語の途中ならnull */
private fun List<Token>.indexAtLength(length: Int): Int? {
    val ends = runningFold(0) { sum, token -> sum + token.text.length }
    return indices.firstOrNull { ends[it] == length }
}
