package dev.rippo.app.core.di

import dev.rippo.app.data.api.WeiboCookieCandidate
import dev.rippo.app.data.api.WeiboLoginCookies
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 6D 持久化回归：核验 `RippoContainer.saveLoginSession` 使用的纯映射
 * [buildLoginSessionEntries] 把 ALC/ALF/SUBP 连同原 cn/com SUB 写入加密 Vault，
 * 并保持手动导入旧候选、脱敏与 uid 隔离。
 */
class LoginSessionPersistenceTest {

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
        fun keys(): Set<String> = map.keys.toSet()
    }

    private class PlainCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }

    @Test
    fun capturedCandidatePersistsAlcAlfSubpForControlledOfficialHostFill() {
        val candidate = WeiboLoginCookies.buildCapturedCandidate(
            weiboCnRaw = "SUB=cn_sub; SUBP=cn_subp; XSRF-TOKEN=cn_xsrf; _T_WM=tracker",
            weiboComRaw = "SUB=com_sub; XSRF-TOKEN=com_xsrf",
            passportWeiboRaw = "SUBP=pass_subp; ALF=pass_alf; ALC=pass_alc; GARBAGE=noise",
            loginSinaRaw = "ALC=sina_alc; SUBP=sina_subp; ALF=sina_alf; UOR=noise2",
            passportSinaRaw = "ALC=sina_alc_backup; SUBP=sina_subp_backup; SUB=sina_sub",
        )
        val entries = buildLoginSessionEntries(candidate)

        // SSO 桶只含 SUBP/ALF/ALC，绝不含 SUB/XSRF/任意字段。
        val ssoEntries = entries.filter { it.domain == WeiboLoginCookies.DOMAIN_SINA }
        assertEquals(
            setOf("SUBP", "ALF", "ALC"),
            ssoEntries.map { it.name }.toSet(),
        )
        // cn / com 桶保留原站点字段，第三方字段被过滤。
        assertTrue(entries.any { it.domain == WeiboLoginCookies.DOMAIN_CN && it.name == "SUB" && it.value == "cn_sub" })
        assertTrue(entries.any { it.domain == WeiboLoginCookies.DOMAIN_COM && it.name == "SUB" && it.value == "com_sub" })
        val allNames = entries.map { it.name }.toSet()
        listOf("_T_WM", "GARBAGE", "UOR").forEach { assertFalse(it in allNames) }

        val storage = InMemoryStorage()
        val store = SecureCookieStore(storage, PlainCipher())
        store.saveEntries("100001", entries)

        // 单键存储 + 官方 host 受控补全。
        assertEquals(setOf(SecureCookieStore.KEY_SESSION_ENC), storage.keys())
        val cnHeader = requireNotNull(store.headerFor("m.weibo.cn", "/api/config", true))
        assertTrue(cnHeader.contains("SUB=cn_sub"))
        assertTrue(cnHeader.contains("SUBP=cn_subp"))
        assertTrue(cnHeader.contains("ALF=sina_alf"))
        assertTrue(cnHeader.contains("ALC=sina_alc"))
        assertTrue(cnHeader.contains("XSRF-TOKEN=cn_xsrf"))
        assertFalse(cnHeader.contains("pass_alc"))
        assertFalse(cnHeader.contains("tracker"))
        val comHeader = requireNotNull(store.headerFor("weibo.com", "/ajax/feed", true))
        assertTrue(comHeader.contains("SUB=com_sub"))
        assertTrue(comHeader.contains("ALC=sina_alc"))
        assertTrue(comHeader.contains("ALF=sina_alf"))
        assertTrue(comHeader.contains("XSRF-TOKEN=com_xsrf"))
        assertFalse(comHeader.contains("cn_xsrf"))
        assertFalse(comHeader.contains("sina_sub"))
        assertTrue(store.hasValidSession())
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())

        // 非官方 / 第三方域名拿不到任何认证 Cookie。
        assertNull(store.headerFor("evil.example.com", "/", true))
        assertNull(store.headerFor("wx1.sinaimg.cn", "/", true))
        assertNull(store.headerFor("f.video.weibocdn.com", "/", true))
    }

    @Test
    fun manualLegacyFlatCandidateStillSavesAndWorks() {
        val candidate = WeiboLoginCookies.parseCandidate("SUB=manual_sub; SUBP=manual_subp")
        assertTrue(candidate.hasAnySub())
        assertNull(candidate.comCookieHeader)
        assertNull(candidate.sinaCookieHeader)

        val entries = buildLoginSessionEntries(candidate)
        assertTrue(entries.isNotEmpty())
        assertTrue(entries.all { it.domain == WeiboLoginCookies.DOMAIN_CN })

        val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
        store.saveEntries("100001", entries)
        assertEquals("SUB=manual_sub; SUBP=manual_subp", store.headerFor("m.weibo.cn", "/", true))
        assertTrue(store.hasValidSession())
        // 旧候选没有 ALC：不触发续期判定。
        assertFalse(store.hasAlc())
        // 桌面官方 host 仍经兄弟桶补全拿到 SUB/SUBP，但拿不到 ALC/XSRF；第三方域为空。
        val comHeader = requireNotNull(store.headerFor("weibo.com", "/", true))
        assertTrue(comHeader.contains("SUB=manual_sub"))
        assertFalse(comHeader.contains("ALC="))
        assertNull(store.headerFor("evil.example.com", "/", true))
    }

    @Test
    fun ssoBucketIsSecondFilteredEvenIfCandidateIsHandConstructed() {
        val candidate = WeiboCookieCandidate(
            cnCookieHeader = "SUB=cn_sub",
            comCookieHeader = null,
            sinaCookieHeader = "ALC=sso_alc; SUB=bad_sina_sub; XSRF-TOKEN=bad_xsrf; GARBAGE=noise",
        )
        val entries = buildLoginSessionEntries(candidate)
        val ssoEntries = entries.filter { it.domain == WeiboLoginCookies.DOMAIN_SINA }
        assertEquals(listOf("ALC"), ssoEntries.map { it.name })
        assertEquals(listOf("sso_alc"), ssoEntries.map { it.value })

        val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
        store.saveEntries("100001", entries)
        val header = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(header.contains("SUB=cn_sub"))
        assertTrue(header.contains("ALC=sso_alc"))
        assertFalse(header.contains("bad_sina_sub"))
        assertFalse(header.contains("bad_xsrf"))
        assertFalse(header.contains("noise"))
        assertTrue(store.hasValidSession())
        assertTrue(store.hasAlc())
    }

    @Test
    fun candidateEncodingCarriesSsoFieldsForContainerRoundTrip() {
        val candidate = WeiboCookieCandidate(
            cnCookieHeader = "SUB=cn_sub; SUBP=cn_subp",
            comCookieHeader = "SUB=com_sub",
            sinaCookieHeader = "SUBP=sso_subp; ALF=sso_alf; ALC=sso_alc",
        )
        val channel = WeiboLoginCookies.encodeCandidate(candidate)
        val decoded = WeiboLoginCookies.parseCandidate(channel)
        assertEquals(candidate, decoded)
        val entries = buildLoginSessionEntries(decoded)
        val ssoEntries = entries.filter { it.domain == WeiboLoginCookies.DOMAIN_SINA }
        assertEquals(
            mapOf("SUBP" to "sso_subp", "ALF" to "sso_alf", "ALC" to "sso_alc"),
            ssoEntries.associate { it.name to it.value },
        )
        // 多账号 uid 桶互不串号；清理一个账号时其 ALC 一并消失，另一账号保留。
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher())
        store.saveEntries("100001", entries)
        store.saveEntries(
            "100002",
            listOf(
                dev.rippo.app.data.local.CookieEntry("SUB", "other_sub", ".weibo.cn", "/"),
                dev.rippo.app.data.local.CookieEntry("ALC", "other_alc", ".sina.com.cn", "/"),
            )
        )
        val otherHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(otherHeader.contains("ALC=other_alc"))
        assertFalse(otherHeader.contains("sso_alc"))
        store.clearUid("100002")
        assertNull(store.getUid())
        assertFalse(store.hasAlc())
        assertTrue(store.switchUid("100001"))
        val firstHeader = requireNotNull(store.headerFor("m.weibo.cn", "/", true))
        assertTrue(firstHeader.contains("ALC=sso_alc"))
        assertFalse(firstHeader.contains("other_alc"))
    }
}
