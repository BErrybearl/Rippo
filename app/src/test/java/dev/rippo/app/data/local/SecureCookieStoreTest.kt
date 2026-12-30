package dev.rippo.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureCookieStoreTest {

    private class InMemoryKeyValueStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun clear() {
            map.clear()
        }
        fun keys(): Set<String> = map.keys.toSet()
    }

    private class JvmAesGcmCipherEngine : CipherEngine {
        private val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        private val rng = SecureRandom()

        override fun encrypt(plain: ByteArray): ByteArray {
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
            val ivLen = cipher[0].toInt() and 0xFF
            val iv = cipher.copyOfRange(1, 1 + ivLen)
            val body = cipher.copyOfRange(1 + ivLen, cipher.size)
            val jce = Cipher.getInstance("AES/GCM/NoPadding")
            jce.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return jce.doFinal(body)
        }
    }

    @Test
    fun parseSaveReadAndClearEncryptedSession() {
        val storage = InMemoryKeyValueStorage()
        val store = SecureCookieStore(storage, JvmAesGcmCipherEngine())

        assertFalse(store.hasValidSession())
        store.parseAndSaveCookieHeader(
            rawCookie = "SUB=mock_sub_abc; SUBP=mock_subp_xyz; XSRF-TOKEN=mock_xsrf_123",
            uid = "100001"
        )

        assertTrue(store.hasValidSession())
        assertEquals("100001", store.getUid())
        assertEquals("mock_xsrf_123", store.getXsrfToken())
        assertEquals(
            "SUB=mock_sub_abc; SUBP=mock_subp_xyz; XSRF-TOKEN=mock_xsrf_123",
            store.getCookieHeader()
        )
        // Stored value must live in a single atomic key and not be plaintext
        assertEquals(setOf(SecureCookieStore.KEY_SESSION_ENC), storage.keys())
        val storedRaw = storage.getString(SecureCookieStore.KEY_SESSION_ENC)!!
        assertFalse(storedRaw.contains("mock_sub_abc"))
        assertFalse(storedRaw.contains("100001"))

        store.clearSession()
        assertFalse(store.hasValidSession())
        assertNull(store.getCookieHeader())
        assertNull(store.getUid())
        assertTrue(storage.keys().isEmpty())
    }

    @Test
    fun saveSessionWithNullUidAtomicallyClearsPreviousUid() {
        val storage = InMemoryKeyValueStorage()
        val store = SecureCookieStore(storage, JvmAesGcmCipherEngine())

        store.saveSession(
            cookies = mapOf("SUB" to "sub_first", "XSRF-TOKEN" to "xsrf_first"),
            uid = "100001"
        )
        assertEquals("100001", store.getUid())
        assertEquals(setOf(SecureCookieStore.KEY_SESSION_ENC), storage.keys())

        store.saveSession(
            cookies = mapOf("SUB" to "sub_second", "XSRF-TOKEN" to "xsrf_second"),
            uid = null
        )
        assertEquals(setOf(SecureCookieStore.KEY_SESSION_ENC), storage.keys())
        assertNull(store.getUid())
        assertEquals("sub_second", store.getCookies()["SUB"])
        assertEquals("xsrf_second", store.getXsrfToken())
        assertTrue(store.hasValidSession())

        store.clearSession()
        assertTrue(storage.keys().isEmpty())
        assertFalse(store.hasValidSession())
        assertNull(store.getUid())
    }

    @Test
    fun domainBucketsAreStrictlyIsolatedPerUid() {
        val storage = InMemoryKeyValueStorage()
        val store = SecureCookieStore(storage, JvmAesGcmCipherEngine())
        store.saveEntries(
            uid = "100001",
            entries = listOf(
                CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "cn_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUB", "com_sub", domain = ".weibo.com", path = "/"),
                CookieEntry("XSRF-TOKEN", "com_xsrf", domain = ".weibo.com", path = "/")
            )
        )

        assertEquals("SUB=cn_sub; XSRF-TOKEN=cn_xsrf", store.headerFor("m.weibo.cn", "/api/config", true))
        assertEquals("SUB=com_sub; XSRF-TOKEN=com_xsrf", store.headerFor("weibo.com", "/ajax/feed", true))
        assertEquals("cn_xsrf", store.getXsrfTokenFor("m.weibo.cn"))
        assertEquals("com_xsrf", store.getXsrfTokenFor("weibo.com"))
        assertNull(store.headerFor("evil.example.com", "/", true))
        assertEquals("100001", store.getUid())

        // A second uid has its own bucket and does not overwrite the first.
        store.saveEntries(
            uid = "100002",
            entries = listOf(CookieEntry("SUB", "other_sub", domain = ".weibo.cn", path = "/"))
        )
        assertEquals("100002", store.getUid())
        assertEquals("SUB=other_sub", store.headerFor("m.weibo.cn", "/", true))
        assertTrue(store.switchUid("100001"))
        assertEquals("SUB=cn_sub; XSRF-TOKEN=cn_xsrf", store.headerFor("m.weibo.cn", "/", true))
        assertFalse(store.switchUid("999999"))
    }

    @Test
    fun headerForIsFailClosedOnPathAndHonoursExpiryAndSecure() {
        var now = 1_700_000_000_000L
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine(), nowMs = { now })
        store.saveEntries(
            uid = "100001",
            entries = listOf(
                CookieEntry("SUB", "root_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("APIKEY", "api_val", domain = ".weibo.cn", path = "/api"),
                CookieEntry("OLD", "old_val", domain = ".weibo.cn", path = "/", expiresAtEpochMs = now - 1),
                CookieEntry("SECUREONLY", "sec_val", domain = ".weibo.cn", path = "/", secure = true)
            )
        )

        // path == null means only "/" cookies are returned.
        assertEquals("SUB=root_sub; SECUREONLY=sec_val", store.headerFor("m.weibo.cn", null, true))
        assertEquals(
            "SUB=root_sub; APIKEY=api_val; SECUREONLY=sec_val",
            store.headerFor("m.weibo.cn", "/api/config", true)
        )
        // Path-prefix boundary: /api matches /api/config but never the sibling /apix.
        assertTrue(store.headerFor("m.weibo.cn", "/api", true)!!.contains("APIKEY=api_val"))
        assertFalse(store.headerFor("m.weibo.cn", "/apix", true)!!.contains("APIKEY"))
        // Secure cookies are withheld over plain http.
        assertEquals("SUB=root_sub", store.headerFor("m.weibo.cn", "/", false))

        // Expiry is a real transition: valid before the deadline, gone after it.
        store.putCookies(
            "100001",
            listOf(
                CookieEntry("EPH", "eph_val", domain = ".weibo.cn", path = "/", expiresAtEpochMs = now + 1000)
            )
        )
        assertTrue(store.headerFor("m.weibo.cn", "/", true)!!.contains("EPH=eph_val"))
        now += 1001
        assertFalse(store.headerFor("m.weibo.cn", "/", true)!!.contains("EPH="))

        // A path ending in "/" matches its subtree only (current implementation).
        store.putCookies(
            "100001",
            listOf(CookieEntry("DEEP", "deep_val", domain = ".weibo.cn", path = "/api/"))
        )
        assertTrue(store.headerFor("m.weibo.cn", "/api/x", true)!!.contains("DEEP=deep_val"))
        assertFalse(store.headerFor("m.weibo.cn", "/api", true)!!.contains("DEEP="))
    }

    @Test
    fun explicitSetCookieEvictsCapturedSnapshotShadow() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveCapturedSnapshot("m.weibo.cn", "SUB=shadow_sub; XSRF-TOKEN=shadow_xsrf", uid = "100001")
        assertEquals("SUB=shadow_sub; XSRF-TOKEN=shadow_xsrf", store.headerFor("m.weibo.cn", "/", true))

        store.absorbSetCookies(
            host = "m.weibo.cn",
            setCookieHeaders = listOf("SUB=fresh_sub; Domain=.weibo.cn; Path=/"),
            requestPath = "/"
        )

        val header = store.headerFor("m.weibo.cn", "/", true).orEmpty()
        assertEquals(setOf("SUB=fresh_sub", "XSRF-TOKEN=shadow_xsrf"), header.split("; ").toSet())
        assertFalse(store.entries().any { it.value == "shadow_sub" })
        assertFalse(store.entries().any { it.capturedSnapshot && it.name == "SUB" })

        // A deletion Set-Cookie removes the entry entirely.
        store.absorbSetCookies(
            host = "m.weibo.cn",
            setCookieHeaders = listOf("SUB=; Domain=.weibo.cn; Path=/; Max-Age=0"),
            requestPath = "/"
        )
        assertEquals("XSRF-TOKEN=shadow_xsrf", store.headerFor("m.weibo.cn", "/", true))
    }

    @Test
    fun domainSegmentedCandidateKeepsCnAndComApart() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.parseAndSaveCookieHeader(
            rawCookie = "@domain=.weibo.cn\nSUB=cn_sub; XSRF-TOKEN=cn_tok\n@domain=.weibo.com\nSUB=com_sub",
            uid = "100001"
        )
        assertEquals("SUB=cn_sub; XSRF-TOKEN=cn_tok", store.headerFor("m.weibo.cn", "/", true))
        assertEquals("SUB=com_sub", store.headerFor("weibo.com", "/", true))
        assertEquals("cn_tok", store.getXsrfTokenFor("m.weibo.cn"))
        assertNull(store.getXsrfTokenFor("weibo.com"))
    }

    @Test
    fun cookieEntryToStringRedactsValue() {
        val entry = CookieEntry("SUB", "super_secret_value", domain = ".weibo.cn", path = "/")
        val text = entry.toString()
        assertTrue(text.contains("<redacted>"))
        assertFalse(text.contains("super_secret_value"))
    }

    @Test
    fun xsrfTokenExpiresAfterEightMinuteTtl() {
        var now = 1_700_000_000_000L
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine(), nowMs = { now })
        store.saveEntries(
            uid = "100001",
            entries = listOf(CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"))
        )
        store.saveXsrfToken("tok_1", uid = "100001")
        assertEquals("tok_1", store.getXsrfTokenFor("m.weibo.cn"))
        assertEquals("tok_1", store.getXsrfToken())

        now += SecureCookieStore.XSRF_TTL_MS + 1
        assertNull(store.getXsrfTokenFor("m.weibo.cn"))
        assertNull(store.getXsrfToken())
        // The session cookie itself has no expiry and survives st rotation.
        assertTrue(store.hasValidSession())
    }

    @Test
    fun clearedActiveUidBucketNeverFallsBackToAnotherUidBucket() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            uid = "100001",
            entries = listOf(
                CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "cn_xsrf", domain = ".weibo.cn", path = "/")
            )
        )
        store.saveEntries(
            uid = "100002",
            entries = listOf(CookieEntry("SUB", "other_sub", domain = ".weibo.cn", path = "/"))
        )

        store.clearUid("100002")

        assertNull(store.getUid())
        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertNull(store.getXsrfTokenFor("m.weibo.cn"))
        assertNull(store.getXsrfToken())
        assertTrue(store.getCookies().isEmpty())
        assertFalse(store.hasValidSession())

        assertTrue(store.switchUid("100001"))
        assertEquals("SUB=cn_sub; XSRF-TOKEN=cn_xsrf", store.headerFor("m.weibo.cn", "/", true))
    }

    @Test
    fun explicitSetCookieEvictsShadowOnlyInSameDomainFamily() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            uid = "100001",
            entries = listOf(
                CookieEntry("SUB", "cn_shadow", domain = ".weibo.cn", path = "/", capturedSnapshot = true),
                CookieEntry("SUB", "com_shadow", domain = ".weibo.com", path = "/", capturedSnapshot = true)
            )
        )

        store.absorbSetCookies(
            host = "m.weibo.cn",
            setCookieHeaders = listOf("SUB=fresh_cn; Domain=.weibo.cn; Path=/"),
            requestPath = "/"
        )

        assertEquals("SUB=fresh_cn", store.headerFor("m.weibo.cn", "/", true))
        // The .weibo.com shadow must survive a .weibo.cn Set-Cookie.
        assertEquals("SUB=com_shadow", store.headerFor("weibo.com", "/", true))
        assertTrue(
            store.entries().any {
                it.capturedSnapshot && it.domain == ".weibo.com" && it.name == "SUB"
            }
        )
    }

    @Test
    fun emptyDomainLegacyEntriesAreFailClosedNotSharedAcrossCnAndCom() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            uid = "100001",
            entries = listOf(CookieEntry("SUB", "legacy_sub", domain = "", path = "/"))
        )

        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertNull(store.headerFor("weibo.com", "/", true))
        assertNull(store.getXsrfTokenFor("m.weibo.cn"))
        assertFalse(store.hasValidSession())
        // Legacy read-only views still work without crashing.
        assertEquals("legacy_sub", store.getCookies()["SUB"])
    }

    @Test
    fun legacyFlatRecordMigrationDoesNotCrashAndIsTreatedAsLoggedOut() {
        val cipher = JvmAesGcmCipherEngine()
        val storage = InMemoryKeyValueStorage()
        val store = SecureCookieStore(storage, cipher)
        val legacyPlain = """{"cookies":{"SUB":"migrated_sub","XSRF-TOKEN":"migrated_xsrf"},"uid":"100001"}"""
        storage.putString(
            SecureCookieStore.KEY_SESSION_ENC,
            java.util.Base64.getEncoder().encodeToString(cipher.encrypt(legacyPlain.toByteArray(Charsets.UTF_8)))
        )

        assertEquals("100001", store.getUid())
        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertNull(store.headerFor("weibo.com", "/", true))
        assertFalse(store.hasValidSession())
    }

    @Test
    fun concurrentPutCookiesDoNotLoseUpdates() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries("100001", listOf(CookieEntry("SUB", "seed", domain = ".weibo.cn", path = "/")))
        val threads = (0 until 24).map { index ->
            Thread {
                store.putCookies(
                    "100001",
                    listOf(CookieEntry("C$index", "v$index", domain = ".weibo.cn", path = "/"))
                )
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        val names = store.entries().map { it.name }.toSet()
        (0 until 24).forEach { assertTrue("lost update: C$it missing", "C$it" in names) }
        assertTrue("SUB" in names)
    }

    @Test
    fun clearSessionRacingWithInFlightAbsorbNeverResurrectsClearedBucket() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        repeat(30) { iteration ->
            store.saveEntries("100001", listOf(CookieEntry("SUB", "old_seed", ".weibo.cn", "/")))
            val absorber = Thread {
                store.absorbSetCookies("m.weibo.cn", listOf("SUB=new; Domain=.weibo.cn; Path=/"), "/")
            }
            absorber.start()
            store.clearSession()
            absorber.join()
            assertFalse(
                "in-flight absorb resurrected the cleared uid bucket (iteration $iteration)",
                store.entries().any { it.value == "old_seed" }
            )
        }
    }

    @Test
    fun absorbAfterClearSessionNeverResurrectsClearedSession() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries("100001", listOf(CookieEntry("SUB", "seed_sub", ".weibo.cn", "/")))
        store.clearSession()

        // Strictly after clear: the absorb must be discarded, not land in a fresh
        // __legacy__ bucket (the pool key for uid == null) and resurrect the session.
        store.absorbSetCookies("m.weibo.cn", listOf("SUB=new; Domain=.weibo.cn; Path=/"), "/")

        assertNull(store.getUid())
        assertTrue(store.entries().isEmpty())
        assertFalse(store.hasValidSession())
        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertFalse(store.entries().any { it.value == "new" })
    }

    @Test
    fun officialHostFillsMissingAuthFieldsFromSiblingWithoutCopyingXsrf() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry(name = "SUB", value = "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "SUBP", value = "cn_subp", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "XSRF-TOKEN", value = "cn_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "SUBP", value = "com_subp", domain = ".weibo.com", path = "/"),
                CookieEntry(name = "ALF", value = "com_alf", domain = ".weibo.com", path = "/"),
                CookieEntry(name = "XSRF-TOKEN", value = "com_xsrf", domain = ".weibo.com", path = "/"),
                CookieEntry(name = "OTHER", value = "com_other", domain = ".weibo.com", path = "/")
            )
        )

        // m.weibo.cn: ALF missing in .cn bucket -> borrowed from .com; own values win.
        val cnHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(cnHeader.contains("SUB=cn_sub"))
        assertTrue(cnHeader.contains("SUBP=cn_subp"))
        assertFalse(cnHeader.contains("com_subp"))
        assertTrue(cnHeader.contains("ALF=com_alf"))
        assertTrue(cnHeader.contains("XSRF-TOKEN=cn_xsrf"))
        assertFalse(cnHeader.contains("com_xsrf"))
        assertFalse(cnHeader.contains("com_other"))

        // weibo.com: SUB missing in .com bucket -> borrowed from .cn; XSRF never crosses.
        val comHeader = requireNotNull(store.headerFor("weibo.com", "/", true))
        assertTrue(comHeader.contains("SUB=cn_sub"))
        assertTrue(comHeader.contains("SUBP=com_subp"))
        assertTrue(comHeader.contains("ALF=com_alf"))
        assertTrue(comHeader.contains("XSRF-TOKEN=com_xsrf"))
        assertFalse(comHeader.contains("cn_xsrf"))
        assertEquals("com_xsrf", store.getXsrfTokenFor("weibo.com"))

        // V6.2: api.weibo.com is an exact official API host (webim group chat).
        val apiHeader = requireNotNull(store.headerFor("api.weibo.com", "/", true))
        assertTrue(apiHeader.contains("SUB=cn_sub"))
        assertTrue(apiHeader.contains("SUBP=com_subp"))

        // Non-exact official subdomain: no sibling fill at all.
        val openHeader = requireNotNull(store.headerFor("open.weibo.com", "/", true))
        assertTrue(openHeader.contains("SUBP=com_subp"))
        assertFalse(openHeader.contains("cn_sub"))
    }

    @Test
    fun parseSetCookieUsesInjectedClockForMaxAge() {
        val fixedNow = 1_700_000_000_000L
        val entry = SecureCookieStore.parseSetCookie(
            "TOK=v; Domain=.weibo.cn; Path=/; Max-Age=60", "m.weibo.cn", "/", fixedNow
        )
        assertNotNull(entry)
        assertEquals(fixedNow + 60_000L, entry!!.expiresAtEpochMs)
        val dead = SecureCookieStore.parseSetCookie(
            "TOK=v; Domain=.weibo.cn; Path=/; Max-Age=0", "m.weibo.cn", "/", fixedNow
        )
        assertEquals(0L, dead!!.expiresAtEpochMs)
    }

    @Test
    fun corruptedCiphertextFailsGracefully() {
        val storage = InMemoryKeyValueStorage()
        val store = SecureCookieStore(storage, JvmAesGcmCipherEngine())
        storage.putString(SecureCookieStore.KEY_SESSION_ENC, "bm90X3ZhbGlkX2NpcGhlcnRleHQ=")

        assertFalse(store.hasValidSession())
        assertTrue(store.getCookies().isEmpty())
        assertNull(store.getUid())
    }

    // ---- Wave 6D：ALC/ALF/SUBP 持久化、受控跨域补全、SUB=deleted 与按 uid 清理 ----

    @Test
    fun siblingAuthFillIncludesAlcForOfficialHostsOnlyAndNeverLeaksXsrfOrArbitraryFields() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "cn_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry("CN_ONLY", "cn_other", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUB", "com_sub", domain = ".weibo.com", path = "/"),
                CookieEntry("SUBP", "com_subp", domain = ".weibo.com", path = "/"),
                CookieEntry("XSRF-TOKEN", "com_xsrf", domain = ".weibo.com", path = "/"),
                CookieEntry("COM_ONLY", "com_other", domain = ".weibo.com", path = "/"),
                CookieEntry("ALC", "sso_alc", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "sso_alf", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "sso_subp", domain = ".sina.com.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "sso_xsrf", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SINA_OTHER", "sina_other", domain = ".sina.com.cn", path = "/"),
            )
        )

        // m.weibo.cn：本域值优先；缺失的 SUBP 由 .weibo.com 兄弟桶补，ALF/ALC 由
        // .sina.com.cn SSO 桶补；XSRF 与任意其他字段绝不跨域。
        val cnHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(cnHeader.contains("SUB=cn_sub"))
        assertTrue(cnHeader.contains("SUBP=com_subp"))
        assertTrue(cnHeader.contains("ALF=sso_alf"))
        assertTrue(cnHeader.contains("ALC=sso_alc"))
        assertTrue(cnHeader.contains("XSRF-TOKEN=cn_xsrf"))
        assertFalse(cnHeader.contains("com_xsrf"))
        assertFalse(cnHeader.contains("sso_xsrf"))
        assertFalse(cnHeader.contains("sina_other"))
        assertFalse(cnHeader.contains("com_other"))

        // weibo.com / www.weibo.com：ALC/ALF 从 SSO 桶受控补全，不带 cn 的 XSRF/字段。
        for (host in listOf("weibo.com", "www.weibo.com")) {
            val comHeader = requireNotNull(store.headerFor(host, "/", true))
            assertTrue(comHeader.contains("SUB=com_sub"))
            assertTrue(comHeader.contains("SUBP=com_subp"))
            assertTrue(comHeader.contains("ALF=sso_alf"))
            assertTrue(comHeader.contains("ALC=sso_alc"))
            assertTrue(comHeader.contains("XSRF-TOKEN=com_xsrf"))
            assertFalse(comHeader.contains("cn_xsrf"))
            assertFalse(comHeader.contains("sso_xsrf"))
            assertFalse(comHeader.contains("sina_other"))
            assertFalse(comHeader.contains("cn_sub"))
        }
        assertEquals("com_xsrf", store.getXsrfTokenFor("weibo.com"))

        // V6.2: api.weibo.com 是精确官方 API host（webim 群聊），获得受控 SSO 补全（不含 XSRF）。
        val apiHeader = requireNotNull(store.headerFor("api.weibo.com", "/", true))
        assertTrue(apiHeader.contains("sso_alc"))
        assertTrue(apiHeader.contains("sso_alf"))
        assertFalse(apiHeader.contains("sso_xsrf"))

        // 非精确官方 API host 不获得 SSO 认证补全；第三方/媒体域完全拿不到 Cookie。
        val openHeader = requireNotNull(store.headerFor("open.weibo.com", "/", true))
        assertFalse(openHeader.contains("sso_alc"))
        assertFalse(openHeader.contains("sso_alf"))
        assertFalse(openHeader.contains("cn_sub"))
        assertNull(store.headerFor("evil.example.com", "/", true))
        assertNull(store.headerFor("wx1.sinaimg.cn", "/", true))
        assertNull(store.headerFor("f.video.weibocdn.com", "/", true))
        assertNull(store.headerFor("passport.sina.cn", "/", true))
        assertTrue(store.hasAlc())
    }

    @Test
    fun subDeletedOnOneDomainKeepsOtherSubAuthFieldsAndWholeUidBucket() {
        val invalidated = mutableListOf<String>()
        val store = SecureCookieStore(
            InMemoryKeyValueStorage(),
            JvmAesGcmCipherEngine(),
            onSubInvalidated = { invalidated += it },
        )
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUBP", "cn_subp", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALF", "cn_alf", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "cn_alc", domain = ".weibo.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "cn_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUB", "com_sub", domain = ".weibo.com", path = "/"),
                CookieEntry("SUBP", "com_subp", domain = ".weibo.com", path = "/"),
                CookieEntry("ALF", "com_alf", domain = ".weibo.com", path = "/"),
                CookieEntry("ALC", "com_alc", domain = ".weibo.com", path = "/"),
            )
        )

        store.absorbSetCookies(
            host = "m.weibo.cn",
            setCookieHeaders = listOf("SUB=deleted; Domain=.weibo.cn; Path=/"),
            requestPath = "/",
        )

        // 只请求一次续期，且只影响 .weibo.cn 的 SUB 字段。
        assertEquals(listOf("m.weibo.cn"), invalidated)
        assertTrue(store.hasValidSession())
        assertEquals("100001", store.getUid())
        val entries = store.entries()
        assertFalse(entries.any { it.name == "SUB" && it.domain == ".weibo.cn" })
        assertTrue(entries.any { it.name == "SUB" && it.domain == ".weibo.com" && it.value == "com_sub" })
        assertTrue(entries.any { it.domain == ".weibo.cn" && it.name == "SUBP" && it.value == "cn_subp" })
        assertTrue(entries.any { it.domain == ".weibo.cn" && it.name == "ALF" && it.value == "cn_alf" })
        assertTrue(entries.any { it.domain == ".weibo.cn" && it.name == "ALC" && it.value == "cn_alc" })
        assertTrue(entries.any { it.domain == ".weibo.com" && it.name == "ALC" && it.value == "com_alc" })
        assertTrue(entries.any { it.domain == ".weibo.com" && it.name == "SUBP" && it.value == "com_subp" })
        assertFalse(entries.any { it.value.equals("deleted", ignoreCase = true) })

        // 移动域请求仍能经兄弟桶补全拿到有效 SUB，且带 ALC；桌面域不受影响。
        val cnHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(cnHeader.contains("SUB=com_sub"))
        assertTrue(cnHeader.contains("ALC=cn_alc"))
        assertFalse(cnHeader.contains("deleted"))
        val comHeader = requireNotNull(store.headerFor("weibo.com", "/", true))
        assertTrue(comHeader.contains("SUB=com_sub"))
        assertTrue(comHeader.contains("ALC=com_alc"))

        // 另一域 SUB 也被删除：不删 ALC/ALF/SUBP、不删 uid 桶；仅 hasValidSession 变 false。
        store.absorbSetCookies(
            host = "weibo.com",
            setCookieHeaders = listOf("SUB=deleted; Domain=.weibo.com; Path=/; Max-Age=0"),
            requestPath = "/",
        )
        assertEquals(listOf("m.weibo.cn", "weibo.com"), invalidated)
        assertFalse(store.hasValidSession())
        assertEquals("100001", store.getUid())
        val after = store.entries()
        assertFalse(after.any { it.name == "SUB" })
        for (name in listOf("ALC", "ALF", "SUBP")) {
            assertTrue("bucket lost $name after SUB=deleted", after.any { it.name == name })
        }
        assertTrue(store.hasAlc())
        val mobileAfter = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertFalse(mobileAfter.split("; ").any { it.startsWith("SUB=") })
        assertTrue(mobileAfter.contains("ALC=cn_alc"))
    }

    @Test
    fun subDeletedWithoutExpiryIsRemovedNotStoredAsLiteralValue() {
        val invalidated = mutableListOf<String>()
        val store = SecureCookieStore(
            InMemoryKeyValueStorage(),
            JvmAesGcmCipherEngine(),
            onSubInvalidated = { invalidated += it },
        )
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "cn_alc", domain = ".weibo.cn", path = "/"),
                CookieEntry("SUB", "com_sub", domain = ".weibo.com", path = "/"),
            )
        )

        // Host-only SUB=deleted（无 Domain/Max-Age）仍按同域族删除处理，不保存字面量。
        store.absorbSetCookies("m.weibo.cn", listOf("SUB=deleted; Path=/"), "/")

        assertEquals(listOf("m.weibo.cn"), invalidated)
        assertTrue(store.hasValidSession())
        assertFalse(store.entries().any { it.name == "SUB" && it.domain == ".weibo.cn" })
        assertFalse(store.entries().any { it.value.equals("deleted", ignoreCase = true) })
        assertEquals("com_sub", store.getCookies()["SUB"])
        val header = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(header.split("; ").any { it == "SUB=com_sub" })
        assertFalse(header.contains("deleted"))
        assertTrue(header.contains("ALC=cn_alc"))
    }

    @Test
    fun clearUidAlsoClearsAlcAndKeepsOtherAccountBucketsIsolated() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "cn_one", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_one", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_one", domain = ".sina.com.cn", path = "/"),
            )
        )
        store.saveEntries(
            "100002",
            listOf(
                CookieEntry("SUB", "cn_two", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_two", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_two", domain = ".weibo.cn", path = "/"),
            )
        )

        // 活跃账号 100002 只拿自己的 ALC/SUBP，不串到 100001。
        val headerTwo = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(headerTwo.contains("SUB=cn_two"))
        assertTrue(headerTwo.contains("ALC=alc_two"))
        assertFalse(headerTwo.contains("alc_one"))
        assertFalse(headerTwo.contains("subp_one"))

        // 切到 100001：ALC 一并按 uid 切换，不残留 100002 的值。
        assertTrue(store.switchUid("100001"))
        val headerOne = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(headerOne.contains("SUB=cn_one"))
        assertTrue(headerOne.contains("ALC=alc_one"))
        assertFalse(headerOne.contains("alc_two"))

        // 清理 100001：其 ALC 同桶清除，且活跃 uid 回空、不回退到别的账号。
        store.clearUid("100001")
        assertNull(store.getUid())
        assertNull(store.headerFor("m.weibo.cn", "/", true))
        assertFalse(store.hasAlc())
        assertFalse(store.hasValidSession())
        assertFalse(store.switchUid("100001"))

        // 100002 的桶与 ALC 仍完整保留。
        assertTrue(store.switchUid("100002"))
        val back = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(back.contains("SUB=cn_two"))
        assertTrue(back.contains("ALC=alc_two"))
        assertFalse(back.contains("alc_one"))

        store.clearSession()
        assertFalse(store.hasAlc())
        assertTrue(store.entries().isEmpty())
    }

    @Test
    fun hasValidSessionRequiresUsableDomainSubNotDeletedOrSsoOnly() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUBP", "sso_subp", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALC", "sso_alc", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "sso_alf", domain = ".sina.com.cn", path = "/"),
            )
        )
        // SSO 桶只有 ALC/ALF/SUBP：可续期，但不算已登录。
        assertTrue(store.hasAlc())
        assertFalse(store.hasValidSession())

        // 即使往 SSO 桶塞 SUB，也不能当成可用域登录态。
        store.putCookies(
            "100001",
            listOf(CookieEntry("SUB", "sina_sub", domain = ".sina.com.cn", path = "/")),
        )
        assertFalse(store.hasValidSession())
        assertNull(store.headerFor("m.weibo.cn", "/", true)?.takeIf { it.contains("SUB=sina_sub") })

        // 旧存储/迁移可能留下 SUB=deleted 字面量：不作为有效 SUB，也绝不发送。
        store.putCookies(
            "100001",
            listOf(CookieEntry("SUB", "deleted", domain = ".weibo.com", path = "/")),
        )
        assertFalse(store.hasValidSession())
        val comHeader = store.headerFor("weibo.com", "/", true).orEmpty()
        assertFalse(comHeader.split("; ").any { it.startsWith("SUB=") })
        assertFalse(comHeader.contains("deleted"))
        assertTrue(store.hasAlc())

        // 可用域出现有效 SUB 后才算有登录态。
        store.putCookies(
            "100001",
            listOf(CookieEntry("SUB", "valid_com_sub", domain = ".weibo.com", path = "/")),
        )
        assertTrue(store.hasValidSession())
        assertTrue(requireNotNull(store.headerFor("weibo.com", "/", true)).contains("SUB=valid_com_sub"))
    }

    @Test
    fun legacyDomainMarkerPathStoresSsoBucketForControlledFill() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.parseAndSaveCookieHeader(
            rawCookie = "@domain=.weibo.cn\nSUB=cn\n" +
                "@domain=.weibo.com\nSUB=com\n" +
                "@domain=.sina.com.cn\nALC=sso_alc; SUBP=sso_subp; XSRF-TOKEN=ignored",
            uid = "100001",
        )
        val cnHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(cnHeader.contains("SUB=cn"))
        assertTrue(cnHeader.contains("ALC=sso_alc"))
        val comHeader = requireNotNull(store.headerFor("weibo.com", "/", true))
        assertTrue(comHeader.contains("SUB=com"))
        assertTrue(comHeader.contains("ALC=sso_alc"))
        assertTrue(comHeader.contains("SUBP=sso_subp"))
        // SSO 桶里的 XSRF-TOKEN 不跨域补全到官方 API host。
        assertFalse(comHeader.contains("XSRF-TOKEN=ignored"))
        assertTrue(store.hasAlc())
        assertTrue(store.hasValidSession())
    }

    // ---- P1-1：受控 ALC 恢复的 Cookie 读写面（字段/域名白名单，不扩大泄露面） ----

    @Test
    fun restoreAuthHeaderForCarriesOnlyAlcAlfSubpAndOnlyForOfficialHosts() {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), JvmAesGcmCipherEngine())
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "site_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("XSRF-TOKEN", "site_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "alf_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("OTHER", "noise", domain = ".sina.com.cn", path = "/"),
            ),
        )
        val header = requireNotNull(store.restoreAuthHeaderFor("passport.weibo.com"))
        assertTrue(header.contains("ALC=alc_secret"))
        assertTrue(header.contains("ALF=alf_secret"))
        assertTrue(header.contains("SUBP=subp_secret"))
        assertFalse(header.contains("site_sub"))
        assertFalse(header.contains("site_xsrf"))
        assertFalse(header.contains("noise"))
        assertFalse(header.split("; ").any { it.startsWith("SUB=") })
        assertFalse(header.contains("XSRF-TOKEN"))

        assertNull(store.restoreAuthHeaderFor("evil.example.com"))
        assertNotNull(store.restoreAuthHeaderFor("login.sina.com.cn"))
        assertNotNull(store.restoreAuthHeaderFor("m.weibo.cn"))
        // 本地测试域名只有显式 allowLocalhost 才放行。
        assertNull(store.restoreAuthHeaderFor("localhost"))
        assertNotNull(store.restoreAuthHeaderFor("localhost", allowLocalhost = true))
    }

    @Test
    fun absorbRestoreSetCookiesAcceptsOnlyControlledNamesAndNeverFiresSubInvalidated() {
        val invalidated = mutableListOf<String>()
        val store = SecureCookieStore(
            InMemoryKeyValueStorage(),
            JvmAesGcmCipherEngine(),
            onSubInvalidated = { invalidated += it },
        )
        store.saveEntries(
            "100001",
            listOf(CookieEntry("ALC", "old_alc", domain = ".sina.com.cn", path = "/")),
        )

        val absorbed = store.absorbRestoreSetCookies(
            host = "m.weibo.cn",
            setCookieHeaders = listOf(
                "SUB=new_sub; Domain=.weibo.cn; Path=/",
                "SUBP=new_subp; Domain=.weibo.cn; Path=/",
                "ALF=new_alf; Domain=.weibo.cn; Path=/",
                "ALC=new_alc; Domain=.weibo.cn; Path=/",
                "XSRF-TOKEN=evil_xsrf; Domain=.weibo.cn; Path=/",
                "EVIL=noise; Domain=.weibo.cn; Path=/",
            ),
            requestPath = "/",
        )
        assertEquals(4, absorbed)
        val entries = store.entries()
        assertTrue(entries.any { it.name == "SUB" && it.value == "new_sub" })
        assertTrue(entries.any { it.name == "SUBP" && it.value == "new_subp" })
        assertTrue(entries.any { it.name == "ALF" && it.value == "new_alf" })
        assertTrue(entries.any { it.name == "ALC" && it.value == "new_alc" })
        assertFalse(entries.any { it.name == "XSRF-TOKEN" })
        assertFalse(entries.any { it.name == "EVIL" })
        assertTrue(invalidated.isEmpty())

        // SUB=deleted 经此通道也只在同域族删 SUB，不触发 onSubInvalidated。
        val deleted = store.absorbRestoreSetCookies(
            "m.weibo.cn",
            listOf("SUB=deleted; Domain=.weibo.cn; Path=/"),
            "/",
        )
        assertEquals(1, deleted)
        assertFalse(store.hasValidSession())
        assertTrue(store.hasAlc())
        assertTrue(invalidated.isEmpty())

        // 非官方域 / 非白名单字段：直接拒绝。
        assertEquals(0, store.absorbRestoreSetCookies("evil.example.com", listOf("SUB=x; Path=/")))
        assertEquals(
            0,
            store.absorbRestoreSetCookies("m.weibo.cn", listOf("XSRF-TOKEN=leak; Domain=.weibo.cn; Path=/")),
        )
    }

    @Test
    fun clearSessionInvokesOnSessionClearedForRenewalReset() {
        var cleared = 0
        val store = SecureCookieStore(
            InMemoryKeyValueStorage(),
            JvmAesGcmCipherEngine(),
            onSessionCleared = { cleared++ },
        )
        store.saveEntries("100001", listOf(CookieEntry("SUB", "s", domain = ".weibo.cn", path = "/")))
        store.clearSession()
        assertEquals(1, cleared)
        store.clear()
        assertEquals(2, cleared)
    }
}
