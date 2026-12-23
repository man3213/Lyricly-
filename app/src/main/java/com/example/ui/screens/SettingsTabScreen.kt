package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.platform.LocalContext
import com.example.security.AppIntegrityGuard
import androidx.compose.runtime.remember
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AccentPreset
import com.example.data.AppBackgroundPreset
import com.example.data.AppLanguage
import com.example.data.LyricsEntryEntity
import com.example.data.OverlaySettings
import com.example.data.PermissionStatus
import com.example.data.PlaybackStateBus
import com.example.ui.AppStrings
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioSwitchRow
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.YouTubeRed

@Composable
fun SettingsTabScreen(
    settings: OverlaySettings,
    permissions: PermissionStatus,
    customLyrics: List<LyricsEntryEntity>,
    strings: AppStrings,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationListener: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenSpotify: () -> Unit,
    onOpenYouTubeMusic: () -> Unit,
    onResetPositions: () -> Unit,
    onDeleteCustomLyrics: (String) -> Unit,
    onUpdateSettings: ((OverlaySettings) -> OverlaySettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val isId = settings.language == AppLanguage.ID

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = strings.tabSettings,
            style = MaterialTheme.typography.headlineSmall,
            color = studio.textPrimary,
        )

        SectionHeader(strings.backgroundTheme)
        StudioCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppBackgroundPreset.entries.forEach { bg ->
                    val selected = settings.backgroundPreset == bg
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onUpdateSettings { it.copy(backgroundPreset = bg) } }
                            .testTag("settings_bg_${bg.name.lowercase()}"),
                        shape = RoundedCornerShape(12.dp),
                        color = bg.swatchColor,
                        border = BorderStroke(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) studio.accent else studio.border,
                        ),
                    ) {
                        Text(
                            text = if (isId) bg.labelId else bg.labelEn,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (bg.isLight) Color(0xFF172130) else Color(0xFFF3F7FC),
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = strings.accentTheme,
                style = MaterialTheme.typography.titleSmall,
                color = studio.textPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AccentPreset.entries.forEach { preset ->
                    val selected = settings.accentPreset == preset
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onUpdateSettings { it.copy(accentPreset = preset) } }
                            .testTag("settings_accent_${preset.name.lowercase()}"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(preset.color)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) studio.textPrimary else studio.border,
                                    shape = CircleShape,
                                ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isId) preset.labelId else preset.labelEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) studio.textPrimary else studio.textMuted,
                        )
                    }
                }
            }
        }

        SectionHeader(strings.permissionsTitle)
        StudioCard(contentPadding = PaddingValues(14.dp)) {
            PermissionRow(
                icon = Icons.Rounded.Layers,
                title = strings.permOverlayTitle,
                description = strings.permOverlayDesc,
                granted = permissions.hasOverlayPermission,
                strings = strings,
                onGrant = onRequestOverlayPermission,
                testTag = "grant_overlay_button",
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = studio.borderSubtle)
            Spacer(Modifier.height(10.dp))
            PermissionRow(
                icon = Icons.Rounded.MusicNote,
                title = strings.permNotifAccessTitle,
                description = strings.permNotifAccessDesc,
                granted = permissions.hasNotificationListenerPermission,
                strings = strings,
                onGrant = onRequestNotificationListener,
                testTag = "grant_listener_button",
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = studio.borderSubtle)
            Spacer(Modifier.height(10.dp))
            PermissionRow(
                icon = Icons.Rounded.NotificationsActive,
                title = strings.permPostNotifTitle,
                description = strings.permPostNotifDesc,
                granted = permissions.hasPostNotificationPermission,
                strings = strings,
                onGrant = onRequestPostNotifications,
                testTag = "grant_post_notif_button",
            )
        }

        val context = LocalContext.current
        SectionHeader(strings.musicSourcesTitle)
        StudioCard {
            if (permissions.hasNotificationListenerPermission) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (permissions.isListenerConnected) studio.successBg else studio.warningBg,
                    border = BorderStroke(1.dp, if (permissions.isListenerConnected) studio.successBorder else studio.warningBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (permissions.isListenerConnected) strings.listenerStatusConnected else strings.listenerStatusUnbound,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permissions.isListenerConnected) studio.successText else studio.warningText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { PlaybackStateBus.forceRebindListener(context) },
                    modifier = Modifier.fillMaxWidth().testTag("reconnect_media_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, studio.accent.copy(alpha = 0.65f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = studio.accentBright,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.reconnectMediaButton, color = studio.accentBright)
                }
                Spacer(Modifier.height(8.dp))
            }
            StudioSwitchRow(
                label = strings.detectSpotify,
                checked = settings.detectSpotify,
                onCheckedChange = { v -> onUpdateSettings { it.copy(detectSpotify = v) } },
                testTag = "detect_spotify_switch",
            )
            Text(
                text = strings.spotifyConnectTip,
                style = MaterialTheme.typography.labelSmall,
                color = studio.textMuted,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            StudioSwitchRow(
                label = strings.detectYouTubeMusic,
                checked = settings.detectYouTubeMusic,
                onCheckedChange = { v -> onUpdateSettings { it.copy(detectYouTubeMusic = v) } },
                testTag = "detect_ytmusic_switch",
            )
            StudioSwitchRow(
                label = strings.detectOtherPlayers,
                checked = settings.detectOtherPlayers,
                onCheckedChange = { v -> onUpdateSettings { it.copy(detectOtherPlayers = v) } },
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenSpotify,
                    modifier = Modifier.weight(1f).testTag("open_spotify_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.55f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.openSpotify, color = SpotifyGreen)
                }
                OutlinedButton(
                    onClick = onOpenYouTubeMusic,
                    modifier = Modifier.weight(1f).testTag("open_ytmusic_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, YouTubeRed.copy(alpha = 0.55f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = Color(0xFFFF6B7A),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.openYtMusic, color = Color(0xFFFF6B7A))
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = studio.borderSubtle)
            Spacer(Modifier.height(8.dp))
            StudioSwitchRow(
                label = strings.autoFetchLyrics,
                subtitle = strings.autoFetchLyricsDesc,
                checked = settings.autoFetchLyrics,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoFetchLyrics = v) } },
            )
            StudioSwitchRow(
                label = strings.autoStartOverlay,
                subtitle = strings.autoStartOverlayDesc,
                checked = settings.autoConnectOverlay,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoConnectOverlay = v) } },
                testTag = "auto_connect_overlay_switch",
            )
            StudioSwitchRow(
                label = strings.floatingShortcutLabel,
                subtitle = strings.floatingShortcutDesc,
                checked = settings.floatingShortcutEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(floatingShortcutEnabled = v) } },
                testTag = "settings_floating_shortcut_switch",
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = studio.inputBg,
                border = BorderStroke(1.dp, studio.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = studio.accentBright,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.qsTileTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = studio.textPrimary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = strings.qsTileDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = studio.textMuted,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onResetPositions,
                modifier = Modifier.fillMaxWidth().testTag("reset_positions_button"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, studio.border),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    tint = studio.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(strings.resetPositions, color = studio.textPrimary)
            }
        }

        SectionHeader(strings.powerSaveSectionTitle)
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatterySaver,
                    contentDescription = null,
                    tint = studio.successText,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                StudioSwitchRow(
                    label = strings.powerSaveAutoPauseLabel,
                    subtitle = strings.powerSaveAutoPauseDesc,
                    checked = settings.powerSaveAutoPause,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(powerSaveAutoPause = v) } },
                    testTag = "power_save_auto_pause_switch",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = studio.borderSubtle)
            Spacer(Modifier.height(6.dp))
            StudioSwitchRow(
                label = strings.pauseInLandscapeLabel,
                subtitle = strings.pauseInLandscapeDesc,
                checked = settings.pauseInLandscapeGames,
                onCheckedChange = { v -> onUpdateSettings { it.copy(pauseInLandscapeGames = v) } },
                testTag = "pause_in_landscape_switch",
            )
        }

        SectionHeader(strings.savedLyricsTitle)
        StudioCard {
            if (customLyrics.isEmpty()) {
                Text(
                    text = strings.savedLyricsEmpty,
                    style = MaterialTheme.typography.bodySmall,
                    color = studio.textMuted,
                )
            } else {
                customLyrics.forEachIndexed { idx, entry ->
                    if (idx > 0) {
                        HorizontalDivider(color = studio.borderSubtle, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = studio.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = studio.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onDeleteCustomLyrics(entry.songKey) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = strings.deleteLabel,
                                tint = studio.accentBright,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        SectionHeader(strings.audioStreamSectionTitle)
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(studio.successBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = studio.successText,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.audioDeviceBadge,
                        style = MaterialTheme.typography.titleSmall,
                        color = studio.successText,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.audioDeviceDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textMuted,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = studio.borderSubtle)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(studio.inputBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DesktopWindows,
                        contentDescription = null,
                        tint = studio.accentBright,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.desktopLandscapeBadge,
                        style = MaterialTheme.typography.titleSmall,
                        color = studio.textPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.desktopLandscapeDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textMuted,
                    )
                }
            }
        }

        val integrity = remember(context) { AppIntegrityGuard.verify(context) }
        SectionHeader(strings.securitySectionTitle)
        StudioCard {
            val isSafe = !integrity.isTampered
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSafe) studio.successBg else studio.warningBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isSafe) Icons.Rounded.Shield else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (isSafe) studio.successText else studio.warningText,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSafe) strings.securityStatusSafe else strings.securityStatusWarning,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isSafe) studio.successText else studio.warningText,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${strings.securityCertLabel}: ${integrity.signatureShortHash} • ${integrity.installerLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = studio.textSecondary,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings.securityFeaturesDesc,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textMuted,
            )
        }

        Text(
            text = strings.versionFooter,
            style = MaterialTheme.typography.labelSmall,
            color = studio.textMuted,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    strings: AppStrings,
    onGrant: () -> Unit,
    testTag: String,
) {
    val studio = LocalStudioColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (granted) studio.successBg else studio.inputBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) studio.successText else studio.accentBright,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = studio.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (granted) studio.successBg else studio.warningBg,
                    border = BorderStroke(1.dp, if (granted) studio.successBorder else Color.Transparent),
                ) {
                    Text(
                        text = if (granted) strings.statusGranted else strings.statusRequired,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                        color = if (granted) studio.successText else studio.warningText,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textMuted,
            )
        }
        if (!granted) {
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onGrant,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag(testTag),
            ) {
                Text(strings.grantButton, style = MaterialTheme.typography.labelLarge, color = studio.onAccent)
            }
        }
    }
}
