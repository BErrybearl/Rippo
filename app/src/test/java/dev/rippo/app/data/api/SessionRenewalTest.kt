package dev.rippo.app.data.api

import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SessionRenewalTest {

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    /** 测试用的可逆「加密」：只验证存取语义，不检验 AndroidKeyStore 实现。 */
    private class PlainCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }

    private var now = 1_700_000_000_000L

    private fun storeWithAlc(uid: String = "100001"): SecureCookieStore {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            uid,
            listOf(
                CookieEntry("ALC", "alc_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "alf_secret", domain = ".sina.com.cn", path = "/"),
            )
        )
        return store
    }

    private class CountingRenewal(
        private val onRenew: suspend (Int) -> HeartbeatResult,
    ) : SessionRenewal {
        var calls: Int = 0
        override suspend fun renew(): HeartbeatResult {
            calls++
            return onRenew(calls)
        }
    }

    @Test
    fun noAlcSkipsRenewalEntirelyWithoutIssuingRequest() = runTest {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "valid_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUBP", "subp_only", domain = ".weibo.cn", path = "/"),
            )
        )
        val renewal = CountingRenewal { HeartbeatResult(success = true) }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        assertFalse(store.hasAlc())
        assertFalse(coordinator.shouldAttempt())
        val result = coordinator.maybeRenew()
        assertFalse(result.attempted)
        assertFalse(result.renewed)
        assertEquals(0, renewal.calls)
        assertTrue(store.hasValidSession())
    }

    @Test
    fun failureBacksOffExponentiallyAndNeverClearsSession() = runTest {
        val store = storeWithAlc()
        val before = store.entries().toSet()
        val renewal = CountingRenewal {
            HeartbeatResult(success = false, failureKind = OnlineFailureKind.NEED_LOGIN)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        // 第一次立即尝试；失败只归因，不清空任何凭据/账号桶。
        val first = coordinator.maybeRenew()
        assertTrue(first.attempted)
        assertFalse(first.renewed)
        assertEquals(OnlineFailureKind.NEED_LOGIN, first.failureKind)
        assertEquals(1, renewal.calls)
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())
        assertEquals(before, store.entries().toSet())
        assertFalse(store.hasValidSession())

        // 冷却期内不再发请求。
        now += MIN - 1
        assertFalse(coordinator.shouldAttempt())
        val skipped = coordinator.maybeRenew()
        assertFalse(skipped.attempted)
        assertEquals(1, renewal.calls)
        assertTrue(skipped.cooldownRemainingMs > 0)

        // 到达最小间隔后第二次尝试；连续失败后冷却翻倍。
        now += 1
        assertTrue(coordinator.shouldAttempt())
        val second = coordinator.maybeRenew()
        assertTrue(second.attempted)
        assertEquals(2, renewal.calls)

        now += MIN
        assertFalse(coordinator.shouldAttempt())
        val cooling = coordinator.maybeRenew()
        assertFalse(cooling.attempted)
        assertEquals(2, renewal.calls)

        now += MIN
        assertTrue(coordinator.shouldAttempt())
        val third = coordinator.maybeRenew()
        assertTrue(third.attempted)
        assertEquals(3, renewal.calls)

        // 多次失败后依旧保留 ALC/SUBP/ALF 与 uid 桶。
        assertEquals(before, store.entries().toSet())
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())
    }

    @Test
    fun successResetsBackoffAndReturnsHeartbeatAttribution() = runTest {
        val store = storeWithAlc()
        val renewal = CountingRenewal { call ->
            if (call == 1) {
                HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
            } else {
                HeartbeatResult(success = true, uid = "100001", xsrfToken = "fresh_st")
            }
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        assertFalse(coordinator.maybeRenew().renewed)
        now += MIN
        val ok = coordinator.maybeRenew()
        assertTrue(ok.attempted)
        assertTrue(ok.renewed)
        assertEquals("100001", ok.heartbeat?.uid)
        assertEquals("fresh_st", ok.heartbeat?.xsrfToken)
        // success 后失败计数归零：再等最小间隔即可再次尝试（不是翻倍冷却）。
        now += MIN - 1
        assertFalse(coordinator.shouldAttempt())
        now += 1
        assertTrue(coordinator.shouldAttempt())
        // toString 不泄露 token 原文。
        assertFalse(ok.toString().contains("fresh_st"))
        assertFalse(ok.heartbeat.toString().contains("fresh_st"))
    }

    @Test
    fun concurrentCallsAreSingleFlight() = runTest {
        val store = storeWithAlc()
        val renewal = CountingRenewal {
            delay(10)
            HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        val first = async { coordinator.maybeRenew() }
        val second = async { coordinator.maybeRenew() }
        val results = listOf(first.await(), second.await())

        assertEquals(1, renewal.calls)
        assertEquals(1, results.count { it.attempted })
        assertEquals(1, results.count { !it.attempted })
        assertTrue(store.hasAlc())
    }

    @Test
    fun accountSwitchResetsCooldownForNewUid() = runTest {
        val store = storeWithAlc("100001")
        val renewal = CountingRenewal {
            HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        assertTrue(coordinator.maybeRenew().attempted)
        now += 1_000L
        assertFalse(coordinator.shouldAttempt())

        // 新账号（含 ALC）不受旧账号冷却阻塞；旧桶也不串号。
        store.saveEntries(
            "100002",
            listOf(
                CookieEntry("ALC", "alc_two", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUB", "sub_two", domain = ".weibo.cn", path = "/"),
            )
        )
        assertEquals("100002", store.getUid())
        assertTrue(coordinator.shouldAttempt())
        val second = coordinator.maybeRenew()
        assertTrue(second.attempted)
        assertEquals(2, renewal.calls)
        val header = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(header.contains("ALC=alc_two"))
        assertFalse(header.contains("alc_secret"))
    }

    @Test
    fun inPlaceAccountSwitchClearsInheritedBackoffSoNewAccountRetriesAfterMinInterval() = runTest {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            "100001",
            listOf(CookieEntry("ALC", "alc_one", domain = ".sina.com.cn", path = "/"))
        )
        store.saveEntries(
            "100002",
            listOf(CookieEntry("ALC", "alc_two", domain = ".sina.com.cn", path = "/"))
        )
        // 模拟原地切号路径：只调用 switchUid（不经过 coordinator.reset()）。
        assertTrue(store.switchUid("100001"))
        assertEquals("100001", store.getUid())

        val renewal = CountingRenewal {
            HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        // 旧账号连续失败 6 次：退避逐次翻倍到 32*MIN（320 分钟）。
        repeat(5) { index ->
            assertTrue("old uid attempt ${index + 1} should be allowed", coordinator.shouldAttempt())
            assertTrue(coordinator.maybeRenew().attempted)
            now += MIN * (1L shl index) // 10, 20, 40, 80, 160 分钟
        }
        assertTrue("old uid 6th attempt should be allowed", coordinator.shouldAttempt())
        assertTrue(coordinator.maybeRenew().attempted)
        assertEquals(6, renewal.calls)
        assertEquals(32 * MIN, coordinator.cooldownForFailures(6))
        assertFalse("old uid must be cooling down after 6 failures", coordinator.shouldAttempt())

        // 切到新账号（有 ALC）：立即放行首次尝试，且不继承旧账号的 320 分钟退避。
        assertTrue(store.switchUid("100002"))
        assertEquals("100002", store.getUid())
        assertTrue(coordinator.shouldAttempt())
        val firstNew = coordinator.maybeRenew()
        assertTrue(firstNew.attempted)
        assertFalse(firstNew.renewed)
        assertEquals(7, renewal.calls)
        // 新账号首次失败后冷却回到最小间隔 MIN，而不是旧账号的 32*MIN。
        assertEquals(MIN, firstNew.cooldownRemainingMs)
        assertFalse(coordinator.shouldAttempt())
        now += MIN - 1
        assertFalse(coordinator.shouldAttempt())
        now += 1
        assertTrue(coordinator.shouldAttempt())
        assertTrue(coordinator.maybeRenew().attempted)
        assertEquals(8, renewal.calls)
        // 新账号切回旧账号同样清零退避，不串号。
        assertTrue(store.switchUid("100001"))
        assertTrue(coordinator.shouldAttempt())
        assertTrue(coordinator.maybeRenew().attempted)
        assertEquals(9, renewal.calls)
        assertEquals(MIN, coordinator.maybeRenew().cooldownRemainingMs)
    }

    @Test
    fun renewalExceptionIsAttributedAndNeverPropagatesOrClearsStore() = runTest {
        val store = storeWithAlc()
        val before = store.entries().toSet()
        val renewal = CountingRenewal { throw IOException("synthetic network failure") }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        val result = coordinator.maybeRenew()
        assertTrue(result.attempted)
        assertFalse(result.renewed)
        assertEquals(OnlineFailureKind.OFFLINE, result.failureKind)
        assertEquals(1, renewal.calls)
        assertEquals(before, store.entries().toSet())
        assertTrue(store.hasAlc())
        assertTrue(result.toString().contains("OFFLINE"))
    }

    @Test
    fun resetClearsCooldownAfterRelogin() = runTest {
        val store = storeWithAlc()
        val renewal = CountingRenewal {
            HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )
        assertTrue(coordinator.maybeRenew().attempted)
        assertFalse(coordinator.shouldAttempt())
        coordinator.reset()
        assertTrue(coordinator.shouldAttempt())
        assertTrue(coordinator.maybeRenew().attempted)
        assertEquals(2, renewal.calls)
    }

    @Test
    fun heartbeatRenewalReusesVerifiedChainAndFailureBacksOffWithoutClearing() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val store = storeWithAlc()
            assertFalse(store.hasValidSession())
            assertTrue(store.hasAlc())
            val client = CookieHeaderInterceptor.newOkHttpClient(store, allowLocalhostHttp = true)
            val heartbeat = SessionHeartbeat(
                httpClient = client,
                cookieStore = store,
                mobileBaseUrl = server.url("").toString().trimEnd('/'),
                nowMs = { now },
            )
            val coordinator = SessionRenewalCoordinator(
                renewal = HeartbeatSessionRenewal(heartbeat),
                hasAlc = { store.hasAlc() },
                uidProvider = { store.getUid() },
                nowMs = { now },
                minRetryIntervalMs = MIN,
                maxBackoffIntervalMs = MAX,
            )

            // 风险页/临时失败：只归因，不清空 ALC/SUBP/ALF，也不算续期成功。
            server.enqueue(MockResponse().setResponseCode(200).setBody("<html>home</html>"))
            server.enqueue(MockResponse().setResponseCode(418).setBody("<html>risk</html>"))
            val failed = coordinator.maybeRenew()
            assertTrue(failed.attempted)
            assertFalse(failed.renewed)
            assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, failed.failureKind)
            assertEquals(2, server.requestCount)
            assertEquals("/", server.takeRequest().path)
            assertEquals("/api/config", server.takeRequest().path)
            assertTrue(store.hasAlc())
            assertTrue(store.entries().any { it.name == "ALC" && it.value == "alc_secret" })
            assertTrue(store.entries().any { it.name == "SUBP" && it.value == "subp_secret" })
            assertEquals("100001", store.getUid())

            // 冷却期内再次调用：不发请求。
            val skipped = coordinator.maybeRenew()
            assertFalse(skipped.attempted)
            assertTrue(skipped.cooldownRemainingMs > 0)
            assertEquals(2, server.requestCount)

            // 冷却结束：经已验证的 / + /api/config 链路成功刷新 st；凭据仍保留。
            now += MIN
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"ok":1,"data":{"login":true,"uid":"100001","st":"renewed_st"}}""")
            )
            val renewed = coordinator.maybeRenew()
            assertTrue(renewed.attempted)
            assertTrue(renewed.renewed)
            assertEquals("100001", renewed.heartbeat?.uid)
            assertEquals("renewed_st", store.getXsrfTokenFor("m.weibo.cn"))
            assertTrue(store.hasAlc())
            assertEquals(4, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun periodicRenewalIsDueOnlyAfter24HoursFromLastSuccess() = runTest {
        val store = storeWithAlc()
        val renewal = CountingRenewal { HeartbeatResult(success = true, uid = "100001") }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        // 尚无成功记录 → 算到点；首次成功写入 lastRenewedAtMs。
        assertTrue(coordinator.isPeriodicRenewalDue())
        val first = coordinator.maybeRenewIfDue()
        assertTrue(first.attempted)
        assertTrue(first.renewed)
        assertEquals(1, renewal.calls)
        assertEquals(now, coordinator.lastRenewedAtMs)

        // 未满 24h：不到点、不发请求。
        now += DAY - 1
        assertFalse(coordinator.isPeriodicRenewalDue())
        val skipped = coordinator.maybeRenewIfDue()
        assertFalse(skipped.attempted)
        assertEquals(1, renewal.calls)

        // 满 24h：到点，做一次例行续期。
        now += 1
        assertTrue(coordinator.isPeriodicRenewalDue())
        val second = coordinator.maybeRenewIfDue()
        assertTrue(second.attempted)
        assertEquals(2, renewal.calls)

        // 退出登录/重新登录 reset 后清空成功时钟。
        coordinator.reset()
        assertEquals(0L, coordinator.lastRenewedAtMs)
        assertTrue(coordinator.isPeriodicRenewalDue())
    }

    @Test
    fun periodicRenewalObeysBackoffAndDoesNotAdvanceLastRenewedAtOnFailure() = runTest {
        val store = storeWithAlc()
        val renewal = CountingRenewal { call ->
            if (call == 1) HeartbeatResult(success = true, uid = "100001")
            else HeartbeatResult(success = false, failureKind = OnlineFailureKind.OFFLINE)
        }
        val coordinator = SessionRenewalCoordinator(
            renewal = renewal,
            hasAlc = { store.hasAlc() },
            uidProvider = { store.getUid() },
            nowMs = { now },
            minRetryIntervalMs = MIN,
            maxBackoffIntervalMs = MAX,
        )

        assertTrue(coordinator.maybeRenewIfDue().renewed)
        val lastOk = coordinator.lastRenewedAtMs
        now += DAY
        assertTrue(coordinator.isPeriodicRenewalDue())
        val failed = coordinator.maybeRenewIfDue()
        assertTrue(failed.attempted)
        assertFalse(failed.renewed)
        assertEquals(2, renewal.calls)
        // 失败不改写上次成功时间；仍按上次成功算「到点」，但受退避门禁拦截。
        assertEquals(lastOk, coordinator.lastRenewedAtMs)
        assertTrue(coordinator.isPeriodicRenewalDue())
        assertFalse(coordinator.maybeRenewIfDue().attempted)
        assertEquals(2, renewal.calls)

        // 退避结束后可再试。
        now += MIN
        assertTrue(coordinator.maybeRenewIfDue().attempted)
        assertEquals(3, renewal.calls)
    }

    @Test
    fun diagnosticsAndToStringNeverContainCredentialValues() {
        val secretXsrf = "secret_xsrf_value"
        val heartbeat = HeartbeatResult(success = true, uid = "100001", xsrfToken = secretXsrf)
        assertFalse(heartbeat.toString().contains(secretXsrf))

        val result = SessionRenewalResult(
            attempted = true,
            renewed = true,
            heartbeat = heartbeat,
        )
        assertFalse(result.toString().contains(secretXsrf))

        val outcome = AlcRestoreOutcome(
            success = false,
            failureKind = OnlineFailureKind.OFFLINE,
            httpStatus = 500,
        )
        assertFalse(outcome.toString().contains("secret"))

        // 即使异常 message 里夹带凭据，白名单格式化也只输出类名等 7 个字段。
        val leaky = IOException("ALC=alc_secret_value; SUB=sub_secret_value; Cookie: SUBP=subp_secret_value")
        val line = OnlineDiagnostics.format(
            stage = "session_heartbeat_root",
            kind = OnlineFailureKind.OFFLINE,
            throwable = leaky,
            httpStatus = 500,
            responseShape = OnlineResponseShape.HTML,
        )
        assertFalse(line.contains("alc_secret_value"))
        assertFalse(line.contains("sub_secret_value"))
        assertFalse(line.contains("subp_secret_value"))
        assertFalse(line.contains("ALC="))
        assertFalse(line.contains("Cookie"))
        assertTrue(line.contains("stage=session_heartbeat_root"))
        assertTrue(line.contains("onlineKind=OFFLINE"))
    }

    private companion object {
        const val MIN: Long = 10 * 60 * 1000L
        const val MAX: Long = 6 * 60 * 60 * 1000L
        const val DAY: Long = 24 * 60 * 60 * 1000L
    }
}
