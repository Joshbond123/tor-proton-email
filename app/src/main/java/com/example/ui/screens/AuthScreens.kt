package com.example.ui.screens

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.style.TextAlign
import com.example.network.TorWebViewProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.proton.PendingHumanVerification
import com.example.tor.TorDiagnosticsSnapshot
import com.example.ui.AuthSubStep
import com.example.ui.LoginUiState
import com.example.ui.SignupUiState
import com.example.ui.components.IndependentClientNoticeCard
import com.example.ui.components.TorFailClosedBanner
import com.example.ui.components.TorStatusPill
import uniffi.mail_account_uniffi.SimpleSignupState
import java.io.ByteArrayInputStream

/**
 * Screen 3: Proton Login Screen (SRP Auth, TOTP 2FA, Two-Password Mailbox Password, Recovery guidance).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    loginState: LoginUiState,
    onLogin: (String, String) -> Unit,
    onSubmitTotp: (String) -> Unit,
    onSubmitMailboxPassword: (String) -> Unit,
    onResetStep: () -> Unit,
    onNavigateToRegister: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onReconnectTor: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var totpCode by remember { mutableStateOf("") }
    var mailboxPassword by remember { mutableStateOf("") }
    var showRecoveryInfo by remember { mutableStateOf(false) }

    val torReady = torSnapshot.status.allowsProtonTraffic

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Proton Sign In") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("login_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TorStatusPill(
                        snapshot = torSnapshot,
                        onClick = onOpenDiagnostics,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            )
        }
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
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                TorFailClosedBanner(
                    snapshot = torSnapshot,
                    onReconnect = onReconnectTor,
                    onOpenDiagnostics = onOpenDiagnostics
                )

                when (loginState.subStep) {
                    AuthSubStep.CREDENTIALS -> {
                        Text(
                            text = "Sign in using Proton SRP authentication exclusively over Tor.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Proton Username or Email") },
                            singleLine = true,
                            enabled = torReady && !loginState.isLoading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_username_input")
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            singleLine = true,
                            enabled = torReady && !loginState.isLoading,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("login_toggle_password_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = "Toggle password visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_password_input")
                        )

                        loginState.errorMessage?.let { err ->
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = err,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Button(
                            onClick = { onLogin(username, password) },
                            enabled = torReady && !loginState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("login_submit_button")
                        ) {
                            if (loginState.isLoading) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Authenticating via Tor…")
                            } else {
                                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (torReady) "Sign In via Tor" else "Blocked — Tor Offline")
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = { showRecoveryInfo = true },
                                modifier = Modifier.testTag("login_recovery_help_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Account Recovery")
                            }
                            TextButton(
                                onClick = onNavigateToRegister,
                                enabled = torReady,
                                modifier = Modifier.testTag("login_go_register_button")
                            ) {
                                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create Account")
                            }
                        }
                    }

                    AuthSubStep.TOTP_2FA -> {
                        Text(
                            text = "Two-Factor Authentication Required",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Enter the 6-digit verification code from your authenticator app.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = totpCode,
                            onValueChange = { totpCode = it },
                            label = { Text("6-Digit Authenticator Code") },
                            singleLine = true,
                            enabled = torReady && !loginState.isLoading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_totp_input")
                        )
                        loginState.errorMessage?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = { onSubmitTotp(totpCode) },
                            enabled = torReady && !loginState.isLoading && totpCode.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("login_totp_submit_button")
                        ) {
                            Text("Verify 2FA Code")
                        }
                        TextButton(onClick = onResetStep) {
                            Text("Use a different account")
                        }
                    }

                    AuthSubStep.MAILBOX_PASSWORD -> {
                        Text(
                            text = "Second Mailbox Password Required",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "This Proton account uses two-password mode. Enter your mailbox decryption password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = mailboxPassword,
                            onValueChange = { mailboxPassword = it },
                            label = { Text("Mailbox Password") },
                            singleLine = true,
                            enabled = torReady && !loginState.isLoading,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_mailbox_password_input")
                        )
                        loginState.errorMessage?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = { onSubmitMailboxPassword(mailboxPassword) },
                            enabled = torReady && !loginState.isLoading && mailboxPassword.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("login_mailbox_password_submit_button")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Unlock Encrypted Mailbox")
                        }
                        TextButton(onClick = onResetStep) {
                            Text("Cancel")
                        }
                    }
                }

                IndependentClientNoticeCard()
            }
        }
    }

    if (showRecoveryInfo) {
        AlertDialog(
            onDismissRequest = { showRecoveryInfo = false },
            title = { Text("Proton Account Recovery") },
            text = {
                Text(
                    "To preserve Tor-only routing and end-to-end key recovery security, use Proton's official recovery portal inside Tor Browser or a Tor-routed session at:\n\nhttps://account.proton.me/reset-password\n\nDirect unproxied browser launches are intentionally disabled so your IP is never exposed."
                )
            },
            confirmButton = {
                TextButton(onClick = { showRecoveryInfo = false }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * Screen 4: Proton Account Registration Screen over Tor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    signupState: SignupUiState,
    onInitSignup: () -> Unit,
    onSelectDomain: (String) -> Unit,
    onSubmitUsername: (String) -> Unit,
    onSubmitPassword: (String, String) -> Unit,
    onSubmitRecoveryAndCreate: (String?) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onReconnectTor: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        if (signupState.availableDomains.isEmpty()) {
            onInitSignup()
        }
    }

    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var recoveryEmailInput by remember { mutableStateOf("") }
    var domainMenuExpanded by remember { mutableStateOf(false) }

    val torReady = torSnapshot.status.allowsProtonTraffic

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create Proton Account") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("register_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TorStatusPill(
                        snapshot = torSnapshot,
                        onClick = onOpenDiagnostics,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            )
        }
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
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                TorFailClosedBanner(
                    snapshot = torSnapshot,
                    onReconnect = onReconnectTor,
                    onOpenDiagnostics = onOpenDiagnostics
                )

                Text(
                    text = "Proton may present a Tor-routed Human Verification challenge (CAPTCHA or email) during registration.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (signupState.step) {
                    SimpleSignupState.WANT_USERNAME, SimpleSignupState.INVALID -> {
                        Text(
                            text = "Step 1 of 3 — Choose Username & Domain",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = it },
                                label = { Text("Username") },
                                singleLine = true,
                                enabled = torReady && !signupState.isLoading,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("register_username_input")
                            )
                            Box {
                                OutlinedButton(
                                    onClick = { domainMenuExpanded = true },
                                    enabled = torReady && !signupState.isLoading,
                                    modifier = Modifier.testTag("register_domain_button")
                                ) {
                                    Text("@${signupState.selectedDomain}")
                                }
                                DropdownMenu(
                                    expanded = domainMenuExpanded,
                                    onDismissRequest = { domainMenuExpanded = false }
                                ) {
                                    signupState.availableDomains.forEach { dom ->
                                        DropdownMenuItem(
                                            text = { Text("@$dom") },
                                            onClick = {
                                                onSelectDomain(dom)
                                                domainMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        signupState.errorMessage?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }

                        Button(
                            onClick = { onSubmitUsername(usernameInput) },
                            enabled = torReady && !signupState.isLoading && usernameInput.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("register_username_submit_button")
                        ) {
                            Text(if (signupState.isLoading) "Checking availability via Tor…" else "Continue")
                        }
                    }

                    SimpleSignupState.WANT_PASSWORD -> {
                        Text(
                            text = "Step 2 of 3 — Set Encryption Password",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("Password (min 8 characters)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            enabled = torReady && !signupState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("register_password_input")
                        )
                        OutlinedTextField(
                            value = confirmPasswordInput,
                            onValueChange = { confirmPasswordInput = it },
                            label = { Text("Confirm Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            enabled = torReady && !signupState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("register_confirm_password_input")
                        )
                        signupState.errorMessage?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = { onSubmitPassword(passwordInput, confirmPasswordInput) },
                            enabled = torReady && !signupState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("register_password_submit_button")
                        ) {
                            Text(if (signupState.isLoading) "Validating via Tor…" else "Set Password")
                        }
                    }

                    SimpleSignupState.WANT_RECOVERY, SimpleSignupState.WANT_CREATE -> {
                        Text(
                            text = "Step 3 of 3 — Recovery & Account Creation",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = recoveryEmailInput,
                            onValueChange = { recoveryEmailInput = it },
                            label = { Text("Recovery Email (Optional)") },
                            singleLine = true,
                            enabled = torReady && !signupState.isLoading,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("register_recovery_input")
                        )
                        signupState.errorMessage?.let { err ->
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = { onSubmitRecoveryAndCreate(recoveryEmailInput.ifBlank { null }) },
                            enabled = torReady && !signupState.isLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("register_create_account_button")
                        ) {
                            Text(if (signupState.isLoading) "Creating Account via Tor…" else "Create Proton Account")
                        }
                    }

                    SimpleSignupState.COMPLETE -> {
                        Text(
                            text = "Account created and signed in via Tor.",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tor-routed Human Verification WebView modal.
 *
 * Every request the WebView performs — any method, redirects, cookies, XHR —
 * is routed through the app's fail-closed local Tor proxy bridge via
 * [TorWebViewProxy] (AndroidX WebKit ProxyController / PROXY_OVERRIDE).
 * Requests are never rebuilt, so POST bodies cannot be lost and cookies flow
 * natively through WebView's own jar. If the WebView provider does not
 * support proxy overrides, the bridge is missing, or Tor is not connected,
 * the challenge page is not loaded at all (fail closed) — verification
 * traffic must never bypass Tor.
 *
 * Completion follows Proton's official client contract: the verification page
 * calls `AndroidInterface.dispatch(json)` with HV3 messages; a
 * HUMAN_VERIFICATION_SUCCESS payload carries the token back to the SDK.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TorHumanVerificationDialog(
    challenge: PendingHumanVerification,
    torState: TorDiagnosticsSnapshot,
    proxyUrl: String?,
    onTokenSubmitted: (token: String, tokenType: String) -> Unit,
    onCancel: () -> Unit
) {
    val challengeUrl = remember(challenge) {
        val builder = Uri.parse(challenge.baseUrl).buildUpon()
            .encodedPath("/" + challenge.path.trimStart('/'))
            .appendQueryParameter("token", challenge.verificationToken)
            .appendQueryParameter("methods", challenge.methods.joinToString(","))
        challenge.queryParams.forEach { (k, v) -> builder.appendQueryParameter(k, v) }
        builder.build().toString()
    }

    val torReady by rememberUpdatedState(torState.status.allowsProtonTraffic)
    val proxySupported = remember { TorWebViewProxy.isSupported() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var blockReason by remember { mutableStateOf<String?>(null) }
    var mainFrameFailed by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableStateOf(0) }
    val webViewReady = webView != null

    // (Re)apply the Tor proxy override and load only when Tor is usable;
    // fail closed otherwise. Re-runs when Tor connectivity changes or the
    // user taps Try Again.
    LaunchedEffect(challenge, proxyUrl, torReady, loadAttempt, webViewReady) {
        val wv = webView ?: return@LaunchedEffect
        val reason = when {
            !proxySupported ->
                "This device's WebView cannot be forced through Tor (no proxy-override support). Loading is blocked so verification cannot leak outside Tor."
            proxyUrl == null ->
                "The local Tor proxy bridge is unavailable. Verification stays blocked until Tor is running."
            !torReady ->
                "Tor is not connected. Verification is paused (fail closed) and resumes when Tor reconnects."
            else -> null
        }
        if (reason != null) {
            blockReason = reason
            wv.stopLoading()
            return@LaunchedEffect
        }
        blockReason = null
        mainFrameFailed = false
        val port = runCatching { Uri.parse(proxyUrl).port }.getOrDefault(-1)
        val installed = port > 0 && withContext(Dispatchers.IO) {
            TorWebViewProxy.install("127.0.0.1:$port")
        }
        if (!installed) {
            blockReason = "Failed to apply the WebView Tor proxy override. Verification is blocked."
            return@LaunchedEffect
        }
        wv.loadUrl(challengeUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
            Thread { runCatching { TorWebViewProxy.clear() } }.start()
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .height(580.dp)
                .testTag("human_verification_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Human Verification (Tor Routed)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onCancel) {
                        Text("Cancel")
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.setSupportMultipleWindows(false)
                                settings.javaScriptCanOpenWindowsAutomatically = false

                                // Official Proton contract: the verification page
                                // reports its result through AndroidInterface.dispatch.
                                addJavascriptInterface(
                                    HvJsBridge(
                                        mainHandler = Handler(Looper.getMainLooper()),
                                        onToken = onTokenSubmitted,
                                        onClose = onCancel
                                    ),
                                    "AndroidInterface"
                                )

                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest
                                    ): WebResourceResponse? {
                                        val scheme = request.url.scheme?.lowercase(Locale.ROOT)
                                        return when (scheme) {
                                            // Network schemes are only allowed while Tor is
                                            // usable; the proxy override routes them via the
                                            // fail-closed bridge (no rebuilt requests here).
                                            "http", "https" ->
                                                if (torReady) null else blockedVerificationResponse("Tor unavailable")
                                            // In-memory schemes carry no network traffic.
                                            "data", "about", "blob" -> null
                                            // Everything else (file, content, javascript, ...)
                                            // is blocked outright.
                                            else -> blockedVerificationResponse("Blocked scheme: $scheme")
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        super.onReceivedError(view, request, error)
                                        if (request?.isForMainFrame == true) {
                                            mainFrameFailed = true
                                        }
                                    }
                                }
                            }
                        },
                        update = { webView = it },
                        modifier = Modifier
                            .fillMaxSize()
                    )

                    val reason = blockReason
                    if (reason != null) {
                        VerificationBlockPanel(
                            message = reason,
                            canRetry = proxySupported,
                            onRetry = { loadAttempt++ },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (mainFrameFailed) {
                        VerificationBlockPanel(
                            message = "Failed to load the verification page through Tor.",
                            canRetry = true,
                            onRetry = { loadAttempt++ },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

/** JS bridge used by the Proton verification page (HV3 message protocol). */
private class HvJsBridge(
    private val mainHandler: Handler,
    private val onToken: (String, String) -> Unit,
    private val onClose: () -> Unit
) {
    @JavascriptInterface
    fun dispatch(response: String?) {
        if (response.isNullOrBlank()) return
        runCatching {
            val message = JSONObject(response)
            when (message.optString("type")) {
                "HUMAN_VERIFICATION_SUCCESS" -> {
                    val payload = message.optJSONObject("payload") ?: return
                    val token = payload.optString("token")
                    if (token.isNotEmpty()) {
                        val tokenType = payload.optString("type")
                            .takeIf { it.isNotEmpty() } ?: "captcha"
                        mainHandler.post { onToken(token, tokenType) }
                    }
                }
                "CLOSE" -> mainHandler.post { onClose() }
                // NOTIFICATION / RESIZE / LOADED / ERROR are page-side UI events.
            }
        }
    }
}

@Composable
private fun VerificationBlockPanel(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (canRetry) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier.testTag("human_verification_retry")
                ) {
                    Text("Try Again")
                }
            }
        }
    }
}

private fun blockedVerificationResponse(reason: String): WebResourceResponse =
    WebResourceResponse(
        "text/plain",
        "utf-8",
        502,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(reason.toByteArray())
    )
