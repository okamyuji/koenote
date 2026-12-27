package work.okamyuji.koenote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.utteranceAt

/** 再生中の発言。[index]は、止まっていればnull */
class Playing(position: State<Long?>, transcript: State<Transcript>) {
    val index by derivedStateOf { position.value?.let(transcript.value::utteranceAt) }
    var following by mutableStateOf(true)
        private set

    fun follow() {
        following = true
    }

    fun release() {
        following = false
    }
}

/** 再生に合わせて一覧を送る。利用者が手で動かしたあとと、[held]の間は送らない */
@Composable
fun followPlayback(position: StateFlow<Long?>, transcript: Transcript, list: LazyListState, held: Boolean): Playing {
    val positionState = position.collectAsState()
    val transcriptState = rememberUpdatedState(transcript)
    val playing = remember(position) { Playing(positionState, transcriptState) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) playing.release() }
    LaunchedEffect(playing.index, playing.following, held) {
        val index = playing.index ?: return@LaunchedEffect
        if (index >= 0 && playing.following && !held) {
            list.animateScrollToItem(index, scrollOffset = -list.layoutInfo.viewportSize.height / 4)
        }
    }
    return playing
}

@Composable
fun Modifier.playing(now: Boolean): Modifier =
    if (now) semantics { selected = true }.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)) else this
