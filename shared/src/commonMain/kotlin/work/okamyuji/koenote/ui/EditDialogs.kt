package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import work.okamyuji.koenote.core.Speaker
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.addSpeaker
import work.okamyuji.koenote.core.assignSpeaker
import work.okamyuji.koenote.core.editText
import work.okamyuji.koenote.core.mergeSpeakers
import work.okamyuji.koenote.core.renameSpeaker
import work.okamyuji.koenote.core.splitUtterance

private typealias Edit = (change: (Transcript) -> Transcript) -> Unit

@Composable
fun DeleteDialog(onDelete: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("録音を削除しますか") },
    text = { Text("音声と文字起こしの両方を消します。元に戻せません。") },
    confirmButton = {
        TextButton(onClick = {
            onClose()
            onDelete()
        }) { Text("削除する") }
    },
    dismissButton = { TextButton(onClick = onClose) { Text("やめる") } },
)

@Composable
fun EditTextDialog(utterance: Utterance, onEdit: Edit, onClose: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(utterance.text)) }
    fun apply(change: (Transcript) -> Transcript) {
        onEdit(change)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("発言を編集") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value, { value = it })
                ChoiceRow("カーソルの位置で分ける") {
                    val at = value.selection.start
                    apply { it.editText(utterance.id, value.text).splitUtterance(utterance.id, at) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { apply { it.editText(utterance.id, value.text) } }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onClose) { Text("やめる") } },
    )
}

@Composable
fun EditSpeakerDialog(transcript: Transcript, utterance: Utterance, onEdit: Edit, onClose: () -> Unit) {
    val speaker = transcript.speakers.firstOrNull { it.id == utterance.speakerId }
    val others = transcript.speakers.filter { it != speaker }
    fun apply(change: (Transcript) -> Transcript) {
        onEdit(change)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("発言者を変える") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (speaker != null) RenameField(speaker) { name -> apply { it.renameSpeaker(speaker.id, name) } }
                others.forEach { other ->
                    ChoiceRow("この発言だけ「${other.name}」にする") { apply { it.assignSpeaker(utterance.id, other.id) } }
                }
                ChoiceRow("この発言だけ新しい人にする") { apply { it.addSpeaker(utterance.id) } }
                if (speaker != null) {
                    others.forEach { other ->
                        ChoiceRow("「${speaker.name}」を全部「${other.name}」にまとめる") {
                            apply { it.mergeSpeakers(from = speaker.id, into = other.id) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("閉じる") } },
    )
}

@Composable
private fun RenameField(speaker: Speaker, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(speaker.name) }
    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名前（全部の発言に反映）") })
    ChoiceRow("名前を保存") { onSave(name) }
}
