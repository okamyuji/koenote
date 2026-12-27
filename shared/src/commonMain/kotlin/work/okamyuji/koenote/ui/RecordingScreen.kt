package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.core.RecordingState

@Composable
fun RecordingScreen(model: AppModel, id: String, state: RecordingState) {
    val transcript by remember(id) { model.controller.open(id).transcript }.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(transcript.utterances.size) {
        if (transcript.utterances.isNotEmpty()) list.animateScrollToItem(transcript.utterances.lastIndex)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        StatusBadge(state, Modifier.padding(vertical = 16.dp))
        ErrorBanner(state.error)
        LazyColumn(
            Modifier.weight(1f),
            state = list,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            if (transcript.utterances.isEmpty()) {
                item {
                    Text(
                        "話した内容は、少し遅れてここに出ます。画面をロックしても録音は続きます。",
                        Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(transcript.utterances, key = { it.id }) { UtteranceItem(transcript, it) }
        }
        RecordButton(recording = true, onClick = model::stopRecording, Modifier.padding(16.dp))
    }
}
