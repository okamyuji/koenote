package work.okamyuji.koenote

import android.Manifest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import work.okamyuji.koenote.core.Microphone
import work.okamyuji.koenote.core.SAMPLE_RATE
import kotlin.concurrent.thread

private const val BLOCK_SAMPLES = 1600
private const val REOPEN_MS = 1000L

/** 処理が一時的に止まっても欠けないよう、4秒分をOS側に溜められるようにする */
private const val BUFFER_BYTES = SAMPLE_RATE * 2 * 4

class AndroidMicrophone : Microphone {
    @Volatile
    private var recorder: AudioRecord? = null

    /** 電話などで、OSがこのアプリに無音を渡している間はtrue */
    @Volatile
    private var silenced = false

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun start(listener: Microphone.Listener) {
        recorder = open(listener)
        thread(name = "microphone") { read(listener) }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun open(listener: Microphone.Listener): AudioRecord {
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            BUFFER_BYTES,
        )
        try {
            begin(record, listener)
        } catch (e: IllegalStateException) {
            record.release()
            throw e
        }
        return record
    }

    private fun begin(record: AudioRecord, listener: Microphone.Listener) {
        check(record.state == AudioRecord.STATE_INITIALIZED) { "マイクを使えません" }
        silenced = false
        record.registerAudioRecordingCallback(Runnable::run, object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                val now = record.activeRecordingConfiguration?.isClientSilenced ?: return
                if (now != silenced) listener.onInterrupted(now)
                silenced = now
            }
        })
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "ほかのアプリがマイクを使っています" }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun read(listener: Microphone.Listener) {
        val buffer = ShortArray(BLOCK_SAMPLES)
        while (true) {
            val record = recorder ?: return
            val count = record.read(buffer, 0, buffer.size)
            when {
                count < 0 -> reopen(record, listener)
                !silenced -> listener.onPcm(buffer, count)
            }
            if (recorder !== record) record.release()
        }
    }

    /** OSの音声機能が再起動すると読めなくなるので、止めるまで開き直しを試す */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun reopen(broken: AudioRecord, listener: Microphone.Listener) {
        listener.onInterrupted(true)
        while (recorder === broken) {
            Thread.sleep(REOPEN_MS)
            val opened = runCatching { open(listener) }.getOrNull() ?: continue
            synchronized(this) {
                if (recorder === broken) recorder = opened else opened.release()
            }
            listener.onInterrupted(false)
        }
    }

    override fun stop() {
        synchronized(this) {
            val record = recorder ?: return
            recorder = null
            record.stop()
        }
    }
}
