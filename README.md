# CosmoSky

**Free/libre social networking for ATProto.**

CosmoSky is an independent, GPL-3.0-or-later Android client for ATProto/Bluesky, with a FOSS-first notification design and no Firebase, analytics, ads, or proprietary SDKs.

## Version
0.1.0 (pre-alpha)

## Features
- Kotlin + Jetpack Compose + Material 3 with **Material You** dynamic color on Android 12+ and Cosmic Latte (`#FFF8E7`) fallback theme on Android 8–11
- Adaptive & themed launcher icon + monochrome notification icon
- Native-app **ATProto OAuth 2.1** with **progressive granular permissions**:
  - Handle / DID / PDS discovery with full ATProto Authorization Server metadata validation and mandatory bidirectional handle verification (`handle -> DID` and `DID document -> handle`)
  - PKCE (`S256`), PAR (Pushed Authorization Request), and hardware-backed Android Keystore `ES256` **DPoP** with mandatory `DPoP-Nonce` enforcement across PAR, token, refresh, and PDS calls
  - RFC 9207 `iss` validation, constant-time `state` validation, and post-exchange DID (`sub`) -> PDS -> issuer verification
  - **Minimal initial grant**: `atproto`, `include:app.bsky.authViewAll?aud=did:web:api.bsky.app%23bsky_appview`, and `include:app.bsky.authManageNotifications?aud=did:web:api.bsky.app%23bsky_appview`
  - **Progressive optional upgrades** requested only when first invoked:
    - Create posts (`include:app.bsky.authCreatePosts?aud=did:web:api.bsky.app%23bsky_appview`)
    - Media upload (`blob:*/*`)
    - Delete own content (`include:app.bsky.authDeleteContent`)
    - Likes & reposts (`repo:app.bsky.feed.like?action=create&action=delete` + `repo:app.bsky.feed.repost?action=create&action=delete`)
    - Follow / unfollow (`repo:app.bsky.graph.follow?action=create&action=delete`)
    - Profile editing (`include:app.bsky.authManageProfile`)
    - Direct messages (`include:chat.bsky.authFullChatClient?aud=did:web:api.bsky.chat%23bsky_chat`)
  - Features are gated strictly on **granted scopes** returned by the authorization server; declining an optional upgrade preserves the active session
  - Single-flight refresh token rotation preserving granted permissions and RFC 7009 revocation + local key/session wipe on sign-out
- Encrypted asynchronous token/session storage via Jetpack DataStore + Android Keystore AES-256-GCM (with corruption recovery and Android 12+ `dataExtractionRules` blocking cloud & D2D transfer)
- Firebase-free Android notifications with **UnifiedPush** (`org.unifiedpush.android:connector`) + **WorkManager** periodic polling fallback against the DPoP-authenticated OAuth session (with `BigTextStyle`, actor avatars, group summaries, and deep-linking)
- Release R8 shrinking/obfuscation (`isMinifyEnabled = true`, `isShrinkResources = true`)
- Package/application ID: `dev.astrobaris.cosmosky`

## Notification Architecture (UnifiedPush + Polling Fallback)
- **UnifiedPush (Instant FOSS Push):** CosmoSky supports UnifiedPush distributors (such as ntfy, Sunup, or NextPush) via `ATProto → optional/self-hostable CosmoSky notification bridge → UnifiedPush distributor → CosmoSky`. Incoming wakeups immediately trigger an expedited PDS poll over the device's own DPoP OAuth session. A configured bridge learns your ATProto DID and UnifiedPush endpoint so it can wake CosmoSky. It never receives your OAuth tokens, DPoP keys, posts, messages, or notification contents.
- **WorkManager Polling Fallback:** When UnifiedPush is not configured, Android WorkManager polls the PDS periodically (15-minute minimum interval; Android Doze and battery scheduling may delay delivery, so polling alone is best-effort rather than instant push).

## AI Disclosure
This project started from genuine problems I personally encountered and wanted to solve and share with others. I am an astrophysics student with no prior Android app development experience, so CosmoSky was developed with substantial AI assistance under my direction, testing, review, and iteration.

For transparency, I host my AI-assisted software projects on CodeFloe, with a GitHub mirror where applicable, rather than on Codeberg. I reserve my Codeberg account for research and software that is non-AI-assisted or only lightly AI-assisted.

CosmoSky remains free/libre software: its source code is public, its use of AI assistance is openly disclosed, and community review and contributions are welcome.

## Security guarantee
CosmoSky never collects, transmits, logs, or stores the user's Bluesky/PDS password. Authentication occurs exclusively through the user's PDS OAuth authorization page in the system browser / Custom Tabs.

## Configuring OAuth metadata
Publish `client-metadata.json` (see `docs/client-metadata.example.json`) advertising all scopes CosmoSky may progressively request, while initial sign-in sends only the minimal read + notifications subset. Configure `cosmosky.oauthClientId` and `cosmosky.oauthRedirectUri` in `gradle.properties` (or pass `-P` flags to Gradle).

## Build, Test & Lint
Requires JDK 17+ and Android SDK (compileSdk 35).

```bash
./gradlew clean assembleDebug testDebugUnitTest lintDebug lintRelease assembleRelease
```

## License
GNU General Public License v3.0 or later (`GPL-3.0-or-later`). See `LICENSE`.
