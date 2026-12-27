package work.okamyuji.koenote.core

/**
 * 話者分離の結果が届いた発言に発言者を付け、話者が変わる所で分ける。
 * 利用者が発言者を決めた発言は変えず、本文を直した発言は分けない。
 */
internal fun Transcript.assignSpeakers(timeline: SpeakerTimeline, complete: Boolean): Transcript {
    if (utterances.none { it.speakerId == null }) return this
    return utterances.fold(copy(utterances = emptyList())) { result, utterance ->
        val waiting = utterance.speakerId == null && (complete || utterance.end <= timeline.coveredSamples)
        val parts = if (waiting) utterance.partsBySpeaker(timeline) else listOf(utterance to null)
        parts.foldIndexed(result) { index, partial, (part, slot) ->
            val known = if (slot == null) partial else partial.withSlot(slot)
            val id = if (index == 0) utterance.id else maxOf(nextUtteranceId(), known.nextUtteranceId())
            val speakerId = if (slot == null) part.speakerId else known.slots.getValue(slot)
            known.copy(utterances = known.utterances + part.copy(id = id, speakerId = speakerId))
        }
    }
}

private fun Utterance.partsBySpeaker(timeline: SpeakerTimeline): List<Pair<Utterance, Int?>> {
    if (textEdited) return listOf(this to timeline.speakerIn(start, end))
    val turns = buildTurns(tokens, timeline)
    val starts = turns.mapIndexed { index, turn -> if (index == 0) start else turn.tokens.first().start }
    return turns.mapIndexed { index, turn ->
        val part = copy(
            start = starts[index],
            end = starts.getOrNull(index + 1) ?: end,
            text = turn.tokens.joinToString("") { it.text },
            tokens = turn.tokens,
        )
        part to turn.speaker
    }
}

private fun Transcript.withSlot(slot: Int): Transcript {
    if (slot in slots) return this
    val id = nextSpeakerId()
    return copy(speakers = speakers + defaultSpeaker(id), slots = slots + (slot to id))
}
