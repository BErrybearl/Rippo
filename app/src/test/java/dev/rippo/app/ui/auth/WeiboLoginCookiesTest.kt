package dev.rippo.app.ui.auth

import dev.rippo.app.data.api.WeiboLoginCookies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboLoginCookiesTest {

    @Test
    fun exactSubNameIsMatchedNotSubstring() {
        val header = "XSUBLE=not-it; SUB=real-sub; SUBP=subp-value"
        assertEquals("real-sub", WeiboLoginCookies.exactCookieValue(header, "SUB"))
        assertTrue(WeiboLoginCookies.hasExactCookie(header, "SUB"))
    }

    @Test
    fun subSubstringInsideOtherValueDoesNotCount() {
        assertNull(WeiboLoginCookies.exactCookieValue("FOO=aSUB=b", "SUB"))
        assertFalse(WeiboLoginCookies.hasExactCookie("FOO=aSUB=b", "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue("SUBX=1; XSUB=2", "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue("", "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue(null, "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue("SUB=", "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue("SUB=   ", "SUB"))
    }

    @Test
    fun valuesContainingEqualsSignsArePreserved() {
        val parsed = WeiboLoginCookies.parseCookieHeader("SUBP=_2A25abc==; SUB=sub-value==")
        assertEquals("_2A25abc==", parsed["SUBP"])
        assertEquals("sub-value==", parsed["SUB"])
    }

    @Test
    fun cookieAttributesInPastedHeaderAreDropped() {
        val parsed = WeiboLoginCookies.parseCookieHeader(
            "SUB=abc; Domain=.weibo.cn; Path=/; Expires=Wed, 01 Jan 2030 00:00:00 GMT; SUBP=xyz; Secure"
        )
        assertEquals(mapOf("SUB" to "abc", "SUBP" to "xyz"), parsed)
    }

    @Test
    fun quotedValuesAreUnquoted() {
        val parsed = WeiboLoginCookies.parseCookieHeader("SUB=\"quoted-sub\"; SUBP=p")
        assertEquals("quoted-sub", parsed["SUB"])
    }

    @Test
    fun candidateRoundTripsPerDomainWithoutMergingSub() {
        val candidate = WeiboLoginCookies.buildCandidate(
            cnHeader = "SUB=cn-sub; SUBP=cn-subp; XSRF-TOKEN=cn-st",
            comHeader = "SUB=com-sub; SUBP=com-subp",
        )
        val encoded = WeiboLoginCookies.encodeCandidate(candidate)
        val decoded = WeiboLoginCookies.parseCandidate(encoded)

        assertEquals(candidate, decoded)
        assertEquals(
            "cn-sub",
            WeiboLoginCookies.exactCookieValue(decoded.cnCookieHeader, "SUB"),
        )
        assertEquals(
            "com-sub",
            WeiboLoginCookies.exactCookieValue(decoded.comCookieHeader, "SUB"),
        )
        assertTrue(decoded.hasAnySub())
        // 验证用头优先移动域，资料用头优先桌面域，分域不串扰。
        assertEquals(
            "cn-sub",
            WeiboLoginCookies.exactCookieValue(decoded.verificationCookieHeader(), "SUB"),
        )
        assertEquals(
            "com-sub",
            WeiboLoginCookies.exactCookieValue(decoded.profileCookieHeader(), "SUB"),
        )
    }

    @Test
    fun flatManualPasteIsTreatedAsCnCandidate() {
        val candidate = WeiboLoginCookies.parseCandidate("SUB=manual-sub; SUBP=manual-subp")
        assertEquals("manual-sub", WeiboLoginCookies.exactCookieValue(candidate.cnCookieHeader, "SUB"))
        assertNull(candidate.comCookieHeader)
        assertTrue(candidate.hasAnySub())
    }

    @Test
    fun unknownDomainSectionIsDroppedFailClosed() {
        val raw = "@domain=.evil.com\nSUB=evil-sub\n@domain=.weibo.cn\nSUB=cn-sub"
        val candidate = WeiboLoginCookies.parseCandidate(raw)
        assertEquals("cn-sub", WeiboLoginCookies.exactCookieValue(candidate.cnCookieHeader, "SUB"))
        assertNull(candidate.comCookieHeader)
        assertFalse(
            candidate.mergedCookieMap().values.any { it == "evil-sub" }
        )
    }

    @Test
    fun mergedMapLetsComOverrideCnForLegacyFlatStore() {
        val candidate = WeiboLoginCookies.buildCandidate(
            cnHeader = "SUB=cn-sub; XSRF-TOKEN=cn-st",
            comHeader = "SUB=com-sub; ALF=1",
        )
        val merged = candidate.mergedCookieMap()
        assertEquals("com-sub", merged["SUB"])
        assertEquals("cn-st", merged["XSRF-TOKEN"])
        assertEquals("1", merged["ALF"])
    }

    @Test
    fun blankCandidateHasNoSub() {
        assertFalse(WeiboLoginCookies.parseCandidate("").hasAnySub())
        assertFalse(WeiboLoginCookies.parseCandidate("SUBP=only-subp").hasAnySub())
        assertEquals("", WeiboLoginCookies.encodeCandidate(WeiboLoginCookies.parseCandidate("")))
    }

    @Test
    fun candidateToStringRedactsCookieValues() {
        val candidate = WeiboLoginCookies.buildCandidate(
            cnHeader = "SUB=secret-cn-sub",
            comHeader = "SUB=secret-com-sub",
        )
        val rendered = candidate.toString()
        assertFalse(rendered.contains("secret-cn-sub"))
        assertFalse(rendered.contains("secret-com-sub"))
        assertTrue(rendered.contains("<redacted>"))
    }

    // ---- Wave 6D ALC / SSO 采集、向后兼容与脱敏 ----

    @Test
    fun captureFiltersAuthFieldsAcrossFiveOfficialUrlsAndRedacts() {
        val candidate = WeiboLoginCookies.buildCapturedCandidate(
            weiboCnRaw = "SUB=cn_secret; SUBP=cn_subp; ALF=cn_alf; ALC=cn_alc; " +
                "XSRF-TOKEN=cn_xsrf; _T_WM=tracker; MLOGIN=1",
            weiboComRaw = "SUB=com_secret; SUBP=com_subp; XSRF-TOKEN=com_xsrf; " +
                "WEIBOCN_FROM=thirdparty",
            passportWeiboRaw = "SUBP=pass_subp; ALF=pass_alf; ALC=pass_alc; " +
                "SUB=pass_sub; XSRF-TOKEN=pass_xsrf; GARBAGE=noise",
            loginSinaRaw = "SUBP=sina_subp; ALF=sina_alf; ALC=sina_alc; " +
                "SINAGLOBAL=noise2; SUB=sina_sub; XSRF-TOKEN=sina_xsrf",
            passportSinaRaw = "ALC=sina_alc_2; UOR=noise3; SUBP=sina_subp_2",
        )

        assertEquals(
            "SUB=cn_secret; SUBP=cn_subp; ALF=cn_alf; ALC=cn_alc; XSRF-TOKEN=cn_xsrf",
            candidate.cnCookieHeader,
        )
        assertEquals(
            "SUB=com_secret; SUBP=com_subp; XSRF-TOKEN=com_xsrf",
            candidate.comCookieHeader,
        )
        // SSO 桶只允许 SUBP/ALF/ALC：不含 SUB、XSRF 或任意第三方字段。
        assertEquals(
            setOf("SUBP", "ALF", "ALC"),
            WeiboLoginCookies.parseCookieHeader(candidate.sinaCookieHeader).keys,
        )
        assertEquals(
            "sina_subp",
            WeiboLoginCookies.exactCookieValue(candidate.sinaCookieHeader, "SUBP"),
        )
        assertEquals(
            "sina_alc",
            WeiboLoginCookies.exactCookieValue(candidate.sinaCookieHeader, "ALC"),
        )

        val encoded = WeiboLoginCookies.encodeCandidate(candidate)
        assertTrue(encoded.contains("@domain=.sina.com.cn"))
        assertEquals(candidate, WeiboLoginCookies.parseCandidate(encoded))
        assertEquals(
            "sina_alc",
            WeiboLoginCookies.exactCookieValue(WeiboLoginCookies.parseCandidate(encoded).sinaCookieHeader, "ALC"),
        )

        // 脱敏：toString 绝不出现任何 Cookie 原文。
        val rendered = candidate.toString()
        listOf(
            "cn_secret", "com_secret", "cn_subp", "cn_alf", "cn_alc", "cn_xsrf",
            "sina_subp", "sina_alf", "sina_alc", "pass_alc", "noise",
        ).forEach { secret ->
            assertFalse("toString leaked $secret", rendered.contains(secret))
        }
        assertTrue(rendered.contains("<redacted>"))

        // 无关字段（站点桶里的 tracker/MLOGIN/WEIBOCN_FROM 等）一个都不保留。
        val merged = candidate.mergedCookieMap()
        listOf("_T_WM", "MLOGIN", "WEIBOCN_FROM", "GARBAGE", "SINAGLOBAL", "UOR")
            .forEach { unrelated -> assertFalse(unrelated in merged) }
    }

    @Test
    fun siteBucketWithoutSubOnlyKeepsExtraAuthFieldsInSsoBucket() {
        val candidate = WeiboLoginCookies.buildCapturedCandidate(
            weiboCnRaw = "SUB=deleted; ALC=cn_alc; _T_WM=tracker",
            weiboComRaw = "ALF=com_alf; SUBP=com_subp; GARBAGE=noise",
        )
        // 无有效 SUB 的站点桶不得成为验证/资料头，避免冒报登录态。
        assertNull(candidate.cnCookieHeader)
        assertNull(candidate.comCookieHeader)
        assertFalse(candidate.hasAnySub())
        // 但其中的受控认证字段仍保留进 SSO 桶，供 ALC 续期判定。
        assertEquals("cn_alc", WeiboLoginCookies.exactCookieValue(candidate.sinaCookieHeader, "ALC"))
        assertEquals("com_alf", WeiboLoginCookies.exactCookieValue(candidate.sinaCookieHeader, "ALF"))
        assertEquals("com_subp", WeiboLoginCookies.exactCookieValue(candidate.sinaCookieHeader, "SUBP"))
        assertEquals(
            setOf("ALC", "ALF", "SUBP"),
            WeiboLoginCookies.parseCookieHeader(candidate.sinaCookieHeader).keys,
        )
    }

    @Test
    fun legacyFlatAndTwoDomainEncodingsStillParseAndCnOnlyStaysFlat() {
        // 旧扁平手动粘贴（无标记）仍按 .weibo.cn 处理。
        val manual = WeiboLoginCookies.parseCandidate("SUB=manual-sub; SUBP=manual-subp")
        assertEquals("manual-sub", WeiboLoginCookies.exactCookieValue(manual.cnCookieHeader, "SUB"))
        assertNull(manual.comCookieHeader)
        assertNull(manual.sinaCookieHeader)
        assertTrue(manual.hasAnySub())

        // 旧两域编码（无 sina 段）原样往返。
        val oldTwoDomain = "@domain=.weibo.cn\nSUB=cn-sub; SUBP=cn-p\n" +
            "@domain=.weibo.com\nSUB=com-sub"
        val parsedOld = WeiboLoginCookies.parseCandidate(oldTwoDomain)
        assertEquals("cn-sub", WeiboLoginCookies.exactCookieValue(parsedOld.cnCookieHeader, "SUB"))
        assertEquals("com-sub", WeiboLoginCookies.exactCookieValue(parsedOld.comCookieHeader, "SUB"))
        assertNull(parsedOld.sinaCookieHeader)
        assertEquals(oldTwoDomain, WeiboLoginCookies.encodeCandidate(parsedOld))

        // 仅移动域时仍输出扁平头（兼容旧调用方"粘贴什么、保存什么"）。
        val cnOnly = WeiboLoginCookies.buildCandidate("SUB=only-cn; SUBP=p", null)
        assertEquals("SUB=only-cn; SUBP=p", WeiboLoginCookies.encodeCandidate(cnOnly))

        // 新三域格式：含 sina 段时可完整往返。
        val withSina = WeiboLoginCookies.buildCandidate(
            cnHeader = "SUB=cn-sub",
            comHeader = "SUB=com-sub",
            sinaHeader = "SUBP=sso-p; ALF=sso-alf; ALC=sso-alc",
        )
        assertEquals(withSina, WeiboLoginCookies.parseCandidate(WeiboLoginCookies.encodeCandidate(withSina)))
        // 旧式仅 com 段仍可解析，sina 为 null。
        val oldComOnly = WeiboLoginCookies.parseCandidate("@domain=.weibo.com\nSUB=com-only")
        assertEquals("com-only", WeiboLoginCookies.exactCookieValue(oldComOnly.comCookieHeader, "SUB"))
        assertNull(oldComOnly.cnCookieHeader)
        assertNull(oldComOnly.sinaCookieHeader)
    }

    @Test
    fun deletedPlaceholderIsNeverAValidCredential() {
        assertNull(WeiboLoginCookies.exactCookieValue("SUB=deleted", "SUB"))
        assertNull(WeiboLoginCookies.exactCookieValue("SUB=\"deleted\"", "SUB"))
        assertFalse(WeiboLoginCookies.hasExactCookie("SUB=deleted; SUBP=p", "SUB"))
        assertFalse(WeiboLoginCookies.parseCandidate("SUB=deleted").hasAnySub())
        // 大小写不同的 deleted 同样无效；真实值不受影响。
        assertFalse(WeiboLoginCookies.hasExactCookie("SUB=DELETED", "SUB"))
        assertTrue(WeiboLoginCookies.hasExactCookie("SUB=deleted_flag", "SUB"))
    }

    @Test
    fun captureUrlsAreExactOfficialHttpsHostsInsidePolicyAllowlist() {
        val expectedHosts = setOf(
            "m.weibo.cn",
            "weibo.com",
            "passport.weibo.com",
            "login.sina.com.cn",
            "passport.sina.cn",
        )
        assertEquals(5, WeiboLoginCookies.CAPTURE_URLS.size)
        assertEquals(5, WeiboLoginCookies.CAPTURE_URLS.toSet().size)
        val hosts = WeiboLoginCookies.CAPTURE_URLS.map { url ->
            assertTrue("capture url must be https: $url", url.startsWith("https://"))
            assertFalse("no wildcard/suffix in capture url: $url", url.contains('*'))
            assertEquals(
                WeiboLoginPolicy.UrlDecision.ALLOW_IN_WEBVIEW,
                WeiboLoginPolicy.decideUrl(url),
            )
            url.removePrefix("https://").trimEnd('/')
        }.toSet()
        assertEquals(expectedHosts, hosts)
        hosts.forEach { assertTrue(it in WeiboLoginPolicy.ALLOWED_HOSTS) }
        // 不采集第三方/相似后缀域名。
        listOf("https://evil.example.com", "https://weibo.com.evil.example", "https://m.weibo.cn.evil.com")
            .forEach { assertFalse(it in WeiboLoginCookies.CAPTURE_URLS) }
    }
}
