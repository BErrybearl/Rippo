package dev.rippo.app.data.api

import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SessionHeartbeatTest {

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class JvmCipher : CipherEngine {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val rng = SecureRandom()
        override fun encrypt(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val body = cipher.doFinal(plain)
            return ByteArray(1 + iv.size + body.size).apply {
                this[0] = iv.size.toByte()
                System.arraycopy(iv, 0, this, 1, iv.size)
                System.arraycopy(body, 0, this, 1 + iv.size, body.size)
            }
        }
        override fun decrypt(cipher: ByteArray): ByteArray {
            val ivLen = cipher[0].toInt() and 0xFF
            val jce = Cipher.getInstance("AES/GCM/NoPadding")
            jce.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, cipher.copyOfRange(1, 1 + ivLen)))
            return jce.doFinal(cipher.copyOfRange(1 + ivLen, cipher.size))
        }
    }

    private lateinit var server: MockWebServer
    private lateinit var store: SecureCookieStore
    private lateinit var heartbeat: SessionHeartbeat

    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = SecureCookieStore(InMemoryStorage(), JvmCipher(), nowMs = { now })
        store.saveEntries(
            uid = "100001",
            entries = listOf(CookieEntry("SUB", "seed_sub", domain = ".weibo.cn", path = "/"))
        )
        val httpClient = CookieHeaderInterceptor.newOkHttpClient(store, allowLocalhostHttp = true)
        heartbeat = SessionHeartbeat(
            httpClient = httpClient,
            cookieStore = store,
            mobileBaseUrl = server.url("").toString().trimEnd('/'),
            nowMs = { now }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun configJson(uid: String, st: String): String =
        """{"ok":1,"data":{"login":true,"uid":"$uid","st":"$st"}}"""

    @Test
    fun successAbsorbsRootCookiesVerifiesUidAndRefreshesStWithTtl() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setHeader("Set-Cookie", "ROTATED=root_rotated; Path=/")
                .setBody("<html>ok</html>")
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(configJson("100001", "fresh_st_token"))
        )

        val result = heartbeat.check()
        assertTrue(result.success)
        assertEquals("100001", result.uid)
        assertEquals("fresh_st_token", result.xsrfToken)
        assertEquals("fresh_st_token", store.getXsrfTokenFor("m.weibo.cn"))
        assertEquals("100001", store.getUid())
        assertTrue(store.hasValidSession())

        val first = server.takeRequest()
        assertEquals("/", first.path)
        val second = server.takeRequest()
        assertEquals("/api/config", second.path)

        // st lives for (about) 8 minutes from the injected clock.
        now += SecureCookieStore.XSRF_TTL_MS + 1
        assertNull(store.getXsrfTokenFor("m.weibo.cn"))
        assertTrue(store.hasValidSession())
    }

    @Test
    fun riskStatusesAreClassifiedAndSessionIsNotCleared() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))
        server.enqueue(MockResponse().setResponseCode(418).setBody("<html>risk</html>"))

        val result418 = heartbeat.check()
        assertFalse(result418.success)
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, result418.failureKind)
        assertEquals(418, result418.httpStatus)
        assertTrue(store.hasValidSession())

        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))
        server.enqueue(MockResponse().setResponseCode(432).setBody("<html>risk</html>"))
        val result432 = heartbeat.check()
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, result432.failureKind)
        assertTrue(store.hasValidSession())
    }

    @Test
    fun html200AndOkMinus100AreNotTreatedAsLogout() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>please verify</html>")
        )
        val htmlResult = heartbeat.check()
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, htmlResult.failureKind)
        assertTrue(store.hasValidSession())

        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"ok":-100,"msg":"hidden server text"}""")
        )
        val minus100 = heartbeat.check()
        assertEquals(OnlineFailureKind.NEED_LOGIN, minus100.failureKind)
        assertTrue(store.hasValidSession())
        assertEquals("seed_sub", store.getCookies()["SUB"])
    }

    @Test
    fun blankUidFailsLoginVerification() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"ok":1,"data":{"login":false,"uid":"","st":""}}""")
        )
        val result = heartbeat.check()
        assertFalse(result.success)
        assertEquals(OnlineFailureKind.NEED_LOGIN, result.failureKind)
    }

    @Test
    fun concurrentChecksAreCoalescedIntoOneRound() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(configJson("100001", "tok")))
        val first = async { heartbeat.check() }
        val second = async { heartbeat.check() }
        assertTrue(first.await().success)
        assertTrue(second.await().success)
        // Single-flight: two concurrent callers share one 2-request round, not two.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun accountSwitchInvalidatesFreshWindowAndForcesRecheck() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(configJson("100001", "tok1")))
        assertTrue(heartbeat.check().success)
        assertFalse(heartbeat.shouldRefresh())

        // Account switch inside the fresh window: cached success must not be reused.
        store.saveEntries(
            uid = "100002",
            entries = listOf(CookieEntry("SUB", "sub_two", domain = ".weibo.cn", path = "/"))
        )
        assertTrue(heartbeat.shouldRefresh())

        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(configJson("100002", "tok2")))
        val result = heartbeat.check(force = false)
        assertTrue(result.success)
        assertEquals("100002", result.uid)
        assertEquals("tok2", store.getXsrfTokenFor("m.weibo.cn"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun shouldRefreshHonoursFreshWindow() = runTest {
        assertTrue(heartbeat.shouldRefresh())
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(configJson("100001", "tok")))
        assertTrue(heartbeat.check().success)
        assertFalse(heartbeat.shouldRefresh())
        now += SecureCookieStore.XSRF_TTL_MS
        assertTrue(heartbeat.shouldRefresh())
    }
}
