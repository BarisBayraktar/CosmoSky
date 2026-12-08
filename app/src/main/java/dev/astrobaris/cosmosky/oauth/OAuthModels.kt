package dev.astrobaris.cosmosky.oauth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

open class OAuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

class OAuthNetworkException(message: String, cause: Throwable? = null) : OAuthException(message, cause)

class OAuthSessionExpiredException(message: String, cause: Throwable? = null) : OAuthException(message, cause)

class OAuthPermissionUpgradeDeclinedException(
    val requestedCapabilities: Set<CosmoSkyCapability>,
    message: String,
    cause: Throwable? = null,
) : OAuthException(message, cause)

@Serializable
data class ProtectedResourceMetadata(
    val resource: String,
    @SerialName("authorization_servers")
    val authorizationServers: List<String> = emptyList(),
)

@Serializable
data class AuthorizationServerMetadata(
    val issuer: String,
    @SerialName("authorization_endpoint")
    val authorizationEndpoint: String,
    @SerialName("token_endpoint")
    val tokenEndpoint: String,
    @SerialName("pushed_authorization_request_endpoint")
    val pushedAuthorizationRequestEndpoint: String? = null,
    @SerialName("revocation_endpoint")
    val revocationEndpoint: String? = null,
    @SerialName("response_types_supported")
    val responseTypesSupported: List<String>? = null,
    @SerialName("grant_types_supported")
    val grantTypesSupported: List<String>? = null,
    @SerialName("code_challenge_methods_supported")
    val codeChallengeMethodsSupported: List<String>? = null,
    @SerialName("token_endpoint_auth_methods_supported")
    val tokenEndpointAuthMethodsSupported: List<String>? = null,
    @SerialName("token_endpoint_auth_signing_alg_values_supported")
    val tokenEndpointAuthSigningAlgValuesSupported: List<String>? = null,
    @SerialName("scopes_supported")
    val scopesSupported: List<String>? = null,
    @SerialName("dpop_signing_alg_values_supported")
    val dpopSigningAlgValuesSupported: List<String>? = null,
    @SerialName("authorization_response_iss_parameter_supported")
    val authorizationResponseIssParameterSupported: Boolean? = null,
    @SerialName("require_pushed_authorization_requests")
    val requirePushedAuthorizationRequests: Boolean? = null,
    @SerialName("client_id_metadata_document_supported")
    val clientIdMetadataDocumentSupported: Boolean? = null,
)

@Serializable
data class ParResponse(
    @SerialName("request_uri")
    val requestUri: String,
    @SerialName("expires_in")
    val expiresIn: Long = 0L,
)

@Serializable
data class TokenResponse(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("token_type")
    val tokenType: String,
    @SerialName("refresh_token")
    val refreshToken: String? = null,
    @SerialName("expires_in")
    val expiresIn: Long? = null,
    val scope: String? = null,
    val sub: String? = null,
)

@Serializable
data class OAuthErrorResponse(
    val error: String = "",
    @SerialName("error_description")
    val errorDescription: String? = null,
)

@Serializable
data class DidDocument(
    val id: String,
    val alsoKnownAs: List<String> = emptyList(),
    val service: List<DidService> = emptyList(),
)

@Serializable
data class DidService(
    val id: String,
    val type: String,
    val serviceEndpoint: String,
)

@Serializable
data class ResolveHandleResponse(
    val did: String,
)

@Serializable
data class PendingOAuthRequest(
    val state: String,
    val codeVerifier: String,
    val issuer: String,
    val tokenEndpoint: String,
    val revocationEndpoint: String? = null,
    val expectedDid: String? = null,
    val expectedHandle: String? = null,
    val expectedPdsUrl: String? = null,
    val loginHint: String? = null,
    val authServerDpopNonce: String? = null,
    val isPermissionUpgrade: Boolean = false,
    val requestedUpgradeCapabilities: List<CosmoSkyCapability> = emptyList(),
    val createdAtEpochSec: Long,
)

@Serializable
data class OAuthSession(
    val did: String,
    val handle: String? = null,
    val pdsUrl: String,
    val issuer: String,
    val tokenEndpoint: String,
    val revocationEndpoint: String? = null,
    val accessToken: String,
    val refreshToken: String? = null,
    val scope: String? = null,
    val grantedScopes: Set<String> = emptySet(),
    val expiresAtEpochSec: Long? = null,
    val authServerDpopNonce: String? = null,
    val pdsDpopNonce: String? = null,
) {
    val effectiveGrantedScopes: Set<String>
        get() = if (grantedScopes.isNotEmpty()) grantedScopes else PermissionManager.parseScopes(scope)

    val grantedCapabilities: Set<CosmoSkyCapability>
        get() = PermissionManager.grantedCapabilities(effectiveGrantedScopes)

    fun hasCapability(capability: CosmoSkyCapability): Boolean =
        PermissionManager.hasCapability(effectiveGrantedScopes, capability)

    fun isExpiredOrExpiringSoon(nowEpochSec: Long, leewaySec: Long = 60L): Boolean {
        val exp = expiresAtEpochSec ?: return false
        return nowEpochSec + leewaySec >= exp
    }
}
