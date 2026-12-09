package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorStatus
import com.example.tor.TorTransportMode
import com.example.tor.TorUserPreferences
import com.example.ui.AuthSubStep
import com.example.ui.LoginUiState
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.PrivacyDashboardScreen
import com.example.ui.screens.StartupTorGateScreen
import com.example.ui.screens.TorDiagnosticsScreen
import com.example.ui.theme.TorProtonEmailTheme
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorProtonUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `startup tor gate disables Proton auth while bootstrapping and enables when connected`() {
        val snapshotState = androidx.compose.runtime.mutableStateOf(
            TorDiagnosticsSnapshot(
                status = TorStatus.BOOTSTRAPPING,
                bootstrapPercent = 45,
                bootstrapSummary = "Loading relay descriptors"
            )
        )

        composeRule.setContent {
            TorProtonEmailTheme(darkTheme = true) {
                StartupTorGateScreen(
                    snapshot = snapshotState.value,
                    onContinueToLogin = {},
                    onContinueToSignup = {},
                    onReconnectNow = {},
                    onSelectTransport = {},
                    onOpenDiagnostics = {},
                    onOpenPrivacyDashboard = {}
                )
            }
        }

        composeRule.onNodeWithText("45% bootstrapped").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("tor_gate_sign_in_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("tor_gate_register_button").performScrollTo().assertIsNotEnabled()

        snapshotState.value = TorDiagnosticsSnapshot(
            status = TorStatus.CONNECTED,
            bootstrapPercent = 100,
            bootstrapSummary = "Done",
            socksPort = 9050,
            httpTunnelPort = 8118,
            dnsPort = 5453,
            circuitEstablished = true,
            activeTransport = TorTransportMode.SNOWFLAKE
        )

        composeRule.onNodeWithTag("tor_gate_sign_in_button").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("tor_gate_register_button").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `login screen blocks credentials submission and displays fail closed banner when Tor disconnects`() {
        composeRule.setContent {
            TorProtonEmailTheme(darkTheme = true) {
                LoginScreen(
                    torSnapshot = TorDiagnosticsSnapshot(
                        status = TorStatus.DISCONNECTED,
                        lastError = "Network lost"
                    ),
                    loginState = LoginUiState(subStep = AuthSubStep.CREDENTIALS),
                    onLogin = { _, _ -> },
                    onSubmitTotp = {},
                    onSubmitMailboxPassword = {},
                    onResetStep = {},
                    onNavigateToRegister = {},
                    onOpenDiagnostics = {},
                    onReconnectTor = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("tor_fail_closed_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `privacy dashboard displays real fail closed telemetry counters`() {
        composeRule.setContent {
            TorProtonEmailTheme(darkTheme = true) {
                PrivacyDashboardScreen(
                    torSnapshot = TorDiagnosticsSnapshot(
                        status = TorStatus.CONNECTED,
                        bootstrapPercent = 100,
                        socksPort = 9050,
                        httpTunnelPort = 8118,
                        blockedDirectRequestsCount = 7,
                        blockedSystemDnsLeakCount = 3,
                        torRoutedDnsQueriesCount = 19,
                        observedExitIp = "185.220.101.4"
                    ),
                    onOpenDiagnostics = {},
                    onReconnectTor = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("7").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("19").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("185.220.101.4").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `tor diagnostics validates webtunnel bridge input before restarting`() {
        var returnedValidationError: String? = null
        composeRule.setContent {
            TorProtonEmailTheme(darkTheme = true) {
                TorDiagnosticsScreen(
                    torSnapshot = TorDiagnosticsSnapshot(status = TorStatus.CONNECTED, httpTunnelPort = 8118, socksPort = 9050),
                    preferences = TorUserPreferences(transportMode = TorTransportMode.WEBTUNNEL, webTunnelBridges = ""),
                    exitCheckResult = null,
                    onSaveBridgeConfig = { _, _, webTunnel, _ ->
                        val msg = if (webTunnel.isBlank()) "Enter valid WebTunnel bridge lines." else null
                        returnedValidationError = msg
                        msg
                    },
                    onVerifyExitIp = {},
                    onRequestNewIdentity = { true },
                    onReconnectTor = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("diagnostics_apply_transport_button").performScrollTo().performClick()
        assertNotNull(returnedValidationError)
        composeRule.onNodeWithText("Enter valid WebTunnel bridge lines.").performScrollTo().assertIsDisplayed()
    }
}
