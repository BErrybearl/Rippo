package dev.rippo.app.ui.web

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 「使用 Custom Tabs」（§W5E-3）：不引 `androidx.browser:browser` 依赖（控包体），
 * 用标准 Custom Tabs Intent extra 给支持的外部浏览器附加工具栏主题色。
 */
object ExternalBrowserLauncher {
    const val EXTRA_TOOLBAR_COLOR = "android.support.customtabs.extra.TOOLBAR_COLOR"
    const val EXTRA_SESSION = "android.support.customtabs.extra.SESSION"

    /** 构造外部浏览器 Intent；[useCustomTabs] 且有 [toolbarColor] 时附 Custom Tabs 主题色 extra。 */
    fun buildIntent(
        url: String,
        useCustomTabs: Boolean = false,
        toolbarColor: Int? = null,
    ): Intent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (useCustomTabs && toolbarColor != null) {
            intent.putExtra(EXTRA_TOOLBAR_COLOR, toolbarColor)
            intent.putExtra(EXTRA_SESSION, null as android.os.Bundle?)
        }
        return intent
    }

    /** 尝试启动外部浏览器；无可用浏览器时返回 false（调用方回退内置浏览器 / 提示）。 */
    fun open(
        context: Context,
        url: String,
        useCustomTabs: Boolean = false,
        toolbarColor: Int? = null,
    ): Boolean = try {
        context.startActivity(buildIntent(url, useCustomTabs, toolbarColor))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}
