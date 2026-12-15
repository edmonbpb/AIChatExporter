package com.example.domain.parser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Runs a share page in a detached, main-thread WebView and returns the last capture message posted
 * through the [WebViewCapture] bridge. Polling stops as soon as a ready capture arrives, on a
 * main-frame load error, or at the timeout. Every exit path stops loading, detaches the bridge and
 * destroys the WebView. No CAPTCHA handling, clicks or user-agent changes happen here.
 */
internal object WebViewPageCapture {

    private const val VIEWPORT_WIDTH = 1080
    private const val VIEWPORT_HEIGHT = 1920
    private const val POLL_INTERVAL_MS = 750L

    /**
     * JS bridge object. It exposes only [postMessage], which hops to the main thread before
     * delivering the raw message to the capture state.
     */
    private class Bridge(
        private val mainHandler: Handler,
        private val onMessage: (String?) -> Unit
    ) {
        @JavascriptInterface
        fun postMessage(message: String?) {
            mainHandler.post { onMessage(message) }
        }
    }

    suspend fun capture(context: Context, url: String, timeoutMs: Long = 20_000L): String? =
        withContext(Dispatchers.Main.immediate) {
            val scheme = runCatching { Uri.parse(url).scheme }.getOrNull()?.lowercase()
            if (scheme != "http" && scheme != "https") return@withContext null
            captureOnMain(context.applicationContext, url, timeoutMs)
        }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun captureOnMain(context: Context, url: String, timeoutMs: Long): String? {
        var webView: WebView? = null
        val mainHandler = Handler(Looper.getMainLooper())
        try {
            val created = runCatching { WebView(context) }.getOrNull() ?: return null
            webView = created

            created.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                loadsImagesAutomatically = false
                builtInZoomControls = false
                displayZoomControls = false
            }

            created.measure(
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(VIEWPORT_HEIGHT, View.MeasureSpec.EXACTLY)
            )
            created.layout(0, 0, VIEWPORT_WIDTH, VIEWPORT_HEIGHT)

            return suspendCancellableCoroutine { continuation ->
                var settled = false
                var finished = false
                var lastMessage: String? = null
                var firstPoll = true

                fun settle(message: String?) {
                    if (settled) return
                    settled = true
                    mainHandler.removeCallbacksAndMessages(null)
                    if (continuation.isActive) continuation.resume(message)
                }

                val bridge = Bridge(mainHandler) { message ->
                    if (!settled) {
                        if (WebViewCapture.looksComplete(message)) {
                            settle(message)
                        } else {
                            lastMessage = message
                        }
                    }
                }
                created.addJavascriptInterface(bridge, WebViewCapture.BRIDGE_NAME)

                created.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        if (view != null) {
                            runCatching { view.evaluateJavascript(WebViewCapture.HOOK_SCRIPT, null) }
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        finished = true
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            settle(lastMessage)
                        }
                    }
                }

                val pollRunnable = object : Runnable {
                    override fun run() {
                        if (settled) return
                        if (firstPoll) {
                            firstPoll = false
                            runCatching { created.evaluateJavascript(WebViewCapture.HOOK_SCRIPT, null) }
                        }
                        runCatching { created.evaluateJavascript(WebViewCapture.collectScript(), null) }
                        if (!settled) {
                            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                        }
                    }
                }

                if (!continuation.isActive) {
                    return@suspendCancellableCoroutine
                }
                mainHandler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
                mainHandler.postDelayed({ settle(lastMessage) }, timeoutMs)
                runCatching { created.loadUrl(url) }
            }
        } finally {
            mainHandler.removeCallbacksAndMessages(null)
            webView?.let { view ->
                runCatching { view.stopLoading() }
                runCatching { view.removeJavascriptInterface(WebViewCapture.BRIDGE_NAME) }
                runCatching { view.destroy() }
            }
        }
    }
}
