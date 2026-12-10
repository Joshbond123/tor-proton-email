package com.example.proton

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.network.TorHttpClient
import com.example.tor.TorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import uniffi.mail_account_uniffi.LoginFlow
import uniffi.mail_account_uniffi.LoginFlowLoginResult
import uniffi.mail_account_uniffi.LoginFlowSubmitMailboxPasswordResult
import uniffi.mail_account_uniffi.LoginFlowSubmitTotpResult
import uniffi.mail_account_uniffi.PasswordFlow
import uniffi.mail_account_uniffi.PasswordFlowChangeMboxPassResult
import uniffi.mail_account_uniffi.PasswordFlowChangePassResult
import uniffi.mail_account_uniffi.PasswordFlowHasMbpResult
import uniffi.mail_account_uniffi.PasswordFlowHasTotpResult
import uniffi.mail_account_uniffi.PasswordFlowSubmitTotpResult
import uniffi.mail_account_uniffi.PasswordType
import uniffi.mail_account_uniffi.PasswordValidatorServiceCallback
import uniffi.mail_account_uniffi.PasswordValidatorServiceResult
import uniffi.mail_account_uniffi.PasswordValidatorServiceToken
import uniffi.mail_account_uniffi.SignupFlow
import uniffi.mail_account_uniffi.SignupFlowAvailableDomainsResult
import uniffi.mail_account_uniffi.SignupFlowCompleteResult
import uniffi.mail_account_uniffi.SignupFlowCreateResult
import uniffi.mail_account_uniffi.SignupFlowSkipRecoveryResult
import uniffi.mail_account_uniffi.SignupFlowSubmitInternalUsernameResult
import uniffi.mail_account_uniffi.SignupFlowSubmitPasswordResult
import uniffi.mail_account_uniffi.SignupFlowSubmitRecoveryEmailResult
import uniffi.mail_account_uniffi.SimplePasswordState
import uniffi.mail_account_uniffi.SimpleSignupState
import uniffi.mail_account_uniffi.UserBehavior
import uniffi.mail_uniffi.AttachmentData
import uniffi.mail_uniffi.AttachmentDataResult
import uniffi.mail_uniffi.AttachmentListAddResult
import uniffi.mail_uniffi.AttachmentListAttachmentsResult
import uniffi.mail_uniffi.AttachmentListRemoveResult
import uniffi.mail_uniffi.AttachmentMetadata
import uniffi.mail_uniffi.BodyOutputResult
import uniffi.mail_uniffi.ChallengeLoader
import uniffi.mail_uniffi.ContactEmailItem
import uniffi.mail_uniffi.ContactItemType
import uniffi.mail_uniffi.ContactListResult
import uniffi.mail_uniffi.Conversation
import uniffi.mail_uniffi.ConversationResult
import uniffi.mail_uniffi.ConversationScroller
import uniffi.mail_uniffi.ConversationScrollerListUpdate
import uniffi.mail_uniffi.ConversationScrollerLiveQueryCallback
import uniffi.mail_uniffi.ConversationScrollerUpdate
import uniffi.mail_uniffi.CustomSettingsMobileSignatureResult
import uniffi.mail_uniffi.CustomSettingsSetMobileSignatureEnabledResult
import uniffi.mail_uniffi.CustomSettingsSetMobileSignatureResult
import uniffi.mail_uniffi.DecryptedAttachment
import uniffi.mail_uniffi.DecryptedMessage
import uniffi.mail_uniffi.Draft
import uniffi.mail_uniffi.DraftAttachment
import uniffi.mail_uniffi.DraftCreateMode
import uniffi.mail_uniffi.DraftListSenderAddressesResult
import uniffi.mail_uniffi.DraftMessageIdResult
import uniffi.mail_uniffi.GetMessageBodyResult
import uniffi.mail_uniffi.GroupedContacts
import uniffi.mail_uniffi.Id
import uniffi.mail_uniffi.ImagePolicy
import uniffi.mail_uniffi.MailTheme
import uniffi.mail_uniffi.MailUserSessionAccountDetailsResult
import uniffi.mail_uniffi.MailUserSessionNewPasswordChangeFlowResult
import uniffi.mail_uniffi.MailUserSessionUserResult
import uniffi.mail_uniffi.Mailbox
import uniffi.mail_uniffi.Message
import uniffi.mail_uniffi.MessageScroller
import uniffi.mail_uniffi.MessageScrollerListUpdate
import uniffi.mail_uniffi.MessageScrollerLiveQueryCallback
import uniffi.mail_uniffi.MessageScrollerUpdate
import uniffi.mail_uniffi.MobileSignatureStatus
import uniffi.mail_uniffi.MoveConversationsResult
import uniffi.mail_uniffi.NewChallengeLoaderResult
import uniffi.mail_uniffi.NewDraftResult
import uniffi.mail_uniffi.NewMailboxResult
import uniffi.mail_uniffi.OpenDraftResult
import uniffi.mail_uniffi.PaginatorSearchOptions
import uniffi.mail_uniffi.ReadFilter
import uniffi.mail_uniffi.ResolveSystemLabelIdResult
import uniffi.mail_uniffi.ScrollConversationsForLabelResult
import uniffi.mail_uniffi.ScrollMessagesForLabelResult
import uniffi.mail_uniffi.ScrollerSearchResult
import uniffi.mail_uniffi.SearchScroller
import uniffi.mail_uniffi.SearchScrollerGetItemsResult
import uniffi.mail_uniffi.Sidebar
import uniffi.mail_uniffi.SidebarCustomFolder
import uniffi.mail_uniffi.SidebarCustomLabel
import uniffi.mail_uniffi.SidebarCustomFoldersResult
import uniffi.mail_uniffi.SidebarCustomLabelsResult
import uniffi.mail_uniffi.SidebarSystemLabel
import uniffi.mail_uniffi.SidebarSystemLabelsResult
import uniffi.mail_uniffi.SystemLabel
import uniffi.mail_uniffi.ThemeOpts
import uniffi.mail_uniffi.TransformOpts
import uniffi.mail_uniffi.Undo
import uniffi.mail_uniffi.VoidActionResult
import uniffi.mail_uniffi.VoidDraftDiscardResult
import uniffi.mail_uniffi.VoidDraftSaveResult
import uniffi.mail_uniffi.VoidDraftSendResult
import uniffi.mail_uniffi.VoidDraftUndoSendResult
import uniffi.mail_uniffi.customSettings
import uniffi.mail_uniffi.draftDiscard
import uniffi.mail_uniffi.draftUndoSend
import uniffi.mail_uniffi.getMessageBody
import uniffi.mail_uniffi.markConversationsAsRead
import uniffi.mail_uniffi.markConversationsAsUnread
import uniffi.mail_uniffi.moveConversations
import uniffi.mail_uniffi.newChallengeLoader
import uniffi.mail_uniffi.newDraft
import uniffi.mail_uniffi.newMailbox
import uniffi.mail_uniffi.newRecipient
import uniffi.mail_uniffi.openDraft
import uniffi.mail_uniffi.resolveSystemLabelId
import uniffi.mail_uniffi.scrollConversationsForLabel
import uniffi.mail_uniffi.scrollMessagesForLabel
import uniffi.mail_uniffi.scrollerSearch
import uniffi.mail_uniffi.starConversations
import uniffi.mail_uniffi.unstarConversations
import uniffi.mail_uniffi.conversation as fetchConversationFn
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

data class FolderEntry(
    val id: Id,
    val title: String,
    val systemLabel: SystemLabel? = null,
    val unreadCount: Long = 0,
    val isCustomFolder: Boolean = false,
    val isCustomLabel: Boolean = false,
    val colorHex: String? = null
)

data class DecryptedMessageView(
    val message: Message,
    val bodyHtml: String,
    val failedToDecrypt: Boolean,
    val attachments: List<AttachmentMetadata>,
    val showRemoteImages: Boolean
)

data class ConversationThreadData(
    val conversation: Conversation,
    val messages: List<DecryptedMessageView>
)

data class AccountProfileInfo(
    val userId: String,
    val displayName: String,
    val email: String,
    val usedSpaceBytes: Long,
    val maxSpaceBytes: Long,
    val mobileSignatureEnabled: Boolean,
    val mobileSignatureText: String
)

data class ContactEntry(
    val id: Long,
    val name: String,
    val emails: List<String>,
    val isProton: Boolean
)


sealed interface LoginAttemptOutcome {
    data class Authenticated(val state: ProtonGateState.Authenticated) : LoginAttemptOutcome
    data object NeedsTotp : LoginAttemptOutcome
    data object NeedsMailboxPassword : LoginAttemptOutcome
    data class Error(val message: String) : LoginAttemptOutcome
}

sealed interface SignupStepOutcome {
    data class Updated(val state: SimpleSignupState) : SignupStepOutcome
    data class Completed(val userId: String) : SignupStepOutcome
    data class Error(val message: String) : SignupStepOutcome
}

class ProtonMailRepository(
    private val context: Context,
    private val coreEngine: ProtonCoreEngine,
    private val torManager: TorManager,
    private val torHttpClient: TorHttpClient
) {
    private var activeLoginFlow: LoginFlow? = null
    private var activeSignupFlow: SignupFlow? = null
    private var activePasswordFlow: PasswordFlow? = null
    private var activeScroller: ConversationScroller? = null
    private var activeMailbox: Mailbox? = null
    private var activeSearchScroller: SearchScroller? = null
    private var activeFallbackSearchScroller: MessageScroller? = null

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _isMailboxLoading = MutableStateFlow(false)
    val isMailboxLoading: StateFlow<Boolean> = _isMailboxLoading.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Message>>(emptyList())
    val searchResults: StateFlow<List<Message>> = _searchResults.asStateFlow()

    private val _isSearchLoading = MutableStateFlow(false)
    val isSearchLoading: StateFlow<Boolean> = _isSearchLoading.asStateFlow()

    private val decryptedMessageCache = mutableMapOf<Long, DecryptedMessage>()

    private fun ensureTorOnlineOrFail(): Result<Unit> {
        val snap = torManager.state.value
        if (!snap.status.allowsProtonTraffic || snap.httpProxyUrl == null) {
            torManager.recordBlockedDirectRequest("Proton repository call while Tor=${snap.status.label}")
            return Result.failure(
                IllegalStateException("Blocked: Tor circuit disconnected. Proton traffic is halted.")
            )
        }
        return Result.success(Unit)
    }

    private fun emptyUserBehavior(): UserBehavior = UserBehavior(
        timeOnField = emptyList(),
        clickOnField = 0u,
        copyField = emptyList(),
        pasteField = emptyList(),
        keyDownField = emptyList()
    )

    // -------------------------------------------------------------------------
    // Tor Exit IP Verification
    // -------------------------------------------------------------------------

    suspend fun verifyTorExitIp() = torHttpClient.verifyTorExitRelay()

    suspend fun newTorChallengeLoader(): Result<ChallengeLoader> = withContext(Dispatchers.IO) {
        val apiConfig = coreEngine.getCurrentApiConfigOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Tor proxy unavailable"))
        when (val res = newChallengeLoader(apiConfig, coreEngine.getAppDetails())) {
            is NewChallengeLoaderResult.Ok -> Result.success(res.v1)
            is NewChallengeLoaderResult.Error -> Result.failure(IllegalStateException("ChallengeLoader failed: ${res.v1}"))
        }
    }

    // -------------------------------------------------------------------------
    // Authentication (SRP + 2FA + Two-Password)
    // -------------------------------------------------------------------------

    suspend fun login(username: String, password: String): LoginAttemptOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext LoginAttemptOutcome.Error(it.message ?: "Tor offline") }
        activeLoginFlow?.close()
        val flow = coreEngine.createLoginFlow().getOrElse { err ->
            return@withContext LoginAttemptOutcome.Error(err.message ?: "Unable to start login")
        }
        activeLoginFlow = flow

        when (val res = flow.login(username.trim(), password, emptyUserBehavior())) {
            is LoginFlowLoginResult.Ok -> resolveLoginProgress(flow)
            is LoginFlowLoginResult.Error -> LoginAttemptOutcome.Error("Sign-in failed: ${res.v1}")
        }
    }

    suspend fun submitTotp(code: String): LoginAttemptOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext LoginAttemptOutcome.Error(it.message ?: "Tor offline") }
        val flow = activeLoginFlow ?: return@withContext LoginAttemptOutcome.Error("Login session expired. Start again.")
        when (val res = flow.submitTotp(code.trim())) {
            is LoginFlowSubmitTotpResult.Ok -> resolveLoginProgress(flow)
            is LoginFlowSubmitTotpResult.Error -> LoginAttemptOutcome.Error("2FA verification failed: ${res.v1}")
        }
    }

    suspend fun submitMailboxPassword(mailboxPassword: String): LoginAttemptOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext LoginAttemptOutcome.Error(it.message ?: "Tor offline") }
        val flow = activeLoginFlow ?: return@withContext LoginAttemptOutcome.Error("Login session expired. Start again.")
        when (val res = flow.submitMailboxPassword(mailboxPassword)) {
            is LoginFlowSubmitMailboxPasswordResult.Ok -> resolveLoginProgress(flow)
            is LoginFlowSubmitMailboxPasswordResult.Error -> LoginAttemptOutcome.Error("Mailbox password rejected: ${res.v1}")
        }
    }

    private suspend fun resolveLoginProgress(flow: LoginFlow): LoginAttemptOutcome {
        return when {
            flow.isAwaiting2fa() -> LoginAttemptOutcome.NeedsTotp
            flow.isAwaitingMailboxPassword() -> LoginAttemptOutcome.NeedsMailboxPassword
            flow.isLoggedIn() -> {
                coreEngine.completeLogin(flow).fold(
                    onSuccess = { auth ->
                        activeLoginFlow = null
                        LoginAttemptOutcome.Authenticated(auth)
                    },
                    onFailure = { err ->
                        LoginAttemptOutcome.Error(err.message ?: "Failed to finalize session")
                    }
                )
            }
            flow.isAwaitingNewPassword() -> {
                LoginAttemptOutcome.Error("This account requires setting a new password on proton.me before sign-in.")
            }
            else -> LoginAttemptOutcome.Error("Additional account verification is required by Proton.")
        }
    }

    // -------------------------------------------------------------------------
    // Registration (SignupFlow)
    // -------------------------------------------------------------------------

    suspend fun startSignupAndFetchDomains(): Result<List<String>> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        activeSignupFlow?.close()
        val flow = coreEngine.createSignupFlow().getOrElse { return@withContext Result.failure(it) }
        activeSignupFlow = flow
        when (val domains = flow.availableDomains()) {
            is SignupFlowAvailableDomainsResult.Ok -> Result.success(domains.v1)
            is SignupFlowAvailableDomainsResult.Error -> Result.failure(
                IllegalStateException("Could not load Proton domains over Tor: ${domains.v1}")
            )
        }
    }

    suspend fun signupSubmitUsername(username: String, domain: String): SignupStepOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext SignupStepOutcome.Error(it.message ?: "Tor offline") }
        val flow = activeSignupFlow ?: return@withContext SignupStepOutcome.Error("Registration session expired.")
        when (val res = flow.submitInternalUsername(username.trim(), domain, emptyUserBehavior())) {
            is SignupFlowSubmitInternalUsernameResult.Ok -> SignupStepOutcome.Updated(res.v1)
            is SignupFlowSubmitInternalUsernameResult.Error -> SignupStepOutcome.Error("Username unavailable or invalid: ${res.v1}")
        }
    }

    suspend fun signupSubmitPassword(password: String, confirmPassword: String): SignupStepOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext SignupStepOutcome.Error(it.message ?: "Tor offline") }
        val flow = activeSignupFlow ?: return@withContext SignupStepOutcome.Error("Registration session expired.")
        val token = validatePasswordWithService(flow, password).getOrElse { err ->
            return@withContext SignupStepOutcome.Error(err.message ?: "Password validation failed")
        }
        when (val res = flow.submitPassword(password, confirmPassword, token)) {
            is SignupFlowSubmitPasswordResult.Ok -> SignupStepOutcome.Updated(res.v1)
            is SignupFlowSubmitPasswordResult.Error -> SignupStepOutcome.Error("Password rejected: ${res.v1}")
        }
    }

    private suspend fun validatePasswordWithService(
        flow: SignupFlow,
        password: String
    ): Result<PasswordValidatorServiceToken> {
        val validator = flow.passwordValidator()
            ?: return Result.failure(IllegalStateException("Password validator unavailable"))
        return suspendCancellableCoroutine { cont ->
            validator.validate(
                PasswordType.MAIN,
                password,
                object : PasswordValidatorServiceCallback {
                    override fun onResults(
                        results: List<PasswordValidatorServiceResult>,
                        token: PasswordValidatorServiceToken?
                    ) {
                        val failed = results.firstOrNull { !it.isValid && !it.isOptional }
                        if (token != null && failed == null) {
                            if (cont.isActive) cont.resume(Result.success(token))
                        } else {
                            val msg = failed?.errorMessage?.ifBlank { failed.requirementMessage }
                                ?: "Password does not meet Proton security requirements."
                            if (cont.isActive) cont.resume(Result.failure(IllegalArgumentException(msg)))
                        }
                    }
                }
            )
        }
    }

    suspend fun signupSubmitRecoveryAndCreate(recoveryEmail: String?): SignupStepOutcome = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().onFailure { return@withContext SignupStepOutcome.Error(it.message ?: "Tor offline") }
        val flow = activeSignupFlow ?: return@withContext SignupStepOutcome.Error("Registration session expired.")

        if (recoveryEmail.isNullOrBlank()) {
            when (val skipRes = flow.skipRecovery(emptyUserBehavior())) {
                is SignupFlowSkipRecoveryResult.Error -> {
                    return@withContext SignupStepOutcome.Error("Unable to skip recovery: ${skipRes.v1}")
                }
                is SignupFlowSkipRecoveryResult.Ok -> Unit
            }
        } else {
            when (val recRes = flow.submitRecoveryEmail(recoveryEmail.trim(), emptyUserBehavior())) {
                is SignupFlowSubmitRecoveryEmailResult.Error -> {
                    return@withContext SignupStepOutcome.Error("Recovery email rejected: ${recRes.v1}")
                }
                is SignupFlowSubmitRecoveryEmailResult.Ok -> Unit
            }
        }

        when (val createRes = flow.create()) {
            is SignupFlowCreateResult.Error -> {
                return@withContext SignupStepOutcome.Error("Account creation failed: ${createRes.v1}")
            }
            is SignupFlowCreateResult.Ok -> Unit
        }

        when (val completeRes = flow.complete()) {
            is SignupFlowCompleteResult.Ok -> {
                activeSignupFlow = null
                coreEngine.completeSignupAndAuthenticate().fold(
                    onSuccess = { SignupStepOutcome.Completed(completeRes.v1.toString()) },
                    onFailure = { SignupStepOutcome.Error(it.message ?: "Account created, but sign-in could not be completed. Try signing in.") }
                )
            }
            is SignupFlowCompleteResult.Error -> {
                SignupStepOutcome.Error("Account finalization failed: ${completeRes.v1}")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Password Change (PasswordFlow)
    // -------------------------------------------------------------------------

    suspend fun changeAccountPassword(
        currentPassword: String,
        newPassword: String,
        totpCode: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))

        val flow = when (val res = userSession.newPasswordChangeFlow()) {
            is MailUserSessionNewPasswordChangeFlowResult.Ok -> res.v1
            is MailUserSessionNewPasswordChangeFlowResult.Error -> {
                return@withContext Result.failure(IllegalStateException("Unable to start password change: ${res.v1}"))
            }
        }
        activePasswordFlow = flow

        if (flow.getState() == SimplePasswordState.WANT_TFA) {
            val code = totpCode?.trim().orEmpty()
            if (code.isBlank()) {
                return@withContext Result.failure(IllegalStateException("2FA TOTP code required to change password."))
            }
            when (val totpRes = flow.submitTotp(code)) {
                is PasswordFlowSubmitTotpResult.Error -> {
                    return@withContext Result.failure(IllegalStateException("2FA verification failed: ${totpRes.v1}"))
                }
                is PasswordFlowSubmitTotpResult.Ok -> Unit
            }
        }

        val validator = flow.passwordValidator()
            ?: return@withContext Result.failure(IllegalStateException("Password validator unavailable"))
        val token = suspendCancellableCoroutine<Result<PasswordValidatorServiceToken>> { cont ->
            validator.validate(
                PasswordType.MAIN,
                newPassword,
                object : PasswordValidatorServiceCallback {
                    override fun onResults(
                        results: List<PasswordValidatorServiceResult>,
                        token: PasswordValidatorServiceToken?
                    ) {
                        val failed = results.firstOrNull { !it.isValid && !it.isOptional }
                        if (token != null && failed == null) {
                            if (cont.isActive) cont.resume(Result.success(token))
                        } else {
                            val msg = failed?.errorMessage?.ifBlank { failed.requirementMessage }
                                ?: "New password does not satisfy Proton rules."
                            if (cont.isActive) cont.resume(Result.failure(IllegalArgumentException(msg)))
                        }
                    }
                }
            )
        }.getOrElse { return@withContext Result.failure(it) }

        val hasMbp = (flow.hasMbp() as? PasswordFlowHasMbpResult.Ok)?.v1 == true
        if (hasMbp) {
            when (val r = flow.changeMboxPass(currentPassword, newPassword, newPassword, token)) {
                is PasswordFlowChangeMboxPassResult.Ok -> {
                    flow.close()
                    Result.success(Unit)
                }
                is PasswordFlowChangeMboxPassResult.Error -> Result.failure(IllegalStateException("Password change failed: ${r.v1}"))
            }
        } else {
            when (val r = flow.changePass(currentPassword, newPassword, newPassword, token)) {
                is PasswordFlowChangePassResult.Ok -> {
                    flow.close()
                    Result.success(Unit)
                }
                is PasswordFlowChangePassResult.Error -> Result.failure(IllegalStateException("Password change failed: ${r.v1}"))
            }
        }
    }

    // -------------------------------------------------------------------------
    // Folders, Labels, Conversations
    // -------------------------------------------------------------------------

    suspend fun loadSidebarFolders(): Result<List<FolderEntry>> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        val sidebar = Sidebar(userSession)
        val entries = mutableListOf<FolderEntry>()

        when (val sysRes = sidebar.systemLabels()) {
            is SidebarSystemLabelsResult.Ok -> {
                val ordered = sysRes.v1
                val standardOrder = listOf(
                    SystemLabel.INBOX,
                    SystemLabel.ALL_DRAFTS,
                    SystemLabel.ALL_SENT,
                    SystemLabel.STARRED,
                    SystemLabel.ARCHIVE,
                    SystemLabel.SPAM,
                    SystemLabel.TRASH,
                    SystemLabel.ALL_MAIL
                )
                for (sysLabel in standardOrder) {
                    val id = when (val idRes = resolveSystemLabelId(userSession, sysLabel)) {
                        is ResolveSystemLabelIdResult.Ok -> idRes.v1
                        else -> null
                    } ?: continue
                    val match = ordered.firstOrNull { it.id == id }
                    entries += FolderEntry(
                        id = id,
                        title = match?.name ?: defaultLabelTitle(sysLabel),
                        systemLabel = sysLabel,
                        unreadCount = match?.count?.toLong() ?: 0L
                    )
                }
            }
            is SidebarSystemLabelsResult.Error -> {
                sidebar.close()
                return@withContext Result.failure(IllegalStateException("Failed loading folders: ${sysRes.v1}"))
            }
        }

        when (val customFoldersRes = sidebar.customFolders()) {
            is SidebarCustomFoldersResult.Ok -> {
                flattenCustomFolders(customFoldersRes.v1, entries)
            }
            else -> Unit
        }

        when (val customLabelsRes = sidebar.customLabels()) {
            is SidebarCustomLabelsResult.Ok -> {
                customLabelsRes.v1.forEach { lbl ->
                    entries += FolderEntry(
                        id = lbl.id,
                        title = lbl.name,
                        unreadCount = lbl.unread.toLong(),
                        isCustomLabel = true,
                        colorHex = lbl.color.value
                    )
                }
            }
            else -> Unit
        }

        sidebar.close()
        Result.success(entries)
    }

    private fun flattenCustomFolders(folders: List<SidebarCustomFolder>, out: MutableList<FolderEntry>, depth: Int = 0) {
        for (folder in folders) {
            val prefix = if (depth > 0) "  ".repeat(depth) + "↳ " else ""
            out += FolderEntry(
                id = folder.id,
                title = prefix + folder.name,
                unreadCount = folder.unread.toLong(),
                isCustomFolder = true,
                colorHex = folder.color?.value
            )
            if (folder.children.isNotEmpty()) {
                flattenCustomFolders(folder.children, out, depth + 1)
            }
        }
    }

    private fun defaultLabelTitle(label: SystemLabel): String = when (label) {
        SystemLabel.INBOX -> "Inbox"
        SystemLabel.ALL_DRAFTS, SystemLabel.DRAFTS -> "Drafts"
        SystemLabel.ALL_SENT, SystemLabel.SENT -> "Sent"
        SystemLabel.STARRED -> "Starred"
        SystemLabel.ARCHIVE -> "Archive"
        SystemLabel.SPAM -> "Spam"
        SystemLabel.TRASH -> "Trash"
        SystemLabel.ALL_MAIL -> "All Mail"
        else -> label.name
    }

    suspend fun openFolder(labelId: Id, unreadOnly: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        _isMailboxLoading.value = true
        activeScroller?.terminate()
        activeScroller?.close()
        activeScroller = null
        activeMailbox?.close()
        activeMailbox = null

        val mailbox = when (val mbRes = newMailbox(userSession, labelId)) {
            is NewMailboxResult.Ok -> mbRes.v1
            is NewMailboxResult.Error -> {
                _isMailboxLoading.value = false
                return@withContext Result.failure(IllegalStateException("Failed opening mailbox: ${mbRes.v1}"))
            }
        }
        activeMailbox = mailbox

        val itemsBuffer = mutableListOf<Conversation>()
        val scroller = when (
            val scRes = scrollConversationsForLabel(
                mailbox,
                labelId,
                object : ConversationScrollerLiveQueryCallback {
                    override fun onUpdate(update: ConversationScrollerUpdate) {
                        when (update) {
                            is ConversationScrollerUpdate.List -> {
                                applyConversationListUpdate(itemsBuffer, update.v1)
                                _conversations.value = itemsBuffer.toList()
                                _isMailboxLoading.value = false
                            }
                            is ConversationScrollerUpdate.Status -> {
                                _isMailboxLoading.value = false
                            }
                            is ConversationScrollerUpdate.Error -> {
                                _isMailboxLoading.value = false
                            }
                            else -> Unit
                        }
                    }
                }
            )
        ) {
            is ScrollConversationsForLabelResult.Ok -> scRes.v1
            is ScrollConversationsForLabelResult.Error -> {
                _isMailboxLoading.value = false
                return@withContext Result.failure(IllegalStateException("Failed loading conversations: ${scRes.v1}"))
            }
        }

        activeScroller = scroller
        scroller.changeFilter(if (unreadOnly) ReadFilter.UNREAD else ReadFilter.ALL)
        scroller.getItems()
        scroller.fetchMore()
        Result.success(Unit)
    }

    private fun applyConversationListUpdate(
        target: MutableList<Conversation>,
        update: ConversationScrollerListUpdate
    ) {
        synchronized(target) {
            when (update) {
                is ConversationScrollerListUpdate.ReplaceRange -> {
                    val from = update.from.toInt().coerceIn(0, target.size)
                    val to = update.to.toInt().coerceIn(from, target.size)
                    if (to > from) target.subList(from, to).clear()
                    target.addAll(from, update.items)
                }
                is ConversationScrollerListUpdate.ReplaceFrom -> {
                    val idx = update.idx.toInt().coerceIn(0, target.size)
                    if (idx < target.size) target.subList(idx, target.size).clear()
                    target.addAll(update.items)
                }
                is ConversationScrollerListUpdate.ReplaceBefore -> {
                    val idx = update.idx.toInt().coerceIn(0, target.size)
                    if (idx > 0) target.subList(0, idx).clear()
                    target.addAll(0, update.items)
                }
                is ConversationScrollerListUpdate.Append -> {
                    target.addAll(update.items)
                }
                is ConversationScrollerListUpdate.None -> {
                    target.clear()
                }
            }
        }
    }

    suspend fun refreshActiveFolder(): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        _isMailboxLoading.value = true
        userSession.forceEventLoopPollAndWait()
        activeScroller?.forceRefresh()
        activeScroller?.getItems()
        _isMailboxLoading.value = false
        Result.success(Unit)
    }

    fun loadMoreConversations() {
        if (torManager.state.value.status.allowsProtonTraffic) {
            activeScroller?.fetchMore()
        }
    }

    // -------------------------------------------------------------------------
    // Conversation Reader, Bodies, Images & Attachments
    // -------------------------------------------------------------------------

    suspend fun loadConversationThread(
        conversationId: Id,
        loadRemoteImagesForMessageIds: Set<Long> = emptySet(),
        isDarkTheme: Boolean = true
    ): Result<ConversationThreadData> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val mailbox = activeMailbox
            ?: return@withContext Result.failure(IllegalStateException("No active mailbox"))

        val convAndMsgs = when (val res = fetchConversationFn(mailbox, conversationId, false)) {
            is ConversationResult.Ok -> res.v1
                ?: return@withContext Result.failure(IllegalStateException("Conversation not found"))
            is ConversationResult.Error -> {
                return@withContext Result.failure(IllegalStateException("Failed loading conversation: ${res.v1}"))
            }
        }

        val theme = if (isDarkTheme) MailTheme.DARK_MODE else MailTheme.LIGHT_MODE
        val views = convAndMsgs.messages.map { msg ->
            val decrypted = decryptedMessageCache[msg.id.value.toLong()] ?: when (
                val bodyRes = getMessageBody(mailbox, msg.id)
            ) {
                is GetMessageBodyResult.Ok -> {
                    decryptedMessageCache[msg.id.value.toLong()] = bodyRes.v1
                    bodyRes.v1
                }
                is GetMessageBodyResult.Error -> null
            }

            val showRemote = msg.id.value.toLong() in loadRemoteImagesForMessageIds
            val htmlBody = if (decrypted != null) {
                val opts = TransformOpts(
                    showBlockQuote = true,
                    hideRemoteImages = !showRemote,
                    hideEmbeddedImages = false,
                    theme = ThemeOpts(
                        currentTheme = theme,
                        themeOverride = theme,
                        supportsDarkModeViaMediaQuery = true
                    ),
                    highlightQuery = null,
                    highlightBodySpans = emptyList()
                )
                when (val out = decrypted.body(opts)) {
                    is BodyOutputResult.Ok -> out.v1.body
                    is BodyOutputResult.Error -> "<p>Unable to decrypt or transform message body: ${out.v1}</p>"
                }
            } else {
                "<p>Unable to load encrypted message body over Tor.</p>"
            }

            DecryptedMessageView(
                message = msg,
                bodyHtml = htmlBody,
                failedToDecrypt = decrypted?.failedToDecrypt() ?: false,
                attachments = decrypted?.attachments().orEmpty(),
                showRemoteImages = showRemote
            )
        }

        // Automatically mark unread messages in opened conversation as read
        val unreadIds = convAndMsgs.messages.filter { it.unread }.map { it.id }
        if (unreadIds.isNotEmpty()) {
            markConversationsAsRead(mailbox, listOf(conversationId))
        }

        Result.success(ConversationThreadData(conversation = convAndMsgs.conversation, messages = views))
    }

    suspend fun loadProxiedImage(messageId: Long, url: String): Result<AttachmentData> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val decrypted = decryptedMessageCache[messageId]
            ?: return@withContext Result.failure(IllegalStateException("Message not loaded"))
        when (val res = decrypted.loadImage(url, ImagePolicy.SAFE)) {
            is AttachmentDataResult.Ok -> Result.success(res.v1)
            is AttachmentDataResult.Error -> Result.failure(IllegalStateException("Image proxy load failed: ${res.v1}"))
        }
    }

    suspend fun downloadAttachment(attachmentId: Id): Result<DecryptedAttachment> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        when (val res = userSession.getAttachment(attachmentId)) {
            is uniffi.mail_uniffi.MailUserSessionGetAttachmentResult.Ok -> Result.success(res.v1)
            is uniffi.mail_uniffi.MailUserSessionGetAttachmentResult.Error -> {
                Result.failure(IllegalStateException("Attachment download failed: ${res.v1}"))
            }
        }
    }

    suspend fun setConversationStarred(conversationId: Id, starred: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val res = if (starred) {
            starConversations(userSession, listOf(conversationId))
        } else {
            unstarConversations(userSession, listOf(conversationId))
        }
        when (res) {
            is VoidActionResult.Ok -> Result.success(Unit)
            is VoidActionResult.Error -> Result.failure(IllegalStateException("Star update failed: ${res.v1}"))
        }
    }

    suspend fun toggleConversationRead(conversationId: Id, markRead: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val mailbox = activeMailbox
            ?: return@withContext Result.failure(IllegalStateException("No active mailbox"))
        val res = if (markRead) {
            markConversationsAsRead(mailbox, listOf(conversationId))
        } else {
            markConversationsAsUnread(mailbox, listOf(conversationId))
        }
        when (res) {
            is VoidActionResult.Ok -> Result.success(Unit)
            is VoidActionResult.Error -> Result.failure(IllegalStateException("Read status update failed: ${res.v1}"))
        }
    }

    suspend fun moveConversationToSystemFolder(
        conversationId: Id,
        destination: SystemLabel
    ): Result<Undo?> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val mailbox = activeMailbox
            ?: return@withContext Result.failure(IllegalStateException("No active mailbox"))

        val targetId = when (val idRes = resolveSystemLabelId(userSession, destination)) {
            is ResolveSystemLabelIdResult.Ok -> idRes.v1
                ?: return@withContext Result.failure(IllegalStateException("Folder ID unavailable"))
            is ResolveSystemLabelIdResult.Error -> {
                return@withContext Result.failure(IllegalStateException("Unable to resolve folder: ${idRes.v1}"))
            }
        }

        when (val moveRes = moveConversations(mailbox, targetId, listOf(conversationId))) {
            is MoveConversationsResult.Ok -> Result.success(moveRes.v1)
            is MoveConversationsResult.Error -> Result.failure(IllegalStateException("Move failed: ${moveRes.v1}"))
        }
    }

    // -------------------------------------------------------------------------
    // Composer / Drafts / Attachments / Undo Send
    // -------------------------------------------------------------------------

    suspend fun createNewDraft(mode: DraftCreateMode): Result<Draft> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        when (val res = newDraft(userSession, mode)) {
            is NewDraftResult.Ok -> Result.success(res.v1)
            is NewDraftResult.Error -> Result.failure(IllegalStateException("Cannot create draft: ${res.v1}"))
        }
    }

    suspend fun openExistingDraft(messageId: Id): Result<Draft> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        when (val res = openDraft(userSession, messageId)) {
            is OpenDraftResult.Ok -> Result.success(res.v1.draft)
            is OpenDraftResult.Error -> Result.failure(IllegalStateException("Cannot open draft: ${res.v1}"))
        }
    }

    suspend fun getSenderAddresses(draft: Draft): Pair<String, List<String>> = withContext(Dispatchers.IO) {
        when (val res = draft.listSenderAddresses()) {
            is DraftListSenderAddressesResult.Ok -> res.v1.active to res.v1.available
            else -> draft.sender() to listOf(draft.sender())
        }
    }

    suspend fun addAttachmentFromUri(draft: Draft, uri: Uri): Result<List<DraftAttachment>> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val attList = draft.attachmentList()
        val uploadDir = File(attList.attachmentUploadDirectory()).apply { mkdirs() }
        val displayName = resolveDisplayName(uri) ?: "attachment_${System.currentTimeMillis()}"
        val destFile = File(uploadDir, displayName)

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output -> input.copyTo(output) }
        } ?: return@withContext Result.failure(IllegalStateException("Unable to read selected file."))

        when (val addRes = attList.add(destFile.absolutePath, displayName)) {
            is AttachmentListAddResult.Ok -> Unit
            is AttachmentListAddResult.Error -> {
                return@withContext Result.failure(IllegalStateException("Attachment upload failed: ${addRes.v1}"))
            }
        }
        when (val listRes = attList.attachments()) {
            is AttachmentListAttachmentsResult.Ok -> Result.success(listRes.v1)
            is AttachmentListAttachmentsResult.Error -> Result.failure(IllegalStateException("Failed reading attachments: ${listRes.v1}"))
        }
    }

    suspend fun removeDraftAttachment(draft: Draft, attachmentId: Id): Result<List<DraftAttachment>> = withContext(Dispatchers.IO) {
        val attList = draft.attachmentList()
        when (val rm = attList.remove(attachmentId)) {
            is AttachmentListRemoveResult.Error -> return@withContext Result.failure(IllegalStateException("Remove failed: ${rm.v1}"))
            is AttachmentListRemoveResult.Ok -> Unit
        }
        when (val listRes = attList.attachments()) {
            is AttachmentListAttachmentsResult.Ok -> Result.success(listRes.v1)
            is AttachmentListAttachmentsResult.Error -> Result.failure(IllegalStateException("Failed reading attachments: ${listRes.v1}"))
        }
    }

    suspend fun saveDraftContent(
        draft: Draft,
        toEmails: List<String>,
        ccEmails: List<String>,
        bccEmails: List<String>,
        subject: String,
        body: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        syncRecipients(draft.toRecipients(), toEmails)
        syncRecipients(draft.ccRecipients(), ccEmails)
        syncRecipients(draft.bccRecipients(), bccEmails)

        val subjRes = draft.setSubject(subject)
        if (subjRes is VoidDraftSaveResult.Error) {
            return@withContext Result.failure(IllegalStateException("Invalid subject: ${subjRes.v1}"))
        }
        val bodyRes = draft.setBody(body)
        if (bodyRes is VoidDraftSaveResult.Error) {
            return@withContext Result.failure(IllegalStateException("Invalid message body: ${bodyRes.v1}"))
        }
        when (val saveRes = draft.save()) {
            is VoidDraftSaveResult.Ok -> Result.success(Unit)
            is VoidDraftSaveResult.Error -> Result.failure(IllegalStateException("Save draft failed: ${saveRes.v1}"))
        }
    }

    suspend fun sendDraft(
        draft: Draft,
        toEmails: List<String>,
        ccEmails: List<String>,
        bccEmails: List<String>,
        subject: String,
        body: String
    ): Result<Id?> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        saveDraftContent(draft, toEmails, ccEmails, bccEmails, subject, body)
            .getOrElse { return@withContext Result.failure(it) }

        val msgId = (draft.messageId() as? DraftMessageIdResult.Ok)?.v1
        when (val sendRes = draft.send()) {
            is VoidDraftSendResult.Ok -> Result.success(msgId)
            is VoidDraftSendResult.Error -> Result.failure(IllegalStateException("Send failed: ${sendRes.v1}"))
        }
    }

    suspend fun undoSend(messageId: Id): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        when (val res = draftUndoSend(userSession, messageId)) {
            is VoidDraftUndoSendResult.Ok -> Result.success(Unit)
            is VoidDraftUndoSendResult.Error -> Result.failure(IllegalStateException("Undo send unavailable: ${res.v1}"))
        }
    }

    suspend fun discardDraft(draft: Draft): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        when (val res = draft.discard()) {
            is VoidDraftDiscardResult.Ok -> Result.success(Unit)
            is VoidDraftDiscardResult.Error -> Result.failure(IllegalStateException("Discard failed: ${res.v1}"))
        }
    }

    private fun syncRecipients(targetList: uniffi.mail_uniffi.ComposerRecipientList, desiredEmails: List<String>) {
        val currentSingle = targetList.recipients()
            .filterIsInstance<uniffi.mail_uniffi.ComposerRecipient.Single>()
            .map { it.v1.address }
        currentSingle.forEach { targetList.removeSingleRecipient(it) }
        desiredEmails.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { email ->
            targetList.addSingleRecipient(newRecipient(email))
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    // -------------------------------------------------------------------------
    // Search & Contacts & Account Settings
    // -------------------------------------------------------------------------

    suspend fun searchMailbox(query: String): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val mailbox = activeMailbox ?: run {
            val allMailId = (resolveSystemLabelId(userSession, SystemLabel.ALL_MAIL) as? ResolveSystemLabelIdResult.Ok)?.v1
                ?: return@withContext Result.failure(IllegalStateException("Mailbox not ready"))
            (newMailbox(userSession, allMailId) as? NewMailboxResult.Ok)?.v1
                ?: return@withContext Result.failure(IllegalStateException("Unable to open search mailbox"))
        }

        val allMailId = (resolveSystemLabelId(userSession, SystemLabel.ALL_MAIL) as? ResolveSystemLabelIdResult.Ok)?.v1
            ?: mailbox.labelId()

        _isSearchLoading.value = true
        activeSearchScroller?.terminate()
        activeSearchScroller?.close()
        activeSearchScroller = null
        activeFallbackSearchScroller?.terminate()
        activeFallbackSearchScroller?.close()
        activeFallbackSearchScroller = null

        val itemsBuffer = mutableListOf<Message>()
        val searchCallback = object : MessageScrollerLiveQueryCallback {
            override fun onUpdate(update: MessageScrollerUpdate) {
                when (update) {
                    is MessageScrollerUpdate.List -> {
                        applyMessageListUpdate(itemsBuffer, update.v1)
                        _searchResults.value = itemsBuffer.toList()
                        _isSearchLoading.value = false
                    }
                    is MessageScrollerUpdate.Status -> _isSearchLoading.value = false
                    is MessageScrollerUpdate.Error -> _isSearchLoading.value = false
                    else -> Unit
                }
            }
        }

        when (
            val res = uniffi.mail_uniffi.scrollerLocalSearch(
                mailbox,
                PaginatorSearchOptions(query.trim()),
                searchCallback
            )
        ) {
            is uniffi.mail_uniffi.ScrollerLocalSearchResult.Ok -> {
                activeSearchScroller = res.v1
                res.v1.getItems()
                res.v1.fetchMore()
            }
            is uniffi.mail_uniffi.ScrollerLocalSearchResult.Error -> {
                val fallback = scrollMessagesForLabel(
                    mailbox,
                    allMailId,
                    object : MessageScrollerLiveQueryCallback {
                        override fun onUpdate(update: MessageScrollerUpdate) {
                            if (update is MessageScrollerUpdate.List) {
                                applyMessageListUpdate(itemsBuffer, update.v1)
                                val q = query.trim().lowercase()
                                _searchResults.value = itemsBuffer.filter {
                                    it.subject.lowercase().contains(q) ||
                                        it.sender.address.lowercase().contains(q) ||
                                        it.sender.name.lowercase().contains(q)
                                }
                                _isSearchLoading.value = false
                            }
                        }
                    }
                )
                when (fallback) {
                    is ScrollMessagesForLabelResult.Ok -> {
                        activeFallbackSearchScroller = fallback.v1
                        fallback.v1.getItems()
                        fallback.v1.fetchMore()
                    }
                    is ScrollMessagesForLabelResult.Error -> {
                        _isSearchLoading.value = false
                        return@withContext Result.failure(IllegalStateException("Search failed: ${res.v1}"))
                    }
                }
            }
        }
        Result.success(Unit)
    }

    private fun applyMessageListUpdate(
        target: MutableList<Message>,
        update: MessageScrollerListUpdate
    ) {
        synchronized(target) {
            when (update) {
                is MessageScrollerListUpdate.ReplaceRange -> {
                    val from = update.from.toInt().coerceIn(0, target.size)
                    val to = update.to.toInt().coerceIn(from, target.size)
                    if (to > from) target.subList(from, to).clear()
                    target.addAll(from, update.items)
                }
                is MessageScrollerListUpdate.ReplaceFrom -> {
                    val idx = update.idx.toInt().coerceIn(0, target.size)
                    if (idx < target.size) target.subList(idx, target.size).clear()
                    target.addAll(update.items)
                }
                is MessageScrollerListUpdate.ReplaceBefore -> {
                    val idx = update.idx.toInt().coerceIn(0, target.size)
                    if (idx > 0) target.subList(0, idx).clear()
                    target.addAll(0, update.items)
                }
                is MessageScrollerListUpdate.Append -> target.addAll(update.items)
                is MessageScrollerListUpdate.None -> target.clear()
            }
        }
    }

    suspend fun loadContacts(): Result<List<ContactEntry>> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        return@withContext when (val res = uniffi.mail_uniffi.contactList(userSession)) {
            is ContactListResult.Ok -> {
                val contacts = res.v1.flatMap { group ->
                    group.items.mapNotNull { item ->
                        when (item) {
                            is ContactItemType.Contact -> ContactEntry(
                                id = item.v1.id.value.toLong(),
                                name = item.v1.name,
                                emails = item.v1.emails.map { it.email },
                                isProton = item.v1.emails.any { it.isProton }
                            )
                            is ContactItemType.Device -> ContactEntry(
                                id = item.v1.id.hashCode().toLong(),
                                name = item.v1.name,
                                emails = item.v1.emails,
                                isProton = false
                            )
                            is ContactItemType.Group -> null
                        }
                    }
                }
                Result.success(contacts)
            }
            is ContactListResult.Error -> Result.failure(IllegalStateException("Failed loading contacts: ${res.v1}"))
        }
    }

    suspend fun loadAccountProfile(): Result<AccountProfileInfo> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))

        val details = (userSession.accountDetails() as? MailUserSessionAccountDetailsResult.Ok)?.v1
        val user = (userSession.user() as? MailUserSessionUserResult.Ok)?.v1
        val userId = (userSession.userId() as? uniffi.mail_uniffi.MailUserSessionUserIdResult.Ok)?.v1 ?: ""

        val settings = customSettings(userSession)
        val sig = (settings.mobileSignature() as? CustomSettingsMobileSignatureResult.Ok)?.v1
        settings.close()

        Result.success(
            AccountProfileInfo(
                userId = userId,
                displayName = details?.name ?: user?.displayName ?: "Proton User",
                email = details?.email ?: user?.email.orEmpty(),
                usedSpaceBytes = user?.usedSpace ?: 0L,
                maxSpaceBytes = user?.maxSpace ?: 0L,
                mobileSignatureEnabled = sig?.status == MobileSignatureStatus.ENABLED,
                mobileSignatureText = sig?.body.orEmpty()
            )
        )
    }

    suspend fun saveMobileSignature(enabled: Boolean, text: String): Result<Unit> = withContext(Dispatchers.IO) {
        ensureTorOnlineOrFail().getOrElse { return@withContext Result.failure(it) }
        val userSession = coreEngine.currentUserSession
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val settings = customSettings(userSession)
        val enableRes = settings.setMobileSignatureEnabled(enabled)
        if (enableRes is CustomSettingsSetMobileSignatureEnabledResult.Error) {
            settings.close()
            return@withContext Result.failure(IllegalStateException("Signature toggle failed: ${enableRes.v1}"))
        }
        val bodyRes = settings.setMobileSignature(text)
        settings.close()
        when (bodyRes) {
            is CustomSettingsSetMobileSignatureResult.Ok -> Result.success(Unit)
            is CustomSettingsSetMobileSignatureResult.Error -> Result.failure(IllegalStateException("Signature save failed: ${bodyRes.v1}"))
        }
    }
}
