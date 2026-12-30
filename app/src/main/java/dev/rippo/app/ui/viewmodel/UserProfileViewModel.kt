package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val USER_PROFILE_UNAVAILABLE_MESSAGE = "用户主页服务暂不可用，请稍后重试"
const val USER_PROFILE_MISSING_TARGET_MESSAGE = "缺少用户信息，无法加载主页"
const val USER_PROFILE_NOT_FOUND_MESSAGE = "未找到该用户，请检查昵称后重试"
const val USER_PROFILE_LOAD_ERROR_MESSAGE = "加载用户主页失败，请稍后重试"
const val USER_PROFILE_POSTS_ERROR_MESSAGE = "微博列表加载失败，请重试"

/** 用户主页不可变状态：资料、微博列表与各阶段错误态分开，列表失败时仍保留资料。 */
data class UserProfileUiState(
    val profile: WeiboUserProfile? = null,
    val posts: List<RippoPost> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isPostsLoading: Boolean = false,
    val isUpdatingFollow: Boolean = false,
    val errorMessage: String? = null,
    val postsErrorMessage: String? = null,
    val actionMessage: String? = null,
    val actionMessageId: Long = 0L,
)

/** 用户主页数据入口：与 [WeiboActionApi] 的公开读方法一一对应，便于离线测试。 */
interface UserProfileDataSource {
    suspend fun fetchUserProfile(uid: String): WeiboUserProfile

    suspend fun fetchUserPosts(uid: String, sinceId: String? = null): List<RippoPost>

    suspend fun searchUsers(query: String): List<RippoUser>

    suspend fun resolveUserUidByScreenName(screenName: String): String?

    /** 关注或取消关注目标用户；默认返回 false，便于既有测试替身保持兼容。 */
    suspend fun setFollowUser(uid: String, follow: Boolean): Boolean = false
}

/** 生产适配器：仅转发到 [WeiboActionApi]，不在页面层拼 URL 或解析微博 JSON。 */
class WeiboUserProfileDataSource(
    private val actionApi: WeiboActionApi,
) : UserProfileDataSource {
    override suspend fun fetchUserProfile(uid: String): WeiboUserProfile =
        actionApi.fetchUserProfile(uid)

    override suspend fun fetchUserPosts(uid: String, sinceId: String?): List<RippoPost> =
        actionApi.fetchUserPosts(uid = uid, sinceId = sinceId)

    override suspend fun searchUsers(query: String): List<RippoUser> =
        actionApi.searchUsers(query)

    override suspend fun resolveUserUidByScreenName(screenName: String): String? =
        actionApi.resolveUserUidByScreenName(screenName)

    override suspend fun setFollowUser(uid: String, follow: Boolean): Boolean =
        actionApi.setFollowUser(uid = uid, follow = follow)
}

/**
 * 用户主页状态管理。
 *
 * - [uid] 非空优先直接加载；否则用 [screenName] 经
 *   [UserProfileDataSource.resolveUserUidByScreenName] 精确解析。
 * - 解析器返回 null 时再用 [UserProfileDataSource.searchUsers] 做一次大小写不敏感的
 *   完全同名兜底；仍找不到才展示「未找到该用户」错误态，绝不猜测模糊用户。
 * - 资料失败展示整页错误；资料成功但微博失败时保留资料并允许单独重试微博列表。
 */
class UserProfileViewModel(
    private val dataSource: UserProfileDataSource?,
    private val uid: String? = null,
    private val screenName: String? = null,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(UserProfileUiState())
    val uiState: StateFlow<UserProfileUiState> = _uiState.asStateFlow()

    private var resolvedUid: String = ""

    init {
        refresh()
    }

    /** 重新解析目标用户并刷新资料与微博列表；已有内容时保留到新结果返回。 */
    fun refresh() {
        val current = _uiState.value
        if (current.isLoading || current.isRefreshing || current.isPostsLoading) return

        val source = dataSource
        if (source == null) {
            resolvedUid = ""
            _uiState.update {
                it.copy(
                    profile = null,
                    posts = emptyList(),
                    isLoading = false,
                    isRefreshing = false,
                    postsErrorMessage = null,
                    errorMessage = USER_PROFILE_UNAVAILABLE_MESSAGE,
                )
            }
            return
        }

        val hasProfile = current.profile != null
        _uiState.update {
            it.copy(
                isLoading = !hasProfile,
                isRefreshing = hasProfile,
                errorMessage = null,
                postsErrorMessage = null,
            )
        }

        scope.launch {
            try {
                when (val target = resolveTarget(source)) {
                    is ResolvedTarget.Found -> {
                        resolvedUid = target.uid
                        val profile = source.fetchUserProfile(target.uid)
                        _uiState.update {
                            it.copy(
                                profile = profile,
                                errorMessage = null,
                                posts = emptyList(),
                                postsErrorMessage = null,
                            )
                        }
                        loadPosts(source, target.uid)
                    }

                    is ResolvedTarget.Failure -> {
                        resolvedUid = ""
                        _uiState.update {
                            it.copy(
                                profile = null,
                                posts = emptyList(),
                                errorMessage = target.message,
                                postsErrorMessage = null,
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                resolvedUid = ""
                _uiState.update {
                    it.copy(
                        profile = null,
                        posts = emptyList(),
                        errorMessage = userProfileLoadErrorMessage(error),
                        postsErrorMessage = null,
                    )
                }
            } finally {
                _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    /** 仅重试当前已解析用户的微博列表，不重复请求资料与解析。 */
    fun retryPosts() {
        val current = _uiState.value
        val source = dataSource ?: return
        val targetUid = resolvedUid
        if (current.profile == null || targetUid.isBlank()) return
        if (current.isLoading || current.isRefreshing || current.isPostsLoading) return

        _uiState.update { it.copy(isPostsLoading = true, postsErrorMessage = null) }
        scope.launch {
            try {
                loadPosts(source, targetUid)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(posts = emptyList(), postsErrorMessage = USER_PROFILE_POSTS_ERROR_MESSAGE)
                }
            } finally {
                _uiState.update { it.copy(isPostsLoading = false) }
            }
        }
    }

    /**
     * 乐观更新当前主页用户的关注状态；失败或返回 false 时自动回滚并提示原因。
     */
    fun setFollow(follow: Boolean) {
        val current = _uiState.value
        val previousProfile = current.profile ?: return
        val source = dataSource ?: return
        val targetUid = resolvedUid.ifBlank { previousProfile.user.id }.trim()
        if (targetUid.isEmpty() || current.isUpdatingFollow) return

        val delta = if (previousProfile.following == follow) 0 else if (follow) 1 else -1
        val optimisticProfile = previousProfile.copy(
            following = follow,
            followersCount = (previousProfile.followersCount + delta).coerceAtLeast(0),
        )
        _uiState.update {
            it.copy(
                profile = optimisticProfile,
                isUpdatingFollow = true,
            )
        }

        scope.launch {
            val failureMessage = try {
                val ok = source.setFollowUser(targetUid, follow)
                if (ok) null else if (follow) "关注失败，请稍后重试" else "取消关注失败，请稍后重试"
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                when (OnlineFailureKind.fromThrowable(error)) {
                    OnlineFailureKind.NEED_LOGIN -> "登录状态已失效，请重新登录后重试"
                    OnlineFailureKind.OFFLINE -> "网络连接不可用，请检查网络后重试"
                    else -> if (follow) "关注失败，请稍后重试" else "取消关注失败，请稍后重试"
                }
            }

            _uiState.update { state ->
                state.copy(
                    profile = if (failureMessage == null) state.profile else previousProfile,
                    isUpdatingFollow = false,
                    actionMessage = failureMessage ?: if (follow) "已关注" else "已取消关注",
                    actionMessageId = state.actionMessageId + 1L,
                )
            }
        }
    }

    /** 消费一次性操作提示文案。 */
    fun clearActionMessage() {
        _uiState.update { it.copy(actionMessage = null) }
    }

    private suspend fun resolveTarget(source: UserProfileDataSource): ResolvedTarget {
        val directUid = uid?.trim().orEmpty()
        if (directUid.isNotEmpty()) return ResolvedTarget.Found(directUid)

        val normalizedName = screenName?.trim().orEmpty().trimStart('@').trim()
        if (normalizedName.isEmpty()) {
            return ResolvedTarget.Failure(USER_PROFILE_MISSING_TARGET_MESSAGE)
        }

        val resolved = source.resolveUserUidByScreenName(normalizedName)?.trim().orEmpty()
        if (resolved.isNotEmpty()) return ResolvedTarget.Found(resolved)

        val fallbackUid = source.searchUsers(normalizedName)
            .firstOrNull { candidate ->
                candidate.id.isNotBlank() &&
                    candidate.screenName.trim().trimStart('@').trim()
                        .equals(normalizedName, ignoreCase = true)
            }
            ?.id
            ?.trim()
            .orEmpty()
        return if (fallbackUid.isNotEmpty()) {
            ResolvedTarget.Found(fallbackUid)
        } else {
            ResolvedTarget.Failure(USER_PROFILE_NOT_FOUND_MESSAGE)
        }
    }

    private suspend fun loadPosts(source: UserProfileDataSource, targetUid: String) {
        try {
            val posts = source.fetchUserPosts(uid = targetUid, sinceId = null)
            _uiState.update { it.copy(posts = posts, postsErrorMessage = null) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            _uiState.update {
                it.copy(posts = emptyList(), postsErrorMessage = USER_PROFILE_POSTS_ERROR_MESSAGE)
            }
        }
    }

    private sealed interface ResolvedTarget {
        data class Found(val uid: String) : ResolvedTarget
        data class Failure(val message: String) : ResolvedTarget
    }
}

/** 在线失败只映射为固定本地文案，绝不把服务端 body / 异常原文带上页面。 */
internal fun userProfileLoadErrorMessage(error: Throwable): String =
    when (OnlineFailureKind.fromThrowable(error)) {
        OnlineFailureKind.NEED_LOGIN -> "登录状态已失效，请重新登录后重试"
        OnlineFailureKind.OFFLINE -> "网络连接不可用，请检查网络后重试"
        else -> USER_PROFILE_LOAD_ERROR_MESSAGE
    }
