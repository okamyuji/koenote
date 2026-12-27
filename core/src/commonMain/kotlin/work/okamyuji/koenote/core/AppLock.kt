package work.okamyuji.koenote.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/** [NotConfigured]は、端末に画面ロックが設定されていない */
enum class AuthResult { Success, Failed, NotConfigured }

enum class LockState { Locked, Unlocked, NotConfigured }

/** 起動時と、背面から戻ったときに認証を求める */
class AppLock(private val authenticate: suspend () -> AuthResult) {
    private val current = MutableStateFlow(LockState.Locked)
    private val asking = Mutex()

    val state: StateFlow<LockState> = current.asStateFlow()

    suspend fun unlock() {
        if (current.value == LockState.Unlocked || !asking.tryLock()) return
        try {
            current.value = when (authenticate()) {
                AuthResult.Success -> LockState.Unlocked
                AuthResult.Failed -> LockState.Locked
                AuthResult.NotConfigured -> LockState.NotConfigured
            }
        } finally {
            asking.unlock()
        }
    }

    fun lock() {
        current.value = LockState.Locked
    }
}
