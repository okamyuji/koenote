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
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.assignSpeaker
import work.okamyuji.koenote.core.mergeSpeakers
import work.okamyuji.koenote.core.nameSpeaker
import work.okamyuji.koenote.core.renameSpeaker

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

/** いる人の名前を選ぶか入れると、その人にまとまる */
@Composable
fun RenameDialog(name: String, others: List<String>, onRename: (String) -> Unit, onClose: () -> Unit) {
    var value by remember { mutableStateOf(name) }
    fun apply(to: String) {
        onRename(to)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("「$name」の名前を全部変える") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value, { value = it }, singleLine = true, label = { Text("新しい名前") })
                others.forEach { other -> ChoiceRow("全部「$other」にまとめる") { apply(other) } }
            }
        },
        confirmButton = { TextButton(onClick = { apply(value) }) { Text("全部変える") } },
        dismissButton = { TextButton(onClick = onClose) { Text("やめる") } },
    )
}

@Composable
fun EditSpeakerDialog(transcript: Transcript, utterance: Utterance, onEdit: Edit, onClose: () -> Unit) {
    val speaker = transcript.speakers.firstOrNull { it.id == utterance.speakerId }
    val others = transcript.speakers.filter { it != speaker }
    var name by remember { mutableStateOf(speaker?.name.orEmpty()) }
    fun apply(change: (Transcript) -> Transcript) {
        onEdit(change)
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("発言者を変える") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名前") })
                if (speaker != null) ChoiceRow("「${speaker.name}」を全部この名前にする") { apply { it.renameSpeaker(speaker.id, name) } }
                ChoiceRow("この発言だけこの名前にする") { apply { it.nameSpeaker(utterance.id, name) } }
                others.forEach { other ->
                    ChoiceRow("この発言だけ「${other.name}」にする") { apply { it.assignSpeaker(utterance.id, other.id) } }
                }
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
