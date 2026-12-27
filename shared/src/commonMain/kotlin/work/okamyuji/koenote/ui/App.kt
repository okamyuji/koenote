package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.Screen
import work.okamyuji.koenote.core.LockState

@Composable
fun App(model: AppModel) = KoenoteTheme {
    val lock by model.lock.state.collectAsState()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                if (lock == LockState.Unlocked) UnlockedScreen(model) else LockedScreen(model, lock)
            }
        }
    }
}

@Composable
private fun UnlockedScreen(model: AppModel) {
    val state by model.controller.state.collectAsState()
    val screen by model.screen.collectAsState()
    state.id?.let { return RecordingScreen(model, it, state) }
    when (val current = screen) {
        is Screen.Detail -> DetailScreen(model, current.id, current.editing, state)
        is Screen.Words -> WordsScreen(model, current)
        Screen.Licenses -> LicensesScreen(model)
        Screen.List -> ListScreen(model, state)
    }
}

/** 録音中は、経過時間と停止ボタンだけを認証なしで見せる */
@Composable
private fun LockedScreen(model: AppModel, lock: LockState) {
    val state by model.controller.state.collectAsState()
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        Text("コエノート", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (state.id != null) {
            StatusBadge(state)
            RecordButton(recording = true, onClick = model::stopRecording)
        }
        if (lock == LockState.NotConfigured) {
            Text(
                "録音を守るため、端末の設定で画面ロックを設定してから開いてください",
                textAlign = TextAlign.Center,
            )
        }
        Button(onClick = model::unlock) { Text("ロックを解除") }
    }
}
