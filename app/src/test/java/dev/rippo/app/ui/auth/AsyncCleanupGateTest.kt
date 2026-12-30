package dev.rippo.app.ui.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AsyncCleanupGateTest {

    @Test
    fun storageClearsOnlyAfterCookieCallbackSucceeds() = runBlocking {
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete ->
                events += "cookies-start"
                events += "cookies-done"
                onComplete(true)
            },
            clearWebStorageData = { events += "storage-cleared" },
        )

        assertTrue(gate.run())
        assertEquals(listOf("cookies-start", "cookies-done", "storage-cleared"), events)
    }

    @Test
    fun cookieCallbackFalseMeansAlreadyCleanAndSucceeds() = runBlocking {
        // Android removeAllCookies 在无 Cookie 可删时正常回调 false：已清理干净，须继续清其余存储。
        val events = mutableListOf<String>()
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete ->
                events += "cookies-callback-false"
                onComplete(false)
            },
            clearWebStorageData = { events += "storage-cleared" },
        )

        assertTrue(gate.run())
        assertEquals(listOf("cookies-callback-false", "storage-cleared"), events)
    }

    @Test
    fun delayedCookieCallbackWithinTimeoutSucceeds() = runBlocking {
        var storageCleared = false
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete ->
                Thread {
                    Thread.sleep(30)
                    onComplete(false)
                }.start()
            },
            clearWebStorageData = { storageCleared = true },
            timeoutMs = 2_000,
        )

        assertTrue(gate.run())
        assertTrue(storageCleared)
    }

    @Test
    fun missingCookieCallbackTimesOutAsFailure() = runBlocking {
        var storageCleared = false
        val gate = AsyncCleanupGate(
            removeAllCookies = { _ -> /* 永不回调 */ },
            clearWebStorageData = { storageCleared = true },
            timeoutMs = 150,
        )

        assertFalse(gate.run())
        assertFalse(storageCleared)
    }

    @Test
    fun storageExceptionIsFailureNotSuccess() = runBlocking {
        val gate = AsyncCleanupGate(
            removeAllCookies = { onComplete -> onComplete(true) },
            clearWebStorageData = { throw IllegalStateException("storage boom") },
        )

        assertFalse(gate.run())
    }

    @Test
    fun synchronousCookieRemovalExceptionIsFailure() = runBlocking {
        var storageCleared = false
        val gate = AsyncCleanupGate(
            removeAllCookies = { throw IllegalStateException("manager boom") },
            clearWebStorageData = { storageCleared = true },
        )

        assertFalse(gate.run())
        assertFalse(storageCleared)
    }
}
