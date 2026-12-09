package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AllInbox
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.proton.FolderEntry
import com.example.tor.TorDiagnosticsSnapshot
import com.example.ui.MailboxUiState
import com.example.ui.components.TorFailClosedBanner
import com.example.ui.components.TorStatusPill
import com.example.ui.components.formatTimestamp
import kotlinx.coroutines.launch
import uniffi.mail_uniffi.Conversation
import uniffi.mail_uniffi.Id
import uniffi.mail_uniffi.SystemLabel

/**
 * Screen 5: Mailbox Inbox & Folders View.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    accountEmail: String,
    torSnapshot: TorDiagnosticsSnapshot,
    mailboxState: MailboxUiState,
    conversations: List<Conversation>,
    isLoading: Boolean,
    onSelectFolder: (FolderEntry) -> Unit,
    onToggleUnreadOnly: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenConversation: (Id) -> Unit,
    onToggleStar: (Conversation) -> Unit,
    onToggleRead: (Conversation, Boolean) -> Unit,
    onComposeNew: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivacyDashboard: () -> Unit,
    onOpenTorDiagnostics: () -> Unit,
    onReconnectTor: () -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val torReady = torSnapshot.status.allowsProtonTraffic

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 14.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Tor Proton Email",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = accountEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    val systemFolders = mailboxState.folders.filter { !it.isCustomFolder && !it.isCustomLabel }
                    val customFolders = mailboxState.folders.filter { it.isCustomFolder }
                    val customLabels = mailboxState.folders.filter { it.isCustomLabel }

                    systemFolders.forEach { folder ->
                        NavigationDrawerItem(
                            icon = { Icon(iconForSystemLabel(folder.systemLabel), contentDescription = null) },
                            label = { Text(folder.title) },
                            badge = if (folder.unreadCount > 0) {
                                { Badge { Text(folder.unreadCount.toString()) } }
                            } else null,
                            selected = mailboxState.selectedFolder?.id == folder.id,
                            onClick = {
                                scope.launch { drawerState.close() }
                                onSelectFolder(folder)
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .testTag("drawer_folder_${folder.title.lowercase().replace(' ', '_')}")
                        )
                    }

                    if (customFolders.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Folders",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                        customFolders.forEach { folder ->
                            NavigationDrawerItem(
                                icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                                label = { Text(folder.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                badge = if (folder.unreadCount > 0) {
                                    { Badge { Text(folder.unreadCount.toString()) } }
                                } else null,
                                selected = mailboxState.selectedFolder?.id == folder.id,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    onSelectFolder(folder)
                                },
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }

                    if (customLabels.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Labels",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                        customLabels.forEach { folder ->
                            NavigationDrawerItem(
                                icon = { Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null) },
                                label = { Text(folder.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                selected = mailboxState.selectedFolder?.id == folder.id,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    onSelectFolder(folder)
                                },
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Filled.Contacts, contentDescription = null) },
                        label = { Text("Contacts") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenContacts()
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("drawer_contacts_item")
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Filled.PrivacyTip, contentDescription = null) },
                        label = { Text("Privacy Dashboard") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenPrivacyDashboard()
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("drawer_privacy_item")
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Filled.Router, contentDescription = null) },
                        label = { Text("Tor Diagnostics & Bridges") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenTorDiagnostics()
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("drawer_tor_diagnostics_item")
                    )
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text("Settings") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenSettings()
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("drawer_settings_item")
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = mailboxState.selectedFolder?.title ?: "Inbox",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("inbox_menu_button")
                        ) {
                            Icon(Icons.Filled.Menu, contentDescription = "Open folders drawer")
                        }
                    },
                    actions = {
                        TorStatusPill(
                            snapshot = torSnapshot,
                            onClick = onOpenTorDiagnostics
                        )
                        IconButton(
                            onClick = onOpenSearch,
                            enabled = torReady,
                            modifier = Modifier.testTag("inbox_search_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Search mail")
                        }
                        IconButton(
                            onClick = onRefresh,
                            enabled = torReady,
                            modifier = Modifier.testTag("inbox_refresh_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Sync mailbox")
                        }
                    }
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = onComposeNew,
                    containerColor = if (torReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.testTag("inbox_compose_fab")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Compose new email")
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    TorFailClosedBanner(
                        snapshot = torSnapshot,
                        onReconnect = onReconnectTor,
                        onOpenDiagnostics = onOpenTorDiagnostics
                    )

                    mailboxState.errorMessage?.let { err ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = mailboxState.unreadOnly,
                            onClick = onToggleUnreadOnly,
                            label = { Text("Unread only") },
                            modifier = Modifier.testTag("inbox_unread_filter_chip")
                        )
                        Text(
                            text = "${conversations.size} conversations",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (conversations.isEmpty() && !isLoading) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Filled.Inbox,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (torReady) "No messages in ${mailboxState.selectedFolder?.title ?: "folder"}"
                                else "Connect Tor to sync encrypted messages",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        items(conversations, key = { it.id.value.toLong() }) { conv ->
                            ConversationListCard(
                                conversation = conv,
                                onClick = { if (torReady) onOpenConversation(conv.id) },
                                onToggleStar = { if (torReady) onToggleStar(conv) },
                                onToggleRead = { if (torReady) onToggleRead(conv, conv.numUnread > 0u) }
                            )
                        }
                        item {
                            if (conversations.isNotEmpty()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp)
                                ) {
                                    TextButton(
                                        onClick = onLoadMore,
                                        enabled = torReady,
                                        modifier = Modifier.testTag("inbox_load_more_button")
                                    ) {
                                        Text("Load older conversations")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationListCard(
    conversation: Conversation,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleRead: () -> Unit
) {
    val isUnread = conversation.numUnread > 0u
    val senderDisplay = conversation.senders.firstOrNull()?.let {
        it.name.ifBlank { it.address }
    } ?: "Unknown Sender"
    val initial = senderDisplay.firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isUnread) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            if (isUnread) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("conversation_card_${conversation.id.value}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (isUnread) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
            ) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = senderDisplay,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatTimestamp(conversation.time.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = conversation.subject.ifBlank { "(No Subject)" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    if (conversation.numMessages > 1u) {
                        Text(
                            text = "${conversation.numMessages} msgs",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (conversation.numAttachments > 0u) {
                        Icon(
                            imageVector = Icons.Filled.AttachFile,
                            contentDescription = "Has attachments",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    conversation.customLabels.take(2).forEach { lbl ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = lbl.name,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.testTag("star_conversation_${conversation.id.value}")
                ) {
                    Icon(
                        imageVector = if (conversation.isStarred) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (conversation.isStarred) "Unstar" else "Star",
                        tint = if (conversation.isStarred) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onToggleRead,
                    modifier = Modifier.testTag("toggle_read_conversation_${conversation.id.value}")
                ) {
                    Icon(
                        imageVector = if (isUnread) Icons.Filled.MarkEmailRead else Icons.Filled.MarkEmailUnread,
                        contentDescription = if (isUnread) "Mark read" else "Mark unread",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun iconForSystemLabel(label: SystemLabel?): ImageVector = when (label) {
    SystemLabel.INBOX -> Icons.Filled.Inbox
    SystemLabel.ALL_DRAFTS, SystemLabel.DRAFTS -> Icons.Filled.Drafts
    SystemLabel.ALL_SENT, SystemLabel.SENT -> Icons.AutoMirrored.Filled.Send
    SystemLabel.STARRED -> Icons.Filled.Star
    SystemLabel.ARCHIVE -> Icons.Filled.Archive
    SystemLabel.SPAM -> Icons.Filled.Report
    SystemLabel.TRASH -> Icons.Filled.Delete
    SystemLabel.ALL_MAIL -> Icons.Filled.AllInbox
    else -> Icons.Filled.Folder
}
