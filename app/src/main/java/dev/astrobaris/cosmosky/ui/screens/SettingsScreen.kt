package dev.astrobaris.cosmosky.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.astrobaris.cosmosky.BuildConfig
import dev.astrobaris.cosmosky.data.AppearancePreferences
import dev.astrobaris.cosmosky.data.ThemeMode
import dev.astrobaris.cosmosky.data.UnifiedPushState
import dev.astrobaris.cosmosky.notifications.NotificationWorker
import dev.astrobaris.cosmosky.notifications.UnifiedPushManager
import dev.astrobaris.cosmosky.oauth.CosmoSkyCapability
import dev.astrobaris.cosmosky.oauth.OAuthSession
import dev.astrobaris.cosmosky.ui.theme.LocalCosmoSkyColors

private enum class SettingsSection {
    MAIN,
    APPEARANCE,
    NOTIFICATIONS,
    PRIVACY_SECURITY,
    SESSION_DETAILS,
    ABOUT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    session: OAuthSession,
    displayHandle: String?,
    grantedCapabilities: Set<CosmoSkyCapability>,
    appearance: AppearancePreferences,
    unifiedPush: UnifiedPushState = UnifiedPushState(),
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetUseMaterialYou: (Boolean) -> Unit,
    onEnableUnifiedPush: (String) -> Unit = {},
    onDisableUnifiedPush: () -> Unit = {},
    onSaveUnifiedPushBridge: (String) -> Unit = {},
    onTriggerImmediatePoll: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onEditProfile: () -> Unit,
    onRequestCapability: (CosmoSkyCapability) -> Unit,
    onOpenUrl: (String) -> Unit = {},
    onSignOut: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCosmoSkyColors.current
    val scrollState = rememberScrollState()
    var section by remember { mutableStateOf(SettingsSection.MAIN) }
    var permissionsExpanded by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(section) {
        scrollState.scrollTo(0)
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Sign out of CosmoSky?") },
            text = {
                Text("This revokes your session, clears local encrypted tokens and cached data, and stops background notification polling.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    },
                ) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) { Text("Cancel") }
            },
        )
    }

    val topBarTitle = when (section) {
        SettingsSection.MAIN -> "Settings"
        SettingsSection.APPEARANCE -> "Appearance"
        SettingsSection.NOTIFICATIONS -> "Notifications"
        SettingsSection.PRIVACY_SECURITY -> "Privacy & Security"
        SettingsSection.SESSION_DETAILS -> "Session details"
        SettingsSection.ABOUT -> "About CosmoSky"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(topBarTitle, style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                section = when (section) {
                                    SettingsSection.MAIN -> {
                                        onBack()
                                        SettingsSection.MAIN
                                    }
                                    SettingsSection.SESSION_DETAILS -> SettingsSection.PRIVACY_SECURITY
                                    else -> SettingsSection.MAIN
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(scrollState),
        ) {
            when (section) {
                SettingsSection.MAIN -> {
                    SettingsNavRow(
                        icon = Icons.Outlined.AccountCircle,
                        title = "Account",
                        subtitle = displayHandle?.let { "@$it · Edit profile" } ?: "Edit profile",
                        onClick = onEditProfile,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    SettingsNavRow(
                        icon = Icons.Outlined.Palette,
                        title = "Appearance",
                        subtitle = when (appearance.themeMode) {
                            ThemeMode.SYSTEM -> "System"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        } + if (appearance.useMaterialYou) " · Material You" else "",
                        onClick = { section = SettingsSection.APPEARANCE },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    SettingsNavRow(
                        icon = Icons.Outlined.Notifications,
                        title = "Notifications",
                        subtitle = if (unifiedPush.enabled && unifiedPush.endpointUrl != null) {
                            "UnifiedPush active · Polling fallback"
                        } else {
                            "UnifiedPush & background polling"
                        },
                        onClick = { section = SettingsSection.NOTIFICATIONS },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    SettingsNavRow(
                        icon = Icons.Outlined.Security,
                        title = "Privacy & Security",
                        subtitle = "Permissions and session details",
                        onClick = { section = SettingsSection.PRIVACY_SECURITY },
                        modifier = Modifier.testTag("settings_privacy_security"),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    SettingsNavRow(
                        icon = Icons.Outlined.Info,
                        title = "About CosmoSky",
                        subtitle = "Version ${BuildConfig.VERSION_NAME}",
                        onClick = { section = SettingsSection.ABOUT },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    Spacer(Modifier.height(8.dp))
                    SettingsNavRow(
                        icon = Icons.AutoMirrored.Filled.Logout,
                        title = "Sign out",
                        subtitle = null,
                        tint = MaterialTheme.colorScheme.error,
                        showChevron = false,
                        onClick = { showSignOutDialog = true },
                    )
                }

                SettingsSection.APPEARANCE -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Theme", style = MaterialTheme.typography.titleSmall, color = extended.mutedText)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                ThemeOptionRow(
                                    label = "System",
                                    selected = appearance.themeMode == ThemeMode.SYSTEM,
                                    onClick = { onSetThemeMode(ThemeMode.SYSTEM) },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                ThemeOptionRow(
                                    label = "Light (Cosmic Latte)",
                                    selected = appearance.themeMode == ThemeMode.LIGHT,
                                    onClick = { onSetThemeMode(ThemeMode.LIGHT) },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                ThemeOptionRow(
                                    label = "Dark (CosmoSky Black)",
                                    selected = appearance.themeMode == ThemeMode.DARK,
                                    onClick = { onSetThemeMode(ThemeMode.DARK) },
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Use Material You colors", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                            "Adapt accents to your wallpaper palette instead of CosmoSky colors."
                                        } else {
                                            "Requires Android 12 or higher."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extended.mutedText,
                                    )
                                }
                                Switch(
                                    checked = appearance.useMaterialYou,
                                    onCheckedChange = onSetUseMaterialYou,
                                    enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                                )
                            }
                        }
                    }
                }

                SettingsSection.NOTIFICATIONS -> {
                    val context = LocalContext.current
                    val systemEnabled = remember(context) { NotificationWorker.canPostNotifications(context) }
                    val distributors = remember(context, unifiedPush.distributorPackage) {
                        UnifiedPushManager.getInstalledDistributors(context)
                    }
                    var bridgeInput by remember(unifiedPush.bridgeUrl) { mutableStateOf(unifiedPush.bridgeUrl) }

                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // 1. UnifiedPush (Instant FOSS Push without Firebase)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("UnifiedPush (Instant FOSS Push)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Status: ${unifiedPush.statusMessage}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (unifiedPush.enabled && unifiedPush.endpointUrl != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        extended.mutedText
                                    },
                                )
                                Text(
                                    text = "Receive real-time wakeups via a UnifiedPush distributor (such as ntfy, Sunup, or NextPush) with zero Firebase/Google Play Services.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                )
                                Text(
                                    text = "A configured bridge learns your ATProto DID and UnifiedPush endpoint so it can wake CosmoSky. It never receives your OAuth tokens, DPoP keys, posts, messages, or notification contents.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                )

                                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                                if (distributors.isEmpty()) {
                                    Text(
                                        text = "No UnifiedPush distributor installed on this device. Install a FOSS distributor like ntfy or Sunup (from F-Droid) to enable UnifiedPush.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extended.mutedText,
                                    )
                                } else {
                                    Text(
                                        text = "Select distributor",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extended.mutedText,
                                    )
                                    distributors.forEach { dist ->
                                        val isSelected = unifiedPush.enabled && unifiedPush.distributorPackage == dist.packageName
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onEnableUnifiedPush(dist.packageName) }
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(dist.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                Text(dist.packageName, style = MaterialTheme.typography.labelSmall, color = extended.mutedText)
                                            }
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Selected distributor",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            } else {
                                                TextButton(onClick = { onEnableUnifiedPush(dist.packageName) }) {
                                                    Text("Use")
                                                }
                                            }
                                        }
                                    }
                                }

                                unifiedPush.endpointUrl?.let { endpoint ->
                                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("UnifiedPush endpoint", style = MaterialTheme.typography.labelSmall, color = extended.mutedText)
                                            Text(
                                                text = endpoint,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { onCopyText(endpoint) }) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy endpoint")
                                        }
                                    }
                                }

                                // Optional self-hosted bridge registration URL (HTTPS only)
                                OutlinedTextField(
                                    value = bridgeInput,
                                    onValueChange = { bridgeInput = it },
                                    label = { Text("Optional bridge URL (HTTPS)") },
                                    placeholder = { Text("https://bridge.example.org/register") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onSaveUnifiedPushBridge(bridgeInput) },
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Save & sync bridge")
                                    }
                                    if (unifiedPush.enabled) {
                                        OutlinedButton(
                                            onClick = onDisableUnifiedPush,
                                            shape = RoundedCornerShape(20.dp),
                                        ) {
                                            Text("Disable")
                                        }
                                    }
                                }
                            }
                        }

                        // 2. WorkManager Background Polling Fallback
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Background polling (fallback)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (systemEnabled) {
                                        "Android alerts: Enabled (periodic WorkManager fallback)"
                                    } else {
                                        "Android alerts: Disabled in Android settings"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (systemEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = "Periodic polling runs via WorkManager (15-minute minimum; Doze may delay delivery) whenever UnifiedPush is not active. Lock-screen notifications are redacted automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.mutedText,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onTriggerImmediatePoll,
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Check now")
                            }
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Android settings")
                            }
                        }
                    }
                }

                SettingsSection.PRIVACY_SECURITY -> {
                    val grantedCount = grantedCapabilities.size
                    val totalCount = CosmoSkyCapability.entries.size

                    // Collapsible App permissions row (COLLAPSED BY DEFAULT)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_app_permissions_toggle")
                            .clickable { permissionsExpanded = !permissionsExpanded }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App permissions", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "$grantedCount of $totalCount granted",
                                style = MaterialTheme.typography.bodySmall,
                                color = extended.mutedText,
                            )
                        }
                        Icon(
                            imageVector = if (permissionsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (permissionsExpanded) "Collapse permissions" else "Expand permissions",
                            tint = extended.mutedText,
                        )
                    }

                    AnimatedVisibility(
                        visible = permissionsExpanded,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column {
                                    CosmoSkyCapability.entries.forEachIndexed { idx, capability ->
                                        val isGranted = capability in grantedCapabilities
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(capability.displayName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    text = if (isGranted) "Granted" else "Not granted",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isGranted) MaterialTheme.colorScheme.primary else extended.mutedText,
                                                )
                                            }
                                            if (isGranted) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Granted",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            } else if (!capability.isRequiredBase) {
                                                TextButton(onClick = { onRequestCapability(capability) }) {
                                                    Text("Grant")
                                                }
                                            }
                                        }
                                        if (idx < CosmoSkyCapability.entries.lastIndex) {
                                            HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)

                    // Session details (DID / PDS / OAuth 2.1 / PKCE / PAR / DPoP live ONLY here)
                    SettingsNavRow(
                        icon = Icons.Outlined.Security,
                        title = "Session details",
                        subtitle = "DID, PDS, and OAuth security info",
                        onClick = { section = SettingsSection.SESSION_DETAILS },
                        modifier = Modifier.testTag("settings_session_details"),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                }

                SettingsSection.SESSION_DETAILS -> {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SessionDetailRow("Handle", displayHandle?.let { "@$it" } ?: "Unverified")
                                SessionDetailRow("DID", session.did)
                                SessionDetailRow("PDS", session.pdsUrl)
                                SessionDetailRow("Authorization Server", session.issuer)
                                SessionDetailRow("Token Endpoint", session.tokenEndpoint)
                                SessionDetailRow("Protocol", "OAuth 2.1 · PKCE (S256) · PAR · ES256 DPoP")
                                SessionDetailRow("Storage", "Android Keystore AES-256-GCM")
                            }
                        }
                    }
                }

                SettingsSection.ABOUT -> {
                    val sourceRepoUrl = "https://codefloe.com/BarisBayraktar/CosmoSky"
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("CosmoSky ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Free/libre Android client for ATProto and Bluesky.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SessionDetailRow("Developer", "Barış Bayraktar")
                                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                SessionDetailRow("License", "GNU General Public License v3.0 or later (GPL-3.0-or-later)")
                                HorizontalDivider(thickness = 0.5.dp, color = extended.hairlineDivider)
                                SessionDetailRow(
                                    "AI Disclosure",
                                    "This project started from genuine problems I personally encountered and wanted to solve and share with others. I am an astrophysics student with no prior Android app development experience, so CosmoSky was developed with substantial AI assistance under my direction, testing, review, and iteration.\n\nFor transparency, I host my AI-assisted software projects on CodeFloe, with a GitHub mirror where applicable, rather than on Codeberg. I reserve my Codeberg account for research and software that is non-AI-assisted or only lightly AI-assisted.\n\nCosmoSky remains free/libre software: its source code is public, its use of AI assistance is openly disclosed, and community review and contributions are welcome.",
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(sourceRepoUrl) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Code,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Source code", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = sourceRepoUrl,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extended.linkText,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.NorthEast,
                                    contentDescription = "Open source repository",
                                    tint = extended.mutedText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    showChevron: Boolean = true,
) {
    val extended = LocalCosmoSkyColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tint,
                fontWeight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.mutedText,
                )
            }
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = extended.mutedText,
            )
        }
    }
}

@Composable
private fun ThemeOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SessionDetailRow(label: String, value: String) {
    val extended = LocalCosmoSkyColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = extended.mutedText)
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}
