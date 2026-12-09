package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.tor.TorDiagnosticsSnapshot
import com.example.ui.ComposeUiState
import com.example.ui.components.TorFailClosedBanner
import com.example.ui.components.TorStatusPill
import com.example.ui.components.formatBytes
import uniffi.mail_uniffi.Id

/**
 * Screen 7: Email Compose / Reply / Forward Screen.
 * Uses Android Photo Picker (PickVisualMedia) and Storage Access Framework (OpenDocument)
 * with zero broad media storage permissions.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ComposeScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    composeState: ComposeUiState,
    onChangeSender: (String) -> Unit,
    onUpdateFields: (
        to: List<String>?,
        cc: List<String>?,
        bcc: List<String>?,
        subject: String?,
        body: String?
    ) -> Unit,
    onAttachUri: (android.net.Uri) -> Unit,
    onRemoveAttachment: (Id) -> Unit,
    onSaveDraft: () -> Unit,
    onSend: () -> Unit,
    onDiscard: () -> Unit,
    onBack: () -> Unit,
    onReconnectTor: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    BackHandler(onBack = onBack)

    var toInput by remember { mutableStateOf("") }
    var ccInput by remember { mutableStateOf("") }
    var bccInput by remember { mutableStateOf("") }
    var showCcBcc by remember(composeState.ccRecipients, composeState.bccRecipients) {
        mutableStateOf(composeState.ccRecipients.isNotEmpty() || composeState.bccRecipients.isNotEmpty())
    }
    var senderMenuExpanded by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onAttachUri(uri)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onAttachUri(uri)
    }

    val torReady = torSnapshot.status.allowsProtonTraffic

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(composeState.title) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("compose_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TorStatusPill(snapshot = torSnapshot, onClick = onOpenDiagnostics)
                    IconButton(
                        onClick = onSaveDraft,
                        enabled = torReady && !composeState.isBusy,
                        modifier = Modifier.testTag("compose_save_draft_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = "Save Draft")
                    }
                    IconButton(
                        onClick = onDiscard,
                        enabled = torReady && !composeState.isBusy,
                        modifier = Modifier.testTag("compose_discard_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Discard Draft")
                    }
                    IconButton(
                        onClick = {
                            val pendingTo = if (toInput.isNotBlank()) composeState.toRecipients + toInput.trim() else composeState.toRecipients
                            val pendingCc = if (ccInput.isNotBlank()) composeState.ccRecipients + ccInput.trim() else composeState.ccRecipients
                            val pendingBcc = if (bccInput.isNotBlank()) composeState.bccRecipients + bccInput.trim() else composeState.bccRecipients
                            toInput = ""
                            ccInput = ""
                            bccInput = ""
                            onUpdateFields(pendingTo, pendingCc, pendingBcc, null, null)
                            onSend()
                        },
                        enabled = torReady && !composeState.isBusy,
                        modifier = Modifier.testTag("compose_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Encrypted Email")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            if (composeState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            TorFailClosedBanner(
                snapshot = torSnapshot,
                onReconnect = onReconnectTor,
                onOpenDiagnostics = onOpenDiagnostics
            )

            composeState.errorMessage?.let { err ->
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

            composeState.statusMessage?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            if (composeState.availableSenderAddresses.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { senderMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("From: ${composeState.senderAddress}")
                    }
                    DropdownMenu(
                        expanded = senderMenuExpanded,
                        onDismissRequest = { senderMenuExpanded = false }
                    ) {
                        composeState.availableSenderAddresses.forEach { addr ->
                            DropdownMenuItem(
                                text = { Text(addr) },
                                onClick = {
                                    onChangeSender(addr)
                                    senderMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            RecipientFieldSection(
                label = "To",
                recipients = composeState.toRecipients,
                draftInput = toInput,
                onInputChanged = { toInput = it },
                onAdd = { email ->
                    if (email.isNotBlank()) {
                        onUpdateFields(composeState.toRecipients + email.trim(), null, null, null, null)
                        toInput = ""
                    }
                },
                onRemove = { email ->
                    onUpdateFields(composeState.toRecipients - email, null, null, null, null)
                },
                tagPrefix = "compose_to"
            )

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = { showCcBcc = !showCcBcc },
                    modifier = Modifier.testTag("compose_toggle_cc_bcc")
                ) {
                    Text(if (showCcBcc) "Hide Cc / Bcc" else "Show Cc / Bcc")
                }
            }

            if (showCcBcc) {
                RecipientFieldSection(
                    label = "Cc",
                    recipients = composeState.ccRecipients,
                    draftInput = ccInput,
                    onInputChanged = { ccInput = it },
                    onAdd = { email ->
                        if (email.isNotBlank()) {
                            onUpdateFields(null, composeState.ccRecipients + email.trim(), null, null, null)
                            ccInput = ""
                        }
                    },
                    onRemove = { email ->
                        onUpdateFields(null, composeState.ccRecipients - email, null, null, null)
                    },
                    tagPrefix = "compose_cc"
                )
                RecipientFieldSection(
                    label = "Bcc",
                    recipients = composeState.bccRecipients,
                    draftInput = bccInput,
                    onInputChanged = { bccInput = it },
                    onAdd = { email ->
                        if (email.isNotBlank()) {
                            onUpdateFields(null, null, composeState.bccRecipients + email.trim(), null, null)
                            bccInput = ""
                        }
                    },
                    onRemove = { email ->
                        onUpdateFields(null, null, composeState.bccRecipients - email, null, null)
                    },
                    tagPrefix = "compose_bcc"
                )
            }

            OutlinedTextField(
                value = composeState.subject,
                onValueChange = { onUpdateFields(null, null, null, it, null) },
                label = { Text("Subject") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_subject_input")
            )

            OutlinedTextField(
                value = composeState.body,
                onValueChange = { onUpdateFields(null, null, null, null, it) },
                label = { Text("Encrypted message body") },
                minLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose_body_input")
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    },
                    enabled = torReady && !composeState.isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("compose_attach_photo_button")
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Attach Media")
                }
                OutlinedButton(
                    onClick = { documentPicker.launch(arrayOf("*/*")) },
                    enabled = torReady && !composeState.isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("compose_attach_file_button")
                ) {
                    Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Attach File")
                }
            }

            if (composeState.attachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    composeState.attachments.forEach { att ->
                        InputChip(
                            selected = true,
                            onClick = { onRemoveAttachment(att.id) },
                            label = { Text("${att.attachment.name} (${formatBytes(att.attachment.size.toLong())})") },
                            trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove attachment", modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("compose_attachment_chip_${att.id.value}")
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipientFieldSection(
    label: String,
    recipients: List<String>,
    draftInput: String,
    onInputChanged: (String) -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (recipients.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                recipients.forEach { email ->
                    InputChip(
                        selected = true,
                        onClick = { onRemove(email) },
                        label = { Text(email) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove $email", modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draftInput,
                onValueChange = onInputChanged,
                label = { Text("$label (email address)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onAdd(draftInput) }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_input")
            )
            IconButton(
                onClick = { onAdd(draftInput) },
                enabled = draftInput.isNotBlank(),
                modifier = Modifier.testTag("${tagPrefix}_add_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add $label recipient")
            }
        }
    }
}
