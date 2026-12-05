package com.bomore.reader.network

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Renders JS-heavy / SPA manga pages in an off-screen Android WebView
 * and extracts the hydrated DOM HTML once target elements appear.
 */
object WebViewDomFetcher {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetchRenderedHtml(
        context: Context,
        url: String,
        waitForSelector: String? = null,
        minMatches: Int = 1,
        timeoutMs: Long = 12000L
    ): String? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(timeoutMs) {
            val webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadsImagesAutomatically = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
                layout(0, 0, 1080, 1920)
            }
            runCatching {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
            }

            try {
                suspendCancellableCoroutine<Unit> { cont ->
                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }
                    webView.loadUrl(url)
                    cont.invokeOnCancellation { webView.stopLoading() }
                }

                // Poll for SPA hydration / XHR chapter or image rendering
                val maxAttempts = 18
                for (attempt in 0 until maxAttempts) {
                    if (!waitForSelector.isNullOrBlank()) {
                        val escaped = waitForSelector.replace("'", "\\'")
                        val hasTarget = evalJs(
                            webView,
                            "document.querySelectorAll('$escaped').length >= $minMatches"
                        )
                        if (hasTarget == "true") break
                    } else if (attempt >= 4) {
                        break
                    }
                    delay(450L)
                }

                val rawResult = evalJs(webView, "document.documentElement.outerHTML")
                decodeJsString(rawResult)
            } finally {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    private suspend fun evalJs(webView: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value)
            }
        }

    private fun decodeJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            JSONTokener(raw).nextValue() as? String
        }.getOrNull()
    }
}
