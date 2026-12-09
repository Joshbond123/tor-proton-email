package com.example.proton

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.mail_uniffi.ChallengeNotifier
import uniffi.mail_uniffi.ChallengePayload
import uniffi.mail_uniffi.ChallengeResponse
import uniffi.mail_uniffi.ChallengeServer

data class PendingHumanVerification(
    val baseUrl: String,
    val path: String,
    val verificationToken: String,
    val methods: List<String>,
    val queryParams: List<Pair<String, String>>,
    val alternativeHost: String?,
    val originalHost: String?
)

class TorChallengeNotifier : ChallengeNotifier {

    private val _pendingChallenge = MutableStateFlow<PendingHumanVerification?>(null)
    val pendingChallenge: StateFlow<PendingHumanVerification?> = _pendingChallenge.asStateFlow()

    @Volatile
    private var activeDeferred: CompletableDeferred<ChallengeResponse>? = null

    override suspend fun onChallenge(
        server: ChallengeServer,
        payload: ChallengePayload
    ): ChallengeResponse {
        val deferred = CompletableDeferred<ChallengeResponse>()
        activeDeferred?.cancel()
        activeDeferred = deferred

        val baseUrl = if (server.doh()) {
            "${server.scheme()}://${server.resolvedHost()}"
        } else {
            payload.base()
        }

        val queryList = payload.query()
            .filter { it.`val` != null }
            .map { it.key to it.`val`!! }

        _pendingChallenge.value = PendingHumanVerification(
            baseUrl = baseUrl,
            path = payload.path(),
            verificationToken = payload.token(),
            methods = payload.methods(),
            queryParams = queryList,
            alternativeHost = server.resolvedHost().takeIf { server.doh() },
            originalHost = runCatching { java.net.URI(payload.base()).host }.getOrNull()
                ?.takeIf { server.doh() }
        )

        return try {
            deferred.await()
        } finally {
            _pendingChallenge.value = null
            if (activeDeferred === deferred) {
                activeDeferred = null
            }
        }
    }

    fun submitSuccess(token: String, tokenType: String) {
        activeDeferred?.complete(ChallengeResponse.Success(token = token, ttype = tokenType))
    }

    fun cancel() {
        activeDeferred?.complete(ChallengeResponse.Cancelled)
    }

    fun fail() {
        activeDeferred?.complete(ChallengeResponse.Failure)
    }
}
