package work.okamyuji.koenote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/** 録音中は四角、停止中は丸を描く大きなボタン */
@Composable
fun RecordButton(recording: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = if (recording) "録音を止める" else "録音を始める"
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = RecordingRed,
        shadowElevation = 6.dp,
        modifier = modifier.size(88.dp).semantics {
            contentDescription = label
            role = Role.Button
        },
    ) {
        Canvas(Modifier.size(88.dp)) {
            if (recording) {
                val side = size.width * 0.34f
                val corner = Offset((size.width - side) / 2, (size.height - side) / 2)
                drawRoundRect(Color.White, corner, Size(side, side), CornerRadius(6.dp.toPx()))
            } else {
                drawCircle(Color.White, radius = size.width * 0.2f)
            }
        }
    }
}

@Composable
fun ErrorBanner(message: String?) {
    if (message == null) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(message, Modifier.padding(12.dp))
    }
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        TextButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "戻る" }) { Text("＜") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        actions()
    }
}

/** Androidの「戻る」操作を受け取る */
@Composable
fun BackHandler(onBack: () -> Unit) =
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onBack)

/** 押せる範囲を48dp以上にした1行の選択肢 */
@Composable
fun ChoiceRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 12.dp),
    )
}
