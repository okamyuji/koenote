package work.okamyuji.koenote

import android.app.Application
import android.content.Intent
import android.os.StatFs
import android.text.format.DateFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.source
import work.okamyuji.koenote.core.AppLock
import work.okamyuji.koenote.core.AuthResult
import work.okamyuji.koenote.core.RecordingController
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SpeechModel
import work.okamyuji.koenote.core.TranscriptionWorker
import work.okamyuji.koenote.core.installModels
import work.okamyuji.koenote.core.ModelFiles
import work.okamyuji.koenote.core.WordStore
import work.okamyuji.koenote.core.loadModelFiles
import java.util.Date

open class KoenoteApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 前面にある画面。認証と権限の確認に使う */
    @Volatile
    internal var activity: MainActivity? = null

    lateinit var model: AppModel
        private set

    override fun onCreate() {
        super.onCreate()
        val store = RecordingStore(FileSystem.SYSTEM, filesDir.toOkioPath() / "recordings")
        val words = WordStore(FileSystem.SYSTEM, filesDir.toOkioPath() / "words.txt")
        val controller = RecordingController(
            store = store,
            microphone = AndroidMicrophone(),
            scope = scope,
            now = System::currentTimeMillis,
            freeBytes = { StatFs(filesDir.path).availableBytes },
            newWorker = { id -> 
                TranscriptionWorker(store, id) {
                    val files = loadFiles()
                    SpeechModel(files.config) { NativeEngine(files, files.usableWords(FileSystem.SYSTEM, words.read())) }
                }
            },
        )
        model = AppModel(
            controller = controller,
            lock = AppLock(::authenticate),
            platform = Platform(
                player = AndroidPlayer(),
                requestMicrophone = { activity?.requestMicrophone() ?: false },
                formatDate = { DateFormat.format("yyyy年M月d日 H:mm", Date(it)).toString() },
                licenses = ::readLicenses,
                usableWords = { loadFiles().usableWords(FileSystem.SYSTEM, it) },
            ),
            store = store,
            words = words,
            scope = scope,
        )
        scope.launch {
            controller.state.map { it.id }.distinctUntilChanged().filterNotNull().collect {
                startForegroundService(Intent(this@KoenoteApplication, RecordingService::class.java))
            }
        }
    }

    protected open suspend fun authenticate(): AuthResult = activity?.authenticate() ?: AuthResult.Failed

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level == TRIM_MEMORY_COMPLETE) model.controller.releaseMemory()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        model.controller.releaseMemory()
    }

    /** 録音の処理と言葉の確認が同時に呼んでも、複製は1回ずつ行う */
    @Synchronized
    private fun loadFiles(): ModelFiles {
        val root = filesDir.toOkioPath() / "models"
        val manifest = assets.open("models/manifest.txt").use { it.readBytes().decodeToString() }
        installModels(FileSystem.SYSTEM, root, manifest) { assets.open("models/$it").source() }
        return loadModelFiles(FileSystem.SYSTEM, root)
    }

    private fun readLicenses(): List<License> = assets.list("models/licenses").orEmpty().sorted().map { name ->
        License(name.removeSuffix(".txt"), assets.open("models/licenses/$name").use { it.readBytes().decodeToString() })
    }
}
