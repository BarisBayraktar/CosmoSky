package dev.astrobaris.cosmosky.oauth

import dev.astrobaris.cosmosky.data.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.channels.UnresolvedAddressException

/**
 * Native-app ATProto OAuth 2.1 client implementing:
 * - PDS / Authorization Server discovery with full ATProto metadata compliance
 * - Mandatory bidirectional handle verification (handle -> DID and DID doc -> handle)
 * - Progressive granular OAuth permissions via [PermissionManager]
 * - PKCE (S256)
 * - PAR (Pushed Authorization Requests) with mandatory DPoP-Nonce enforcement
 * - DPoP (ES256) with automatic DPoP-Nonce retry and rejection of missing DPoP-Nonce headers
 * - RFC 9207 `iss` and constant-time `state` callback validation
 * - Mandatory base-permission enforcement (`atproto` + read + notifications) on initial, upgrade, and refresh tokens
 * - Post-exchange DID (`sub`) -> PDS -> issuer authority verification
 * - Single-flight refresh token rotation preserving granted permission state
 * - RFC 7009 token revocation + local key/session wipe
 *
 * CosmoSky never collects, transmits, logs, or stores user passwords.
 */
class AtProtoOAuthClient(
    private val config: OAuthConfig,
    private val httpClient: HttpClient,
    private val discovery: AtProtoDiscovery,
    private val dpop: DpopProofGenerator,
    private val sessionStore: SessionStore,
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val refreshMutex = Mutex()
    private val errorJson = Json { ignoreUnknownKeys = true }

    /**
     * Initiates initial sign-in requesting ONLY the minimal base permissions
     * (`atproto` + read-only content + notifications).
     */
    suspend fun startAuthorization(identifierOrServer: String): String {
        config.validate().getOrThrow()

        val target = discovery.discoverTarget(identifierOrServer)
        return sendParAndSavePending(
            authServer = target.authServer,
            requestedScope = config.initialScope,
            expectedDid = target.expectedDid,
            expectedHandle = target.expectedHandle,
            expectedPdsUrl = target.expectedPdsUrl,
            loginHint = target.loginHint,
            initialNonce = null,
            isPermissionUpgrade = false,
            requestedUpgradeCapabilities = emptyList(),
        )
    }

    /**
     * Initiates a progressive OAuth permission upgrade for an already signed-in user.
     * Requests only the currently granted scopes plus [additionalCapabilities].
     * Leaves the existing session untouched until the upgrade callback completes successfully.
     */
    suspend fun startPermissionUpgrade(additionalCapabilities: Set<CosmoSkyCapability>): String {
        config.validate().getOrThrow()

        val activeSession = sessionStore.getSession()
            ?: throw OAuthSessionExpiredException("Sign in before requesting additional permissions.")

        val optionalTargets = additionalCapabilities.filterNot { it.isRequiredBase }.toSet()
        if (optionalTargets.isEmpty()) {
            throw OAuthException("No optional capabilities selected for permission upgrade.")
        }

        val authServer = discovery.fetchAuthorizationServerMetadata(activeSession.issuer)
        val upgradeScope = PermissionManager.buildUpgradeScopeString(
            currentlyGrantedScopes = activeSession.effectiveGrantedScopes,
            additionalCapabilities = optionalTargets,
        )

        return sendParAndSavePending(
            authServer = authServer,
            requestedScope = upgradeScope,
            expectedDid = activeSession.did,
            expectedHandle = activeSession.handle,
            expectedPdsUrl = activeSession.pdsUrl,
            loginHint = activeSession.handle ?: activeSession.did,
            initialNonce = activeSession.authServerDpopNonce,
            isPermissionUpgrade = true,
            requestedUpgradeCapabilities = optionalTargets.toList(),
        )
    }

    private suspend fun sendParAndSavePending(
        authServer: AuthorizationServerMetadata,
        requestedScope: String,
        expectedDid: String?,
        expectedHandle: String?,
        expectedPdsUrl: String?,
        loginHint: String?,
        initialNonce: String?,
        isPermissionUpgrade: Boolean,
        requestedUpgradeCapabilities: List<CosmoSkyCapability>,
    ): String {
        val parEndpoint = authServer.pushedAuthorizationRequestEndpoint
            ?: throw OAuthException("Authorization server missing PAR endpoint.")

        val parsedRequested = PermissionManager.parseScopes(requestedScope)
        if (parsedRequested.any { PermissionManager.isTransitionalScope(it) }) {
            throw OAuthException("Broad transitional scopes are not permitted.")
        }

        val state = Pkce.generateState()
        val codeVerifier = Pkce.generateCodeVerifier()
        val codeChallenge = Pkce.deriveCodeChallenge(codeVerifier)

        val form = Parameters.build {
            append("client_id", config.clientId)
            append("redirect_uri", config.redirectUri)
            append("response_type", "code")
            append("scope", requestedScope)
            append("state", state)
            append("code_challenge", codeChallenge)
            append("code_challenge_method", "S256")
            loginHint?.let { append("login_hint", it) }
        }

        val (parResponse, parNonce) = executeDpopFormPost<ParResponse>(
            url = parEndpoint,
            formParameters = form,
            initialNonce = initialNonce,
        )

        val pending = PendingOAuthRequest(
            state = state,
            codeVerifier = codeVerifier,
            issuer = AtProtoDiscovery.normalizeHttpsOrigin(authServer.issuer),
            tokenEndpoint = authServer.tokenEndpoint,
            revocationEndpoint = authServer.revocationEndpoint,
            expectedDid = expectedDid,
            expectedHandle = expectedHandle,
            expectedPdsUrl = expectedPdsUrl,
            loginHint = loginHint,
            authServerDpopNonce = parNonce,
            isPermissionUpgrade = isPermissionUpgrade,
            requestedUpgradeCapabilities = requestedUpgradeCapabilities,
            createdAtEpochSec = clockEpochSec(),
        )
        sessionStore.savePendingRequest(pending)

        val encodedClientId = URLEncoder.encode(config.clientId, "UTF-8")
        val encodedRequestUri = URLEncoder.encode(parResponse.requestUri, "UTF-8")
        val separator = if ('?' in authServer.authorizationEndpoint) '&' else '?'
        return "${authServer.authorizationEndpoint}${separator}client_id=$encodedClientId&request_uri=$encodedRequestUri"
    }

    suspend fun handleCallback(callbackUri: String): OAuthSession {
        config.validate().getOrThrow()

        // Fail closed on redirect URI scheme, authority, and path BEFORE touching pending OAuth state.
        if (!config.matchesRedirectUri(callbackUri)) {
            throw OAuthException("OAuth callback URI does not match configured redirect URI.")
        }

        val params = parseQueryParameters(callbackUri)

        // Non-destructive peek: validate state and issuer before consuming pending OAuth state so
        // malicious or forged callbacks (including error callbacks) cannot cancel an active flow.
        val peeked = sessionStore.peekPendingRequest()
            ?: throw OAuthException("No pending OAuth sign-in request found. Please start sign-in again.")

        val returnedState = params["state"]?.takeIf { it.isNotBlank() }
            ?: throw OAuthException("Missing 'state' parameter in OAuth callback.")
        if (!Pkce.constantTimeEquals(returnedState, peeked.state)) {
            throw OAuthException("OAuth 'state' mismatch. Sign-in rejected.")
        }

        val error = params["error"]?.takeIf { it.isNotBlank() }
        val returnedIss = params["iss"]?.takeIf { it.isNotBlank() }
        if (returnedIss != null) {
            if (AtProtoDiscovery.normalizeHttpsOrigin(returnedIss) != peeked.issuer) {
                throw OAuthException("OAuth 'iss' mismatch. Potential mix-up attack rejected.")
            }
        } else if (error == null) {
            throw OAuthException("Missing RFC 9207 'iss' parameter in OAuth callback.")
        }

        // State and redirect URI are verified: atomically consume the matching pending request.
        val pending = sessionStore.consumePendingRequestIfStateMatches(returnedState)
            ?: throw OAuthException("No pending OAuth sign-in request found. Please start sign-in again.")

        if (error != null) {
            val desc = params["error_description"]
            val reason = if (desc.isNullOrBlank()) "Authorization declined ($error)." else "Authorization declined ($error): $desc"
            if (pending.isPermissionUpgrade) {
                // Keep existing session active and functional when an optional upgrade is denied.
                throw OAuthPermissionUpgradeDeclinedException(
                    requestedCapabilities = pending.requestedUpgradeCapabilities.toSet(),
                    message = reason,
                )
            }
            throw OAuthException(reason)
        }

        if (clockEpochSec() - pending.createdAtEpochSec > PENDING_REQUEST_TTL_SECONDS) {
            throw OAuthException("Sign-in request expired. Please try signing in again.")
        }

        val code = params["code"]?.takeIf { it.isNotBlank() }
            ?: throw OAuthException("Missing authorization 'code' in OAuth callback.")

        val form = Parameters.build {
            append("grant_type", "authorization_code")
            append("code", code)
            append("redirect_uri", config.redirectUri)
            append("client_id", config.clientId)
            append("code_verifier", pending.codeVerifier)
        }

        val (tokenResponse, latestNonce) = executeDpopFormPost<TokenResponse>(
            url = pending.tokenEndpoint,
            formParameters = form,
            initialNonce = pending.authServerDpopNonce,
        )

        if (!tokenResponse.tokenType.equals("DPoP", ignoreCase = true)) {
            throw OAuthException("Expected DPoP token_type from ATProto authorization server, got '${tokenResponse.tokenType}'.")
        }

        val grantedScopes = PermissionManager.validateReturnedScopes(
            scopeString = tokenResponse.scope,
            isRefresh = false,
        )

        val sub = tokenResponse.sub?.takeIf { it.isNotBlank() }
            ?: throw OAuthException("Token response missing required 'sub' (DID).")
        val verifiedDid = AtProtoDiscovery.validateDid(sub)
        if (pending.expectedDid != null && verifiedDid != pending.expectedDid) {
            throw OAuthException("Token subject '$verifiedDid' does not match requested account '${pending.expectedDid}'.")
        }

        // Verify the DID's authoritative PDS explicitly trusts the issuer and enforce bidirectional handle binding.
        val authority = discovery.verifyAccountAuthority(
            did = verifiedDid,
            expectedIssuer = pending.issuer,
            expectedHandle = pending.expectedHandle,
        )

        val existingSession = if (pending.isPermissionUpgrade) sessionStore.getSession() else null
        val preservedPdsNonce = if (existingSession != null && existingSession.did == verifiedDid && existingSession.pdsUrl == authority.pdsUrl) {
            existingSession.pdsDpopNonce
        } else {
            null
        }

        val expiresAt = tokenResponse.expiresIn?.let { clockEpochSec() + it }
        val session = OAuthSession(
            did = verifiedDid,
            handle = authority.verifiedHandle,
            pdsUrl = authority.pdsUrl,
            issuer = pending.issuer,
            tokenEndpoint = pending.tokenEndpoint,
            revocationEndpoint = pending.revocationEndpoint,
            accessToken = tokenResponse.accessToken,
            refreshToken = tokenResponse.refreshToken,
            scope = grantedScopes.joinToString(" "),
            grantedScopes = grantedScopes,
            expiresAtEpochSec = expiresAt,
            authServerDpopNonce = latestNonce,
            pdsDpopNonce = preservedPdsNonce,
        )
        sessionStore.saveSession(session)
        return session
    }

    suspend fun getValidSession(): OAuthSession {
        val current = sessionStore.getSession()
            ?: throw OAuthSessionExpiredException("Not signed in.")
        return if (current.isExpiredOrExpiringSoon(clockEpochSec())) {
            refreshSession(current)
        } else {
            current
        }
    }

    suspend fun refreshSession(staleSession: OAuthSession): OAuthSession = refreshMutex.withLock {
        val latest = sessionStore.getSession()
            ?: throw OAuthSessionExpiredException("Session was cleared.")

        // Another coroutine already refreshed the token while we were waiting on the mutex.
        if (latest.accessToken != staleSession.accessToken && !latest.isExpiredOrExpiringSoon(clockEpochSec())) {
            return@withLock latest
        }

        val refreshToken = latest.refreshToken
            ?: throw OAuthSessionExpiredException("Session expired and no refresh token is available.")

        val form = Parameters.build {
            append("grant_type", "refresh_token")
            append("refresh_token", refreshToken)
            append("client_id", config.clientId)
        }

        val (tokenResponse, latestNonce) = try {
            executeDpopFormPost<TokenResponse>(
                url = latest.tokenEndpoint,
                formParameters = form,
                initialNonce = latest.authServerDpopNonce,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: OAuthSessionExpiredException) {
            throw e
        } catch (e: OAuthException) {
            throw e
        } catch (e: Exception) {
            if (isTransientNetworkError(e)) {
                throw OAuthNetworkException("Network unavailable while refreshing session.", e)
            }
            throw OAuthException("Token refresh failed: ${e.message}", e)
        }

        if (!tokenResponse.tokenType.equals("DPoP", ignoreCase = true)) {
            throw OAuthException("Expected DPoP token_type on refresh, got '${tokenResponse.tokenType}'.")
        }
        val grantedScopes = PermissionManager.validateReturnedScopes(
            scopeString = tokenResponse.scope,
            isRefresh = true,
        )
        if (tokenResponse.sub != null && tokenResponse.sub != latest.did) {
            throw OAuthSessionExpiredException("Refreshed token subject mismatch.")
        }

        val updated = latest.copy(
            accessToken = tokenResponse.accessToken,
            refreshToken = tokenResponse.refreshToken ?: latest.refreshToken,
            scope = grantedScopes.joinToString(" "),
            grantedScopes = grantedScopes,
            expiresAtEpochSec = tokenResponse.expiresIn?.let { clockEpochSec() + it },
            authServerDpopNonce = latestNonce,
        )
        sessionStore.saveSession(updated)
        updated
    }

    /**
     * Best-effort RFC 7009 token revocation followed by unconditional local session and key wipe.
     */
    suspend fun revokeAndSignOut() {
        val session = sessionStore.getSession()
        try {
            val revocationEndpoint = session?.revocationEndpoint
            if (revocationEndpoint != null) {
                val tokenToRevoke = session.refreshToken ?: session.accessToken
                val hint = if (session.refreshToken != null) "refresh_token" else "access_token"
                revokeTokenBestEffort(
                    revocationEndpoint = revocationEndpoint,
                    token = tokenToRevoke,
                    tokenTypeHint = hint,
                    initialNonce = session.authServerDpopNonce,
                )
            }
        } finally {
            withContext(NonCancellable) {
                sessionStore.clearAll()
                dpop.resetKey()
            }
        }
    }

    private suspend fun revokeTokenBestEffort(
        revocationEndpoint: String,
        token: String,
        tokenTypeHint: String,
        initialNonce: String?,
    ) {
        val form = Parameters.build {
            append("client_id", config.clientId)
            append("token", token)
            append("token_type_hint", tokenTypeHint)
        }
        try {
            var nonce = initialNonce
            repeat(2) { attempt ->
                val proof = dpop.createProof(httpMethod = "POST", url = revocationEndpoint, nonce = nonce)
                try {
                    httpClient.submitForm(url = revocationEndpoint, formParameters = form) {
                        header("DPoP", proof)
                    }
                    return
                } catch (e: ClientRequestException) {
                    val serverNonce = e.response.headers["DPoP-Nonce"]?.trim()?.takeIf { it.isNotEmpty() }
                    if (attempt == 0 && serverNonce != null && isUseDpopNonceError(e.response)) {
                        nonce = serverNonce
                    } else {
                        return
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Revocation is best-effort; local session and DPoP key are still wiped in finally.
        }
    }

    private suspend inline fun <reified T> executeDpopFormPost(
        url: String,
        formParameters: Parameters,
        initialNonce: String?,
    ): Pair<T, String> {
        var nonce = initialNonce
        var lastError: Throwable? = null

        repeat(2) { attempt ->
            val proof = dpop.createProof(httpMethod = "POST", url = url, nonce = nonce)
            try {
                val response = httpClient.submitForm(url = url, formParameters = formParameters) {
                    header("DPoP", proof)
                }
                val responseNonce = response.headers["DPoP-Nonce"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw OAuthException("Authorization server response missing required DPoP-Nonce header.")
                return response.body<T>() to responseNonce
            } catch (e: CancellationException) {
                throw e
            } catch (e: OAuthException) {
                throw e
            } catch (e: ClientRequestException) {
                val serverNonce = e.response.headers["DPoP-Nonce"]?.trim()?.takeIf { it.isNotEmpty() }
                val oauthError = parseOAuthError(e.response)
                if (oauthError.error == "use_dpop_nonce") {
                    if (serverNonce == null) {
                        throw OAuthException("Authorization server requested use_dpop_nonce without a DPoP-Nonce header.", e)
                    }
                    if (attempt == 0) {
                        nonce = serverNonce
                        lastError = e
                    } else {
                        throw OAuthException("Authorization server rejected DPoP proof after nonce retry.", e)
                    }
                } else if (oauthError.error == "invalid_grant") {
                    throw OAuthSessionExpiredException(
                        oauthError.errorDescription ?: "OAuth session expired (invalid_grant).",
                        e,
                    )
                } else {
                    val detail = listOfNotNull(
                        oauthError.error.takeIf { it.isNotBlank() },
                        oauthError.errorDescription?.takeIf { it.isNotBlank() },
                    ).joinToString(": ")
                    throw OAuthException(
                        if (detail.isNotBlank()) detail else "OAuth server rejected request (HTTP ${e.response.status.value}).",
                        e,
                    )
                }
            }
        }
        throw OAuthException("OAuth request failed after DPoP nonce retry.", lastError)
    }

    private suspend fun isUseDpopNonceError(response: HttpResponse): Boolean =
        parseOAuthError(response).error == "use_dpop_nonce"

    private suspend fun parseOAuthError(response: HttpResponse): OAuthErrorResponse {
        val text = runCatching { response.bodyAsText() }.getOrDefault("")
        return runCatching { errorJson.decodeFromString<OAuthErrorResponse>(text) }
            .getOrDefault(OAuthErrorResponse())
    }

    companion object {
        private const val PENDING_REQUEST_TTL_SECONDS = 600L

        fun isTransientNetworkError(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 12) {
                if (current is OAuthNetworkException ||
                    current is IOException ||
                    current is UnresolvedAddressException ||
                    current is HttpRequestTimeoutException
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }

        fun parseQueryParameters(uriString: String): Map<String, String> {
            val rawQuery = runCatching { URI(uriString).rawQuery }.getOrNull()
                ?: uriString.substringAfter('?', "").substringBefore('#')
            if (rawQuery.isBlank()) return emptyMap()
            return buildMap {
                for (pair in rawQuery.split('&')) {
                    if (pair.isEmpty()) continue
                    val idx = pair.indexOf('=')
                    if (idx < 0) {
                        put(URLDecoder.decode(pair, "UTF-8"), "")
                    } else {
                        val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                        val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                        put(key, value)
                    }
                }
            }
        }
    }
}
