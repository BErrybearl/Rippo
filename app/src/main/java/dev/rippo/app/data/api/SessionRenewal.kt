package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 「登录态 ALC 静默续期与防误登出」的纯 Kotlin 调度与结果模型（无 Android 依赖）。
 *
 * 失败只做归因（[OnlineFailureKind]），本文件的任何路径都不清空
 * `SecureCookieStore` 中的账号桶/凭据；真正的登出仍只由用户主动退出触发。
 */
data class SessionRenewalResult(
    val attempted: Boolean,
    /**
     * 表示本次静默续期已确认会话有效（非空 uid）：既有心跳链路或
     * [AlcSilentRenewal] 的受控 ALC 恢复成功后，都会再经 `SessionHeartbeat.check`
     * 的 `/api/config` 结果确认，不凭流程自报成功。
     */
    val renewed: Boolean,
    val failureKind: OnlineFailureKind? = null,
    val cooldownRemainingMs: Long = 0L,
    val heartbeat: HeartbeatResult? = null,
) {
    /** HeartbeatResult 已自行脱敏 token；这里不追加任何凭据原文。 */
    override fun toString(): String =
        "SessionRenewalResult(attempted=$attempted, renewed=$renewed, " +
            "failureKind=$failureKind, cooldownRemainingMs=$cooldownRemainingMs, heartbeat=$heartbeat)"
}

/**
 * 可注入的静默续期动作。实现必须遵守：失败/异常只返回归因，绝不清空本地会话。
 */
fun interface SessionRenewal {
    suspend fun renew(): HeartbeatResult
}

/**
 * 仅复用已验证 [SessionHeartbeat] 链路的静默续期实现（历史默认，保留旧测试兼容）。
 * 生产默认已换为 [AlcSilentRenewal]：心跳优先，无有效 SUB 且有 ALC 时走受控恢复。
 */
class HeartbeatSessionRenewal(
    private val heartbeat: SessionHeartbeat,
) : SessionRenewal {
    override suspend fun renew(): HeartbeatResult = heartbeat.check(force = true)

    override fun toString(): String = "HeartbeatSessionRenewal(heartbeat=<redacted>)"
}

/**
 * 退避 + 单飞的静默续期调度器：
 * - 仅当本地存在可用 `ALC` 时才尝试（无 ALC 直接跳过，不发请求）；
 * - 首次立即尝试；失败后按 [minRetryIntervalMs] 起步指数退避（上限
 *   [maxBackoffIntervalMs]），成功后退避归零；
 * - 同一时刻只有一个续期请求在飞（[Mutex] 串行化，并发调用者直接命中冷却跳过）；
 * - 账号切换（uid 变化，含原地 `switchUid`）时清零旧账号的失败退避与结果，
 *   新账号从最小间隔重新开始，不继承旧账号的长冷却；
 * - 24h 例行续期：[isPeriodicRenewalDue] 判断是否到「上次成功续期满
 *   [periodicIntervalMs]」的周期，[maybeRenewIfDue] 到点才走 [maybeRenew]，
 *   不改 [maybeRenew] 的即时/退避/单飞语义；
 * - 任何失败/异常只写归因结果，绝不清空会话。
 */
class SessionRenewalCoordinator(
    private val renewal: SessionRenewal,
    private val hasAlc: () -> Boolean,
    private val uidProvider: () -> String? = { null },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val minRetryIntervalMs: Long = DEFAULT_MIN_RETRY_INTERVAL_MS,
    private val maxBackoffIntervalMs: Long = DEFAULT_MAX_BACKOFF_MS,
    private val periodicIntervalMs: Long = DEFAULT_PERIODIC_INTERVAL_MS,
) {
    private val mutex = Mutex()

    @Volatile
    private var hasAttempted: Boolean = false

    @Volatile
    private var lastAttemptAtMs: Long = 0L

    @Volatile
    private var lastAttemptUid: String? = null

    @Volatile
    private var consecutiveFailures: Int = 0

    @Volatile
    private var lastResult: SessionRenewalResult? = null

    /**
     * 最近一次成功续期的时间（0 表示本次进程尚无成功记录）。
     * 只用于 24h 例行续期判定，不参与失败退避。
     */
    @Volatile
    var lastRenewedAtMs: Long = 0L
        private set

    /** 当前这次尝试结束后需要等待的冷却时长（成功归零为最小间隔，失败逐次翻倍）。 */
    internal fun cooldownForFailures(failures: Int): Long {
        val base = minRetryIntervalMs.coerceAtLeast(0L)
        val cap = maxBackoffIntervalMs.coerceAtLeast(base)
        var cooldown = base.coerceAtMost(cap)
        var doublings = (failures - 1).coerceAtLeast(0)
        while (doublings > 0 && cooldown < cap) {
            cooldown = if (cooldown > cap / 2) cap else cooldown * 2
            doublings--
        }
        return cooldown
    }

    fun shouldAttempt(now: Long = nowMs()): Boolean {
        if (!hasAlc()) return false
        if (hasAttempted) {
            // 切号后的新账号立即允许尝试；旧账号的失败退避在 maybeRenew 里清零。
            if (lastAttemptUid != uidProvider()) return true
            return now - lastAttemptAtMs >= cooldownForFailures(consecutiveFailures)
        }
        return true
    }

    /**
     * 24h 例行续期到点判定：本地必须有 ALC；尚无成功记录、或距上次成功
     * 已满 [periodicIntervalMs] 时视为到点。切号（uid 变化）视为到点，
     * 新账号不继承旧账号的 24h 周期。
     */
    fun isPeriodicRenewalDue(now: Long = nowMs()): Boolean {
        if (!hasAlc()) return false
        if (hasAttempted && lastAttemptUid != uidProvider()) return true
        val last = lastRenewedAtMs
        return last <= 0L || now - last >= periodicIntervalMs
    }

    /** 仅在 24h 周期到点时做例行续期；其余时间直接返回未尝试，不发请求。 */
    suspend fun maybeRenewIfDue(): SessionRenewalResult {
        if (!isPeriodicRenewalDue()) return SessionRenewalResult(attempted = false, renewed = false)
        return maybeRenew()
    }

    /** 单飞 + 退避的续期入口；调用方无需判断当前是否该发请求。 */
    suspend fun maybeRenew(): SessionRenewalResult {
        if (!hasAlc()) {
            return SessionRenewalResult(attempted = false, renewed = false)
        }
        return mutex.withLock {
            if (!hasAlc()) {
                return@withLock SessionRenewalResult(attempted = false, renewed = false)
            }
            resetBackoffIfUidChanged()
            val now = nowMs()
            if (!shouldAttempt(now)) {
                val remaining = (lastAttemptAtMs + cooldownForFailures(consecutiveFailures) - now)
                    .coerceAtLeast(0L)
                return@withLock SessionRenewalResult(
                    attempted = false,
                    renewed = false,
                    failureKind = lastResult?.failureKind,
                    cooldownRemainingMs = remaining,
                )
            }
            val uidAtAttempt = uidProvider()
            val heartbeat = try {
                renewal.renew()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HeartbeatResult(
                    success = false,
                    failureKind = OnlineFailureKind.fromThrowable(e),
                )
            }
            // Record the attempt even when the renewal threw: repeated failures
            // must back off instead of hammering the endpoint on every navigation.
            hasAttempted = true
            lastAttemptAtMs = nowMs()
            lastAttemptUid = uidAtAttempt
            if (heartbeat.success) {
                consecutiveFailures = 0
                lastRenewedAtMs = nowMs()
            } else {
                consecutiveFailures++
            }
            SessionRenewalResult(
                attempted = true,
                renewed = heartbeat.success,
                failureKind = heartbeat.failureKind,
                cooldownRemainingMs = cooldownForFailures(consecutiveFailures),
                heartbeat = heartbeat,
            ).also { lastResult = it }
        }
    }

    /** 退出登录/重新登录后重置退避与单飞状态。 */
    fun reset() {
        hasAttempted = false
        lastAttemptAtMs = 0L
        lastAttemptUid = null
        consecutiveFailures = 0
        lastResult = null
        lastRenewedAtMs = 0L
    }

    /**
     * 原地切号（[dev.rippo.app.data.local.SecureCookieStore.switchUid]）不会经过
     * `RippoContainer.saveLoginSession`，所以必须在每次尝试前识别 uid 变化并清零
     * 旧账号的连续失败/冷却/结果；否则新账号首次失败后会继承旧账号的长退避。
     * 仅在 [maybeRenew] 的 [mutex] 锁内调用。
     */
    private fun resetBackoffIfUidChanged() {
        if (!hasAttempted) return
        if (lastAttemptUid == uidProvider()) return
        hasAttempted = false
        lastAttemptAtMs = 0L
        lastAttemptUid = null
        consecutiveFailures = 0
        lastResult = null
        lastRenewedAtMs = 0L
    }

    companion object {
        const val DEFAULT_MIN_RETRY_INTERVAL_MS: Long = 10 * 60 * 1000L
        const val DEFAULT_MAX_BACKOFF_MS: Long = 6 * 60 * 60 * 1000L
        const val DEFAULT_PERIODIC_INTERVAL_MS: Long = 24 * 60 * 60 * 1000L
    }
}
