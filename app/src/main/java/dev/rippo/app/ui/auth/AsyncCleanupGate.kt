package dev.rippo.app.ui.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 异步清理门禁（纯 Kotlin 时序逻辑，可脱离 Android 单测）：
 * 先等待 Cookie 全量删除回调完成，回调完成后才执行其余 Web 存储清理。
 *
 * 回调的布尔值不作为成败判据：Android `CookieManager.removeAllCookies` 在
 * 无 Cookie 可删时会正常回调 `false`，那同样代表「已清理干净」。
 * 失败判据只有两种：等待回调超时，或触发/清理过程中抛异常。
 * 任一失败都返回 false，调用方必须保留可重试状态，不得发布成功状态。
 *
 * @param removeAllCookies 触发异步删除全部 Cookie，删除流程结束后回调（布尔值不作判据）。
 * @param clearWebStorageData 同步清理 WebStorage / 表单数据等其余登录痕迹。
 * @param timeoutMs 等待删除回调的最长时间，超时视为失败。
 */
class AsyncCleanupGate(
    private val removeAllCookies: (onComplete: (Boolean) -> Unit) -> Unit,
    private val clearWebStorageData: () -> Unit,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {

    suspend fun run(): Boolean {
        val callbackCompleted = try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    removeAllCookies { _ ->
                        // 回调布尔值不作判据：true 仅表示「删除流程已回调完成」；
                        // false 多为「当时无 Cookie 可删」，同样视为清理完成。
                        if (cont.isActive) cont.resume(true)
                    }
                }
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (!callbackCompleted) return false

        return try {
            clearWebStorageData()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 5_000L
    }
}
