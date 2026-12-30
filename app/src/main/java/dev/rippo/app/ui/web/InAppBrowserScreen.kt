package dev.rippo.app.ui.web

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons

/**
 * 内置浏览器的纯 Kotlin URL 工具（§W5E-3「优化内置浏览器短链跳转」）。
 *
 * 只做无网络的本地规范化：http → https；`weibo.com/<uid>/<mblogid>` 形态的微博短链
 * 直接改写到移动版 `https://m.weibo.cn/status/<mblogid>`，省一次跳转。
 */
object InAppBrowserUrls {
    private val MBLOG_ID = Regex("^[A-Za-z0-9]{5,}$")

    /** 按开关决定最终加载地址。 */
    fun toLoadUrl(raw: String, optimizeShortLinks: Boolean): String =
        if (optimizeShortLinks) optimizeShortLink(raw) else raw.trim()

    /** 短链规范化；非微博站内链接只做 http → https，其余原样。 */
    fun optimizeShortLink(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed
        val https = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring("http://".length)
        } else {
            trimmed
        }
        val uri = runCatching { java.net.URI(https) }.getOrNull() ?: return https
        val host = uri.host?.lowercase().orEmpty()
        if (host == "weibo.com" || host == "www.weibo.com") {
            val parts = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
            if (parts.size == 2 && parts[0] != "u" && MBLOG_ID.matches(parts[1])) {
                return "https://m.weibo.cn/status/${parts[1]}"
            }
        }
        return https
    }
}

/** 强制夜间模式注入的 CSS：整页反相 + 图片/视频二次反相还原（无网络请求）。 */
internal const val INAPP_BROWSER_NIGHT_MODE_JS: String =
    "javascript:(function(){if(window.__rippoNightMode)return;window.__rippoNightMode=1;" +
        "var s=document.createElement('style');s.id='rippo-night-mode';" +
        "s.textContent='html{filter:invert(1) hue-rotate(180deg);background:#111}" +
        "img,video,picture{filter:invert(1) hue-rotate(180deg)}';" +
        "(document.head||document.documentElement).appendChild(s);})()"

/**
 * 「使用内置浏览器」的轻量 WebView 浏览页（§W5E-3）。
 *
 * - 顶栏返回：优先 `webView.goBack()`，无历史时回调 [onBack]；系统返回键同逻辑。
 * - [forceNightMode]「强制内置浏览器跟随夜间模式」：页面加载完成后注入反相 CSS。
 * - [optimizeShortLinks]「优化内置浏览器短链跳转」：weibo.com 短链直接改载 m.weibo.cn。
 * - 无新依赖：只用系统 WebView + Compose AndroidView。
 *
 * 接线由 lead 负责：新增 RippoRoute 并 `InAppBrowserScreen(url = ..., onBack = { popRoute() })`。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserScreen(
    url: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    forceNightMode: Boolean = false,
    optimizeShortLinks: Boolean = true,
) {
    var pageTitle by remember(url) { mutableStateOf(title) }
    var isLoading by remember(url) { mutableStateOf(true) }
    var errorMessage by remember(url) { mutableStateOf<String?>(null) }
    var canGoBack by remember(url) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun goBackOrExit() {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) wv.goBack() else onBack()
    }

    BackHandler { goBackOrExit() }

    LaunchedEffect(url) {
        val wv = webViewRef ?: return@LaunchedEffect
        val target = InAppBrowserUrls.toLoadUrl(url, optimizeShortLinks)
        if (wv.url != target) wv.loadUrl(target)
    }

    Column(modifier = modifier.fillMaxSize().testTag("inapp_browser_root")) {
        RippoTopBar(
            title = pageTitle.ifBlank { "内置浏览器" },
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = { goBackOrExit() },
                    modifier = Modifier.testTag("inapp_browser_back"),
                ) {
                    Icon(imageVector = RippoIcons.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("inapp_browser_close"),
                ) {
                    Icon(imageVector = RippoIcons.Close, contentDescription = "关闭")
                }
            },
        )
        if (isLoading) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inapp_browser_loading"),
            )
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("inapp_browser_webview"),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                errorMessage = null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                canGoBack = view?.canGoBack() == true
                                view?.title?.takeIf { it.isNotBlank() }?.let { pageTitle = it }
                                if (forceNightMode) view?.evaluateJavascript(INAPP_BROWSER_NIGHT_MODE_JS, null)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val raw = request?.url?.toString() ?: return false
                                val target = InAppBrowserUrls.toLoadUrl(raw, optimizeShortLinks)
                                if (target != raw) {
                                    view?.loadUrl(target)
                                    return true
                                }
                                return false
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    errorMessage = "网页加载失败，请检查网络后重试"
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                if (newProgress >= 100) isLoading = false
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }
                        }
                        loadUrl(InAppBrowserUrls.toLoadUrl(url, optimizeShortLinks))
                    }.also { webViewRef = it }
                },
                update = { view -> webViewRef = view },
            )
            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag("inapp_browser_error"),
                )
            }
        }
    }
}
