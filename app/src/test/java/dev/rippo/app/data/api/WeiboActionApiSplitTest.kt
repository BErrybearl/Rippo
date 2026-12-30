package dev.rippo.app.data.api

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * R3-6：`WeiboActionApi` 按业务域拆分后的门面/域 API 等价性测试。
 *
 * 所有 id、正文与响应均为合成夹具；通过 MockWebServer 对比门面委托与域 API 直调的
 * 请求（方法/URL/头/体）与解析结果，并验证失败归类、XSRF fail-closed 与共享 executor 行为一致。
 */
class WeiboActionApiSplitTest {

    private lateinit var server: MockWebServer
    private val mobileSt = "synthetic-mobile-st"
    private val webXsrf = "synthetic-web-xsrf"

    private val baseUrl: String
        get() = server.url("").toString().trimEnd('/')

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newExecutor(base: String = baseUrl, withXsrf: Boolean = true): WeiboHttpExecutor =
        WeiboHttpExecutor(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            webBaseUrl = base,
            xsrfProvider = if (withXsrf) {
                { mobileSt }
            } else {
                null
            },
            webXsrfProvider = if (withXsrf) {
                { webXsrf }
            } else {
                null
            }
        )

    private fun newFacade(base: String = baseUrl, withXsrf: Boolean = true): WeiboActionApi =
        WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = base,
            webBaseUrl = base,
            xsrfProvider = if (withXsrf) {
                { mobileSt }
            } else {
                null
            },
            webXsrfProvider = if (withXsrf) {
                { webXsrf }
            } else {
                null
            },
            apiBaseUrl = base
        )

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private fun assertSameRequest(expected: RecordedRequest, actual: RecordedRequest) {
        assertEquals(expected.method, actual.method)
        assertEquals(expected.requestUrl, actual.requestUrl)
        assertEquals(expected.getHeader("Referer"), actual.getHeader("Referer"))
        assertEquals(expected.getHeader("Origin"), actual.getHeader("Origin"))
        assertEquals(expected.getHeader("Accept"), actual.getHeader("Accept"))
        assertEquals(expected.body.readUtf8(), actual.body.readUtf8())
    }

    private suspend fun expectApiFailure(block: suspend () -> Unit): WeiboApiException {
        try {
            block()
        } catch (error: WeiboApiException) {
            return error
        }
        throw AssertionError("expected WeiboApiException")
    }

    // ---- 门面委托 vs 域 API 直调：请求与结果等价 ----

    @Test
    fun facadeAndStatusApiIssueIdenticalLongTextRequest() = runTest {
        val body = """{"ok":1,"data":{"longTextContent":"<p>合成正文</p><br/>第二段"}}"""
        server.enqueue(jsonResponse(body))
        server.enqueue(jsonResponse(body))

        val viaFacade = newFacade().fetchLongText("m-1")
        val viaDomain = WeiboStatusApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        ).fetchLongText("m-1")

        assertEquals("合成正文\n第二段", viaFacade)
        assertEquals(viaFacade, viaDomain)
        assertSameRequest(server.takeRequest(), server.takeRequest())
    }

    @Test
    fun facadeAndSocialApiSendIdenticalLikeRequest() = runTest {
        server.enqueue(jsonResponse("""{"ok":1}"""))
        server.enqueue(jsonResponse("""{"ok":1}"""))

        newFacade().setLike(postId = "m-5001", like = true)
        WeiboSocialApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        ).setLike(postId = "m-5001", like = true)

        val facadeRequest = server.takeRequest()
        val domainRequest = server.takeRequest()
        assertEquals("/api/attitudes/create", facadeRequest.requestUrl?.encodedPath)
        assertSameRequest(facadeRequest, domainRequest)
    }

    @Test
    fun facadeAndUserApiIssueIdenticalSearchRequest() = runTest {
        val body = """
            {
              "ok": 1,
              "data": {
                "cards": [
                  {
                    "card_type": "10",
                    "user": {"id": 201, "idstr": "uid-201", "screen_name": "合成用户甲"}
                  }
                ]
              }
            }
        """.trimIndent()
        server.enqueue(jsonResponse(body))
        server.enqueue(jsonResponse(body))

        val viaFacade = newFacade().searchUsers("  @合成用户甲  ")
        val viaDomain = WeiboUserApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        ).searchUsers("  @合成用户甲  ")

        assertEquals(listOf("uid-201"), viaFacade.map { it.id })
        assertEquals(viaFacade.map { it.id }, viaDomain.map { it.id })
        assertSameRequest(server.takeRequest(), server.takeRequest())
    }

    @Test
    fun facadeAndVisitorApiReturnIdenticalVipGateResultAndRequests() = runTest {
        repeat(4) { server.enqueue(jsonResponse("""{"ok":1,"need_vip":true}""")) }

        val viaFacade = newFacade().fetchProfileVisitors("uid-1")
        val viaDomain = WeiboVisitorApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        ).fetchProfileVisitors("uid-1")

        assertTrue(viaFacade.requiresVip)
        assertEquals(WeiboActionApi.VISITOR_VIP_NOTICE, viaFacade.notice)
        assertEquals(viaFacade, viaDomain)
        val facadeDesktop = server.takeRequest()
        val facadeMobile = server.takeRequest()
        val domainDesktop = server.takeRequest()
        val domainMobile = server.takeRequest()
        assertEquals("/ajax/profile/visitors", facadeDesktop.requestUrl?.encodedPath)
        assertEquals("/api/container/getIndex", facadeMobile.requestUrl?.encodedPath)
        assertSameRequest(facadeDesktop, domainDesktop)
        assertSameRequest(facadeMobile, domainMobile)
    }

    @Test
    fun facadeAndMessageApiIssueIdenticalGroupChatRequest() = runTest {
        val body = """{"result":true,"messages":[]}"""
        server.enqueue(jsonResponse(body))
        server.enqueue(jsonResponse(body))

        val viaFacade = newFacade().fetchGroupChatMessages(gid = "1234567890123", myUid = "me")
        val viaDomain = WeiboMessageApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            apiBaseUrl = baseUrl
        ).fetchGroupChatMessages(gid = "1234567890123", myUid = "me")

        assertTrue(viaFacade.isEmpty())
        assertEquals(viaFacade, viaDomain)
        val facadeRequest = server.takeRequest()
        val domainRequest = server.takeRequest()
        assertEquals(
            "/webim/groupchat/query_messages.json",
            facadeRequest.requestUrl?.encodedPath
        )
        assertSameRequest(facadeRequest, domainRequest)
    }

    @Test
    fun facadeAndDiscoverApiIssueIdenticalHotSearchRequest() = runTest {
        val body = """
            {
              "ok": 1,
              "data": {
                "realtime": [
                  {"word": "合成热搜", "num": "12345", "realpos": 1},
                  {"word": "合成推广", "num": "9", "realpos": 2, "is_ad": true}
                ]
              }
            }
        """.trimIndent()
        server.enqueue(jsonResponse(body))
        server.enqueue(jsonResponse(body))

        val viaFacade = newFacade().fetchHotSearch()
        val viaDomain = WeiboDiscoverApi(
            http = newExecutor(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        ).fetchHotSearch()

        assertEquals(2, viaFacade.size)
        assertEquals("合成热搜", viaFacade[0].title)
        assertTrue(viaFacade[1].isPromoted)
        assertEquals(viaFacade, viaDomain)
        assertSameRequest(server.takeRequest(), server.takeRequest())
    }

    // ---- 失败归类与 fail-closed 等价 ----

    @Test
    fun failureClassificationMatchesBetweenFacadeAndDiscoverApi() = runTest {
        server.enqueue(jsonResponse("""{"ok":0}"""))
        server.enqueue(jsonResponse("""{"ok":0}"""))

        val facadeError = expectApiFailure { newFacade().fetchHotSearch() }
        val domainError = expectApiFailure {
            WeiboDiscoverApi(
                http = newExecutor(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl
            ).fetchHotSearch()
        }

        assertEquals(facadeError.failureKind, domainError.failureKind)
        assertEquals(facadeError.message, domainError.message)
        assertEquals(facadeError.httpStatus, domainError.httpStatus)
        assertEquals(facadeError.weiboOk, domainError.weiboOk)
        server.takeRequest()
        server.takeRequest()
    }

    @Test
    fun httpFailureClassificationMatchesBetweenFacadeAndSocialApi() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(500).setBody("<html>boom</html>")
        )
        server.enqueue(
            MockResponse().setResponseCode(500).setBody("<html>boom</html>")
        )

        val facadeError = expectApiFailure { newFacade().setLike("m-1", true) }
        val domainError = expectApiFailure {
            WeiboSocialApi(
                http = newExecutor(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl
            ).setLike("m-1", true)
        }

        assertEquals(facadeError.failureKind, domainError.failureKind)
        assertEquals(facadeError.message, domainError.message)
        assertEquals(500, facadeError.httpStatus)
        server.takeRequest()
        server.takeRequest()
    }

    @Test
    fun missingMobileXsrfFailsClosedBeforeNetworkInFacadeAndDomainApi() = runTest {
        val facadeError = expectApiFailure {
            newFacade(withXsrf = false).postStatus(text = "合成正文")
        }
        val domainError = expectApiFailure {
            WeiboStatusApi(
                http = newExecutor(withXsrf = false),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl
            ).postStatus(text = "合成正文")
        }

        assertEquals(OnlineFailureKind.NEED_LOGIN, facadeError.failureKind)
        assertEquals(facadeError.failureKind, domainError.failureKind)
        assertEquals(facadeError.message, domainError.message)
        assertEquals(0, server.requestCount)
    }

    // ---- 共享 executor：解析/根校验/XSRF ----

    @Test
    fun executorParsesCreatedIdsAndClassifiesResponseRoots() {
        val executor = newExecutor()

        assertEquals(
            "m-42",
            executor.parseCreatedId("""{"ok":1,"data":{"idstr":"m-42"}}""")
        )
        assertEquals(
            "pic-9",
            executor.parseUploadedPicId("""{"ok":1,"data":"pic-9"}""")
        )

        val okZero = try {
            executor.parseRoot("""{"ok":0}""")
            throw AssertionError("expected WeiboApiException")
        } catch (error: WeiboApiException) {
            error
        }
        assertEquals(
            OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, 0),
            okZero.failureKind
        )

        val webimLogin = try {
            executor.parseWebImRoot("""{"error_code":21301}""")
            throw AssertionError("expected WeiboApiException")
        } catch (error: WeiboApiException) {
            error
        }
        assertEquals(OnlineFailureKind.NEED_LOGIN, webimLogin.failureKind)

        val parseError = try {
            executor.parseJsonObject("not-json")
            throw AssertionError("expected WeiboApiException")
        } catch (error: WeiboApiException) {
            error
        }
        assertEquals(OnlineFailureKind.PARSE_ERROR, parseError.failureKind)

        val webimOk = executor.parseWebImRoot("""{"result":true,"messages":[]}""")
        assertNotNull(webimOk["messages"])
    }

    @Test
    fun executorXsrfHelperMatchesFacadeFailClosedSemantics() = runTest {
        assertEquals(mobileSt, newExecutor().requireMobileXsrfToken())
        val error = expectApiFailure {
            newExecutor(withXsrf = false).requireMobileXsrfToken()
        }
        assertEquals(OnlineFailureKind.NEED_LOGIN, error.failureKind)
        assertEquals(0, server.requestCount)
    }

    // ---- 构造兼容与公开常量 ----

    @Test
    fun facadeConstructorDefaultsAndCompanionConstantsRemainCompatible() {
        val api = WeiboActionApi(httpClient = OkHttpClient())
        assertNotNull(api)

        assertEquals("https://weibo.com", WeiboActionApi.WEB_ORIGIN)
        assertEquals("https://m.weibo.cn", WeiboActionApi.MOBILE_ORIGIN)
        assertEquals("https://api.weibo.com", WeiboActionApi.DEFAULT_WEBIM_BASE_URL)
        assertEquals("230259", WeiboActionApi.FAVORITES_CONTAINER_ID)
        assertEquals("231051_-_visitors", WeiboActionApi.VISITORS_CONTAINER_ID)
        assertEquals("100803_-_followsuper", WeiboActionApi.FOLLOW_SUPER_CONTAINER_ID)
        assertEquals("m.weibo.cn", WeiboActionApi.MOBILE_XSRF_HOST)
        assertEquals("weibo.com", WeiboActionApi.WEB_XSRF_HOST)
        assertEquals("209678993", WeiboActionApi.WEBIM_SOURCE)
    }

    @Test
    fun facadeDefaultFavoritesPageCountStillApplies() = runTest {
        server.enqueue(
            jsonResponse("""{"ok":1,"data":{"favorites":[],"total_number":0}}""")
        )

        val page = newFacade().fetchFavoritesPage(page = 2)

        assertEquals(2, page.page)
        assertEquals(0, page.totalCount)
        val request = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", request.requestUrl?.encodedPath)
        assertEquals("2", request.requestUrl?.queryParameter("page"))
    }
}
