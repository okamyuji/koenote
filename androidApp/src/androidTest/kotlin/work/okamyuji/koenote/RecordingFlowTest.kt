package work.okamyuji.koenote

import android.Manifest
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SAMPLE_RATE

private const val TIMEOUT_MS = 10_000L

/** 画面が作り直されても、ボタンを連打しても、録音が1本のまま欠けないことを確かめる */
class RecordingFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val model = (context.applicationContext as KoenoteApplication).model
    private val controller = model.controller
    private val root = context.filesDir.toOkioPath() / "recordings"
    private val store = RecordingStore(FileSystem.SYSTEM, root)

    @Before
    fun prepare() {
        FileSystem.SYSTEM.deleteRecursively(root)
        model.show(Screen.List)
        listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        device.wakeUp()
    }

    @After
    fun restoreRotation() {
        controller.stop()
        device.unfreezeRotation()
    }

    private fun openApp() {
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun button(name: String) = device.wait(Until.findObject(By.desc(name)), TIMEOUT_MS)

    @Test
    fun recordingSurvivesRotationReopeningAndRepeatedTaps() {
        openApp()
        val start = button("録音を始める")
        assertNotNull(start)
        repeat(3) { runCatching { start.click() } }
        assertNotNull(button("録音を止める"))
        val id = controller.state.value.id
        assertNotNull(id)

        device.setOrientationLandscape()
        assertNotNull(button("録音を止める"))
        device.setOrientationPortrait()
        device.pressHome()
        Thread.sleep(2000)
        openApp()
        assertNotNull(button("録音を止める"))
        assertEquals(id, controller.state.value.id)

        Thread.sleep(2000)
        val stop = button("録音を止める")
        repeat(3) { runCatching { stop.click() } }
        device.wait(Until.findObject(By.text("削除")), TIMEOUT_MS)
        waitUntil { store.list().all { it.finished } }

        assertEquals(listOf(id), store.list().map { it.id })
        store.openAudio(id!!).use { audio ->
            val samples = audio.read(0, audio.samples().toInt())
            assertTrue("録音が短すぎる: ${samples.size}", samples.size > 4 * SAMPLE_RATE)
            val silent = samples.toList().chunked(SAMPLE_RATE / 10).drop(5).count { block -> block.all { it == 0f } }
            assertEquals("音声の欠け", 0, silent)
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 60_000
        while (!condition()) {
            assertTrue("時間切れ", System.currentTimeMillis() < limit)
            Thread.sleep(200)
        }
    }
}
