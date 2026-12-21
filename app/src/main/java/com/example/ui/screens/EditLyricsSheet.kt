package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DemoCatalog
import com.example.data.LrcParser
import com.example.data.LyricsLoadStatus
import com.example.data.LyricsSearchResult
import com.example.data.LyricsState
import com.example.data.MediaTrackInfo
import com.example.ui.AppStrings
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditLyricsSheet(
    track: MediaTrackInfo,
    lyricsState: LyricsState,
    currentPositionMs: Long,
    strings: AppStrings,
    searchResults: List<LyricsSearchResult>,
    isSearching: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onFetchOnline: () -> Unit,
    onSearchOnline: (String) -> Unit,
    onApplySearchResult: (LyricsSearchResult) -> Unit,
    onReset: () -> Unit,
) {
    val studio = LocalStudioColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editorText by remember(lyricsState.songKey, lyricsState.rawLrc) {
        mutableStateOf(lyricsState.rawLrc)
    }
    var searchQuery by remember(track.songKey) {
        mutableStateOf("${track.title} ${track.artist}".trim())
    }
    var hasSearched by remember { mutableStateOf(false) }

    LaunchedEffect(lyricsState.rawLrc) {
        if (lyricsState.status == LyricsLoadStatus.SYNCED_ONLINE || lyricsState.status == LyricsLoadStatus.PLAIN_ONLINE) {
            editorText = lyricsState.rawLrc
        }
    }

    val statusText = when (lyricsState.status) {
        LyricsLoadStatus.SYNCED_ONLINE -> if (lyricsState.provider.isNotBlank()) {
            "${strings.lyricsStatusSynced} • ${lyricsState.provider}"
        } else strings.lyricsStatusSynced
        LyricsLoadStatus.CUSTOM_SAVED -> strings.lyricsStatusCustom
        LyricsLoadStatus.PLAIN_ONLINE -> if (lyricsState.provider.isNotBlank()) {
            "${strings.lyricsStatusPlain} • ${lyricsState.provider}"
        } else strings.lyricsStatusPlain
        LyricsLoadStatus.LOADING -> strings.lyricsStatusLoading
        LyricsLoadStatus.NOT_FOUND -> strings.lyricsStatusNotFound
        LyricsLoadStatus.SAMPLE_PREVIEW -> strings.samplePreviewBadge
        else -> strings.lyricsStatusOffline
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = studio.panel,
        contentColor = studio.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.editLyricsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = studio.textPrimary,
                    )
                    Text(
                        text = "${track.title} • ${track.artist} ($statusText)",
                        style = MaterialTheme.typography.bodySmall,
                        color = studio.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.close,
                        tint = studio.textSecondary,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Multi-source song search (Indonesian, Asian, Western & global tracks!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(strings.searchOnlinePlaceholder, color = studio.textMuted, maxLines = 1) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).testTag("online_lyrics_search_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = studio.accent,
                        unfocusedBorderColor = studio.border,
                        focusedContainerColor = studio.inputBg,
                        unfocusedContainerColor = studio.inputBg,
                        focusedTextColor = studio.textPrimary,
                        unfocusedTextColor = studio.textPrimary,
                    ),
                )
                Button(
                    onClick = {
                        hasSearched = true
                        onSearchOnline(searchQuery)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    modifier = Modifier.testTag("online_lyrics_search_button"),
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = strings.searchOnlineButton, tint = studio.onAccent, modifier = Modifier.size(18.dp))
                }
            }

            if (isSearching) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = studio.accent)
                Text(strings.searchingOnline, style = MaterialTheme.typography.bodySmall, color = studio.textMuted, modifier = Modifier.padding(top = 4.dp))
            } else if (hasSearched && searchResults.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(strings.noSearchResults, style = MaterialTheme.typography.bodySmall, color = studio.textMuted)
            } else if (searchResults.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = studio.inputBg,
                    border = BorderStroke(1.dp, studio.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                    ) {
                        items(searchResults, key = { it.id }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onApplySearchResult(item) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = studio.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val durLabel = if (item.durationMs > 0L) " • ${LrcParser.formatClock(item.durationMs)}" else ""
                                    Text(
                                        text = "${item.artist}$durLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = studio.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (item.isSynced) studio.successBg else studio.card,
                                ) {
                                    Text(
                                        text = if (item.isSynced) "LRC • ${item.provider}" else item.provider,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = if (item.isSynced) studio.successText else studio.textMuted,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            HorizontalDivider(color = studio.borderSubtle)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Quick utility bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val stamp = LrcParser.formatTimestamp(currentPositionMs)
                        val prefix = if (editorText.isEmpty() || editorText.endsWith("\n")) "" else "\n"
                        editorText = "$editorText$prefix$stamp "
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, studio.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("insert_timestamp_button"),
                ) {
                    Icon(Icons.Rounded.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.insertTimestamp, style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onFetchOnline,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, studio.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("fetch_lrclib_button"),
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(strings.fetchOnline, style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = { editorText = DemoCatalog.sampleLrc },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, studio.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(strings.loadSample, style = MaterialTheme.typography.labelLarge)
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = editorText,
                onValueChange = { editorText = it },
                placeholder = { Text(strings.editLyricsHint, color = studio.textMuted) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .testTag("lrc_editor_input"),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMono,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = studio.textPrimary,
                ),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = studio.accent,
                    unfocusedBorderColor = studio.border,
                    focusedContainerColor = studio.inputBg,
                    unfocusedContainerColor = studio.inputBg,
                ),
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onReset()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, studio.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.clearCustom)
                }
                Button(
                    onClick = { onSave(editorText) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                    modifier = Modifier.weight(1.4f).testTag("save_lyrics_button"),
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, tint = studio.onAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.saveLyrics, color = studio.onAccent)
                }
            }
        }
    }
}
