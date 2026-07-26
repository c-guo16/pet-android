package com.example.pet_android.ui.live2d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

private const val TAG = "Live2DView"

/** Agent IDs that have Live2D models available. */
val LIVE2D_AGENTS = setOf("aya", "chisato", "kasumi")

/**
 * Manages a pool of pre-created WebViews for all Live2D agents.
 *
 * WebViews are created and start loading immediately so that switching
 * between agents is instant — no re-creation or re-loading needed.
 */
class Live2DWebViewPool(context: Context) {
    private val pool = mutableMapOf<String, WebView>()

    init {
        LIVE2D_AGENTS.forEach { agentId ->
            pool[agentId] = createWebView(context, agentId)
        }
        Log.d(TAG, "WebView pool initialized for agents: $LIVE2D_AGENTS")
    }

    /** Get the pre-created WebView for the given agent, or null. */
    fun get(agentId: String): WebView? = pool[agentId]

    /** Destroy all WebViews in the pool. Call when the host is disposed. */
    fun destroyAll() {
        pool.forEach { (id, wv) ->
            Log.d(TAG, "Destroying pooled WebView for $id")
            wv.destroy()
        }
        pool.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context, agentId: String): WebView {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        return WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.mixedContentMode =
                android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            setBackgroundColor(Color.TRANSPARENT)

            addJavascriptInterface(object {
                @JavascriptInterface
                fun onModelReady() {
                    Log.d(TAG, "Live2D model ($agentId) loaded successfully")
                }

                @JavascriptInterface
                fun log(message: String) {
                    Log.d(TAG, "[WebView/$agentId] $message")
                }
            }, "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    return request?.let { assetLoader.shouldInterceptRequest(it.url) }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    Log.d(TAG, "Page loaded ($agentId): $url")
                    view?.setBackgroundColor(Color.TRANSPARENT)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    Log.e(TAG, "WebView error ($agentId): ${error?.description} for ${request?.url}")
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(
                    message: android.webkit.ConsoleMessage?
                ): Boolean {
                    message?.let {
                        Log.d(TAG, "[Console/$agentId] ${it.message()} (${it.sourceId()}:${it.lineNumber()})")
                    }
                    return true
                }
            }

            loadUrl("https://appassets.androidplatform.net/assets/live2d/live2d.html?character=$agentId")
        }
    }
}

/**
 * Renders all Live2D agents in a stacked layout, showing only the active one.
 *
 * All WebViews are pre-created in a pool so switching agents is instant.
 * The inactive agents are kept alive but hidden with alpha=0, and their
 * PIXI ticker is paused to save GPU/CPU.
 *
 * @param agentId The currently active agent to display
 * @param modifier Modifier for the container
 */
@Composable
fun Live2DView(
    agentId: String = "aya",
    modifier: Modifier = Modifier,
    onModelReady: () -> Unit = {}
) {
    val context = LocalContext.current

    // Create the pool once and keep it alive for the lifetime of this composable
    val pool = remember { Live2DWebViewPool(context) }

    // Destroy all WebViews when this composable leaves the composition
    DisposableEffect(Unit) {
        onDispose {
            pool.destroyAll()
        }
    }

    // Pause/resume rendering when the active agent changes
    LaunchedEffect(agentId) {
        LIVE2D_AGENTS.forEach { id ->
            val wv = pool.get(id) ?: return@forEach
            if (id == agentId) {
                wv.evaluateJavascript("if(window.resumeRendering) window.resumeRendering();", null)
            } else {
                wv.evaluateJavascript("if(window.pauseRendering) window.pauseRendering();", null)
            }
        }
    }

    // Stack all Live2D agents; only the active one is visible
    Box(modifier = modifier) {
        LIVE2D_AGENTS.forEach { id ->
            val webView = pool.get(id) ?: return@forEach
            val isActive = id == agentId

            AndroidView(
                factory = {
                    // Detach from any previous parent (safety measure)
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView
                },
                update = { view ->
                    // Enable/disable touch events so hidden WebViews don't intercept taps
                    view.isEnabled = isActive
                },
                modifier = Modifier
                    .matchParentSize()
                    .alpha(if (isActive) 1f else 0f)
            )
        }
    }
}

/**
 * Helper object to control the Live2D model from native code.
 * Call these methods with a reference to the WebView.
 */
object Live2DController {
    /**
     * Play a motion on the Live2D model.
     * @param webView The WebView rendering the model
     * @param group Motion group name (e.g. "smile", "sad", "idle", "angry")
     * @param index Optional index within the group (-1 for random)
     */
    fun playMotion(webView: WebView, group: String, index: Int = -1) {
        val js = if (index >= 0) {
            "window.playMotion('$group', $index);"
        } else {
            "window.playMotion('$group');"
        }
        webView.evaluateJavascript(js, null)
    }

    /**
     * Set an expression on the Live2D model.
     * @param webView The WebView rendering the model
     * @param name Expression name (e.g. "smile01", "surprised", "default")
     */
    fun setExpression(webView: WebView, name: String) {
        webView.evaluateJavascript("window.setExpression('$name');", null)
    }
}
