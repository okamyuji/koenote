package work.okamyuji.koenote.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.core.RecordingState
import work.okamyuji.koenote.core.RecordingStatus
import work.okamyuji.koenote.core.formatDuration
import work.okamyuji.koenote.core.secondsOf

fun RecordingState.label(): String {
    val time = formatDuration(secondsOf(samples))
    return when (status) {
        RecordingStatus.Stopped -> "停止中"
        RecordingStatus.Recording -> "録音中 $time"
        RecordingStatus.Interrupted -> "中断中 $time"
        RecordingStatus.Transcribing -> "文字起こし中"
    }
}

/** 色だけに頼らず、形と文字でも状態を見分けられるようにする */
@Composable
fun StatusBadge(state: RecordingState, modifier: Modifier = Modifier) {
    val label = state.label()
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.clearAndSetSemantics { contentDescription = label },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            StatusIcon(state.status)
            Text(label, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatusIcon(status: RecordingStatus) {
    val icon = Modifier.size(18.dp)
    when (status) {
        RecordingStatus.Stopped -> Canvas(icon) { drawRoundRect(StoppedGray, cornerRadius = CornerRadius(3.dp.toPx())) }
        RecordingStatus.Recording -> BlinkingDot(icon)
        RecordingStatus.Interrupted -> Canvas(icon) {
            val bar = Size(size.width * 0.32f, size.height)
            drawRoundRect(InterruptedYellow, size = bar, cornerRadius = CornerRadius(2.dp.toPx()))
            drawRoundRect(
                InterruptedYellow,
                topLeft = Offset(size.width - bar.width, 0f),
                size = bar,
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
        RecordingStatus.Transcribing ->
            CircularProgressIndicator(icon, color = MaterialTheme.colorScheme.secondary, strokeWidth = 3.dp)
    }
}

@Composable
private fun BlinkingDot(modifier: Modifier) {
    val alpha by rememberInfiniteTransition().animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
    )
    Canvas(modifier.alpha(alpha)) { drawCircle(RecordingRed) }
}
