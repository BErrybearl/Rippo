package dev.rippo.app.ui.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.ui.detail.DetailTab

/**
 * W6E：单个详情路由项的 UI 会话状态（不含 ViewModel）。ViewModel 由路由级
 * RouteViewModelStoreOwner + viewModel() 持有，pop 该路由项时 store.clear() 触发 onCleared。
 * 离开详情进图片查看器时路由项仍在栈内，回来后复用同一 ViewModel / 滚动位置 / 页签 / 评论加载态。
 */
internal class PostDetailRouteState {
    val selectedTab = mutableStateOf(DetailTab.COMMENTS)
    val commentsLoadFailure = mutableStateOf<OnlineFailureKind?>(null)
    val commentsReloadToken = mutableIntStateOf(0)
    val refreshing = mutableStateOf(false)

    /** 已完成的评论加载 token；回来时同 token 不重复请求/不切到错误态。 */
    var loadedToken: Int = -1
    val singleListState = LazyListState()
    val tabListStates: Map<DetailTab, LazyListState> =
        DetailTab.entries.associateWith { LazyListState() }
}

/** 退出博文返回用户主页 / 关注列表 / 超话时复用同一滚动状态；ViewModel 由路由 owner 持有。 */
internal class UserProfileRouteState(
    val listState: LazyListState = LazyListState(),
)

internal class FollowListRouteState(
    val listState: LazyListState = LazyListState(),
)

internal class SuperTopicRouteState(
    val listState: LazyListState = LazyListState(),
)
