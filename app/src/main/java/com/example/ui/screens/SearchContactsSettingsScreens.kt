package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.proton.ContactEntry
import com.example.tor.ThemePreference
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorUserPreferences
import com.example.ui.SearchAndContactsUiState
import com.example.ui.SettingsUiState
import com.example.ui.components.IndependentClientNoticeCard
import com.example.ui.components.TorFailClosedBanner
import com.example.ui.components.TorStatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import uniffi.mail_uniffi.Id
import uniffi.mail_uniffi.Message

/**
 * Screen 8: Mailbox Search Screen over Tor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    searchState: SearchAndContactsUiState,
    results: List<Message>,
    isLoading: Boolean,
    onRunSearch: (String) -> Unit,
    onOpenConversation: (Id) -> Unit,
    onBack: () -> Unit,
    onReconnectTor: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    BackHandler(onBack = onBack)
    var query by remember(searchState.query) { mutableStateOf(searchState.query) }
    val torReady = torSnapshot.status.allowsProtonTraffic

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Search Mail") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("search_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TorStatusPill(snapshot = torSnapshot, onClick = onOpenDiagnostics) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                TorFailClosedBanner(
                    snapshot = torSnapshot,
                    onReconnect = onReconnectTor,
                    onOpenDiagnostics = onOpenDiagnostics
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search subject or sender") },
                        singleLine = true,
                        enabled = torReady,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onRunSearch(query) }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("search_query_input")
                    )
                    Button(
                        onClick = { onRunSearch(query) },
                        enabled = torReady && query.isNotBlank(),
                        modifier = Modifier.testTag("search_submit_button")
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(results, key = { it.id.value.toLong() }) { msg ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = torReady) { onOpenConversation(msg.conversationId) }
                            .testTag("search_result_${msg.id.value}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = msg.sender.name.ifBlank { msg.sender.address },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatTimestamp(msg.time.toLong()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = msg.subject.ifBlank { "(No Subject)" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Encrypted Proton Contacts Screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    contactsState: SearchAndContactsUiState,
    onLoadContacts: () -> Unit,
    onComposeToContact: (String) -> Unit,
    onBack: () -> Unit,
    onReconnectTor: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        onLoadContacts()
    }

    var filter by remember { mutableStateOf("") }
    val filtered: List<ContactEntry> = remember(contactsState.contacts, filter) {
        val q = filter.trim().lowercase()
        if (q.isBlank()) contactsState.contacts
        else contactsState.contacts.filter { c ->
            c.name.lowercase().contains(q) || c.emails.any { it.lowercase().contains(q) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Contacts") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("contacts_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TorStatusPill(snapshot = torSnapshot, onClick = onOpenDiagnostics) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (contactsState.contactsLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                TorFailClosedBanner(
                    snapshot = torSnapshot,
                    onReconnect = onReconnectTor,
                    onOpenDiagnostics = onOpenDiagnostics
                )
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    label = { Text("Filter contacts") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contacts_filter_input")
                )
                contactsState.contactsError?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.id }) { contact ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.name.ifBlank { contact.emails.firstOrNull().orEmpty() },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = contact.emails.joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            contact.emails.firstOrNull()?.let { primaryEmail ->
                                IconButton(
                                    onClick = { onComposeToContact(primaryEmail) },
                                    enabled = torSnapshot.status.allowsProtonTraffic,
                                    modifier = Modifier.testTag("compose_contact_${contact.id}")
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Compose to $primaryEmail")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Screen 9: Account & App Settings Screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    preferences: TorUserPreferences,
    settingsState: SettingsUiState,
    onLoadProfile: () -> Unit,
    onUpdateTheme: (ThemePreference) -> Unit,
    onUpdateBlockRemoteImages: (Boolean) -> Unit,
    onSaveSignature: (Boolean, String) -> Unit,
    onChangePassword: (String, String, String?) -> Unit,
    onOpenPrivacyDashboard: () -> Unit,
    onOpenTorDiagnostics: () -> Unit,
    onLogout: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        onLoadProfile()
    }

    var sigEnabled by remember(settingsState.profile) {
        mutableStateOf(settingsState.profile?.mobileSignatureEnabled ?: false)
    }
    var sigText by remember(settingsState.profile) {
        mutableStateOf(settingsState.profile?.mobileSignatureText ?: "")
    }
    var showChangePasswordDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TorStatusPill(snapshot = torSnapshot, onClick = onOpenTorDiagnostics) }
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
            if (settingsState.isLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            settingsState.statusMessage?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            settingsState.errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("Proton Account", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = settingsState.profile?.email ?: "Loading over Tor…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    settingsState.profile?.let { prof ->
                        Text(
                            text = "Storage: ${formatBytes(prof.usedSpaceBytes)} / ${formatBytes(prof.maxSpaceBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { showChangePasswordDialog = true },
                        enabled = torSnapshot.status.allowsProtonTraffic,
                        modifier = Modifier.testTag("settings_change_password_button")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Change Account Password")
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("Privacy & Reader Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Block Remote Email Images by Default", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Prevents tracking pixels; allow per message via Tor ImageProxy",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = preferences.blockRemoteEmailImages,
                            onCheckedChange = onUpdateBlockRemoteImages,
                            modifier = Modifier.testTag("settings_block_images_switch")
                        )
                    }
                    HorizontalDivider()
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onOpenPrivacyDashboard,
                            modifier = Modifier.weight(1f).testTag("settings_privacy_dashboard_button")
                        ) {
                            Icon(Icons.Filled.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Privacy")
                        }
                        OutlinedButton(
                            onClick = onOpenTorDiagnostics,
                            modifier = Modifier.weight(1f).testTag("settings_tor_diagnostics_button")
                        ) {
                            Icon(Icons.Filled.Router, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tor & Bridges")
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { theme ->
                            FilterChip(
                                selected = preferences.themePreference == theme,
                                onClick = { onUpdateTheme(theme) },
                                label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.testTag("settings_theme_${theme.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Mobile Signature", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = sigEnabled,
                            onCheckedChange = { sigEnabled = it },
                            modifier = Modifier.testTag("settings_signature_switch")
                        )
                    }
                    OutlinedTextField(
                        value = sigText,
                        onValueChange = { sigText = it },
                        label = { Text("Signature Text") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onSaveSignature(sigEnabled, sigText) },
                        enabled = torSnapshot.status.allowsProtonTraffic,
                        modifier = Modifier.testTag("settings_save_signature_button")
                    ) {
                        Text("Save Signature")
                    }
                }
            }

            Button(
                onClick = onLogout,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("settings_logout_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out & Clear Active Session")
            }

            IndependentClientNoticeCard()
        }
    }

    if (showChangePasswordDialog) {
        var currentPw by remember { mutableStateOf("") }
        var newPw by remember { mutableStateOf("") }
        var totp by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            title = { Text("Change Proton Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPw,
                        onValueChange = { currentPw = it },
                        label = { Text("Current Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = newPw,
                        onValueChange = { newPw = it },
                        label = { Text("New Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = totp,
                        onValueChange = { totp = it },
                        label = { Text("2FA Code (if enabled)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onChangePassword(currentPw, newPw, totp.ifBlank { null })
                        showChangePasswordDialog = false
                    },
                    enabled = currentPw.isNotBlank() && newPw.length >= 8
                ) {
                    Text("Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
