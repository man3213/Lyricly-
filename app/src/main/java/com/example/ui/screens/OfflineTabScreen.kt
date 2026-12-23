package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppLanguage
import com.example.data.AudioMetadataPreview
import com.example.data.ImportResult
import com.example.data.LrcParser
import com.example.data.LyricsSearchResult
import com.example.data.OfflineMediaImporter
import com.example.data.OfflinePlaybackInfo
import com.example.data.OfflinePlaylistTrackCrossRef
import com.example.data.OfflineRepeatMode
import com.example.data.OfflineTrackEntity
import com.example.data.PlaylistSummary
import com.example.ui.AppStrings
import com.example.ui.OfflineSubTab
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OfflineTabScreen(
    language: AppLanguage,
    subTab: OfflineSubTab,
    tracks: List<OfflineTrackEntity>,
    playlists: List<PlaylistSummary>,
    crossRefs: List<OfflinePlaylistTrackCrossRef>,
    selectedPlaylistId: String?,
    offlinePlayback: OfflinePlaybackInfo,
    isImporting: Boolean,
    searchQuery: String,
    strings: AppStrings,
    onSelectSubTab: (OfflineSubTab) -> Unit,
    onOpenPlaylist: (String?) -> Unit,
    onInspectAudio: suspend (Uri) -> ImportResult<AudioMetadataPreview>,
    onReadLyricsFile: suspend (Uri) -> ImportResult<String>,
    onAutoFindLyrics: (suspend (String, String, Long) -> LyricsSearchResult?)? = null,
    onImportTrack: (Uri, String, String, String, (Boolean, String?) -> Unit) -> Unit,
    onPlayTrack: (List<OfflineTrackEntity>, Int, String?) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onEditTrackLyrics: (OfflineTrackEntity) -> Unit,
    onUpdateTrackMeta: (String, String, String) -> Unit,
    onDeleteTrack: (OfflineTrackEntity) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onStopOffline: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onSetTrackInPlaylist: (String, String, Boolean) -> Unit,
    onAddTracksToPlaylist: (String, Collection<String>) -> Unit,
) {
    val studio = LocalStudioColors.current
    var showAddDialog by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<PlaylistSummary?>(null) }
    var playlistToDelete by remember { mutableStateOf<PlaylistSummary?>(null) }
    var trackToDelete by remember { mutableStateOf<OfflineTrackEntity?>(null) }
    var trackToEditMeta by remember { mutableStateOf<OfflineTrackEntity?>(null) }
    var trackForPlaylistPicker by remember { mutableStateOf<OfflineTrackEntity?>(null) }
    var playlistForAddTracks by remember { mutableStateOf<PlaylistSummary?>(null) }

    val q = searchQuery.trim().lowercase()
    val filteredTracks = remember(tracks, q) {
        if (q.isEmpty()) tracks
        else tracks.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }
    val filteredPlaylists = remember(playlists, q) {
        if (q.isEmpty()) playlists
        else playlists.filter { it.name.lowercase().contains(q) }
    }

    val openPlaylistSummary = remember(playlists, selectedPlaylistId) {
        selectedPlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
    }

    if (subTab == OfflineSubTab.PLAYLISTS && openPlaylistSummary != null) {
        BackHandler { onOpenPlaylist(null) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Sub-tab switcher: Lagu | Playlist
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(studio.panel.copy(alpha = 0.85f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OfflineSubTab.entries.forEach { tab ->
                val active = subTab == tab
                val label = if (tab == OfflineSubTab.SONGS) {
                    "${strings.offlineSubTabSongs} (${tracks.size})"
                } else {
                    "${strings.offlineSubTabPlaylists} (${playlists.size})"
                }
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (active) studio.accent else studio.panel.copy(alpha = 0f),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { onSelectSubTab(tab) }
                        .testTag("offline_subtab_${tab.name.lowercase()}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) studio.onAccent else studio.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Info note: exact parity with online + device audio capture friendly
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = studio.card.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, studio.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = strings.offlineInfoBanner,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }

        // Offline playback controls bar when library is non-empty or offline is active
        if (tracks.isNotEmpty() || offlinePlayback.activeTrackId != null) {
            OfflineControlsRow(
                offlinePlayback = offlinePlayback,
                strings = strings,
                onToggleRepeat = onToggleRepeat,
                onToggleShuffle = onToggleShuffle,
                onStopOffline = onStopOffline,
            )
        }

        if (subTab == OfflineSubTab.SONGS) {
            // Primary CTA: Add Song & Lyrics
            Button(
                onClick = { showAddDialog = true },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("offline_add_song_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = studio.onAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.offlineAddSong, style = MaterialTheme.typography.titleSmall, color = studio.onAccent)
            }

            if (filteredTracks.isEmpty()) {
                OfflineEmptyCard(
                    title = strings.offlineEmptySongsTitle,
                    description = strings.offlineEmptySongsDesc,
                    icon = Icons.Rounded.MusicNote,
                )
            } else {
                SectionHeader(strings.offlineSubTabSongs.uppercase())
                StudioCard {
                    filteredTracks.forEachIndexed { idx, item ->
                        val isActive = offlinePlayback.activeTrackId == item.id
                        val isPlaying = isActive && offlinePlayback.isPlaying
                        OfflineTrackRow(
                            track = item,
                            isActive = isActive,
                            isPlaying = isPlaying,
                            strings = strings,
                            onPlayClick = { onPlayTrack(filteredTracks, idx, null) },
                            onEditLyricsClick = { onEditTrackLyrics(item) },
                            onEditMetaClick = { trackToEditMeta = item },
                            onPlaylistClick = { trackForPlaylistPicker = item },
                            onDeleteClick = { trackToDelete = item },
                            onRemoveFromPlaylistClick = null,
                        )
                        if (idx < filteredTracks.lastIndex) {
                            HorizontalDivider(color = studio.borderSubtle)
                        }
                    }
                }
            }
        } else {
            // PLAYLISTS SUB-TAB
            if (openPlaylistSummary != null) {
                val trackById = remember(tracks) { tracks.associateBy { it.id } }
                val playlistTracks = remember(crossRefs, openPlaylistSummary.id, trackById) {
                    crossRefs
                        .asSequence()
                        .filter { it.playlistId == openPlaylistSummary.id }
                        .sortedBy { it.position }
                        .mapNotNull { trackById[it.trackId] }
                        .toList()
                }

                // Back header + playlist actions
                StudioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { onOpenPlaylist(null) },
                            modifier = Modifier.testTag("offline_playlist_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = strings.offlineBackToPlaylists,
                                tint = studio.textPrimary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = openPlaylistSummary.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = studio.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${playlistTracks.size} ${strings.offlineSongsCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = studio.textSecondary,
                            )
                        }
                        IconButton(onClick = { playlistToRename = openPlaylistSummary }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = strings.offlineRenamePlaylist,
                                tint = studio.textSecondary,
                            )
                        }
                        IconButton(onClick = { playlistToDelete = openPlaylistSummary }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = strings.deleteLabel,
                                tint = studio.warningText,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onPlayPlaylist(openPlaylistSummary.id) },
                            enabled = playlistTracks.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("offline_playlist_play_all"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = studio.onAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.offlinePlayAll, color = studio.onAccent, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { playlistForAddTracks = openPlaylistSummary },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, studio.border),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("offline_playlist_add_songs"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.offlineAddSongsToPlaylist, maxLines = 1)
                        }
                    }
                }

                if (playlistTracks.isEmpty()) {
                    OfflineEmptyCard(
                        title = openPlaylistSummary.name,
                        description = strings.offlineNoTracksInPlaylist,
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    )
                } else {
                    StudioCard {
                        playlistTracks.forEachIndexed { idx, item ->
                            val isActive = offlinePlayback.activeTrackId == item.id &&
                                offlinePlayback.activePlaylistId == openPlaylistSummary.id
                            val isPlaying = isActive && offlinePlayback.isPlaying
                            OfflineTrackRow(
                                track = item,
                                isActive = isActive,
                                isPlaying = isPlaying,
                                strings = strings,
                                onPlayClick = { onPlayTrack(playlistTracks, idx, openPlaylistSummary.id) },
                                onEditLyricsClick = { onEditTrackLyrics(item) },
                                onEditMetaClick = null,
                                onPlaylistClick = null,
                                onDeleteClick = null,
                                onRemoveFromPlaylistClick = {
                                    onSetTrackInPlaylist(openPlaylistSummary.id, item.id, false)
                                },
                            )
                            if (idx < playlistTracks.lastIndex) {
                                HorizontalDivider(color = studio.borderSubtle)
                            }
                        }
                    }
                }
            } else {
                // Playlist list overview
                Button(
                    onClick = { showCreatePlaylistDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("offline_create_playlist_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = studio.onAccent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.offlineCreatePlaylist, style = MaterialTheme.typography.titleSmall, color = studio.onAccent)
                }

                if (filteredPlaylists.isEmpty()) {
                    OfflineEmptyCard(
                        title = strings.offlineEmptyPlaylistsTitle,
                        description = strings.offlineEmptyPlaylistsDesc,
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    )
                } else {
                    SectionHeader(strings.offlineSubTabPlaylists.uppercase())
                    StudioCard {
                        filteredPlaylists.forEachIndexed { idx, pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenPlaylist(pl.id) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(studio.accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = studio.accentBright,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = studio.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${pl.trackCount} ${strings.offlineSongsCount}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = studio.textSecondary,
                                    )
                                }
                                IconButton(
                                    onClick = { onPlayPlaylist(pl.id) },
                                    enabled = pl.trackCount > 0,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = strings.offlinePlayAll,
                                        tint = if (pl.trackCount > 0) studio.accentBright else studio.textMuted,
                                    )
                                }
                                IconButton(onClick = { playlistToRename = pl }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = strings.offlineRenamePlaylist,
                                        tint = studio.textSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(onClick = { playlistToDelete = pl }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = strings.deleteLabel,
                                        tint = studio.warningText,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            if (idx < filteredPlaylists.lastIndex) {
                                HorizontalDivider(color = studio.borderSubtle)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Dialogs ----
    if (showAddDialog) {
        AddOfflineTrackDialog(
            language = language,
            strings = strings,
            isImporting = isImporting,
            onDismiss = { showAddDialog = false },
            onInspectAudio = onInspectAudio,
            onReadLyricsFile = onReadLyricsFile,
            onAutoFindLyrics = onAutoFindLyrics,
            onSave = onImportTrack,
        )
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = strings.offlineCreatePlaylist,
            initialName = "",
            confirmLabel = strings.offlineCreate,
            strings = strings,
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name ->
                onCreatePlaylist(name)
                showCreatePlaylistDialog = false
            },
        )
    }

    playlistToRename?.let { pl ->
        PlaylistNameDialog(
            title = strings.offlineRenamePlaylist,
            initialName = pl.name,
            confirmLabel = strings.offlineRename,
            strings = strings,
            onDismiss = { playlistToRename = null },
            onConfirm = { newName ->
                onRenamePlaylist(pl.id, newName)
                playlistToRename = null
            },
        )
    }

    playlistToDelete?.let { pl ->
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            containerColor = studio.panel,
            title = { Text(strings.offlineDeletePlaylistTitle, color = studio.textPrimary) },
            text = { Text("${pl.name}\n\n${strings.offlineDeletePlaylistDesc}", color = studio.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePlaylist(pl.id)
                        playlistToDelete = null
                    },
                ) {
                    Text(strings.deleteLabel, color = studio.warningText)
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) {
                    Text(strings.offlineCancel, color = studio.textSecondary)
                }
            },
        )
    }

    trackToDelete?.let { tr ->
        AlertDialog(
            onDismissRequest = { trackToDelete = null },
            containerColor = studio.panel,
            title = { Text(strings.offlineDeleteTrackTitle, color = studio.textPrimary) },
            text = { Text("${tr.title} • ${tr.artist}\n\n${strings.offlineDeleteTrackDesc}", color = studio.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTrack(tr)
                        trackToDelete = null
                    },
                ) {
                    Text(strings.deleteLabel, color = studio.warningText)
                }
            },
            dismissButton = {
                TextButton(onClick = { trackToDelete = null }) {
                    Text(strings.offlineCancel, color = studio.textSecondary)
                }
            },
        )
    }

    trackToEditMeta?.let { tr ->
        EditTrackMetaDialog(
            track = tr,
            strings = strings,
            onDismiss = { trackToEditMeta = null },
            onSave = { newTitle, newArtist ->
                onUpdateTrackMeta(tr.id, newTitle, newArtist)
                trackToEditMeta = null
            },
        )
    }

    trackForPlaylistPicker?.let { tr ->
        val memberships = remember(crossRefs, tr.id) {
            crossRefs.filter { it.trackId == tr.id }.map { it.playlistId }.toSet()
        }
        AlertDialog(
            onDismissRequest = { trackForPlaylistPicker = null },
            containerColor = studio.panel,
            title = { Text(strings.offlineAddToPlaylist, color = studio.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (playlists.isEmpty()) {
                        Text(strings.offlineEmptyPlaylistsDesc, color = studio.textSecondary, style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                            items(playlists, key = { it.id }) { pl ->
                                val checked = pl.id in memberships
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { onSetTrackInPlaylist(pl.id, tr.id, !checked) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { onSetTrackInPlaylist(pl.id, tr.id, it) },
                                        colors = CheckboxDefaults.colors(checkedColor = studio.accent),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(pl.name, color = studio.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${pl.trackCount} ${strings.offlineSongsCount}", color = studio.textSecondary, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            trackForPlaylistPicker = null
                            showCreatePlaylistDialog = true
                        },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.offlineCreatePlaylist, color = studio.accentBright)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { trackForPlaylistPicker = null }) {
                    Text(strings.close, color = studio.accentBright)
                }
            },
        )
    }

    playlistForAddTracks?.let { pl ->
        val existingIds = remember(crossRefs, pl.id) {
            crossRefs.filter { it.playlistId == pl.id }.map { it.trackId }.toSet()
        }
        val selectedMap = remember(pl.id) { mutableStateMapOf<String, Boolean>() }
        AlertDialog(
            onDismissRequest = { playlistForAddTracks = null },
            containerColor = studio.panel,
            title = { Text("${strings.offlineAddSongsToPlaylist}: ${pl.name}", color = studio.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                if (tracks.isEmpty()) {
                    Text(strings.offlineNoTracksAvailable, color = studio.textSecondary)
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(tracks, key = { it.id }) { tr ->
                            val alreadyIn = tr.id in existingIds
                            val checked = alreadyIn || selectedMap[tr.id] == true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = !alreadyIn) {
                                        selectedMap[tr.id] = !(selectedMap[tr.id] ?: false)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    enabled = !alreadyIn,
                                    onCheckedChange = { if (!alreadyIn) selectedMap[tr.id] = it },
                                    colors = CheckboxDefaults.colors(checkedColor = studio.accent),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tr.title, color = if (alreadyIn) studio.textMuted else studio.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tr.artist, color = studio.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toAdd = selectedMap.filterValues { it }.keys
                        if (toAdd.isNotEmpty()) {
                            onAddTracksToPlaylist(pl.id, toAdd)
                        }
                        playlistForAddTracks = null
                    },
                ) {
                    Text(strings.offlineSaveInfo, color = studio.accentBright)
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistForAddTracks = null }) {
                    Text(strings.offlineCancel, color = studio.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun OfflineControlsRow(
    offlinePlayback: OfflinePlaybackInfo,
    strings: AppStrings,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onStopOffline: () -> Unit,
) {
    val studio = LocalStudioColors.current
    val repeatIcon = if (offlinePlayback.repeatMode == OfflineRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
    val repeatLabel = when (offlinePlayback.repeatMode) {
        OfflineRepeatMode.OFF -> strings.offlineRepeatOff
        OfflineRepeatMode.ALL -> strings.offlineRepeatAll
        OfflineRepeatMode.ONE -> strings.offlineRepeatOne
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onToggleRepeat,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (offlinePlayback.repeatMode != OfflineRepeatMode.OFF) studio.accent else studio.border,
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("offline_repeat_button"),
        ) {
            Icon(
                imageVector = repeatIcon,
                contentDescription = repeatLabel,
                tint = if (offlinePlayback.repeatMode != OfflineRepeatMode.OFF) studio.accentBright else studio.textSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(repeatLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        OutlinedButton(
            onClick = onToggleShuffle,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
                1.dp,
                if (offlinePlayback.shuffleEnabled) studio.accent else studio.border,
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("offline_shuffle_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = if (offlinePlayback.shuffleEnabled) strings.offlineShuffleOn else strings.offlineShuffleOff,
                tint = if (offlinePlayback.shuffleEnabled) studio.accentBright else studio.textSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                if (offlinePlayback.shuffleEnabled) strings.offlineShuffleOn else strings.offlineShuffleOff,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (offlinePlayback.activeTrackId != null) {
            OutlinedButton(
                onClick = onStopOffline,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, studio.warningText.copy(alpha = 0.55f)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("offline_stop_button"),
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = strings.offlineStopMode, tint = studio.warningText, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(strings.offlineStopMode, style = MaterialTheme.typography.labelSmall, color = studio.warningText, maxLines = 1)
            }
        }
    }
}

@Composable
private fun OfflineTrackRow(
    track: OfflineTrackEntity,
    isActive: Boolean,
    isPlaying: Boolean,
    strings: AppStrings,
    onPlayClick: () -> Unit,
    onEditLyricsClick: () -> Unit,
    onEditMetaClick: (() -> Unit)?,
    onPlaylistClick: (() -> Unit)?,
    onDeleteClick: (() -> Unit)?,
    onRemoveFromPlaylistClick: (() -> Unit)?,
) {
    val studio = LocalStudioColors.current
    val artBitmap by produceState<Bitmap?>(initialValue = null, track.artPath) {
        value = withContext(Dispatchers.IO) { OfflineMediaImporter.loadArtBitmap(track.artPath) }
    }

    val badgeText = when {
        track.rawLrc.isBlank() -> strings.offlineBadgeNoLyrics
        track.isSyncedLrc -> strings.offlineBadgeSynced
        else -> strings.offlineBadgePlain
    }
    val badgeBg = when {
        track.isSyncedLrc -> studio.successBg
        track.rawLrc.isBlank() -> studio.warningBg
        else -> studio.card
    }
    val badgeColor = when {
        track.isSyncedLrc -> studio.successText
        track.rawLrc.isBlank() -> studio.warningText
        else -> studio.textSecondary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isActive) studio.accent.copy(alpha = 0.12f) else studio.panel.copy(alpha = 0f))
            .clickable { onPlayClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isActive) studio.accent.copy(alpha = 0.25f) else studio.inputBg),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = artBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp),
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = track.title,
                        tint = if (isActive) studio.accentBright else studio.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isActive) studio.accentBright else studio.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${track.artist} • ${LrcParser.formatClock(track.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                }
            }

            IconButton(
                onClick = onPlayClick,
                modifier = Modifier.testTag("offline_play_${track.id}"),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = if (isActive) studio.accentBright else studio.textPrimary,
                )
            }
        }

        // Secondary action row with generous 48.dp touch targets
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onEditLyricsClick,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(16.dp), tint = studio.accentBright)
                Spacer(Modifier.width(4.dp))
                Text(strings.editLyrics, style = MaterialTheme.typography.labelMedium, color = studio.accentBright)
            }
            if (onEditMetaClick != null) {
                IconButton(onClick = onEditMetaClick) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = strings.offlineEditInfo,
                        tint = studio.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (onPlaylistClick != null) {
                IconButton(onClick = onPlaylistClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = strings.offlineAddToPlaylist,
                        tint = studio.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onRemoveFromPlaylistClick != null) {
                IconButton(onClick = onRemoveFromPlaylistClick) {
                    Icon(
                        imageVector = Icons.Rounded.RemoveCircleOutline,
                        contentDescription = strings.offlineRemoveFromPlaylist,
                        tint = studio.warningText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            if (onDeleteClick != null) {
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = strings.deleteLabel,
                        tint = studio.warningText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineEmptyCard(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    val studio = LocalStudioColors.current
    StudioCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = studio.accentBright.copy(alpha = 0.7f),
                modifier = Modifier.size(34.dp),
            )
            Text(title, style = MaterialTheme.typography.titleSmall, color = studio.textPrimary)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = studio.textSecondary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val studio = LocalStudioColors.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = studio.panel,
        title = { Text(title, color = studio.textPrimary) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(strings.offlinePlaylistNameHint, color = studio.textMuted) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = studio.accent,
                    unfocusedBorderColor = studio.border,
                    focusedContainerColor = studio.inputBg,
                    unfocusedContainerColor = studio.inputBg,
                    focusedTextColor = studio.textPrimary,
                    unfocusedTextColor = studio.textPrimary,
                ),
                modifier = Modifier.fillMaxWidth().testTag("offline_playlist_name_input"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("offline_playlist_confirm_button"),
            ) {
                Text(confirmLabel, color = if (name.trim().isNotEmpty()) studio.accentBright else studio.textMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.offlineCancel, color = studio.textSecondary)
            }
        },
    )
}

@Composable
private fun EditTrackMetaDialog(
    track: OfflineTrackEntity,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    val studio = LocalStudioColors.current
    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = studio.accent,
        unfocusedBorderColor = studio.border,
        focusedContainerColor = studio.inputBg,
        unfocusedContainerColor = studio.inputBg,
        focusedTextColor = studio.textPrimary,
        unfocusedTextColor = studio.textPrimary,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = studio.panel,
        title = { Text(strings.offlineEditInfo, color = studio.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(strings.offlineTitleLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = colors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text(strings.offlineArtistLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = colors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, artist) }, enabled = title.trim().isNotEmpty()) {
                Text(strings.offlineSaveInfo, color = studio.accentBright)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.offlineCancel, color = studio.textSecondary)
            }
        },
    )
}
