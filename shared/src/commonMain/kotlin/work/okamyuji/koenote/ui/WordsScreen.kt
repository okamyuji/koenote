package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.Screen

/** 文字起こしで優先する人名や用語を登録する */
@Composable
fun WordsScreen(model: AppModel, screen: Screen.Words) {
    val message by model.message.collectAsState()
    val finish = { model.finishWords(screen) }
    BackHandler(finish)
    Column(Modifier.fillMaxSize()) {
        TopBar("言葉の登録", finish) { TextButton(onClick = finish) { Text("完了") } }
        ErrorBanner(message)
        Text(
            "よく出る人名や用語を、1行に1つ書いてください。次の録音から、その言葉になりやすくなります。似た音の別の言葉まで変わることがあるので、よく出るものだけにしてください。",
            Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            screen.field,
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
            label = { Text("登録する言葉") },
        )
    }
}
