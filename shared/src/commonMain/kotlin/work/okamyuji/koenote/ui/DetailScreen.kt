package work.okamyuji.koenote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.Player
import work.okamyuji.koenote.Screen
import work.okamyuji.koenote.core.RecordingState
import work.okamyuji.koenote.core.RecordingStatus
import work.okamyuji.koenote.core.Speaker
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.formatDuration
import work.okamyuji.koenote.core.renameSpeaker
import work.okamyuji.koenote.core.secondsOf

private sealed interface Dialog {
    data object Delete : Dialog

    data class Rename(val speaker: Speaker) : Dialog

    data class EditSpeaker(val utterance: Utterance) : Dialog
}

@Composable
fun DetailScreen(model: AppModel, id: String, editing: Boolean, state: RecordingState) {
    val active by model.activeEdit.collectAsState()
    val transcript by remember(id) { model.controller.open(id).transcript }.collectAsState()
    val list = rememberLazyListState()
    val playing = followPlayback(model.platform.player.position, transcript, list, held = active != null)
    val message by model.message.collectAsState()
    val undoable by model.undoable.collectAsState()
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val back = { model.show(if (editing) Screen.Detail(id) else Screen.List) }
    val play = { utterance: Utterance ->
        playing.follow()
        model.play(id, utterance.start)
    }
    BackHandler(back)
    Column(Modifier.fillMaxSize()) {
        TopBar(model.platform.formatDate(transcript.createdAt), back) {
            if (editing) TextButton(onClick = back) { Text("完了") }
            else TextButton(onClick = { model.show(Screen.Detail(id, editing = true)) }) { Text("全文を編集") }
            TextButton(onClick = { dialog = Dialog.Delete }) { Text("削除") }
        }
        if (state.status == RecordingStatus.Transcribing) StatusBadge(state, Modifier.padding(vertical = 8.dp))
        ErrorBanner(message ?: state.error)
        SpeakerChips(transcript.speakers.map { it.name }) { name ->
            dialog = Dialog.Rename(transcript.speakers.first { it.name == name })
        }
        if (undoable.any { it.id == id }) TextButton(onClick = { model.undo(id) }) { Text("元に戻す") }
        LazyColumn(
            Modifier.weight(1f),
            state = list,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            if (editing) {
                itemsIndexed(transcript.utterances, key = { _, it -> it.id }) { index, utterance ->
                    EditableUtterance(
                        model,
                        transcript,
                        utterance,
                        Modifier.playing(playing.index == index),
                        active?.takeIf { it.recordingId == id && it.utterance.id == utterance.id },
                        onPlay = { play(utterance) },
                        onSpeaker = { dialog = Dialog.EditSpeaker(utterance) },
                    )
                }
            } else itemsIndexed(transcript.utterances, key = { _, it -> it.id }) { index, utterance ->
                UtteranceItem(
                    transcript,
                    utterance,
                    Modifier.playing(playing.index == index),
                    UtteranceActions(
                        play = { play(utterance) },
                        editText = { model.startEdit(id, utterance.id, utterance.text.length) },
                        editSpeaker = { dialog = Dialog.EditSpeaker(utterance) },
                    ),
                )
            }
        }
        PlaybackBar(model.platform.player)
    }
    val close = { dialog = null }
    when (val current = dialog) {
        null -> Unit
        Dialog.Delete -> DeleteDialog(onDelete = { model.delete(id) }, close)
        is Dialog.Rename -> RenameDialog(
            current.speaker.name,
            transcript.speakers.map { it.name } - current.speaker.name,
            { name -> model.edit(id) { it.renameSpeaker(current.speaker.id, name) } },
            close,
        )
        is Dialog.EditSpeaker -> EditSpeakerDialog(transcript, current.utterance, { model.edit(id, it) }, close)
    }
}

@Composable
private fun PlaybackBar(player: Player) {
    val position by player.position.collectAsState()
    val positionMs = position ?: return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
    ) {
        Text(formatDuration(positionMs / 1000))
        Button(onClick = player::stop) { Text("再生を止める") }
    }
}

class UtteranceActions(val play: () -> Unit, val editText: () -> Unit, val editSpeaker: () -> Unit)

/** [actions]がなければ、見るだけの表示になる */
@Composable
fun UtteranceItem(transcript: Transcript, utterance: Utterance, modifier: Modifier = Modifier, actions: UtteranceActions? = null) {
    Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeakerName(transcript, utterance, actions?.editSpeaker)
                Text(
                    formatDuration(secondsOf(utterance.start)),
                    Modifier.weight(1f).padding(start = 10.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (actions != null) {
                    TextButton(
                        onClick = actions.editText,
                        modifier = Modifier.semantics { contentDescription = "「${utterance.text}」を編集" },
                    ) { Text("編集") }
                }
            }
            val text = Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(bottom = 8.dp)
            Text(
                utterance.text,
                if (actions == null) text else text.clickable(onClickLabel = "ここから再生", onClick = actions.play),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
fun SpeakerName(transcript: Transcript, utterance: Utterance, onClick: (() -> Unit)?) {
    val name = transcript.speakers.firstOrNull { it.id == utterance.speakerId }?.name
        ?: if (transcript.finished) "発言者不明" else "発言者を確認中"
    val color = speakerColor(utterance.speakerId)
    val clickable = if (onClick == null) Modifier else Modifier.clickable(onClickLabel = "発言者を変える", onClick = onClick)
    Row(
        clickable.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(Modifier.size(12.dp)) { drawCircle(color) }
        Text(name, fontWeight = FontWeight.Bold)
    }
}
