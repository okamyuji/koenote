package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.RecordingSummary
import work.okamyuji.koenote.Screen
import work.okamyuji.koenote.core.RecordingState
import work.okamyuji.koenote.core.formatDuration
import work.okamyuji.koenote.core.secondsOf

@Composable
fun ListScreen(model: AppModel, state: RecordingState) {
    val recordings by model.recordings.collectAsState()
    val message by model.message.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            Text(
                "コエノート",
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = model::showWords) { Text("言葉の登録") }
            TextButton(onClick = { model.show(Screen.Licenses) }) { Text("ライセンス") }
        }
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusBadge(state)
            RecordButton(recording = false, onClick = model::startRecording)
        }
        ErrorBanner(message ?: state.error)
        if (recordings.isEmpty()) {
            Text(
                "録音ボタンを押すと、話した内容が文字になって残ります。音声も文字も、この端末の外には出ません。",
                Modifier.padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            items(recordings, key = { it.id }) { recording ->
                RecordingCard(recording, model.platform.formatDate(recording.createdAt)) {
                    model.show(Screen.Detail(recording.id))
                }
            }
        }
    }
}

@Composable
private fun RecordingCard(recording: RecordingSummary, date: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(date, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(formatDuration(secondsOf(recording.samples)), color = MaterialTheme.colorScheme.secondary)
            }
            Text(
                recording.preview.ifEmpty { "まだ文字がありません" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
