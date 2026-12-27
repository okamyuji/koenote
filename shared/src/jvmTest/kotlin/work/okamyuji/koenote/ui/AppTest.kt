package work.okamyuji.koenote.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import work.okamyuji.koenote.AppModel
import work.okamyuji.koenote.License
import work.okamyuji.koenote.Platform
import work.okamyuji.koenote.Player
import work.okamyuji.koenote.core.AppLock
import work.okamyuji.koenote.core.AuthResult
import work.okamyuji.koenote.core.Microphone
import work.okamyuji.koenote.core.RecordingController
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.Speaker
import work.okamyuji.koenote.core.SpeechModel
import work.okamyuji.koenote.core.TranscriptionWorker
import work.okamyuji.koenote.core.Utterance
import work.okamyuji.koenote.core.WordStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class SilentPlayer : Player {
    override val position = MutableStateFlow<Long?>(null)
    val played = mutableListOf<Long>()

    override fun play(path: String, fromMs: Long) {
        played += fromMs
        position.value = fromMs
    }

    override fun stop() {
        position.value = null
    }
}

private class SilentMicrophone : Microphone {
    var listener: Microphone.Listener? = null

    override fun start(listener: Microphone.Listener) {
        this.listener = listener
    }

    override fun stop() = Unit
}

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val fs = FakeFileSystem().apply { emulateUnix() }
    private val store = RecordingStore(fs, "/r".toPath())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val words = WordStore(fs, "/r/words.txt".toPath()).also { fs.createDirectories("/r".toPath()) }
    private val player = SilentPlayer()
    private val microphone = SilentMicrophone()
    private var auth = AuthResult.Success
    private var microphoneAllowed = true
    private var loadModel: suspend () -> SpeechModel = { kotlinx.coroutines.awaitCancellation() }

    @AfterTest
    fun close() = scope.cancel()

    private fun model() = AppModel(
        controller = RecordingController(store, microphone, scope, { 1000 }, { Long.MAX_VALUE }) {
            TranscriptionWorker(store, it) { loadModel() }
        },
        lock = AppLock { auth },
        platform = Platform(player, { microphoneAllowed }, { "12月27日" }, { listOf(License("Kanaria", "Apache License")) }) { words ->
            require("壊れたモデル" !in words) { "model.jsonの誤り" }
            words.filter { it != "Hello" }
        },
        store = store,
        words = words,
        scope = scope,
    )

    private fun saved(): String = store.create(1000, "m").copy(
        samples = 380L * SAMPLE_RATE,
        finished = true,
        speakers = listOf(Speaker(1, "話者1"), Speaker(2, "話者2")),
        utterances = listOf(
            Utterance(1, 0, 32_000, 1, "おはよう"),
            Utterance(2, 78L * SAMPLE_RATE, 80L * SAMPLE_RATE, 2, "いい天気だね"),
            Utterance(3, 90L * SAMPLE_RATE, 91L * SAMPLE_RATE, 1, "そうだね"),
        ),
    ).also(store::save).id

    private fun ComposeUiTest.open(model: AppModel, unlock: Boolean = true) {
        setContent { App(model) }
        if (unlock) model.unlock()
    }

    private fun ComposeUiTest.waitFor(matcher: SemanticsMatcher) =
        waitUntil(timeoutMillis = 5000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForText(text: String) = waitFor(hasText(text, substring = true))

    private fun ComposeUiTest.waitUntilGone(text: String) = waitUntil(timeoutMillis = 5000) {
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty()
    }

    private fun ComposeUiTest.click(text: String, substring: Boolean = false) {
        waitForText(text)
        onAllNodesWithText(text, substring).onFirst().performClick()
    }

    private fun ComposeUiTest.openDetail(): String {
        val id = saved()
        open(model())
        click("おはよう いい天気だね そうだね")
        waitForText("話者2")
        return id
    }

    /** 上の一覧ではなく、発言に付いた名前を押す */
    private fun ComposeUiTest.clickSpeakerOfFirstLine() {
        onAllNodesWithText("話者1")[1].performClick()
    }

    private fun ComposeUiTest.openEditor(): String {
        val id = openDetail()
        click("全文を編集")
        waitForText("完了")
        return id
    }

    private fun ComposeUiTest.type(text: String) {
        waitFor(hasSetTextAction())
        onNode(hasSetTextAction()).performTextClearance()
        onNode(hasSetTextAction()).performTextInput(text)
    }

    private fun ComposeUiTest.waitUntilSaved(id: String, vararg expected: String) =
        waitUntil(timeoutMillis = 5000) { texts(id) == expected.toList() }

    private fun texts(id: String) = store.load(id).utterances.map { it.text }

    @Test
    fun `施錠中は文字起こしを画面に置かない`() = runComposeUiTest {
        saved()
        auth = AuthResult.Failed
        open(model())
        waitForText("ロックを解除")
        waitUntilGone("おはよう")
    }

    @Test
    fun `認証に成功すると一覧を見せる`() = runComposeUiTest {
        saved()
        val model = model()
        open(model, unlock = false)
        click("ロックを解除")
        waitForText("おはよう")
        waitForText("6分20秒")
        waitForText("12月27日")
        model.onBackground()
        waitUntilGone("おはよう")
    }

    @Test
    fun `端末に画面ロックがなければ設定を促す`() = runComposeUiTest {
        auth = AuthResult.NotConfigured
        open(model())
        waitForText("画面ロックを設定")
    }

    @Test
    fun `停止中と録音中を見分けられる`() = runComposeUiTest {
        val model = model()
        open(model)
        waitFor(hasContentDescription("停止中"))
        onNodeWithContentDescription("録音を始める").performClick()
        waitFor(hasContentDescription("録音中 0秒"))
        repeat(65) { microphone.listener?.onPcm(ShortArray(SAMPLE_RATE), SAMPLE_RATE) }
        waitFor(hasContentDescription("録音中 1分5秒"))
        microphone.listener?.onInterrupted(true)
        waitFor(hasContentDescription("中断中 1分5秒"))
        onNodeWithContentDescription("録音を止める").performClick()
        waitFor(hasContentDescription("文字起こし中"))
    }

    @Test
    fun `録音中に施錠しても時間と停止だけは使える`() = runComposeUiTest {
        saved()
        val model = model()
        open(model)
        waitFor(hasContentDescription("録音を始める"))
        onNodeWithContentDescription("録音を始める").performClick()
        waitFor(hasContentDescription("録音中 0秒"))
        val id = model.controller.state.value.id!!
        model.edit(id) { it.copy(utterances = listOf(Utterance(1, 0, 1, null, "ないしょの話"))) }
        waitForText("ないしょの話")
        model.onBackground()
        waitForText("ロックを解除")
        waitUntilGone("ないしょの話")
        onNodeWithContentDescription("録音中 0秒").assertIsDisplayed()
        onNodeWithContentDescription("録音を止める").performClick()
        waitUntil(timeoutMillis = 5000) { model.controller.state.value.id == null }
        waitForText("ロックを解除")
    }

    @Test
    fun `マイクを使えなければ設定の直し方を伝える`() = runComposeUiTest {
        microphoneAllowed = false
        open(model())
        waitFor(hasContentDescription("録音を始める"))
        onNodeWithContentDescription("録音を始める").performClick()
        waitForText("マイクの使用を許可")
    }

    @Test
    fun `発言者の名前を変えると全部の発言に反映する`() = runComposeUiTest {
        val id = openDetail()
        clickSpeakerOfFirstLine()
        waitForText("発言者を変える")
        onNode(hasSetTextAction()).performTextClearance()
        onNode(hasSetTextAction()).performTextInput("お母さん")
        click("「話者1」を全部この名前にする")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("お母さん").fetchSemanticsNodes().size == 3 }
        assertEquals("お母さん", store.load(id).speakers.first().name)
    }

    @Test
    fun `1つの発言だけを別の人に変える`() = runComposeUiTest {
        val id = openDetail()
        clickSpeakerOfFirstLine()
        click("この発言だけ「話者2」にする")
        waitUntil(timeoutMillis = 5000) { store.load(id).utterances.map { it.speakerId } == listOf<Int?>(2, 2, 1) }
        waitUntilGone("発言者を変える")
    }

    @Test
    fun `1つの発言だけに好きな名前を付ける`() = runComposeUiTest {
        val id = openDetail()
        clickSpeakerOfFirstLine()
        waitForText("発言者を変える")
        type("母")
        click("この発言だけこの名前にする")
        waitForText("母")
        waitUntilGone("発言者を変える")
        assertEquals(listOf<Int?>(3, 2, 1), store.load(id).utterances.map { it.speakerId })
    }

    @Test
    fun `2人を1人にまとめる`() = runComposeUiTest {
        val id = openDetail()
        clickSpeakerOfFirstLine()
        click("「話者1」を全部「話者2」にまとめる")
        waitUntilGone("話者1")
        assertEquals(listOf<Int?>(2, 2, 2), store.load(id).utterances.map { it.speakerId })
    }

    @Test
    fun `話者の一覧から名前をまとめて変える`() = runComposeUiTest {
        val id = openDetail()
        click("話者1")
        waitForText("「話者1」の名前を全部変える")
        onNode(hasSetTextAction()).performTextClearance()
        onNode(hasSetTextAction()).performTextInput("お母さん")
        click("全部変える")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("お母さん").fetchSemanticsNodes().size == 3 }
        assertEquals(listOf("お母さん", "話者2"), store.load(id).speakers.map { it.name })
    }

    @Test
    fun `話者の一覧から2人を1人にまとめる`() = runComposeUiTest {
        val id = openDetail()
        click("話者1")
        click("全部「話者2」にまとめる")
        waitUntilGone("話者1")
        assertEquals(listOf<Int?>(2, 2, 2), store.load(id).utterances.map { it.speakerId })
    }

    @Test
    fun `会話全体を見ながら押した発言をその場で直す`() = runComposeUiTest {
        val id = openEditor()
        click("おはよう")
        type("おはようございます")
        onAllNodes(hasSetTextAction()).assertCountEquals(1)
        click("いい天気だね")
        waitUntilSaved(id, "おはようございます", "いい天気だね", "そうだね")
        waitFor(hasSetTextAction() and hasText("いい天気だね"))
        type("雨だね")
        click("完了")
        waitForText("全文を編集")
        assertEquals(listOf("おはようございます", "雨だね", "そうだね"), texts(id))
    }

    @Test
    fun `一覧の編集ボタンからその発言を直す`() = runComposeUiTest {
        val id = openDetail()
        onNodeWithContentDescription("「いい天気だね」を編集").performClick()
        waitFor(hasSetTextAction() and hasText("いい天気だね"))
        type("雨だね")
        click("決定")
        waitUntilSaved(id, "おはよう", "雨だね", "そうだね")
        waitUntil(timeoutMillis = 5000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `直している発言をカーソルの位置で分けて前につなぐ`() = runComposeUiTest {
        val id = openEditor()
        click("いい天気だね")
        type("いい天気ですね")
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(4))
        click("ここで分ける")
        waitUntilSaved(id, "おはよう", "いい天気", "ですね", "そうだね")
        click("ですね")
        waitFor(hasSetTextAction() and hasText("ですね"))
        click("前とつなぐ")
        waitUntilSaved(id, "おはよう", "いい天気ですね", "そうだね")
        click("おはよう")
        waitFor(hasSetTextAction() and hasText("おはよう"))
        onAllNodesWithText("前とつなぐ").assertCountEquals(0)
    }

    @Test
    fun `施錠されたら直しかけの発言を保存する`() = runComposeUiTest {
        val id = saved()
        val model = model()
        open(model)
        click("おはよう いい天気だね そうだね")
        click("全文を編集")
        click("おはよう")
        type("こんにちは")
        model.onBackground()
        waitForText("ロックを解除")
        waitUntilSaved(id, "こんにちは", "いい天気だね", "そうだね")
        model.unlock()
        waitForText("こんにちは")
    }

    @Test
    fun `保存できなければ直した本文を残して理由を出す`() = runComposeUiTest {
        val id = openEditor()
        click("おはよう")
        type("こんにちは")
        fs.createDirectory("/r".toPath() / id / "transcript.json.tmp")
        click("いい天気だね")
        waitForText("保存できませんでした")
        onNode(hasSetTextAction()).assertTextContains("こんにちは")
        fs.delete("/r".toPath() / id / "transcript.json.tmp")
        click("完了")
        waitUntilSaved(id, "こんにちは", "いい天気だね", "そうだね")
    }

    @Test
    fun `編集の画面でも時刻を押すとその位置から再生する`() = runComposeUiTest {
        openEditor()
        click("1分18秒")
        waitForText("再生を止める")
        assertEquals(listOf(78_000L), player.played)
    }

    @Test
    fun `言葉を登録して開き直すと残っている`() = runComposeUiTest {
        open(model())
        click("言葉の登録")
        type("川口花\nコーヒーズ\n")
        click("完了")
        waitForText("録音ボタンを押すと")
        assertEquals(listOf("川口花", "コーヒーズ"), words.read())
        click("言葉の登録")
        waitFor(hasSetTextAction() and hasText("川口花\nコーヒーズ"))
    }

    @Test
    fun `使えない言葉があれば名前を挙げて伝える`() = runComposeUiTest {
        open(model())
        click("言葉の登録")
        type("川口花\nHello")
        onNodeWithContentDescription("戻る").performClick()
        waitForText("「Hello」は使えません")
        assertEquals(listOf("川口花", "Hello"), words.read())
    }

    @Test
    fun `モデルを読めなくても言葉は保存して理由を出す`() = runComposeUiTest {
        open(model())
        click("言葉の登録")
        type("壊れたモデル")
        click("完了")
        waitForText("登録した言葉を確かめられませんでした: model.jsonの誤り")
        assertEquals(listOf("壊れたモデル"), words.read())
    }

    @Test
    fun `施錠されたら書きかけの言葉を保存して残す`() = runComposeUiTest {
        val model = model()
        open(model)
        click("言葉の登録")
        type("川口花")
        model.onBackground()
        waitForText("ロックを解除")
        waitUntil(timeoutMillis = 5000) { words.read() == listOf("川口花") }
        model.unlock()
        waitFor(hasSetTextAction() and hasText("川口花"))
    }

    @Test
    fun `言葉を保存できなければ書いた言葉を残して理由を出す`() = runComposeUiTest {
        open(model())
        click("言葉の登録")
        type("川口花")
        fs.createDirectory("/r/words.txt.tmp".toPath())
        click("完了")
        waitForText("保存できませんでした")
        waitFor(hasSetTextAction() and hasText("川口花"))
    }

    @Test
    fun `発言を押すとその位置から再生する`() = runComposeUiTest {
        openDetail()
        waitForText("1分18秒")
        click("いい天気だね")
        waitForText("再生を止める")
        assertEquals(listOf(78_000L), player.played)
        click("再生を止める")
        waitUntilGone("再生を止める")
    }

    @Test
    fun `まとめた話者も消した発言も1つずつ元に戻せる`() = runComposeUiTest {
        val id = openEditor()
        val original = store.load(id)
        onAllNodesWithText("元に戻す").assertCountEquals(0)
        click("話者1")
        click("全部「話者2」にまとめる")
        waitUntil(timeoutMillis = 5000) { store.load(id).speakers.size == 1 }
        val merged = store.load(id)
        click("いい天気だね")
        waitFor(hasSetTextAction())
        onNode(hasSetTextAction()).performTextClearance()
        click("決定")
        waitUntilSaved(id, "おはよう", "そうだね")
        click("元に戻す")
        waitUntil(timeoutMillis = 5000) { store.load(id) == merged }
        click("元に戻す")
        waitUntil(timeoutMillis = 5000) { store.load(id) == original }
        waitUntilGone("元に戻す")
    }

    @Test
    fun `入力の途中で元に戻すと直す前の本文になる`() = runComposeUiTest {
        val id = openEditor()
        val original = store.load(id)
        click("おはよう")
        type("こんにちは")
        click("決定")
        waitUntilSaved(id, "こんにちは", "いい天気だね", "そうだね")
        click("いい天気だね")
        type("雨だね")
        click("元に戻す")
        waitUntilSaved(id, "こんにちは", "いい天気だね", "そうだね")
        click("元に戻す")
        waitUntil(timeoutMillis = 5000) { store.load(id) == original }
    }

    @Test
    fun `文字起こしの途中の編集は元に戻す対象にしない`() = runComposeUiTest {
        val id = saved()
        store.save(store.load(id).copy(finished = false))
        val model = model()
        open(model)
        click("おはよう いい天気だね そうだね")
        click("話者1")
        click("全部「話者2」にまとめる")
        waitUntil(timeoutMillis = 5000) { store.load(id).speakers.size == 1 }
        waitForIdle()
        onAllNodesWithText("元に戻す").assertCountEquals(0)
    }

    private fun longTalk(): String = store.create(1000, "m").copy(
        finished = true,
        speakers = listOf(Speaker(1, "話者1")),
        utterances = List(60) { Utterance(it + 1, it * 10L * SAMPLE_RATE, (it + 1) * 10L * SAMPLE_RATE, 1, "発言その$it。") },
    ).also(store::save).id

    private fun ComposeUiTest.waitForPlaying(text: String) = waitUntil(timeoutMillis = 5000) {
        onAllNodes(isSelected() and hasAnyDescendant(hasText(text))).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `再生に合わせて読む画面と編集の画面を送る`() = runComposeUiTest {
        longTalk()
        open(model())
        click("発言その0。", substring = true)
        waitForText("全文を編集")
        click("発言その0。")
        waitForPlaying("発言その0。")
        player.position.value = 305_000
        waitForPlaying("発言その30。")
        onNodeWithText("発言その30。").assertIsDisplayed()
        click("全文を編集")
        waitForText("完了")
        click("5分0秒")
        waitForPlaying("発言その30。")
        player.position.value = 455_000
        waitForPlaying("発言その45。")
        onNodeWithText("発言その45。").assertIsDisplayed()
    }

    @Test
    fun `手で動かしたら次に再生するまで追いかけない`() = runComposeUiTest {
        longTalk()
        open(model())
        click("発言その0。", substring = true)
        waitForText("全文を編集")
        click("発言その0。")
        onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        waitForIdle()
        player.position.value = 555_000
        waitForIdle()
        onAllNodesWithText("発言その55。").assertCountEquals(0)
        onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        click("発言その20。")
        waitForPlaying("発言その20。")
        player.position.value = 405_000
        waitForPlaying("発言その40。")
    }

    @Test
    fun `直している間は入力欄を画面の外へ動かさない`() = runComposeUiTest {
        longTalk()
        open(model())
        click("発言その0。", substring = true)
        click("全文を編集")
        click("発言その1。")
        waitFor(hasSetTextAction())
        click("0秒")
        waitForPlaying("発言その0。")
        player.position.value = 405_000
        waitForIdle()
        onNode(hasSetTextAction()).assertIsDisplayed()
        click("決定")
        waitForPlaying("発言その40。")
    }

    @Test
    fun `確認してから削除する`() = runComposeUiTest {
        openDetail()
        click("削除")
        waitForText("元に戻せません")
        click("やめる")
        waitUntilGone("元に戻せません")
        assertEquals(1, store.list().size)
        click("削除")
        click("削除する")
        waitForText("録音ボタンを押すと")
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `処理中の削除を断られても直しかけの本文を失わない`() = runComposeUiTest {
        val id = saved()
        store.save(store.load(id).copy(finished = false))
        val audio = ShortArray(SAMPLE_RATE)
        work.okamyuji.koenote.core.WavWriter(fs, store.audio(id)).use { it.append(audio, audio.size) }
        val model = model()
        open(model)
        waitUntil(timeoutMillis = 5000) { model.controller.state.value.transcribing == id }
        click("おはよう いい天気だね そうだね")
        click("全文を編集")
        click("おはよう")
        type("こんにちは")
        click("削除")
        click("削除する")
        waitForText("処理が終わってから削除してください")
        waitFor(hasSetTextAction() and hasText("こんにちは"))
        click("決定")
        waitUntilSaved(id, "こんにちは", "いい天気だね", "そうだね")
    }

    @Test
    fun `発言者が決まる前と見つからないときを区別する`() = runComposeUiTest {
        val id = saved()
        store.save(store.load(id).copy(utterances = listOf(Utterance(1, 0, 1, null, "だれの声"))))
        open(model())
        click("だれの声")
        waitForText("発言者不明")
    }

    @Test
    fun `ライセンスの全文を見せて一覧に戻れる`() = runComposeUiTest {
        open(model())
        click("ライセンス")
        waitForText("Apache License")
        onNodeWithText("Kanaria").assertIsDisplayed()
        onNodeWithContentDescription("戻る").performClick()
        waitForText("録音ボタンを押すと")
    }

    @Test
    fun `失敗の理由を画面に出す`() = runComposeUiTest {
        loadModel = { throw IllegalArgumentException("model.jsonの誤り") }
        val model = model()
        open(model)
        waitFor(hasContentDescription("録音を始める"))
        onNodeWithContentDescription("録音を始める").performClick()
        waitForText("model.jsonの誤り")
        waitFor(hasContentDescription("録音中 0秒"))
    }

    @Test
    fun `編集中に話者が決まって発言が分かれても直した本文が重ならない`() = runComposeUiTest {
        val whole = Utterance(1, 0, 32_000, null, "おはようやあ")
        val id = store.create(1000, "m").copy(finished = true, utterances = listOf(whole)).also(store::save).id
        val model = model()
        open(model)
        click("おはようやあ")
        click("編集")
        waitFor(hasSetTextAction())
        model.edit(id) {
            it.copy(
                speakers = listOf(Speaker(1, "話者1"), Speaker(2, "話者2")),
                utterances = listOf(
                    whole.copy(end = 16_000, speakerId = 1, text = "おはよう"),
                    whole.copy(id = 2, start = 16_000, speakerId = 2, text = "やあ"),
                ),
            )
        }
        waitUntil(timeoutMillis = 5000) { texts(id).size == 2 }
        onNode(hasSetTextAction()).performTextClearance()
        onNode(hasSetTextAction()).performTextInput("おはよう、やあ")
        click("決定")
        waitUntil(timeoutMillis = 5000) { texts(id) != listOf("おはよう", "やあ") }
        assertEquals(listOf("おはよう、やあ"), texts(id))
    }

    @Test
    fun `編集を保存できなければ理由を出す`() = runComposeUiTest {
        val id = saved()
        val model = model()
        open(model)
        click("おはよう いい天気だね そうだね")
        waitForText("話者2")
        fs.createDirectory("/r".toPath() / id / "transcript.json.tmp")
        model.edit(id) { it.copy(utterances = emptyList()) }
        waitForText("保存できませんでした")
    }
}
