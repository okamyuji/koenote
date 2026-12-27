@file:OptIn(ExperimentalForeignApi::class)

package work.okamyuji.koenote

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatInt16
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
import platform.AVFAudio.setActive
import platform.Foundation.NSError
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSRecursiveLock
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.darwin.NSObjectProtocol
import work.okamyuji.koenote.core.Microphone
import work.okamyuji.koenote.core.SAMPLE_RATE

private const val TAP_FRAMES = 4096u

class IosMicrophone : Microphone {
    private val session = AVAudioSession.sharedInstance()
    private val target = AVAudioFormat(AVAudioPCMFormatInt16, SAMPLE_RATE.toDouble(), 1u, true)
    private val observers = mutableListOf<NSObjectProtocol>()
    private var engine: AVAudioEngine? = null
    private var listener: Microphone.Listener? = null
    private var interrupted = false

    /** 止める処理は背面、OSからの知らせはメインで動く。重なると、止めたマイクを開き直してしまう */
    private val lock = NSRecursiveLock()

    override fun start(listener: Microphone.Listener) = locked {
        this.listener = listener
        interrupted = false
        observe(AVAudioSessionInterruptionNotification) { notification ->
            val type = (notification.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
            if (type == AVAudioSessionInterruptionTypeBegan) interrupt() else resume()
        }
        // イヤホンの抜き差しなどで入力の形式が変わると、エンジンは止まる
        observe(AVAudioEngineConfigurationChangeNotification) { resume() }
        observe(AVAudioSessionMediaServicesWereResetNotification) { resume() }
        observe(UIApplicationDidBecomeActiveNotification) { if (interrupted) resume() }
        open()
    }

    override fun stop() = locked {
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        observers.clear()
        close()
        listener = null
        session.setActive(false, null)
        Unit
    }

    private fun locked(action: () -> Unit) {
        lock.lock()
        try {
            action()
        } finally {
            lock.unlock()
        }
    }

    private fun observe(name: String?, handle: (NSNotification) -> Unit) {
        observers += NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) {
            locked { if (it != null && listener != null) handle(it) }
        }
    }

    private fun interrupt() {
        if (interrupted) return
        interrupted = true
        close()
        listener?.onInterrupted(true)
    }

    private fun resume() {
        close()
        val reopened = runCatching { open() }.isSuccess
        if (reopened == interrupted) listener?.onInterrupted(!reopened)
        interrupted = !reopened
    }

    private fun open() {
        throwing { session.setCategory(AVAudioSessionCategoryRecord, it) }
        throwing { session.setActive(true, it) }
        val opened = AVAudioEngine()
        val input = opened.inputNode
        val format = input.outputFormatForBus(0u)
        check(format.sampleRate > 0) { "マイクを使えません" }
        val converter = AVAudioConverter(format, target)
        input.installTapOnBus(0u, TAP_FRAMES, format) { buffer, _ -> if (buffer != null) forward(converter, buffer) }
        throwing { opened.startAndReturnError(it) }
        engine = opened
    }

    private fun close() {
        engine?.inputNode?.removeTapOnBus(0u)
        engine?.stop()
        engine = null
    }

    private fun forward(converter: AVAudioConverter, buffer: AVAudioPCMBuffer) {
        val capacity = (buffer.frameLength.toDouble() * SAMPLE_RATE / buffer.format.sampleRate).toInt() + 64
        val output = AVAudioPCMBuffer(target, capacity.toUInt())
        var given = false
        converter.convertToBuffer(output, null) { _, status ->
            status?.pointed?.value = if (given) AVAudioConverterInputStatus_NoDataNow else AVAudioConverterInputStatus_HaveData
            if (given) null else buffer.also { given = true }
        }
        val samples = output.int16ChannelData?.get(0) ?: return
        val count = output.frameLength.toInt()
        listener?.onPcm(ShortArray(count) { samples[it] }, count)
    }
}

@OptIn(BetaInteropApi::class)
private fun throwing(call: (kotlinx.cinterop.CPointer<ObjCObjectVar<NSError?>>) -> Boolean) = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    check(call(error.ptr)) { error.value?.localizedDescription ?: "マイクを使えません" }
}
