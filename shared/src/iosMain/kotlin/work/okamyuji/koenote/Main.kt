@file:OptIn(ExperimentalForeignApi::class)

package work.okamyuji.koenote

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.AVFAudio.AVAudioApplication
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthentication
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIViewController
import work.okamyuji.koenote.core.AppLock
import work.okamyuji.koenote.core.AuthResult
import work.okamyuji.koenote.core.RecordingController
import work.okamyuji.koenote.core.RecordingStatus
import work.okamyuji.koenote.core.RecordingStore
import work.okamyuji.koenote.core.SpeechModel
import work.okamyuji.koenote.core.TranscriptionWorker
import work.okamyuji.koenote.core.WordStore
import work.okamyuji.koenote.core.loadModelFiles
import work.okamyuji.koenote.ui.App
import kotlin.coroutines.resume

private val fs = FileSystem.SYSTEM

/** Swift側から使う入口。プロセスに1つだけ作る */
class KoenoteApp {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val models = "${NSBundle.mainBundle.resourcePath}/models".toPath()
    private val model: AppModel

    init {
        val root = recordingsDirectory()
        val store = RecordingStore(fs, root)
        val words = WordStore(fs, root / "words.txt")
        val controller = RecordingController(
            store = store,
            microphone = IosMicrophone(),
            scope = scope,
            now = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
            freeBytes = { freeBytes(root) },
            newWorker = { id ->
                TranscriptionWorker(store, id) {
                    val files = loadModelFiles(fs, models)
                    SpeechModel(files.config) { NativeEngine(files, files.usableWords(fs, words.read())) }
                }
            },
        )
        val dates = NSDateFormatter().apply {
            locale = NSLocale("ja_JP")
            dateFormat = "yyyy年M月d日 H:mm"
        }
        model = AppModel(
            controller = controller,
            lock = AppLock(::authenticate),
            platform = Platform(
                player = IosPlayer(scope),
                requestMicrophone = ::requestMicrophone,
                formatDate = { dates.stringFromDate(NSDate.dateWithTimeIntervalSince1970(it / 1000.0)) },
                licenses = ::readLicenses,
                usableWords = { loadModelFiles(fs, models).usableWords(fs, it) },
            ),
            store = store,
            words = words,
            scope = scope,
        )
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidReceiveMemoryWarningNotification, null, null) {
            controller.releaseMemory()
        }
        scope.launch { finishInBackground(controller) }
    }

    fun viewController(): UIViewController = ComposeUIViewController { App(model) }

    fun onForeground() = model.unlock()

    fun onBackground() = model.onBackground()

    private fun readLicenses(): List<License> = fs.list(models / "licenses").sortedBy { it.name }.map { path ->
        License(path.name.removeSuffix(".txt"), fs.read(path) { readUtf8() })
    }
}

/** 録音を止めたあとに残った文字起こしを、OSが許す間だけ背面でも続ける */
private suspend fun finishInBackground(controller: RecordingController) {
    val application = UIApplication.sharedApplication
    var task = UIBackgroundTaskInvalid
    fun end() {
        if (task != UIBackgroundTaskInvalid) application.endBackgroundTask(task)
        task = UIBackgroundTaskInvalid
    }
    controller.state.map { it.status == RecordingStatus.Transcribing }.distinctUntilChanged().collect { transcribing ->
        end()
        if (transcribing) task = application.beginBackgroundTaskWithExpirationHandler(::end)
    }
}

/** 音声と文字起こしを端末の外に出さないため、バックアップから外す */
private fun recordingsDirectory(): Path {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first()
    val root = "$support".toPath() / "recordings"
    fs.createDirectories(root)
    check(NSURL.fileURLWithPath("$root").setResourceValue(true, NSURLIsExcludedFromBackupKey, null)) {
        "録音をバックアップから外せません"
    }
    return root
}

private fun freeBytes(root: Path): Long {
    val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath("$root", null)
    return (attributes?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: error("空き容量を調べられません")
}

private suspend fun requestMicrophone(): Boolean = suspendCancellableCoroutine { continuation ->
    AVAudioApplication.requestRecordPermissionWithCompletionHandler { continuation.resume(it) }
}

private suspend fun authenticate(): AuthResult {
    val context = LAContext()
    // 端末のパスコードが設定されていなければfalseになる
    if (!context.canEvaluatePolicy(LAPolicyDeviceOwnerAuthentication, null)) return AuthResult.NotConfigured
    return suspendCancellableCoroutine { continuation ->
        context.evaluatePolicy(LAPolicyDeviceOwnerAuthentication, "録音と文字起こしを開きます") { success, _ ->
            continuation.resume(if (success) AuthResult.Success else AuthResult.Failed)
        }
    }
}
