package dev.rippo.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.rippo.app.data.api.CookieProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pure-Kotlin key-value storage abstraction for headless JVM testing.
 */
interface KeyValueStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
    fun clear()
}

/**
 * Pure-Kotlin symmetric cipher abstraction for AES-GCM encryption.
 */
interface CipherEngine {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(cipher: ByteArray): ByteArray
}

/**
 * AndroidKeyStore-backed AES-256-GCM cipher (12-byte IV prepended to ciphertext).
 */
class AndroidKeyStoreCipherEngine(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : CipherEngine {

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + encrypted.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(cipher: ByteArray): ByteArray {
        require(cipher.size > 2) { "Ciphertext payload is too short" }
        val ivLen = cipher[0].toInt() and 0xFF
        require(ivLen in 12..16 && cipher.size > 1 + ivLen) { "Invalid IV length: $ivLen" }
        val iv = cipher.copyOfRange(1, 1 + ivLen)
        val body = cipher.copyOfRange(1 + ivLen, cipher.size)
        val jceCipher = Cipher.getInstance(TRANSFORMATION)
        jceCipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return jceCipher.doFinal(body)
    }

    private fun getOrCreateSecretKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return@synchronized existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        keyGen.generateKey()
    }

    companion object {
        // One lock for the process: two engine instances could otherwise race the
        // first-run key creation and generate two different keys.
        private val KEY_LOCK = Any()
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        const val DEFAULT_KEY_ALIAS = "rippo_weibo_cookie_aes256"
    }
}

class SharedPreferencesKeyValueStorage(
    private val prefs: SharedPreferences
) : KeyValueStorage {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
    override fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        fun fromContext(
            context: Context,
            prefsName: String = "rippo_secure_cookies"
        ): SharedPreferencesKeyValueStorage {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            return SharedPreferencesKeyValueStorage(prefs)
        }
    }
}

/**
 * One stored cookie. [domain] is either a domain cookie (leading dot, e.g. ".weibo.cn",
 * matching that host and its subdomains) or a host-only value (exact host, used for
 * WebView-captured snapshots). An empty domain means a legacy flat import captured
 * without domain information.
 *
 * The value is never printed: [toString] always shows `<redacted>`.
 */
@Serializable
data class CookieEntry(
    val name: String,
    val value: String,
    val domain: String = "",
    val path: String = "/",
    val expiresAtEpochMs: Long? = null,
    val secure: Boolean = false,
    val capturedSnapshot: Boolean = false
) {
    override fun toString(): String =
        "CookieEntry(name=$name, value=<redacted>, domain=$domain, path=$path, " +
            "expiresAtEpochMs=$expiresAtEpochMs, secure=$secure, capturedSnapshot=$capturedSnapshot)"
}

/**
 * Read-only session state for UI and observers. Deliberately carries only the
 * active account uid and two booleans: cookie values, XSRF tokens and every
 * other credential stay inside [SecureCookieStore] and are never exposed here.
 */
data class SessionSnapshot(
    val uid: String? = null,
    val hasValidSession: Boolean = false,
    val hasAlc: Boolean = false,
)

/**
 * Outcome of loading the encrypted session record from storage, so callers can
 * tell "never logged in / logged out" apart from "stored credentials are
 * unreadable (e.g. AndroidKeyStore key was invalidated)".
 */
enum class SessionStatus {
    /** No encrypted session record is stored. */
    ABSENT,
    /** A session record was decrypted and parsed successfully. */
    PRESENT,
    /** A record exists but decryption or parsing failed; it is not a clean logout. */
    DECRYPT_FAILED,
}

/**
 * Encrypted, domain/path-isolated cookie vault: `uid -> domain -> entries`.
 *
 * Cookies are assembled per request from the actual `(host, path, secure)` triple;
 * `.weibo.cn` and `.weibo.com` buckets never leak into each other. WebView-captured
 * shadow entries ([CookieEntry.capturedSnapshot]) are evicted as soon as the server
 * sends an explicit `Set-Cookie` with the same name. This class is the legacy-compatible
 * facade used by `RippoContainer` (`createAndroid` / `hasValidSession` / `getUid` /
 * `getCookies` / `getCookieHeader` / `getXsrfToken` / `saveSession` /
 * `parseAndSaveCookieHeader`) plus the new per-host API
 * ([headerFor], [getCookieHeaderFor], [absorbSetCookies], [saveXsrfToken]).
 */
class SecureCookieStore(
    private val storage: KeyValueStorage,
    private val cipher: CipherEngine,
    private val json: Json = Json,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /**
     * Called (outside the vault lock) after a `Set-Cookie` explicitly invalidates
     * the `SUB` cookie of one domain (e.g. `SUB=deleted`). It only *requests* a
     * silent renewal; the store never clears the account bucket or other
     * credentials by itself. Defaults to a no-op for headless tests.
     */
    private val onSubInvalidated: (domain: String) -> Unit = {},
    /**
     * Called after [clearSession] removes the whole encrypted session (user logout),
     * so the process-level renewal scheduler can reset its backoff/timers.
     * Defaults to a no-op for headless tests.
     */
    private val onSessionCleared: () -> Unit = {}
) : CookieProvider {

    /**
     * Single monitor guarding every read-modify-write of the vault. OkHttp may
     * call [absorbSetCookies] on several threads while a heartbeat calls
     * [saveXsrfToken]; without this lock those RMW cycles lose updates and a
     * [clearSession] can be undone by an in-flight absorb.
     */
    private val lock = Any()

    private inline fun <T> locked(block: () -> T): T = synchronized(lock, block)

    /**
     * In-memory cache of the decrypted vault. Only [Unloaded] touches
     * [storage]/[cipher]; steady-state reads are served from memory without an
     * AndroidKeyStore Binder round-trip. [writeRecord] and [clearSession]
     * replace the state atomically, so the cache never goes stale relative to
     * this store instance.
     */
    private sealed interface CachedSession {
        data object Unloaded : CachedSession
        data object Absent : CachedSession
        data class Loaded(val record: SessionRecord) : CachedSession
        data class Failed(val reason: String) : CachedSession
    }

    @Volatile
    private var cachedSession: CachedSession = CachedSession.Unloaded

    private val _sessionSnapshotFlow = MutableStateFlow(SessionSnapshot())
    private val sessionSnapshotReadOnly: StateFlow<SessionSnapshot> = _sessionSnapshotFlow.asStateFlow()

    /**
     * Read-only snapshot stream (only `uid` / `hasValidSession` / `hasAlc`).
     * The first access lazily loads the vault once, so constructing the store
     * never touches AndroidKeyStore and pre-existing storage content written
     * before the first read is still observed.
     */
    val sessionSnapshotFlow: StateFlow<SessionSnapshot>
        get() {
            locked { resolveSessionLocked() }
            return sessionSnapshotReadOnly
        }

    @Serializable
    private data class SessionRecord(
        val uid: String? = null,
        // uidKey ("__legacy__" when no uid yet) -> domainKey -> entries in insertion order
        val buckets: Map<String, Map<String, List<CookieEntry>>> = emptyMap()
    )

    @Serializable
    private data class LegacySessionRecord(
        val cookies: Map<String, String> = emptyMap(),
        val uid: String? = null
    )

    // ---- legacy entry points (kept working for RippoContainer / LoginScreen) ----

    fun parseAndSaveCookieHeader(rawCookie: String, uid: String? = null) {
        parseAndSaveCookieHeader(rawCookie, uid, host = null)
    }

    /**
     * Parses a flat `Cookie:` header (`a=b; c=d`). When [host] is known the entries are
     * stored as host-only captured snapshots for that host; otherwise they land in the
     * legacy unspecified-domain bucket. Replaces the whole vault (legacy semantics).
     */
    fun parseAndSaveCookieHeader(rawCookie: String, uid: String? = null, host: String?) {
        locked {
        val normalizedUid = normalizeUid(uid)
        // Domain-segmented candidate encoding (`@domain=.weibo.cn` / `@domain=.weibo.com`
        // marker lines, used by the login flow) keeps the two buckets apart on save.
        if (host == null && rawCookie.contains(DOMAIN_MARKER_PREFIX)) {
            val entries = mutableListOf<CookieEntry>()
            var currentDomain: String? = null
            rawCookie.lines().forEach { line ->
                val trimmed = line.trim()
                when {
                    trimmed.startsWith(DOMAIN_MARKER_PREFIX) -> {
                        val marker = trimmed.removePrefix(DOMAIN_MARKER_PREFIX).trim().lowercase()
                        currentDomain = marker.takeIf {
                            it == ".weibo.cn" || it == ".weibo.com" || it == ".sina.com.cn"
                        }
                    }
                    trimmed.isNotEmpty() && currentDomain != null -> {
                        parseFlatCookieHeader(trimmed).forEach { (name, value) ->
                            entries.add(
                                CookieEntry(
                                    name = name,
                                    value = value,
                                    domain = currentDomain.orEmpty(),
                                    path = "/",
                                    capturedSnapshot = true
                                )
                            )
                        }
                    }
                }
            }
            val byDomain = entries.groupBy { it.domain }
            writeRecord(
                SessionRecord(
                    uid = normalizedUid,
                    buckets = mapOf(bucketKey(normalizedUid) to byDomain)
                )
            )
            return
        }
        // A flat (no domain marker) paste is the mobile .weibo.cn candidate by
        // convention; it is never fanned out to both .weibo.cn and .weibo.com.
        val domain = host?.let { normalizeHost(it) } ?: LEGACY_FLAT_DOMAIN
        val entries = parseFlatCookieHeader(rawCookie).map { (name, value) ->
            CookieEntry(
                name = name,
                value = value,
                domain = domain,
                path = "/",
                capturedSnapshot = true
            )
        }
        writeRecord(
            SessionRecord(
                uid = normalizedUid,
                buckets = mapOf(bucketKey(normalizedUid) to mapOf(domain to entries))
            )
        )
        }
    }

    /**
     * Legacy flat save: replaces the whole vault with unspecified-domain entries under
     * [uid]. Kept so `RippoContainer.saveLoginSession` keeps compiling/ behaving.
     */
    fun saveSession(cookies: Map<String, String>, uid: String? = null) {
        locked {
        val normalizedUid = normalizeUid(uid)
        val entries = cookies.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .map { (name, value) ->
                CookieEntry(name = name.trim(), value = value, domain = LEGACY_FLAT_DOMAIN, path = "/")
            }
        writeRecord(
            SessionRecord(
                uid = normalizedUid,
                buckets = mapOf(bucketKey(normalizedUid) to mapOf(LEGACY_FLAT_DOMAIN to entries))
            )
        )
        }
    }

    // ---- new vault API ----

    /** Replaces all entries of one uid bucket with [entries] (grouped by their domain). */
    fun saveEntries(uid: String?, entries: List<CookieEntry>) {
        locked {
        val normalizedUid = normalizeUid(uid)
        val current = readRecord() ?: SessionRecord()
        val byDomain = LinkedHashMap<String, MutableList<CookieEntry>>()
        entries.filter { it.name.isNotBlank() }.forEach { entry ->
            byDomain.getOrPut(entry.domain.lowercase()) { mutableListOf() }.add(entry)
        }
        val buckets = LinkedHashMap(current.buckets)
        buckets[bucketKey(normalizedUid)] = byDomain
        writeRecord(SessionRecord(uid = normalizedUid ?: current.uid, buckets = buckets))
        }
    }

    /**
     * Merges [entries] into one uid bucket. Explicit (non-snapshot) entries evict any
     * captured-snapshot shadow with the same name. Expired entries delete the matching
     * stored cookie instead of being kept.
     */
    fun putCookies(uid: String?, entries: List<CookieEntry>) {
        locked {
        if (entries.isEmpty()) return
        val normalizedUid = normalizeUid(uid)
        val current = readRecord() ?: SessionRecord()
        val buckets = mutableBuckets(current)
        val bucket = buckets.getOrPut(bucketKey(normalizedUid)) { LinkedHashMap() }
        entries.forEach { entry -> upsert(bucket, entry) }
        writeRecord(SessionRecord(uid = normalizedUid ?: current.uid, buckets = buckets))
        }
    }

    /** Stores WebView-captured flat cookies as host-only shadows for [host]. */
    fun saveCapturedSnapshot(host: String, rawCookieHeader: String, uid: String? = null) {
        val domain = normalizeHost(host)
        val entries = parseFlatCookieHeader(rawCookieHeader).map { (name, value) ->
            CookieEntry(name = name, value = value, domain = domain, path = "/", capturedSnapshot = true)
        }
        putCookies(uid, entries)
    }

    /**
     * Parses and absorbs `Set-Cookie` header values **in their original order**.
     * Each explicit cookie evicts captured-snapshot shadows of the same name; an
     * already-expired cookie (past `Expires` or `Max-Age<=0`) deletes its entry.
     */
    override fun absorbSetCookies(host: String, setCookieHeaders: List<String>, requestPath: String?) {
        absorbSetCookiesInternal(
            host = host,
            setCookieHeaders = setCookieHeaders,
            requestPath = requestPath,
            expectedUid = null,
            checkExpectedUid = false,
        )
    }

    /**
     * Parses and absorbs `Set-Cookie` headers only if the active uid still matches
     * [expectedUid]. Prevents an in-flight response for Account A from writing into
     * Account B's bucket after an account switch or logout+relogin.
     */
    fun absorbSetCookiesForUid(
        expectedUid: String?,
        host: String,
        setCookieHeaders: List<String>,
        requestPath: String? = null,
    ): Boolean = absorbSetCookiesInternal(
        host = host,
        setCookieHeaders = setCookieHeaders,
        requestPath = requestPath,
        expectedUid = expectedUid,
        checkExpectedUid = true,
    )

    private fun absorbSetCookiesInternal(
        host: String,
        setCookieHeaders: List<String>,
        requestPath: String?,
        expectedUid: String?,
        checkExpectedUid: Boolean,
    ): Boolean {
        if (setCookieHeaders.isEmpty()) return false
        val hostDomain = normalizeHost(host)
        var subInvalidatedDomain: String? = null
        var absorbed = false
        val now = nowMs()
        locked {
            val parsed = setCookieHeaders.mapNotNull {
                parseSetCookie(it, hostDomain, requestPath ?: "/", now)
            }
            if (parsed.isEmpty()) return@locked
            val current = readRecord() ?: return@locked
            if (checkExpectedUid && normalizeUid(current.uid) != normalizeUid(expectedUid)) {
                return@locked
            }
            // A deletion marker for SUB invalidates only that domain's SUB value.
            // The uid bucket keeps sibling SUB plus ALC/ALF/SUBP for silent renewal;
            // the bucket itself is never cleared here.
            subInvalidatedDomain = parsed.firstOrNull {
                it.name == SUB_COOKIE_NAME && isDeletionEntry(it, now)
            }?.let { hostDomain }
            putCookies(current.uid, parsed)
            absorbed = true
        }
        if (!absorbed) return false
        val invalidated = subInvalidatedDomain ?: return true
        runCatching { onSubInvalidated(invalidated) }.let { }
        return true
    }

    /** Per-request cookie header. Fail-closed: `path == null` only returns `/` cookies. */
    fun headerFor(host: String, path: String? = null, secure: Boolean = true): String? =
        headerFor(host, path, secure, nowMs())

    internal fun headerFor(host: String, path: String?, secure: Boolean, now: Long): String? {
        locked {
        val normalizedHost = normalizeHost(host)
        if (normalizedHost.isEmpty()) return null
        val record = readRecord() ?: return null
        // Strictly only the active uid bucket: a missing bucket (e.g. after
        // clearUid sets uid=null) must never fall back to another account's cookies.
        val bucket = record.buckets[bucketKey(record.uid)] ?: return null
        val matches = mutableListOf<Pair<String, String>>()
        for ((_, entries) in bucket) {
            for (entry in entries) {
                if (entry.name.isBlank() || entry.value.isBlank() || isDeletedValue(entry.value)) continue
                if (!isExpired(entry, now) && domainMatches(entry.domain, normalizedHost) &&
                    (!entry.secure || secure) && pathMatches(entry.path, path)
                ) {
                    matches.add(entry.name to entry.value)
                }
            }
        }
        // Official-host auth fill (#194 B2): when the target-domain bucket lacks
        // SUB/SUBP/ALF/ALC, borrow only those controlled auth fields from a
        // sibling official bucket (.weibo.cn <-> .weibo.com) or the SSO auth bucket
        // (.sina.com.cn / .sina.cn, which may only lend SUBP/ALF/ALC) in the same
        // uid. XSRF-TOKEN and every other field never cross buckets; the target
        // value always wins, and non-official hosts never receive this fill.
        if (normalizedHost in OFFICIAL_API_HOSTS) {
            val present = matches.mapTo(HashSet()) { it.first }
            for (name in AUTH_SIBLING_COOKIE_NAMES) {
                if (name in present) continue
                sibling@ for ((_, entries) in bucket) {
                    for (entry in entries) {
                        if (entry.name != name) continue
                        if (entry.value.isBlank() || isDeletedValue(entry.value)) continue
                        if (isExpired(entry, now)) continue
                        if (domainMatches(entry.domain, normalizedHost)) continue
                        if (!canLendSiblingAuth(entry.domain, name)) continue
                        if (entry.secure && !secure) continue
                        if (!pathMatches(entry.path, path)) continue
                        matches.add(entry.name to entry.value)
                        break@sibling
                    }
                }
            }
        }
        if (matches.isEmpty()) return null
        // De-duplicate by name keeping the first (insertion-order) entry; explicit
        // Set-Cookie absorption already evicts same-name captured shadows.
        val seen = HashSet<String>()
        val ordered = matches.filter { seen.add(it.first) }
        return ordered.joinToString("; ") { "${it.first}=${it.second}" }
        }
    }

    override fun getCookieHeaderFor(host: String, path: String?, secure: Boolean): String? =
        headerFor(host, path, secure)

    override fun getXsrfTokenFor(host: String): String? {
        locked {
        val normalizedHost = normalizeHost(host)
        if (normalizedHost.isEmpty()) return getXsrfToken()
        val now = nowMs()
        val record = readRecord() ?: return null
        val bucket = record.buckets[bucketKey(record.uid)] ?: return null
        for ((_, entries) in bucket) {
            for (entry in entries) {
                if (entry.name != XSRF_COOKIE_NAME || entry.value.isBlank() ||
                    isDeletedValue(entry.value) || isExpired(entry, now)
                ) continue
                if (domainMatches(entry.domain, normalizedHost)) return entry.value
            }
        }
        return null
        }
    }

    /** Current entries of the active uid (for tests / migration), insertion order. */
    fun entries(): List<CookieEntry> {
        locked {
        val record = readRecord() ?: return emptyList()
        val bucket = record.buckets[bucketKey(record.uid)] ?: return emptyList()
        val now = nowMs()
        return bucket.values.flatten().filter { !isExpired(it, now) }
        }
    }

    fun switchUid(uid: String): Boolean {
        return locked {
            val normalizedUid = normalizeUid(uid) ?: return@locked false
            val current = readRecord() ?: return@locked false
            if (!current.buckets.containsKey(bucketKey(normalizedUid))) return@locked false
            writeRecord(current.copy(uid = normalizedUid))
            true
        }
    }

    fun clearUid(uid: String?) {
        locked {
        val current = readRecord() ?: return
        val buckets = LinkedHashMap(current.buckets)
        buckets.remove(bucketKey(normalizeUid(uid)))
        val nextUid = if (bucketKey(current.uid) in buckets) current.uid else null
        writeRecord(SessionRecord(uid = nextUid, buckets = buckets))
        }
    }

    /** Refreshes the XSRF token (`st`) with an 8-minute TTL by default. */
    fun saveXsrfToken(
        token: String,
        uid: String? = null,
        domain: String = DEFAULT_XSRF_DOMAIN,
        ttlMs: Long = XSRF_TTL_MS
    ) {
        if (token.isBlank()) return
        locked {
            // One read-modify-write under the vault lock: the previous shape did a
            // putCookies RMW plus a second uid RMW that could interleave.
            val current = readRecord()
            val normalizedUid = normalizeUid(uid) ?: normalizeUid(current?.uid)
            val buckets = mutableBuckets(current ?: SessionRecord())
            val bucket = buckets.getOrPut(bucketKey(normalizedUid)) { LinkedHashMap() }
            upsert(
                bucket,
                CookieEntry(
                    name = XSRF_COOKIE_NAME,
                    value = token,
                    domain = domain.lowercase(),
                    path = "/",
                    expiresAtEpochMs = nowMs() + ttlMs,
                    secure = true,
                    capturedSnapshot = false
                )
            )
            writeRecord(SessionRecord(uid = normalizedUid ?: current?.uid, buckets = buckets))
        }
    }

    // ---- CookieProvider (legacy) ----

    /** Flattened legacy view (name -> value). Domain-colliding names keep the first bucket. */
    fun getCookies(): Map<String, String> {
        locked {
        val record = readRecord() ?: return emptyMap()
        val now = nowMs()
        val result = LinkedHashMap<String, String>()
        val bucket = record.buckets[bucketKey(record.uid)] ?: return emptyMap()
        // Prefer the most specific domain buckets first for the flattened view.
        val domains = bucket.keys.sortedWith(
            compareBy<String> { domainPriority(it) }.thenBy { it }
        )
        for (domain in domains) {
            for (entry in bucket[domain].orEmpty()) {
                if (entry.name.isBlank() || entry.value.isBlank() ||
                    isDeletedValue(entry.value) || isExpired(entry, now)
                ) continue
                if (entry.name !in result) result[entry.name] = entry.value
            }
        }
        return result
        }
    }

    override fun getCookieHeader(): String? {
        val cookies = getCookies()
        if (cookies.isEmpty()) return null
        return cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    override fun getXsrfToken(): String? {
        locked {
        val record = readRecord() ?: return null
        val now = nowMs()
        val bucket = record.buckets[bucketKey(record.uid)] ?: return null
        for ((_, entries) in bucket) {
            for (entry in entries) {
                if (entry.name == XSRF_COOKIE_NAME && entry.value.isNotBlank() &&
                    !isDeletedValue(entry.value) && !isExpired(entry, now)
                ) {
                    return entry.value
                }
            }
        }
        return null
        }
    }

    fun getUid(): String? = locked { readRecord()?.uid?.takeIf { it.isNotBlank() } }

    fun hasValidSession(): Boolean {
        locked {
            val record = readRecord() ?: return false
            return recordHasValidSession(record, nowMs())
        }
    }

    /**
     * True when the active uid still holds a usable `ALC` credential captured from
     * an official auth source (`.weibo.cn` / `.weibo.com` / `.sina.com.cn` /
     * `.sina.cn`). This is the gate for silent renewal attempts; the SSO bucket
     * alone never counts as a logged-in session.
     */
    fun hasAlc(): Boolean {
        locked {
            val record = readRecord() ?: return false
            return recordHasAlc(record, nowMs())
        }
    }

    /**
     * 受控 SSO 恢复步骤的 Cookie 头：**只**含 ALC / ALF / SUBP 三个受控认证字段
     * （绝不包含 SUB、XSRF-TOKEN 或任意其他字段），且只对官方 weibo/sina 域名
     * （或 allowLocalhost 下的本地测试域名）返回；其余返回 null。
     * 只供 [dev.rippo.app.data.api.AlcSilentRenewal] 的官方 passport 步骤使用。
     */
    fun restoreAuthHeaderFor(host: String, allowLocalhost: Boolean = false): String? {
        val normalizedHost = normalizeHost(host)
        if (normalizedHost.isEmpty()) return null
        if (!isAllowedRestoreHost(normalizedHost, allowLocalhost)) return null
        locked {
            val record = readRecord() ?: return null
            val bucket = record.buckets[bucketKey(record.uid)] ?: return null
            val now = nowMs()
            val out = LinkedHashMap<String, String>()
            for (name in RESTORE_AUTH_COOKIE_NAMES) {
                for ((_, entries) in bucket) {
                    val hit = entries.firstOrNull {
                        it.name == name && it.value.isNotBlank() && !isDeletedValue(it.value) &&
                            !isExpired(it, now)
                    } ?: continue
                    out[name] = hit.value
                    break
                }
            }
            if (out.isEmpty()) return null
            return out.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }

    /**
     * 受控吸收 ALC 恢复流程返回的 Set-Cookie：只接受 SUB / SUBP / ALF / ALC 四个
     * 受控认证字段（绝不接受 XSRF-TOKEN 或任意其他字段），只接受官方 weibo/sina
     * 域名（或 allowLocalhost 下的本地测试域名）；不触发 onSubInvalidated。
     * 返回实际吸收的条目数。
     */
    fun absorbRestoreSetCookies(
        host: String,
        setCookieHeaders: List<String>,
        requestPath: String? = null,
        allowLocalhost: Boolean = false,
    ): Int = absorbRestoreSetCookiesInternal(
        host = host,
        setCookieHeaders = setCookieHeaders,
        requestPath = requestPath,
        allowLocalhost = allowLocalhost,
        expectedUid = null,
        checkExpectedUid = false,
    )

    /**
     * Same as [absorbRestoreSetCookies], but skips writing when the active uid no
     * longer matches [expectedUid] (e.g. account switched mid-renewal).
     */
    fun absorbRestoreSetCookiesForUid(
        expectedUid: String?,
        host: String,
        setCookieHeaders: List<String>,
        requestPath: String? = null,
        allowLocalhost: Boolean = false,
    ): Int = absorbRestoreSetCookiesInternal(
        host = host,
        setCookieHeaders = setCookieHeaders,
        requestPath = requestPath,
        allowLocalhost = allowLocalhost,
        expectedUid = expectedUid,
        checkExpectedUid = true,
    )

    private fun absorbRestoreSetCookiesInternal(
        host: String,
        setCookieHeaders: List<String>,
        requestPath: String?,
        allowLocalhost: Boolean,
        expectedUid: String?,
        checkExpectedUid: Boolean,
    ): Int {
        if (setCookieHeaders.isEmpty()) return 0
        val hostDomain = normalizeHost(host)
        if (!isAllowedRestoreHost(hostDomain, allowLocalhost)) return 0
        val now = nowMs()
        var absorbed = 0
        locked {
            val parsed = setCookieHeaders
                .mapNotNull { parseSetCookie(it, hostDomain, requestPath ?: "/", now) }
                .filter { it.name in AUTH_SIBLING_COOKIE_NAMES }
            if (parsed.isEmpty()) return@locked
            val current = readRecord() ?: return@locked
            if (checkExpectedUid && normalizeUid(current.uid) != normalizeUid(expectedUid)) {
                return@locked
            }
            // 非官方域（仅 allowLocalhost 下的本地测试宿主）的 host-only 受控字段沿用同 uid 桶内
            // 该字段原有的官方认证域，避免测试宿主名把新值隔离成另一个域桶、旧值仍优先生效。
            // 生产路径严禁把非官方/过宽域名（如 Domain=.com）改写并升格入官方域桶，一律丢弃。
            val bucket = current.buckets[bucketKey(current.uid)]
            val normalizedParsed = parsed.mapNotNull { entry ->
                if (isOfficialSiblingDomain(entry.domain) || isSinaAuthSourceDomain(entry.domain)) {
                    entry
                } else if (allowLocalhost && isLoopbackHost(entry.domain)) {
                    val officialDomain = bucket?.entries?.firstOrNull { (domain, entries) ->
                        (isOfficialSiblingDomain(domain) || isSinaAuthSourceDomain(domain)) &&
                            entries.any { it.name == entry.name }
                    }?.key
                    if (officialDomain != null) entry.copy(domain = officialDomain) else entry
                } else {
                    null
                }
            }
            if (normalizedParsed.isEmpty()) return@locked
            putCookies(current.uid, normalizedParsed)
            absorbed = normalizedParsed.size
        }
        return absorbed
    }

    private fun isAllowedRestoreHost(host: String, allowLocalhost: Boolean): Boolean {
        if (isOfficialSiblingDomain(host) || isSinaAuthSourceDomain(host)) return true
        if (!allowLocalhost) return false
        return isLoopbackHost(host)
    }

    private fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "::1"

    /** A cookie domain that can actually be sent to an official Weibo host. */
    private fun isUsableDomain(domain: String): Boolean =
        domainMatches(domain, "m.weibo.cn") || domainMatches(domain, "weibo.com")

    fun clearSession() {
        locked {
            storage.remove(KEY_SESSION_ENC)
            cachedSession = CachedSession.Absent
            publishSnapshotLocked(CachedSession.Absent)
        }
        runCatching { onSessionCleared() }.let { }
    }

    fun clear() = clearSession()

    /**
     * Explicit load outcome: [SessionStatus.ABSENT] (never logged in / cleared)
     * vs [SessionStatus.DECRYPT_FAILED] (stored record unreadable). The legacy
     * null-returning APIs stay source- and behaviour-compatible and map both
     * failure kinds to "no session".
     */
    fun sessionStatus(): SessionStatus = locked {
        when (resolveSessionLocked()) {
            CachedSession.Absent -> SessionStatus.ABSENT
            is CachedSession.Loaded -> SessionStatus.PRESENT
            is CachedSession.Failed -> SessionStatus.DECRYPT_FAILED
            CachedSession.Unloaded -> error("Session cache was not resolved")
        }
    }

    // ---- internals ----

    /** Must be called while holding [lock]. */
    private fun readRecord(): SessionRecord? =
        (resolveSessionLocked() as? CachedSession.Loaded)?.record

    /** Must be called while holding [lock]. */
    private fun resolveSessionLocked(): CachedSession {
        val cached = cachedSession
        val resolved = if (cached is CachedSession.Unloaded) {
            loadSessionLocked().also { cachedSession = it }
        } else {
            cached
        }
        publishSnapshotLocked(resolved)
        return resolved
    }

    /** Must be called while holding [lock]. */
    private fun loadSessionLocked(): CachedSession {
        val encoded = storage.getString(KEY_SESSION_ENC) ?: return CachedSession.Absent
        val plain = try {
            val cipherBytes = Base64.getDecoder().decode(encoded)
            cipher.decrypt(cipherBytes).toString(Charsets.UTF_8)
        } catch (t: Throwable) {
            // Attribution only: never echo ciphertext or exception messages.
            return CachedSession.Failed(t.javaClass.simpleName.ifBlank { "DecryptFailed" })
        }
        runCatching {
            json.decodeFromString(SessionRecord.serializer(), plain)
        }.getOrNull()?.let { return CachedSession.Loaded(it) }
        // Migration from the previous flat format.
        val migrated = runCatching {
            val legacy = json.decodeFromString(LegacySessionRecord.serializer(), plain)
            val entries = legacy.cookies.entries.map { (name, value) ->
                CookieEntry(name = name, value = value, domain = "", path = "/")
            }
            SessionRecord(
                uid = legacy.uid?.takeIf { it.isNotBlank() },
                buckets = mapOf(bucketKey(legacy.uid) to mapOf("" to entries))
            )
        }.getOrNull()
        return if (migrated != null) {
            CachedSession.Loaded(migrated)
        } else {
            CachedSession.Failed("UnreadableSessionPayload")
        }
    }

    private fun writeRecord(record: SessionRecord) {
        val payload = json.encodeToString(SessionRecord.serializer(), record)
        val encrypted = cipher.encrypt(payload.toByteArray(Charsets.UTF_8))
        storage.putString(KEY_SESSION_ENC, Base64.getEncoder().encodeToString(encrypted))
        // Publish only after the encrypted write succeeds so a failing storage
        // write never leaves the cache claiming an unpersisted record.
        val loaded = CachedSession.Loaded(record)
        cachedSession = loaded
        publishSnapshotLocked(loaded)
    }

    /** Must be called while holding [lock]. */
    private fun publishSnapshotLocked(state: CachedSession) {
        val record = (state as? CachedSession.Loaded)?.record
        val snapshot = if (record == null) {
            SessionSnapshot()
        } else {
            val now = nowMs()
            SessionSnapshot(
                uid = record.uid?.takeIf { it.isNotBlank() },
                hasValidSession = recordHasValidSession(record, now),
                hasAlc = recordHasAlc(record, now),
            )
        }
        if (_sessionSnapshotFlow.value != snapshot) {
            _sessionSnapshotFlow.value = snapshot
        }
    }

    private fun recordHasValidSession(record: SessionRecord, now: Long): Boolean {
        val bucket = record.buckets[bucketKey(record.uid)] ?: return false
        return bucket.values.flatten().any {
            it.name == SUB_COOKIE_NAME && it.value.isNotBlank() && !isDeletedValue(it.value) &&
                !isExpired(it, now) &&
                (isUsableDomain(it.domain) || canLendSiblingAuth(it.domain, it.name))
        }
    }

    private fun recordHasAlc(record: SessionRecord, now: Long): Boolean {
        val bucket = record.buckets[bucketKey(record.uid)] ?: return false
        return bucket.values.flatten().any {
            it.name == ALC_COOKIE_NAME && it.value.isNotBlank() &&
                !isDeletedValue(it.value) && !isExpired(it, now) &&
                (isUsableDomain(it.domain) || isSinaAuthSourceDomain(it.domain))
        }
    }

    private fun mutableBuckets(record: SessionRecord): MutableMap<String, MutableMap<String, MutableList<CookieEntry>>> {
        val out = LinkedHashMap<String, MutableMap<String, MutableList<CookieEntry>>>()
        for ((uidKey, byDomain) in record.buckets) {
            val domains = LinkedHashMap<String, MutableList<CookieEntry>>()
            for ((domain, entries) in byDomain) domains[domain] = entries.toMutableList()
            out[uidKey] = domains
        }
        return out
    }

    private fun upsert(
        bucket: MutableMap<String, MutableList<CookieEntry>>,
        entry: CookieEntry
    ) {
        val domainKey = entry.domain.lowercase()
        val now = nowMs()
        if (!entry.capturedSnapshot) {
            // An explicit Set-Cookie evicts same-name captured shadows only inside
            // the same domain family: a .weibo.cn update must not delete the
            // .weibo.com shadow (and vice versa).
            val family = bucket.keys.filter { sameDomainFamily(it, domainKey) }
            for (key in family) {
                bucket[key]?.removeAll { it.capturedSnapshot && it.name == entry.name }
            }
        }
        // `SUB=deleted`, blank values and already-expired cookies all mean "remove
        // this name from this domain family". Only this cookie name is removed:
        // sibling family cookies and ALC/ALF/SUBP in the same uid bucket survive.
        if (isDeletionEntry(entry, now)) {
            val family = bucket.keys.filter { sameDomainFamily(it, domainKey) }
            for (key in family) {
                val list = bucket[key] ?: continue
                list.removeAll { it.name == entry.name }
                if (list.isEmpty()) bucket.remove(key)
            }
            return
        }
        val list = bucket.getOrPut(domainKey) { mutableListOf() }
        list.removeAll { it.name == entry.name && it.path == entry.path }
        list.add(entry.copy(domain = domainKey))
    }

    companion object {
        internal const val KEY_SESSION_ENC = "session_enc"
        const val XSRF_COOKIE_NAME = "XSRF-TOKEN"
        internal const val SUB_COOKIE_NAME = "SUB"
        internal const val ALC_COOKIE_NAME = "ALC"
        internal const val ALF_COOKIE_NAME = "ALF"
        internal const val SUBP_COOKIE_NAME = "SUBP"
        const val DEFAULT_XSRF_DOMAIN = ".weibo.cn"
        const val XSRF_TTL_MS: Long = 8 * 60 * 1000L
        private const val LEGACY_BUCKET = "__legacy__"
        private const val DOMAIN_MARKER_PREFIX = "@domain="
        private const val LEGACY_FLAT_DOMAIN = ".weibo.cn"

        /** Exact official API hosts eligible for SUB/SUBP/ALF sibling fill (#194 B2). */
        internal val OFFICIAL_API_HOSTS: Set<String> =
            setOf("m.weibo.cn", "weibo.com", "www.weibo.com", "api.weibo.com")

        /**
         * The only cookie names that may be borrowed from a sibling official
         * bucket. XSRF-TOKEN and arbitrary fields are never in this list.
         */
        internal val AUTH_SIBLING_COOKIE_NAMES: List<String> = listOf("SUB", "SUBP", "ALF", "ALC")

        /** SSO auth buckets may only lend these controlled fields (never SUB/XSRF). */
        internal val SINA_AUTH_SIBLING_COOKIE_NAMES: List<String> = listOf("SUBP", "ALF", "ALC")

        /** ALC 恢复步骤可携带的受控认证字段（不含 SUB / XSRF）。 */
        internal val RESTORE_AUTH_COOKIE_NAMES: List<String> =
            listOf(ALC_COOKIE_NAME, ALF_COOKIE_NAME, SUBP_COOKIE_NAME)

        fun createAndroid(
            context: Context,
            onSubInvalidated: (domain: String) -> Unit = {},
            onSessionCleared: () -> Unit = {},
        ): SecureCookieStore = SecureCookieStore(
            storage = SharedPreferencesKeyValueStorage.fromContext(context),
            cipher = AndroidKeyStoreCipherEngine(),
            onSubInvalidated = onSubInvalidated,
            onSessionCleared = onSessionCleared,
        )

        internal fun bucketKey(uid: String?): String = uid?.takeIf { it.isNotBlank() } ?: LEGACY_BUCKET

        internal fun normalizeUid(uid: String?): String? = uid?.trim()?.takeIf { it.isNotEmpty() }

        internal fun normalizeHost(host: String): String =
            host.trim().lowercase().trimEnd('.')

        internal fun domainMatches(cookieDomain: String, host: String): Boolean {
            val domain = cookieDomain.lowercase().trim()
            val normalizedHost = normalizeHost(host)
            if (normalizedHost.isEmpty()) return false
            return when {
                // Fail-closed: a legacy/migrated entry with no domain is never sent
                // to either .weibo.cn or .weibo.com (it must not match both).
                domain.isEmpty() -> false
                domain.startsWith(".") ->
                    normalizedHost == domain.substring(1) || normalizedHost.endsWith(domain)
                else -> normalizedHost == domain
            }
        }

        /** True for cookie domains inside the two official families (.weibo.cn / .weibo.com). */
        internal fun isOfficialSiblingDomain(cookieDomain: String): Boolean {
            val domain = cookieDomain.lowercase().trim().trimStart('.').trimEnd('.')
            if (domain.isEmpty()) return false
            return domain == "weibo.cn" || domain.endsWith(".weibo.cn") ||
                domain == "weibo.com" || domain.endsWith(".weibo.com")
        }

        /** True for official Sina SSO cookie domains (.sina.com.cn / .sina.cn). */
        internal fun isSinaAuthSourceDomain(cookieDomain: String): Boolean {
            val domain = cookieDomain.lowercase().trim().trimStart('.').trimEnd('.')
            if (domain.isEmpty()) return false
            return domain == "sina.com.cn" || domain.endsWith(".sina.com.cn") ||
                domain == "sina.cn" || domain.endsWith(".sina.cn")
        }

        /** Controlled cross-domain auth fill: only allowlisted names from sibling sources. */
        internal fun canLendSiblingAuth(cookieDomain: String, name: String): Boolean {
            if (name in AUTH_SIBLING_COOKIE_NAMES && isOfficialSiblingDomain(cookieDomain)) return true
            return name in SINA_AUTH_SIBLING_COOKIE_NAMES && isSinaAuthSourceDomain(cookieDomain)
        }

        /** `SUB=deleted` (or any auth field set to that placeholder) is a deletion, not a value. */
        internal fun isDeletedValue(value: String): Boolean =
            value.trim().trim('"').equals("deleted", ignoreCase = true)

        /** Blank, expired or `deleted`-placeholder Set-Cookie entries delete the stored cookie. */
        internal fun isDeletionEntry(entry: CookieEntry, nowMs: Long): Boolean =
            entry.value.isBlank() || isDeletedValue(entry.value) || isExpired(entry, nowMs)

        /** True when two cookie domains overlap (same host family): equal or one suffixes the other. */
        internal fun sameDomainFamily(a: String, b: String): Boolean {
            val x = a.lowercase().trim().trimStart('.')
            val y = b.lowercase().trim().trimStart('.')
            if (x.isEmpty() || y.isEmpty()) return x == y
            return x == y || x.endsWith(".$y") || y.endsWith(".$x")
        }

        internal fun pathMatches(cookiePath: String, requestPath: String?): Boolean {
            val effective = cookiePath.ifBlank { "/" }
            if (requestPath == null) return effective == "/"
            val path = requestPath.ifBlank { "/" }
            if (path == effective) return true
            if (!path.startsWith(effective)) return false
            return effective.endsWith("/") || path.getOrNull(effective.length) == '/'
        }

        internal fun isExpired(entry: CookieEntry, nowMs: Long): Boolean =
            entry.expiresAtEpochMs != null && entry.expiresAtEpochMs <= nowMs

        private fun domainPriority(domain: String): Int = when {
            domain.startsWith(".") -> 0
            domain.isEmpty() -> 2
            else -> 1
        }

        internal fun parseFlatCookieHeader(raw: String): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            raw.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val name = part.substring(0, idx).trim()
                    val value = part.substring(idx + 1).trim()
                    if (name.isNotEmpty() && value.isNotEmpty()) out.add(name to value)
                }
            }
            return out
        }

        /**
         * Parses one `Set-Cookie` value. Returns null for malformed headers.
         * A cookie whose domain does not match [hostDomain] is dropped (fail-closed).
         */
        internal fun parseSetCookie(
            header: String,
            hostDomain: String,
            requestPath: String,
            nowMs: Long = System.currentTimeMillis()
        ): CookieEntry? {
            val parts = header.split(';')
            if (parts.isEmpty()) return null
            val first = parts[0]
            val eq = first.indexOf('=')
            if (eq <= 0) return null
            val name = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim().trim('"')
            if (name.isEmpty()) return null

            var domain: String? = null
            var path: String? = null
            var secure = false
            var maxAge: Long? = null
            var expires: Long? = null
            for (rawAttr in parts.drop(1)) {
                val attr = rawAttr.trim()
                if (attr.isEmpty()) continue
                val attrEq = attr.indexOf('=')
                val attrName = (if (attrEq >= 0) attr.substring(0, attrEq) else attr).trim().lowercase()
                val attrValue = if (attrEq >= 0) attr.substring(attrEq + 1).trim() else ""
                when (attrName) {
                    "domain" -> domain = attrValue.lowercase().trimEnd('.')
                    "path" -> path = attrValue
                    "secure" -> secure = true
                    "max-age" -> maxAge = attrValue.toLongOrNull()
                    "expires" -> expires = parseHttpDate(attrValue)
                }
            }
            val effectiveDomain = when {
                domain.isNullOrBlank() -> hostDomain // host-only
                domain.startsWith(".") -> domain
                else -> ".$domain"
            }
            if (!domainMatches(effectiveDomain, hostDomain)) return null
            val effectivePath = path?.takeIf { it.startsWith("/") } ?: defaultPath(requestPath)
            val now = nowMs
            val expiresAt = when {
                maxAge != null -> if (maxAge <= 0) 0L else now + maxAge * 1000L
                expires != null -> expires
                else -> null
            }
            return CookieEntry(
                name = name,
                value = value,
                domain = effectiveDomain,
                path = effectivePath,
                expiresAtEpochMs = expiresAt,
                secure = secure,
                capturedSnapshot = false
            )
        }

        private fun defaultPath(requestPath: String): String {
            if (requestPath.isBlank() || !requestPath.startsWith("/")) return "/"
            val lastSlash = requestPath.lastIndexOf('/')
            return if (lastSlash <= 0) "/" else requestPath.substring(0, lastSlash)
        }

        private fun parseHttpDate(value: String): Long? {
            val cleaned = value.trim()
            if (cleaned.isEmpty()) return null
            val formats = listOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEE, dd-MMM-yy HH:mm:ss zzz",
                "EEEE, dd-MMM-yy HH:mm:ss zzz"
            )
            for (pattern in formats) {
                val fmt = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                fmt.timeZone = java.util.TimeZone.getTimeZone("GMT")
                runCatching { return fmt.parse(cleaned)?.time }.let { }
            }
            return null
        }
    }
}
