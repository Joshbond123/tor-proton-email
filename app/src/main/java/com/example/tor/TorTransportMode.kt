package com.example.tor

enum class TorTransportMode(
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val usesBridge: Boolean
) {
    AUTOMATIC(
        displayName = "Automatic (Direct + Snowflake fallback)",
        shortLabel = "Automatic",
        description = "Connects directly to the Tor network and automatically escalates to Snowflake bridges if direct relays are blocked.",
        usesBridge = false
    ),
    DIRECT(
        displayName = "Direct Tor Relays",
        shortLabel = "Direct",
        description = "Connects straight to Tor guard relays without pluggable transports. Fastest on uncensored networks.",
        usesBridge = false
    ),
    OBFS4(
        displayName = "obfs4 Bridge (Lyrebird)",
        shortLabel = "obfs4",
        description = "Obfuscates Tor handshake and packet timing via Lyrebird to resist deep packet inspection. Requires valid obfs4 bridge lines.",
        usesBridge = true
    ),
    SNOWFLAKE(
        displayName = "Snowflake (WebRTC)",
        shortLabel = "Snowflake",
        description = "Routes Tor traffic through ephemeral volunteer Snowflake proxies using domain-fronted signaling.",
        usesBridge = true
    ),
    WEBTUNNEL(
        displayName = "WebTunnel (HTTPS Mimicry)",
        shortLabel = "WebTunnel",
        description = "Encapsulates Tor traffic inside TLS/HTTPS-like connections via Lyrebird. Requires valid WebTunnel bridge lines.",
        usesBridge = true
    )
}

object TorBridgeDefaults {
    // Official Tor Project Snowflake bridge configuration (domain-fronted broker + STUN).
    const val DEFAULT_SNOWFLAKE_ICE =
        "stun:stun.l.google.com:19302,stun:stun.antisip.com:3478,stun:stun.bluesip.net:3478,stun:stun.dus.net:3478,stun:stun.epygi.com:3478,stun:stun.sonetel.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.voys.nl:3478"
    const val DEFAULT_SNOWFLAKE_URL = "https://snowflake-broker.torproject.net/"
    const val DEFAULT_SNOWFLAKE_FRONT = "cdn.sstatic.net,www.phpmyadmin.net"
    const val DEFAULT_SNOWFLAKE_BRIDGE_LINE =
        "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 url=https://snowflake-broker.torproject.net/ fronts=cdn.sstatic.net,www.phpmyadmin.net ice=stun:stun.l.google.com:19302,stun:stun.antisip.com:3478,stun:stun.bluesip.net:3478,stun:stun.dus.net:3478,stun:stun.epygi.com:3478,stun:stun.sonetel.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.voys.nl:3478 utls-imitate=hellorandomizedalpn"

    fun parseAndValidateBridgeLines(
        rawInput: String,
        expectedTransport: String
    ): Result<List<String>> {
        val lines = rawInput.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line -> if (line.startsWith("Bridge ", ignoreCase = true)) line.removePrefix("Bridge ").trim() else line }

        if (lines.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    "No $expectedTransport bridge lines configured. Obtain bridge lines from bridges.torproject.org."
                )
            )
        }

        val invalid = lines.firstOrNull { !isValidBridgeLine(it, expectedTransport) }
        if (invalid != null) {
            return Result.failure(
                IllegalArgumentException(
                    "Invalid $expectedTransport bridge format. Expected '$expectedTransport <ip:port> <fingerprint> ...'"
                )
            )
        }
        return Result.success(lines)
    }

    fun isValidBridgeLine(line: String, expectedTransport: String): Boolean {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 3) return false
        if (!parts[0].equals(expectedTransport, ignoreCase = true)) return false
        if (!parts[1].contains(":")) return false
        val fp = parts[2]
        val hexFp = if (fp.startsWith("fingerprint=")) fp.removePrefix("fingerprint=") else fp
        val fingerprintValid = hexFp.length == 40 && hexFp.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        return when (expectedTransport.lowercase()) {
            "obfs4" -> fingerprintValid && line.contains("cert=")
            "webtunnel" -> fingerprintValid && line.contains("url=https://")
            "snowflake" -> fingerprintValid
            else -> fingerprintValid
        }
    }
}
