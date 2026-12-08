package dev.astrobaris.cosmosky

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.astrobaris.cosmosky.data.ActivitySubscription
import dev.astrobaris.cosmosky.data.AppearancePreferences
import dev.astrobaris.cosmosky.data.AtProtoApiException
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.CachedAccountSnapshot
import dev.astrobaris.cosmosky.data.CachedFeedSource
import dev.astrobaris.cosmosky.data.ConvoView
import dev.astrobaris.cosmosky.data.FeedGeneratorView
import dev.astrobaris.cosmosky.data.FeedItem
import dev.astrobaris.cosmosky.data.ImageCompressor
import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostReplyRef
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.PostViewer
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.ProfileViewer
import dev.astrobaris.cosmosky.data.ReplyGateRule
import dev.astrobaris.cosmosky.data.StrongRef
import dev.astrobaris.cosmosky.data.ThemeMode
import dev.astrobaris.cosmosky.data.ThreadNode
import dev.astrobaris.cosmosky.data.UnifiedPushState
import dev.astrobaris.cosmosky.data.UploadedPostImage
import dev.astrobaris.cosmosky.data.UploadedPostVideo
import dev.astrobaris.cosmosky.data.extractSavedFeedOrder
import dev.astrobaris.cosmosky.data.extractUserInterests
import dev.astrobaris.cosmosky.data.isPostAtUri
import dev.astrobaris.cosmosky.data.sanitizeWebUrl
import dev.astrobaris.cosmosky.notifications.NotificationWorker
import dev.astrobaris.cosmosky.notifications.UnifiedPushManager
import dev.astrobaris.cosmosky.oauth.AtProtoOAuthClient
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.oauth.OAuthException
import dev.astrobaris.cosmosky.oauth.OAuthPermissionUpgradeDeclinedException
import dev.astrobaris.cosmosky.oauth.OAuthSession
import dev.astrobaris.cosmosky.oauth.OAuthSessionExpiredException
import dev.astrobaris.cosmosky.ui.screens.ChatUiState
import dev.astrobaris.cosmosky.ui.screens.ComposerImageAttachment
import dev.astrobaris.cosmosky.ui.screens.ComposerState
import dev.astrobaris.cosmosky.ui.screens.ComposerVideoAttachment
import dev.astrobaris.cosmosky.ui.screens.EditProfileState
import dev.astrobaris.cosmosky.ui.screens.EditableProfileLink
import dev.astrobaris.cosmosky.ui.screens.ProfileFeedTab
import dev.astrobaris.cosmosky.ui.screens.ProfileUiState
import dev.astrobaris.cosmosky.ui.screens.SearchUiState
import dev.astrobaris.cosmosky.ui.screens.ThreadUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class FeedSourceKind {
    TIMELINE,
    CUSTOM_FEED,
    LIST_FEED,
}

data class FeedSource(
    val id: String,
    val title: String,
    val feedUri: String? = null, // null = Following timeline
    val kind: FeedSourceKind = if (feedUri == null) FeedSourceKind.TIMELINE else FeedSourceKind.CUSTOM_FEED,
)

enum class MediaPickerRequest {
    COMPOSER_IMAGES,
    COMPOSER_CAMERA,
    COMPOSER_VIDEO,
    EDIT_PROFILE_AVATAR,
    EDIT_PROFILE_BANNER,
}

sealed interface OverlayDestination {
    data class Thread(val state: ThreadUiState) : OverlayDestination
    data class ExternalProfile(val state: ProfileUiState) : OverlayDestination
    data object Settings : OverlayDestination
}

sealed interface PendingCapabilityAction {
    data class OpenComposer(
        val replyTo: PostView? = null,
        val quotedPost: PostView? = null,
        val launchMedia: MediaPickerRequest? = null,
    ) : PendingCapabilityAction
    data class LaunchMediaInComposer(val picker: MediaPickerRequest) : PendingCapabilityAction
    data class ToggleLike(val post: PostView) : PendingCapabilityAction
    data class ToggleRepost(val post: PostView) : PendingCapabilityAction
    data class DeletePost(val post: PostView) : PendingCapabilityAction
    data class ToggleFollow(val profile: Profile) : PendingCapabilityAction
    data class StartDirectMessage(val profile: Profile) : PendingCapabilityAction
    data object SaveProfileEdit : PendingCapabilityAction
    data object LoadChat : PendingCapabilityAction
}

data class CosmoSkyUiState(
    val isInitializing: Boolean = true,
    val session: OAuthSession? = null,
    val currentUserProfile: Profile? = null,
    val grantedCapabilities: Set<CosmoSkyCapability> = emptySet(),
    val appearance: AppearancePreferences = AppearancePreferences(),
    val unifiedPush: UnifiedPushState = UnifiedPushState(),
    val oauthConfigured: Boolean = false,
    val oauthConfigIssue: String? = null,
    val identifierInput: String = "https://bsky.social",
    val isAuthorizing: Boolean = false,
    val isOffline: Boolean = false,

    // Navigation
    val selectedTab: Int = MainActivity.TAB_HOME,
    val backStack: List<OverlayDestination> = emptyList(),
    val showFeedsSheet: Boolean = false,

    // Home Feed
    val feedSources: List<FeedSource> = defaultFeedSources(),
    val savedFeedSources: List<FeedSource> = emptyList(),
    val selectedFeedId: String = FEED_ID_FOLLOWING,
    val isLoadingFeed: Boolean = false,
    val isLoadingMoreFeed: Boolean = false,
    val posts: List<FeedItem> = emptyList(),
    val feedCursor: String? = null,

    // Notifications
    val isLoadingNotifications: Boolean = false,
    val isLoadingMoreNotifications: Boolean = false,
    val notifications: List<NotificationItem> = emptyList(),
    val notificationSubjectPosts: Map<String, PostView> = emptyMap(),
    val notificationsCursor: String? = null,
    val unreadNotificationCount: Int = 0,

    // Search / Discover
    val search: SearchUiState = SearchUiState(),

    // Chat
    val chat: ChatUiState = ChatUiState(),

    // Own Profile tab + Edit Profile modal
    val ownProfile: ProfileUiState = ProfileUiState(),
    val editProfile: EditProfileState = EditProfileState(),

    // Composer & media pickers
    val composer: ComposerState = ComposerState(),
    val pendingMediaPicker: MediaPickerRequest? = null,

    // Progressive permission & banners
    val pendingUpgradePrompt: CosmoSkyCapability? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingAuthUrl: String? = null,
) {
    companion object {
        const val FEED_ID_FOLLOWING = "following"
        const val DISCOVER_FEED_URI = "at://did:plc:z72i7hdynmk6r22z27h6tvur/app.bsky.feed.generator/whats-hot"

        fun defaultFeedSources(): List<FeedSource> = listOf(
            FeedSource(id = DISCOVER_FEED_URI, title = "Discover", feedUri = DISCOVER_FEED_URI),
            FeedSource(id = FEED_ID_FOLLOWING, title = "Following", feedUri = null),
        )
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = AppContainer.get(application)

    private val _uiState = MutableStateFlow(
        CosmoSkyUiState(
            oauthConfigured = container.oauthConfig.isConfigured,
            oauthConfigIssue = container.oauthConfig.validate().exceptionOrNull()?.message,
        ),
    )
    val uiState: StateFlow<CosmoSkyUiState> = _uiState.asStateFlow()

    private var lastLoadedDid: String? = null
    private var hasLoadedUserPreferences: Boolean = false
    private var pendingCapabilityAction: PendingCapabilityAction? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var offlineDebounceJob: Job? = null
    private var autoReconnectJob: Job? = null

    init {
        registerConnectivityObserver()

        viewModelScope.launch {
            container.localCache.appearanceFlow.collect { prefs ->
                _uiState.update { it.copy(appearance = prefs) }
            }
        }

        viewModelScope.launch {
            container.localCache.unifiedPushFlow.collect { upState ->
                _uiState.update { it.copy(unifiedPush = upState) }
            }
        }

        viewModelScope.launch {
            container.sessionStore.getSession()
            container.sessionStore.sessionFlow.collect { session ->
                _uiState.update { state ->
                    if (session == null) {
                        CosmoSkyUiState(
                            isInitializing = false,
                            appearance = state.appearance,
                            oauthConfigured = state.oauthConfigured,
                            oauthConfigIssue = state.oauthConfigIssue,
                            identifierInput = state.identifierInput,
                            errorMessage = state.errorMessage,
                        )
                    } else {
                        state.copy(
                            isInitializing = false,
                            session = session,
                            grantedCapabilities = session.grantedCapabilities,
                            ownProfile = state.ownProfile.copy(
                                actor = session.did,
                                fallbackHandle = session.handle ?: state.ownProfile.fallbackHandle,
                            ),
                        )
                    }
                }
                if (session != null && session.did != lastLoadedDid) {
                    lastLoadedDid = session.did
                    hasLoadedUserPreferences = false
                    hydrateFromCacheThenLoad(session)
                } else if (session == null) {
                    lastLoadedDid = null
                    hasLoadedUserPreferences = false
                    pendingCapabilityAction = null
                }
            }
        }
    }

    private fun registerConnectivityObserver() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                offlineDebounceJob?.cancel()
                val state = _uiState.value
                if (state.isOffline && state.session != null) {
                    autoReconnectJob?.cancel()
                    _uiState.update { it.copy(isOffline = false) }
                    retryAfterReconnect()
                }
            }

            override fun onLost(network: Network) {
                // Debounce briefly so Wi-Fi <-> Cellular <-> VPN handovers never flash false offline states.
                offlineDebounceJob?.cancel()
                offlineDebounceJob = viewModelScope.launch {
                    delay(1_800L)
                    if (!hasActiveInternet(cm)) {
                        _uiState.update { it.copy(isOffline = true) }
                    }
                }
            }
        }
        networkCallback = callback
        runCatching {
            // Use default network callback (API 24+) so background/secondary interface teardowns do not fire false onLost.
            cm.registerDefaultNetworkCallback(callback)
        }
    }

    private fun hasActiveInternet(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun scheduleAutoReconnectIfOnline() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        if (!hasActiveInternet(cm)) return
        if (autoReconnectJob?.isActive == true) return
        autoReconnectJob = viewModelScope.launch {
            delay(4_500L)
            if (_uiState.value.isOffline && _uiState.value.session != null && hasActiveInternet(cm)) {
                retryAfterReconnect()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        offlineDebounceJob?.cancel()
        autoReconnectJob?.cancel()
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        networkCallback?.let { cb -> runCatching { cm?.unregisterNetworkCallback(cb) } }
        networkCallback = null
    }

    fun retryAfterReconnect() {
        val session = _uiState.value.session ?: return
        autoReconnectJob?.cancel()
        _uiState.update { it.copy(isOffline = false, errorMessage = null) }
        if (!hasLoadedUserPreferences || _uiState.value.currentUserProfile == null) {
            loadInitialAccountData(session)
        } else {
            refreshFeed()
        }
        if (_uiState.value.selectedTab == MainActivity.TAB_PROFILE) {
            loadOwnProfile(session.did)
        }
        if (_uiState.value.selectedTab == MainActivity.TAB_SEARCH && _uiState.value.search.suggestedAccounts.isEmpty()) {
            loadDiscoverSurface()
        }
    }

    // --- Appearance ---

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.localCache.setThemeMode(mode) }
    }

    fun setUseMaterialYou(enabled: Boolean) {
        viewModelScope.launch { container.localCache.setUseMaterialYou(enabled) }
    }

    // --- UnifiedPush (Instant FOSS Push + WorkManager fallback) ---

    fun enableUnifiedPush(distributorPackage: String) {
        viewModelScope.launch {
            container.localCache.updateUnifiedPushState {
                it.copy(
                    enabled = true,
                    distributorPackage = distributorPackage,
                    statusMessage = "Registering with distributor…",
                )
            }
            UnifiedPushManager.enableWithDistributor(getApplication(), distributorPackage)
        }
    }

    fun disableUnifiedPush() {
        viewModelScope.launch {
            UnifiedPushManager.disable(getApplication())
            container.localCache.updateUnifiedPushState {
                it.copy(
                    enabled = false,
                    distributorPackage = null,
                    endpointUrl = null,
                    statusMessage = "Disabled · Using polling fallback",
                )
            }
            NotificationWorker.schedule(getApplication())
        }
    }

    fun saveAndSyncUnifiedPushBridge(rawBridgeUrl: String) {
        val trimmed = rawBridgeUrl.trim()
        viewModelScope.launch {
            if (trimmed.isEmpty()) {
                container.localCache.updateUnifiedPushState {
                    it.copy(
                        bridgeUrl = "",
                        statusMessage = if (it.endpointUrl != null) "Connected (manual endpoint)" else it.statusMessage,
                    )
                }
                return@launch
            }

            val validUrl = UnifiedPushManager.validateHttpsBridgeUrl(trimmed)
            if (validUrl == null) {
                _uiState.update { it.copy(errorMessage = "Bridge URL must be a valid HTTPS URL.") }
                return@launch
            }

            container.localCache.updateUnifiedPushState {
                it.copy(bridgeUrl = validUrl, statusMessage = "Syncing with bridge…")
            }

            val upState = container.localCache.getUnifiedPushState()
            val session = _uiState.value.session
            val endpoint = upState.endpointUrl
            if (session != null && endpoint != null) {
                val res = UnifiedPushManager.registerEndpointWithBridge(
                    httpClient = container.httpClient,
                    bridgeUrl = validUrl,
                    did = session.did,
                    endpointUrl = endpoint,
                )
                container.localCache.updateUnifiedPushState {
                    it.copy(
                        statusMessage = if (res.isSuccess) {
                            "Connected · Synced with bridge"
                        } else {
                            "Bridge sync failed: ${res.exceptionOrNull()?.message ?: "network error"}"
                        },
                    )
                }
            } else {
                container.localCache.updateUnifiedPushState {
                    it.copy(statusMessage = "Bridge URL saved (select a distributor to connect)")
                }
            }
        }
    }

    fun triggerImmediateNotificationCheck() {
        NotificationWorker.triggerImmediatePoll(getApplication())
        _uiState.update { it.copy(statusMessage = "Checking notifications…") }
    }

    // --- Sign-in & Progressive OAuth ---

    fun onIdentifierChanged(value: String) {
        _uiState.update { it.copy(identifierInput = value, errorMessage = null) }
    }

    fun startSignIn() {
        if (!_uiState.value.oauthConfigured || _uiState.value.isAuthorizing) return
        val target = _uiState.value.identifierInput.trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthorizing = true, errorMessage = null, statusMessage = null) }
            try {
                val authUrl = container.oauthClient.startAuthorization(target)
                _uiState.update { it.copy(isAuthorizing = false, pendingAuthUrl = authUrl) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        errorMessage = e.message ?: "Failed to start ATProto OAuth sign-in.",
                    )
                }
            }
        }
    }

    fun promptCapabilityUpgrade(
        capability: CosmoSkyCapability,
        afterGrant: PendingCapabilityAction? = null,
    ) {
        val session = _uiState.value.session ?: return
        if (session.hasCapability(capability)) {
            afterGrant?.let { executePendingAction(it) }
            return
        }
        pendingCapabilityAction = afterGrant
        _uiState.update { it.copy(pendingUpgradePrompt = capability) }
    }

    fun dismissCapabilityPrompt() {
        pendingCapabilityAction = null
        _uiState.update { it.copy(pendingUpgradePrompt = null) }
    }

    fun requestCapabilityUpgrade(capability: CosmoSkyCapability) {
        if (!_uiState.value.oauthConfigured || _uiState.value.isAuthorizing) return
        val session = _uiState.value.session ?: return
        if (session.hasCapability(capability)) {
            val action = pendingCapabilityAction
            pendingCapabilityAction = null
            _uiState.update { it.copy(pendingUpgradePrompt = null) }
            action?.let { executePendingAction(it) }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    pendingUpgradePrompt = null,
                    isAuthorizing = true,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            try {
                val authUrl = container.oauthClient.startPermissionUpgrade(setOf(capability))
                _uiState.update { it.copy(isAuthorizing = false, pendingAuthUrl = authUrl) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingCapabilityAction = null
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        errorMessage = e.message ?: "Failed to request permission for ${capability.displayName}.",
                    )
                }
            }
        }
    }

    fun onAuthUrlLaunched() {
        _uiState.update { it.copy(pendingAuthUrl = null) }
    }

    fun onAuthLaunchFailed(message: String) {
        pendingCapabilityAction = null
        _uiState.update { it.copy(pendingAuthUrl = null, isAuthorizing = false, errorMessage = message) }
    }

    fun handleOAuthCallback(callbackUri: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAuthorizing = true, errorMessage = null, statusMessage = null) }
            try {
                val updatedSession = container.oauthClient.handleCallback(callbackUri)
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        session = updatedSession,
                        grantedCapabilities = updatedSession.grantedCapabilities,
                    )
                }
                val nextAction = pendingCapabilityAction
                pendingCapabilityAction = null
                if (nextAction != null) {
                    resumeActionIfAuthorized(updatedSession, nextAction)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OAuthPermissionUpgradeDeclinedException) {
                pendingCapabilityAction = null
                val declinedNames = e.requestedCapabilities.joinToString(", ") { it.displayName }
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        statusMessage = if (declinedNames.isNotBlank()) {
                            "$declinedNames not granted. Your session remains active."
                        } else {
                            "Optional permission not granted. Your session remains active."
                        },
                    )
                }
            } catch (e: OAuthException) {
                pendingCapabilityAction = null
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        errorMessage = e.message ?: "ATProto OAuth callback failed.",
                    )
                }
            } catch (e: Exception) {
                pendingCapabilityAction = null
                _uiState.update {
                    it.copy(
                        isAuthorizing = false,
                        errorMessage = e.message ?: "Unexpected error completing sign-in.",
                    )
                }
            }
        }
    }

    private fun resumeActionIfAuthorized(session: OAuthSession, action: PendingCapabilityAction) {
        val requiredCap = when (action) {
            is PendingCapabilityAction.OpenComposer -> CosmoSkyCapability.POSTING
            is PendingCapabilityAction.LaunchMediaInComposer -> CosmoSkyCapability.MEDIA_UPLOAD
            is PendingCapabilityAction.ToggleLike -> CosmoSkyCapability.LIKES_AND_REPOSTS
            is PendingCapabilityAction.ToggleRepost -> CosmoSkyCapability.LIKES_AND_REPOSTS
            is PendingCapabilityAction.DeletePost -> CosmoSkyCapability.DELETE_CONTENT
            is PendingCapabilityAction.ToggleFollow -> CosmoSkyCapability.FOLLOWS
            is PendingCapabilityAction.StartDirectMessage -> CosmoSkyCapability.DIRECT_MESSAGES
            PendingCapabilityAction.SaveProfileEdit -> CosmoSkyCapability.PROFILE_EDITING
            PendingCapabilityAction.LoadChat -> CosmoSkyCapability.DIRECT_MESSAGES
        }
        if (session.hasCapability(requiredCap)) {
            executePendingAction(action)
        }
    }

    private fun executePendingAction(action: PendingCapabilityAction) {
        when (action) {
            is PendingCapabilityAction.OpenComposer -> {
                openComposerInternal(action.replyTo, action.quotedPost)
                action.launchMedia?.let { requestComposerMedia(it) }
            }
            is PendingCapabilityAction.LaunchMediaInComposer -> {
                _uiState.update { it.copy(pendingMediaPicker = action.picker) }
            }
            is PendingCapabilityAction.ToggleLike -> toggleLikeInternal(action.post)
            is PendingCapabilityAction.ToggleRepost -> toggleRepostInternal(action.post)
            is PendingCapabilityAction.DeletePost -> deletePostInternal(action.post)
            is PendingCapabilityAction.ToggleFollow -> toggleFollowInternal(action.profile)
            is PendingCapabilityAction.StartDirectMessage -> startDirectMessageInternal(action.profile)
            PendingCapabilityAction.SaveProfileEdit -> saveProfileEdit()
            PendingCapabilityAction.LoadChat -> refreshConvos()
        }
    }

    // --- Navigation & Deep Links ---

    fun selectTab(tab: Int) {
        if (tab !in MainActivity.TAB_HOME..MainActivity.TAB_PROFILE) return
        _uiState.update {
            it.copy(
                selectedTab = tab,
                backStack = emptyList(),
                chat = it.chat.copy(activeConvo = null),
            )
        }
        when (tab) {
            MainActivity.TAB_SEARCH -> {
                if (_uiState.value.search.suggestedAccounts.isEmpty() && !_uiState.value.search.isLoadingDiscover) {
                    loadDiscoverSurface()
                }
            }
            MainActivity.TAB_NOTIFICATIONS -> {
                if (_uiState.value.notifications.isEmpty()) {
                    refreshNotifications()
                }
                markNotificationsSeen()
            }
            MainActivity.TAB_CHAT -> {
                val session = _uiState.value.session
                if (session != null && session.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES) && _uiState.value.chat.convos.isEmpty()) {
                    refreshConvos()
                }
            }
            MainActivity.TAB_PROFILE -> {
                val session = _uiState.value.session ?: return
                if (_uiState.value.ownProfile.posts.isEmpty() || _uiState.value.ownProfile.profile == null) {
                    loadOwnProfile(session.did)
                }
            }
        }
    }

    fun openFeedsSheet() {
        _uiState.update { it.copy(showFeedsSheet = true) }
        if (_uiState.value.search.popularFeeds.isEmpty()) {
            loadDiscoverSurface()
        }
    }

    fun closeFeedsSheet() {
        _uiState.update { it.copy(showFeedsSheet = false) }
    }

    fun openCustomFeedFromDiscover(feed: FeedGeneratorView) {
        val source = FeedSource(id = feed.uri, title = feed.displayName, feedUri = feed.uri)
        _uiState.update { state ->
            val exists = state.feedSources.any { it.id == source.id }
            val nextSources = if (exists) state.feedSources else state.feedSources + source
            state.copy(
                feedSources = nextSources,
                selectedFeedId = source.id,
                selectedTab = MainActivity.TAB_HOME,
                backStack = emptyList(),
                showFeedsSheet = false,
                posts = emptyList(),
                feedCursor = null,
            )
        }
        refreshFeed()
    }

    fun handleNotificationDeepLink(postUri: String?, actorDid: String?) {
        if (isPostAtUri(postUri)) {
            openThread(postUri!!)
            markNotificationsSeen()
        } else if (!actorDid.isNullOrBlank() && actorDid.startsWith("did:")) {
            openProfile(actorDid)
            markNotificationsSeen()
        }
    }

    fun openThread(postUri: String) {
        if (!isPostAtUri(postUri)) return
        val placeholder = OverlayDestination.Thread(ThreadUiState(postUri = postUri, isLoading = true))
        _uiState.update { it.copy(backStack = it.backStack + placeholder) }

        viewModelScope.launch {
            try {
                val node = container.api.getPostThread(postUri)
                _uiState.update { it.copy(isOffline = false) }
                updateTopThread(postUri) {
                    it.copy(isLoading = false, rootNode = node, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    updateTopThread(postUri) { it.copy(isLoading = false, error = msg) }
                }
            }
        }
    }

    fun openProfile(actorDidOrHandle: String) {
        val cleaned = actorDidOrHandle.trim().removePrefix("@")
        if (cleaned.isEmpty()) return
        val session = _uiState.value.session
        if (session != null && (cleaned == session.did || cleaned.equals(session.handle, ignoreCase = true))) {
            selectTab(MainActivity.TAB_PROFILE)
            return
        }

        val initial = OverlayDestination.ExternalProfile(
            ProfileUiState(
                actor = cleaned,
                fallbackHandle = cleaned.takeIf { !it.startsWith("did:") },
                isLoading = true,
            ),
        )
        _uiState.update { it.copy(backStack = it.backStack + initial) }
        loadExternalProfile(cleaned, ProfileFeedTab.POSTS)
    }

    fun openSettings() {
        _uiState.update { it.copy(backStack = it.backStack + OverlayDestination.Settings) }
    }

    fun popOverlay(): Boolean {
        val state = _uiState.value
        if (state.editProfile.isOpen) {
            closeEditProfile()
            return true
        }
        if (state.composer.isOpen) {
            closeComposer()
            return true
        }
        if (state.showFeedsSheet) {
            closeFeedsSheet()
            return true
        }
        if (state.chat.activeConvo != null) {
            _uiState.update { it.copy(chat = it.chat.copy(activeConvo = null, messages = emptyList())) }
            return true
        }
        if (state.backStack.isNotEmpty()) {
            _uiState.update { it.copy(backStack = it.backStack.dropLast(1)) }
            return true
        }
        return false
    }

    fun searchHashtag(tag: String) {
        val query = if (tag.startsWith("#")) tag else "#$tag"
        _uiState.update {
            it.copy(
                selectedTab = MainActivity.TAB_SEARCH,
                backStack = emptyList(),
                search = it.search.copy(query = query, activeSubTab = 0),
            )
        }
        submitSearch()
    }

    fun showTransientStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    // --- Initial Account Load + Offline Cache Hydration ---

    private fun hydrateFromCacheThenLoad(session: OAuthSession) {
        viewModelScope.launch {
            val cached = container.localCache.loadAccountCache(session.did)
            if (cached != null) {
                val cachedFeeds = cached.feedSources
                    .map {
                        val kind = runCatching { FeedSourceKind.valueOf(it.kind) }
                            .getOrElse { _ -> if (it.feedUri == null) FeedSourceKind.TIMELINE else FeedSourceKind.CUSTOM_FEED }
                        FeedSource(id = it.id, title = it.title, feedUri = it.feedUri, kind = kind)
                    }
                    .ifEmpty { CosmoSkyUiState.defaultFeedSources() }
                _uiState.update { state ->
                    state.copy(
                        currentUserProfile = cached.profile ?: state.currentUserProfile,
                        feedSources = cachedFeeds,
                        selectedFeedId = cachedFeeds.firstOrNull()?.id ?: CosmoSkyUiState.FEED_ID_FOLLOWING,
                        posts = if (state.posts.isEmpty()) cached.homePosts else state.posts,
                        ownProfile = state.ownProfile.copy(
                            actor = session.did,
                            fallbackHandle = cached.profile?.handle ?: session.handle,
                            profile = cached.profile ?: state.ownProfile.profile,
                            posts = if (state.ownProfile.posts.isEmpty()) cached.ownProfilePosts else state.ownProfile.posts,
                        ),
                        search = state.search.copy(userInterests = cached.interests),
                    )
                }
            }
            loadInitialAccountData(session)
        }
    }

    private fun loadInitialAccountData(session: OAuthSession) {
        if (!session.hasCapability(CosmoSkyCapability.READ_CONTENT)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true, errorMessage = null) }
            try {
                coroutineScope {
                    val prefsDef = async { runCatching { container.api.getPreferences() }.getOrNull() }
                    val profileDef = async { runCatching { container.api.getProfile(session.did) }.getOrNull() }
                    val unreadDef = async {
                        if (session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) {
                            runCatching { container.api.getUnreadNotificationCount() }.getOrDefault(0)
                        } else {
                            0
                        }
                    }

                    val prefsRes = prefsDef.await()
                    val profile = profileDef.await()
                    val unread = unreadDef.await()

                    val interests = prefsRes?.let { extractUserInterests(it.preferences) }.orEmpty()
                    val (pinnedFeeds, savedFeeds) = if (prefsRes != null) {
                        hasLoadedUserPreferences = true
                        buildUserFeedSources(prefsRes.preferences)
                    } else {
                        _uiState.value.feedSources to _uiState.value.savedFeedSources
                    }

                    val currentSelected = _uiState.value.selectedFeedId
                    val targetFeed = pinnedFeeds.firstOrNull { it.id == currentSelected }
                        ?: pinnedFeeds.firstOrNull()
                        ?: FeedSource(CosmoSkyUiState.FEED_ID_FOLLOWING, "Following", null, FeedSourceKind.TIMELINE)

                    val timeline = try {
                        fetchFeedSourcePage(targetFeed, cursor = null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (targetFeed.kind != FeedSourceKind.TIMELINE && !AtProtoOAuthClient.isTransientNetworkError(e)) {
                            container.api.timeline(limit = 30)
                        } else {
                            throw e
                        }
                    }

                    val dedupedPosts = timeline.feed.distinctBy { it.stableKey }

                    _uiState.update { state ->
                        state.copy(
                            isOffline = false,
                            isLoadingFeed = false,
                            currentUserProfile = profile ?: state.currentUserProfile,
                            feedSources = pinnedFeeds,
                            savedFeedSources = savedFeeds,
                            selectedFeedId = targetFeed.id,
                            posts = if (dedupedPosts.isNotEmpty()) dedupedPosts else state.posts,
                            feedCursor = timeline.cursor,
                            unreadNotificationCount = unread,
                            search = state.search.copy(
                                userInterests = if (interests.isNotEmpty()) interests else state.search.userInterests,
                            ),
                            ownProfile = state.ownProfile.copy(
                                actor = session.did,
                                fallbackHandle = profile?.handle ?: session.handle ?: state.ownProfile.fallbackHandle,
                                profile = profile ?: state.ownProfile.profile,
                            ),
                        )
                    }

                    persistAccountSnapshot(session.did)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(isLoadingFeed = false, errorMessage = msg) }
                }
            }
        }
    }

    /**
     * Resolves both pinned feeds/lists (shown as Home tabs) and all saved feeds/lists
     * (shown in the `#` Feeds explorer) in exact user preference order from `savedFeedsPrefV2` / `savedFeedsPref`.
     */
    private suspend fun buildUserFeedSources(
        preferences: List<kotlinx.serialization.json.JsonObject>,
    ): Pair<List<FeedSource>, List<FeedSource>> = coroutineScope {
        val allEntries = extractSavedFeedOrder(preferences)
        if (allEntries.isEmpty()) {
            return@coroutineScope CosmoSkyUiState.defaultFeedSources() to emptyList()
        }

        val feedUris = allEntries
            .filter { it.type == "feed" && it.value.startsWith("at://") }
            .map { it.value }
            .distinct()
        val listUris = allEntries
            .filter { it.type == "list" && it.value.startsWith("at://") }
            .map { it.value }
            .distinct()

        val generatorsDef = async {
            if (feedUris.isNotEmpty()) {
                runCatching { container.api.getFeedGenerators(feedUris) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }
        val listsDef = async {
            listUris.take(15).map { uri ->
                async { runCatching { container.api.getList(uri) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }

        val generatorsByUri = generatorsDef.await().associateBy { it.uri }
        val listsByUri = listsDef.await().associateBy { it.uri }

        val pinnedResult = mutableListOf<FeedSource>()
        val savedResult = mutableListOf<FeedSource>()
        var hasFollowingPinned = false

        for (entry in allEntries) {
            val resolved: FeedSource? = when (entry.type) {
                "timeline" -> FeedSource(
                    id = CosmoSkyUiState.FEED_ID_FOLLOWING,
                    title = "Following",
                    feedUri = null,
                    kind = FeedSourceKind.TIMELINE,
                )
                "feed" -> {
                    val gen = generatorsByUri[entry.value]
                    val title = gen?.displayName
                        ?: if (entry.value == CosmoSkyUiState.DISCOVER_FEED_URI) "Discover" else null
                    title?.let {
                        FeedSource(
                            id = entry.value,
                            title = it,
                            feedUri = entry.value,
                            kind = FeedSourceKind.CUSTOM_FEED,
                        )
                    }
                }
                "list" -> {
                    val listView = listsByUri[entry.value]
                    listView?.let {
                        FeedSource(
                            id = it.uri,
                            title = it.name,
                            feedUri = it.uri,
                            kind = FeedSourceKind.LIST_FEED,
                        )
                    }
                }
                else -> null
            }

            if (resolved != null) {
                if (entry.pinned) {
                    if (resolved.kind == FeedSourceKind.TIMELINE) {
                        if (!hasFollowingPinned) {
                            pinnedResult.add(resolved)
                            hasFollowingPinned = true
                        }
                    } else if (pinnedResult.none { it.id == resolved.id }) {
                        pinnedResult.add(resolved)
                    }
                } else if (resolved.kind != FeedSourceKind.TIMELINE && savedResult.none { it.id == resolved.id }) {
                    savedResult.add(resolved)
                }
            }
        }

        if (!hasFollowingPinned) {
            pinnedResult.add(
                FeedSource(
                    id = CosmoSkyUiState.FEED_ID_FOLLOWING,
                    title = "Following",
                    feedUri = null,
                    kind = FeedSourceKind.TIMELINE,
                ),
            )
        }

        val finalPinned = if (pinnedResult.isEmpty()) CosmoSkyUiState.defaultFeedSources() else pinnedResult
        finalPinned to savedResult
    }

    private suspend fun fetchFeedSourcePage(source: FeedSource, cursor: String?) = when (source.kind) {
        FeedSourceKind.TIMELINE -> container.api.timeline(limit = 30, cursor = cursor)
        FeedSourceKind.CUSTOM_FEED -> container.api.customFeed(source.feedUri!!, limit = 30, cursor = cursor)
        FeedSourceKind.LIST_FEED -> container.api.getListFeed(source.feedUri!!, limit = 30, cursor = cursor)
    }

    private fun persistAccountSnapshot(did: String) {
        val state = _uiState.value
        val snapshot = CachedAccountSnapshot(
            did = did,
            profile = state.currentUserProfile ?: state.ownProfile.profile,
            homePosts = state.posts,
            ownProfilePosts = state.ownProfile.posts,
            feedSources = state.feedSources.map { CachedFeedSource(it.id, it.title, it.feedUri, it.kind.name) },
            interests = state.search.userInterests,
        )
        viewModelScope.launch {
            container.localCache.saveAccountCache(snapshot)
        }
    }

    fun selectFeedSource(feedId: String) {
        if (_uiState.value.selectedFeedId == feedId) return
        val fromSaved = _uiState.value.savedFeedSources.firstOrNull { it.id == feedId }
        _uiState.update { state ->
            val nextSources = if (fromSaved != null && state.feedSources.none { it.id == feedId }) {
                state.feedSources + fromSaved
            } else {
                state.feedSources
            }
            state.copy(
                feedSources = nextSources,
                selectedFeedId = feedId,
                posts = emptyList(),
                feedCursor = null,
            )
        }
        refreshFeed()
    }

    fun refreshFeed() {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.READ_CONTENT)) return
        if (!hasLoadedUserPreferences) {
            loadInitialAccountData(session)
            return
        }
        val selectedId = _uiState.value.selectedFeedId
        val feedSource = _uiState.value.feedSources.firstOrNull { it.id == selectedId }
            ?: FeedSource(CosmoSkyUiState.FEED_ID_FOLLOWING, "Following", null, FeedSourceKind.TIMELINE)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFeed = true, errorMessage = null) }
            try {
                val page = fetchFeedSourcePage(feedSource, cursor = null)
                val unread = if (session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) {
                    runCatching { container.api.getUnreadNotificationCount() }.getOrDefault(_uiState.value.unreadNotificationCount)
                } else {
                    0
                }
                val deduped = page.feed.distinctBy { item -> item.stableKey }
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        isLoadingFeed = false,
                        posts = if (deduped.isNotEmpty() || it.posts.isEmpty()) deduped else it.posts,
                        feedCursor = page.cursor,
                        unreadNotificationCount = unread,
                    )
                }
                persistAccountSnapshot(session.did)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(isLoadingFeed = false, errorMessage = msg) }
                }
            }
        }
    }

    fun loadMoreFeed() {
        val state = _uiState.value
        val cursor = state.feedCursor ?: return
        if (state.isLoadingFeed || state.isLoadingMoreFeed || state.posts.size >= MAX_TIMELINE_ITEMS) return
        val feedSource = state.feedSources.firstOrNull { it.id == state.selectedFeedId }
            ?: FeedSource(CosmoSkyUiState.FEED_ID_FOLLOWING, "Following", null, FeedSourceKind.TIMELINE)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreFeed = true) }
            try {
                val page = fetchFeedSourcePage(feedSource, cursor = cursor)
                _uiState.update { current ->
                    val merged = (current.posts + page.feed).distinctBy { it.stableKey }
                    current.copy(
                        isOffline = false,
                        isLoadingMoreFeed = false,
                        posts = merged,
                        feedCursor = if (page.feed.isEmpty()) null else page.cursor,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(isLoadingMoreFeed = false, errorMessage = msg) }
                }
            }
        }
    }

    // --- Notifications ---

    fun refreshNotifications() {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingNotifications = true, errorMessage = null) }
            try {
                val page = container.api.notifications(limit = 40)
                val subjectPosts = batchResolveSubjectPosts(page.notifications)
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        isLoadingNotifications = false,
                        notifications = page.notifications,
                        notificationSubjectPosts = it.notificationSubjectPosts + subjectPosts,
                        notificationsCursor = page.cursor,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(isLoadingNotifications = false, errorMessage = msg) }
                }
            }
        }
    }

    fun loadMoreNotifications() {
        val state = _uiState.value
        val cursor = state.notificationsCursor ?: return
        if (state.isLoadingNotifications || state.isLoadingMoreNotifications) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreNotifications = true) }
            try {
                val page = container.api.notifications(limit = 40, cursor = cursor)
                val subjectPosts = batchResolveSubjectPosts(page.notifications)
                _uiState.update { current ->
                    val merged = (current.notifications + page.notifications).distinctBy { "${it.uri}_${it.indexedAt}" }
                    current.copy(
                        isOffline = false,
                        isLoadingMoreNotifications = false,
                        notifications = merged,
                        notificationSubjectPosts = current.notificationSubjectPosts + subjectPosts,
                        notificationsCursor = if (page.notifications.isEmpty()) null else page.cursor,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(isLoadingMoreNotifications = false, errorMessage = msg) }
                }
            }
        }
    }

    private suspend fun batchResolveSubjectPosts(items: List<NotificationItem>): Map<String, PostView> {
        val existing = _uiState.value.notificationSubjectPosts
        val uris = items.mapNotNull { it.subjectPostUriForLookup() }
            .distinct()
            .filter { it !in existing }
        if (uris.isEmpty()) return emptyMap()
        return runCatching { container.api.getPosts(uris).associateBy { it.uri } }.getOrDefault(emptyMap())
    }

    private fun markNotificationsSeen() {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.NOTIFICATIONS)) return
        _uiState.update { it.copy(unreadNotificationCount = 0) }
        viewModelScope.launch {
            runCatching { container.api.updateSeenNotifications() }
        }
    }

    // --- Composer (Progressive POSTING & MEDIA_UPLOAD) ---

    fun requestOpenComposer(
        replyTo: PostView? = null,
        quotedPost: PostView? = null,
        launchMedia: MediaPickerRequest? = null,
    ) {
        val session = _uiState.value.session ?: return
        if (session.hasCapability(CosmoSkyCapability.POSTING)) {
            openComposerInternal(replyTo, quotedPost)
            launchMedia?.let { requestComposerMedia(it) }
        } else {
            promptCapabilityUpgrade(
                capability = CosmoSkyCapability.POSTING,
                afterGrant = PendingCapabilityAction.OpenComposer(
                    replyTo = replyTo,
                    quotedPost = quotedPost,
                    launchMedia = launchMedia,
                ),
            )
        }
    }

    private fun openComposerInternal(replyTo: PostView?, quotedPost: PostView?) {
        _uiState.update {
            it.copy(
                composer = ComposerState(
                    isOpen = true,
                    text = "",
                    replyTo = replyTo,
                    quotedPost = quotedPost,
                    attachments = emptyList(),
                    videoAttachment = null,
                    isSubmitting = false,
                    error = null,
                ),
            )
        }
    }

    fun closeComposer() {
        _uiState.update { it.copy(composer = ComposerState(), pendingMediaPicker = null) }
    }

    fun onComposerTextChanged(text: String) {
        _uiState.update { it.copy(composer = it.composer.copy(text = text, error = null)) }
    }

    fun requestComposerMedia(picker: MediaPickerRequest) {
        val session = _uiState.value.session ?: return
        if (session.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD)) {
            _uiState.update { it.copy(pendingMediaPicker = picker) }
        } else {
            promptCapabilityUpgrade(
                capability = CosmoSkyCapability.MEDIA_UPLOAD,
                afterGrant = PendingCapabilityAction.LaunchMediaInComposer(picker),
            )
        }
    }

    fun onMediaPickerConsumed() {
        _uiState.update { it.copy(pendingMediaPicker = null) }
    }

    fun onComposerImagesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _uiState.update { state ->
            val current = state.composer.attachments
            val remainingSlots = (4 - current.size).coerceAtLeast(0)
            val additions = uris.take(remainingSlots).map { ComposerImageAttachment(uri = it) }
            state.copy(
                composer = state.composer.copy(
                    attachments = current + additions,
                    videoAttachment = null,
                    error = null,
                ),
            )
        }
    }

    fun onComposerVideoPicked(uri: Uri?) {
        if (uri == null) return
        _uiState.update { state ->
            state.copy(
                composer = state.composer.copy(
                    attachments = emptyList(),
                    videoAttachment = ComposerVideoAttachment(uri = uri),
                    error = null,
                ),
            )
        }
    }

    fun onComposerRemoveAttachment(index: Int) {
        _uiState.update { state ->
            val next = state.composer.attachments.filterIndexed { i, _ -> i != index }
            state.copy(composer = state.composer.copy(attachments = next))
        }
    }

    fun onComposerRemoveVideo() {
        _uiState.update { it.copy(composer = it.composer.copy(videoAttachment = null)) }
    }

    fun onComposerRemoveQuote() {
        _uiState.update { it.copy(composer = it.composer.copy(quotedPost = null)) }
    }

    fun onComposerUpdateAltText(index: Int, altText: String) {
        _uiState.update { state ->
            val next = state.composer.attachments.mapIndexed { i, item ->
                if (i == index) item.copy(altText = altText) else item
            }
            state.copy(composer = state.composer.copy(attachments = next))
        }
    }

    fun onComposerUpdateVideoAltText(altText: String) {
        _uiState.update { state ->
            val current = state.composer.videoAttachment ?: return@update state
            state.copy(composer = state.composer.copy(videoAttachment = current.copy(altText = altText)))
        }
    }

    fun onComposerSelectLanguage(lang: String) {
        _uiState.update { it.copy(composer = it.composer.copy(selectedLang = lang)) }
    }

    fun onComposerToggleSelfLabel(label: String) {
        _uiState.update { state ->
            val next = state.composer.selfLabels.toMutableSet()
            if (!next.add(label)) next.remove(label)
            state.copy(composer = state.composer.copy(selfLabels = next))
        }
    }

    fun onComposerSelectReplyGate(rule: ReplyGateRule) {
        _uiState.update { it.copy(composer = it.composer.copy(replyGateRule = rule)) }
    }

    fun submitComposerPost() {
        val state = _uiState.value
        val session = state.session ?: return
        val composer = state.composer
        if (!composer.canSubmit) return

        if (!session.hasCapability(CosmoSkyCapability.POSTING)) {
            promptCapabilityUpgrade(
                CosmoSkyCapability.POSTING,
                PendingCapabilityAction.OpenComposer(composer.replyTo, composer.quotedPost),
            )
            return
        }
        val hasMedia = composer.attachments.isNotEmpty() || composer.videoAttachment != null
        if (hasMedia && !session.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD)) {
            promptCapabilityUpgrade(
                CosmoSkyCapability.MEDIA_UPLOAD,
                PendingCapabilityAction.LaunchMediaInComposer(MediaPickerRequest.COMPOSER_IMAGES),
            )
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(composer = it.composer.copy(isSubmitting = true, error = null)) }
            try {
                val uploadedImages = mutableListOf<UploadedPostImage>()
                for (attachment in composer.attachments) {
                    val prepared = ImageCompressor.prepareForUpload(getApplication(), attachment.uri)
                    val blob = container.api.uploadBlob(prepared.bytes, prepared.mimeType)
                    uploadedImages.add(
                        UploadedPostImage(
                            blob = blob,
                            alt = attachment.altText,
                            aspectRatio = prepared.aspectRatio,
                        ),
                    )
                }

                val uploadedVideo = composer.videoAttachment?.let { vid ->
                    val (bytes, mime) = readVideoBytesBounded(vid.uri)
                    val blob = container.api.uploadBlob(bytes, mime)
                    UploadedPostVideo(blob = blob, alt = vid.altText)
                }

                val mentionHandles = AtProtoTextUtils.extractMentionHandles(composer.text)
                val resolvedMentions = HashMap<String, String>()
                for (handle in mentionHandles.take(10)) {
                    container.api.resolveHandleDid(handle)?.let { did -> resolvedMentions[handle] = did }
                }
                val facets = AtProtoTextUtils.buildOutgoingFacets(composer.text, resolvedMentions)

                val replyRef = composer.replyTo?.let { parent ->
                    val parentStrong = StrongRef(uri = parent.uri, cid = parent.cid)
                    val rootStrong = parent.record.reply?.root ?: parentStrong
                    PostReplyRef(root = rootStrong, parent = parentStrong)
                }
                val quotedRef = composer.quotedPost?.let { StrongRef(uri = it.uri, cid = it.cid) }

                container.api.createPost(
                    text = composer.text,
                    facets = facets,
                    reply = replyRef,
                    uploadedImages = uploadedImages,
                    uploadedVideo = uploadedVideo,
                    quotedPost = quotedRef,
                    selfLabels = composer.selfLabels.toList(),
                    replyGateRule = composer.replyGateRule,
                    langs = listOf(composer.selectedLang),
                )

                val replyTargetUri = composer.replyTo?.uri
                _uiState.update { it.copy(composer = ComposerState(), isOffline = false) }

                val topOverlay = _uiState.value.backStack.lastOrNull()
                if (topOverlay is OverlayDestination.Thread && replyTargetUri != null) {
                    reloadThread(topOverlay.state.postUri)
                } else {
                    refreshFeed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(composer = it.composer.copy(isSubmitting = false, error = msg)) }
                }
            }
        }
    }

    private suspend fun readVideoBytesBounded(uri: Uri): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val mime = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val maxBytes = 50L * 1024L * 1024L
        resolver.openInputStream(uri)?.use { stream ->
            val bytes = stream.readBytes()
            if (bytes.isEmpty() || bytes.size > maxBytes) {
                throw IllegalArgumentException("Video must be under 50 MB.")
            }
            bytes to mime
        } ?: throw IllegalArgumentException("Unable to read selected video.")
    }

    private fun reloadThread(postUri: String) {
        viewModelScope.launch {
            runCatching { container.api.getPostThread(postUri) }
                .onSuccess { node ->
                    updateTopThread(postUri) { it.copy(isLoading = false, rootNode = node, error = null) }
                }
        }
    }

    // --- Social Actions (Progressive LIKES_AND_REPOSTS, FOLLOWS, DELETE_CONTENT) ---

    fun onLikeClick(post: PostView) {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.LIKES_AND_REPOSTS)) {
            promptCapabilityUpgrade(CosmoSkyCapability.LIKES_AND_REPOSTS, PendingCapabilityAction.ToggleLike(post))
            return
        }
        toggleLikeInternal(post)
    }

    private fun toggleLikeInternal(post: PostView) {
        val existingLikeUri = post.viewer?.like
        val optimistic = if (existingLikeUri != null) {
            post.copy(
                likeCount = (post.likeCount - 1).coerceAtLeast(0),
                viewer = (post.viewer ?: PostViewer()).copy(like = null),
            )
        } else {
            post.copy(
                likeCount = post.likeCount + 1,
                viewer = (post.viewer ?: PostViewer()).copy(like = "pending"),
            )
        }
        patchPostEverywhere(optimistic)

        viewModelScope.launch {
            try {
                if (existingLikeUri != null) {
                    container.api.deleteRecordByUri(existingLikeUri)
                } else {
                    val created = container.api.likePost(post.uri, post.cid)
                    patchPostEverywhere(
                        optimistic.copy(viewer = (optimistic.viewer ?: PostViewer()).copy(like = created.uri)),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patchPostEverywhere(post)
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    fun onRepostClick(post: PostView) {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.LIKES_AND_REPOSTS)) {
            promptCapabilityUpgrade(CosmoSkyCapability.LIKES_AND_REPOSTS, PendingCapabilityAction.ToggleRepost(post))
            return
        }
        toggleRepostInternal(post)
    }

    private fun toggleRepostInternal(post: PostView) {
        val existingRepostUri = post.viewer?.repost
        val optimistic = if (existingRepostUri != null) {
            post.copy(
                repostCount = (post.repostCount - 1).coerceAtLeast(0),
                viewer = (post.viewer ?: PostViewer()).copy(repost = null),
            )
        } else {
            post.copy(
                repostCount = post.repostCount + 1,
                viewer = (post.viewer ?: PostViewer()).copy(repost = "pending"),
            )
        }
        patchPostEverywhere(optimistic)

        viewModelScope.launch {
            try {
                if (existingRepostUri != null) {
                    container.api.deleteRecordByUri(existingRepostUri)
                } else {
                    val created = container.api.repostPost(post.uri, post.cid)
                    patchPostEverywhere(
                        optimistic.copy(viewer = (optimistic.viewer ?: PostViewer()).copy(repost = created.uri)),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patchPostEverywhere(post)
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    fun onBookmarkClick(post: PostView) {
        val wasBookmarked = post.viewer?.bookmarked == true
        val optimistic = post.copy(viewer = (post.viewer ?: PostViewer()).copy(bookmarked = !wasBookmarked))
        patchPostEverywhere(optimistic)

        viewModelScope.launch {
            try {
                if (wasBookmarked) {
                    container.api.deleteBookmark(post.uri)
                } else {
                    container.api.createBookmark(post.uri, post.cid)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patchPostEverywhere(post)
                handleApiFailure(e) { msg -> _uiState.update { it.copy(statusMessage = msg) } }
            }
        }
    }

    fun onDeletePostClick(post: PostView) {
        val session = _uiState.value.session ?: return
        if (post.author.did != session.did) return
        if (!session.hasCapability(CosmoSkyCapability.DELETE_CONTENT)) {
            promptCapabilityUpgrade(CosmoSkyCapability.DELETE_CONTENT, PendingCapabilityAction.DeletePost(post))
            return
        }
        deletePostInternal(post)
    }

    private fun deletePostInternal(post: PostView) {
        viewModelScope.launch {
            try {
                container.api.deleteRecordByUri(post.uri)
                removePostEverywhere(post.uri)
                _uiState.update { it.copy(statusMessage = "Post deleted.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    fun onToggleFollow(profile: Profile) {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.FOLLOWS)) {
            promptCapabilityUpgrade(CosmoSkyCapability.FOLLOWS, PendingCapabilityAction.ToggleFollow(profile))
            return
        }
        toggleFollowInternal(profile)
    }

    fun onStartDirectMessage(profile: Profile) {
        val session = _uiState.value.session ?: return
        if (profile.did == session.did) return
        if (!session.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES)) {
            promptCapabilityUpgrade(
                CosmoSkyCapability.DIRECT_MESSAGES,
                PendingCapabilityAction.StartDirectMessage(profile),
            )
            return
        }
        startDirectMessageInternal(profile)
    }

    private fun startDirectMessageInternal(profile: Profile) {
        val session = _uiState.value.session ?: return
        viewModelScope.launch {
            try {
                val res = container.api.getConvoForMembers(listOf(session.did, profile.did))
                openConvo(res.convo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    fun onUpdateActivitySubscription(profile: Profile, post: Boolean, reply: Boolean) {
        val session = _uiState.value.session ?: return
        if (profile.did == session.did) return
        viewModelScope.launch {
            try {
                val res = container.api.putActivitySubscription(
                    subjectDid = profile.did,
                    post = post,
                    reply = reply,
                )
                val updatedSub = res.activitySubscription ?: ActivitySubscription(post = post, reply = reply)
                val updatedProfile = profile.copy(
                    viewer = (profile.viewer ?: ProfileViewer()).copy(activitySubscription = updatedSub),
                )
                patchActorFollowEverywhere(updatedProfile)
                val msg = when {
                    updatedSub.post && updatedSub.reply -> "Notifications turned on for posts and replies."
                    updatedSub.post -> "Notifications turned on for new posts."
                    else -> "Activity notifications turned off."
                }
                _uiState.update { it.copy(statusMessage = msg) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    private fun toggleFollowInternal(profile: Profile) {
        val existingFollowUri = profile.viewer?.following
        updateExternalProfileState(profile.did) { it.copy(isFollowBusy = true) }
        _uiState.update { it.copy(search = it.search.copy(busyFollowDids = it.search.busyFollowDids + profile.did)) }

        viewModelScope.launch {
            try {
                val updatedProfile = if (existingFollowUri != null) {
                    container.api.deleteRecordByUri(existingFollowUri)
                    profile.copy(
                        followersCount = ((profile.followersCount ?: 1) - 1).coerceAtLeast(0),
                        viewer = (profile.viewer ?: ProfileViewer()).copy(following = null),
                    )
                } else {
                    val created = container.api.followActor(profile.did)
                    profile.copy(
                        followersCount = (profile.followersCount ?: 0) + 1,
                        viewer = (profile.viewer ?: ProfileViewer()).copy(following = created.uri),
                    )
                }
                patchActorFollowEverywhere(updatedProfile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateExternalProfileState(profile.did) { it.copy(isFollowBusy = false) }
                _uiState.update { it.copy(search = it.search.copy(busyFollowDids = it.search.busyFollowDids - profile.did)) }
                handleApiFailure(e) { msg -> _uiState.update { it.copy(errorMessage = msg) } }
            }
        }
    }

    // --- Edit Profile (Progressive PROFILE_EDITING + MEDIA_UPLOAD on save) ---

    fun openEditProfile() {
        val profile = _uiState.value.currentUserProfile ?: _uiState.value.ownProfile.profile
        val editableLinks = profile?.links.orEmpty().mapIndexed { index, link ->
            EditableProfileLink(
                localId = link.uri.ifBlank { "existing_$index" },
                existingUri = link.uri.takeIf { it.isNotBlank() },
                title = link.title.orEmpty(),
                url = link.url,
                existingIconUrl = link.safeIconUrl,
            )
        }
        _uiState.update {
            it.copy(
                editProfile = EditProfileState(
                    isOpen = true,
                    displayName = profile?.displayName.orEmpty(),
                    description = profile?.description.orEmpty(),
                    existingAvatarUrl = profile?.safeAvatarUrl,
                    existingBannerUrl = profile?.safeBannerUrl,
                    links = editableLinks,
                    originalLinkUris = editableLinks.mapNotNull { l -> l.existingUri }.toSet(),
                ),
            )
        }
    }

    fun closeEditProfile() {
        _uiState.update { it.copy(editProfile = EditProfileState()) }
    }

    fun onEditProfileDisplayNameChanged(value: String) {
        _uiState.update { it.copy(editProfile = it.editProfile.copy(displayName = value, error = null)) }
    }

    fun onEditProfileDescriptionChanged(value: String) {
        _uiState.update { it.copy(editProfile = it.editProfile.copy(description = value, error = null)) }
    }

    fun onEditProfileAddLink() {
        _uiState.update { state ->
            if (state.editProfile.links.size >= 10) return@update state
            val newLink = EditableProfileLink(
                localId = "new_${System.nanoTime()}",
                existingUri = null,
                title = "",
                url = "",
            )
            state.copy(
                editProfile = state.editProfile.copy(
                    links = state.editProfile.links + newLink,
                    error = null,
                ),
            )
        }
    }

    fun onEditProfileUpdateLink(localId: String, title: String, url: String) {
        _uiState.update { state ->
            state.copy(
                editProfile = state.editProfile.copy(
                    links = state.editProfile.links.map {
                        if (it.localId == localId) it.copy(title = title, url = url) else it
                    },
                    error = null,
                ),
            )
        }
    }

    fun onEditProfileRemoveLink(localId: String) {
        _uiState.update { state ->
            state.copy(
                editProfile = state.editProfile.copy(
                    links = state.editProfile.links.filterNot { it.localId == localId },
                    error = null,
                ),
            )
        }
    }

    fun onEditProfilePickAvatar() {
        _uiState.update { it.copy(pendingMediaPicker = MediaPickerRequest.EDIT_PROFILE_AVATAR) }
    }

    fun onEditProfilePickBanner() {
        _uiState.update { it.copy(pendingMediaPicker = MediaPickerRequest.EDIT_PROFILE_BANNER) }
    }

    fun onEditProfileAvatarPicked(uri: Uri?) {
        if (uri != null) {
            _uiState.update { it.copy(editProfile = it.editProfile.copy(newAvatarUri = uri, error = null)) }
        }
    }

    fun onEditProfileBannerPicked(uri: Uri?) {
        if (uri != null) {
            _uiState.update { it.copy(editProfile = it.editProfile.copy(newBannerUri = uri, error = null)) }
        }
    }

    fun saveProfileEdit() {
        val session = _uiState.value.session ?: return
        val edit = _uiState.value.editProfile
        if (!edit.isOpen || edit.isSaving) return

        // Progressive permissions: request ONLY when user actually taps Save
        if (!session.hasCapability(CosmoSkyCapability.PROFILE_EDITING)) {
            promptCapabilityUpgrade(CosmoSkyCapability.PROFILE_EDITING, PendingCapabilityAction.SaveProfileEdit)
            return
        }
        val needsMedia = edit.newAvatarUri != null || edit.newBannerUri != null
        if (needsMedia && !session.hasCapability(CosmoSkyCapability.MEDIA_UPLOAD)) {
            promptCapabilityUpgrade(CosmoSkyCapability.MEDIA_UPLOAD, PendingCapabilityAction.SaveProfileEdit)
            return
        }

        // Validate non-blank profile links before saving
        val normalizedLinks = mutableListOf<Triple<String?, String, String>>()
        for ((idx, link) in edit.links.withIndex()) {
            val rawUrl = link.url.trim()
            val rawTitle = link.title.trim()
            if (rawUrl.isEmpty() && rawTitle.isEmpty()) continue
            val candidateUrl = if (rawUrl.contains("://")) rawUrl else "https://$rawUrl"
            val safeUrl = sanitizeWebUrl(candidateUrl)
            if (safeUrl == null) {
                _uiState.update {
                    it.copy(
                        editProfile = it.editProfile.copy(
                            error = "Link ${idx + 1} must be a valid https:// or http:// URL.",
                        ),
                    )
                }
                return
            }
            val effectiveTitle = rawTitle.ifEmpty {
                safeUrl.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/')
            }
            normalizedLinks.add(Triple(link.existingUri, safeUrl, effectiveTitle))
        }

        viewModelScope.launch {
            _uiState.update { it.copy(editProfile = it.editProfile.copy(isSaving = true, error = null)) }
            try {
                val avatarBlob = edit.newAvatarUri?.let { uri ->
                    val prepared = ImageCompressor.prepareForUpload(getApplication(), uri)
                    container.api.uploadBlob(prepared.bytes, prepared.mimeType)
                }
                val bannerBlob = edit.newBannerUri?.let { uri ->
                    val prepared = ImageCompressor.prepareForUpload(getApplication(), uri)
                    container.api.uploadBlob(prepared.bytes, prepared.mimeType)
                }
                container.api.updateProfileRecord(
                    displayName = edit.displayName,
                    description = edit.description,
                    newAvatarBlob = avatarBlob,
                    newBannerBlob = bannerBlob,
                )

                // Sync profile links (app.bsky.actor.link)
                val existingByUri = (_uiState.value.currentUserProfile?.links ?: _uiState.value.ownProfile.profile?.links)
                    .orEmpty()
                    .associateBy { it.uri }
                val keptUris = normalizedLinks.mapNotNull { it.first }.toSet()
                val removedUris = edit.originalLinkUris - keptUris
                for (removedUri in removedUris) {
                    container.api.deleteRecordByUri(removedUri)
                }
                for ((existingUri, url, title) in normalizedLinks) {
                    if (existingUri == null) {
                        container.api.createProfileLink(url = url, title = title)
                    } else {
                        val prev = existingByUri[existingUri]
                        if (prev == null || prev.url != url || prev.title.orEmpty() != title) {
                            container.api.updateProfileLink(uri = existingUri, url = url, title = title)
                        }
                    }
                }

                val refreshed = runCatching { container.api.getProfile(session.did) }.getOrNull()
                _uiState.update { state ->
                    state.copy(
                        editProfile = EditProfileState(),
                        currentUserProfile = refreshed ?: state.currentUserProfile?.copy(
                            displayName = edit.displayName.trim(),
                            description = edit.description.trim(),
                        ),
                        ownProfile = state.ownProfile.copy(
                            profile = refreshed ?: state.ownProfile.profile?.copy(
                                displayName = edit.displayName.trim(),
                                description = edit.description.trim(),
                            ),
                        ),
                        statusMessage = "Profile updated.",
                    )
                }
                persistAccountSnapshot(session.did)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(editProfile = it.editProfile.copy(isSaving = false, error = msg)) }
                }
            }
        }
    }

    // --- Search & Discover ---

    fun loadDiscoverSurface(topic: String? = _uiState.value.search.selectedTopic) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(search = it.search.copy(selectedTopic = topic, isLoadingDiscover = true))
            }
            try {
                val (accounts, popularFeeds, trends) = coroutineScope {
                    val accDef = async {
                        if (topic.isNullOrBlank()) {
                            runCatching { container.api.getSuggestions(limit = 20).actors }.getOrDefault(emptyList())
                        } else {
                            runCatching { container.api.searchActors(topic, limit = 20).actors }.getOrDefault(emptyList())
                        }
                    }
                    val feedsDef = async {
                        if (_uiState.value.search.popularFeeds.isNotEmpty()) {
                            _uiState.value.search.popularFeeds
                        } else {
                            runCatching { container.api.getPopularFeedGenerators(limit = 15).feeds }.getOrDefault(emptyList())
                        }
                    }
                    val trendsDef = async {
                        if (_uiState.value.search.trendingTopics.isNotEmpty()) {
                            _uiState.value.search.trendingTopics
                        } else {
                            runCatching { container.api.getTrendingTopics(limit = 10).topics }.getOrDefault(emptyList())
                        }
                    }
                    Triple(accDef.await(), feedsDef.await(), trendsDef.await())
                }
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        search = it.search.copy(
                            isLoadingDiscover = false,
                            suggestedAccounts = accounts,
                            popularFeeds = popularFeeds,
                            trendingTopics = trends,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(search = it.search.copy(isLoadingDiscover = false), errorMessage = msg) }
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update {
            it.copy(
                search = it.search.copy(
                    query = query,
                    hasSearched = if (query.isBlank()) false else it.search.hasSearched,
                ),
            )
        }
    }

    fun onSearchSubTabChanged(tab: Int) {
        _uiState.update { it.copy(search = it.search.copy(activeSubTab = tab)) }
        if (_uiState.value.search.query.isNotBlank()) {
            submitSearch()
        }
    }

    fun clearSearch() {
        _uiState.update {
            it.copy(
                search = it.search.copy(
                    query = "",
                    hasSearched = false,
                    posts = emptyList(),
                    actors = emptyList(),
                    feeds = emptyList(),
                ),
            )
        }
    }

    fun submitSearch() {
        val query = _uiState.value.search.query.trim()
        if (query.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(search = it.search.copy(isLoading = true, hasSearched = true)) }
            try {
                val (postsRes, actorsRes, feedsRes) = coroutineScope {
                    val p = async { runCatching { container.api.searchPosts(query) }.getOrNull() }
                    val a = async { runCatching { container.api.searchActors(query) }.getOrNull() }
                    val f = async { runCatching { container.api.getPopularFeedGenerators(query = query) }.getOrNull() }
                    Triple(p.await(), a.await(), f.await())
                }
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        search = it.search.copy(
                            isLoading = false,
                            posts = postsRes?.posts.orEmpty(),
                            actors = actorsRes?.actors.orEmpty(),
                            feeds = feedsRes?.feeds.orEmpty(),
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(search = it.search.copy(isLoading = false), errorMessage = msg) }
                }
            }
        }
    }

    // --- Chat / Direct Messages ---

    fun requestGrantChatPermission() {
        promptCapabilityUpgrade(CosmoSkyCapability.DIRECT_MESSAGES, PendingCapabilityAction.LoadChat)
    }

    fun refreshConvos() {
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES)) return
        viewModelScope.launch {
            _uiState.update { it.copy(chat = it.chat.copy(isLoadingConvos = true)) }
            try {
                val res = container.api.listConvos()
                _uiState.update { it.copy(isOffline = false, chat = it.chat.copy(isLoadingConvos = false, convos = res.convos)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(chat = it.chat.copy(isLoadingConvos = false), errorMessage = msg) }
                }
            }
        }
    }

    fun openConvo(convo: ConvoView) {
        _uiState.update {
            it.copy(chat = it.chat.copy(activeConvo = convo, isLoadingMessages = true, messages = emptyList()))
        }
        viewModelScope.launch {
            try {
                val res = container.api.getConvoMessages(convo.id)
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        chat = it.chat.copy(
                            isLoadingMessages = false,
                            messages = res.parsedMessages(),
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(chat = it.chat.copy(isLoadingMessages = false), errorMessage = msg) }
                }
            }
        }
    }

    fun sendChatMessage(text: String) {
        val convo = _uiState.value.chat.activeConvo ?: return
        val session = _uiState.value.session ?: return
        if (!session.hasCapability(CosmoSkyCapability.DIRECT_MESSAGES)) return
        viewModelScope.launch {
            _uiState.update { it.copy(chat = it.chat.copy(isSending = true)) }
            try {
                val sent = container.api.sendConvoMessage(convo.id, text)
                _uiState.update {
                    it.copy(
                        isOffline = false,
                        chat = it.chat.copy(
                            isSending = false,
                            messages = listOf(sent) + it.chat.messages,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(chat = it.chat.copy(isSending = false), errorMessage = msg) }
                }
            }
        }
    }

    // --- Profile Feeds (Own & External) ---

    fun refreshOwnProfile() {
        val did = _uiState.value.session?.did ?: return
        loadOwnProfile(did, _uiState.value.ownProfile.activeTab)
    }

    fun selectOwnProfileTab(tab: ProfileFeedTab) {
        val did = _uiState.value.session?.did ?: return
        _uiState.update {
            it.copy(ownProfile = it.ownProfile.copy(activeTab = tab, posts = emptyList(), cursor = null))
        }
        loadOwnProfile(did, tab)
    }

    private fun loadOwnProfile(did: String, tab: ProfileFeedTab = _uiState.value.ownProfile.activeTab) {
        viewModelScope.launch {
            _uiState.update { it.copy(ownProfile = it.ownProfile.copy(actor = did, isLoading = true, error = null)) }
            try {
                val (profile, feedPage) = coroutineScope {
                    val p = async { container.api.getProfile(did) }
                    val f = async { fetchProfileFeedPage(did, tab, null) }
                    p.await() to f.await()
                }
                val deduped = feedPage.feed.distinctBy { item -> item.stableKey }
                _uiState.update { state ->
                    state.copy(
                        isOffline = false,
                        currentUserProfile = profile,
                        ownProfile = state.ownProfile.copy(
                            actor = did,
                            fallbackHandle = profile.handle,
                            profile = profile,
                            activeTab = tab,
                            posts = deduped,
                            cursor = feedPage.cursor,
                            isLoading = false,
                            error = null,
                        ),
                    )
                }
                if (tab == ProfileFeedTab.POSTS) {
                    persistAccountSnapshot(did)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { state ->
                        state.copy(
                            ownProfile = state.ownProfile.copy(
                                isLoading = false,
                                // Keep cached posts intact during network drop!
                                error = if (state.ownProfile.posts.isEmpty()) msg else null,
                            ),
                            errorMessage = msg,
                        )
                    }
                }
            }
        }
    }

    fun loadMoreOwnProfile() {
        val state = _uiState.value.ownProfile
        val cursor = state.cursor ?: return
        if (state.isLoading || state.isLoadingMore) return
        viewModelScope.launch {
            _uiState.update { it.copy(ownProfile = it.ownProfile.copy(isLoadingMore = true)) }
            try {
                val page = fetchProfileFeedPage(state.actor, state.activeTab, cursor)
                _uiState.update { current ->
                    val merged = (current.ownProfile.posts + page.feed).distinctBy { it.stableKey }
                    current.copy(
                        isOffline = false,
                        ownProfile = current.ownProfile.copy(
                            posts = merged,
                            cursor = if (page.feed.isEmpty()) null else page.cursor,
                            isLoadingMore = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    _uiState.update { it.copy(ownProfile = it.ownProfile.copy(isLoadingMore = false), errorMessage = msg) }
                }
            }
        }
    }

    fun refreshExternalProfile(actor: String) {
        val current = _uiState.value.backStack.lastOrNull() as? OverlayDestination.ExternalProfile ?: return
        loadExternalProfile(actor, current.state.activeTab)
    }

    fun selectExternalProfileTab(actor: String, tab: ProfileFeedTab) {
        updateExternalProfileState(actor) { it.copy(activeTab = tab, posts = emptyList(), cursor = null, isLoading = true) }
        loadExternalProfile(actor, tab)
    }

    private fun loadExternalProfile(actor: String, tab: ProfileFeedTab) {
        viewModelScope.launch {
            try {
                val (profile, feedPage) = coroutineScope {
                    val p = async { container.api.getProfile(actor) }
                    val f = async { fetchProfileFeedPage(actor, tab, null) }
                    p.await() to f.await()
                }
                updateExternalProfileState(actor) {
                    it.copy(
                        actor = profile.did,
                        fallbackHandle = profile.handle,
                        profile = profile,
                        activeTab = tab,
                        posts = feedPage.feed.distinctBy { item -> item.stableKey },
                        cursor = feedPage.cursor,
                        isLoading = false,
                        error = null,
                    )
                }
                _uiState.update { it.copy(isOffline = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    updateExternalProfileState(actor) { it.copy(isLoading = false, error = msg) }
                }
            }
        }
    }

    fun loadMoreExternalProfile(actor: String) {
        val current = _uiState.value.backStack.lastOrNull() as? OverlayDestination.ExternalProfile ?: return
        val state = current.state
        val cursor = state.cursor ?: return
        if (state.isLoading || state.isLoadingMore) return
        updateExternalProfileState(actor) { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            try {
                val page = fetchProfileFeedPage(state.actor, state.activeTab, cursor)
                updateExternalProfileState(state.actor) { existing ->
                    existing.copy(
                        posts = (existing.posts + page.feed).distinctBy { it.stableKey },
                        cursor = if (page.feed.isEmpty()) null else page.cursor,
                        isLoadingMore = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleApiFailure(e) { msg ->
                    updateExternalProfileState(state.actor) { it.copy(isLoadingMore = false, error = msg) }
                }
            }
        }
    }

    private suspend fun fetchProfileFeedPage(actor: String, tab: ProfileFeedTab, cursor: String?) =
        if (tab == ProfileFeedTab.LIKES) {
            container.api.getActorLikes(actor = actor, limit = 30, cursor = cursor)
        } else {
            container.api.getAuthorFeed(actor = actor, filter = tab.filter, limit = 30, cursor = cursor)
        }

    // --- Sign Out ---

    fun signOut() {
        viewModelScope.launch {
            pendingCapabilityAction = null
            _uiState.update {
                it.copy(
                    isLoadingFeed = false,
                    pendingUpgradePrompt = null,
                    statusMessage = null,
                    errorMessage = null,
                    backStack = emptyList(),
                    composer = ComposerState(),
                    editProfile = EditProfileState(),
                )
            }
            container.signOut(getApplication())
        }
    }

    // --- State Patching & Transient Network Error Handling ---

    private fun patchPostEverywhere(updated: PostView) {
        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { if (it.post.uri == updated.uri) it.copy(post = updated) else it },
                search = state.search.copy(
                    posts = state.search.posts.map { if (it.uri == updated.uri) updated else it },
                ),
                ownProfile = state.ownProfile.copy(
                    posts = state.ownProfile.posts.map { if (it.post.uri == updated.uri) it.copy(post = updated) else it },
                ),
                backStack = state.backStack.map { dest ->
                    when (dest) {
                        is OverlayDestination.Thread -> dest.copy(
                            state = dest.state.copy(
                                rootNode = dest.state.rootNode?.let { patchThreadNode(it, updated) },
                            ),
                        )
                        is OverlayDestination.ExternalProfile -> dest.copy(
                            state = dest.state.copy(
                                posts = dest.state.posts.map { if (it.post.uri == updated.uri) it.copy(post = updated) else it },
                            ),
                        )
                        OverlayDestination.Settings -> dest
                    }
                },
            )
        }
    }

    private fun removePostEverywhere(postUri: String) {
        _uiState.update { state ->
            state.copy(
                posts = state.posts.filterNot { it.post.uri == postUri },
                search = state.search.copy(posts = state.search.posts.filterNot { it.uri == postUri }),
                ownProfile = state.ownProfile.copy(posts = state.ownProfile.posts.filterNot { it.post.uri == postUri }),
                backStack = state.backStack.filterNot { it is OverlayDestination.Thread && it.state.postUri == postUri },
            )
        }
    }

    private fun patchActorFollowEverywhere(updated: Profile) {
        _uiState.update { state ->
            state.copy(
                search = state.search.copy(
                    busyFollowDids = state.search.busyFollowDids - updated.did,
                    suggestedAccounts = state.search.suggestedAccounts.map { if (it.did == updated.did) updated else it },
                    actors = state.search.actors.map { if (it.did == updated.did) updated else it },
                ),
                backStack = state.backStack.map { dest ->
                    if (dest is OverlayDestination.ExternalProfile &&
                        (dest.state.actor == updated.did || dest.state.profile?.did == updated.did)
                    ) {
                        dest.copy(state = dest.state.copy(profile = updated, isFollowBusy = false))
                    } else {
                        dest
                    }
                },
            )
        }
    }

    private fun patchThreadNode(node: ThreadNode, updated: PostView): ThreadNode = when (node) {
        is ThreadNode.Post -> node.copy(
            post = if (node.post.uri == updated.uri) updated else node.post,
            parent = node.parent?.let { patchThreadNode(it, updated) },
            replies = node.replies.map { patchThreadNode(it, updated) },
        )
        is ThreadNode.NotFound, is ThreadNode.Blocked -> node
    }

    private fun updateTopThread(postUri: String, transform: (ThreadUiState) -> ThreadUiState) {
        _uiState.update { state ->
            val updated = state.backStack.map { dest ->
                if (dest is OverlayDestination.Thread && dest.state.postUri == postUri) {
                    dest.copy(state = transform(dest.state))
                } else {
                    dest
                }
            }
            state.copy(backStack = updated)
        }
    }

    private fun updateExternalProfileState(actorKey: String, transform: (ProfileUiState) -> ProfileUiState) {
        _uiState.update { state ->
            val updated = state.backStack.map { dest ->
                if (dest is OverlayDestination.ExternalProfile &&
                    (dest.state.actor == actorKey || dest.state.profile?.did == actorKey || dest.state.profile?.handle == actorKey)
                ) {
                    dest.copy(state = transform(dest.state))
                } else {
                    dest
                }
            }
            state.copy(backStack = updated)
        }
    }

    /**
     * Distinguishes real session expiry (`invalid_grant`) from transient DNS/network drops
     * (e.g. `UnknownHostException` contacting the discovered token endpoint or PDS).
     * Never clears session, cached profile, or cached feeds on transient network failures.
     */
    private suspend fun handleApiFailure(e: Exception, onMessage: (String?) -> Unit) {
        when {
            e is OAuthSessionExpiredException -> {
                container.signOut(getApplication())
                onMessage(e.message ?: "Your session expired. Please sign in again.")
            }
            AtProtoOAuthClient.isTransientNetworkError(e) -> {
                _uiState.update { it.copy(isOffline = true) }
                scheduleAutoReconnectIfOnline()
                // Show subtle offline banner instead of noisy host-resolution error dialog
                onMessage(null)
            }
            e is AtProtoApiException -> {
                onMessage(e.message ?: "Unable to load ATProto content.")
            }
            else -> {
                onMessage(e.message ?: "Unable to reach your server.")
            }
        }
    }

    companion object {
        private const val MAX_TIMELINE_ITEMS = 450
    }
}
