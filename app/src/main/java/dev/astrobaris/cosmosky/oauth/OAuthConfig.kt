package dev.astrobaris.cosmosky.oauth

import dev.astrobaris.cosmosky.BuildConfig
import java.net.URI

data class OAuthConfig(
    val clientId: String,
    val redirectUri: String,
    val initialScope: String = PermissionManager.initialScopeString(),
) {
    val isConfigured: Boolean
        get() = validate().isSuccess

    fun validate(): Result<Unit> {
        if (clientId.isBlank() || redirectUri.isBlank()) {
            return Result.failure(
                OAuthException(
                    "OAuth client metadata is not configured. Set cosmosky.oauthClientId and cosmosky.oauthRedirectUri in gradle.properties.",
                ),
            )
        }
        val parsedScopes = PermissionManager.parseScopes(initialScope)
        if (parsedScopes.any { PermissionManager.isTransitionalScope(it) }) {
            return Result.failure(OAuthException("Broad transitional OAuth scopes are forbidden in CosmoSky."))
        }
        if (PermissionManager.INITIAL_SCOPES.any { it !in parsedScopes }) {
            return Result.failure(OAuthException("Initial OAuth scope must include required base ATProto read and notification permissions."))
        }

        val clientUri = runCatching { URI(clientId) }.getOrNull()
            ?: return Result.failure(OAuthException("Invalid OAuth client_id URI."))
        if (!clientUri.scheme.equals("https", ignoreCase = true) || clientUri.host.isNullOrBlank() || clientUri.path.isNullOrBlank()) {
            return Result.failure(OAuthException("OAuth client_id must be an HTTPS URL pointing to client-metadata.json."))
        }

        val parsedRedirect = runCatching { URI(redirectUri) }.getOrNull()
            ?: return Result.failure(OAuthException("Invalid OAuth redirect_uri."))
        val redirectScheme = parsedRedirect.scheme?.lowercase()
            ?: return Result.failure(OAuthException("OAuth redirect_uri must have a scheme."))

        if (redirectScheme == "https") {
            if (!parsedRedirect.host.equals(clientUri.host, ignoreCase = true) || parsedRedirect.path.isNullOrBlank()) {
                return Result.failure(OAuthException("HTTPS redirect_uri must share the client_id host and include a path."))
            }
            return Result.success(Unit)
        }

        // Native ATProto custom scheme rule (RFC 8252 + ATProto OAuth spec):
        // scheme must match the reversed DNS labels of client_id host, followed by single-slash ":/<path>".
        val expectedScheme = clientUri.host.lowercase().split('.').reversed().joinToString(".")
        if (redirectScheme != expectedScheme) {
            return Result.failure(
                OAuthException("Native redirect_uri scheme '$redirectScheme' must match reverse-domain '$expectedScheme' of client_id."),
            )
        }
        if (redirectUri.contains("://")) {
            return Result.failure(
                OAuthException("Native ATProto custom-scheme redirect_uri must use a single slash (e.g. $expectedScheme:/callback)."),
            )
        }
        val pathPart = redirectUri.substringAfter(':', "")
        if (!pathPart.startsWith("/") || pathPart.length < 2) {
            return Result.failure(OAuthException("Native redirect_uri must include a path such as /callback."))
        }
        return Result.success(Unit)
    }

    /**
     * Fail-closed exact redirect URI structure validation.
     * Accepts only URIs whose scheme, authority/host/port, and raw path exactly match
     * the configured [redirectUri], allowing variable query parameters only.
     * Never accepts a URI merely because it contains `code` or `error`.
     */
    fun matchesRedirectUri(callbackUri: String?): Boolean {
        val configured = redirectUri.trim()
        val candidate = callbackUri?.trim().orEmpty()
        if (configured.isEmpty() || candidate.isEmpty()) return false

        val expected = runCatching { URI(configured) }.getOrNull() ?: return false
        val actual = runCatching { URI(candidate) }.getOrNull() ?: return false

        if (expected.isOpaque || actual.isOpaque) return false
        val expectedScheme = expected.scheme?.takeIf { it.isNotBlank() } ?: return false
        val actualScheme = actual.scheme?.takeIf { it.isNotBlank() } ?: return false
        if (!actualScheme.equals(expectedScheme, ignoreCase = true)) return false

        // Reject embedded credentials or fragments on OAuth authorization code callbacks.
        if (actual.rawUserInfo != null || expected.rawUserInfo != null) return false
        if (actual.rawFragment != null) return false

        val expectedAuthority = expected.rawAuthority
        val actualAuthority = actual.rawAuthority
        if (expectedAuthority == null) {
            // Hostless native single-slash URI (e.g. page.codefloe.barisbayraktar:/callback):
            // must have no authority and must not use double/triple-slash "://".
            if (actualAuthority != null) return false
            val actualSchemeSpecific = actual.rawSchemeSpecificPart.substringBefore('?')
            val expectedSchemeSpecific = expected.rawSchemeSpecificPart.substringBefore('?')
            if (actualSchemeSpecific.startsWith("//")) return false
            if (actualSchemeSpecific != expectedSchemeSpecific) return false
        } else {
            if (actualAuthority == null) return false
            if (!actual.host.equals(expected.host, ignoreCase = true)) return false
            if (actual.port != expected.port) return false
        }

        val expectedPath = expected.rawPath?.takeIf { it.isNotEmpty() } ?: return false
        val actualPath = actual.rawPath ?: return false
        return actualPath == expectedPath
    }

    companion object {
        fun fromBuildConfig(): OAuthConfig = OAuthConfig(
            clientId = BuildConfig.OAUTH_CLIENT_ID.trim(),
            redirectUri = BuildConfig.OAUTH_REDIRECT_URI.trim(),
        )
    }
}
