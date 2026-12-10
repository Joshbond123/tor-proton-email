package com.example.network

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Routes every request of this process's WebViews through a local HTTP proxy —
 * the app's fail-closed [LocalTorHttpProxyBridge] — using AndroidX WebKit's
 * `ProxyController` (`WebViewFeature.PROXY_OVERRIDE`).
 *
 * Why this exists:
 *  - WebView requests (any method, redirects, cookies, XHR) must never bypass
 *    Tor. Intercepting and rebuilding requests loses POST bodies; proxying the
 *    whole WebView keeps the native request pipeline intact.
 *  - The bridge only forwards to Tor while Tor is CONNECTED and refuses/closes
 *    sockets otherwise, so the WebView inherits the app's fail-closed behaviour:
 *    with a single proxy rule and no `addDirect()` fallback, a dead Tor means
 *    failed requests — never a direct connection.
 *
 * Callers MUST treat [install] returning false as "do not load anything":
 * without the override a WebView would go direct, which is a leak.
 */
object TorWebViewProxy {

    fun isSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    /**
     * Installs a single proxy rule (no direct fallback) for all URL schemes.
     * Blocks until the override is applied (max 3s). Returns false when the
     * WebView provider lacks support or the override could not be applied.
     *
     * Must not be called on the main thread (the completion callback may be
     * delivered on the main looper).
     */
    fun install(proxyHostPort: String): Boolean {
        if (!isSupported()) return false
        if (proxyHostPort.isBlank()) return false
        return try {
            val config = ProxyConfig.Builder()
                .addProxyRule(proxyHostPort)
                .build()
            val latch = CountDownLatch(1)
            ProxyController.getInstance().setProxyOverride(
                config,
                Executor { it.run() },
                Runnable { latch.countDown() }
            )
            latch.await(3, TimeUnit.SECONDS)
        } catch (t: Throwable) {
            false
        }
    }

    /** Removes the process-wide WebView proxy override. Safe to call from any thread. */
    fun clear() {
        if (!isSupported()) return
        runCatching {
            ProxyController.getInstance().clearProxyOverride(Executor { it.run() }, null)
        }
    }
}
