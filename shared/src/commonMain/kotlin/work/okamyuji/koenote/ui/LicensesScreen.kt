package work.okamyuji.koenote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.Screen

private const val LINES_PER_ITEM = 30

@Composable
fun LicensesScreen(model: AppModel) {
    val licenses = remember { model.platform.licenses() }
    val back = { model.show(Screen.List) }
    BackHandler(back)
    Column(Modifier.fillMaxSize()) {
        TopBar("ライセンス", back)
        LazyColumn {
            licenses.forEach { license ->
                item { Text(license.name, Modifier.padding(top = 20.dp, bottom = 6.dp), fontWeight = FontWeight.Bold) }
                // 数十万字の全文を1つの部品にすると表示が固まるので、行のまとまりに分ける
                items(license.text.lines().chunked(LINES_PER_ITEM)) { lines ->
                    Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
