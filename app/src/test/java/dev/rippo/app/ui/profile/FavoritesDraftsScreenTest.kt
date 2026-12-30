package dev.rippo.app.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.DraftsUiState
import dev.rippo.app.ui.viewmodel.FavoritesUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** C2-F 收藏/草稿箱界面与 Route 入口测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FavoritesDraftsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun post(id: String, text: String = "收藏正文$id") = RippoPost(
        id = id,
        author = RippoUser(id = "u-$id", screenName = "作者$id"),
        text = text,
        rawHtml = text,
        createdAt = "5分钟前",
    )

    private fun draft(
        id: Long,
        mode: DraftMode = DraftMode.POST,
        text: String = "草稿正文$id",
        updatedAtMillis: Long = 1_700_000_000_000L + id,
    ) = RippoDraft(
        id = id,
        accountUid = "u1",
        mode = mode,
        text = text,
        updatedAtMillis = updatedAtMillis,
    )

    @Test
    fun favoritesScreen_showsLoadingEmptyErrorAndRetries() {
        var state by mutableStateOf(FavoritesUiState(isLoading = true, hasLoaded = false))
        var retries = 0
        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = state,
                    callbacks = FavoritesCallbacks(onRefresh = { retries++ }),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_pull_to_refresh").assertIsDisplayed()

        composeRule.runOnIdle {
            state = FavoritesUiState(isLoading = false, hasLoaded = true)
        }
        composeRule.onNodeWithTag("favorites_empty").assertIsDisplayed()

        composeRule.runOnIdle {
            state = FavoritesUiState(
                isLoading = false,
                hasLoaded = true,
                errorMessage = "收藏加载失败，请稍后重试。",
            )
        }
        composeRule.onNodeWithTag("favorites_error").assertIsDisplayed()
        composeRule.onNodeWithText("收藏加载失败，请稍后重试。").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun favoritesScreen_opensPostAndRemovesFavorite() {
        val p1 = post("p1")
        val p2 = post("p2")
        val opened = mutableListOf<String>()
        val removed = mutableListOf<String>()
        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = FavoritesUiState(
                        posts = listOf(p1, p2),
                        hasLoaded = true,
                    ),
                    callbacks = FavoritesCallbacks(
                        onOpenPost = { opened += it.id },
                        onRemoveFavorite = { removed += it.id },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_list").assertIsDisplayed()
        composeRule.onNodeWithTag("favorite_text_p1", useUnmergedTree = true)
            .assertTextEquals("收藏正文p1")
        composeRule.onNodeWithTag("favorite_item_p1").performClick()
        assertEquals(listOf("p1"), opened)

        composeRule.onNodeWithTag("favorite_remove_p2").performClick()
        assertEquals(listOf("p2"), removed)
        assertEquals(listOf("p1"), opened)
    }

    @Test
    fun favoritesScreen_showsActionErrorAndDismisses() {
        var dismisses = 0
        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = FavoritesUiState(
                        posts = listOf(post("p1")),
                        hasLoaded = true,
                        actionError = "取消收藏失败，请稍后重试。",
                    ),
                    callbacks = FavoritesCallbacks(
                        onDismissActionError = { dismisses++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_action_error").assertIsDisplayed()
        composeRule.onNodeWithText("取消收藏失败，请稍后重试。").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_action_error_action").performClick()
        assertEquals(1, dismisses)
    }

    @Test
    fun draftsScreen_showsLoadingEmptyErrorAndRetries() {
        var state by mutableStateOf(DraftsUiState(isLoading = true))
        var retries = 0
        composeRule.setContent {
            RippoTheme {
                DraftsScreen(
                    state = state,
                    callbacks = DraftsCallbacks(onRetry = { retries++ }),
                )
            }
        }

        composeRule.onNodeWithTag("drafts_loading").assertIsDisplayed()

        composeRule.runOnIdle {
            state = DraftsUiState(isLoading = false, drafts = emptyList())
        }
        composeRule.onNodeWithTag("drafts_empty").assertIsDisplayed()

        composeRule.runOnIdle {
            state = DraftsUiState(
                isLoading = false,
                drafts = emptyList(),
                errorMessage = "草稿加载失败，请稍后重试。",
            )
        }
        composeRule.onNodeWithTag("drafts_error").assertIsDisplayed()
        composeRule.onNodeWithText("草稿加载失败，请稍后重试。").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun draftsScreen_continuesDeletesAndClearsWithCallbacks() {
        val d1 = draft(1, DraftMode.POST, "第一条草稿正文")
        val d2 = draft(2, DraftMode.REPOST, "第二条草稿正文")
        val d3 = draft(3, DraftMode.COMMENT, "")
        val continued = mutableListOf<Long>()
        val deleted = mutableListOf<Long>()
        var cleared = 0
        var backs = 0
        composeRule.setContent {
            RippoTheme {
                DraftsScreen(
                    state = DraftsUiState(
                        isLoading = false,
                        drafts = listOf(d1, d2, d3),
                    ),
                    callbacks = DraftsCallbacks(
                        onBack = { backs++ },
                        onContinueDraft = { continued += it.id },
                        onDeleteDraft = { deleted += it },
                        onClearDrafts = { cleared++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithText("草稿箱（3）").assertIsDisplayed()
        composeRule.onNodeWithTag("draft_mode_1", useUnmergedTree = true)
            .assertTextEquals("发博")
        composeRule.onNodeWithTag("draft_mode_2", useUnmergedTree = true)
            .assertTextEquals("转发")
        composeRule.onNodeWithTag("draft_mode_3", useUnmergedTree = true)
            .assertTextEquals("评论")
        composeRule.onNodeWithTag("draft_text_1", useUnmergedTree = true)
            .assertTextEquals("第一条草稿正文")
        composeRule.onNodeWithTag("draft_text_3", useUnmergedTree = true)
            .assertTextEquals("（无正文）")
        composeRule.onNodeWithTag("draft_time_1", useUnmergedTree = true)
            .assertTextEquals(formatDraftUpdatedAt(d1.updatedAtMillis))

        composeRule.onNodeWithTag("draft_item_1").performClick()
        assertEquals(listOf(1L), continued)

        composeRule.onNodeWithTag("draft_delete_3").performClick()
        assertEquals(listOf(3L), deleted)
        assertEquals(listOf(1L), continued)

        composeRule.onNodeWithTag("drafts_clear_all").performClick()
        assertEquals(1, cleared)
        composeRule.onNodeWithTag("drafts_back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun draftsScreen_showsActionErrorAndDismisses() {
        var dismisses = 0
        composeRule.setContent {
            RippoTheme {
                DraftsScreen(
                    state = DraftsUiState(
                        isLoading = false,
                        drafts = listOf(draft(1)),
                        actionError = "清空草稿失败，请稍后重试。",
                    ),
                    callbacks = DraftsCallbacks(
                        onDismissActionError = { dismisses++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("drafts_action_error").assertIsDisplayed()
        composeRule.onNodeWithText("清空草稿失败，请稍后重试。").assertIsDisplayed()
        composeRule.onNodeWithTag("drafts_action_error_action").performClick()
        assertEquals(1, dismisses)
    }

    @Test
    fun favoritesRoute_withoutApi_showsErrorAndBackWorks() {
        var backs = 0
        composeRule.setContent {
            RippoTheme {
                FavoritesRoute(
                    actionApi = null,
                    onBack = { backs++ },
                    onOpenPost = {},
                )
            }
        }

        composeRule.onNodeWithTag("favorites_error").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun draftsRoute_withoutStore_showsErrorAndBackWorks() {
        var backs = 0
        composeRule.setContent {
            RippoTheme {
                DraftsRoute(
                    accountUid = "u1",
                    draftStore = null,
                    onBack = { backs++ },
                    onContinueDraft = {},
                )
            }
        }

        composeRule.onNodeWithTag("drafts_error").assertIsDisplayed()
        composeRule.onNodeWithTag("drafts_back").performClick()
        assertEquals(1, backs)
    }
}
