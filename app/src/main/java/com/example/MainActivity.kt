package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.proton.ProtonGateState
import com.example.tor.ThemePreference
import com.example.ui.AppViewModel
import com.example.ui.screens.ComposeScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.EmailReaderScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.PrivacyDashboardScreen
import com.example.ui.screens.RegisterScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StartupTorGateScreen
import com.example.ui.screens.TorDiagnosticsScreen
import com.example.ui.screens.TorHumanVerificationDialog
import com.example.ui.theme.TorProtonEmailTheme
import uniffi.mail_uniffi.DraftCreateMode

object Routes {
    const val TOR_GATE = "tor_gate"
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val INBOX = "inbox"
    const val READER = "reader"
    const val COMPOSE = "compose"
    const val SEARCH = "search"
    const val CONTACTS = "contacts"
    const val SETTINGS = "settings"
    const val PRIVACY_DASHBOARD = "privacy_dashboard"
    const val TOR_DIAGNOSTICS = "tor_diagnostics"
}

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels {
        AppViewModel.Factory(application as TorProtonApplication)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (preferences.themePreference) {
                ThemePreference.DARK -> true
                ThemePreference.LIGHT -> false
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
            }

            TorProtonEmailTheme(darkTheme = darkTheme) {
                TorProtonRootApp(
                    activity = this,
                    viewModel = viewModel
                )
            }
        }
    }
}

@Composable
private fun TorProtonRootApp(
    activity: ComponentActivity,
    viewModel: AppViewModel
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val torState by viewModel.torState.collectAsStateWithLifecycle()
    val gateState by viewModel.gateState.collectAsStateWithLifecycle()
    val pendingChallenge by viewModel.pendingChallenge.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val isMailboxLoading by viewModel.isMailboxLoading.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoading.collectAsStateWithLifecycle()
    val loginState by viewModel.loginState.collectAsStateWithLifecycle()
    val signupState by viewModel.signupState.collectAsStateWithLifecycle()
    val mailboxState by viewModel.mailboxState.collectAsStateWithLifecycle()
    val readerState by viewModel.readerState.collectAsStateWithLifecycle()
    val composeState by viewModel.composeState.collectAsStateWithLifecycle()
    val searchContactsState by viewModel.searchContactsState.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val exitCheckResult by viewModel.exitCheckResult.collectAsStateWithLifecycle()

    // Request POST_NOTIFICATIONS on Android 13+ for the Tor Guard persistent status notification
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Automatic navigation into Inbox once authenticated AND Tor is ready
    LaunchedEffect(gateState) {
        if (gateState is ProtonGateState.Authenticated) {
            val currentRoute = navController.currentDestination?.route.orEmpty()
            if (currentRoute == Routes.TOR_GATE || currentRoute == Routes.LOGIN || currentRoute == Routes.REGISTER) {
                navController.navigate(Routes.INBOX) {
                    popUpTo(Routes.TOR_GATE) { inclusive = true }
                }
            }
        }
    }

    // Undo Send Snackbar
    LaunchedEffect(composeState.sentUndoMessageId) {
        if (composeState.sentUndoMessageId != null) {
            val res = snackbarHostState.showSnackbar(
                message = "Encrypted email sent via Tor",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long
            )
            if (res == SnackbarResult.ActionPerformed) {
                viewModel.undoLastSend()
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { rootPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(rootPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.TOR_GATE
            ) {
                composable(Routes.TOR_GATE) {
                    StartupTorGateScreen(
                        snapshot = torState,
                        onContinueToLogin = { navController.navigate(Routes.LOGIN) },
                        onContinueToSignup = { navController.navigate(Routes.REGISTER) },
                        onReconnectNow = { viewModel.reconnectTorNow() },
                        onSelectTransport = { mode -> viewModel.selectTransportAndReconnect(mode) },
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onOpenPrivacyDashboard = { navController.navigate(Routes.PRIVACY_DASHBOARD) }
                    )
                }

                composable(Routes.LOGIN) {
                    LoginScreen(
                        torSnapshot = torState,
                        loginState = loginState,
                        onLogin = viewModel::loginWithCredentials,
                        onSubmitTotp = viewModel::submitTotpCode,
                        onSubmitMailboxPassword = viewModel::submitMailboxPassword,
                        onResetStep = viewModel::resetLoginStep,
                        onNavigateToRegister = { navController.navigate(Routes.REGISTER) },
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.REGISTER) {
                    RegisterScreen(
                        torSnapshot = torState,
                        signupState = signupState,
                        onInitSignup = viewModel::initializeSignup,
                        onSelectDomain = viewModel::selectSignupDomain,
                        onSubmitUsername = viewModel::submitSignupUsername,
                        onSubmitPassword = viewModel::submitSignupPassword,
                        onSubmitRecoveryAndCreate = viewModel::submitSignupRecoveryAndCreate,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.INBOX) {
                    val accountEmail = (gateState as? ProtonGateState.Authenticated)?.email
                        ?: (gateState as? ProtonGateState.BlockedTorDisconnected)?.email
                        ?: "Proton Account"
                    InboxScreen(
                        accountEmail = accountEmail,
                        torSnapshot = torState,
                        mailboxState = mailboxState,
                        conversations = conversations,
                        isLoading = isMailboxLoading,
                        onSelectFolder = viewModel::openFolder,
                        onToggleUnreadOnly = viewModel::toggleUnreadFilter,
                        onRefresh = viewModel::refreshMailbox,
                        onLoadMore = viewModel::loadMoreConversations,
                        onOpenConversation = { id ->
                            viewModel.openConversation(id)
                            navController.navigate(Routes.READER)
                        },
                        onToggleStar = viewModel::toggleConversationStar,
                        onToggleRead = viewModel::toggleConversationRead,
                        onComposeNew = {
                            viewModel.startCompose(DraftCreateMode.Empty)
                            navController.navigate(Routes.COMPOSE)
                        },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenContacts = { navController.navigate(Routes.CONTACTS) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenPrivacyDashboard = { navController.navigate(Routes.PRIVACY_DASHBOARD) },
                        onOpenTorDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onReconnectTor = viewModel::reconnectTorNow
                    )
                }

                composable(Routes.READER) {
                    EmailReaderScreen(
                        torSnapshot = torState,
                        readerState = readerState,
                        onBack = { navController.popBackStack() },
                        onToggleStar = { id, _ ->
                            readerState.thread?.conversation?.let { conv ->
                                if (conv.id == id) viewModel.toggleConversationStar(conv)
                            }
                        },
                        onMoveConversation = { id, dest ->
                            viewModel.moveConversation(id, dest) {
                                navController.popBackStack()
                            }
                        },
                        onReply = { msgId ->
                            viewModel.startCompose(DraftCreateMode.Reply(msgId), "Reply")
                            navController.navigate(Routes.COMPOSE)
                        },
                        onReplyAll = { msgId ->
                            viewModel.startCompose(DraftCreateMode.ReplyAll(msgId), "Reply All")
                            navController.navigate(Routes.COMPOSE)
                        },
                        onForward = { msgId ->
                            viewModel.startCompose(DraftCreateMode.Forward(msgId), "Forward")
                            navController.navigate(Routes.COMPOSE)
                        },
                        onEnableRemoteImages = viewModel::enableRemoteImagesForMessage,
                        onLoadProxiedImage = viewModel::loadSafeProxiedImage,
                        onDownloadAttachment = viewModel::prepareAttachmentDownload,
                        onSaveDownloadedAttachmentUri = viewModel::savePendingAttachmentToUri,
                        onClearPendingAttachment = viewModel::clearPendingAttachment,
                        onReconnectTor = viewModel::reconnectTorNow,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) }
                    )
                }

                composable(Routes.COMPOSE) {
                    ComposeScreen(
                        torSnapshot = torState,
                        composeState = composeState,
                        onChangeSender = viewModel::changeComposeSender,
                        onUpdateFields = viewModel::updateComposeFields,
                        onAttachUri = viewModel::attachFileToDraft,
                        onRemoveAttachment = viewModel::removeAttachmentFromDraft,
                        onSaveDraft = viewModel::saveDraft,
                        onSend = {
                            viewModel.sendDraft {
                                navController.popBackStack()
                            }
                        },
                        onDiscard = {
                            viewModel.discardActiveDraft {
                                navController.popBackStack()
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) }
                    )
                }

                composable(Routes.SEARCH) {
                    SearchScreen(
                        torSnapshot = torState,
                        searchState = searchContactsState,
                        results = searchResults,
                        isLoading = isSearchLoading,
                        onRunSearch = viewModel::runSearch,
                        onOpenConversation = { id ->
                            viewModel.openConversation(id)
                            navController.navigate(Routes.READER)
                        },
                        onBack = { navController.popBackStack() },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) }
                    )
                }

                composable(Routes.CONTACTS) {
                    ContactsScreen(
                        torSnapshot = torState,
                        contactsState = searchContactsState,
                        onLoadContacts = viewModel::loadContacts,
                        onComposeToContact = { email ->
                            viewModel.startCompose(DraftCreateMode.Empty, "New Encrypted Message", prefillTo = email)
                            navController.navigate(Routes.COMPOSE)
                        },
                        onBack = { navController.popBackStack() },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) }
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        torSnapshot = torState,
                        preferences = preferences,
                        settingsState = settingsState,
                        onLoadProfile = viewModel::loadSettingsProfile,
                        onUpdateTheme = viewModel::updateThemePreference,
                        onUpdateBlockRemoteImages = viewModel::updateBlockRemoteImages,
                        onSaveSignature = viewModel::saveMobileSignature,
                        onChangePassword = viewModel::changePassword,
                        onOpenPrivacyDashboard = { navController.navigate(Routes.PRIVACY_DASHBOARD) },
                        onOpenTorDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onLogout = {
                            viewModel.logout {
                                navController.navigate(Routes.TOR_GATE) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.PRIVACY_DASHBOARD) {
                    PrivacyDashboardScreen(
                        torSnapshot = torState,
                        onOpenDiagnostics = { navController.navigate(Routes.TOR_DIAGNOSTICS) },
                        onReconnectTor = viewModel::reconnectTorNow,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(Routes.TOR_DIAGNOSTICS) {
                    TorDiagnosticsScreen(
                        torSnapshot = torState,
                        preferences = preferences,
                        exitCheckResult = exitCheckResult,
                        onSaveBridgeConfig = viewModel::saveBridgeConfiguration,
                        onVerifyExitIp = viewModel::verifyTorExitIp,
                        onRequestNewIdentity = viewModel::requestNewTorIdentity,
                        onReconnectTor = viewModel::reconnectTorNow,
                        onBack = { navController.popBackStack() }
                    )
                }
            }

            pendingChallenge?.let { challenge ->
                TorHumanVerificationDialog(
                    challenge = challenge,
                    torState = torState,
                    proxyUrl = remember { viewModel.webViewProxyUrl() },
                    onTokenSubmitted = viewModel::submitHumanVerificationToken,
                    onCancel = viewModel::cancelHumanVerification
                )
            }
        }
    }
}
