package com.example.proton

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.network.LocalTorHttpProxyBridge
import com.example.network.TorFailClosedDnsResolver
import com.example.tor.TorManager
import com.example.tor.TorStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import uniffi.mail_account_uniffi.LoginFlow
import uniffi.mail_account_uniffi.SignupFlow
import uniffi.mail_uniffi.ApiConfig
import uniffi.mail_uniffi.ApiEnvId
import uniffi.mail_uniffi.AppDetails
import uniffi.mail_uniffi.CreateMailSessionResult
import uniffi.mail_uniffi.MailSession
import uniffi.mail_uniffi.MailSessionGetPrimaryAccountResult
import uniffi.mail_uniffi.MailSessionNewLoginFlowResult
import uniffi.mail_uniffi.MailSessionNewSignupFlowResult
import uniffi.mail_uniffi.MailSessionParams
import uniffi.mail_uniffi.MailSessionToPrimaryUserSessionResult
import uniffi.mail_uniffi.MailSessionToUserSessionResult
import uniffi.mail_uniffi.MailUserSession
import uniffi.mail_uniffi.OsNetworkStatus
import uniffi.mail_uniffi.Origin
import uniffi.mail_uniffi.RustInit
import uniffi.mail_uniffi.StoredAccountState
import uniffi.mail_uniffi.createMailSession
import java.io.File

sealed interface ProtonGateState {
    data class WaitingForTor(
        val torStatus: TorStatus,
        val bootstrapPercent: Int,
        val summary: String
    ) : ProtonGateState

    data object ReadyUnauthenticated : ProtonGateState

    data class Authenticated(
        val userId: String,
        val displayName: String,
        val email: String,
        val session: MailUserSession
    ) : ProtonGateState

    data class BlockedTorDisconnected(
        val email: String?,
        val reason: String
    ) : ProtonGateState

    data class SessionError(
        val message: String
    ) : ProtonGateState
}

class ProtonCoreEngine(
    private val context: Context,
    private val torManager: TorManager,
    private val dnsResolver: TorFailClosedDnsResolver,
    private val keyChain: EncryptedProtonKeyChain,
    private val deviceInfoProvider: TorProtonDeviceInfoProvider,
    private val issueReporter: TorProtonIssueReporter,
    val challengeNotifier: TorChallengeNotifier
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val proxyBridge = LocalTorHttpProxyBridge(torManager)
    private val sessionCreateAttempted = AtomicBoolean(false)

    private val _gateState = MutableStateFlow<ProtonGateState>(
        ProtonGateState.WaitingForTor(TorStatus.STARTING, 0, "Waiting for embedded Tor circuit…")
    )
    val gateState: StateFlow<ProtonGateState> = _gateState.asStateFlow()

    @Volatile
    private var tlsInitialized = false

    @Volatile
    private var mailSession: MailSession? = null

    @Volatile
    private var activeUserSession: MailUserSession? = null

    @Volatile
    private var boundProxyUrl: String? = null

    @Volatile
    private var sessionInitFailureMessage: String? = null

    @Volatile
    private var activeEmail: String? = null

    @Volatile
    private var activeUserId: String? = null

    @Volatile
    private var activeDisplayName: String? = null

    val currentUserSession: MailUserSession?
        get() = if (torManager.state.value.status.allowsProtonTraffic) activeUserSession else null

    fun start() {
        ensureTlsInitialized()
        scope.launch {
            torManager.state.collect { snap ->
                mutex.withLock {
                    if (!snap.status.allowsProtonTraffic || snap.httpProxyUrl == null) {
                        proxyBridge.closeAllActiveTunnels()
                        mailSession?.updateOsNetworkStatus(OsNetworkStatus.OFFLINE)
                        val knownEmail = activeEmail
                        _gateState.value = if (activeUserSession != null || knownEmail != null) {
                            ProtonGateState.BlockedTorDisconnected(
                                email = knownEmail,
                                reason = snap.lastError ?: "Tor disconnected (${snap.status.label}). Proton traffic is blocked."
                            )
                        } else {
                            ProtonGateState.WaitingForTor(
                                torStatus = snap.status,
                                bootstrapPercent = snap.bootstrapPercent,
                                summary = snap.lastError ?: snap.bootstrapSummary
                            )
                        }
                    } else {
                        val existingSession = mailSession
                        if (existingSession == null) {
                            if (sessionCreateAttempted.compareAndSet(false, true)) {
                                initializeMailSessionOnceLocked()
                            } else {
                                sessionInitFailureMessage?.let { msg ->
                                    _gateState.value = ProtonGateState.SessionError(msg)
                                }
                            }
                        } else {
                            existingSession.updateOsNetworkStatus(OsNetworkStatus.ONLINE)
                            restoreExistingGateStateLocked()
                        }
                    }
                }
            }
        }
    }

    private fun ensureTlsInitialized() {
        if (!tlsInitialized) {
            runCatching {
                RustInit.init_tls()
                tlsInitialized = true
            }
        }
    }

    private suspend fun initializeMailSessionOnceLocked() {
        ensureTlsInitialized()
        val bridgeProxyUrl = runCatching { proxyBridge.ensureStarted() }.getOrElse { err ->
            val msg = "Failed to bind local Tor proxy bridge: ${err.message}"
            sessionInitFailureMessage = msg
            _gateState.value = ProtonGateState.SessionError(msg)
            return
        }

        val dbDir = File(context.filesDir, "proton_rust_db").apply { mkdirs() }
        val cacheDir = File(context.cacheDir, "proton_rust_cache").apply { mkdirs() }
        val logDir = File(context.filesDir, "proton_rust_logs").apply { mkdirs() }

        val semver = normalizedSemver(BuildConfig.VERSION_NAME)
        val userAgent = "ProtonMail/$semver (Android ${Build.VERSION.RELEASE}; Tor)"
        val params = MailSessionParams(
            origin = Origin.APP,
            sessionDir = dbDir.absolutePath,
            userDir = dbDir.absolutePath,
            mailCacheDir = cacheDir.absolutePath,
            mailCacheSize = 250_000_000uL,
            logDir = logDir.absolutePath,
            logDebug = false,
            apiEnvConfig = ApiConfig(
                userAgent = userAgent,
                envId = ApiEnvId.Prod,
                proxy = bridgeProxyUrl,
                resolver = dnsResolver
            ),
            // Honest third-party identity: the patched SDK sends this value
            // verbatim as x-pm-appversion ("Other" — Proton's slot for
            // third-party clients). Never claim the first-party
            // "android-mail@<version>" identity: Proton rejects outdated
            // first-party versions (code 5003) and unknown products (2064).
            appDetails = AppDetails(
                platform = "Other",
                product = "",
                version = ""
            ),
            quarantineXattrAppName = null,
            eventPollDurationSeconds = null,
            enableContentSearch = false
        )

        val created = runCatching {
            createMailSession(
                params = params,
                keyChain = keyChain,
                hvNotifier = challengeNotifier,
                deviceInfoProvider = deviceInfoProvider,
                issueReporter = issueReporter
            )
        }.getOrElse { err ->
            val msg = "Failed to initialize Proton core session over Tor: ${err.message ?: err}"
            Log.e("ProtonCoreEngine", msg, err)
            sessionInitFailureMessage = msg
            _gateState.value = ProtonGateState.SessionError(msg)
            return
        }

        when (created) {
            is CreateMailSessionResult.Error -> {
                val msg = "Failed to initialize Proton core session over Tor: ${created.v1}"
                Log.e("ProtonCoreEngine", msg)
                sessionInitFailureMessage = msg
                _gateState.value = ProtonGateState.SessionError(msg)
            }
            is CreateMailSessionResult.Ok -> {
                mailSession = created.v1
                boundProxyUrl = bridgeProxyUrl
                sessionInitFailureMessage = null
                created.v1.updateOsNetworkStatus(OsNetworkStatus.ONLINE)
                tryRestorePrimaryAccountLocked(created.v1)
            }
        }
    }

    private fun normalizedSemver(raw: String): String {
        val parts = raw.substringBefore('-').substringBefore('+').split('.')
        return when (parts.size) {
            0 -> "1.0.0"
            1 -> "${parts[0].ifBlank { "1" }}.0.0"
            2 -> "${parts[0]}.${parts[1]}.0"
            else -> raw
        }
    }

    private suspend fun restoreExistingGateStateLocked() {
        val currentSession = activeUserSession
        val session = mailSession
        if (currentSession != null && activeUserId != null) {
            _gateState.value = ProtonGateState.Authenticated(
                userId = activeUserId!!,
                displayName = activeDisplayName.orEmpty(),
                email = activeEmail.orEmpty(),
                session = currentSession
            )
        } else if (session != null) {
            tryRestorePrimaryAccountLocked(session)
        }
    }

    private suspend fun tryRestorePrimaryAccountLocked(session: MailSession) {
        when (val accountRes = session.getPrimaryAccount()) {
            is MailSessionGetPrimaryAccountResult.Ok -> {
                val account = accountRes.v1
                if (account == null || account.state() !is StoredAccountState.LoggedIn) {
                    activeEmail = null
                    activeUserId = null
                    activeDisplayName = null
                    _gateState.value = ProtonGateState.ReadyUnauthenticated
                    return
                }
                val details = account.details()
                when (val userSessionRes = session.toPrimaryUserSession()) {
                    is MailSessionToPrimaryUserSessionResult.Ok -> {
                        val userSession = userSessionRes.v1
                        activeUserSession = userSession
                        activeUserId = account.userId()
                        activeDisplayName = details.name
                        activeEmail = details.email
                        _gateState.value = ProtonGateState.Authenticated(
                            userId = account.userId(),
                            displayName = details.name,
                            email = details.email,
                            session = userSession
                        )
                    }
                    is MailSessionToPrimaryUserSessionResult.Error -> {
                        _gateState.value = ProtonGateState.ReadyUnauthenticated
                    }
                }
            }
            is MailSessionGetPrimaryAccountResult.Error -> {
                _gateState.value = ProtonGateState.ReadyUnauthenticated
            }
        }
    }

    suspend fun requireTorReadyAndSession(): Result<MailSession> {
        val snap = torManager.state.value
        if (!snap.status.allowsProtonTraffic || snap.httpProxyUrl == null) {
            torManager.recordBlockedDirectRequest("Proton MailSession access while Tor=${snap.status.label}")
            return Result.failure(
                IllegalStateException("Blocked: Tor must be connected before contacting Proton servers.")
            )
        }
        val session = mutex.withLock { mailSession }
            ?: return Result.failure(IllegalStateException("Proton core session is initializing over Tor."))
        return Result.success(session)
    }

    suspend fun createLoginFlow(): Result<LoginFlow> {
        val session = requireTorReadyAndSession().getOrElse { return Result.failure(it) }
        return when (val res = session.newLoginFlow()) {
            is MailSessionNewLoginFlowResult.Ok -> Result.success(res.v1)
            is MailSessionNewLoginFlowResult.Error -> Result.failure(
                IllegalStateException("Unable to start Proton login flow: ${res.v1}")
            )
        }
    }

    suspend fun createSignupFlow(): Result<SignupFlow> {
        val session = requireTorReadyAndSession().getOrElse { return Result.failure(it) }
        return when (val res = session.newSignupFlow()) {
            is MailSessionNewSignupFlowResult.Ok -> Result.success(res.v1)
            is MailSessionNewSignupFlowResult.Error -> Result.failure(
                IllegalStateException("Unable to start Proton registration flow: ${res.v1}")
            )
        }
    }

    suspend fun completeLogin(loginFlow: LoginFlow): Result<ProtonGateState.Authenticated> {
        val session = requireTorReadyAndSession().getOrElse { return Result.failure(it) }
        return mutex.withLock {
            when (val res = session.toUserSession(loginFlow)) {
                is MailSessionToUserSessionResult.Ok -> {
                    val userSession = res.v1
                    var email = ""
                    var name = ""
                    var userId = ""
                    when (val acc = session.getPrimaryAccount()) {
                        is MailSessionGetPrimaryAccountResult.Ok -> {
                            acc.v1?.let {
                                userId = it.userId()
                                name = it.details().name
                                email = it.details().email
                            }
                        }
                        else -> Unit
                    }
                    activeUserSession = userSession
                    activeUserId = userId
                    activeDisplayName = name
                    activeEmail = email
                    val authState = ProtonGateState.Authenticated(
                        userId = userId,
                        displayName = name.ifBlank { email },
                        email = email,
                        session = userSession
                    )
                    _gateState.value = authState
                    Result.success(authState)
                }
                is MailSessionToUserSessionResult.Error -> {
                    Result.failure(IllegalStateException("Session creation failed: ${res.v1}"))
                }
            }
        }
    }

    suspend fun completeSignupAndAuthenticate(): Result<Unit> {
        val session = requireTorReadyAndSession().getOrElse { return Result.failure(it) }
        return mutex.withLock {
            tryRestorePrimaryAccountLocked(session)
            if (_gateState.value is ProtonGateState.Authenticated) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(
                    "The account may have been created, but its authenticated session could not be restored. Try signing in."
                ))
            }
        }
    }

    suspend fun logout(): Result<Unit> {
        val snap = torManager.state.value
        val session = mailSession
        val userSession = activeUserSession
        return mutex.withLock {
            if (snap.status.allowsProtonTraffic && userSession != null) {
                runCatching { userSession.logout() }
            }
            if (snap.status.allowsProtonTraffic && session != null && activeUserId != null) {
                runCatching { session.logoutAccount(activeUserId!!) }
            }
            activeUserSession?.close()
            activeUserSession = null
            activeUserId = null
            activeDisplayName = null
            activeEmail = null
            _gateState.value = if (snap.status.allowsProtonTraffic) {
                ProtonGateState.ReadyUnauthenticated
            } else {
                ProtonGateState.WaitingForTor(snap.status, snap.bootstrapPercent, snap.bootstrapSummary)
            }
            Result.success(Unit)
        }
    }

    fun getCurrentApiConfigOrNull(): ApiConfig? {
        if (!torManager.state.value.status.allowsProtonTraffic) return null
        val proxyUrl = proxyBridge.proxyUrl ?: torManager.state.value.httpProxyUrl ?: return null
        val semver = normalizedSemver(BuildConfig.VERSION_NAME)
        val userAgent = "ProtonMail/$semver (Android ${Build.VERSION.RELEASE}; Tor)"
        return ApiConfig(
            userAgent = userAgent,
            envId = ApiEnvId.Prod,
            proxy = proxyUrl,
            resolver = dnsResolver
        )
    }

    // Honest third-party identity — see comment at AppDetails above.
    fun getAppDetails(): AppDetails = AppDetails(
        platform = "Other",
        product = "",
        version = ""
    )

    /**
     * URL of the local fail-closed Tor proxy bridge (starts it on demand).
     * Used to route the human-verification WebView through Tor; the bridge
     * refuses and closes sockets whenever Tor is not connected, so WebView
     * requests fail closed instead of leaking directly.
     */
    fun webViewProxyUrl(): String? = runCatching { proxyBridge.ensureStarted() }.getOrNull()
}
