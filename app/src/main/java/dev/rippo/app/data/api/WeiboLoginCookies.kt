package dev.rippo.app.data.api

/**
 * 登录候选 Cookie 的分域表示与纯 Kotlin 解析工具（无 Android 依赖，可直接 JVM 单测）。
 *
 * `.weibo.cn` 与 `.weibo.com` 两域的同名 Cookie（如 SUB）必须分开携带、分开验证：
 * WebView 捕获时按域分别读取，`/api/config` 校验使用 `.weibo.cn` 域，
 * 桌面资料接口使用 `.weibo.com` 域。两者不再拼成一条扁平字符串后无差别使用。
 *
 * 除站点主 Cookie 外，登录流程还会从官方 SSO 域（`passport.weibo.com` /
 * `login.sina.com.cn` / `passport.sina.cn`）额外采集 `SUBP` / `ALF` / `ALC`
 * 认证字段，放入独立的 [sinaCookieHeader] 桶（持久化到 `.sina.com.cn` 桶），
 * 仅用于后续受控的跨域认证补全与静默续期；不会携带任何无关第三方 Cookie。
 *
 * 通过单字符串通道传递候选凭据（LoginScreen → RippoContainer）时，使用
 * `@domain=.weibo.cn` / `@domain=.weibo.com` / `@domain=.sina.com.cn` 分段标记编码；
 * 无标记的旧扁平字符串（手动导入粘贴）整体按 `.weibo.cn` 域候选处理。
 * 新解析器完整兼容旧的两域/扁平格式；旧解析器读取新格式时最多丢弃末尾的
 * `.sina.com.cn` 段，仍有 `.weibo.cn` / `.weibo.com` 可用（fail-closed）。
 */
data class WeiboCookieCandidate(
    val cnCookieHeader: String? = null,
    val comCookieHeader: String? = null,
    val sinaCookieHeader: String? = null,
) {
    /** 凭据脱敏：日志/异常信息中绝不出现 Cookie 头原文。 */
    override fun toString(): String =
        "WeiboCookieCandidate(cnCookieHeader=<redacted>, comCookieHeader=<redacted>, " +
            "sinaCookieHeader=<redacted>)"

    fun hasAnySub(): Boolean =
        WeiboLoginCookies.hasExactCookie(cnCookieHeader, WeiboLoginCookies.SUB_COOKIE) ||
            WeiboLoginCookies.hasExactCookie(comCookieHeader, WeiboLoginCookies.SUB_COOKIE)

    /** `/api/config` 校验用 Cookie 头：优先移动域，无移动域时退到桌面域。 */
    fun verificationCookieHeader(): String? =
        cnCookieHeader?.takeIf { it.isNotBlank() } ?: comCookieHeader?.takeIf { it.isNotBlank() }

    /** 桌面资料接口用 Cookie 头：优先桌面域，无桌面域时退到移动域。 */
    fun profileCookieHeader(): String? =
        comCookieHeader?.takeIf { it.isNotBlank() } ?: cnCookieHeader?.takeIf { it.isNotBlank() }

    /**
     * 合并为扁平 Map（移动域在前，桌面域同名覆盖，SSO 桶只补缺）。仅供旧扁平存储
     * 兼容落盘使用；分域隔离的正式存储由 SecureCookieStore 承担，不在此合并中丢失
     * 验证结论。
     */
    fun mergedCookieMap(): LinkedHashMap<String, String> {
        val merged = LinkedHashMap<String, String>()
        merged.putAll(WeiboLoginCookies.parseCookieHeader(cnCookieHeader))
        merged.putAll(WeiboLoginCookies.parseCookieHeader(comCookieHeader))
        WeiboLoginCookies.parseCookieHeader(sinaCookieHeader).forEach { (name, value) ->
            if (name !in merged) merged[name] = value
        }
        return merged
    }
}

object WeiboLoginCookies {

    const val SUB_COOKIE: String = "SUB"
    const val SUBP_COOKIE: String = "SUBP"
    const val ALF_COOKIE: String = "ALF"
    const val ALC_COOKIE: String = "ALC"
    const val XSRF_COOKIE: String = "XSRF-TOKEN"

    const val DOMAIN_CN: String = ".weibo.cn"
    const val DOMAIN_COM: String = ".weibo.com"

    /** 官方 SSO 认证字段的受控落盘桶（不参与 `hasValidSession` 判定）。 */
    const val DOMAIN_SINA: String = ".sina.com.cn"

    const val CAPTURE_URL_WEIBO_CN: String = "https://m.weibo.cn"
    const val CAPTURE_URL_WEIBO_COM: String = "https://weibo.com"
    const val CAPTURE_URL_PASSPORT_WEIBO: String = "https://passport.weibo.com"
    const val CAPTURE_URL_LOGIN_SINA: String = "https://login.sina.com.cn"
    const val CAPTURE_URL_PASSPORT_SINA: String = "https://passport.sina.cn"

    /**
     * 登录 WebView 完成时读取 Cookie 的精确官方 URL 列表（仅 HTTPS、精确主机名，
     * 与 WeiboLoginPolicy 白名单一致；不追加任意子域或通配后缀）。
     */
    val CAPTURE_URLS: List<String> = listOf(
        CAPTURE_URL_WEIBO_CN,
        CAPTURE_URL_WEIBO_COM,
        CAPTURE_URL_PASSPORT_WEIBO,
        CAPTURE_URL_LOGIN_SINA,
        CAPTURE_URL_PASSPORT_SINA,
    )

    /** 站点主 Cookie 允许保留的认证字段（含校验/桌面接口所需的 XSRF-TOKEN）。 */
    val API_SITE_AUTH_COOKIE_NAMES: List<String> = listOf(
        SUB_COOKIE,
        SUBP_COOKIE,
        ALF_COOKIE,
        ALC_COOKIE,
        XSRF_COOKIE,
    )

    /** 官方 SSO 域只保留续期/补全所需的受控字段（不含 SUB / XSRF / 任意字段）。 */
    val SSO_AUTH_COOKIE_NAMES: List<String> = listOf(
        SUBP_COOKIE,
        ALF_COOKIE,
        ALC_COOKIE,
    )

    private const val DOMAIN_MARKER_PREFIX: String = "@domain="

    /** Cookie 属性名（手动粘贴串里夹带的 Domain/Path 等属性不是凭据）。 */
    private val ATTRIBUTE_NAMES: Set<String> = setOf(
        "domain",
        "path",
        "expires",
        "max-age",
        "secure",
        "httponly",
        "samesite",
        "priority",
        "partitioned",
    )

    /** 微博用 `SUB=deleted` 之类的占位值表示该域该字段失效，它不是有效凭据。 */
    fun isDeletedValue(value: String?): Boolean =
        value?.trim()?.trim('"')?.equals("deleted", ignoreCase = true) == true

    /**
     * 按精确 Cookie 名解析响应头：先按 `;` 切分，再按首个 `=` 切名值。
     * 属性段（Domain=、Path=、Expires= 等）被丢弃；同名后值覆盖先值。
     */
    fun parseCookieHeader(header: String?): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        if (header.isNullOrBlank()) return result
        header.split(';').forEach { part ->
            val trimmed = part.trim()
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) return@forEach
            val name = trimmed.substring(0, eqIndex).trim()
            if (name.isEmpty() || name.lowercase() in ATTRIBUTE_NAMES) return@forEach
            val value = unquote(trimmed.substring(eqIndex + 1).trim())
            if (value.isEmpty()) return@forEach
            result[name] = value
        }
        return result
    }

    fun serializeCookieHeader(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    /** 精确名称取值：SUB≠XSUBLE，值中出现 "SUB=" 子串也不算命中，`deleted` 不算有效值。 */
    fun exactCookieValue(header: String?, name: String): String? =
        parseCookieHeader(header)[name]?.takeIf { it.isNotBlank() && !isDeletedValue(it) }

    fun hasExactCookie(header: String?, name: String): Boolean =
        exactCookieValue(header, name) != null

    /**
     * 仅保留 [allowedNames] 中列出的精确 Cookie 名，其余字段（第三方 Cookie、
     * 统计/指纹字段等）全部丢弃；保留原始顺序。空结果返回 null。
     */
    fun filterAuthCookies(header: String?, allowedNames: Collection<String>): String? {
        if (header.isNullOrBlank()) return null
        val allowed = allowedNames.toSet()
        val kept = LinkedHashMap<String, String>()
        parseCookieHeader(header).forEach { (name, value) ->
            if (name in allowed) kept[name] = value
        }
        return normalizeHeader(serializeCookieHeader(kept))
    }

    /** 依入参顺序合并多个 Cookie 头：同名只取最先出现（优先级最高）的值。 */
    fun mergeCookieHeaders(vararg headers: String?): String? {
        val merged = LinkedHashMap<String, String>()
        headers.forEach { header ->
            parseCookieHeader(header).forEach { (name, value) ->
                if (name !in merged) merged[name] = value
            }
        }
        return normalizeHeader(serializeCookieHeader(merged))
    }

    /**
     * 由两个域的原始 Cookie 头构建候选：重新序列化为规范头；
     * 某域头为空则该域候选为 null（不凭空补齐）。
     */
    fun buildCandidate(
        cnHeader: String?,
        comHeader: String?,
        sinaHeader: String? = null,
    ): WeiboCookieCandidate =
        WeiboCookieCandidate(
            cnCookieHeader = normalizeHeader(cnHeader),
            comCookieHeader = normalizeHeader(comHeader),
            sinaCookieHeader = normalizeHeader(sinaHeader),
        )

    /**
     * 由登录 WebView 五个官方 URL 的原始 Cookie 头构建候选：
     * - `m.weibo.cn` / `weibo.com` 仅在含有效 SUB 时作为站点主 Cookie 保留（否则只把
     *   其中的 SUBP/ALF/ALC 额外字段并入 SSO 桶，避免无 SUB 的旧 Cookie 冒报候选）；
     * - `passport.weibo.com` / `login.sina.com.cn` / `passport.sina.cn` 只保留
     *   SUBP/ALF/ALC 三个受控字段，合并进 [WeiboCookieCandidate.sinaCookieHeader]。
     * 任何无关字段/第三方 Cookie 都不会进入候选。
     */
    fun buildCapturedCandidate(
        weiboCnRaw: String? = null,
        weiboComRaw: String? = null,
        passportWeiboRaw: String? = null,
        loginSinaRaw: String? = null,
        passportSinaRaw: String? = null,
    ): WeiboCookieCandidate {
        val cnFiltered = filterAuthCookies(weiboCnRaw, API_SITE_AUTH_COOKIE_NAMES)
        val comFiltered = filterAuthCookies(weiboComRaw, API_SITE_AUTH_COOKIE_NAMES)
        val cn = cnFiltered?.takeIf { hasExactCookie(it, SUB_COOKIE) }
        val com = comFiltered?.takeIf { hasExactCookie(it, SUB_COOKIE) }
        // 站点桶缺 SUB 时，只把其中可用的受控认证字段并入 SSO 桶，不放进验证头。
        val cnExtras = if (cn == null) filterAuthCookies(cnFiltered, SSO_AUTH_COOKIE_NAMES) else null
        val comExtras = if (com == null) filterAuthCookies(comFiltered, SSO_AUTH_COOKIE_NAMES) else null
        val sso = mergeCookieHeaders(
            filterAuthCookies(loginSinaRaw, SSO_AUTH_COOKIE_NAMES),
            filterAuthCookies(passportSinaRaw, SSO_AUTH_COOKIE_NAMES),
            filterAuthCookies(passportWeiboRaw, SSO_AUTH_COOKIE_NAMES),
            cnExtras,
            comExtras,
        )
        return buildCandidate(cnHeader = cn, comHeader = com, sinaHeader = sso)
    }

    /**
     * 编码为可经单字符串通道传递的分域候选文本（见类注释）。
     * 仅移动域时输出扁平头（[parseCandidate] 对无标记文本按移动域还原，语义不变），
     * 以兼容手动导入"粘贴什么、保存什么"的既有调用方期望。
     */
    fun encodeCandidate(candidate: WeiboCookieCandidate): String {
        val cn = candidate.cnCookieHeader?.takeIf { it.isNotBlank() }
        val com = candidate.comCookieHeader?.takeIf { it.isNotBlank() }
        val sina = candidate.sinaCookieHeader?.takeIf { it.isNotBlank() }
        if (com == null && sina == null) return cn.orEmpty()
        val lines = mutableListOf<String>()
        if (cn != null) {
            lines += DOMAIN_MARKER_PREFIX + DOMAIN_CN
            lines += cn
        }
        if (com != null) {
            lines += DOMAIN_MARKER_PREFIX + DOMAIN_COM
            lines += com
        }
        if (sina != null) {
            lines += DOMAIN_MARKER_PREFIX + DOMAIN_SINA
            lines += sina
        }
        return lines.joinToString("\n")
    }

    /**
     * 解析候选文本：含 `@domain=` 分段标记时按段还原分域候选；
     * 无标记时整体视为 `.weibo.cn` 域扁平头（手动导入路径）。
     */
    fun parseCandidate(raw: String): WeiboCookieCandidate {
        if (raw.isBlank()) return WeiboCookieCandidate()
        var cnHeader: String? = null
        var comHeader: String? = null
        var sinaHeader: String? = null
        var sawMarker = false
        var currentDomain: String? = null
        val flatLines = mutableListOf<String>()

        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith(DOMAIN_MARKER_PREFIX)) {
                sawMarker = true
                currentDomain = when (trimmed.removePrefix(DOMAIN_MARKER_PREFIX).trim().lowercase()) {
                    DOMAIN_CN -> DOMAIN_CN
                    DOMAIN_COM -> DOMAIN_COM
                    DOMAIN_SINA -> DOMAIN_SINA
                    else -> null
                }
            } else if (trimmed.isNotEmpty()) {
                when {
                    !sawMarker -> flatLines += trimmed
                    currentDomain == DOMAIN_COM -> comHeader = appendHeader(comHeader, trimmed)
                    currentDomain == DOMAIN_CN -> cnHeader = appendHeader(cnHeader, trimmed)
                    currentDomain == DOMAIN_SINA -> sinaHeader = appendHeader(sinaHeader, trimmed)
                    // 未知域标记下的内容丢弃（fail-closed）
                }
            }
        }

        if (!sawMarker) {
            return WeiboCookieCandidate(cnCookieHeader = normalizeHeader(flatLines.joinToString("; ")))
        }
        return WeiboCookieCandidate(
            cnCookieHeader = normalizeHeader(cnHeader),
            comCookieHeader = normalizeHeader(comHeader),
            sinaCookieHeader = normalizeHeader(sinaHeader),
        )
    }

    private fun normalizeHeader(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val serialized = serializeCookieHeader(parseCookieHeader(header))
        return serialized.takeIf { it.isNotBlank() }
    }

    private fun appendHeader(existing: String?, extra: String): String =
        if (existing.isNullOrBlank()) extra else "$existing; $extra"

    private fun unquote(value: String): String {
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            return value.substring(1, value.length - 1)
        }
        return value
    }
}
