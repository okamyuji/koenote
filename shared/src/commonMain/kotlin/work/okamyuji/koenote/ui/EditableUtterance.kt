package work.okamyuji.koenote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import work.okamyuji.koenote.ActiveEdit
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.core.Transcript
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.formatDuration
import work.okamyuji.koenote.core.joinPrevious
import work.okamyuji.koenote.core.secondsOf
import work.okamyuji.koenote.core.splitUtterance

/** 押した発言だけを入力欄に変える。ほかは読むだけの文章なので、長い会話でも軽い */
@Composable
fun EditableUtterance(
    model: AppModel,
    transcript: Transcript,
    utterance: Utterance,
    modifier: Modifier,
    active: ActiveEdit?,
    onPlay: () -> Unit,
    onSpeaker: () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpeakerName(transcript, utterance, onSpeaker)
            Text(
                formatDuration(secondsOf(utterance.start)),
                Modifier.clickable(onClickLabel = "ここから再生", onClick = onPlay)
                    .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active == null) {
            TappableText(utterance.text) { cursor -> model.startEdit(transcript.id, utterance.id, cursor) }
        } else {
            ActiveField(model, active, first = transcript.utterances.first().id == utterance.id)
        }
    }
}

/** 押した位置の文字を伝える */
@Composable
private fun TappableText(text: String, onTap: (Int) -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text,
        Modifier.fillMaxWidth()
            .semantics { onClick("本文を直す") { onTap(text.length); true } }
            .pointerInput(text) { detectTapGestures { at -> onTap(layout?.getOffsetForPosition(at) ?: text.length) } },
        style = MaterialTheme.typography.bodyLarge,
        onTextLayout = { layout = it },
    )
}

@Composable
private fun ActiveField(model: AppModel, active: ActiveEdit, first: Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(active) { focus.requestFocus() }
    BasicTextField(
        active.field,
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).focusRequester(focus)
            .semantics { contentDescription = "発言の本文" },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    )
    Row {
        TextButton(onClick = { model.changeEdited { all, opened, text, at -> all.splitUtterance(opened, text, at) } }) { Text("ここで分ける") }
        if (!first) {
            TextButton(onClick = { model.changeEdited { all, opened, _, _ -> all.joinPrevious(opened.id) } }) { Text("前とつなぐ") }
        }
        TextButton(onClick = { model.commitEdit() }) { Text("決定") }
    }
}

/** 押すと、その話者の名前をまとめて変えられる */
@Composable
fun SpeakerChips(names: List<String>, onClick: (String) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    names.forEach { name -> AssistChip(onClick = { onClick(name) }, label = { Text(name) }) }
}
