package com.example.tor

enum class TorStatus(val label: String, val allowsProtonTraffic: Boolean) {
    STOPPED("Stopped", false),
    STARTING("Starting Tor", false),
    BOOTSTRAPPING("Bootstrapping", false),
    CONNECTED("Connected via Tor", true),
    RECONNECTING("Reconnecting", false),
    DISCONNECTED("Disconnected", false),
    ERROR("Connection Error", false)
}

enum class NetworkRoutingStatus(val label: String) {
    FAIL_CLOSED_BLOCKED("Tor not ready; network coverage unverified"),
    TOR_TUNNEL_ACTIVE("Tor proxy available; network coverage unverified")
}

data class TorDiagnosticsSnapshot(
    val status: TorStatus = TorStatus.STOPPED,
    val bootstrapPercent: Int = 0,
    val bootstrapSummary: String = "Tor service not started",
    val configuredTransport: TorTransportMode = TorTransportMode.AUTOMATIC,
    val activeTransport: TorTransportMode = TorTransportMode.DIRECT,
    val bridgeActive: Boolean = false,
    val bridgeSummary: String = "None (Direct Tor Relays)",
    val socksPort: Int? = null,
    val httpTunnelPort: Int? = null,
    val dnsPort: Int? = null,
    val circuitEstablished: Boolean = false,
    val circuitCount: Int = 0,
    val circuitPaths: List<String> = emptyList(),
    val torOnlyEnforced: Boolean = false,
    val networkAvailable: Boolean = true,
    val blockedDirectRequestsCount: Int = 0,
    val torRoutedDnsQueriesCount: Int = 0,
    val blockedSystemDnsLeakCount: Int = 0,
    val reconnectionAttempts: Int = 0,
    val lastConnectedEpochMs: Long? = null,
    val lastError: String? = null,
    val observedExitIp: String? = null,
    val isCheckingExitIp: Boolean = false,
    val recentEvents: List<String> = emptyList()
) {
    val routingStatus: NetworkRoutingStatus
        get() = if (status.allowsProtonTraffic && httpTunnelPort != null && httpTunnelPort > 0) {
            NetworkRoutingStatus.TOR_TUNNEL_ACTIVE
        } else {
            NetworkRoutingStatus.FAIL_CLOSED_BLOCKED
        }

    val httpProxyUrl: String?
        get() = if (status.allowsProtonTraffic && httpTunnelPort != null && httpTunnelPort > 0) {
            "http://127.0.0.1:$httpTunnelPort"
        } else {
            null
        }
}
