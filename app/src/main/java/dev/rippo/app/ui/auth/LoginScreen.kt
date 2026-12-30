package dev.rippo.app.ui.auth

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.data.api.CookieHeaderInterceptor
import dev.rippo.app.data.api.WeiboCookieCandidate
import dev.rippo.app.data.api.WeiboLoginCookies
import dev.rippo.app.data.api.WeiboLoginFailureKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 额外采集的移动登录域 URL（passport.weibo.cn）。 */
internal const val CAPTURE_URL_PASSPORT_WEIBO_CN: String = "https://passport.weibo.cn"

/**
 * 统一从五个官方域 + `passport.weibo.cn` 采集并过滤认证 Cookie：
 * `m.weibo.cn` 自身值优先，`passport.weibo.cn` 仅补缺；所有输出仍受
 * [WeiboLoginCookies.buildCapturedCandidate] 白名单过滤约束，无凭据日志。
 */
internal fun harvestWeiboLoginCandidate(
    getCookie: (String) -> String?,
): WeiboCookieCandidate {
    val weiboCnRaw = WeiboLoginCookies.mergeCookieHeaders(
        getCookie(WeiboLoginCookies.CAPTURE_URL_WEIBO_CN),
        getCookie(CAPTURE_URL_PASSPORT_WEIBO_CN),
    )
    return WeiboLoginCookies.buildCapturedCandidate(
        weiboCnRaw = weiboCnRaw,
        weiboComRaw = getCookie(WeiboLoginCookies.CAPTURE_URL_WEIBO_COM),
        passportWeiboRaw = getCookie(WeiboLoginCookies.CAPTURE_URL_PASSPORT_WEIBO),
        loginSinaRaw = getCookie(WeiboLoginCookies.CAPTURE_URL_LOGIN_SINA),
        passportSinaRaw = getCookie(WeiboLoginCookies.CAPTURE_URL_PASSPORT_SINA),
    )
}

/** 是否允许在页面完成/SPA 跳转/轮询时自动采集 Cookie。 */
internal fun shouldTriggerAutoCapture(
    url: String?,
    isForMainFrame: Boolean,
    alreadySubmitted: Boolean,
): Boolean = !alreadySubmitted && WeiboLoginPolicy.canCaptureCookie(url, isForMainFrame)

/**
 * 上层（RippoNavGraph）对登录候选的校验回执：
 * [Success] 表示候选已校验通过并落盘，[Failure] 表示校验未通过（携带分类，
 * 页面直接展示其固定用户文案）。本类型为纯 UI 层契约，不经手任何凭据原文。
 */
sealed interface LoginSubmitOutcome {
    data object Success : LoginSubmitOutcome
    data class Failure(val kind: WeiboLoginFailureKind) : LoginSubmitOutcome
}

/**
 * 微博登录页：网页登录（WebView 白名单跳转 + 分域精确 SUB 捕获）与手动导入两路
 * 统一产出分域候选凭据。提交时序为「先上层校验落盘、后清理 WebView 存储」：
 * 校验失败只展示分类文案并保留候选可重试，绝不在此时清 CookieManager，
 * 以免毁掉刚登录到的登录态；校验成功后才走异步清理门禁再离页。
 *
 * 本页面不直接判定登录成功：候选凭据交上层经 `/api/config` 非空 uid 校验
 * （见 RippoContainer.saveLoginSession）后才落盘。[onLoginCandidate] 为 null
 * 时走旧路径（清理后经 [onCookieSubmitted] 交上层，校验与离页由上层负责），
 * 保证预览与既有调用不变。
 */
@Composable
fun LoginScreen(
    onCookieSubmitted: (String) -> Unit,
    onCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
    onLoginCandidate: (suspend (String) -> LoginSubmitOutcome)? = null,
    onLoginCompleted: () -> Unit = onCancel,
) {
    var selectedMode by remember { mutableIntStateOf(0) }
    var manualCookie by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingCandidate by remember { mutableStateOf<WeiboCookieCandidate?>(null) }
    // WebView 已捕获并提交过一次的标记（提升到本层，重试时可重置以允许再次捕获）。
    val capturedSubmitted = remember { mutableStateOf(false) }
    // 已通过上层校验落盘的候选：清理失败重试时跳过二次校验，只补清理后离页。
    var verifiedCandidate by remember { mutableStateOf<WeiboCookieCandidate?>(null) }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(false) }
    var pageProgress by remember { mutableIntStateOf(0) }
    val currentUrlState = remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cleanupGate = remember(context) { androidCleanupGate(context) }

    fun submitCandidate(candidate: WeiboCookieCandidate) {
        if (busy) return
        busy = true
        errorMessage = null
        scope.launch {
            try {
                // 阶段一：上层校验+落盘。在场且该候选未验证过时，先于任何清理执行；
                // 失败只展示分类固定文案并保留候选（含「重试保存登录态」按钮可见），
                // 不清 CookieManager——刚登录到的态不毁，用户可直接重试或重登。
                val candidateCallback = onLoginCandidate
                if (candidateCallback != null && verifiedCandidate != candidate) {
                    val outcome = try {
                        candidateCallback(WeiboLoginCookies.encodeCandidate(candidate))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LoginSubmitOutcome.Failure(WeiboLoginFailureKind.UNKNOWN)
                    }
                    when (outcome) {
                        is LoginSubmitOutcome.Failure -> {
                            busy = false
                            pendingCandidate = candidate
                            capturedSubmitted.value = true
                            errorMessage = outcome.kind.userMessage
                            return@launch
                        }
                        LoginSubmitOutcome.Success -> verifiedCandidate = candidate
                    }
                }
                // 阶段二：校验成功后（或旧路径无新回调时）才清理 WebView 存储。
                val cleaned = cleanupGate.run()
                busy = false
                if (cleaned) {
                    // 保留候选：旧路径上层校验失败会留页，重试按钮据此可见可同候选重试。
                    pendingCandidate = candidate
                    if (candidateCallback != null) {
                        onLoginCompleted()
                    } else {
                        onCookieSubmitted(WeiboLoginCookies.encodeCandidate(candidate))
                    }
                } else {
                    // 清理未完成：保留候选供重试，不冒报成功、不发布已登录状态。
                    pendingCandidate = candidate
                    errorMessage = "登录数据清理未完成，请重试"
                }
            } catch (e: CancellationException) {
                busy = false
                throw e
            } catch (e: Exception) {
                busy = false
                pendingCandidate = candidate
                errorMessage = "登录提交未完成，请重试"
            }
        }
    }

    fun cancelAfterCleanup() {
        if (busy) return
        busy = true
        errorMessage = null
        scope.launch {
            try {
                val cleaned = cleanupGate.run()
                busy = false
                if (cleaned) {
                    pendingCandidate = null
                    onCancel()
                } else {
                    errorMessage = "退出清理未完成，请重试"
                }
            } catch (e: CancellationException) {
                busy = false
                throw e
            } catch (e: Exception) {
                busy = false
                errorMessage = "退出清理未完成，请重试"
            }
        }
    }

    fun checkLoginStatusManually() {
        if (busy) return
        val manager = CookieManager.getInstance()
        runCatching { manager.flush() }
        val candidate = harvestWeiboLoginCandidate { url -> manager.getCookie(url) }
        if (candidate.hasAnySub()) {
            capturedSubmitted.value = true
            submitCandidate(candidate)
        } else {
            errorMessage = "暂未检测到有效登录状态，请完成登录或验证后重试"
        }
    }

    fun reloadLoginPage() {
        if (busy) return
        errorMessage = null
        capturedSubmitted.value = false
        pageLoading = true
        pageProgress = 0
        val webView = webViewRef.value
        if (webView != null) {
            val current = webView.url
            if (current.isNullOrBlank() || current == "about:blank") {
                webView.loadUrl(WeiboLoginPolicy.LOGIN_URL)
            } else {
                webView.reload()
            }
        }
    }

    // 系统返回键同样走异步清理门禁：清理失败保留在本页可重试，不直接离页。
    BackHandler { cancelAfterCleanup() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("login_screen"),
    ) {
        RippoTopBar(
            title = "登录账号",
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = { cancelAfterCleanup() },
                    enabled = !busy,
                    modifier = Modifier.testTag("login_top_back"),
                ) {
                    Icon(
                        imageVector = RippoIcons.ArrowBack,
                        contentDescription = "返回",
                    )
                }
            },
            modifier = Modifier.testTag("login_topbar"),
        )
        TabRow(selectedTabIndex = selectedMode) {
            Tab(
                selected = selectedMode == 0,
                onClick = { selectedMode = 0 },
                text = { Text("网页登录") },
                modifier = Modifier.testTag("login_tab_webview"),
            )
            Tab(
                selected = selectedMode == 1,
                onClick = { selectedMode = 1 },
                text = { Text("手动导入 Cookie") },
                modifier = Modifier.testTag("login_tab_manual"),
            )
        }

        if (selectedMode == 0) {
            if (pageLoading) {
                if (pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_web_progress"),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_web_progress"),
                    )
                }
            }
            WeiboLoginWebView(
                onCookieCaptured = { candidate ->
                    submitCandidate(candidate)
                },
                onError = { message ->
                    if (!busy) errorMessage = message
                },
                onLoadingChanged = { loading, progress ->
                    pageLoading = loading
                    pageProgress = progress
                },
                capturedSubmitted = capturedSubmitted,
                busy = busy,
                webViewRef = webViewRef,
                currentUrlState = currentUrlState,
                modifier = Modifier.weight(1f),
            )
            LoginActionRow(
                busy = busy,
                errorMessage = errorMessage,
                onCancel = { cancelAfterCleanup() },
                onCheckLoginStatus = { checkLoginStatusManually() },
                onReload = { reloadLoginPage() },
                onRetrySubmit = pendingCandidate?.let { candidate ->
                    {
                        capturedSubmitted.value = false
                        submitCandidate(candidate)
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "粘贴包含 SUB 的微博 Cookie 字符串，凭据仅保存在本机加密存储中。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = manualCookie,
                    onValueChange = {
                        manualCookie = it
                        errorMessage = null
                    },
                    label = { Text("Cookie（例如 SUB=...; SUBP=...）") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("login_cookie_input"),
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("login_cookie_error"),
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { cancelAfterCleanup() },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("取消")
                    }
                    if (pendingCandidate != null) {
                        Button(
                            onClick = {
                                capturedSubmitted.value = false
                                pendingCandidate?.let { submitCandidate(it) }
                            },
                            enabled = !busy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("login_cookie_retry_submit"),
                        ) {
                            Text("重试保存登录态")
                        }
                    }
                    Button(
                        onClick = {
                            val candidate = WeiboLoginCookies.parseCandidate(manualCookie)
                            if (!candidate.hasAnySub()) {
                                errorMessage = "请输入包含 SUB= 的有效 Cookie"
                            } else {
                                submitCandidate(candidate)
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("login_cookie_submit"),
                    ) {
                        Text("保存登录态")
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginActionRow(
    busy: Boolean,
    errorMessage: String?,
    onCancel: () -> Unit,
    onCheckLoginStatus: () -> Unit,
    onReload: () -> Unit,
    onRetrySubmit: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("login_web_error"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !busy,
            ) {
                Text("返回")
            }
            TextButton(
                onClick = onReload,
                enabled = !busy,
                modifier = Modifier.testTag("login_web_reload"),
            ) {
                Text("重载页面")
            }
            TextButton(
                onClick = onCheckLoginStatus,
                enabled = !busy,
                modifier = Modifier.testTag("login_web_check_status"),
            ) {
                Text("检查登录状态")
            }
            Spacer(modifier = Modifier.weight(1f))
            if (onRetrySubmit != null) {
                Button(
                    onClick = onRetrySubmit,
                    enabled = !busy,
                    modifier = Modifier.testTag("login_web_retry_submit"),
                ) {
                    Text("重试保存登录态")
                }
            }
        }
    }
}

/** 组装基于系统 WebView 存储接口的异步清理门禁：Cookie 回调完成后再清其余存储。 */
private fun androidCleanupGate(context: Context): AsyncCleanupGate {
    val appContext = context.applicationContext
    return AsyncCleanupGate(
        removeAllCookies = { onComplete ->
            CookieManager.getInstance().removeAllCookies { success ->
                onComplete(success)
            }
        },
        clearWebStorageData = {
            // 删除回调完成后先 flush 把删除结果落盘，再清其余 Web 存储。
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            @Suppress("DEPRECATION")
            android.webkit.WebViewDatabase.getInstance(appContext).clearFormData()
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WeiboLoginWebView(
    onCookieCaptured: (WeiboCookieCandidate) -> Unit,
    onError: (String) -> Unit,
    onLoadingChanged: (loading: Boolean, progress: Int) -> Unit,
    capturedSubmitted: MutableState<Boolean>,
    busy: Boolean,
    webViewRef: MutableState<WebView?>,
    currentUrlState: MutableState<String?>,
    modifier: Modifier = Modifier,
) {
    // 若 SPA/JS 跳转未再次触发 onPageFinished，仅在已处于官方落地页时轻量轮询检测 Cookie。
    LaunchedEffect(capturedSubmitted.value, busy) {
        if (capturedSubmitted.value || busy) return@LaunchedEffect
        while (!capturedSubmitted.value && !busy) {
            delay(1_500L)
            val url = currentUrlState.value
            if (!shouldTriggerAutoCapture(url, isForMainFrame = true, alreadySubmitted = capturedSubmitted.value)) {
                continue
            }
            val manager = CookieManager.getInstance()
            runCatching { manager.flush() }
            val candidate = harvestWeiboLoginCandidate { targetUrl -> manager.getCookie(targetUrl) }
            if (candidate.hasAnySub() && !capturedSubmitted.value) {
                capturedSubmitted.value = true
                onCookieCaptured(candidate)
                break
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val view = webViewRef.value
            webViewRef.value = null
            if (view != null) {
                runCatching {
                    view.stopLoading()
                    view.webChromeClient = null
                    view.webViewClient = WebViewClient()
                    view.destroy()
                }
            }
        }
    }

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { context ->
            WebView(context).apply {
                webViewRef.value = this
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // 兼容官方登录页/验证码资源，且使用标准移动 Chrome UA（不含 `; wv)`）避免被误导至唤端页。
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.setSupportMultipleWindows(true)
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.userAgentString = CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT
                // 必须启用第三方 Cookie：passport.weibo.cn ↔ login.sina.com.cn ↔ m.weibo.cn 跨域 SSO 依赖它。
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)

                fun openExternally(rawUrl: String?) {
                    if (rawUrl.isNullOrBlank()) return
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl))
                        context.startActivity(intent)
                    } catch (e: ActivityNotFoundException) {
                        onError("没有可打开该链接的应用")
                    } catch (e: RuntimeException) {
                        onError("没有可打开该链接的应用")
                    }
                }

                fun handleNavigation(rawUrl: String?): Boolean =
                    when (WeiboLoginPolicy.decideNavigationUrl(rawUrl)) {
                        WeiboLoginPolicy.NavigationDecision.ALLOW_IN_WEBVIEW -> false
                        WeiboLoginPolicy.NavigationDecision.IGNORE_APP_SCHEME -> true
                        WeiboLoginPolicy.NavigationDecision.OPEN_EXTERNAL -> {
                            openExternally(rawUrl)
                            true
                        }
                        WeiboLoginPolicy.NavigationDecision.REJECT -> true
                    }

                fun tryCaptureCookies(url: String?) {
                    if (!shouldTriggerAutoCapture(url, isForMainFrame = true, alreadySubmitted = capturedSubmitted.value)) {
                        return
                    }
                    runCatching { cookieManager.flush() }
                    val candidate = harvestWeiboLoginCandidate { targetUrl ->
                        cookieManager.getCookie(targetUrl)
                    }
                    if (candidate.hasAnySub() && !capturedSubmitted.value) {
                        capturedSubmitted.value = true
                        onCookieCaptured(candidate)
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        super.onProgressChanged(view, newProgress)
                        onLoadingChanged(newProgress < 100, newProgress.coerceIn(0, 100))
                    }

                    override fun onJsAlert(
                        view: WebView?,
                        url: String?,
                        message: String?,
                        result: JsResult?,
                    ): Boolean {
                        if (result == null) return false
                        val shown = runCatching {
                            AlertDialog.Builder(context)
                                .setMessage(message.orEmpty())
                                .setPositiveButton("确定") { _, _ -> result.confirm() }
                                .setOnCancelListener { result.cancel() }
                                .create()
                                .show()
                        }.isSuccess
                        if (!shown) {
                            result.confirm()
                        }
                        return true
                    }

                    override fun onJsConfirm(
                        view: WebView?,
                        url: String?,
                        message: String?,
                        result: JsResult?,
                    ): Boolean {
                        if (result == null) return false
                        val shown = runCatching {
                            AlertDialog.Builder(context)
                                .setMessage(message.orEmpty())
                                .setPositiveButton("确定") { _, _ -> result.confirm() }
                                .setNegativeButton("取消") { _, _ -> result.cancel() }
                                .setOnCancelListener { result.cancel() }
                                .create()
                                .show()
                        }.isSuccess
                        if (!shown) {
                            result.cancel()
                        }
                        return true
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?,
                    ): Boolean {
                        val targetWebView = view ?: return false
                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        val popupWebView = WebView(context).apply {
                            webViewClient = object : WebViewClient() {
                                private fun forward(popup: WebView?, rawUrl: String?): Boolean {
                                    when (WeiboLoginPolicy.decideNavigationUrl(rawUrl)) {
                                        WeiboLoginPolicy.NavigationDecision.ALLOW_IN_WEBVIEW -> {
                                            if (!rawUrl.isNullOrBlank()) {
                                                targetWebView.loadUrl(rawUrl)
                                            }
                                        }
                                        WeiboLoginPolicy.NavigationDecision.OPEN_EXTERNAL -> {
                                            openExternally(rawUrl)
                                        }
                                        WeiboLoginPolicy.NavigationDecision.IGNORE_APP_SCHEME,
                                        WeiboLoginPolicy.NavigationDecision.REJECT,
                                        -> Unit
                                    }
                                    val popupToDestroy = popup
                                    targetWebView.post { runCatching { popupToDestroy?.destroy() } }
                                    return true
                                }

                                override fun shouldOverrideUrlLoading(
                                    popup: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean = forward(popup, request?.url?.toString())

                                @Suppress("DEPRECATION")
                                override fun shouldOverrideUrlLoading(
                                    popup: WebView?,
                                    url: String?,
                                ): Boolean = forward(popup, url)
                            }
                        }
                        transport.webView = popupWebView
                        resultMsg.sendToTarget()
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean =
                        handleNavigation(request?.url?.toString())

                    @Suppress("DEPRECATION")
                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                        handleNavigation(url)

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        currentUrlState.value = url
                        onLoadingChanged(true, 0)
                    }

                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        currentUrlState.value = url
                        tryCaptureCookies(url)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        currentUrlState.value = url
                        onLoadingChanged(false, 100)
                        tryCaptureCookies(url)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            onLoadingChanged(false, 0)
                            if (error?.errorCode != WebViewClient.ERROR_UNSUPPORTED_SCHEME) {
                                onError("页面加载失败，请检查网络或点击重载页面重试")
                            }
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        super.onReceivedHttpError(view, request, errorResponse)
                        if (request?.isForMainFrame == true) {
                            onLoadingChanged(false, 100)
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        onLoadingChanged(false, 0)
                        onError("登录页面进程已退出，请点击重载页面重试")
                        return true
                    }
                }
                onLoadingChanged(true, 0)
                loadUrl(WeiboLoginPolicy.LOGIN_URL)
            }
        },
    )
}
