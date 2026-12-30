package dev.rippo.app

import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.data.local.SessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * R1-4: verifies the in-memory session cache, redacted snapshot flow and
 * ABSENT vs DECRYPT_FAILED attribution with a real JVM AES-GCM engine and a
 * counting storage (no mocked cache behaviour).
 */
class SecureCookieStoreCacheTest {

    private class CountingStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        val getStringCalls = AtomicInteger()
        val putStringCalls = AtomicInteger()
        val removeCalls = AtomicInteger()

        @Synchronized
        override fun getString(key: String): String? {
            getStringCalls.incrementAndGet()
            return map[key]
        }

        @Synchronized
        override fun putString(key: String, value: String) {
            putStringCalls.incrementAndGet()
            map[key] = value
        }

        @Synchronized
        override fun remove(key: String) {
            removeCalls.incrementAndGet()
            map.remove(key)
        }

        @Synchronized
        override fun clear() {
            map.clear()
        }

        @Synchronized
        fun seed(key: String, value: String) {
            map[key] = value
        }
    }

    private class JvmAesGcmCipherEngine : CipherEngine {
        private val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val rng = SecureRandom()
        val encryptCalls = AtomicInteger()
        val decryptCalls = AtomicInteger()

        override fun encrypt(plain: ByteArray): ByteArray {
            encryptCalls.incrementAndGet()
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plain)
            return ByteArray(1 + iv.size + encrypted.size).apply {
                this[0] = iv.size.toByte()
                System.arraycopy(iv, 0, this, 1, iv.size)
                System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
            }
        }

        override fun decrypt(cipher: ByteArray): ByteArray {
            decryptCalls.incrementAndGet()
            val ivLen = cipher[0].toInt() and 0xFF
            val iv = cipher.copyOfRange(1, 1 + ivLen)
            val body = cipher.copyOfRange(1 + ivLen, cipher.size)
            val jce = Cipher.getInstance("AES/GCM/NoPadding")
            jce.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return jce.doFinal(body)
        }
    }

    private class PlainCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }

    private class FailingStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        var failWrites = false
        var failRemove = false

        @Synchronized
        override fun getString(key: String): String? = map[key]

        @Synchronized
        override fun putString(key: String, value: String) {
            if (failWrites) throw IllegalStateException("simulated storage write failure")
            map[key] = value
        }

        @Synchronized
        override fun remove(key: String) {
            if (failRemove) throw IllegalStateException("simulated storage remove failure")
            map.remove(key)
        }

        @Synchronized
        override fun clear() {
            map.clear()
        }
    }

    private val fixedNow = 1_700_000_000_000L
    private val uidA = "100001"
    private val uidB = "100002"
    private val secretSub = "sub_secret_value_alpha"
    private val secretAlc = "alc_secret_value_beta"
    private val secretXsrf = "xsrf_secret_value_gamma"

    @Test
    fun firstReadDecryptsOnceThenMemoryCacheServesConcurrentReads() {
        val storage = CountingStorage()
        val cipher = JvmAesGcmCipherEngine()
        val writer = SecureCookieStore(storage, cipher, nowMs = { fixedNow })
        writer.saveEntries(
            uidA,
            listOf(
                CookieEntry("SUB", secretSub, domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", secretAlc, domain = ".sina.com.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", secretXsrf, domain = ".weibo.cn", path = "/"),
            )
        )
        assertEquals(1, cipher.encryptCalls.get())
        assertEquals(1, storage.putStringCalls.get())

        // New instance = cold start: the first read decrypts exactly once.
        storage.getStringCalls.set(0)
        storage.putStringCalls.set(0)
        storage.removeCalls.set(0)
        cipher.encryptCalls.set(0)
        cipher.decryptCalls.set(0)
        val store = SecureCookieStore(storage, cipher, nowMs = { fixedNow })
        assertEquals(0, cipher.decryptCalls.get())
        assertTrue(store.hasValidSession())
        assertEquals(1, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())

        // Repeated and concurrent reads are served from memory: zero extra
        // storage reads and zero extra KeyStore decryptions.
        val threads = 8
        val start = CountDownLatch(1)
        val errors = ConcurrentLinkedQueue<Throwable>()
        val pool = Executors.newFixedThreadPool(threads)
        repeat(threads) {
            pool.submit {
                start.await()
                try {
                    repeat(50) {
                        assertTrue(store.hasValidSession())
                        assertEquals(uidA, store.getUid())
                        assertTrue(store.hasAlc())
                        val header = store.headerFor("m.weibo.cn", "/", true)
                        assertNotNull(header)
                        assertTrue(header!!.contains("SUB=$secretSub"))
                        assertTrue(header.contains("ALC=$secretAlc"))
                        assertEquals(secretXsrf, store.getXsrfToken())
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertTrue("concurrent reads must not fail: $errors", errors.isEmpty())
        assertEquals(1, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())
    }

    @Test
    fun writesAndClearUpdateCacheWithoutRedecryptingStorage() {
        val storage = CountingStorage()
        val cipher = JvmAesGcmCipherEngine()
        val store = SecureCookieStore(storage, cipher, nowMs = { fixedNow })

        store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_v1", domain = ".weibo.cn", path = "/")))
        assertEquals(1, cipher.encryptCalls.get())
        // Empty storage was loaded once (ABSENT) before the write; no decrypt.
        assertEquals(0, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())

        assertTrue(store.hasValidSession())
        assertEquals("sub_v1", store.getCookies()["SUB"])
        assertEquals("sub_v1", store.entries().first { it.name == "SUB" }.value)
        assertEquals(0, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())

        // RMW write uses the cache, re-encrypts once, and refreshes it.
        store.putCookies(uidA, listOf(CookieEntry("SUB", "sub_v2", domain = ".weibo.cn", path = "/")))
        assertEquals(2, cipher.encryptCalls.get())
        assertEquals(2, storage.putStringCalls.get())
        assertEquals(0, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())
        assertEquals("sub_v2", store.getCookies()["SUB"])

        // Clear penetrates storage once, then leaves a cached ABSENT state.
        store.clearSession()
        assertEquals(1, storage.removeCalls.get())
        assertFalse(store.hasValidSession())
        assertNull(store.getUid())
        assertNull(store.getCookieHeader())
        assertTrue(store.getCookies().isEmpty())
        assertEquals(0, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())

        // A new write after clear populates the cache again; reads still do not decrypt.
        store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_v3", domain = ".weibo.cn", path = "/")))
        assertEquals(3, cipher.encryptCalls.get())
        assertEquals("sub_v3", store.getCookies()["SUB"])
        assertEquals(0, cipher.decryptCalls.get())
        assertEquals(1, storage.getStringCalls.get())
    }

    @Test
    fun sessionSnapshotFlowIsRedactedAndTracksWritesSwitchesAndClears() {
        val storage = CountingStorage()
        val cipher = JvmAesGcmCipherEngine()
        val store = SecureCookieStore(storage, cipher, nowMs = { fixedNow })

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val observed = mutableListOf<SessionSnapshot>()
        val job = scope.launch {
            store.sessionSnapshotFlow.collect { observed.add(it) }
        }
        try {
            assertEquals(SessionSnapshot(), store.sessionSnapshotFlow.value)
            assertEquals(SessionStatus.ABSENT, store.sessionStatus())
            assertEquals(0, cipher.decryptCalls.get())

            store.saveEntries(
                uidA,
                listOf(
                    CookieEntry("SUB", secretSub, domain = ".weibo.cn", path = "/"),
                    CookieEntry("ALC", secretAlc, domain = ".sina.com.cn", path = "/"),
                    CookieEntry("XSRF-TOKEN", secretXsrf, domain = ".weibo.cn", path = "/"),
                )
            )
            val snapshot = store.sessionSnapshotFlow.value
            assertEquals(uidA, snapshot.uid)
            assertTrue(snapshot.hasValidSession)
            assertTrue(snapshot.hasAlc)
            assertEquals(snapshot, observed.last())

            // The snapshot type carries exactly uid / hasValidSession / hasAlc
            // and never renders credential material.
            val instanceFields = SessionSnapshot::class.java.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }
                .map { it.name }
                .toSet()
            assertEquals(setOf("uid", "hasValidSession", "hasAlc"), instanceFields)
            val rendered = snapshot.toString()
            listOf(secretSub, secretAlc, secretXsrf).forEach { secret ->
                assertFalse("snapshot must not contain credentials: $secret", rendered.contains(secret))
            }
            assertFalse(rendered.contains("CookieEntry"))
            assertFalse(rendered.contains("SUB="))
            assertFalse(rendered.contains("ALC="))

            // ALC-only account: has ALC but is not a valid login session.
            store.saveEntries(uidB, listOf(CookieEntry("ALC", "alc_only_b", domain = ".sina.com.cn", path = "/")))
            val alcOnly = store.sessionSnapshotFlow.value
            assertEquals(uidB, alcOnly.uid)
            assertFalse(alcOnly.hasValidSession)
            assertTrue(alcOnly.hasAlc)
            assertFalse(alcOnly.toString().contains("alc_only_b"))

            // Switching the active uid keeps the snapshot coherent.
            assertTrue(store.switchUid(uidA))
            val switched = store.sessionSnapshotFlow.value
            assertEquals(uidA, switched.uid)
            assertTrue(switched.hasValidSession)
            assertTrue(switched.hasAlc)

            // clearUid drops the active account; the snapshot must not fall back to B.
            store.clearUid(uidA)
            val afterClearUid = store.sessionSnapshotFlow.value
            assertNull(afterClearUid.uid)
            assertFalse(afterClearUid.hasValidSession)
            assertFalse(afterClearUid.hasAlc)

            // clearSession resets the snapshot to neutral.
            store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_again", domain = ".weibo.cn", path = "/")))
            assertTrue(store.sessionSnapshotFlow.value.hasValidSession)
            store.clearSession()
            assertEquals(SessionSnapshot(), store.sessionSnapshotFlow.value)
            assertEquals(SessionStatus.ABSENT, store.sessionStatus())
            assertEquals(0, cipher.decryptCalls.get())
        } finally {
            job.cancel()
            scope.cancel()
        }
    }

    @Test
    fun absentAndDecryptFailedAreExplicitlyDistinguished() {
        // ABSENT: nothing stored, no decrypt attempted.
        val emptyStorage = CountingStorage()
        val emptyCipher = JvmAesGcmCipherEngine()
        val emptyStore = SecureCookieStore(emptyStorage, emptyCipher, nowMs = { fixedNow })
        assertEquals(SessionStatus.ABSENT, emptyStore.sessionStatus())
        assertFalse(emptyStore.hasValidSession())
        assertNull(emptyStore.getUid())
        assertTrue(emptyStore.getCookies().isEmpty())
        assertEquals(0, emptyCipher.decryptCalls.get())
        assertEquals(1, emptyStorage.getStringCalls.get())
        // Cached ABSENT: further reads do not touch storage again.
        assertEquals(SessionStatus.ABSENT, emptyStore.sessionStatus())
        assertNull(emptyStore.getCookieHeader())
        assertEquals(1, emptyStorage.getStringCalls.get())

        // DECRYPT_FAILED: record encrypted under key A, read back under rotated key B.
        val storage = CountingStorage()
        val writerCipher = JvmAesGcmCipherEngine()
        val writer = SecureCookieStore(storage, writerCipher, nowMs = { fixedNow })
        writer.saveEntries(
            uidA,
            listOf(
                CookieEntry("SUB", "sub_under_old_key", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_under_old_key", domain = ".sina.com.cn", path = "/"),
            )
        )
        val rotatedCipher = JvmAesGcmCipherEngine()
        val store = SecureCookieStore(storage, rotatedCipher, nowMs = { fixedNow })

        assertEquals(SessionStatus.DECRYPT_FAILED, store.sessionStatus())
        assertEquals(1, rotatedCipher.decryptCalls.get())
        // Legacy public APIs stay compatible and fail closed.
        assertFalse(store.hasValidSession())
        assertFalse(store.hasAlc())
        assertNull(store.getUid())
        assertNull(store.getCookieHeader())
        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertNull(store.getXsrfToken())
        assertTrue(store.getCookies().isEmpty())
        assertTrue(store.entries().isEmpty())
        // Snapshot stays neutral on failure and never leaks ciphertext.
        assertEquals(SessionSnapshot(), store.sessionSnapshotFlow.value)
        // The failure is cached: repeated reads do not hammer AndroidKeyStore.
        assertEquals(SessionStatus.DECRYPT_FAILED, store.sessionStatus())
        assertFalse(store.hasValidSession())
        assertEquals(1, rotatedCipher.decryptCalls.get())

        // Explicit clear converts the failed state into a clean ABSENT state.
        store.clearSession()
        assertEquals(SessionStatus.ABSENT, store.sessionStatus())
        assertEquals(1, rotatedCipher.decryptCalls.get())

        // A later successful write recovers the store.
        store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_after_recovery", domain = ".weibo.cn", path = "/")))
        assertEquals(SessionStatus.PRESENT, store.sessionStatus())
        assertTrue(store.hasValidSession())
        assertEquals(uidA, store.sessionSnapshotFlow.value.uid)
        assertEquals(1, rotatedCipher.decryptCalls.get())
    }

    @Test
    fun unreadablePayloadIsDecryptFailedNotAbsent() {
        val storage = CountingStorage()
        val store = SecureCookieStore(storage, PlainCipher(), nowMs = { fixedNow })
        val garbage = Base64.getEncoder().encodeToString("not-json-at-all".toByteArray(Charsets.UTF_8))
        storage.seed(SecureCookieStore.KEY_SESSION_ENC, garbage)

        assertEquals(SessionStatus.DECRYPT_FAILED, store.sessionStatus())
        assertFalse(store.hasValidSession())
        assertNull(store.getUid())
        assertEquals(SessionSnapshot(), store.sessionSnapshotFlow.value)
    }

    @Test
    fun cachePreservesMultiAccountIsolation() {
        val storage = CountingStorage()
        val cipher = JvmAesGcmCipherEngine()
        val store = SecureCookieStore(storage, cipher, nowMs = { fixedNow })

        store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_account_a", domain = ".weibo.cn", path = "/")))
        store.saveEntries(uidB, listOf(CookieEntry("SUB", "sub_account_b", domain = ".weibo.cn", path = "/")))

        assertTrue(store.switchUid(uidA))
        assertEquals("SUB=sub_account_a", store.headerFor("m.weibo.cn", "/", true))
        assertEquals(uidA, store.getUid())

        assertTrue(store.switchUid(uidB))
        assertEquals("SUB=sub_account_b", store.headerFor("m.weibo.cn", "/", true))
        assertEquals(uidB, store.getUid())

        // Every write refreshed the cache; no read ever needed to decrypt.
        assertEquals(0, cipher.decryptCalls.get())
    }

    @Test
    fun failedStorageWriteOrClearKeepsPreviousCacheState() {
        val storage = FailingStorage()
        val store = SecureCookieStore(storage, PlainCipher(), nowMs = { fixedNow })
        store.saveEntries(uidA, listOf(CookieEntry("SUB", "sub_committed", domain = ".weibo.cn", path = "/")))

        storage.failWrites = true
        val writeResult = runCatching {
            store.putCookies(uidA, listOf(CookieEntry("SUB", "sub_not_committed", domain = ".weibo.cn", path = "/")))
        }
        assertTrue(writeResult.isFailure)
        assertEquals("SUB=sub_committed", store.headerFor("m.weibo.cn", "/", true))
        assertEquals(uidA, store.sessionSnapshotFlow.value.uid)

        storage.failWrites = false
        storage.failRemove = true
        val clearResult = runCatching { store.clearSession() }
        assertTrue(clearResult.isFailure)
        assertTrue(store.hasValidSession())
        assertEquals(uidA, store.getUid())
        assertEquals(uidA, store.sessionSnapshotFlow.value.uid)

        storage.failRemove = false
        store.clearSession()
        assertFalse(store.hasValidSession())
        assertNull(store.getUid())
        assertEquals(SessionSnapshot(), store.sessionSnapshotFlow.value)
    }

    @Test
    fun concurrentReadsAndWritesStayConsistent() {
        val storage = CountingStorage()
        val cipher = JvmAesGcmCipherEngine()
        val store = SecureCookieStore(storage, cipher, nowMs = { fixedNow })
        store.saveEntries(uidA, listOf(CookieEntry("SUB", "seed_sub", domain = ".weibo.cn", path = "/")))

        val errors = ConcurrentLinkedQueue<Throwable>()
        val writerCount = 2
        val perWriter = 12
        val start = CountDownLatch(1)
        val writersDone = CountDownLatch(writerCount)
        val pool = Executors.newFixedThreadPool(8)
        repeat(writerCount) { writer ->
            pool.submit {
                start.await()
                try {
                    for (i in 0 until perWriter) {
                        store.putCookies(
                            uidA,
                            listOf(CookieEntry("W${writer}_$i", "value_${writer}_$i", domain = ".weibo.cn", path = "/"))
                        )
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                } finally {
                    writersDone.countDown()
                }
            }
        }
        repeat(6) {
            pool.submit {
                start.await()
                try {
                    while (!writersDone.await(1, TimeUnit.MILLISECONDS)) {
                        val header = store.headerFor("m.weibo.cn", "/", true)
                        assertNotNull(header)
                        assertTrue(header!!.contains("SUB=seed_sub"))
                        assertTrue(store.hasValidSession())
                        val snapshot = store.sessionSnapshotFlow.value
                        assertEquals(uidA, snapshot.uid)
                        assertTrue(snapshot.hasValidSession)
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }
        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertTrue("concurrent reads/writes must not fail: $errors", errors.isEmpty())

        val entries = store.entries()
        assertEquals(writerCount * perWriter, entries.count { it.name.startsWith("W") })
        assertEquals("seed_sub", entries.first { it.name == "SUB" }.value)
        assertEquals(0, cipher.decryptCalls.get())
    }
}
