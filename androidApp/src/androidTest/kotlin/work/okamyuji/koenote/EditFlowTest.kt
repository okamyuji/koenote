package work.okamyuji.koenote

import android.content.Intent
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SAMPLE_RATE
import work.okamyuji.koenote.core.Speaker
import work.okamyuji.koenote.core.Utterance

private const val WAIT_MS = 15_000L
private const val LINES = 2000
private const val TYPED = "12345678901234567890"

/** 3時間ほどの長い会話でも、押した発言だけが変わり、名前をまとめて置き換えられることを確かめる */
class EditFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val root = context.filesDir.toOkioPath() / "recordings"
    private val store = RecordingStore(FileSystem.SYSTEM, root)

    @Before
    fun prepare() {
        FileSystem.SYSTEM.deleteRecursively(root)
        device.wakeUp()
        device.pressHome()
    }

    private fun saveLongTalk(): String = store.create(1000, "m").copy(
        samples = LINES * 5L * SAMPLE_RATE,
        finished = true,
        speakers = listOf(Speaker(1, "話者1"), Speaker(2, "話者2")),
        utterances = List(LINES) {
            Utterance(it + 1, it * 5L * SAMPLE_RATE, (it + 1) * 5L * SAMPLE_RATE, it % 2 + 1, "これは${it}番目の発言で、長さはふつうの会話と同じくらいです。")
        },
    ).also(store::save).id

    private fun click(text: String) = device.wait(Until.findObject(By.text(text)), WAIT_MS).click()

    @Test
    fun longTalkCanBeEditedInPlace() {
        val id = saveLongTalk()
        val original = store.load(id)
        (context.applicationContext as KoenoteApplication).model.show(Screen.List)
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        device.wait(Until.findObject(By.textStartsWith("これは0番目")), WAIT_MS).click()
        device.wait(Until.hasObject(By.text("全文を編集")), WAIT_MS)
        click("全文を編集")
        device.wait(Until.hasObject(By.text("完了")), WAIT_MS)
        val target = original.utterances[2]
        click(target.text)
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS)
        device.waitForIdle()
        shell("dumpsys gfxinfo ${context.packageName} reset")
        shell("input text $TYPED")
        Thread.sleep(3000)
        shell("dumpsys gfxinfo ${context.packageName}").lines()
            .filter { "Total frames" in it || "percentile" in it && "gpu" !in it }.forEach { Log.i("KN", it) }
        shell("dumpsys meminfo ${context.packageName}").lines().filter { "TOTAL PSS" in it }.forEach { Log.i("KN", it) }
        assertTrue(field.text.length >= target.text.length + TYPED.length)
        val started = System.nanoTime()
        click("決定")
        device.wait(Until.gone(By.clazz("android.widget.EditText")), WAIT_MS)
        Log.i("KN", "保存まで ${(System.nanoTime() - started) / 1_000_000}ミリ秒")
        click("話者2")
        val name = device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS)
        name.text = "母"
        click("全部変える")
        assertTrue(device.wait(Until.hasObject(By.text("母")), WAIT_MS))
        val saved = store.load(id)
        assertEquals(listOf("話者1", "母"), saved.speakers.map { it.name })
        assertEquals(original.utterances - target, saved.utterances.filter { it.id != target.id })
        // 日本語入力が全角に変えることがあるので、中身ではなく長さで確かめる
        assertTrue(saved.utterances[2].text.length >= target.text.length + TYPED.length)
    }

    private fun shell(command: String) = device.executeShellCommand(command)
}
