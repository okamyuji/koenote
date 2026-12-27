package work.okamyuji.koenote.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockTest {
    private var calls = 0
    private var result: suspend () -> AuthResult = { AuthResult.Success }
    private val lock = AppLock {
        calls++
        result()
    }

    @Test
    fun `起動した直後は施錠している`() {
        assertEquals(LockState.Locked, lock.state.value)
        assertEquals(0, calls)
    }

    @Test
    fun `認証に成功したときだけ解錠する`() = runTest {
        result = { AuthResult.Failed }
        lock.unlock()
        assertEquals(LockState.Locked, lock.state.value)
        result = { AuthResult.Success }
        lock.unlock()
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `画面ロックのない端末では中身を開かず知らせる`() = runTest {
        result = { AuthResult.NotConfigured }
        lock.unlock()
        assertEquals(LockState.NotConfigured, lock.state.value)
        result = { AuthResult.Success }
        lock.unlock()
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `背面に回ると施錠しもう一度認証を求める`() = runTest {
        lock.unlock()
        lock.lock()
        assertEquals(LockState.Locked, lock.state.value)
        lock.unlock()
        assertEquals(2, calls)
    }

    @Test
    fun `解錠しているときは認証を求めない`() = runTest {
        lock.unlock()
        lock.unlock()
        assertEquals(1, calls)
    }

    @Test
    fun `認証の画面を重ねて出さない`() = runTest {
        val answer = CompletableDeferred<AuthResult>()
        result = { answer.await() }
        repeat(2) { launch { lock.unlock() } }
        runCurrent()
        lock.lock()
        launch { lock.unlock() }
        runCurrent()
        assertEquals(1, calls)
        answer.complete(AuthResult.Success)
        runCurrent()
        assertEquals(LockState.Unlocked, lock.state.value)
    }

    @Test
    fun `認証が途中で壊れても次の認証を求められる`() = runTest {
        result = { error("壊れた") }
        assertFailsWith<IllegalStateException> { lock.unlock() }
        result = { AuthResult.Success }
        lock.unlock()
        assertEquals(LockState.Unlocked, lock.state.value)
    }
}
