package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.view.WindowCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.AppLanguage
import com.example.data.LyricAnimationStyle
import com.example.data.NowPlayingLayout
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.Live3DLyricsPreview
import com.example.ui.components.NowPlayingControllerCard
import com.example.ui.components.NowPlayingPreview
import com.example.ui.components.SetupPermissionBanner
import com.example.ui.components.StudioSwitch
import com.example.ui.screens.EditLyricsSheet
import com.example.ui.screens.LyricsTabScreen
import com.example.ui.screens.OfflineTabScreen
import com.example.ui.screens.OverlayTabScreen
import com.example.ui.screens.SettingsTabScreen
import com.example.ui.screens.TapSyncSheet
import com.example.ui.theme.LocalStudioColors
import com.example.ui.theme.LyriclyTheme

@Composable
fun LyriclyApp(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by vm.settings.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val track by vm.activeTrack.collectAsStateWithLifecycle()
    val lyricsState by vm.lyricsState.collectAsStateWithLifecycle()
    val customLyrics by vm.customLyrics.collectAsStateWithLifecycle()
    val offlineTracks by vm.offlineTracks.collectAsStateWithLifecycle()
    val playlistSummaries by vm.playlistSummaries.collectAsStateWithLifecycle()
    val offlineCrossRefs by vm.offlineCrossRefs.collectAsStateWithLifecycle()
    val offlinePlayback by vm.offlinePlayback.collectAsStateWithLifecycle()
    val offlineSubTab by vm.offlineSubTab.collectAsStateWithLifecycle()
    val selectedPlaylistId by vm.selectedPlaylistId.collectAsStateWithLifecycle()
    val isImportingOffline by vm.isImportingOffline.collectAsStateWithLifecycle()
    val selectedTab by vm.selectedTab.collectAsStateWithLifecycle()
    val overlaySubTab by vm.overlaySubTab.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val showEditSheet by vm.showEditLyricsSheet.collectAsStateWithLifecycle()
    val showTapSyncSheet by vm.showTapSyncSheet.collectAsStateWithLifecycle()
    val clockPositionMs by vm.clockPositionMs.collectAsStateWithLifecycle()
    val toastMessage by vm.toastMessage.collectAsStateWithLifecycle()
    val onlineSearchResults by vm.onlineSearchResults.collectAsStateWithLifecycle()
    val isSearchingOnline by vm.isSearchingOnline.collectAsStateWithLifecycle()

    val strings = remember(settings.language) { stringsFor(settings.language) }
    val snackbarHostState = remember { SnackbarHostState() }
    var showSearchBar by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        vm.refreshPermissions()
    }

    // Re-check overlay & notification listener permissions when user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearToast()
    }

    val openOverlaySettings = {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
        runCatching { context.startActivity(intent) }
        Unit
    }

    val openNotificationListenerSettings = {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        runCatching { context.startActivity(intent) }
        Unit
    }

    val requestPostNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.refreshPermissions()
        }
    }

    val openExternalApp: (String, String) -> Unit = { pkg, fallbackUrl ->
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent != null) {
            runCatching { context.startActivity(launchIntent) }
        } else {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))) }
        }
    }

    LyriclyTheme(
        backgroundPreset = settings.backgroundPreset,
        accentColor = settings.accentPreset.color,
        accentBright = settings.accentPreset.bright,
        accentGlow = settings.accentPreset.glow,
    ) {
        val studio = LocalStudioColors.current
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = studio.isLight
            controller.isAppearanceLightNavigationBars = studio.isLight
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(studio.accentGlow, studio.bgDeep, studio.bgVoid),
                        radius = 1200f,
                    ),
                ),
        ) {
            val isWide = maxWidth >= 600.dp || maxWidth > maxHeight
            val isShortLandscape = isWide && maxHeight < 520.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isWide) {
                        NavigationBar(
                            containerColor = studio.railBg.copy(alpha = 0.96f),
                            windowInsets = WindowInsets.navigationBars,
                        ) {
                            StudioTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                val (label, activeIcon, inactiveIcon) = when (tab) {
                                    StudioTab.LYRICS -> Triple(strings.tabLyrics, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic)
                                    StudioTab.OVERLAY -> Triple(strings.tabOverlay, Icons.Filled.Layers, Icons.Outlined.Layers)
                                    StudioTab.OFFLINE -> Triple(strings.tabOffline, Icons.AutoMirrored.Filled.QueueMusic, Icons.AutoMirrored.Outlined.QueueMusic)
                                    StudioTab.SETTINGS -> Triple(strings.tabSettings, Icons.Filled.Tune, Icons.Outlined.Tune)
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { vm.selectTab(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) activeIcon else inactiveIcon,
                                            contentDescription = label,
                                        )
                                    },
                                    label = { Text(label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = studio.onAccent,
                                        selectedTextColor = studio.textPrimary,
                                        indicatorColor = studio.accent,
                                        unselectedIconColor = studio.textMuted,
                                        unselectedTextColor = studio.textMuted,
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                if (isWide) {
                    // Automatic Landscape Studio Layout (Windows / WSA / Emulator / Tablet / Landscape Phone)
                    val outerPad = if (isShortLandscape) 8.dp else 12.dp
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(outerPad),
                        horizontalArrangement = Arrangement.spacedBy(if (isShortLandscape) 8.dp else 12.dp),
                    ) {
                        StudioSideRail(
                            selectedTab = selectedTab,
                            onSelectTab = vm::selectTab,
                            strings = strings,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1.25f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            StudioTopHeader(
                                settings = settings,
                                strings = strings,
                                showSearchBar = showSearchBar,
                                searchQuery = searchQuery,
                                onToggleSearch = { showSearchBar = !showSearchBar },
                                onSearchChange = vm::updateSearchQuery,
                                onToggleLyricsWindow = vm::toggleLyricsWindow,
                                onLanguageChange = { lang -> vm.updateSettings { it.copy(language = lang) } },
                            )
                            if (!permissions.allCoreGranted && selectedTab != StudioTab.OFFLINE) {
                                SetupPermissionBanner(
                                    text = strings.setupNeededBanner,
                                    actionLabel = strings.grantButton,
                                    onActionClick = { vm.selectTab(StudioTab.SETTINGS) },
                                )
                            }
                            NowPlayingControllerCard(
                                track = track,
                                strings = strings,
                                onPrevious = vm::skipPrevious,
                                onPlayPause = vm::togglePlayPause,
                                onNext = vm::skipNext,
                                onEditLyrics = vm::openEditLyrics,
                            )
                            ActiveTabContent(
                                selectedTab = selectedTab,
                                overlaySubTab = overlaySubTab,
                                offlineSubTab = offlineSubTab,
                                settings = settings,
                                permissions = permissions,
                                customLyrics = customLyrics,
                                offlineTracks = offlineTracks,
                                playlistSummaries = playlistSummaries,
                                offlineCrossRefs = offlineCrossRefs,
                                selectedPlaylistId = selectedPlaylistId,
                                offlinePlayback = offlinePlayback,
                                isImportingOffline = isImportingOffline,
                                strings = strings,
                                searchQuery = searchQuery,
                                onSelectOverlaySubTab = vm::selectOverlaySubTab,
                                onSelectOfflineSubTab = vm::selectOfflineSubTab,
                                onOpenPlaylist = vm::openPlaylist,
                                onToggleNowPlayingOverlay = vm::toggleNowPlayingOverlay,
                                onUpdateSettings = vm::updateSettings,
                                onOpenTapSync = vm::openTapSync,
                                onRequestOverlayPermission = openOverlaySettings,
                                onRequestNotificationListener = openNotificationListenerSettings,
                                onRequestPostNotifications = requestPostNotifications,
                                onOpenSpotify = { openExternalApp("com.spotify.music", "https://open.spotify.com") },
                                onOpenYouTubeMusic = {
                                    openExternalApp("com.google.android.apps.youtube.music", "https://music.youtube.com")
                                },
                                onResetPositions = vm::resetPositions,
                                onDeleteCustomLyrics = vm::deleteCustomLyrics,
                                onInspectAudio = vm::inspectOfflineAudio,
                                onReadLyricsFile = vm::readOfflineLyricsFile,
                                onAutoFindLyrics = vm::findLyricsForOfflineDraft,
                                onImportTrack = vm::importOfflineTrack,
                                onPlayOfflineTrack = vm::playOfflineTrack,
                                onPlayPlaylist = vm::playPlaylist,
                                onEditOfflineTrackLyrics = vm::editOfflineTrackLyrics,
                                onUpdateOfflineTrackMeta = vm::updateOfflineTrackMeta,
                                onDeleteOfflineTrack = vm::deleteOfflineTrack,
                                onToggleOfflineRepeat = vm::toggleOfflineRepeat,
                                onToggleOfflineShuffle = vm::toggleOfflineShuffle,
                                onStopOfflinePlayback = vm::stopOfflinePlayback,
                                onCreatePlaylist = vm::createPlaylist,
                                onRenamePlaylist = vm::renamePlaylist,
                                onDeletePlaylist = vm::deletePlaylist,
                                onSetTrackInPlaylist = vm::setTrackInPlaylist,
                                onAddTracksToPlaylist = vm::addTracksToPlaylist,
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                        StudioPreviewPanel(
                            selectedTab = selectedTab,
                            settings = settings,
                            track = track,
                            lyricsState = lyricsState,
                            positionMs = clockPositionMs,
                            strings = strings,
                            onUpdateSettings = vm::updateSettings,
                            modifier = Modifier
                                .weight(0.9f)
                                .fillMaxHeight(),
                        )
                    }
                } else {
                    // Compact Portrait Phone Layout
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StudioTopHeader(
                            settings = settings,
                            strings = strings,
                            showSearchBar = showSearchBar,
                            searchQuery = searchQuery,
                            onToggleSearch = { showSearchBar = !showSearchBar },
                            onSearchChange = vm::updateSearchQuery,
                            onToggleLyricsWindow = vm::toggleLyricsWindow,
                            onLanguageChange = { lang -> vm.updateSettings { it.copy(language = lang) } },
                        )

                        if (!permissions.allCoreGranted && selectedTab != StudioTab.SETTINGS && selectedTab != StudioTab.OFFLINE) {
                            SetupPermissionBanner(
                                text = strings.setupNeededBanner,
                                actionLabel = strings.grantButton,
                                onActionClick = { vm.selectTab(StudioTab.SETTINGS) },
                            )
                        }

                        // Pinned live 3D Preview stage directly visible above controls
                        if (selectedTab != StudioTab.SETTINGS) {
                            StudioPreviewPanel(
                                selectedTab = selectedTab,
                                settings = settings,
                                track = track,
                                lyricsState = lyricsState,
                                positionMs = clockPositionMs,
                                strings = strings,
                                onUpdateSettings = vm::updateSettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (settings.previewEnabled) 210.dp else 96.dp),
                            )
                        }

                        NowPlayingControllerCard(
                            track = track,
                            strings = strings,
                            onPrevious = vm::skipPrevious,
                            onPlayPause = vm::togglePlayPause,
                            onNext = vm::skipNext,
                            onEditLyrics = vm::openEditLyrics,
                        )

                        ActiveTabContent(
                            selectedTab = selectedTab,
                            overlaySubTab = overlaySubTab,
                            offlineSubTab = offlineSubTab,
                            settings = settings,
                            permissions = permissions,
                            customLyrics = customLyrics,
                            offlineTracks = offlineTracks,
                            playlistSummaries = playlistSummaries,
                            offlineCrossRefs = offlineCrossRefs,
                            selectedPlaylistId = selectedPlaylistId,
                            offlinePlayback = offlinePlayback,
                            isImportingOffline = isImportingOffline,
                            strings = strings,
                            searchQuery = searchQuery,
                            onSelectOverlaySubTab = vm::selectOverlaySubTab,
                            onSelectOfflineSubTab = vm::selectOfflineSubTab,
                            onOpenPlaylist = vm::openPlaylist,
                            onToggleNowPlayingOverlay = vm::toggleNowPlayingOverlay,
                            onUpdateSettings = vm::updateSettings,
                            onOpenTapSync = vm::openTapSync,
                            onRequestOverlayPermission = openOverlaySettings,
                            onRequestNotificationListener = openNotificationListenerSettings,
                            onRequestPostNotifications = requestPostNotifications,
                            onOpenSpotify = { openExternalApp("com.spotify.music", "https://open.spotify.com") },
                            onOpenYouTubeMusic = {
                                openExternalApp("com.google.android.apps.youtube.music", "https://music.youtube.com")
                            },
                            onResetPositions = vm::resetPositions,
                            onDeleteCustomLyrics = vm::deleteCustomLyrics,
                            onInspectAudio = vm::inspectOfflineAudio,
                            onReadLyricsFile = vm::readOfflineLyricsFile,
                            onAutoFindLyrics = vm::findLyricsForOfflineDraft,
                            onImportTrack = vm::importOfflineTrack,
                            onPlayOfflineTrack = vm::playOfflineTrack,
                            onPlayPlaylist = vm::playPlaylist,
                            onEditOfflineTrackLyrics = vm::editOfflineTrackLyrics,
                            onUpdateOfflineTrackMeta = vm::updateOfflineTrackMeta,
                            onDeleteOfflineTrack = vm::deleteOfflineTrack,
                            onToggleOfflineRepeat = vm::toggleOfflineRepeat,
                            onToggleOfflineShuffle = vm::toggleOfflineShuffle,
                            onStopOfflinePlayback = vm::stopOfflinePlayback,
                            onCreatePlaylist = vm::createPlaylist,
                            onRenamePlaylist = vm::renamePlaylist,
                            onDeletePlaylist = vm::deletePlaylist,
                            onSetTrackInPlaylist = vm::setTrackInPlaylist,
                            onAddTracksToPlaylist = vm::addTracksToPlaylist,
                        )

                        Spacer(Modifier.height(12.dp))
                    }
                }
            }

            if (showEditSheet) {
                EditLyricsSheet(
                    track = track,
                    lyricsState = lyricsState,
                    currentPositionMs = clockPositionMs,
                    strings = strings,
                    searchResults = onlineSearchResults,
                    isSearching = isSearchingOnline,
                    onDismiss = vm::closeEditLyrics,
                    onSave = vm::saveCustomLyrics,
                    onFetchOnline = vm::fetchLyricsOnline,
                    onSearchOnline = vm::searchLyricsOnline,
                    onApplySearchResult = vm::applySearchResult,
                    onReadLyricsFile = vm::readOfflineLyricsFile,
                    onReset = vm::resetCurrentTrackLyrics,
                )
            }

            if (showTapSyncSheet) {
                TapSyncSheet(
                    track = track,
                    lyricsState = lyricsState,
                    currentOffsetSec = settings.lyricsOffsetSec,
                    clockPositionMs = clockPositionMs,
                    strings = strings,
                    onDismiss = vm::closeTapSync,
                    onApplyOffset = vm::applyLyricsOffset,
                )
            }
        }
    }
}

@Composable
private fun StudioSideRail(
    selectedTab: StudioTab,
    onSelectTab: (StudioTab) -> Unit,
    strings: AppStrings,
) {
    val studio = LocalStudioColors.current
    Surface(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight(),
        shape = RoundedCornerShape(18.dp),
        color = studio.railBg.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, studio.borderSubtle),
    ) {
        Column(
            modifier = Modifier.fillMaxHeight().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.lyricly_icon_fg),
                contentDescription = strings.appTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, studio.border, RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.weight(1f))
            StudioTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                val (label, activeIcon, inactiveIcon) = when (tab) {
                    StudioTab.LYRICS -> Triple(strings.tabLyrics, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic)
                    StudioTab.OVERLAY -> Triple(strings.tabOverlay, Icons.Filled.Layers, Icons.Outlined.Layers)
                    StudioTab.OFFLINE -> Triple(strings.tabOffline, Icons.AutoMirrored.Filled.QueueMusic, Icons.AutoMirrored.Outlined.QueueMusic)
                    StudioTab.SETTINGS -> Triple(strings.tabSettings, Icons.Filled.Tune, Icons.Outlined.Tune)
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) studio.accent.copy(alpha = 0.22f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) studio.accent.copy(alpha = 0.6f) else Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectTab(tab) }
                        .testTag("rail_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (selected) activeIcon else inactiveIcon,
                        contentDescription = label,
                        tint = if (selected) studio.accentBright else studio.textMuted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun StudioTopHeader(
    settings: com.example.data.OverlaySettings,
    strings: AppStrings,
    showSearchBar: Boolean,
    searchQuery: String,
    onToggleSearch: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleLyricsWindow: (Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
) {
    val studio = LocalStudioColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.lyricly_icon_fg),
                    contentDescription = strings.appTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = studio.textPrimary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleSearch) {
                    Icon(
                        imageVector = if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = strings.searchSettings,
                        tint = studio.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                LanguageTogglePill(
                    language = settings.language,
                    onLanguageChange = onLanguageChange,
                )
            }
        }

        // Dedicated Lyrics Window master toggle bar matching screenshot top bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = studio.panel.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, studio.borderSubtle),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = strings.lyricsWindow,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (settings.lyricsWindowEnabled) studio.accentBright else studio.textPrimary,
                )
                StudioSwitch(
                    checked = settings.lyricsWindowEnabled,
                    onCheckedChange = { onToggleLyricsWindow(it) },
                    testTag = "lyrics_window_master_switch",
                )
            }
        }

        if (showSearchBar) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(strings.searchSettings, color = studio.textMuted) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("search_settings_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = studio.accent,
                    unfocusedBorderColor = studio.borderSubtle,
                    focusedContainerColor = studio.inputBg,
                    unfocusedContainerColor = studio.inputBg,
                    focusedTextColor = studio.textPrimary,
                    unfocusedTextColor = studio.textPrimary,
                ),
            )
        }
    }
}

@Composable
private fun StudioPreviewPanel(
    selectedTab: StudioTab,
    settings: com.example.data.OverlaySettings,
    track: com.example.data.MediaTrackInfo?,
    lyricsState: com.example.data.LyricsState,
    positionMs: Long,
    strings: AppStrings,
    onUpdateSettings: ((com.example.data.OverlaySettings) -> com.example.data.OverlaySettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studio = LocalStudioColors.current
    val isId = settings.language == AppLanguage.ID
    val isOverlayTab = selectedTab == StudioTab.OVERLAY

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = studio.panel.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, studio.borderSubtle),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Preview + switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = strings.preview,
                    style = MaterialTheme.typography.labelMedium,
                    color = studio.textSecondary,
                )
                StudioSwitch(
                    checked = settings.previewEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(previewEnabled = v) } },
                    testTag = "preview_toggle_switch",
                )
            }

            // Main preview viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (isOverlayTab) {
                    NowPlayingPreview(
                        settings = settings,
                        track = track,
                        positionMs = positionMs,
                        strings = strings,
                    )
                } else {
                    Live3DLyricsPreview(
                        settings = settings,
                        lyricsState = lyricsState,
                        positionMs = positionMs,
                        strings = strings,
                        track = track,
                    )
                }
            }

            // Bottom carousel bar cycling styles directly (matches screenshots `< Lyrics animation: Torn Notes >`!)
            if (settings.previewEnabled) {
                val footerText = if (isOverlayTab) {
                    val label = if (isId) settings.nowPlayingLayout.labelId else settings.nowPlayingLayout.labelEn
                    "${strings.nowPlayingLayoutPrefix}$label"
                } else {
                    val label = if (isId) settings.animationStyle.labelId else settings.animationStyle.labelEn
                    "${strings.lyricsAnimLabelPrefix}$label"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = {
                            if (isOverlayTab) {
                                val all = NowPlayingLayout.entries
                                val prev = all[(settings.nowPlayingLayout.ordinal - 1 + all.size) % all.size]
                                onUpdateSettings { it.copy(nowPlayingLayout = prev) }
                            } else {
                                val all = LyricAnimationStyle.entries
                                val prev = all[(settings.animationStyle.ordinal - 1 + all.size) % all.size]
                                onUpdateSettings {
                                    it.copy(
                                        animationStyle = prev,
                                        typewriterEnabled = if (prev == LyricAnimationStyle.TYPEWRITER) true else it.typewriterEnabled,
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("preview_prev_style_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = "Previous style",
                            tint = studio.textSecondary,
                        )
                    }
                    Text(
                        text = footerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    IconButton(
                        onClick = {
                            if (isOverlayTab) {
                                val all = NowPlayingLayout.entries
                                val next = all[(settings.nowPlayingLayout.ordinal + 1) % all.size]
                                onUpdateSettings { it.copy(nowPlayingLayout = next) }
                            } else {
                                val all = LyricAnimationStyle.entries
                                val next = all[(settings.animationStyle.ordinal + 1) % all.size]
                                onUpdateSettings {
                                    it.copy(
                                        animationStyle = next,
                                        typewriterEnabled = if (next == LyricAnimationStyle.TYPEWRITER) true else it.typewriterEnabled,
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("preview_next_style_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Next style",
                            tint = studio.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTabContent(
    selectedTab: StudioTab,
    overlaySubTab: OverlaySubTab,
    offlineSubTab: OfflineSubTab,
    settings: com.example.data.OverlaySettings,
    permissions: com.example.data.PermissionStatus,
    customLyrics: List<com.example.data.LyricsEntryEntity>,
    offlineTracks: List<com.example.data.OfflineTrackEntity>,
    playlistSummaries: List<com.example.data.PlaylistSummary>,
    offlineCrossRefs: List<com.example.data.OfflinePlaylistTrackCrossRef>,
    selectedPlaylistId: String?,
    offlinePlayback: com.example.data.OfflinePlaybackInfo,
    isImportingOffline: Boolean,
    strings: AppStrings,
    searchQuery: String,
    onSelectOverlaySubTab: (OverlaySubTab) -> Unit,
    onSelectOfflineSubTab: (OfflineSubTab) -> Unit,
    onOpenPlaylist: (String?) -> Unit,
    onToggleNowPlayingOverlay: (Boolean) -> Unit,
    onUpdateSettings: ((com.example.data.OverlaySettings) -> com.example.data.OverlaySettings) -> Unit,
    onOpenTapSync: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestNotificationListener: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenSpotify: () -> Unit,
    onOpenYouTubeMusic: () -> Unit,
    onResetPositions: () -> Unit,
    onDeleteCustomLyrics: (String) -> Unit,
    onInspectAudio: suspend (Uri) -> com.example.data.ImportResult<com.example.data.AudioMetadataPreview>,
    onReadLyricsFile: suspend (Uri) -> com.example.data.ImportResult<String>,
    onAutoFindLyrics: suspend (String, String, Long) -> com.example.data.LyricsSearchResult?,
    onImportTrack: (Uri, String, String, String, (Boolean, String?) -> Unit) -> Unit,
    onPlayOfflineTrack: (List<com.example.data.OfflineTrackEntity>, Int, String?) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onEditOfflineTrackLyrics: (com.example.data.OfflineTrackEntity) -> Unit,
    onUpdateOfflineTrackMeta: (String, String, String) -> Unit,
    onDeleteOfflineTrack: (com.example.data.OfflineTrackEntity) -> Unit,
    onToggleOfflineRepeat: () -> Unit,
    onToggleOfflineShuffle: () -> Unit,
    onStopOfflinePlayback: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onSetTrackInPlaylist: (String, String, Boolean) -> Unit,
    onAddTracksToPlaylist: (String, Collection<String>) -> Unit,
) {
    when (selectedTab) {
        StudioTab.LYRICS -> LyricsTabScreen(
            settings = settings,
            strings = strings,
            searchQuery = searchQuery,
            onUpdateSettings = onUpdateSettings,
            onOpenTapSync = onOpenTapSync,
        )
        StudioTab.OVERLAY -> OverlayTabScreen(
            settings = settings,
            subTab = overlaySubTab,
            strings = strings,
            onSelectSubTab = onSelectOverlaySubTab,
            onToggleNowPlayingOverlay = onToggleNowPlayingOverlay,
            onUpdateSettings = onUpdateSettings,
        )
        StudioTab.OFFLINE -> OfflineTabScreen(
            language = settings.language,
            subTab = offlineSubTab,
            tracks = offlineTracks,
            playlists = playlistSummaries,
            crossRefs = offlineCrossRefs,
            selectedPlaylistId = selectedPlaylistId,
            offlinePlayback = offlinePlayback,
            isImporting = isImportingOffline,
            searchQuery = searchQuery,
            strings = strings,
            onSelectSubTab = onSelectOfflineSubTab,
            onOpenPlaylist = onOpenPlaylist,
            onInspectAudio = onInspectAudio,
            onReadLyricsFile = onReadLyricsFile,
            onAutoFindLyrics = onAutoFindLyrics,
            onImportTrack = onImportTrack,
            onPlayTrack = onPlayOfflineTrack,
            onPlayPlaylist = onPlayPlaylist,
            onEditTrackLyrics = onEditOfflineTrackLyrics,
            onUpdateTrackMeta = onUpdateOfflineTrackMeta,
            onDeleteTrack = onDeleteOfflineTrack,
            onToggleRepeat = onToggleOfflineRepeat,
            onToggleShuffle = onToggleOfflineShuffle,
            onStopOffline = onStopOfflinePlayback,
            onCreatePlaylist = onCreatePlaylist,
            onRenamePlaylist = onRenamePlaylist,
            onDeletePlaylist = onDeletePlaylist,
            onSetTrackInPlaylist = onSetTrackInPlaylist,
            onAddTracksToPlaylist = onAddTracksToPlaylist,
        )
        StudioTab.SETTINGS -> SettingsTabScreen(
            settings = settings,
            permissions = permissions,
            customLyrics = customLyrics,
            strings = strings,
            onRequestOverlayPermission = onRequestOverlayPermission,
            onRequestNotificationListener = onRequestNotificationListener,
            onRequestPostNotifications = onRequestPostNotifications,
            onOpenSpotify = onOpenSpotify,
            onOpenYouTubeMusic = onOpenYouTubeMusic,
            onResetPositions = onResetPositions,
            onDeleteCustomLyrics = onDeleteCustomLyrics,
            onUpdateSettings = onUpdateSettings,
        )
    }
}
