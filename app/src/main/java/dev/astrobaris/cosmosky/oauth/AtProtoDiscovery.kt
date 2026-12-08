package dev.astrobaris.cosmosky.oauth

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import java.net.URI

data class DiscoveredOAuthTarget(
    val authServer: AuthorizationServerMetadata,
    val expectedDid: String? = null,
    val expectedHandle: String? = null,
    val expectedPdsUrl: String? = null,
    val loginHint: String? = null,
)

data class ResolvedDidIdentity(
    val did: String,
    val pdsUrl: String,
    val primaryHandle: String?,
)

data class VerifiedAccountAuthority(
    val did: String,
    val pdsUrl: String,
    val verifiedHandle: String?,
)

class AtProtoDiscovery(
    private val httpClient: HttpClient,
    private val plcDirectoryOrigin: String = "https://plc.directory",
    private val handleResolverOrigin: String = "https://public.api.bsky.app",
) {
    /**
     * Resolves a user-supplied PDS/entryway URL (e.g. https://bsky.social), DID, or ATProto handle
     * into validated OAuth Authorization Server metadata.
     *
     * When a handle is supplied, mandatory bidirectional verification is enforced:
     * 1. handle -> DID (HTTPS well-known or XRPC resolveHandle)
     * 2. DID document -> first valid `at://<handle>` in `alsoKnownAs` MUST match the handle.
     */
    suspend fun discoverTarget(rawInput: String): DiscoveredOAuthTarget {
        val trimmed = rawInput.trim().removePrefix("@")
        if (trimmed.isEmpty()) {
            throw OAuthException("Enter your handle (e.g. alice.bsky.social) or PDS URL (e.g. https://bsky.social).")
        }

        if (trimmed.startsWith("https://", ignoreCase = true)) {
            val origin = normalizeHttpsOrigin(trimmed)
            val authServer = discoverFromServerOrigin(origin)
            return DiscoveredOAuthTarget(authServer = authServer)
        }

        if (trimmed.startsWith("http://", ignoreCase = true)) {
            throw OAuthException("Cleartext HTTP servers are not allowed. Use an HTTPS PDS URL or handle.")
        }

        if (trimmed.startsWith("did:")) {
            val validDid = validateDid(trimmed)
            val identity = resolveDidIdentity(validDid)
            val authServer = discoverFromPds(identity.pdsUrl)
            return DiscoveredOAuthTarget(
                authServer = authServer,
                expectedDid = validDid,
                expectedPdsUrl = identity.pdsUrl,
                loginHint = validDid,
            )
        }

        val normalizedHandle = validateHandle(trimmed)
        val did = resolveHandleToDid(normalizedHandle)
        val identity = resolveDidIdentity(did)
        if (identity.primaryHandle != normalizedHandle) {
            throw OAuthException(
                "Bidirectional handle verification failed: DID '$did' does not declare 'at://$normalizedHandle' as its primary handle.",
            )
        }

        val authServer = discoverFromPds(identity.pdsUrl)
        return DiscoveredOAuthTarget(
            authServer = authServer,
            expectedDid = did,
            expectedHandle = normalizedHandle,
            expectedPdsUrl = identity.pdsUrl,
            loginHint = normalizedHandle,
        )
    }

    /**
     * Post-token-exchange security check required by ATProto OAuth:
     * 1. Resolves the token's `sub` DID -> DID document -> `#atproto_pds`
     * 2. Verifies the PDS's `/.well-known/oauth-protected-resource` explicitly trusts `expectedIssuer`
     * 3. Enforces bidirectional handle verification (`handle -> DID` and `DID document -> handle`):
     *    - If `expectedHandle` was requested, both directions MUST match or sign-in is rejected.
     *    - Otherwise, a display handle is populated ONLY if the DID document's primary `alsoKnownAs`
     *      handle forward-resolves back to `did`.
     */
    suspend fun verifyAccountAuthority(
        did: String,
        expectedIssuer: String,
        expectedHandle: String? = null,
    ): VerifiedAccountAuthority {
        val validDid = validateDid(did)
        val identity = resolveDidIdentity(validDid)
        val resourceMeta = fetchProtectedResourceMetadata(identity.pdsUrl)
        val normalizedExpectedIssuer = normalizeHttpsOrigin(expectedIssuer)
        val trustedIssuers = resourceMeta.authorizationServers.map { normalizeHttpsOrigin(it) }
        if (normalizedExpectedIssuer !in trustedIssuers) {
            throw OAuthException("Authorization server '$normalizedExpectedIssuer' is not authorized for PDS '${identity.pdsUrl}'.")
        }

        val verifiedHandle = if (expectedHandle != null) {
            val normalizedExpected = validateHandle(expectedHandle)
            if (identity.primaryHandle != normalizedExpected) {
                throw OAuthException(
                    "Bidirectional handle verification failed: DID '$validDid' does not declare 'at://$normalizedExpected' as its primary handle.",
                )
            }
            val forwardDid = resolveHandleToDid(normalizedExpected)
            if (forwardDid != validDid) {
                throw OAuthException(
                    "Bidirectional handle verification failed: handle '$normalizedExpected' resolved to '$forwardDid' instead of '$validDid'.",
                )
            }
            normalizedExpected
        } else {
            val claimed = identity.primaryHandle
            if (claimed != null) {
                val forwardDid = try {
                    resolveHandleToDid(claimed)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (forwardDid == validDid) claimed else null
            } else {
                null
            }
        }

        return VerifiedAccountAuthority(
            did = validDid,
            pdsUrl = identity.pdsUrl,
            verifiedHandle = verifiedHandle,
        )
    }

    suspend fun resolveHandleToDid(handle: String): String {
        val normalized = validateHandle(handle)

        // First try standard HTTPS well-known DID endpoint on the handle domain itself.
        val wellKnownDid = try {
            val response = httpClient.get("https://$normalized/.well-known/atproto-did")
            if (response.status.isSuccess()) {
                val candidate = response.bodyAsText().trim()
                if (candidate.startsWith("did:plc:") || candidate.startsWith("did:web:")) candidate else null
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (wellKnownDid != null) return validateDid(wellKnownDid)

        // Fallback to public read-only XRPC resolveHandle for DNS-TXT handles (e.g. *.bsky.social).
        val resolverOrigin = normalizeHttpsOrigin(handleResolverOrigin)
        val resolved: ResolveHandleResponse = try {
            httpClient.get("$resolverOrigin/xrpc/com.atproto.identity.resolveHandle") {
                parameter("handle", normalized)
            }.body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OAuthException("Could not resolve handle '$normalized'.", e)
        }
        return validateDid(resolved.did)
    }

    suspend fun resolveDidIdentity(did: String): ResolvedDidIdentity {
        val validDid = validateDid(did)
        val docUrl = when {
            validDid.startsWith("did:plc:") -> "${normalizeHttpsOrigin(plcDirectoryOrigin)}/$validDid"
            validDid.startsWith("did:web:") -> {
                val domain = validDid.removePrefix("did:web:")
                if (domain.isBlank() || domain.contains('/') || domain.contains(':')) {
                    throw OAuthException("Unsupported did:web identifier '$validDid'.")
                }
                "https://$domain/.well-known/did.json"
            }
            else -> throw OAuthException("Unsupported DID method: '$validDid'.")
        }

        val doc: DidDocument = try {
            httpClient.get(docUrl).body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OAuthException("Failed to fetch DID document for '$validDid'.", e)
        }

        if (doc.id != validDid) {
            throw OAuthException("DID document id '${doc.id}' does not match requested DID '$validDid'.")
        }

        val pdsService = doc.service.firstOrNull {
            it.id == "#atproto_pds" || it.id == "$validDid#atproto_pds" || it.type == "AtprotoPersonalDataServer"
        } ?: throw OAuthException("DID document for '$validDid' has no #atproto_pds service endpoint.")

        return ResolvedDidIdentity(
            did = validDid,
            pdsUrl = normalizeHttpsOrigin(pdsService.serviceEndpoint),
            primaryHandle = extractPrimaryHandle(doc),
        )
    }

    suspend fun discoverFromPds(pdsOrigin: String): AuthorizationServerMetadata {
        val protectedMeta = fetchProtectedResourceMetadata(pdsOrigin)
        val issuer = protectedMeta.authorizationServers.firstOrNull()
            ?: throw OAuthException("PDS '$pdsOrigin' advertised no authorization servers.")
        return fetchAuthorizationServerMetadata(issuer)
    }

    private suspend fun discoverFromServerOrigin(origin: String): AuthorizationServerMetadata {
        // Server URL may be either a PDS (with oauth-protected-resource) or directly an Entryway/AS.
        val protectedMeta = try {
            fetchProtectedResourceMetadata(origin)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val issuer = protectedMeta?.authorizationServers?.firstOrNull() ?: origin
        return fetchAuthorizationServerMetadata(issuer)
    }

    suspend fun fetchProtectedResourceMetadata(pdsOrigin: String): ProtectedResourceMetadata {
        val normalizedOrigin = normalizeHttpsOrigin(pdsOrigin)
        val meta: ProtectedResourceMetadata = try {
            httpClient.get("$normalizedOrigin/.well-known/oauth-protected-resource").body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OAuthException("Failed to load OAuth protected resource metadata from '$normalizedOrigin'.", e)
        }
        if (normalizeHttpsOrigin(meta.resource) != normalizedOrigin) {
            throw OAuthException("Protected resource metadata mismatch: expected '$normalizedOrigin', got '${meta.resource}'.")
        }
        return meta
    }

    suspend fun fetchAuthorizationServerMetadata(issuerUrl: String): AuthorizationServerMetadata {
        val normalizedIssuer = normalizeHttpsOrigin(issuerUrl)
        val meta: AuthorizationServerMetadata = try {
            httpClient.get("$normalizedIssuer/.well-known/oauth-authorization-server").body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OAuthException("Failed to load OAuth authorization server metadata from '$normalizedIssuer'.", e)
        }
        validateAuthorizationServerMetadata(meta, normalizedIssuer)
        return meta
    }

    /**
     * Strict validation against the ATProto OAuth Authorization Server Metadata specification.
     */
    fun validateAuthorizationServerMetadata(meta: AuthorizationServerMetadata, expectedIssuer: String) {
        if (normalizeHttpsOrigin(meta.issuer) != expectedIssuer) {
            throw OAuthException("Authorization server issuer mismatch: expected '$expectedIssuer', got '${meta.issuer}'.")
        }
        validateHttpsUrl(meta.authorizationEndpoint, "authorization_endpoint")
        validateHttpsUrl(meta.tokenEndpoint, "token_endpoint")
        val par = meta.pushedAuthorizationRequestEndpoint
            ?: throw OAuthException("Authorization server metadata missing required 'pushed_authorization_request_endpoint'.")
        validateHttpsUrl(par, "pushed_authorization_request_endpoint")
        meta.revocationEndpoint?.let { validateHttpsUrl(it, "revocation_endpoint") }

        val responseTypes = meta.responseTypesSupported
        if (responseTypes == null || "code" !in responseTypes) {
            throw OAuthException("Authorization server metadata must advertise 'response_types_supported' containing 'code'.")
        }

        val grantTypes = meta.grantTypesSupported
        if (grantTypes == null || "authorization_code" !in grantTypes || "refresh_token" !in grantTypes) {
            throw OAuthException("Authorization server metadata must advertise 'grant_types_supported' containing 'authorization_code' and 'refresh_token'.")
        }

        val pkceMethods = meta.codeChallengeMethodsSupported
        if (pkceMethods == null || "S256" !in pkceMethods) {
            throw OAuthException("Authorization server metadata must advertise 'code_challenge_methods_supported' containing 'S256'.")
        }

        val tokenAuthMethods = meta.tokenEndpointAuthMethodsSupported
        if (tokenAuthMethods == null || "none" !in tokenAuthMethods || "private_key_jwt" !in tokenAuthMethods) {
            throw OAuthException("Authorization server metadata must advertise 'token_endpoint_auth_methods_supported' containing 'none' and 'private_key_jwt'.")
        }

        val tokenAuthSigningAlgs = meta.tokenEndpointAuthSigningAlgValuesSupported
        if (tokenAuthSigningAlgs == null || "ES256" !in tokenAuthSigningAlgs) {
            throw OAuthException("Authorization server metadata must advertise 'token_endpoint_auth_signing_alg_values_supported' containing 'ES256'.")
        }

        val scopes = meta.scopesSupported
        if (scopes == null || "atproto" !in scopes) {
            throw OAuthException("Authorization server metadata must advertise 'scopes_supported' containing 'atproto'.")
        }

        val dpopAlgs = meta.dpopSigningAlgValuesSupported
        if (dpopAlgs == null || "ES256" !in dpopAlgs) {
            throw OAuthException("Authorization server metadata must advertise 'dpop_signing_alg_values_supported' containing 'ES256'.")
        }

        if (meta.authorizationResponseIssParameterSupported != true) {
            throw OAuthException("Authorization server metadata must set 'authorization_response_iss_parameter_supported' to true.")
        }

        if (meta.requirePushedAuthorizationRequests != true) {
            throw OAuthException("Authorization server metadata must set 'require_pushed_authorization_requests' to true.")
        }

        if (meta.clientIdMetadataDocumentSupported != true) {
            throw OAuthException("Authorization server metadata must set 'client_id_metadata_document_supported' to true.")
        }
    }

    companion object {
        private val HANDLE_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")
        private val DID_REGEX = Regex("^did:(plc:[a-z2-7]{24}|web:[a-zA-Z0-9.-]+)$")

        /**
         * Per ATProto Identity spec: the first syntactically valid `at://<handle>` URI
         * in `alsoKnownAs` is the authoritative claimed handle; subsequent entries are ignored.
         */
        fun extractPrimaryHandle(doc: DidDocument): String? {
            for (entry in doc.alsoKnownAs) {
                if (!entry.startsWith("at://", ignoreCase = true)) continue
                val candidate = entry.substring(5).lowercase()
                if (HANDLE_REGEX.matches(candidate)) {
                    return candidate
                }
            }
            return null
        }

        fun validateHandle(handle: String): String {
            val normalized = handle.trim().removePrefix("@").lowercase()
            if (normalized.length > 253 || !HANDLE_REGEX.matches(normalized)) {
                throw OAuthException("Invalid ATProto handle '$handle'.")
            }
            return normalized
        }

        fun validateDid(did: String): String {
            val trimmed = did.trim()
            if (!DID_REGEX.matches(trimmed)) {
                throw OAuthException("Invalid ATProto DID '$did'.")
            }
            return trimmed
        }

        fun normalizeHttpsOrigin(rawUrl: String): String {
            val uri = validateHttpsUrl(rawUrl, "origin")
            val host = uri.host.lowercase()
            val portSuffix = if (uri.port != -1 && uri.port != 443) ":${uri.port}" else ""
            return "https://$host$portSuffix"
        }

        fun validateHttpsUrl(rawUrl: String, label: String): URI {
            val uri = runCatching { URI(rawUrl.trim()) }.getOrNull()
                ?: throw OAuthException("Malformed URL for $label.")
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw OAuthException("Non-HTTPS URL rejected for $label.")
            }
            if (uri.host.isNullOrBlank()) {
                throw OAuthException("Missing host in URL for $label.")
            }
            if (!uri.userInfo.isNullOrBlank()) {
                throw OAuthException("Embedded credentials rejected in URL for $label.")
            }
            return uri
        }
    }
}
