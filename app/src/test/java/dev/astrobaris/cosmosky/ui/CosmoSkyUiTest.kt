package dev.astrobaris.cosmosky.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.astrobaris.cosmosky.CosmoSkyRootContent
import dev.astrobaris.cosmosky.CosmoSkyUiState
import dev.astrobaris.cosmosky.MainActivity
import dev.astrobaris.cosmosky.data.AppearancePreferences
import dev.astrobaris.cosmosky.data.FeedItem
import dev.astrobaris.cosmosky.data.FeedReason
import dev.astrobaris.cosmosky.data.NotificationItem
import dev.astrobaris.cosmosky.data.PostRecord
import dev.astrobaris.cosmosky.data.PostView
import dev.astrobaris.cosmosky.data.Profile
import dev.astrobaris.cosmosky.data.ProfileLink
import dev.astrobaris.cosmosky.data.StrongRef
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.oauth.OAuthSession
import dev.astrobaris.cosmosky.oauth.PermissionManager
import dev.astrobaris.cosmosky.ui.components.FeedPostRow
import dev.astrobaris.cosmosky.ui.components.PostActionCallbacks
import dev.astrobaris.cosmosky.ui.screens.ComposerImageAttachment
import dev.astrobaris.cosmosky.ui.screens.ComposerScreen
import dev.astrobaris.cosmosky.ui.screens.ComposerState
import dev.astrobaris.cosmosky.ui.screens.EditProfileScreen
import dev.astrobaris.cosmosky.ui.screens.EditProfileState
import dev.astrobaris.cosmosky.ui.screens.EditableProfileLink
import dev.astrobaris.cosmosky.ui.screens.NotificationsScreen
import dev.astrobaris.cosmosky.ui.screens.ProfileScreen
import dev.astrobaris.cosmosky.ui.screens.ProfileUiState
import dev.astrobaris.cosmosky.ui.screens.SearchScreen
import dev.astrobaris.cosmosky.ui.screens.SearchUiState
import dev.astrobaris.cosmosky.ui.screens.SettingsScreen
import dev.astrobaris.cosmosky.ui.theme.CosmoSkyTheme
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CosmoSkyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleAuthor = Profile(
        did = "did:plc:baris",
        handle = "gelecekbilimde.net",
        displayName = "Gelecek Bilimde",
        description = "Science communication platform https://youtube.com/@gelecekbilimde",
        followersCount = 25,
        followsCount = 61,
        postsCount = 172,
    )

    private val samplePost = PostView(
        uri = "at://did:plc:baris/app.bsky.feed.post/post1",
        cid = "cid-post1",
        author = sampleAuthor,
        record = PostRecord(
            text = "Observing Andromeda tonight #astronomy",
            createdAt = "2026-12-08T12:00:00.000Z",
        ),
        replyCount = 3,
        repostCount = 7,
        likeCount = 42,
        indexedAt = "2026-12-08T12:00:01.000Z",
    )

    private fun emptyCallbacks(onOpenThread: (String) -> Unit = {}) = PostActionCallbacks(
        onOpenThread = onOpenThread,
        onOpenProfile = {},
        onReplyClick = {},
        onRepostClick = {},
        onQuoteClick = {},
        onLikeClick = {},
        onBookmarkClick = {},
        onShareClick = {},
        onDeleteClick = {},
        onCopyText = {},
        onLinkClick = {},
        onHashtagClick = {},
        onImageClick = {},
    )

    @Test
    fun unifiedPostCardRendersSocialMetadataAllSixActionsAndHandlesThreadClick() {
        var openedThreadUri: String? = null
        val feedItem = FeedItem(
            post = samplePost,
            reason = FeedReason(
                type = "app.bsky.feed.defs#reasonRepost",
                by = Profile(did = "did:plc:ege", handle = "ege.bsky.social", displayName = "Ege"),
                indexedAt = "2026-12-08T12:05:00.000Z",
            ),
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                FeedPostRow(
                    item = feedItem,
                    callbacks = emptyCallbacks(onOpenThread = { openedThreadUri = it }),
                )
            }
        }

        composeRule.onNodeWithText("Reposted by Ege").assertIsDisplayed()
        composeRule.onNodeWithText("Gelecek Bilimde").assertIsDisplayed()
        composeRule.onNodeWithText("@gelecekbilimde.net").assertIsDisplayed()
        composeRule.onNodeWithText("Observing Andromeda tonight #astronomy").assertIsDisplayed()
        composeRule.onNodeWithText("42").assertIsDisplayed()
        composeRule.onNodeWithText("7").assertIsDisplayed()
        composeRule.onNodeWithText("3").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Bookmark post").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Share post").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("More post options").assertIsDisplayed()

        composeRule.onNodeWithText("Observing Andromeda tonight #astronomy").performClick()
        assertEquals(samplePost.uri, openedThreadUri)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun imagePostCardStacksHeaderTextEmbedAndActionBarWithoutVerticalOverlap() {
        val portraitImagePost = samplePost.copy(
            uri = "at://did:plc:baris/app.bsky.feed.post/img1",
            embed = buildJsonObject {
                put("\$type", "app.bsky.embed.images#view")
                put(
                    "images",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("thumb", "https://cdn.bsky.app/img/thumb.jpg")
                                put("fullsize", "https://cdn.bsky.app/img/full.jpg")
                                put("alt", "Sunset behind trees")
                                put(
                                    "aspectRatio",
                                    buildJsonObject {
                                        put("width", 1000)
                                        put("height", 1400)
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                Box(modifier = Modifier.width(412.dp)) {
                    FeedPostRow(
                        item = FeedItem(post = portraitImagePost),
                        callbacks = emptyCallbacks(),
                    )
                }
            }
        }

        val headerBounds = composeRule.onNodeWithTag("post_header_img1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val embedBounds = composeRule.onNodeWithTag("post_embed_img1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val altBadgeBounds = composeRule.onNodeWithText("ALT", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val actionsBounds = composeRule.onNodeWithTag("post_actions_img1", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("Embed top (${embedBounds.top}) must sit cleanly below header bottom (${headerBounds.bottom})", embedBounds.top >= headerBounds.bottom)
        assertTrue("Embed height (${embedBounds.height}) must respect 380.dp cap", embedBounds.height <= 381.dp)
        assertTrue("ALT badge bottom (${altBadgeBounds.bottom}) must stay inside embed bottom (${embedBounds.bottom})", altBadgeBounds.bottom <= embedBounds.bottom)
        assertTrue("ALT badge bottom (${altBadgeBounds.bottom}) must sit cleanly above action bar top (${actionsBounds.top})", altBadgeBounds.bottom <= actionsBounds.top)
        assertTrue("Action bar top (${actionsBounds.top}) must sit cleanly below embed bottom (${embedBounds.bottom})", actionsBounds.top >= embedBounds.bottom)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun portraitVideoPostCardStacksHeaderEmbedAndActionBarWithoutVerticalOverlap() {
        val portraitVideoPost = samplePost.copy(
            uri = "at://did:plc:baris/app.bsky.feed.post/vid1",
            embed = buildJsonObject {
                put("\$type", "app.bsky.embed.video#view")
                put("cid", "cid-vid1")
                put("playlist", "https://video.bsky.app/watch/did:plc:baris/cid-vid1/playlist.m3u8")
                put("thumbnail", "https://video.bsky.app/watch/did:plc:baris/cid-vid1/thumbnail.jpg")
                put("alt", "Vertical rocket launch")
                put(
                    "aspectRatio",
                    buildJsonObject {
                        put("width", 720)
                        put("height", 1280)
                    },
                )
            },
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                Box(modifier = Modifier.width(412.dp)) {
                    FeedPostRow(
                        item = FeedItem(post = portraitVideoPost),
                        callbacks = emptyCallbacks(),
                    )
                }
            }
        }

        val headerBounds = composeRule.onNodeWithTag("post_header_vid1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val embedBounds = composeRule.onNodeWithTag("post_embed_vid1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val altBadgeBounds = composeRule.onNodeWithText("ALT", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val actionsBounds = composeRule.onNodeWithTag("post_actions_vid1", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue("Video embed top (${embedBounds.top}) must sit cleanly below header bottom (${headerBounds.bottom})", embedBounds.top >= headerBounds.bottom)
        assertTrue("Video embed height (${embedBounds.height}) must respect 420.dp cap", embedBounds.height <= 421.dp)
        assertTrue("Video ALT badge top (${altBadgeBounds.top}) must stay inside embed top (${embedBounds.top})", altBadgeBounds.top >= embedBounds.top)
        assertTrue("Action bar top (${actionsBounds.top}) must sit cleanly below video embed bottom (${embedBounds.bottom})", actionsBounds.top >= embedBounds.bottom)
    }

    @Test
    fun profileScreenShowsFullHeaderLinksPinnedPostAndNeverShowsDidAsDisplayName() {
        val profileWithPinned = sampleAuthor.copy(
            pinnedPost = StrongRef(uri = samplePost.uri, cid = samplePost.cid),
            links = listOf(
                ProfileLink(
                    title = "Personal website",
                    url = "https://astrobaris.codeberg.page/",
                ),
            ),
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                ProfileScreen(
                    state = ProfileUiState(
                        actor = sampleAuthor.did,
                        fallbackHandle = sampleAuthor.handle,
                        profile = profileWithPinned,
                        posts = listOf(FeedItem(post = samplePost)),
                    ),
                    isOwnProfile = true,
                    currentUserDid = sampleAuthor.did,
                    listState = rememberLazyListState(),
                    callbacks = emptyCallbacks(),
                    onRefresh = {},
                    onSelectSubTab = {},
                    onLoadMore = {},
                    onToggleFollow = {},
                    onEditProfile = {},
                    onShareProfile = {},
                    onCopyHandle = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithTag("profile_display_name").assertIsDisplayed()
        composeRule.onNodeWithText("did:plc:baris").assertDoesNotExist()
        composeRule.onNodeWithText("Edit Profile").assertIsDisplayed()
        composeRule.onNodeWithText("Personal website").assertIsDisplayed()
        composeRule.onNodeWithText("YouTube").assertDoesNotExist()
        composeRule.onNodeWithText("Videos").assertExists()

        // Scroll to first post item in the profile feed to verify Pinned badge and post content
        composeRule.onNodeWithTag("profile_list").performScrollToIndex(1)
        composeRule.onNodeWithText("Pinned").assertIsDisplayed()
    }

    @Test
    fun discoverScreenRendersInterestsSuggestedAccountsWithFollowAndSkeletons() {
        val suggested = Profile(
            did = "did:plc:scientist",
            handle = "nathan.bsky.social",
            displayName = "Nathan Day",
            description = "Maths and Computer Science teacher.",
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                SearchScreen(
                    state = SearchUiState(
                        userInterests = listOf("science", "technology"),
                        suggestedAccounts = listOf(suggested),
                    ),
                    currentUserDid = "did:plc:me",
                    listState = rememberLazyListState(),
                    callbacks = emptyCallbacks(),
                    onQueryChange = {},
                    onSubTabChange = {},
                    onSubmitSearch = {},
                    onClearSearch = {},
                    onSelectTopic = {},
                    onToggleFollow = {},
                    onOpenFeed = {},
                )
            }
        }

        composeRule.onNodeWithText("Your interests").assertIsDisplayed()
        composeRule.onNodeWithText("Suggested accounts").assertIsDisplayed()
        composeRule.onNodeWithText("Nathan Day").assertIsDisplayed()
        composeRule.onNodeWithText("@nathan.bsky.social").assertIsDisplayed()
        composeRule.onNodeWithText("Follow").assertIsDisplayed()
    }

    @Test
    fun settingsUsesCompactHierarchyWithCollapsedPermissionsAndHiddenSessionDetails() {
        val session = OAuthSession(
            did = "did:plc:me",
            handle = "gelecekbilimde.net",
            pdsUrl = "https://pds.example",
            issuer = "https://auth.example",
            tokenEndpoint = "https://auth.example/token",
            accessToken = "tok",
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                SettingsScreen(
                    session = session,
                    displayHandle = "gelecekbilimde.net",
                    grantedCapabilities = setOf(
                        CosmoSkyCapability.READ_CONTENT,
                        CosmoSkyCapability.NOTIFICATIONS,
                    ),
                    appearance = AppearancePreferences(),
                    onSetThemeMode = {},
                    onSetUseMaterialYou = {},
                    onEditProfile = {},
                    onRequestCapability = {},
                    onSignOut = {},
                    onBack = {},
                )
            }
        }

        // Compact main Settings page must NOT expose raw DID/PKCE/DPoP details
        composeRule.onNodeWithText("Account").assertIsDisplayed()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Notifications").assertIsDisplayed()
        composeRule.onNodeWithText("Privacy & Security").assertIsDisplayed()
        composeRule.onNodeWithText("About CosmoSky").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sign out").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("did:plc:me").assertDoesNotExist()

        // Navigate into Privacy & Security -> App permissions MUST be collapsed by default
        composeRule.onNodeWithTag("settings_privacy_security").performScrollTo().performClick()
        composeRule.onNodeWithText("App permissions").assertIsDisplayed()
        composeRule.onNodeWithText("2 of 9 granted").assertIsDisplayed()
        composeRule.onNodeWithText("Direct messages").assertDoesNotExist()

        // Tap App permissions to expand granular controls
        composeRule.onNodeWithTag("settings_app_permissions_toggle").performClick()
        composeRule.onNodeWithText("Direct messages").performScrollTo().assertIsDisplayed()

        // Navigate into Session details to verify DID/PKCE/DPoP live there
        composeRule.onNodeWithTag("settings_session_details").performScrollTo().performClick()
        composeRule.onNodeWithText("did:plc:me").assertIsDisplayed()
    }

    @Test
    fun composerRendersMultilineFieldCharacterCounterQuoteAndAltTextNeverPermissionPlaceholder() {
        var currentText = ""
        var savedAlt = ""

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                ComposerScreen(
                    state = ComposerState(
                        isOpen = true,
                        text = currentText,
                        replyTo = samplePost,
                        attachments = listOf(ComposerImageAttachment(uri = Uri.parse("content://media/1"))),
                    ),
                    currentUserProfile = sampleAuthor,
                    fallbackHandle = "gelecekbilimde.net",
                    onTextChange = { currentText = it },
                    onAttachImageClick = {},
                    onRemoveAttachment = {},
                    onUpdateAltText = { _, alt -> savedAlt = alt },
                    onSubmit = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("composer_screen").assertIsDisplayed()
        composeRule.onNodeWithText("300").assertIsDisplayed()
        composeRule.onNodeWithText("Write your reply").assertIsDisplayed()
        composeRule.onNodeWithText("+ ALT").assertIsDisplayed()
        composeRule.onNodeWithText("Posting permission is granted for this session.").assertDoesNotExist()

        composeRule.onNodeWithTag("composer_alt_button_0").performClick()
        composeRule.onNodeWithTag("composer_alt_input").performTextInput("Telescope view of M31")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals("Telescope view of M31", savedAlt)
    }

    @Test
    fun notificationsScreenRendersHumanReadableActionsPostPreviewsAndUnreadState() {
        var clickedThread: String? = null
        val replyUri = "at://did:plc:baris/app.bsky.feed.post/reply1"
        val items = listOf(
            NotificationItem(
                uri = replyUri,
                cid = "cid-r1",
                author = sampleAuthor,
                reason = "reply",
                record = buildJsonObject { put("text", "Actual reply content from Barış") },
                isRead = false,
                indexedAt = "2026-12-08T12:10:00.000Z",
            ),
            NotificationItem(
                uri = "at://did:plc:baris/app.bsky.feed.like/l1",
                cid = "cid-l1",
                author = sampleAuthor,
                reason = "like",
                reasonSubject = samplePost.uri,
                isRead = true,
                indexedAt = "2026-12-08T12:05:00.000Z",
            ),
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                NotificationsScreen(
                    notifications = items,
                    subjectPosts = mapOf(samplePost.uri to samplePost),
                    isLoading = false,
                    isLoadingMore = false,
                    hasMore = false,
                    listState = rememberLazyListState(),
                    onRefresh = {},
                    onLoadMore = {},
                    onOpenThread = { clickedThread = it },
                    onOpenProfile = {},
                )
            }
        }

        composeRule.onNodeWithText("Gelecek Bilimde replied to you").assertIsDisplayed()
        composeRule.onNodeWithText("Actual reply content from Barış").assertIsDisplayed()
        composeRule.onNodeWithTag("notif_unread_dot_$replyUri", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText("Gelecek Bilimde liked your post").assertIsDisplayed()
        composeRule.onNodeWithText("Observing Andromeda tonight #astronomy").assertIsDisplayed()

        composeRule.onNodeWithText("Actual reply content from Barış").performClick()
        assertEquals(replyUri, clickedThread)
    }

    @Test
    fun mainShellShowsBlueskyOrderBottomNavFeedTabsInlineComposerAndSubtleOfflineBanner() {
        var selectedTab = MainActivity.TAB_HOME
        val session = OAuthSession(
            did = "did:plc:me",
            handle = "gelecekbilimde.net",
            pdsUrl = "https://pds.example",
            issuer = "https://auth.example",
            tokenEndpoint = "https://auth.example/token",
            accessToken = "tok",
            grantedScopes = PermissionManager.INITIAL_SCOPES.toSet(),
        )

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                CosmoSkyRootContent(
                    uiState = CosmoSkyUiState(
                        isInitializing = false,
                        session = session,
                        currentUserProfile = sampleAuthor,
                        grantedCapabilities = setOf(
                            CosmoSkyCapability.READ_CONTENT,
                            CosmoSkyCapability.NOTIFICATIONS,
                        ),
                        isOffline = true,
                        selectedTab = selectedTab,
                        posts = listOf(FeedItem(post = samplePost)),
                    ),
                    onIdentifierChanged = {},
                    onSignInClick = {},
                    onSelectTab = { selectedTab = it },
                    onSelectFeed = {},
                    onRefreshFeed = {},
                    onLoadMoreFeed = {},
                    onRefreshNotifications = {},
                    onLoadMoreNotifications = {},
                    onOpenThread = {},
                    onOpenProfile = {},
                    onOpenSettings = {},
                    onPopOverlay = {},
                    onOpenComposer = { _, _, _ -> },
                    onCloseComposer = {},
                    onComposerTextChanged = {},
                    onComposerImagesPicked = {},
                    onComposerRemoveAttachment = {},
                    onComposerUpdateAltText = { _, _ -> },
                    onSubmitComposerPost = {},
                    onLikeClick = {},
                    onRepostClick = {},
                    onShareText = {},
                    onOpenExternalUrl = {},
                    onSearchHashtag = {},
                    onSearchQueryChange = {},
                    onSearchSubTabChange = {},
                    onSubmitSearch = {},
                    onClearSearch = {},
                    onGrantChatPermission = {},
                    onRefreshConvos = {},
                    onOpenConvo = {},
                    onSendChatMessage = {},
                    onSelectOwnProfileTab = {},
                    onLoadMoreOwnProfile = {},
                    onSelectExternalProfileTab = { _, _ -> },
                    onLoadMoreExternalProfile = {},
                    onToggleFollow = {},
                    onPromptCapability = {},
                    onDismissCapabilityPrompt = {},
                    onConfirmCapabilityUpgrade = {},
                    onSignOut = {},
                    onDismissError = {},
                    onDismissStatus = {},
                )
            }
        }

        // Feed tabs (Discover + Following) + inline composer entry + offline banner keeping cached posts visible
        composeRule.onNodeWithText("Discover").assertIsDisplayed()
        composeRule.onNodeWithText("Following").assertIsDisplayed()
        composeRule.onNodeWithTag("home_inline_composer").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Observing Andromeda tonight #astronomy").assertIsDisplayed()

        // All 5 Bluesky-order bottom tabs present
        composeRule.onNodeWithTag("nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_search").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_notifications").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_profile").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("CosmoSky").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Sign out").assertDoesNotExist()
        composeRule.onNodeWithTag("compose_fab").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_profile").performClick()
        assertEquals(MainActivity.TAB_PROFILE, selectedTab)
    }

    @Test
    fun externalProfileShowsDmAndNotificationBellActionsAndEditProfileSupportsLinks() {
        var messagedDid: String? = null
        var subscribedTriple: Triple<String, Boolean, Boolean>? = null

        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                ProfileScreen(
                    state = ProfileUiState(
                        actor = sampleAuthor.did,
                        fallbackHandle = sampleAuthor.handle,
                        profile = sampleAuthor,
                        posts = emptyList(),
                    ),
                    isOwnProfile = false,
                    currentUserDid = "did:plc:me",
                    listState = rememberLazyListState(),
                    callbacks = emptyCallbacks(),
                    onRefresh = {},
                    onSelectSubTab = {},
                    onLoadMore = {},
                    onToggleFollow = {},
                    onEditProfile = {},
                    onShareProfile = {},
                    onCopyHandle = {},
                    onOpenSettings = {},
                    onMessageUser = { messagedDid = it.did },
                    onUpdateActivitySubscription = { p, post, reply ->
                        subscribedTriple = Triple(p.did, post, reply)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("profile_dm_button").assertIsDisplayed().performClick()
        assertEquals(sampleAuthor.did, messagedDid)

        composeRule.onNodeWithTag("profile_notif_bell_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Notifications for Gelecek Bilimde").assertIsDisplayed()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(Triple(sampleAuthor.did, true, false), subscribedTriple)
    }

    @Test
    fun editProfileScreenRendersLinksAndAddLinkAction() {
        var addLinkClicks = 0
        composeRule.setContent {
            CosmoSkyTheme(darkThemeOverride = true) {
                EditProfileScreen(
                    state = EditProfileState(
                        isOpen = true,
                        displayName = "Barış Bayraktar",
                        description = "Astrophysics student",
                        links = listOf(
                            EditableProfileLink(
                                localId = "l1",
                                existingUri = "at://did:plc:baris/app.bsky.actor.link/1",
                                title = "Personal website",
                                url = "https://astrobaris.codeberg.page/",
                            ),
                        ),
                    ),
                    handle = "astrobaris.bsky.social",
                    onDisplayNameChange = {},
                    onDescriptionChange = {},
                    onPickAvatar = {},
                    onPickBanner = {},
                    onAddLink = { addLinkClicks++ },
                    onUpdateLink = { _, _, _ -> },
                    onRemoveLink = {},
                    onSave = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Personal website").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edit_profile_add_link_button").performScrollTo().performClick()
        assertEquals(1, addLinkClicks)
    }
}
