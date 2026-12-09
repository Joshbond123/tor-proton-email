package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorStatus
import com.example.tor.TorTransportMode
import com.example.ui.components.IndependentClientNoticeCard
import com.example.ui.components.TorStatusPill
import com.example.ui.theme.BlockCrimson
import com.example.ui.theme.GuardAmber
import com.example.ui.theme.TorEmerald

/**
 * Screens 1 & 2: Startup Screen & Embedded Tor Connection Gate.
 * Authentication and email operations remain strictly locked until Tor reaches 100% CONNECTED.
 */
@Composable
fun StartupTorGateScreen(
    snapshot: TorDiagnosticsSnapshot,
    onContinueToLogin: () -> Unit,
    onContinueToSignup: () -> Unit,
    onReconnectNow: () -> Unit,
    onSelectTransport: (TorTransportMode) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenPrivacyDashboard: () -> Unit
) {
    val isReady = snapshot.status.allowsProtonTraffic
    val isError = snapshot.status == TorStatus.ERROR || snapshot.status == TorStatus.DISCONNECTED || snapshot.status == TorStatus.STOPPED
    val statusColor = when {
        isReady -> TorEmerald
        isError -> BlockCrimson
        else -> GuardAmber
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = "Tor Proton Email logo",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Tor Proton Email",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Embedded Tor Onion-Routed Client",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TorStatusPill(snapshot = snapshot, onClick = onOpenDiagnostics)
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tor_bootstrap_card")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isReady) Icons.Filled.CheckCircle else Icons.Filled.Lock,
                                contentDescription = "Tor Circuit Status",
                                tint = statusColor,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = snapshot.status.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = statusColor
                                )
                                Text(
                                    text = snapshot.routingStatus.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { (snapshot.bootstrapPercent / 100f).coerceIn(0f, 1f) },
                            color = statusColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .testTag("tor_bootstrap_progress")
                        )

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${snapshot.bootstrapPercent}% bootstrapped",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "Transport: ${snapshot.activeTransport.shortLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = snapshot.lastError ?: snapshot.bootstrapSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) BlockCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                GateTelemetryRow("Local HTTP CONNECT Tunnel", snapshot.httpTunnelPort?.let { "127.0.0.1:$it" } ?: "Locked")
                                GateTelemetryRow("Local SOCKS5 Proxy", snapshot.socksPort?.let { "127.0.0.1:$it" } ?: "Locked")
                                GateTelemetryRow("Tor DNS Port", snapshot.dnsPort?.let { "127.0.0.1:$it (UDP)" } ?: "Locked")
                                GateTelemetryRow("Bridge / Pluggable Transport", snapshot.bridgeSummary)
                                GateTelemetryRow("Fail-Closed Enforcement", if (snapshot.torOnlyEnforced) "Active (No Direct Fallback)" else "Inactive")
                            }
                        }

                        if (!isReady) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = onReconnectNow,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tor_gate_reconnect_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Retry / Reconnect")
                                }
                                OutlinedButton(
                                    onClick = { onSelectTransport(TorTransportMode.SNOWFLAKE) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tor_gate_snowflake_button")
                                ) {
                                    Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Use Snowflake")
                                }
                            }
                        }
                    }
                }

                // Proton Sign-in & Registration strictly gated until Tor reaches 100%
                Button(
                    onClick = onContinueToLogin,
                    enabled = isReady,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("tor_gate_sign_in_button")
                ) {
                    Text(
                        if (isReady) "Sign In to Proton Account via Tor"
                        else "Sign In Locked Until Tor Connects"
                    )
                }

                OutlinedButton(
                    onClick = onContinueToSignup,
                    enabled = isReady,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("tor_gate_register_button")
                ) {
                    Text(
                        if (isReady) "Create Proton Account via Tor"
                        else "Registration Locked Until Tor Connects"
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tor_gate_diagnostics_button")
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bridges & Diagnostics")
                    }
                    OutlinedButton(
                        onClick = onOpenPrivacyDashboard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tor_gate_privacy_button")
                    ) {
                        Icon(Icons.Filled.PrivacyTip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Privacy Dashboard")
                    }
                }

                IndependentClientNoticeCard()
            }
        }
    }
}

@Composable
private fun GateTelemetryRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
