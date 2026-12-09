package com.example.tor

import android.content.Context
import IPtProxy.IPtProxy
import java.io.File

data class ActiveTransportPorts(
    val transport: TorTransportMode,
    val socksPort: Long,
    val bridgeLines: List<String>
)

class PluggableTransportManager(private val context: Context) {

    private val lock = Any()
    private var lyrebirdRunning = false
    private var snowflakeRunning = false

    private val stateDir: File by lazy {
        File(context.filesDir, "pt_state").apply { mkdirs() }
    }

    fun startForMode(
        mode: TorTransportMode,
        prefs: TorUserPreferences
    ): Result<ActiveTransportPorts?> = synchronized(lock) {
        return runCatching {
            stopAll()
            IPtProxy.setStateLocation(stateDir.absolutePath)

            when (mode) {
                TorTransportMode.DIRECT,
                TorTransportMode.AUTOMATIC -> null

                TorTransportMode.OBFS4 -> {
                    val bridges = TorBridgeDefaults.parseAndValidateBridgeLines(
                        prefs.obfs4Bridges,
                        "obfs4"
                    ).getOrThrow()
                    val port = startLyrebirdAndGetPort { IPtProxy.obfs4Port() }
                    if (port <= 0) {
                        throw IllegalStateException("Failed to start Lyrebird obfs4 transport.")
                    }
                    ActiveTransportPorts(TorTransportMode.OBFS4, port, bridges)
                }

                TorTransportMode.WEBTUNNEL -> {
                    val bridges = TorBridgeDefaults.parseAndValidateBridgeLines(
                        prefs.webTunnelBridges,
                        "webtunnel"
                    ).getOrThrow()
                    val port = startLyrebirdAndGetPort { IPtProxy.webtunnelPort() }
                    if (port <= 0) {
                        throw IllegalStateException("Failed to start Lyrebird WebTunnel transport.")
                    }
                    ActiveTransportPorts(TorTransportMode.WEBTUNNEL, port, bridges)
                }

                TorTransportMode.SNOWFLAKE -> {
                    val custom = prefs.customSnowflakeBridge.trim()
                    val bridges = if (custom.isNotEmpty()) {
                        TorBridgeDefaults.parseAndValidateBridgeLines(custom, "snowflake").getOrThrow()
                    } else {
                        listOf(TorBridgeDefaults.DEFAULT_SNOWFLAKE_BRIDGE_LINE)
                    }
                    val logFile = File(stateDir, "snowflake.log").absolutePath
                    IPtProxy.startSnowflake(
                        TorBridgeDefaults.DEFAULT_SNOWFLAKE_ICE,
                        TorBridgeDefaults.DEFAULT_SNOWFLAKE_URL,
                        TorBridgeDefaults.DEFAULT_SNOWFLAKE_FRONT,
                        "",
                        "",
                        "",
                        logFile,
                        false,
                        false,
                        false,
                        2L
                    )
                    snowflakeRunning = true
                    val port = IPtProxy.snowflakePort()
                    if (port <= 0) {
                        throw IllegalStateException("Failed to start Snowflake pluggable transport.")
                    }
                    ActiveTransportPorts(TorTransportMode.SNOWFLAKE, port, bridges)
                }
            }
        }
    }

    private fun startLyrebirdAndGetPort(portSelector: () -> Long): Long {
        return runCatching {
            IPtProxy.startLyrebird("WARN", false, false, "")
            lyrebirdRunning = true
            portSelector()
        }.getOrDefault(-1L)
    }

    fun stopAll() = synchronized(lock) {
        if (lyrebirdRunning) {
            runCatching { IPtProxy.stopLyrebird() }
            lyrebirdRunning = false
        }
        if (snowflakeRunning) {
            runCatching { IPtProxy.stopSnowflake() }
            snowflakeRunning = false
        }
    }
}
