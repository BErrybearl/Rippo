package dev.rippo.app.core.di

import android.content.Context
import dev.rippo.app.data.api.AlcSilentRenewal
import dev.rippo.app.data.api.CookieHeaderInterceptor
import dev.rippo.app.data.api.HeartbeatResult
import dev.rippo.app.data.api.SessionHeartbeat
import dev.rippo.app.data.api.SessionRenewalCoordinator
import dev.rippo.app.data.api.WeiboCookieCandidate
import dev.rippo.app.data.api.WeiboLoginCookies
import dev.rippo.app.data.api.WeiboLoginVerifier
import dev.rippo.app.data.api.WeiboVerifiedProfile
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiClient
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.local.prefs.DataStoreRippoPreferencesRepository
import dev.rippo.app.data.local.prefs.RippoPreferencesDataStoreFactory
import dev.rippo.app.data.local.prefs.RippoPreferencesRepository
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.data.repo.FilterBackupCoordinator
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.RoomAccountRegistry
import dev.rippo.app.data.repo.RoomBrowseHistoryStore
import dev.rippo.app.data.repo.RoomDraftStore
import dev.rippo.app.data.repo.RoomFilterConfigStore
import dev.rippo.app.data.repo.RoomReadLaterStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.media.MediaDownloadManager
import dev.rippo.app.media.MediaDuplicateLookup
import dev.rippo.app.media.MediaStoreDownloadSink
import dev.rippo.app.media.OkHttpMediaByteFetcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Lightweight manual dependency container for Rippo.
 * Avoids reflection and annotation-processor DI frameworks while keeping singletons clean.
 */
class RippoContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val database: RippoDatabase by lazy {
        RippoDatabase.createPersistent(appContext)
    }

    val preferencesRepository: RippoPreferencesRepository by lazy {
        DataStoreRippoPreferencesRepository(
            dataStore = RippoPreferencesDataStoreFactory.create(appContext)
        )
    }

    val cookieStore: SecureCookieStore by lazy {
        // 单域 SUB 被显式删除时仅请求一次退避+单飞的静默续期，绝不清空账号桶。
        SecureCookieStore.createAndroid(
            context = appContext,
            onSubInvalidated = { requestSilentRenewal() },
            onSessionCleared = { sessionRenewalCoordinator.reset() },
        )
    }

    /** App 级作用域：仅用于后端静默续期，随进程存活。 */
    private val renewalScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 进程内 24h 周期巡检是否已经启动（幂等）。 */
    @Volatile
    private var periodicSessionRenewalStarted: Boolean = false

    /**
     * ALC 静默续期调度器：有 ALC 时才尝试，失败按退避冷却、并发单飞、账号切换
     * 不阻塞新账号；默认实现是 [AlcSilentRenewal]（心跳优先，无有效 SUB 且有
     * ALC 时走受控的 visitor → genvisitor2 → sso/v2/login?source=visitor_restore）。
     */
    val sessionRenewalCoordinator: SessionRenewalCoordinator by lazy {
        SessionRenewalCoordinator(
            renewal = AlcSilentRenewal(
                heartbeat = sessionHeartbeat,
                cookieStore = cookieStore,
            ),
            hasAlc = { cookieStore.hasAlc() },
            uidProvider = { cookieStore.getUid() },
        )
    }

    private fun requestSilentRenewal() {
        renewalScope.launch {
            try {
                sessionRenewalCoordinator.maybeRenew()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 续期是尽力而为：失败只归因，绝不清空会话、绝不假登出。
            }
        }
    }

    /**
     * 进程内 24h 周期续期巡检（冷启/前台调用，幂等）：
     * 在 [renewalScope] 上挂一个轻量循环，每隔 [PERIODIC_RENEWAL_INTERVAL_MS] 看一次
     * [SessionRenewalCoordinator.isPeriodicRenewalDue]；到点才做一次例行续期，
     * 其余时间只读时钟。不阻塞主线程，不引入 WorkManager 或新依赖。
     */
    fun ensurePeriodicSessionRenewal() {
        if (periodicSessionRenewalStarted) return
        synchronized(this) {
            if (periodicSessionRenewalStarted) return
            periodicSessionRenewalStarted = true
        }
        renewalScope.launch {
            while (isActive) {
                runPeriodicSessionRenewalOnce()
                delay(PERIODIC_RENEWAL_INTERVAL_MS)
            }
        }
    }

    private suspend fun runPeriodicSessionRenewalOnce() {
        try {
            sessionRenewalCoordinator.maybeRenewIfDue()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 续期尽力而为：失败只归因，绝不清空会话、绝不假登出。
        }
    }

    /** 退出登录/登录态清理后重置续期退避与 24h 周期状态（供 integrator 的 clearSession 接线）。 */
    fun resetSessionRenewalState() {
        sessionRenewalCoordinator.reset()
    }

    val cookieHeaderInterceptor: CookieHeaderInterceptor by lazy {
        CookieHeaderInterceptor(cookieProvider = cookieStore)
    }

    val okHttpClient: OkHttpClient by lazy {
        // 关闭自动重定向：由 CookieHeaderInterceptor 手控跳转并逐跳吸收 Set-Cookie，
        // 避免 OkHttp 自动重定向绕过手控逻辑或跨域转发 Cookie。
        CookieHeaderInterceptor.followRedirectsDisabled(
            OkHttpClient.Builder()
                .addInterceptor(cookieHeaderInterceptor)
        ).build()
    }

    val weiboApiClient: WeiboApiClient by lazy {
        WeiboApiClient(httpClient = okHttpClient)
    }

    /** 冷启动/前台会话心跳：复用带 Cookie 拦截器的客户端与加密 Cookie 存储。 */
    val sessionHeartbeat: SessionHeartbeat by lazy {
        SessionHeartbeat(
            httpClient = okHttpClient,
            cookieStore = cookieStore,
            cookieProvider = cookieStore,
        )
    }

    val weiboActionApi: WeiboActionApi by lazy {
        WeiboActionApi(
            httpClient = okHttpClient,
            // Mobile writes need `st` in the body: read the cached XSRF-TOKEN and,
            // when it is missing or expired, force one session heartbeat to refresh it.
            xsrfProvider = {
                cookieStore.getXsrfTokenFor(WeiboActionApi.MOBILE_XSRF_HOST)
                    ?.takeIf { it.isNotBlank() }
                    ?: refreshSessionHeartbeat(force = true)?.xsrfToken?.takeIf { it.isNotBlank() }
                    ?: cookieStore.getXsrfTokenFor(WeiboActionApi.MOBILE_XSRF_HOST)
                        ?.takeIf { it.isNotBlank() }
            },
            // Desktop favorites: only reports the `.weibo.com` token; when null the
            // action API first warms up weibo.com/ so the interceptor absorbs XSRF-TOKEN.
            webXsrfProvider = {
                cookieStore.getXsrfTokenFor(WeiboActionApi.WEB_XSRF_HOST)
                    ?.takeIf { it.isNotBlank() }
            }
        )
    }

    /** 登录候选校验器：显式携带候选 Cookie 请求 `/api/config`，不走会话 Cookie 拦截器。 */
    val weiboLoginVerifier: WeiboLoginVerifier by lazy {
        WeiboLoginVerifier()
    }

    /**
     * 最近一次经 `/api/config` 校验通过的真实账号资料（昵称/头像/关注数/粉丝数）。
     * 仅供登录信息展示层读取；校验失败不更新此值，落盘以 SecureCookieStore 与账号表为准。
     */
    @Volatile
    var lastVerifiedLoginProfile: WeiboVerifiedProfile? = null
        private set

    /**
     * 「显示最近赞过的微博」开关快照：由 RippoNavGraph 在偏好变化时同步写入，
     * 供容器内 ContentFilterEngine 构造点读取（过滤 titleText 含「赞过」「打赏」的条目）。
     */
    @Volatile
    var showRecentlyLiked: Boolean = true

    val contentFilterEngine: ContentFilterEngine by lazy {
        ContentFilterEngine(FilterConfig(), showRecentlyLiked = showRecentlyLiked)
    }

    val filterConfigStore: RoomFilterConfigStore by lazy {
        RoomFilterConfigStore(database.filterRuleDao())
    }

    val readLaterStore: RoomReadLaterStore by lazy {
        RoomReadLaterStore(database.readLaterDao())
    }

    val browseHistoryStore: RoomBrowseHistoryStore by lazy {
        RoomBrowseHistoryStore(database.browseHistoryDao())
    }

    val draftStore: RoomDraftStore by lazy {
        RoomDraftStore(database.draftDao())
    }

    val accountRegistry: RoomAccountRegistry by lazy {
        RoomAccountRegistry(database.accountDao())
    }

    val readPositionStore: ReadPositionStore by lazy {
        SharedPreferencesReadPositionStore(appContext)
    }

    val timelineRemoteSource: TimelineRemoteSource by lazy {
        WeiboTimelineRemoteSource(
            apiClient = weiboApiClient,
            cookieStore = cookieStore
        )
    }

    val feedRepository: FeedRepository by lazy {
        FeedRepository(
            remoteSource = timelineRemoteSource,
            filterEvaluator = object : PostFilterEvaluator {
                override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean {
                    return ContentFilterEngine(
                        config,
                        showRecentlyLiked = showRecentlyLiked,
                    ).shouldHidePost(post)
                }
            },
            readPositionStore = readPositionStore
        )
    }

    val backupCoordinator: FilterBackupCoordinator by lazy {
        FilterBackupCoordinator()
    }

    val mediaDownloadManager: MediaDownloadManager by lazy {
        val sink = MediaStoreDownloadSink(appContext)
        MediaDownloadManager(
            // 媒体抓取用独立默认客户端（不带会话 Cookie），禁止注入会话 OkHttpClient。
            fetcher = OkHttpMediaByteFetcher(),
            sink = sink,
            duplicateLookup = MediaDuplicateLookup { fileName -> sink.findExisting(fileName) },
        )
    }

    fun filterEngine(config: FilterConfig): ContentFilterEngine =
        ContentFilterEngine(config, showRecentlyLiked = showRecentlyLiked)

    /**
     * 刷新会话心跳（冷启动时由 MainActivity 触发）：
     * 仅当本地存在登录态时执行 `GET /` → `GET /api/config` 并刷新 `st`；
     * 心跳失败只返回归因结果、绝不清空会话，[kotlinx.coroutines.CancellationException]
     * 由 [SessionHeartbeat.check] 原样上抛不吞。无登录态时直接返回 null（不发请求）。
     */
    suspend fun refreshSessionHeartbeat(force: Boolean = true): HeartbeatResult? {
        if (!cookieStore.hasValidSession()) {
            // 没有可用域的 SUB（例如两侧 SUB 都收到 deleted），但仍留有 ALC：
            // 走退避+单飞的静默续期尝试；无 ALC 或仍在冷却期时直接返回 null，
            // 不空发请求，失败结果只用于归因。
            if (!cookieStore.hasAlc()) return null
            return sessionRenewalCoordinator.maybeRenew().heartbeat
        }
        // 非强制（冷启/前台）时，若 24h 周期到点则改走一次例行受控续期；
        // 未到点仍走原心跳（新鲜窗口内 force=false 会直接跳过）。
        if (!force && sessionRenewalCoordinator.isPeriodicRenewalDue()) {
            val periodic = sessionRenewalCoordinator.maybeRenewIfDue()
            if (periodic.attempted) return periodic.heartbeat
        }
        return sessionHeartbeat.check(force = force)
    }

    /**
     * 保存登录会话（候选校验门禁）：
     * 1) 解析分域候选 Cookie，必须含精确 `SUB`；
     * 2) 用候选 Cookie 请求 `GET https://m.weibo.cn/api/config` 并拉取真实资料，
     *    解析出非空 uid 才继续——校验失败直接抛异常，本地不落盘、不注册假账号，
     *    调用方保留可重试状态（不再用 rawCookie.hashCode 伪造 `weibo_xxx` UID）；
     * 3) 校验通过后才写入加密会话存储与账号表，screenName/avatarUrl 使用真实资料。
     */
    suspend fun saveLoginSession(rawCookie: String): String {
        val candidate = WeiboLoginCookies.parseCandidate(rawCookie)
        require(candidate.hasAnySub()) { "候选登录凭据缺少 SUB" }

        // 先验后存：verifyCandidate 失败抛异常时下方落盘代码不会执行。
        val verified = weiboLoginVerifier.verifyCandidate(candidate)
        val resolvedUid = verified.uid

        // 分域落盘：移动域 / 桌面域 / 官方 SSO 认证域分开标记 capturedSnapshot 影子
        // （WebView 捕获丢失真实 Domain/Path 属性），后续服务端显式 Set-Cookie 同名
        // 条目会淘汰影子。SSO 桶只含 SUBP/ALF/ALC 受控字段，不含 SUB/XSRF。
        val entries = buildLoginSessionEntries(candidate)
        cookieStore.saveEntries(resolvedUid, entries)
        // /api/config 返回的 st 是服务端显式值：经 saveXsrfToken 落盘，绑定 8 分钟 TTL，
        // 不走无过期时间的 capturedSnapshot 条目（过期后由 getXsrfTokenFor fail-closed）。
        verified.xsrfToken?.takeIf { it.isNotBlank() }?.let { xsrf ->
            cookieStore.saveXsrfToken(xsrf, uid = resolvedUid)
        }
        // 新登录态（可能换了账号）不受旧账号的续期冷却阻塞。
        sessionRenewalCoordinator.reset()
        lastVerifiedLoginProfile = verified
        accountRegistry.register(
            uid = resolvedUid,
            screenName = verified.screenName?.takeIf { it.isNotBlank() }
                ?: "微博用户 $resolvedUid",
            encryptedTokenRef = "keystore:session:$resolvedUid",
            avatarUrl = verified.avatarUrl,
            followCount = verified.followCount ?: 0L,
            followerCount = verified.followerCount ?: 0L,
            isActive = true
        )
        return resolvedUid
    }

    companion object {
        /** 进程内周期巡检节拍：只查看是否到 24h 周期，不到点不发请求。 */
        const val PERIODIC_RENEWAL_INTERVAL_MS: Long = 15 * 60 * 1000L
    }
}

/**
 * 候选凭据 → 加密 Vault 条目映射（纯函数，供单测直接核验持久化内容）：
 * - `.weibo.cn` / `.weibo.com` 保留登录态站点 Cookie；
 * - `.sina.com.cn` 只保存官方 SSO 域采集到的 SUBP/ALF/ALC（受控字段），
 *   供 `headerFor` 对官方 API host 做受控跨域补全与静默续期判定。
 */
internal fun buildLoginSessionEntries(candidate: WeiboCookieCandidate): List<CookieEntry> {
    val entries = mutableListOf<CookieEntry>()
    fun appendBucket(domain: String, header: String?, allowedNames: Collection<String>? = null) {
        if (header.isNullOrBlank()) return
        WeiboLoginCookies.parseCookieHeader(header).forEach { (name, value) ->
            if (name.isBlank() || value.isBlank() || WeiboLoginCookies.isDeletedValue(value)) {
                return@forEach
            }
            if (allowedNames != null && name !in allowedNames) return@forEach
            entries += CookieEntry(
                name = name,
                value = value,
                domain = domain,
                path = "/",
                capturedSnapshot = true,
            )
        }
    }
    appendBucket(WeiboLoginCookies.DOMAIN_CN, candidate.cnCookieHeader)
    appendBucket(WeiboLoginCookies.DOMAIN_COM, candidate.comCookieHeader)
    // SSO 桶二次收口：即使候选被手工构造夹带 SUB/XSRF/任意字段，也只落受控字段。
    appendBucket(
        WeiboLoginCookies.DOMAIN_SINA,
        candidate.sinaCookieHeader,
        allowedNames = WeiboLoginCookies.SSO_AUTH_COOKIE_NAMES,
    )
    return entries
}

private class SharedPreferencesReadPositionStore(
    context: Context
) : ReadPositionStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun saveLastReadPostId(groupId: String, postId: String) {
        withContext(Dispatchers.IO) {
            prefs.edit().putString(keyFor(groupId), postId).apply()
        }
    }

    override suspend fun getLastReadPostId(groupId: String): String? =
        withContext(Dispatchers.IO) {
            prefs.getString(keyFor(groupId), null)
        }

    override suspend fun clearLastReadPostId(groupId: String) {
        withContext(Dispatchers.IO) {
            prefs.edit().remove(keyFor(groupId)).apply()
        }
    }

    private fun keyFor(groupId: String): String = "last_read_$groupId"

    private companion object {
        const val PREFS_NAME = "rippo_read_positions"
    }
}

private class WeiboTimelineRemoteSource(
    private val apiClient: WeiboApiClient,
    private val cookieStore: SecureCookieStore
) : TimelineRemoteSource {

    override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
        if (!cookieStore.hasValidSession()) {
            return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        }
        val page = apiClient.fetchFollowingTimeline(
            maxId = maxId,
            count = count.takeIf { it > 0 },
        )
        return TimelinePage(
            posts = page.posts,
            nextMaxId = page.maxId,
            hasMore = page.hasMore
        )
    }

    override suspend fun fetchGroups(): List<FeedGroup> {
        if (!cookieStore.hasValidSession()) {
            return emptyList()
        }
        return apiClient.fetchGroups()
    }

    override suspend fun fetchGroupTimeline(
        groupId: String,
        maxId: String?,
        count: Int
    ): TimelinePage {
        if (!cookieStore.hasValidSession()) {
            return TimelinePage(posts = emptyList(), nextMaxId = null, hasMore = false)
        }
        val page = apiClient.fetchGroupTimeline(
            groupId = groupId,
            maxId = maxId,
            count = count
        )
        return TimelinePage(
            posts = page.posts,
            nextMaxId = page.maxId,
            hasMore = page.hasMore
        )
    }
}
