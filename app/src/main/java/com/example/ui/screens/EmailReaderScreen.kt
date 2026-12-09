package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ReplyAll
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.proton.DecryptedMessageView
import com.example.tor.TorDiagnosticsSnapshot
import com.example.ui.ReaderUiState
import com.example.ui.components.TorFailClosedBanner
import com.example.ui.components.TorStatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import kotlinx.coroutines.runBlocking
import uniffi.mail_uniffi.AttachmentData
import uniffi.mail_uniffi.Id
import uniffi.mail_uniffi.SystemLabel
import java.io.ByteArrayInputStream

/**
 * Screen 6: Decrypted Email Reader Screen.
 * Sandboxed WebView blocks every direct external network request; optional remote images are
 * explicitly fetched ONLY through Proton's ImageProxy over Tor when toggled on by the user.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmailReaderScreen(
    torSnapshot: TorDiagnosticsSnapshot,
    readerState: ReaderUiState,
    onBack: () -> Unit,
    onToggleStar: (Id, Boolean) -> Unit,
    onMoveConversation: (Id, SystemLabel) -> Unit,
    onReply: (Id) -> Unit,
    onReplyAll: (Id) -> Unit,
    onForward: (Id) -> Unit,
    onEnableRemoteImages: (Id, Long) -> Unit,
    onLoadProxiedImage: suspend (Long, String) -> Result<AttachmentData>,
    onDownloadAttachment: (Id, String) -> Unit,
    onSaveDownloadedAttachmentUri: (android.net.Uri) -> Unit,
    onClearPendingAttachment: () -> Unit,
    onReconnectTor: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    BackHandler(onBack = onBack)

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            onSaveDownloadedAttachmentUri(uri)
        } else {
            onClearPendingAttachment()
        }
    }

    LaunchedEffect(readerState.pendingSaveAttachmentBytes, readerState.pendingSaveFileName) {
        val suggested = readerState.pendingSaveFileName
        if (readerState.pendingSaveAttachmentBytes != null && suggested != null) {
            createDocumentLauncher.launch(suggested)
        }
    }

    val conv = readerState.thread?.conversation
    val torReady = torSnapshot.status.allowsProtonTraffic

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = conv?.subject?.ifBlank { "(No Subject)" } ?: "Message",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("reader_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TorStatusPill(snapshot = torSnapshot, onClick = onOpenDiagnostics)
                    if (conv != null) {
                        IconButton(
                            onClick = { onToggleStar(conv.id, !conv.isStarred) },
                            enabled = torReady,
                            modifier = Modifier.testTag("reader_star_button")
                        ) {
                            Icon(
                                imageVector = if (conv.isStarred) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = "Toggle star",
                                tint = if (conv.isStarred) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { onMoveConversation(conv.id, SystemLabel.ARCHIVE) },
                            enabled = torReady,
                            modifier = Modifier.testTag("reader_archive_button")
                        ) {
                            Icon(Icons.Filled.Archive, contentDescription = "Archive")
                        }
                        IconButton(
                            onClick = { onMoveConversation(conv.id, SystemLabel.SPAM) },
                            enabled = torReady,
                            modifier = Modifier.testTag("reader_spam_button")
                        ) {
                            Icon(Icons.Filled.Report, contentDescription = "Mark Spam")
                        }
                        IconButton(
                            onClick = { onMoveConversation(conv.id, SystemLabel.TRASH) },
                            enabled = torReady,
                            modifier = Modifier.testTag("reader_trash_button")
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Move to Trash")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TorFailClosedBanner(
                snapshot = torSnapshot,
                onReconnect = onReconnectTor,
                onOpenDiagnostics = onOpenDiagnostics,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            readerState.statusMessage?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            readerState.errorMessage?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (readerState.isLoading) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    CircularProgressIndicator()
                }
            } else if (readerState.thread != null) {
                val thread = readerState.thread
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    thread.messages.forEach { msgView ->
                        MessageThreadCard(
                            conversationId = thread.conversation.id,
                            msgView = msgView,
                            torReady = torReady,
                            onReply = onReply,
                            onReplyAll = onReplyAll,
                            onForward = onForward,
                            onEnableRemoteImages = onEnableRemoteImages,
                            onLoadProxiedImage = onLoadProxiedImage,
                            onDownloadAttachment = onDownloadAttachment
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageThreadCard(
    conversationId: Id,
    msgView: DecryptedMessageView,
    torReady: Boolean,
    onReply: (Id) -> Unit,
    onReplyAll: (Id) -> Unit,
    onForward: (Id) -> Unit,
    onEnableRemoteImages: (Id, Long) -> Unit,
    onLoadProxiedImage: suspend (Long, String) -> Result<AttachmentData>,
    onDownloadAttachment: (Id, String) -> Unit
) {
    val msg = msgView.message
    val msgIdLong = msg.id.value.toLong()
    val toSummary = msg.toList.joinToString(", ") { it.address }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = msg.sender.name.ifBlank { msg.sender.address },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = msg.sender.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (toSummary.isNotBlank()) {
                        Text(
                            text = "To: $toSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = formatTimestamp(msg.time.toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!msgView.showRemoteImages && torReady) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Remote images blocked to prevent tracking.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        TextButton(
                            onClick = { onEnableRemoteImages(conversationId, msgIdLong) },
                            modifier = Modifier.testTag("load_remote_images_${msgIdLong}")
                        ) {
                            Text("Load via Tor")
                        }
                    }
                }
            }

            SandboxedEmailBodyWebView(
                html = msgView.bodyHtml,
                messageId = msgIdLong,
                allowRemoteViaTorProxy = msgView.showRemoteImages && torReady,
                onLoadProxiedImage = onLoadProxiedImage
            )

            if (msgView.attachments.isNotEmpty()) {
                Text(
                    text = "Attachments (${msgView.attachments.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    msgView.attachments.forEach { att ->
                        AssistChip(
                            onClick = { if (torReady) onDownloadAttachment(att.id, att.name) },
                            enabled = torReady,
                            leadingIcon = { Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = { Icon(Icons.Filled.Download, contentDescription = "Save", modifier = Modifier.size(16.dp)) },
                            label = { Text("${att.name} (${formatBytes(att.size.toLong())})") },
                            modifier = Modifier.testTag("download_attachment_${att.id.value}")
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { onReply(msg.id) },
                    enabled = torReady,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_reply_${msgIdLong}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reply")
                }
                OutlinedButton(
                    onClick = { onReplyAll(msg.id) },
                    enabled = torReady,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_reply_all_${msgIdLong}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ReplyAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("All")
                }
                Button(
                    onClick = { onForward(msg.id) },
                    enabled = torReady,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_forward_${msgIdLong}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Fwd")
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SandboxedEmailBodyWebView(
    html: String,
    messageId: Long,
    allowRemoteViaTorProxy: Boolean,
    onLoadProxiedImage: suspend (Long, String) -> Result<AttachmentData>
) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                settings.loadsImagesAutomatically = true
                settings.blockNetworkLoads = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
        },
        update = { webView ->
            webView.settings.blockNetworkLoads = !allowRemoteViaTorProxy
            webView.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest
                ): WebResourceResponse {
                    val url = request.url.toString()
                    if (!allowRemoteViaTorProxy || !url.startsWith("https://")) {
                        // Strict zero direct network fallback: every non-Tor request returns empty blocked response
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    val proxied = runBlocking { onLoadProxiedImage(messageId, url) }.getOrNull()
                    return if (proxied != null) {
                        WebResourceResponse(proxied.mime, "utf-8", ByteArrayInputStream(proxied.data))
                    } else {
                        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    // Block in-place unproxied link navigation inside WebView
                    return true
                }
            }
            webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .testTag("reader_webview_${messageId}")
    )
}
