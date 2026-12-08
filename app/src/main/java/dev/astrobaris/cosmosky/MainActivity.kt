package dev.astrobaris.cosmosky

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.astrobaris.cosmosky.data.AtProtoTextUtils
import dev.astrobaris.cosmosky.data.ConvoView
import dev.astrobaris.cosmosky.data.EmbedImageView
import dev.astrobaris.cosmosky.data.FeedGeneratorView
import dev.astrobaris.cosmosky.data.FeedItem
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.ReplyGateRule
import dev.astrobaris.cosmosky.data.ThemeMode
import dev.astrobaris.cosmosky.data.sanitizeWebUrl
import dev.astrobaris.cosmosky.notifications.NotificationWorker
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.ui.components.FeedPostRow
import dev.astrobaris.cosmosky.ui.components.FullScreenImageViewer
import dev.astrobaris.cosmosky.ui.components.PostActionCallbacks
import dev.astrobaris.cosmosky.ui.components.UserAvatar
import dev.astrobaris.cosmosky.ui.screens.ChatTabScreen
import dev.astrobaris.cosmosky.ui.screens.ComposerScreen
import dev.astrobaris.cosmosky.ui.screens.ConversationDetailScreen
import dev.astrobaris.cosmosky.ui.screens.EditProfileScreen
import dev.astrobaris.cosmosky.ui.screens.FeedGeneratorRow
import dev.astrobaris.cosmosky.ui.screens.NotificationsScreen
import dev.astrobaris.cosmosky.ui.screens.ProfileFeedTab
import dev.astrobaris.cosmosky.ui.screens.ProfileScreen
import dev.astrobaris.cosmosky.ui.screens.SearchScreen
import dev.astrobaris.cosmosky.ui.screens.SettingsScreen
import dev.astrobaris.cosmosky.ui.screens.ThreadScreen
import dev.astrobaris.cosmosky.ui.theme.CosmoSkyTheme
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            CosmoSkyTheme(appearance = uiState.appearance) {
                LaunchedEffect(uiState.pendingAuthUrl) {
                    val url = uiState.pendingAuthUrl ?: return@LaunchedEffect
                    launchOAuthBrowser(url)
                }

                CosmoSkyRootContent(
                    uiState = uiState,
                    onIdentifierChanged = viewModel::onIdentifierChanged,
                    onSignInClick = viewModel::startSignIn,
                    onSelectTab = viewModel::selectTab,
                    onSelectFeed = viewModel::selectFeedSource,
                    onOpenFeedsSheet = viewModel::openFeedsSheet,
                    onCloseFeedsSheet = viewModel::closeFeedsSheet,
                    onOpenCustomFeed = viewModel::openCustomFeedFromDiscover,
                    onRefreshFeed = viewModel::refreshFeed,
                    onLoadMoreFeed = viewModel::loadMoreFeed,
                    onRetryReconnect = viewModel::retryAfterReconnect,
                    onRefreshNotifications = viewModel::refreshNotifications,
                    onLoadMoreNotifications = viewModel::loadMoreNotifications,
                    onOpenThread = viewModel::openThread,
                    onOpenProfile = viewModel::openProfile,
                    onOpenSettings = viewModel::openSettings,
                    onOpenEditProfile = viewModel::openEditProfile,
                    onCloseEditProfile = viewModel::closeEditProfile,
                    onEditDisplayNameChange = viewModel::onEditProfileDisplayNameChanged,
                    onEditDescriptionChange = viewModel::onEditProfileDescriptionChanged,
                    onEditPickAvatar = viewModel::onEditProfilePickAvatar,
                    onEditPickBanner = viewModel::onEditProfilePickBanner,
                    onEditAvatarPicked = viewModel::onEditProfileAvatarPicked,
                    onEditBannerPicked = viewModel::onEditProfileBannerPicked,
                    onEditAddLink = viewModel::onEditProfileAddLink,
                    onEditUpdateLink = viewModel::onEditProfileUpdateLink,
                    onEditRemoveLink = viewModel::onEditProfileRemoveLink,
                    onSaveEditProfile = viewModel::saveProfileEdit,
                    onPopOverlay = { viewModel.popOverlay() },
                    onOpenComposer = { reply, quote, media ->
                        viewModel.requestOpenComposer(replyTo = reply, quotedPost = quote, launchMedia = media)
                    },
                    onCloseComposer = viewModel::closeComposer,
                    onComposerTextChanged = viewModel::onComposerTextChanged,
                    onComposerRequestMedia = viewModel::requestComposerMedia,
                    onMediaPickerConsumed = viewModel::onMediaPickerConsumed,
                    onComposerImagesPicked = viewModel::onComposerImagesPicked,
                    onComposerVideoPicked = viewModel::onComposerVideoPicked,
                    onComposerRemoveAttachment = viewModel::onComposerRemoveAttachment,
                    onComposerRemoveVideo = viewModel::onComposerRemoveVideo,
                    onComposerRemoveQuote = viewModel::onComposerRemoveQuote,
                    onComposerUpdateAltText = viewModel::onComposerUpdateAltText,
                    onComposerUpdateVideoAltText = viewModel::onComposerUpdateVideoAltText,
                    onComposerSelectLanguage = viewModel::onComposerSelectLanguage,
                    onComposerToggleSelfLabel = viewModel::onComposerToggleSelfLabel,
                    onComposerSelectReplyGate = viewModel::onComposerSelectReplyGate,
                    onSubmitComposerPost = viewModel::submitComposerPost,
                    onLikeClick = viewModel::onLikeClick,
                    onRepostClick = viewModel::onRepostClick,
                    onBookmarkClick = viewModel::onBookmarkClick,
                    onDeletePostClick = viewModel::onDeletePostClick,
                    onShareText = ::shareText,
                    onCopyText = ::copyToClipboard,
                    onOpenExternalUrl = ::openExternalUrl,
                    onSearchHashtag = viewModel::searchHashtag,
                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                    onSearchSubTabChange = viewModel::onSearchSubTabChanged,
                    onSubmitSearch = viewModel::submitSearch,
                    onClearSearch = viewModel::clearSearch,
                    onSelectDiscoverTopic = viewModel::loadDiscoverSurface,
                    onGrantChatPermission = viewModel::requestGrantChatPermission,
                    onRefreshConvos = viewModel::refreshConvos,
                    onOpenConvo = viewModel::openConvo,
                    onSendChatMessage = viewModel::sendChatMessage,
                    onRefreshOwnProfile = viewModel::refreshOwnProfile,
                    onSelectOwnProfileTab = viewModel::selectOwnProfileTab,
                    onLoadMoreOwnProfile = viewModel::loadMoreOwnProfile,
                    onRefreshExternalProfile = viewModel::refreshExternalProfile,
                    onSelectExternalProfileTab = viewModel::selectExternalProfileTab,
                    onLoadMoreExternalProfile = viewModel::loadMoreExternalProfile,
                    onToggleFollow = viewModel::onToggleFollow,
                    onMessageUser = viewModel::onStartDirectMessage,
                    onUpdateActivitySubscription = viewModel::onUpdateActivitySubscription,
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetUseMaterialYou = viewModel::setUseMaterialYou,
                    onEnableUnifiedPush = viewModel::enableUnifiedPush,
                    onDisableUnifiedPush = viewModel::disableUnifiedPush,
                    onSaveUnifiedPushBridge = viewModel::saveAndSyncUnifiedPushBridge,
                    onTriggerImmediatePoll = viewModel::triggerImmediateNotificationCheck,
                    onPromptCapability = { cap -> viewModel.promptCapabilityUpgrade(cap) },
                    onDismissCapabilityPrompt = viewModel::dismissCapabilityPrompt,
                    onConfirmCapabilityUpgrade = viewModel::requestCapabilityUpgrade,
                    onSignOut = viewModel::signOut,
                    onDismissError = viewModel::dismissError,
                    onDismissStatus = viewModel::dismissStatus,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        val requestedTab = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        if (requestedTab in TAB_HOME..TAB_PROFILE) {
            viewModel.selectTab(requestedTab)
            intent.removeExtra(EXTRA_OPEN_TAB)
        }

        val deepLinkPost = intent.getStringExtra(EXTRA_DEEP_LINK_POST_URI)
        val deepLinkActor = intent.getStringExtra(EXTRA_DEEP_LINK_ACTOR_DID)
        if (!deepLinkPost.isNullOrBlank() || !deepLinkActor.isNullOrBlank()) {
            intent.removeExtra(EXTRA_DEEP_LINK_POST_URI)
            intent.removeExtra(EXTRA_DEEP_LINK_ACTOR_DID)
            viewModel.handleNotificationDeepLink(deepLinkPost, deepLinkActor)
        }

        val dataUri = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && isOAuthCallbackUri(dataUri)) {
            intent.data = null
            viewModel.handleOAuthCallback(dataUri.toString())
        }
    }

    internal fun isOAuthCallbackUri(uri: Uri): Boolean =
        AppContainer.get(this).oauthConfig.matchesRedirectUri(uri.toString())

    private fun launchOAuthBrowser(url: String) {
        val uri = Uri.parse(url)
        val launched = runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(this, uri)
        }.isSuccess

        if (launched) {
            viewModel.onAuthUrlLaunched()
            return
        }

        val fallback = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.isSuccess

        if (fallback) {
            viewModel.onAuthUrlLaunched()
        } else {
            viewModel.onAuthLaunchFailed("No browser available to open the ATProto OAuth authorization page.")
        }
    }

    private fun openExternalUrl(rawUrl: String) {
        val safeUrl = sanitizeWebUrl(rawUrl) ?: return
        val uri = Uri.parse(safeUrl)
        val opened = runCatching {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, uri)
        }.isSuccess
        if (!opened) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        }
    }

    private fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Share")) }
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("CosmoSky", text))
        viewModel.showTransientStatus("Copied to clipboard.")
    }

    companion object {
        const val EXTRA_OPEN_TAB = "dev.astrobaris.cosmosky.OPEN_TAB"
        const val EXTRA_DEEP_LINK_POST_URI = "dev.astrobaris.cosmosky.DEEP_LINK_POST_URI"
        const val EXTRA_DEEP_LINK_ACTOR_DID = "dev.astrobaris.cosmosky.DEEP_LINK_ACTOR_DID"

        // Matches Bluesky bottom nav order: Home | Search | Chat | Notifications | Profile
        const val TAB_HOME = 0
        const val TAB_SEARCH = 1
        const val TAB_CHAT = 2
        const val TAB_NOTIFICATIONS = 3
        const val TAB_PROFILE = 4
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CosmoSkyRootContent(
    uiState: CosmoSkyUiState,
    onIdentifierChanged: (String) -> Unit,
    onSignInClick: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onSelectFeed: (String) -> Unit,
    onOpenFeedsSheet: () -> Unit = {},
    onCloseFeedsSheet: () -> Unit = {},
    onOpenCustomFeed: (FeedGeneratorView) -> Unit = {},
    onRefreshFeed: () -> Unit,
    onLoadMoreFeed: () -> Unit,
    onRetryReconnect: () -> Unit = {},
    onRefreshNotifications: () -> Unit,
    onLoadMoreNotifications: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEditProfile: () -> Unit = {},
    onCloseEditProfile: () -> Unit = {},
    onEditDisplayNameChange: (String) -> Unit = {},
    onEditDescriptionChange: (String) -> Unit = {},
    onEditPickAvatar: () -> Unit = {},
    onEditPickBanner: () -> Unit = {},
    onEditAvatarPicked: (Uri?) -> Unit = {},
    onEditBannerPicked: (Uri?) -> Unit = {},
    onEditAddLink: () -> Unit = {},
    onEditUpdateLink: (String, String, String) -> Unit = { _, _, _ -> },
    onEditRemoveLink: (String) -> Unit = {},
    onSaveEditProfile: () -> Unit = {},
    onPopOverlay: () -> Unit,
    onOpenComposer: (PostView?, PostView?, MediaPickerRequest?) -> Unit,
    onCloseComposer: () -> Unit,
    onComposerTextChanged: (String) -> Unit,
    onComposerRequestMedia: (MediaPickerRequest) -> Unit = {},
    onMediaPickerConsumed: () -> Unit = {},
    onComposerImagesPicked: (List<Uri>) -> Unit,
    onComposerVideoPicked: (Uri?) -> Unit = {},
    onComposerRemoveAttachment: (Int) -> Unit,
    onComposerRemoveVideo: () -> Unit = {},
    onComposerRemoveQuote: () -> Unit = {},
    onComposerUpdateAltText: (Int, String) -> Unit,
    onComposerUpdateVideoAltText: (String) -> Unit = {},
    onComposerSelectLanguage: (String) -> Unit = {},
    onComposerToggleSelfLabel: (String) -> Unit = {},
    onComposerSelectReplyGate: (ReplyGateRule) -> Unit = {},
    onSubmitComposerPost: () -> Unit,
    onLikeClick: (PostView) -> Unit,
    onRepostClick: (PostView) -> Unit,
    onBookmarkClick: (PostView) -> Unit = {},
    onDeletePostClick: (PostView) -> Unit = {},
    onShareText: (String) -> Unit,
    onCopyText: (String) -> Unit = {},
    onOpenExternalUrl: (String) -> Unit,
    onSearchHashtag: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubTabChange: (Int) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onSelectDiscoverTopic: (String?) -> Unit = {},
    onGrantChatPermission: () -> Unit,
    onRefreshConvos: () -> Unit,
    onOpenConvo: (ConvoView) -> Unit,
    onSendChatMessage: (String) -> Unit,
    onRefreshOwnProfile: () -> Unit = {},
    onSelectOwnProfileTab: (ProfileFeedTab) -> Unit,
    onLoadMoreOwnProfile: () -> Unit,
    onRefreshExternalProfile: (String) -> Unit = {},
    onSelectExternalProfileTab: (String, ProfileFeedTab) -> Unit,
    onLoadMoreExternalProfile: (String) -> Unit,
    onToggleFollow: (Profile) -> Unit,
    onMessageUser: (Profile) -> Unit = {},
    onUpdateActivitySubscription: (Profile, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onSetThemeMode: (ThemeMode) -> Unit = {},
    onSetUseMaterialYou: (Boolean) -> Unit = {},
    onEnableUnifiedPush: (String) -> Unit = {},
    onDisableUnifiedPush: () -> Unit = {},
    onSaveUnifiedPushBridge: (String) -> Unit = {},
    onTriggerImmediatePoll: () -> Unit = {},
    onPromptCapability: (CosmoSkyCapability) -> Unit,
    onDismissCapabilityPrompt: () -> Unit,
    onConfirmCapabilityUpgrade: (CosmoSkyCapability) -> Unit,
    onSignOut: () -> Unit,
    onDismissError: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    if (uiState.isInitializing) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val session = uiState.session
    if (session == null) {
        SignedOutScreen(
            uiState = uiState,
            onIdentifierChanged = onIdentifierChanged,
            onSignInClick = onSignInClick,
            onDismissError = onDismissError,
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extended = LocalCosmoSkyColors.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var askedNotificationPermission by rememberSaveable(session.did) { mutableStateOf(false) }
    var fullScreenImage by remember { mutableStateOf<EmbedImageView?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Preserved per-tab scroll positions
    val homeListState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val chatListState = rememberLazyListState()
    val notifListState = rememberLazyListState()
    val ownProfileListState = rememberLazyListState()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) NotificationWorker.schedule(context)
    }

    val multiImagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4),
    ) { uris ->
        if (uris.isNotEmpty()) onComposerImagesPicked(uris)
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onComposerVideoPicked(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val captured = pendingCameraUri
        pendingCameraUri = null
        if (success && captured != null) {
            onComposerImagesPicked(listOf(captured))
        }
    }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> onEditAvatarPicked(uri) }

    val bannerPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> onEditBannerPicked(uri) }

    LaunchedEffect(uiState.pendingMediaPicker) {
        val req = uiState.pendingMediaPicker ?: return@LaunchedEffect
        onMediaPickerConsumed()
        when (req) {
            MediaPickerRequest.COMPOSER_IMAGES -> {
                multiImagePickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            MediaPickerRequest.COMPOSER_VIDEO -> {
                videoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            MediaPickerRequest.COMPOSER_CAMERA -> {
                val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
                val photoFile = File(cameraDir, "capture_${System.currentTimeMillis()}.jpg")
                val uri = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                }.getOrNull()
                if (uri != null) {
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                }
            }
            MediaPickerRequest.EDIT_PROFILE_AVATAR -> {
                avatarPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            MediaPickerRequest.EDIT_PROFILE_BANNER -> {
                bannerPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
    }

    LaunchedEffect(session.did, uiState.grantedCapabilities) {
        if (CosmoSkyCapability.NOTIFICATIONS in uiState.grantedCapabilities) {
            if (NotificationWorker.canPostNotifications(context)) {
                NotificationWorker.schedule(context)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotificationPermission) {
                askedNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val hasActiveOverlay = drawerState.isOpen ||
        fullScreenImage != null ||
        uiState.editProfile.isOpen ||
        uiState.composer.isOpen ||
        uiState.showFeedsSheet ||
        uiState.chat.activeConvo != null ||
        uiState.backStack.isNotEmpty() ||
        uiState.selectedTab != MainActivity.TAB_HOME

    BackHandler(enabled = hasActiveOverlay) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            fullScreenImage != null -> fullScreenImage = null
            uiState.editProfile.isOpen || uiState.composer.isOpen || uiState.showFeedsSheet || uiState.chat.activeConvo != null || uiState.backStack.isNotEmpty() -> onPopOverlay()
            uiState.selectedTab != MainActivity.TAB_HOME -> onSelectTab(MainActivity.TAB_HOME)
        }
    }

    val postCallbacks = remember(
        onOpenThread,
        onOpenProfile,
        onOpenComposer,
        onRepostClick,
        onLikeClick,
        onBookmarkClick,
        onDeletePostClick,
        onShareText,
        onCopyText,
        onOpenExternalUrl,
        onSearchHashtag,
    ) {
        PostActionCallbacks(
            onOpenThread = onOpenThread,
            onOpenProfile = onOpenProfile,
            onReplyClick = { post -> onOpenComposer(post, null, null) },
            onRepostClick = onRepostClick,
            onQuoteClick = { post -> onOpenComposer(null, post, null) },
            onLikeClick = onLikeClick,
            onBookmarkClick = onBookmarkClick,
            onShareClick = { post -> onShareText(post.shareUrl) },
            onDeleteClick = onDeletePostClick,
            onCopyText = onCopyText,
            onLinkClick = onOpenExternalUrl,
            onHashtagClick = onSearchHashtag,
            onImageClick = { img -> fullScreenImage = img },
        )
    }

    // Progressive OAuth capability upgrade confirmation dialog
    uiState.pendingUpgradePrompt?.let { capability ->
        AlertDialog(
            onDismissRequest = onDismissCapabilityPrompt,
            title = { Text("Allow ${capability.displayName}?") },
            text = { Text(capability.permissionPrompt) },
            confirmButton = {
                TextButton(onClick = { onConfirmCapabilityUpgrade(capability) }) { Text("Authorize") }
            },
            dismissButton = {
                TextButton(onClick = onDismissCapabilityPrompt) { Text("Not now") }
            },
        )
    }

    fullScreenImage?.let { img ->
        FullScreenImageViewer(image = img, onDismiss = { fullScreenImage = null })
    }

    if (uiState.showFeedsSheet) {
        ModalBottomSheet(onDismissRequest = onCloseFeedsSheet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = "Pinned feeds & lists",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                uiState.feedSources.forEach { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectFeed(source.id)
                                onCloseFeedsSheet()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = source.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (source.id == uiState.selectedFeedId) FontWeight.Bold else FontWeight.Normal,
                            color = if (source.id == uiState.selectedFeedId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        if (source.kind == FeedSourceKind.LIST_FEED) {
                            Text(
                                text = "List",
                                style = MaterialTheme.typography.labelSmall,
                                color = extended.mutedText,
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                }

                if (uiState.savedFeedSources.isNotEmpty()) {
                    Text(
                        text = "Saved feeds & lists",
                        style = MaterialTheme.typography.titleSmall,
                        color = extended.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    uiState.savedFeedSources.forEach { source ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectFeed(source.id)
                                    onCloseFeedsSheet()
                                }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = source.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (source.kind == FeedSourceKind.LIST_FEED) "List" else "Feed",
                                style = MaterialTheme.typography.labelSmall,
                                color = extended.mutedText,
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    }
                }

                if (uiState.search.popularFeeds.isNotEmpty()) {
                    Text(
                        text = "Discover popular feeds",
                        style = MaterialTheme.typography.titleSmall,
                        color = extended.mutedText,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(uiState.search.popularFeeds, key = { it.uri }) { feed ->
                            FeedGeneratorRow(feed = feed, onClick = { onOpenCustomFeed(feed) })
                            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                        }
                    }
                }
            }
        }
    }

    // Full-screen Edit Profile modal
    if (uiState.editProfile.isOpen) {
        EditProfileScreen(
            state = uiState.editProfile,
            handle = uiState.currentUserProfile?.handle ?: session.handle ?: "",
            onDisplayNameChange = onEditDisplayNameChange,
            onDescriptionChange = onEditDescriptionChange,
            onPickAvatar = onEditPickAvatar,
            onPickBanner = onEditPickBanner,
            onAddLink = onEditAddLink,
            onUpdateLink = onEditUpdateLink,
            onRemoveLink = onEditRemoveLink,
            onSave = onSaveEditProfile,
            onDismiss = onCloseEditProfile,
        )
        return
    }

    // Full-screen Composer overlay
    if (uiState.composer.isOpen) {
        ComposerScreen(
            state = uiState.composer,
            currentUserProfile = uiState.currentUserProfile,
            fallbackHandle = session.handle ?: "",
            onTextChange = onComposerTextChanged,
            onAttachImageClick = { onComposerRequestMedia(MediaPickerRequest.COMPOSER_IMAGES) },
            onCameraClick = { onComposerRequestMedia(MediaPickerRequest.COMPOSER_CAMERA) },
            onAttachVideoClick = { onComposerRequestMedia(MediaPickerRequest.COMPOSER_VIDEO) },
            onRemoveAttachment = onComposerRemoveAttachment,
            onRemoveVideo = onComposerRemoveVideo,
            onRemoveQuote = onComposerRemoveQuote,
            onUpdateAltText = onComposerUpdateAltText,
            onUpdateVideoAltText = onComposerUpdateVideoAltText,
            onSelectLanguage = onComposerSelectLanguage,
            onToggleSelfLabel = onComposerToggleSelfLabel,
            onSelectReplyGate = onComposerSelectReplyGate,
            onSubmit = onSubmitComposerPost,
            onDismiss = onCloseComposer,
        )
        return
    }

    // Active Chat Conversation overlay
    uiState.chat.activeConvo?.let { convo ->
        ConversationDetailScreen(
            convo = convo,
            myDid = session.did,
            messages = uiState.chat.messages,
            isLoading = uiState.chat.isLoadingMessages,
            isSending = uiState.chat.isSending,
            onSendMessage = onSendChatMessage,
            onOpenProfile = { did ->
                onPopOverlay()
                onOpenProfile(did)
            },
            onBack = onPopOverlay,
        )
        return
    }

    // Top-of-stack secondary screens (Thread / External Profile / Settings)
    uiState.backStack.lastOrNull()?.let { destination ->
        when (destination) {
            is OverlayDestination.Thread -> {
                ThreadScreen(
                    state = destination.state,
                    currentUserProfile = uiState.currentUserProfile,
                    currentUserDid = session.did,
                    fallbackHandle = session.handle ?: "",
                    callbacks = postCallbacks,
                    onBack = onPopOverlay,
                )
            }
            is OverlayDestination.ExternalProfile -> {
                val extListState = remember(destination.state.actor) { LazyListState() }
                ProfileScreen(
                    state = destination.state,
                    isOwnProfile = false,
                    currentUserDid = session.did,
                    listState = extListState,
                    callbacks = postCallbacks,
                    onRefresh = { onRefreshExternalProfile(destination.state.actor) },
                    onSelectSubTab = { tab -> onSelectExternalProfileTab(destination.state.actor, tab) },
                    onLoadMore = { onLoadMoreExternalProfile(destination.state.actor) },
                    onToggleFollow = onToggleFollow,
                    onEditProfile = {},
                    onShareProfile = onShareText,
                    onCopyHandle = onCopyText,
                    onOpenSettings = onOpenSettings,
                    onMessageUser = onMessageUser,
                    onUpdateActivitySubscription = onUpdateActivitySubscription,
                    onBack = onPopOverlay,
                )
            }
            OverlayDestination.Settings -> {
                SettingsScreen(
                    session = session,
                    displayHandle = uiState.currentUserProfile?.handle ?: session.handle,
                    grantedCapabilities = uiState.grantedCapabilities,
                    appearance = uiState.appearance,
                    unifiedPush = uiState.unifiedPush,
                    onSetThemeMode = onSetThemeMode,
                    onSetUseMaterialYou = onSetUseMaterialYou,
                    onEnableUnifiedPush = onEnableUnifiedPush,
                    onDisableUnifiedPush = onDisableUnifiedPush,
                    onSaveUnifiedPushBridge = onSaveUnifiedPushBridge,
                    onTriggerImmediatePoll = onTriggerImmediatePoll,
                    onCopyText = onCopyText,
                    onEditProfile = onOpenEditProfile,
                    onRequestCapability = onPromptCapability,
                    onOpenUrl = onOpenExternalUrl,
                    onSignOut = onSignOut,
                    onBack = onPopOverlay,
                )
            }
        }
        return
    }

    // Main Bluesky-style client shell with Navigation Drawer + 5-tab Bottom Bar
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.background,
            ) {
                val profile = uiState.currentUserProfile
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UserAvatar(
                        avatarUrl = profile?.safeAvatarUrl,
                        label = profile?.label ?: session.handle ?: "CosmoSky",
                        size = 54.dp,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onSelectTab(MainActivity.TAB_PROFILE)
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = profile?.label ?: session.handle?.let { "@$it" } ?: "CosmoSky",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    (profile?.handle ?: session.handle)?.let { h ->
                        Text(
                            text = "@$h",
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.mutedText,
                        )
                    }
                    if (profile != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "${AtProtoTextUtils.formatCompactCount(profile.followersCount ?: 0).ifEmpty { "0" }} followers",
                                style = MaterialTheme.typography.labelMedium,
                                color = extended.mutedText,
                            )
                            Text(
                                text = "${AtProtoTextUtils.formatCompactCount(profile.followsCount ?: 0).ifEmpty { "0" }} following",
                                style = MaterialTheme.typography.labelMedium,
                                color = extended.mutedText,
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                Spacer(Modifier.height(6.dp))
                NavigationDrawerItem(
                    label = { Text("Home") },
                    icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                    selected = uiState.selectedTab == MainActivity.TAB_HOME,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onSelectTab(MainActivity.TAB_HOME)
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Discover & Search") },
                    icon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    selected = uiState.selectedTab == MainActivity.TAB_SEARCH,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onSelectTab(MainActivity.TAB_SEARCH)
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Feeds") },
                    icon = { Icon(Icons.Outlined.Tag, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenFeedsSheet()
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Chat") },
                    icon = { Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null) },
                    selected = uiState.selectedTab == MainActivity.TAB_CHAT,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onSelectTab(MainActivity.TAB_CHAT)
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Notifications") },
                    icon = { Icon(Icons.Outlined.Notifications, contentDescription = null) },
                    selected = uiState.selectedTab == MainActivity.TAB_NOTIFICATIONS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onSelectTab(MainActivity.TAB_NOTIFICATIONS)
                    },
                )
                NavigationDrawerItem(
                    label = { Text("Profile") },
                    icon = { Icon(Icons.Outlined.PersonOutline, contentDescription = null) },
                    selected = uiState.selectedTab == MainActivity.TAB_PROFILE,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onSelectTab(MainActivity.TAB_PROFILE)
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = extended.hairlineDivider)
                NavigationDrawerItem(
                    label = { Text("Settings") },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenSettings()
                    },
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                when (uiState.selectedTab) {
                    MainActivity.TAB_HOME -> CompactFeedHeader(
                        feedSources = uiState.feedSources,
                        selectedFeedId = uiState.selectedFeedId,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onLogoClick = { scope.launch { homeListState.animateScrollToItem(0) } },
                        onFeedsClick = onOpenFeedsSheet,
                        onSelectFeed = onSelectFeed,
                    )
                    MainActivity.TAB_SEARCH -> CompactSectionHeader(
                        title = "Discover",
                        onMenuClick = { scope.launch { drawerState.open() } },
                    )
                    MainActivity.TAB_CHAT -> CompactSectionHeader(
                        title = "Chat",
                        onMenuClick = { scope.launch { drawerState.open() } },
                    )
                    MainActivity.TAB_NOTIFICATIONS -> CompactSectionHeader(
                        title = "Notifications",
                        onMenuClick = { scope.launch { drawerState.open() } },
                    )
                    MainActivity.TAB_PROFILE -> Unit // Full-bleed banner header inside ProfileScreen
                }
            },
            floatingActionButton = {
                if (uiState.selectedTab == MainActivity.TAB_HOME || uiState.selectedTab == MainActivity.TAB_PROFILE) {
                    FloatingActionButton(
                        onClick = { onOpenComposer(null, null, null) },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("compose_fab"),
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "New post")
                    }
                }
            },
            bottomBar = {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp,
                    ) {
                        val itemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = extended.mutedText,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedTextColor = extended.mutedText,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        )
                        // 1. Home
                        NavigationBarItem(
                            selected = uiState.selectedTab == MainActivity.TAB_HOME,
                            onClick = {
                                if (uiState.selectedTab == MainActivity.TAB_HOME) {
                                    scope.launch { homeListState.animateScrollToItem(0) }
                                } else {
                                    onSelectTab(MainActivity.TAB_HOME)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == MainActivity.TAB_HOME) Icons.Filled.Home else Icons.Outlined.Home,
                                    contentDescription = "Home",
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier.testTag("nav_home"),
                        )
                        // 2. Search / Discover
                        NavigationBarItem(
                            selected = uiState.selectedTab == MainActivity.TAB_SEARCH,
                            onClick = { onSelectTab(MainActivity.TAB_SEARCH) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == MainActivity.TAB_SEARCH) Icons.Filled.Search else Icons.Outlined.Search,
                                    contentDescription = "Search",
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier.testTag("nav_search"),
                        )
                        // 3. Chat (matches Bluesky order: Home | Search | Chat | Notifications | Profile)
                        NavigationBarItem(
                            selected = uiState.selectedTab == MainActivity.TAB_CHAT,
                            onClick = { onSelectTab(MainActivity.TAB_CHAT) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.selectedTab == MainActivity.TAB_CHAT) {
                                        Icons.AutoMirrored.Filled.Chat
                                    } else {
                                        Icons.AutoMirrored.Outlined.Chat
                                    },
                                    contentDescription = "Chat",
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier.testTag("nav_chat"),
                        )
                        // 4. Notifications
                        NavigationBarItem(
                            selected = uiState.selectedTab == MainActivity.TAB_NOTIFICATIONS,
                            onClick = { onSelectTab(MainActivity.TAB_NOTIFICATIONS) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (uiState.unreadNotificationCount > 0) {
                                            Badge {
                                                Text(
                                                    text = if (uiState.unreadNotificationCount > 99) "99+" else uiState.unreadNotificationCount.toString(),
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = if (uiState.selectedTab == MainActivity.TAB_NOTIFICATIONS) {
                                            Icons.Filled.Notifications
                                        } else {
                                            Icons.Outlined.Notifications
                                        },
                                        contentDescription = "Notifications",
                                    )
                                }
                            },
                            colors = itemColors,
                            modifier = Modifier.testTag("nav_notifications"),
                        )
                        // 5. Profile (displays actual logged-in user avatar when available!)
                        NavigationBarItem(
                            selected = uiState.selectedTab == MainActivity.TAB_PROFILE,
                            onClick = { onSelectTab(MainActivity.TAB_PROFILE) },
                            icon = {
                                val avatarUrl = uiState.currentUserProfile?.safeAvatarUrl
                                val isSelected = uiState.selectedTab == MainActivity.TAB_PROFILE
                                if (!avatarUrl.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .padding(if (isSelected) 2.dp else 0.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        UserAvatar(
                                            avatarUrl = avatarUrl,
                                            label = uiState.currentUserProfile?.label ?: "Profile",
                                            size = 24.dp,
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Filled.Person else Icons.Outlined.PersonOutline,
                                        contentDescription = "Profile",
                                    )
                                }
                            },
                            colors = itemColors,
                            modifier = Modifier.testTag("nav_profile"),
                        )
                    }
                }
            },
        ) { pad ->
            val layoutDirection = LocalLayoutDirection.current
            val isEdgeToEdgeProfile = uiState.selectedTab == MainActivity.TAB_PROFILE
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = pad.calculateStartPadding(layoutDirection),
                        top = if (isEdgeToEdgeProfile) 0.dp else pad.calculateTopPadding(),
                        end = pad.calculateEndPadding(layoutDirection),
                        bottom = pad.calculateBottomPadding(),
                    ),
            ) {
                if (uiState.isAuthorizing || (uiState.isLoadingFeed && uiState.posts.isEmpty())) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Subtle offline indicator banner (preserves cached profile & posts)
                if (uiState.isOffline) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isEdgeToEdgeProfile) Modifier.statusBarsPadding() else Modifier)
                            .testTag("offline_banner"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Offline · Showing cached content",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            TextButton(onClick = onRetryReconnect) {
                                Text("Retry", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                }

                uiState.statusMessage?.let { status ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(status, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onDismissStatus) { Text("OK") }
                        }
                    }
                }

                uiState.errorMessage?.let { error ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(error, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onDismissError) { Text("Dismiss") }
                        }
                    }
                }

                when (uiState.selectedTab) {
                    MainActivity.TAB_HOME -> {
                        HomeTimelineContent(
                            currentUserProfile = uiState.currentUserProfile,
                            currentUserDid = session.did,
                            fallbackHandle = session.handle ?: "",
                            posts = uiState.posts,
                            isLoading = uiState.isLoadingFeed,
                            isLoadingMore = uiState.isLoadingMoreFeed,
                            hasMore = uiState.feedCursor != null,
                            listState = homeListState,
                            callbacks = postCallbacks,
                            onOpenComposer = { media -> onOpenComposer(null, null, media) },
                            onRefresh = onRefreshFeed,
                            onLoadMore = onLoadMoreFeed,
                        )
                    }
                    MainActivity.TAB_SEARCH -> {
                        SearchScreen(
                            state = uiState.search,
                            currentUserDid = session.did,
                            listState = searchListState,
                            callbacks = postCallbacks,
                            onQueryChange = onSearchQueryChange,
                            onSubTabChange = onSearchSubTabChange,
                            onSubmitSearch = onSubmitSearch,
                            onClearSearch = onClearSearch,
                            onSelectTopic = onSelectDiscoverTopic,
                            onToggleFollow = onToggleFollow,
                            onOpenFeed = onOpenCustomFeed,
                        )
                    }
                    MainActivity.TAB_CHAT -> {
                        ChatTabScreen(
                            hasChatPermission = CosmoSkyCapability.DIRECT_MESSAGES in uiState.grantedCapabilities,
                            myDid = session.did,
                            state = uiState.chat,
                            listState = chatListState,
                            onGrantChatPermission = onGrantChatPermission,
                            onRefreshConvos = onRefreshConvos,
                            onOpenConvo = onOpenConvo,
                        )
                    }
                    MainActivity.TAB_NOTIFICATIONS -> {
                        NotificationsScreen(
                            notifications = uiState.notifications,
                            subjectPosts = uiState.notificationSubjectPosts,
                            isLoading = uiState.isLoadingNotifications,
                            isLoadingMore = uiState.isLoadingMoreNotifications,
                            hasMore = uiState.notificationsCursor != null,
                            listState = notifListState,
                            onRefresh = onRefreshNotifications,
                            onLoadMore = onLoadMoreNotifications,
                            onOpenThread = onOpenThread,
                            onOpenProfile = onOpenProfile,
                        )
                    }
                    MainActivity.TAB_PROFILE -> {
                        ProfileScreen(
                            state = uiState.ownProfile,
                            isOwnProfile = true,
                            currentUserDid = session.did,
                            listState = ownProfileListState,
                            callbacks = postCallbacks,
                            onRefresh = onRefreshOwnProfile,
                            onSelectSubTab = onSelectOwnProfileTab,
                            onLoadMore = onLoadMoreOwnProfile,
                            onToggleFollow = onToggleFollow,
                            onEditProfile = onOpenEditProfile,
                            onShareProfile = onShareText,
                            onCopyHandle = onCopyText,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactFeedHeader(
    feedSources: List<FeedSource>,
    selectedFeedId: String,
    onMenuClick: () -> Unit,
    onLogoClick: () -> Unit,
    onFeedsClick: () -> Unit,
    onSelectFeed: (String) -> Unit,
) {
    val extended = LocalCosmoSkyColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        // Bluesky-style top bar: Menu (left) | CosmoSky butterfly/star mark (center) | # Feeds (right)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 6.dp),
        ) {
            IconButton(
                onClick = onMenuClick,
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = "Menu",
                    tint = extended.mutedText,
                )
            }

            Image(
                painter = painterResource(R.drawable.ic_cosmosky_logo),
                contentDescription = "CosmoSky",
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable(onClick = onLogoClick),
            )

            IconButton(
                onClick = onFeedsClick,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Icon(
                    imageVector = Icons.Filled.Tag,
                    contentDescription = "Manage feeds",
                    tint = extended.mutedText,
                )
            }
        }

        // Horizontally scrollable feed tabs (Discover, Following, pinned custom feeds)
        val selectedIndex = feedSources.indexOfFirst { it.id == selectedFeedId }.coerceAtLeast(0)
        ScrollableTabRow(
            selectedTabIndex = selectedIndex,
            edgePadding = 12.dp,
            containerColor = MaterialTheme.colorScheme.background,
            divider = { HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider) },
        ) {
            feedSources.forEach { source ->
                Tab(
                    selected = source.id == selectedFeedId,
                    onClick = { onSelectFeed(source.id) },
                    text = {
                        Text(
                            text = source.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun CompactSectionHeader(
    title: String,
    onMenuClick: () -> Unit,
) {
    val extended = LocalCosmoSkyColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMenuClick) {
                Icon(
                    imageVector = Icons.Filled.Menu,
                    contentDescription = "Menu",
                    tint = extended.mutedText,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTimelineContent(
    currentUserProfile: Profile?,
    currentUserDid: String,
    fallbackHandle: String,
    posts: List<FeedItem>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    listState: LazyListState,
    callbacks: PostActionCallbacks,
    onOpenComposer: (MediaPickerRequest?) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val extended = LocalCosmoSkyColors.current

    val shouldLoadMore by remember(hasMore, isLoadingMore) {
        derivedStateOf {
            if (!hasMore || isLoadingMore) return@derivedStateOf false
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            layoutInfo.totalItemsCount > 1 && lastVisible >= layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    PullToRefreshBox(
        isRefreshing = isLoading && posts.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("timeline_list"),
        ) {
            // Compact inline composer entry bar below feed tabs (matching reference screenshot 1)
            item(key = "home_inline_composer") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_inline_composer")
                        .clickable { onOpenComposer(null) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UserAvatar(
                        avatarUrl = currentUserProfile?.safeAvatarUrl,
                        label = currentUserProfile?.label ?: fallbackHandle,
                        size = 36.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "What's up?",
                        style = MaterialTheme.typography.bodyLarge,
                        color = extended.mutedText,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onOpenComposer(MediaPickerRequest.COMPOSER_CAMERA) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoCamera,
                            contentDescription = "Camera",
                            tint = extended.mutedText,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    IconButton(
                        onClick = { onOpenComposer(MediaPickerRequest.COMPOSER_IMAGES) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = "Attach media",
                            tint = extended.mutedText,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
            }

            if (posts.isEmpty() && !isLoading) {
                item(key = "home_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No timeline posts loaded yet.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = extended.mutedText,
                        )
                    }
                }
            } else {
                items(
                    items = posts,
                    key = { it.stableKey },
                ) { item ->
                    FeedPostRow(
                        item = item,
                        callbacks = callbacks,
                        currentUserDid = currentUserDid,
                    )
                }

                if (isLoadingMore) {
                    item(key = "feed_loading_more") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignedOutScreen(
    uiState: CosmoSkyUiState,
    onIdentifierChanged: (String) -> Unit,
    onSignInClick: () -> Unit,
    onDismissError: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_cosmosky_logo),
            contentDescription = "CosmoSky logo",
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp)),
        )
        Spacer(Modifier.height(20.dp))
        Text("CosmoSky", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            "Free/libre social networking for ATProto.",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = uiState.identifierInput,
            onValueChange = onIdentifierChanged,
            modifier = Modifier.fillMaxWidth(),
            enabled = uiState.oauthConfigured && !uiState.isAuthorizing,
            singleLine = true,
            label = { Text("Handle or PDS URL") },
            placeholder = { Text("alice.bsky.social or https://bsky.social") },
        )
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onSignInClick,
            enabled = uiState.oauthConfigured && !uiState.isAuthorizing && uiState.identifierInput.isNotBlank(),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (uiState.isAuthorizing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text("Sign in with ATProto")
            }
        }

        if (!uiState.oauthConfigured) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Configure OAuth client metadata and redirect URI in gradle.properties to enable sign-in.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.errorMessage?.let { error ->
            Spacer(Modifier.height(16.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(error, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onDismissError) { Text("Dismiss") }
                }
            }
        }
    }
}
