package com.example.network

import com.example.tor.TorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TorExitCheckResult(
    val isTor: Boolean,
    val exitIp: String
)

/**
 * Strict fail-closed OkHttpClient routed exclusively through Tor's SOCKS5 socket factory
 * with zero system DNS resolution and an interceptor enforcing active Tor connection.
 */
class TorHttpClient(
    private val torManager: TorManager
) {
    private val placeholderDns = TorPlaceholderDns(torManager)
    private val socketFactory = TorSocks5SocketFactory(torManager, placeholderDns)

    private val failClosedInterceptor = Interceptor { chain ->
        val snap = torManager.state.value
        if (!snap.status.allowsProtonTraffic || snap.socksPort == null) {
            val req = chain.request()
            torManager.recordBlockedDirectRequest("OkHttp ${req.method} ${req.url.host}")
            throw IOException("Blocked by Tor-only fail-closed policy: Tor is ${snap.status.label}.")
        }
        val req = chain.request()
        if (!req.isHttps) {
            torManager.recordBlockedDirectRequest("Non-HTTPS request blocked: ${req.url.host}")
            throw IOException("Blocked insecure cleartext HTTP request.")
        }
        chain.proceed(req)
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(placeholderDns)
        .socketFactory(socketFactory)
        .addInterceptor(failClosedInterceptor)
        .connectTimeout(35, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    fun executeSync(request: Request): Response = okHttpClient.newCall(request).execute()

    suspend fun verifyTorExitRelay(): Result<TorExitCheckResult> = withContext(Dispatchers.IO) {
        torManager.updateObservedExitIp(ip = null, checking = true, error = null)
        runCatching {
            val request = Request.Builder()
                .url("https://check.torproject.org/api/ip")
                .header("Accept", "application/json")
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Exit check HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val isTor = json.optBoolean("IsTor", false)
                val ip = json.optString("IP", "unknown")
                torManager.updateObservedExitIp(ip = ip, checking = false, error = null)
                TorExitCheckResult(isTor = isTor, exitIp = ip)
            }
        }.onFailure { err ->
            torManager.updateObservedExitIp(ip = null, checking = false, error = err.message)
        }
    }
}
