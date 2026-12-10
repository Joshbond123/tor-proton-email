package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.TorProtonApplication
import com.example.network.TorExitCheckResult
import com.example.network.TorHttpClient
import com.example.proton.AccountProfileInfo
import com.example.proton.ContactEntry
import com.example.proton.ConversationThreadData
import com.example.proton.FolderEntry
import com.example.proton.LoginAttemptOutcome
import com.example.proton.PendingHumanVerification
import com.example.proton.ProtonCoreEngine
import com.example.proton.ProtonGateState
import com.example.proton.ProtonMailRepository
import com.example.proton.SignupStepOutcome
import com.example.tor.ThemePreference
import com.example.tor.TorBridgeDefaults
import com.example.tor.TorDiagnosticsSnapshot
import com.example.tor.TorManager
import com.example.tor.TorSettingsStore
import com.example.tor.TorTransportMode
import com.example.tor.TorUserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.mail_account_uniffi.SimpleSignupState
import uniffi.mail_uniffi.ChallengeLoader
import uniffi.mail_uniffi.Conversation
import uniffi.mail_uniffi.Draft
import uniffi.mail_uniffi.DraftAttachment
import uniffi.mail_uniffi.DraftCreateMode
import uniffi.mail_uniffi.Id
import uniffi.mail_uniffi.Message
import uniffi.mail_uniffi.SystemLabel
import uniffi.mail_uniffi.Undo
import java.io.File
import java.io.FileInputStream

enum class AuthSubStep {
    CREDENTIALS,
    TOTP_2FA,
    MAILBOX_PASSWORD
}

data class LoginUiState(
    val subStep: AuthSubStep = AuthSubStep.CREDENTIALS,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class SignupUiState(
    val step: SimpleSignupState = SimpleSignupState.WANT_USERNAME,
    val availableDomains: List<String> = emptyList(),
    val selectedDomain: String = "proton.me",
    val username: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class MailboxUiState(
    val folders: List<FolderEntry> = emptyList(),
    val selectedFolder: FolderEntry? = null,
    val unreadOnly: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val pendingMoveUndo: Undo? = null
)

data class ReaderUiState(
    val thread: ConversationThreadData? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val remoteImageEnabledMessageIds: Set<Long> = emptySet(),
    val pendingSaveAttachmentBytes: File? = null,
    val pendingSaveFileName: String? = null,
    val statusMessage: String? = null
)

data class ComposeUiState(
    val draft: Draft? = null,
    val title: String = "New Encrypted Message",
    val senderAddress: String = "",
    val availableSenderAddresses: List<String> = emptyList(),
    val toRecipients: List<String> = emptyList(),
    val ccRecipients: List<String> = emptyList(),
    val bccRecipients: List<String> = emptyList(),
    val subject: String = "",
    val body: String = "",
    val attachments: List<DraftAttachment> = emptyList(),
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val sentUndoMessageId: Id? = null,
    val statusMessage: String? = null
)

data class SearchAndContactsUiState(
    val query: String = "",
    val contacts: List<ContactEntry> = emptyList(),
    val contactsLoading: Boolean = false,
    val contactsError: String? = null
)

data class SettingsUiState(
    val profile: AccountProfileInfo? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class AppViewModel(
    private val context: Context,
    val torManager: TorManager,
    val torHttpClient: TorHttpClient,
    private val settingsStore: TorSettingsStore,
    private val coreEngine: ProtonCoreEngine,
    private val repository: ProtonMailRepository
) : ViewModel() {

    val torState: StateFlow<TorDiagnosticsSnapshot> = torManager.state
    val gateState: StateFlow<ProtonGateState> = coreEngine.gateState
    val pendingChallenge: StateFlow<PendingHumanVerification?> =
        coreEngine.challengeNotifier.pendingChallenge

    val preferences: StateFlow<TorUserPreferences> = settingsStore.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, TorUserPreferences())

    val conversations: StateFlow<List<Conversation>> = repository.conversations
    val isMailboxLoading: StateFlow<Boolean> = repository.isMailboxLoading
    val searchResults: StateFlow<List<Message>> = repository.searchResults
    val isSearchLoading: StateFlow<Boolean> = repository.isSearchLoading

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _signupState = MutableStateFlow(SignupUiState())
    val signupState: StateFlow<SignupUiState> = _signupState.asStateFlow()

    private val _mailboxState = MutableStateFlow(MailboxUiState())
    val mailboxState: StateFlow<MailboxUiState> = _mailboxState.asStateFlow()

    private val _readerState = MutableStateFlow(ReaderUiState())
    val readerState: StateFlow<ReaderUiState> = _readerState.asStateFlow()

    private val _composeState = MutableStateFlow(ComposeUiState())
    val composeState: StateFlow<ComposeUiState> = _composeState.asStateFlow()

    private val _searchContactsState = MutableStateFlow(SearchAndContactsUiState())
    val searchContactsState: StateFlow<SearchAndContactsUiState> = _searchContactsState.asStateFlow()

    private val _settingsState = MutableStateFlow(SettingsUiState())
    val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

    private val _exitCheckResult = MutableStateFlow<Result<TorExitCheckResult>?>(null)
    val exitCheckResult: StateFlow<Result<TorExitCheckResult>?> = _exitCheckResult.asStateFlow()

    init {
        viewModelScope.launch {
            gateState.collect { gate ->
                if (gate is ProtonGateState.Authenticated && _mailboxState.value.folders.isEmpty()) {
                    loadInitialMailbox()
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tor & Transport Actions
    // -------------------------------------------------------------------------

    fun reconnectTorNow() {
        torManager.reconnectNow()
    }

    fun selectTransportAndReconnect(mode: TorTransportMode) {
        torManager.restartWithTransport(mode)
    }

    fun saveBridgeConfiguration(
        mode: TorTransportMode,
        obfs4Bridges: String,
        webTunnelBridges: String,
        snowflakeBridge: String
    ): String? {
        when (mode) {
            TorTransportMode.OBFS4 -> {
                if (obfs4Bridges.isNotBlank()) {
                    TorBridgeDefaults.parseAndValidateBridgeLines(obfs4Bridges, "obfs4")
                        .onFailure { return it.message ?: "Invalid obfs4 bridge line." }
                }
            }
            TorTransportMode.WEBTUNNEL -> {
                TorBridgeDefaults.parseAndValidateBridgeLines(webTunnelBridges, "webtunnel")
                    .onFailure { return it.message ?: "Enter valid WebTunnel bridge lines." }
            }
            TorTransportMode.SNOWFLAKE -> {
                if (snowflakeBridge.isNotBlank()) {
                    TorBridgeDefaults.parseAndValidateBridgeLines(snowflakeBridge, "snowflake")
                        .onFailure { return it.message ?: "Invalid Snowflake bridge line." }
                }
            }
            else -> Unit
        }

        viewModelScope.launch {
            settingsStore.setObfs4Bridges(obfs4Bridges.trim())
            settingsStore.setWebTunnelBridges(webTunnelBridges.trim())
            settingsStore.setCustomSnowflakeBridge(snowflakeBridge.trim())
            torManager.restartWithTransport(mode)
        }
        return null
    }

    fun requestNewTorIdentity(): Boolean = torManager.requestNewIdentity()

    fun verifyTorExitIp() {
        viewModelScope.launch {
            val res = repository.verifyTorExitIp()
            _exitCheckResult.value = res
        }
    }

    suspend fun obtainTorChallengeLoader(): Result<ChallengeLoader> =
        repository.newTorChallengeLoader()

    fun submitHumanVerificationToken(token: String, tokenType: String) {
        coreEngine.challengeNotifier.submitSuccess(token, tokenType)
    }

    /** Local fail-closed Tor proxy bridge URL (http://127.0.0.1:<port>) for routing WebView traffic through Tor. */
    fun webViewProxyUrl(): String? = coreEngine.webViewProxyUrl()

    fun cancelHumanVerification() {
        coreEngine.challengeNotifier.cancel()
    }

    // -------------------------------------------------------------------------
    // Authentication & Registration Actions
    // -------------------------------------------------------------------------

    fun loginWithCredentials(username: String, password: String) {
        if (username.isBlank() || password.isBlank()) {
            _loginState.update { it.copy(errorMessage = "Enter both your Proton username/email and password.") }
            return
        }
        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val outcome = repository.login(username, password)) {
                is LoginAttemptOutcome.Authenticated -> {
                    _loginState.value = LoginUiState()
                    loadInitialMailbox()
                }
                is LoginAttemptOutcome.NeedsTotp -> {
                    _loginState.update {
                        it.copy(subStep = AuthSubStep.TOTP_2FA, isLoading = false, errorMessage = null)
                    }
                }
                is LoginAttemptOutcome.NeedsMailboxPassword -> {
                    _loginState.update {
                        it.copy(subStep = AuthSubStep.MAILBOX_PASSWORD, isLoading = false, errorMessage = null)
                    }
                }
                is LoginAttemptOutcome.Error -> {
                    _loginState.update { it.copy(isLoading = false, errorMessage = outcome.message) }
                }
            }
        }
    }

    fun submitTotpCode(code: String) {
        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val outcome = repository.submitTotp(code)) {
                is LoginAttemptOutcome.Authenticated -> {
                    _loginState.value = LoginUiState()
                    loadInitialMailbox()
                }
                is LoginAttemptOutcome.NeedsMailboxPassword -> {
                    _loginState.update {
                        it.copy(subStep = AuthSubStep.MAILBOX_PASSWORD, isLoading = false, errorMessage = null)
                    }
                }
                is LoginAttemptOutcome.NeedsTotp -> {
                    _loginState.update { it.copy(isLoading = false, errorMessage = "Enter a valid 6-digit authenticator code.") }
                }
                is LoginAttemptOutcome.Error -> {
                    _loginState.update { it.copy(isLoading = false, errorMessage = outcome.message) }
                }
            }
        }
    }

    fun submitMailboxPassword(mailboxPassword: String) {
        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val outcome = repository.submitMailboxPassword(mailboxPassword)) {
                is LoginAttemptOutcome.Authenticated -> {
                    _loginState.value = LoginUiState()
                    loadInitialMailbox()
                }
                is LoginAttemptOutcome.Error -> {
                    _loginState.update { it.copy(isLoading = false, errorMessage = outcome.message) }
                }
                else -> {
                    _loginState.update { it.copy(isLoading = false, errorMessage = "Unexpected authentication step.") }
                }
            }
        }
    }

    fun resetLoginStep() {
        _loginState.value = LoginUiState()
    }

    fun initializeSignup() {
        viewModelScope.launch {
            _signupState.update { it.copy(isLoading = true, errorMessage = null, step = SimpleSignupState.WANT_USERNAME) }
            repository.startSignupAndFetchDomains().fold(
                onSuccess = { domains ->
                    _signupState.update {
                        it.copy(
                            isLoading = false,
                            availableDomains = domains.ifEmpty { listOf("proton.me", "protonmail.com") },
                            selectedDomain = domains.firstOrNull() ?: "proton.me"
                        )
                    }
                },
                onFailure = { err ->
                    _signupState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun selectSignupDomain(domain: String) {
        _signupState.update { it.copy(selectedDomain = domain) }
    }

    fun submitSignupUsername(username: String) {
        val domain = _signupState.value.selectedDomain
        if (username.isBlank()) {
            _signupState.update { it.copy(errorMessage = "Enter a username.") }
            return
        }
        viewModelScope.launch {
            _signupState.update { it.copy(isLoading = true, errorMessage = null, username = username.trim()) }
            when (val res = repository.signupSubmitUsername(username, domain)) {
                is SignupStepOutcome.Updated -> {
                    _signupState.update { it.copy(isLoading = false, step = res.state) }
                }
                is SignupStepOutcome.Error -> {
                    _signupState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
                is SignupStepOutcome.Completed -> Unit
            }
        }
    }

    fun submitSignupPassword(password: String, confirm: String) {
        if (password != confirm) {
            _signupState.update { it.copy(errorMessage = "Passwords do not match.") }
            return
        }
        viewModelScope.launch {
            _signupState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.signupSubmitPassword(password, confirm)) {
                is SignupStepOutcome.Updated -> {
                    _signupState.update { it.copy(isLoading = false, step = res.state) }
                }
                is SignupStepOutcome.Error -> {
                    _signupState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
                is SignupStepOutcome.Completed -> Unit
            }
        }
    }

    fun submitSignupRecoveryAndCreate(recoveryEmail: String?) {
        viewModelScope.launch {
            _signupState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.signupSubmitRecoveryAndCreate(recoveryEmail)) {
                is SignupStepOutcome.Completed -> {
                    _signupState.update { it.copy(isLoading = false, step = SimpleSignupState.COMPLETE) }
                    loadInitialMailbox()
                }
                is SignupStepOutcome.Updated -> {
                    _signupState.update { it.copy(isLoading = false, step = res.state) }
                }
                is SignupStepOutcome.Error -> {
                    _signupState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            coreEngine.logout()
            _mailboxState.value = MailboxUiState()
            _readerState.value = ReaderUiState()
            _composeState.value = ComposeUiState()
            _settingsState.value = SettingsUiState()
            onDone()
        }
    }

    // -------------------------------------------------------------------------
    // Mailbox & Folders
    // -------------------------------------------------------------------------

    fun loadInitialMailbox() {
        viewModelScope.launch {
            repository.loadSidebarFolders().fold(
                onSuccess = { folders ->
                    val current = _mailboxState.value.selectedFolder
                    val target = folders.firstOrNull { it.id == current?.id }
                        ?: folders.firstOrNull { it.systemLabel == SystemLabel.INBOX }
                        ?: folders.firstOrNull()
                    _mailboxState.update { it.copy(folders = folders, selectedFolder = target, errorMessage = null) }
                    if (target != null) {
                        openFolder(target)
                    }
                },
                onFailure = { err ->
                    _mailboxState.update { it.copy(errorMessage = err.message) }
                }
            )
        }
    }

    fun openFolder(folder: FolderEntry) {
        viewModelScope.launch {
            _mailboxState.update { it.copy(selectedFolder = folder, errorMessage = null) }
            repository.openFolder(folder.id, _mailboxState.value.unreadOnly).onFailure { err ->
                _mailboxState.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun toggleUnreadFilter() {
        val nextUnread = !_mailboxState.value.unreadOnly
        _mailboxState.update { it.copy(unreadOnly = nextUnread) }
        _mailboxState.value.selectedFolder?.let { openFolder(it) }
    }

    fun refreshMailbox() {
        viewModelScope.launch {
            repository.refreshActiveFolder().onFailure { err ->
                _mailboxState.update { it.copy(errorMessage = err.message) }
            }
            repository.loadSidebarFolders().onSuccess { folders ->
                _mailboxState.update { it.copy(folders = folders) }
            }
        }
    }

    fun loadMoreConversations() {
        repository.loadMoreConversations()
    }

    fun toggleConversationStar(conversation: Conversation) {
        viewModelScope.launch {
            repository.setConversationStarred(conversation.id, !conversation.isStarred).onFailure { err ->
                _mailboxState.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun toggleConversationRead(conversation: Conversation, markRead: Boolean) {
        viewModelScope.launch {
            repository.toggleConversationRead(conversation.id, markRead).onFailure { err ->
                _mailboxState.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun moveConversation(conversationId: Id, destination: SystemLabel, onMoved: () -> Unit = {}) {
        viewModelScope.launch {
            repository.moveConversationToSystemFolder(conversationId, destination).fold(
                onSuccess = { undo ->
                    _mailboxState.update {
                        it.copy(
                            pendingMoveUndo = undo,
                            statusMessage = "Moved to ${destination.name.lowercase().replaceFirstChar { c -> c.uppercase() }}"
                        )
                    }
                    onMoved()
                },
                onFailure = { err ->
                    _mailboxState.update { it.copy(errorMessage = err.message) }
                }
            )
        }
    }

    fun clearMailboxBanner() {
        _mailboxState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    // -------------------------------------------------------------------------
    // Email Reader & Attachments
    // -------------------------------------------------------------------------

    fun openConversation(conversationId: Id) {
        viewModelScope.launch {
            _readerState.update {
                it.copy(isLoading = true, errorMessage = null, remoteImageEnabledMessageIds = emptySet())
            }
            val isDark = preferences.value.themePreference != ThemePreference.LIGHT
            val initialShowAll = !preferences.value.blockRemoteEmailImages
            repository.loadConversationThread(
                conversationId = conversationId,
                loadRemoteImagesForMessageIds = emptySet(),
                isDarkTheme = isDark
            ).fold(
                onSuccess = { data ->
                    val enabledIds = if (initialShowAll) {
                        data.messages.map { it.message.id.value.toLong() }.toSet()
                    } else {
                        emptySet()
                    }
                    if (initialShowAll && enabledIds.isNotEmpty()) {
                        repository.loadConversationThread(conversationId, enabledIds, isDark).onSuccess { reloaded ->
                            _readerState.update {
                                it.copy(
                                    thread = reloaded,
                                    isLoading = false,
                                    remoteImageEnabledMessageIds = enabledIds
                                )
                            }
                            return@launch
                        }
                    }
                    _readerState.update { it.copy(thread = data, isLoading = false) }
                },
                onFailure = { err ->
                    _readerState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun enableRemoteImagesForMessage(conversationId: Id, messageId: Long) {
        viewModelScope.launch {
            val nextSet = _readerState.value.remoteImageEnabledMessageIds + messageId
            val isDark = preferences.value.themePreference != ThemePreference.LIGHT
            repository.loadConversationThread(conversationId, nextSet, isDark).fold(
                onSuccess = { data ->
                    _readerState.update {
                        it.copy(thread = data, remoteImageEnabledMessageIds = nextSet)
                    }
                },
                onFailure = { err ->
                    _readerState.update { it.copy(errorMessage = err.message) }
                }
            )
        }
    }

    suspend fun loadSafeProxiedImage(messageId: Long, url: String) =
        repository.loadProxiedImage(messageId, url)

    fun prepareAttachmentDownload(attachmentId: Id, fallbackName: String) {
        viewModelScope.launch {
            _readerState.update { it.copy(statusMessage = "Downloading & decrypting attachment over Tor…") }
            repository.downloadAttachment(attachmentId).fold(
                onSuccess = { decrypted ->
                    val file = File(decrypted.dataPath)
                    _readerState.update {
                        it.copy(
                            pendingSaveAttachmentBytes = file,
                            pendingSaveFileName = decrypted.attachmentMetadata.name.ifBlank { fallbackName },
                            statusMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _readerState.update { it.copy(statusMessage = null, errorMessage = err.message) }
                }
            )
        }
    }

    fun savePendingAttachmentToUri(uri: Uri) {
        val source = _readerState.value.pendingSaveAttachmentBytes ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { input -> input.copyTo(out) }
                } ?: error("Cannot write destination file")
            }.fold(
                onSuccess = {
                    _readerState.update {
                        it.copy(
                            pendingSaveAttachmentBytes = null,
                            pendingSaveFileName = null,
                            statusMessage = "Decrypted attachment saved."
                        )
                    }
                },
                onFailure = { err ->
                    _readerState.update {
                        it.copy(
                            pendingSaveAttachmentBytes = null,
                            pendingSaveFileName = null,
                            errorMessage = err.message
                        )
                    }
                }
            )
        }
    }

    fun clearPendingAttachment() {
        _readerState.update { it.copy(pendingSaveAttachmentBytes = null, pendingSaveFileName = null) }
    }

    fun clearReaderStatus() {
        _readerState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    // -------------------------------------------------------------------------
    // Composer
    // -------------------------------------------------------------------------

    fun startCompose(mode: DraftCreateMode, title: String = "New Encrypted Message", prefillTo: String? = null) {
        viewModelScope.launch {
            _composeState.value = ComposeUiState(title = title, isBusy = true)
            repository.createNewDraft(mode).fold(
                onSuccess = { draft -> populateComposeFromDraft(draft, title, prefillTo) },
                onFailure = { err ->
                    _composeState.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun openDraftMessage(messageId: Id) {
        viewModelScope.launch {
            _composeState.value = ComposeUiState(title = "Edit Draft", isBusy = true)
            repository.openExistingDraft(messageId).fold(
                onSuccess = { draft -> populateComposeFromDraft(draft, "Edit Draft", null) },
                onFailure = { err ->
                    _composeState.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    private suspend fun populateComposeFromDraft(draft: Draft, title: String, prefillTo: String?) {
        val (activeSender, availableSenders) = repository.getSenderAddresses(draft)
        val existingTo = draft.toRecipients().recipients()
            .filterIsInstance<uniffi.mail_uniffi.ComposerRecipient.Single>()
            .map { it.v1.address }
            .ifEmpty { listOfNotNull(prefillTo?.takeIf { it.isNotBlank() }) }
        val existingCc = draft.ccRecipients().recipients()
            .filterIsInstance<uniffi.mail_uniffi.ComposerRecipient.Single>()
            .map { it.v1.address }
        val existingBcc = draft.bccRecipients().recipients()
            .filterIsInstance<uniffi.mail_uniffi.ComposerRecipient.Single>()
            .map { it.v1.address }
        val attachments = (draft.attachmentList().attachments() as? uniffi.mail_uniffi.AttachmentListAttachmentsResult.Ok)?.v1.orEmpty()

        _composeState.value = ComposeUiState(
            draft = draft,
            title = title,
            senderAddress = activeSender,
            availableSenderAddresses = availableSenders,
            toRecipients = existingTo,
            ccRecipients = existingCc,
            bccRecipients = existingBcc,
            subject = draft.subject(),
            body = stripBasicHtmlForEditor(draft.body()),
            attachments = attachments,
            isBusy = false
        )
    }

    private fun stripBasicHtmlForEditor(raw: String): String {
        if (!raw.contains("<")) return raw
        return raw
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .trim()
    }

    fun updateComposeFields(
        to: List<String>? = null,
        cc: List<String>? = null,
        bcc: List<String>? = null,
        subject: String? = null,
        body: String? = null
    ) {
        _composeState.update { state ->
            state.copy(
                toRecipients = to ?: state.toRecipients,
                ccRecipients = cc ?: state.ccRecipients,
                bccRecipients = bcc ?: state.bccRecipients,
                subject = subject ?: state.subject,
                body = body ?: state.body,
                errorMessage = null
            )
        }
    }

    fun changeComposeSender(address: String) {
        val draft = _composeState.value.draft ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { draft.changeSenderAddress(address) }
            _composeState.update { it.copy(senderAddress = address) }
        }
    }

    fun attachFileToDraft(uri: Uri) {
        val draft = _composeState.value.draft ?: return
        viewModelScope.launch {
            _composeState.update { it.copy(isBusy = true, errorMessage = null) }
            repository.addAttachmentFromUri(draft, uri).fold(
                onSuccess = { list ->
                    _composeState.update { it.copy(isBusy = false, attachments = list) }
                },
                onFailure = { err ->
                    _composeState.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun removeAttachmentFromDraft(attachmentId: Id) {
        val draft = _composeState.value.draft ?: return
        viewModelScope.launch {
            repository.removeDraftAttachment(draft, attachmentId).fold(
                onSuccess = { list -> _composeState.update { it.copy(attachments = list) } },
                onFailure = { err -> _composeState.update { it.copy(errorMessage = err.message) } }
            )
        }
    }

    fun saveDraft() {
        val state = _composeState.value
        val draft = state.draft ?: return
        viewModelScope.launch {
            _composeState.update { it.copy(isBusy = true, errorMessage = null) }
            repository.saveDraftContent(
                draft, state.toRecipients, state.ccRecipients, state.bccRecipients, state.subject, state.body
            ).fold(
                onSuccess = { _composeState.update { it.copy(isBusy = false, statusMessage = "Draft saved & encrypted") } },
                onFailure = { err -> _composeState.update { it.copy(isBusy = false, errorMessage = err.message) } }
            )
        }
    }

    fun sendDraft(onSent: () -> Unit) {
        val state = _composeState.value
        val draft = state.draft ?: return
        if (state.toRecipients.isEmpty() && state.ccRecipients.isEmpty() && state.bccRecipients.isEmpty()) {
            _composeState.update { it.copy(errorMessage = "Add at least one recipient.") }
            return
        }
        viewModelScope.launch {
            _composeState.update { it.copy(isBusy = true, errorMessage = null) }
            repository.sendDraft(
                draft, state.toRecipients, state.ccRecipients, state.bccRecipients, state.subject, state.body
            ).fold(
                onSuccess = { msgId ->
                    _composeState.update {
                        it.copy(
                            isBusy = false,
                            sentUndoMessageId = msgId,
                            statusMessage = "Message queued for delivery over Tor"
                        )
                    }
                    onSent()
                },
                onFailure = { err ->
                    _composeState.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun undoLastSend() {
        val id = _composeState.value.sentUndoMessageId ?: return
        viewModelScope.launch {
            repository.undoSend(id).fold(
                onSuccess = {
                    _composeState.update { it.copy(sentUndoMessageId = null, statusMessage = "Send cancelled — restored to Drafts") }
                },
                onFailure = { err ->
                    _composeState.update { it.copy(sentUndoMessageId = null, errorMessage = err.message) }
                }
            )
        }
    }

    fun discardActiveDraft(onDone: () -> Unit) {
        val draft = _composeState.value.draft ?: run {
            onDone()
            return
        }
        viewModelScope.launch {
            repository.discardDraft(draft)
            _composeState.value = ComposeUiState()
            onDone()
        }
    }

    // -------------------------------------------------------------------------
    // Search, Contacts & Settings
    // -------------------------------------------------------------------------

    fun runSearch(query: String) {
        _searchContactsState.update { it.copy(query = query) }
        if (query.isBlank()) return
        viewModelScope.launch {
            repository.searchMailbox(query)
        }
    }

    fun loadContacts() {
        viewModelScope.launch {
            _searchContactsState.update { it.copy(contactsLoading = true, contactsError = null) }
            repository.loadContacts().fold(
                onSuccess = { list ->
                    _searchContactsState.update { it.copy(contacts = list, contactsLoading = false) }
                },
                onFailure = { err ->
                    _searchContactsState.update { it.copy(contactsLoading = false, contactsError = err.message) }
                }
            )
        }
    }

    fun loadSettingsProfile() {
        viewModelScope.launch {
            _settingsState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadAccountProfile().fold(
                onSuccess = { profile ->
                    _settingsState.update { it.copy(profile = profile, isLoading = false) }
                },
                onFailure = { err ->
                    _settingsState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun updateThemePreference(theme: ThemePreference) {
        viewModelScope.launch { settingsStore.setThemePreference(theme) }
    }

    fun updateBlockRemoteImages(block: Boolean) {
        viewModelScope.launch { settingsStore.setBlockRemoteImages(block) }
    }

    fun saveMobileSignature(enabled: Boolean, text: String) {
        viewModelScope.launch {
            _settingsState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.saveMobileSignature(enabled, text).fold(
                onSuccess = {
                    loadSettingsProfile()
                    _settingsState.update { it.copy(isLoading = false, statusMessage = "Mobile signature updated.") }
                },
                onFailure = { err ->
                    _settingsState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun changePassword(currentPassword: String, newPassword: String, totpCode: String?) {
        viewModelScope.launch {
            _settingsState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            repository.changeAccountPassword(currentPassword, newPassword, totpCode).fold(
                onSuccess = {
                    _settingsState.update { it.copy(isLoading = false, statusMessage = "Account password updated over Tor.") }
                },
                onFailure = { err ->
                    _settingsState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun clearSettingsBanner() {
        _settingsState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    class Factory(private val app: TorProtonApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppViewModel(
                context = app.applicationContext,
                torManager = app.torManager,
                torHttpClient = app.torHttpClient,
                settingsStore = app.settingsStore,
                coreEngine = app.protonCoreEngine,
                repository = app.protonMailRepository
            ) as T
        }
    }
}
