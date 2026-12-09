package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.network.TorExitCheckResult
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorTransportMode
import com.example.tor.TorUserPreferences
import com.example.ui.components.IndependentClientNoticeCard
import com.example.ui.components.TorStatusPill
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.BlockCrimson
import com.example.ui.theme.GuardAmber
import com.example.ui.theme.TorEmerald

/**
 * Screen 10: Verified Privacy & Network Security Dashboard.
 * Displays ONLY real, runtime-verified telemetry (never fabricated or hardcoded guarantees).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyDashboardScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    onOpenDiagnostics: () -> Unit,
    onReconnectTor: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val statusColor = when {
        torSnapshot.status.allowsProtonTraffic -> TorEmerald
        torSnapshot.status.name.contains("BOOT") || torSnapshot.status.name.contains("START") || torSnapshot.status.name.contains("RECON") -> GuardAmber
        else -> BlockCrimson
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy Dashboard") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("privacy_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TorStatusPill(snapshot = torSnapshot, onClick = onOpenDiagnostics) }
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = statusColor)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = torSnapshot.status.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                            Text(
                                text = torSnapshot.routingStatus.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    TelemetryMetricRow("Bootstrap Progress", "${torSnapshot.bootstrapPercent}%")
                    TelemetryMetricRow("Configured Mode", torSnapshot.configuredTransport.displayName)
                    TelemetryMetricRow("Active Transport", torSnapshot.activeTransport.displayName)
                    TelemetryMetricRow("Bridge Usage", if (torSnapshot.bridgeActive) torSnapshot.bridgeSummary else "Not active")
                    TelemetryMetricRow("Fail-Closed Policy", if (torSnapshot.torOnlyEnforced) "Enabled (Zero Direct Fallback)" else "Disabled")
                    TelemetryMetricRow(
                        "Last Connected",
                        torSnapshot.lastConnectedEpochMs?.let { formatTimestamp(it) } ?: "Not yet connected"
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Runtime Leak-Prevention Counters", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    TelemetryMetricRow("Blocked Direct Requests", torSnapshot.blockedDirectRequestsCount.toString())
                    TelemetryMetricRow("Blocked System DNS Lookups", torSnapshot.blockedSystemDnsLeakCount.toString())
                    TelemetryMetricRow("Tor DNSPort Queries", torSnapshot.torRoutedDnsQueriesCount.toString())
                    TelemetryMetricRow("Reconnection Attempts", torSnapshot.reconnectionAttempts.toString())
                    TelemetryMetricRow("Built Circuits", torSnapshot.circuitCount.toString())
                    TelemetryMetricRow("Verified Exit IP", torSnapshot.observedExitIp ?: "Not checked yet")
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("Security Architecture Notes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "• Proton Rust Core (reqwest/hyper) routes over Tor HTTPTunnelPort (${torSnapshot.httpTunnelPort ?: "stopped"}) with Rustls certificate verification and Proton TLS pinning intact.\n" +
                            "• Android OkHttp/WebView components route through Tor SOCKS5 (${torSnapshot.socksPort ?: "stopped"}) or return empty fail-closed responses.\n" +
                            "• System Firebase/FCM push and third-party analytics SDKs are excluded from this build.\n" +
                            "• No pluggable transport makes Tor traffic completely undetectable against all DPI or adversary models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("privacy_open_diagnostics_button")
                ) {
                    Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tor Diagnostics")
                }
                OutlinedButton(
                    onClick = onReconnectTor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("privacy_reconnect_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reconnect")
                }
            }

            IndependentClientNoticeCard()
        }
    }
}

/**
 * Screen 11: Tor Connection Diagnostics, Exit IP Verification & Bridge/Transport Configuration.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorDiagnosticsScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    preferences: TorUserPreferences,
    exitCheckResult: Result<TorExitCheckResult>?,
    onSaveBridgeConfig: (
        mode: TorTransportMode,
        obfs4Bridges: String,
        webTunnelBridges: String,
        snowflakeBridge: String
    ) -> String?,
    onVerifyExitIp: () -> Unit,
    onRequestNewIdentity: () -> Boolean,
    onReconnectTor: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var selectedMode by remember(preferences.transportMode) { mutableStateOf(preferences.transportMode) }
    var obfs4Text by remember(preferences.obfs4Bridges) { mutableStateOf(preferences.obfs4Bridges) }
    var webTunnelText by remember(preferences.webTunnelBridges) { mutableStateOf(preferences.webTunnelBridges) }
    var snowflakeText by remember(preferences.customSnowflakeBridge) { mutableStateOf(preferences.customSnowflakeBridge) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tor Diagnostics & Bridges") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("diagnostics_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TorStatusPill(snapshot = torSnapshot, onClick = {}) }
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Live ControlPort + Exit Check Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text("Circuit & Exit Verification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TelemetryMetricRow("Bootstrap", "${torSnapshot.status.label} (${torSnapshot.bootstrapPercent}%)")
                    TelemetryMetricRow("HTTP CONNECT Port", torSnapshot.httpTunnelPort?.toString() ?: "Not bound")
                    TelemetryMetricRow("SOCKS5 Port", torSnapshot.socksPort?.toString() ?: "Not bound")
                    TelemetryMetricRow("DNSPort", torSnapshot.dnsPort?.toString() ?: "Not bound")

                    if (torSnapshot.circuitPaths.isNotEmpty()) {
                        Text("Active Built Circuits:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        torSnapshot.circuitPaths.forEach { path ->
                            Text(
                                text = path,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    exitCheckResult?.fold(
                        onSuccess = { res ->
                            Surface(
                                color = (if (res.isTor) TorEmerald else BlockCrimson).copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = if (res.isTor) TorEmerald else BlockCrimson
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (res.isTor) "Verified Tor Exit IP: ${res.exitIp}" else "Check returned non-Tor IP: ${res.exitIp}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        },
                        onFailure = { err ->
                            Text(
                                text = "Exit check failed: ${err.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BlockCrimson
                            )
                        }
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onVerifyExitIp,
                            enabled = torSnapshot.status.allowsProtonTraffic && !torSnapshot.isCheckingExitIp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagnostics_verify_exit_ip_button")
                        ) {
                            if (torSnapshot.isCheckingExitIp) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Checking…")
                            } else {
                                Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Verify Exit IP")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = onRequestNewIdentity()
                                actionFeedback = if (ok) "Sent NEWNYM circuit rotation signal." else "Tor control connection unavailable."
                            },
                            enabled = torSnapshot.status.allowsProtonTraffic,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagnostics_newnym_button")
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("New Circuit")
                        }
                    }

                    actionFeedback?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Transport & Bridge Selector Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text("Pluggable Transports & Bridges", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Transports encapsulate Tor traffic to reduce ISP blocking, but do not guarantee undetectability against advanced network inspection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    TorTransportMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = selectedMode == mode,
                                onClick = {
                                    selectedMode = mode
                                    validationError = null
                                },
                                modifier = Modifier.testTag("transport_radio_${mode.name.lowercase()}")
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    if (selectedMode == TorTransportMode.OBFS4) {
                        OutlinedTextField(
                            value = obfs4Text,
                            onValueChange = { obfs4Text = it },
                            label = { Text("obfs4 Bridge Lines (leave blank for built-in defaults)") },
                            minLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diagnostics_obfs4_input")
                        )
                    }

                    if (selectedMode == TorTransportMode.WEBTUNNEL) {
                        OutlinedTextField(
                            value = webTunnelText,
                            onValueChange = { webTunnelText = it },
                            label = { Text("WebTunnel Bridge Lines (webtunnel ... url=https://...)") },
                            minLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diagnostics_webtunnel_input")
                        )
                    }

                    if (selectedMode == TorTransportMode.SNOWFLAKE) {
                        OutlinedTextField(
                            value = snowflakeText,
                            onValueChange = { snowflakeText = it },
                            label = { Text("Custom Snowflake Bridge Line (optional)") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diagnostics_snowflake_input")
                        )
                    }

                    validationError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = BlockCrimson)
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                val err = onSaveBridgeConfig(selectedMode, obfs4Text, webTunnelText, snowflakeText)
                                validationError = err
                                if (err == null) {
                                    actionFeedback = "Restarting Tor with ${selectedMode.displayName}…"
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagnostics_apply_transport_button")
                        ) {
                            Text("Apply & Restart Tor")
                        }
                        OutlinedButton(
                            onClick = onReconnectTor,
                            modifier = Modifier.testTag("diagnostics_reconnect_button")
                        ) {
                            Text("Reconnect")
                        }
                    }
                }
            }

            // Recent Tor Event Log
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text("Live Tor Events", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (torSnapshot.recentEvents.isEmpty()) {
                        Text("No events recorded yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        torSnapshot.recentEvents.take(20).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryMetricRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}
