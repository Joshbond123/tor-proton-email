package com.example.tor

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.torproject.jni.TorService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TorManager(
    private val context: Context,
    private val settingsStore: TorSettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ptManager = PluggableTransportManager(context)

    private val _state = MutableStateFlow(TorDiagnosticsSnapshot())
    val state: StateFlow<TorDiagnosticsSnapshot> = _state.asStateFlow()

    @Volatile
    private var torService: TorService? = null

    @Volatile
    private var isBound = false

    @Volatile
    private var monitorJob: Job? = null

    @Volatile
    private var autoFallbackJob: Job? = null

    @Volatile
    private var reconnectJob: Job? = null

    @Volatile
    private var userRequestedStop = false

    @Volatile
    private var currentActivePorts: ActiveTransportPorts? = null

    private var receiversRegistered = false
    private var networkCallbackRegistered = false

    private val torStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                TorService.ACTION_STATUS -> {
                    val status = intent.getStringExtra(TorService.EXTRA_STATUS) ?: return
                    handleTorBroadcastStatus(status)
                }
                TorService.ACTION_ERROR -> {
                    val errorMsg = intent.getStringExtra(Intent.EXTRA_TEXT)
                        ?: "Tor process reported an error"
                    appendEvent("Tor error: $errorMsg")
                    _state.update {
                        it.copy(
                            status = TorStatus.ERROR,
                            circuitEstablished = false,
                            lastError = errorMsg
                        )
                    }
                    updateForegroundNotification()
                }
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? TorService.LocalBinder
            torService = binder?.service
            isBound = torService != null
            appendEvent("Bound to embedded TorService")
            startControlMonitor()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            torService = null
            isBound = false
            appendEvent("TorService disconnected unexpectedly")
            _state.update {
                it.copy(
                    status = if (userRequestedStop) TorStatus.STOPPED else TorStatus.DISCONNECTED,
                    circuitEstablished = false,
                    socksPort = null,
                    httpTunnelPort = null
                )
            }
            updateForegroundNotification()
            if (!userRequestedStop) {
                scheduleReconnect("Tor service disconnected")
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasOffline = !_state.value.networkAvailable
            _state.update { it.copy(networkAvailable = true) }
            appendEvent("Device network available")
            if (wasOffline && !userRequestedStop && _state.value.status != TorStatus.CONNECTED) {
                scheduleReconnect("Network restored")
            }
        }

        override fun onLost(network: Network) {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val stillHasNet = cm?.activeNetwork?.let { active ->
                cm.getNetworkCapabilities(active)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            } ?: false

            _state.update {
                it.copy(
                    networkAvailable = stillHasNet,
                    status = if (!stillHasNet && it.status == TorStatus.CONNECTED) {
                        TorStatus.DISCONNECTED
                    } else {
                        it.status
                    },
                    circuitEstablished = if (!stillHasNet) false else it.circuitEstablished
                )
            }
            if (!stillHasNet) {
                appendEvent("Network lost — fail-closed blocking enabled")
                updateForegroundNotification()
            }
        }
    }

    fun initialize() {
        registerReceivers()
        registerNetworkObserver()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val hasNet = cm?.activeNetwork?.let { active ->
            cm.getNetworkCapabilities(active)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } ?: false
        _state.update { it.copy(networkAvailable = hasNet) }
        startTor()
    }

    fun startTor(overrideTransport: TorTransportMode? = null) {
        scope.launch {
            userRequestedStop = false
            val prefs = settingsStore.getSnapshot()
            val targetMode = overrideTransport ?: prefs.transportMode
            val effectiveMode = if (targetMode == TorTransportMode.AUTOMATIC) {
                TorTransportMode.DIRECT
            } else {
                targetMode
            }

            appendEvent("Starting Tor (configured=${targetMode.shortLabel}, active=${effectiveMode.shortLabel})")
            _state.update {
                it.copy(
                    status = TorStatus.STARTING,
                    bootstrapPercent = 0,
                    bootstrapSummary = "Initializing embedded Tor engine…",
                    configuredTransport = targetMode,
                    activeTransport = effectiveMode,
                    bridgeActive = effectiveMode.usesBridge,
                    bridgeSummary = if (effectiveMode.usesBridge) effectiveMode.displayName else "None (Direct Tor Relays)",
                    circuitEstablished = false,
                    socksPort = null,
                    httpTunnelPort = null,
                    lastError = null
                )
            }
            updateForegroundNotification()

            stopTorInternal(keepStopFlag = false)

            val ptResult = ptManager.startForMode(effectiveMode, prefs)
            val activePorts = ptResult.getOrElse { err ->
                val msg = err.message ?: "Failed to start pluggable transport"
                appendEvent("Transport startup failed: $msg")
                _state.update {
                    it.copy(
                        status = TorStatus.ERROR,
                        lastError = msg,
                        bootstrapSummary = msg
                    )
                }
                updateForegroundNotification()
                return@launch
            }
            currentActivePorts = activePorts

            val dnsPort = runCatching {
                val port = TorrcBuilder.allocateLocalPort(5453)
                TorrcBuilder.writeTorrc(context, port, activePorts)
                port
            }.getOrElse { err ->
                val msg = err.message ?: "Failed to prepare Tor configuration"
                appendEvent("Tor configuration error: $msg")
                _state.update {
                    it.copy(
                        status = TorStatus.ERROR,
                        lastError = msg,
                        bootstrapSummary = msg
                    )
                }
                updateForegroundNotification()
                return@launch
            }
            _state.update {
                it.copy(
                    dnsPort = dnsPort,
                    bridgeActive = activePorts != null,
                    bridgeSummary = when (activePorts?.transport) {
                        TorTransportMode.OBFS4 -> "obfs4 via Lyrebird (${activePorts.bridgeLines.size} bridge)"
                        TorTransportMode.SNOWFLAKE -> "Snowflake WebRTC (${activePorts.bridgeLines.size} bridge)"
                        TorTransportMode.WEBTUNNEL -> "WebTunnel HTTPS (${activePorts.bridgeLines.size} bridge)"
                        else -> "None (Direct Tor Relays)"
                    }
                )
            }

            val bindIntent = Intent(context, TorService::class.java)
            runCatching {
                context.startService(bindIntent)
                context.bindService(bindIntent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.onFailure { err ->
                appendEvent("Failed to bind TorService: ${err.message}")
                _state.update {
                    it.copy(
                        status = TorStatus.ERROR,
                        lastError = "Unable to start Tor service: ${err.message}"
                    )
                }
            }

            if (targetMode == TorTransportMode.AUTOMATIC && effectiveMode == TorTransportMode.DIRECT) {
                armAutomaticSnowflakeFallback()
            }
        }
    }

    fun restartWithTransport(mode: TorTransportMode) {
        scope.launch {
            settingsStore.setTransportMode(mode)
            startTor(overrideTransport = mode)
        }
    }

    fun stopTor() {
        scope.launch {
            userRequestedStop = true
            autoFallbackJob?.cancel()
            reconnectJob?.cancel()
            stopTorInternal(keepStopFlag = true)
            _state.update {
                it.copy(
                    status = TorStatus.STOPPED,
                    bootstrapPercent = 0,
                    bootstrapSummary = "Tor stopped — Proton network blocked",
                    socksPort = null,
                    httpTunnelPort = null,
                    circuitEstablished = false,
                    circuitCount = 0,
                    circuitPaths = emptyList()
                )
            }
            TorGuardForegroundService.stop(context)
        }
    }

    fun reconnectNow() {
        scope.launch {
            _state.update {
                it.copy(
                    status = TorStatus.RECONNECTING,
                    reconnectionAttempts = it.reconnectionAttempts + 1,
                    lastError = null
                )
            }
            startTor()
        }
    }

    fun requestNewIdentity(): Boolean {
        val control = torService?.torControlConnection ?: return false
        return runCatching {
            control.signal("NEWNYM")
            appendEvent("Requested new Tor identity (NEWNYM)")
            _state.update { it.copy(observedExitIp = null) }
            true
        }.getOrElse { err ->
            appendEvent("NEWNYM failed: ${err.message}")
            false
        }
    }

    fun recordBlockedDirectRequest(reason: String) {
        _state.update {
            it.copy(blockedDirectRequestsCount = it.blockedDirectRequestsCount + 1)
        }
        appendEvent("Fail-closed blocked request: $reason")
    }

    fun recordTorDnsQuery() {
        _state.update {
            it.copy(torRoutedDnsQueriesCount = it.torRoutedDnsQueriesCount + 1)
        }
    }

    fun recordBlockedSystemDnsLeak(host: String) {
        _state.update {
            it.copy(blockedSystemDnsLeakCount = it.blockedSystemDnsLeakCount + 1)
        }
        appendEvent("Blocked direct DNS lookup for $host")
    }

    fun updateObservedExitIp(ip: String?, checking: Boolean, error: String? = null) {
        _state.update {
            it.copy(
                observedExitIp = ip ?: it.observedExitIp,
                isCheckingExitIp = checking,
                lastError = error ?: it.lastError
            )
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setTestSnapshotForUnitTest(snapshot: TorDiagnosticsSnapshot) {
        _state.value = snapshot
    }

    private suspend fun stopTorInternal(keepStopFlag: Boolean) {
        monitorJob?.cancel()
        autoFallbackJob?.cancel()
        if (isBound) {
            runCatching { context.unbindService(serviceConnection) }
            isBound = false
        }
        runCatching { context.stopService(Intent(context, TorService::class.java)) }
        torService = null
        ptManager.stopAll()
        currentActivePorts = null
        userRequestedStop = keepStopFlag
        delay(250)
    }

    private fun armAutomaticSnowflakeFallback() {
        autoFallbackJob?.cancel()
        autoFallbackJob = scope.launch {
            delay(28_000)
            val snap = _state.value
            if (!userRequestedStop &&
                snap.configuredTransport == TorTransportMode.AUTOMATIC &&
                snap.activeTransport == TorTransportMode.DIRECT &&
                snap.status != TorStatus.CONNECTED &&
                snap.networkAvailable
            ) {
                appendEvent("Direct Tor stalled at ${snap.bootstrapPercent}% — escalating to Snowflake bridge")
                startTor(overrideTransport = TorTransportMode.SNOWFLAKE)
            }
        }
    }

    private fun scheduleReconnect(reason: String) {
        if (userRequestedStop) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            appendEvent("Scheduling reconnect: $reason")
            _state.update {
                it.copy(
                    status = TorStatus.RECONNECTING,
                    reconnectionAttempts = it.reconnectionAttempts + 1,
                    circuitEstablished = false
                )
            }
            updateForegroundNotification()
            delay(2_500)
            if (!userRequestedStop) {
                startTor()
            }
        }
    }

    private fun handleTorBroadcastStatus(status: String) {
        when (status) {
            TorService.STATUS_STARTING -> {
                _state.update {
                    if (it.status == TorStatus.CONNECTED) it
                    else it.copy(status = TorStatus.BOOTSTRAPPING)
                }
            }
            TorService.STATUS_ON -> {
                refreshPortsAndControl()
            }
            TorService.STATUS_STOPPING,
            TorService.STATUS_OFF -> {
                _state.update {
                    it.copy(
                        status = if (userRequestedStop) TorStatus.STOPPED else TorStatus.DISCONNECTED,
                        circuitEstablished = false,
                        socksPort = null,
                        httpTunnelPort = null
                    )
                }
            }
        }
        updateForegroundNotification()
    }

    private fun startControlMonitor() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (isActive && !userRequestedStop) {
                refreshPortsAndControl()
                delay(1_200)
            }
        }
    }

    private fun refreshPortsAndControl() {
        val svc = torService ?: return
        val control = runCatching { svc.torControlConnection }.getOrNull() ?: return

        val phase = runCatching { control.getInfo("status/bootstrap-phase") }.getOrNull()
        val circuitFlag = runCatching { control.getInfo("status/circuit-established") }.getOrNull()
        val circuitStatusRaw = runCatching { control.getInfo("circuit-status") }.getOrNull()

        val socks = runCatching { svc.socksPort }.getOrDefault(0).takeIf { it > 0 }
            ?: parseListenerPort(runCatching { control.getInfo("net/listeners/socks") }.getOrNull())
        val httpTunnel = runCatching { svc.httpTunnelPort }.getOrDefault(0).takeIf { it > 0 }
            ?: parseListenerPort(runCatching { control.getInfo("net/listeners/httptunnel") }.getOrNull())

        val progress = parseBootstrapProgress(phase)
        val summary = parseBootstrapSummary(phase) ?: _state.value.bootstrapSummary
        val isBuilt = circuitFlag?.trim() == "1" || progress >= 100
        val parsedCircuits = parseBuiltCircuits(circuitStatusRaw)

        val wasConnected = _state.value.status == TorStatus.CONNECTED
        val nowConnected = isBuilt && socks != null && httpTunnel != null && _state.value.networkAvailable

        _state.update { prev ->
            prev.copy(
                status = when {
                    userRequestedStop -> TorStatus.STOPPED
                    !prev.networkAvailable -> TorStatus.DISCONNECTED
                    nowConnected -> TorStatus.CONNECTED
                    prev.status == TorStatus.ERROR -> TorStatus.ERROR
                    else -> TorStatus.BOOTSTRAPPING
                },
                bootstrapPercent = if (nowConnected) 100 else progress.coerceAtLeast(prev.bootstrapPercent),
                bootstrapSummary = summary,
                socksPort = socks,
                httpTunnelPort = httpTunnel,
                circuitEstablished = isBuilt,
                circuitCount = parsedCircuits.size,
                circuitPaths = parsedCircuits,
                lastConnectedEpochMs = if (!wasConnected && nowConnected) {
                    System.currentTimeMillis()
                } else {
                    prev.lastConnectedEpochMs
                },
                lastError = if (nowConnected) null else prev.lastError
            )
        }

        if (!wasConnected && nowConnected) {
            autoFallbackJob?.cancel()
            appendEvent("Tor circuit established (SOCKS5=$socks, HTTP_CONNECT=$httpTunnel)")
            updateForegroundNotification()
        } else if (wasConnected && !nowConnected) {
            appendEvent("Tor circuit interrupted — blocking Proton network calls")
            updateForegroundNotification()
        }
    }

    private fun parseListenerPort(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("127\\.0\\.0\\.1:(\\d+)").find(raw)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun parseBootstrapProgress(phase: String?): Int {
        if (phase.isNullOrBlank()) return 0
        val match = Regex("PROGRESS=(\\d+)").find(phase)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }

    private fun parseBootstrapSummary(phase: String?): String? {
        if (phase.isNullOrBlank()) return null
        val match = Regex("SUMMARY=\"([^\"]+)\"").find(phase)
        return match?.groupValues?.getOrNull(1)
    }

    private fun parseBuiltCircuits(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines()
            .filter { it.contains(" BUILT ") }
            .take(4)
            .map { line ->
                val parts = line.split(" ")
                val id = parts.firstOrNull().orEmpty()
                val hops = parts.getOrNull(2).orEmpty()
                    .split(",")
                    .mapNotNull { hop -> hop.substringAfter("~", hop.substringAfter("$", "")).takeIf { it.isNotBlank() } }
                if (hops.isNotEmpty()) "Circuit #$id: ${hops.joinToString(" -> ")}" else "Circuit #$id: BUILT"
            }
    }

    private fun updateForegroundNotification() {
        val snap = _state.value
        val title = when (snap.status) {
            TorStatus.CONNECTED -> "Connected via Tor (${snap.activeTransport.shortLabel})"
            TorStatus.BOOTSTRAPPING, TorStatus.STARTING -> "Establishing Tor (${snap.bootstrapPercent}%)"
            TorStatus.RECONNECTING -> "Reconnecting Tor…"
            TorStatus.DISCONNECTED -> "Tor Disconnected — Traffic Blocked"
            TorStatus.ERROR -> "Tor Error — Traffic Blocked"
            TorStatus.STOPPED -> "Tor Stopped"
        }
        val body = if (snap.status.allowsProtonTraffic) {
            "Fail-closed Tor routing active • Port ${snap.httpTunnelPort ?: "-"}"
        } else {
            snap.bootstrapSummary
        }
        TorGuardForegroundService.startOrUpdate(context, title, body)
    }

    private fun appendEvent(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = "[$ts] $message"
        _state.update { prev ->
            prev.copy(recentEvents = (listOf(entry) + prev.recentEvents).take(40))
        }
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(TorService.ACTION_STATUS)
            addAction(TorService.ACTION_ERROR)
        }
        ContextCompat.registerReceiver(
            context,
            torStatusReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiversRegistered = true
    }

    private fun registerNetworkObserver() {
        if (networkCallbackRegistered) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
    }

    fun shutdown() {
        if (receiversRegistered) {
            runCatching { context.unregisterReceiver(torStatusReceiver) }
            receiversRegistered = false
        }
        if (networkCallbackRegistered) {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            runCatching { cm?.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        stopTor()
    }
}
