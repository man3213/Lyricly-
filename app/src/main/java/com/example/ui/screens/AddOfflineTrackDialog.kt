package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AppLanguage
import com.example.data.AudioMetadataPreview
import com.example.data.ImportResult
import com.example.data.LrcParser
import com.example.data.LyricsSearchResult
import com.example.data.TrackNormalizer
import com.example.ui.AppStrings
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddOfflineTrackDialog(
    language: AppLanguage,
    strings: AppStrings,
    isImporting: Boolean,
    onDismiss: () -> Unit,
    onInspectAudio: suspend (Uri) -> ImportResult<AudioMetadataPreview>,
    onReadLyricsFile: suspend (Uri) -> ImportResult<String>,
    onAutoFindLyrics: (suspend (title: String, artist: String, durationMs: Long) -> LyricsSearchResult?)? = null,
    onSave: (audioUri: Uri, title: String, artist: String, rawLrc: String, onDone: (Boolean, String?) -> Unit) -> Unit,
) {
    val studio = LocalStudioColors.current
    val scope = rememberCoroutineScope()

    var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var audioDurationMs by remember { mutableLongStateOf(0L) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var rawLrc by remember { mutableStateOf("") }
    var lrcFileSelected by remember { mutableStateOf(false) }
    var isInspecting by remember { mutableStateOf(false) }
    var isFindingLyrics by remember { mutableStateOf(false) }
    var autoFindInfo by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorMessage = null
        isInspecting = true
        scope.launch {
            when (val res = onInspectAudio(uri)) {
                is ImportResult.Success -> {
                    selectedAudioUri = uri
                    val (parsedArtist, parsedTitle) = TrackNormalizer.extractArtistAndTitle(res.data.title, res.data.artist)
                    title = parsedTitle
                    artist = parsedArtist.ifBlank { res.data.artist }
                    audioDurationMs = res.data.durationMs
                    autoFindInfo = null
                }
                is ImportResult.Error -> {
                    errorMessage = if (language == AppLanguage.ID) res.messageId else res.messageEn
                }
            }
            isInspecting = false
        }
    }

    val lyricsPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorMessage = null
        scope.launch {
            when (val res = onReadLyricsFile(uri)) {
                is ImportResult.Success -> {
                    rawLrc = res.data
                    lrcFileSelected = true
                }
                is ImportResult.Error -> {
                    errorMessage = if (language == AppLanguage.ID) res.messageId else res.messageEn
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(18.dp),
            color = studio.panel,
            border = BorderStroke(1.dp, studio.border),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.offlineAddDialogTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = studio.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { if (!isImporting) onDismiss() },
                        enabled = !isImporting,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.close,
                            tint = studio.textSecondary,
                        )
                    }
                }

                // Audio file picker card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedAudioUri != null) studio.successBg else studio.inputBg,
                    border = BorderStroke(
                        1.dp,
                        if (selectedAudioUri != null) studio.successText.copy(alpha = 0.45f) else studio.border,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (selectedAudioUri != null) Icons.Rounded.CheckCircle else Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = if (selectedAudioUri != null) studio.successText else studio.accentBright,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (selectedAudioUri != null) {
                                    title.ifBlank { strings.offlinePickAudio }
                                } else {
                                    "MP3 • M4A • WAV • FLAC • OGG"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = studio.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (audioDurationMs > 0L) {
                                Text(
                                    text = LrcParser.formatClock(audioDurationMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studio.textSecondary,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            enabled = !isImporting && !isInspecting,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, studio.border),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("offline_pick_audio_button"),
                        ) {
                            if (isInspecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = studio.accentBright,
                                )
                            } else {
                                Text(
                                    text = if (selectedAudioUri != null) strings.offlineChangeAudio else strings.offlinePickAudio,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Title & Artist inputs
                val textFieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = studio.accent,
                    unfocusedBorderColor = studio.border,
                    focusedContainerColor = studio.inputBg,
                    unfocusedContainerColor = studio.inputBg,
                    focusedTextColor = studio.textPrimary,
                    unfocusedTextColor = studio.textPrimary,
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(strings.offlineTitleLabel) },
                    singleLine = true,
                    enabled = !isImporting,
                    shape = RoundedCornerShape(10.dp),
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("offline_title_input"),
                )

                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text(strings.offlineArtistLabel) },
                    singleLine = true,
                    enabled = !isImporting,
                    shape = RoundedCornerShape(10.dp),
                    colors = textFieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("offline_artist_input"),
                )

                // Optional lyrics file picker + 1-tap auto-find + paste editor
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = strings.offlineLyricsLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = studio.textSecondary,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (onAutoFindLyrics != null) {
                            OutlinedButton(
                                onClick = {
                                    if (title.trim().length < 2) {
                                        errorMessage = strings.offlineAutoFindNeedTitle
                                        return@OutlinedButton
                                    }
                                    errorMessage = null
                                    autoFindInfo = null
                                    isFindingLyrics = true
                                    scope.launch {
                                        val found = onAutoFindLyrics(title, artist, audioDurationMs)
                                        if (found != null) {
                                            rawLrc = found.rawLrc
                                            lrcFileSelected = false
                                            val pct = if (found.matchPct > 0) " ${found.matchPct}%" else ""
                                            val syncTag = if (found.isSynced) "LRC" else strings.offlineBadgePlain
                                            autoFindInfo = "${strings.offlineAutoFindMatched}$pct • $syncTag • ${found.provider}"
                                        } else {
                                            errorMessage = strings.offlineAutoFindNotFound
                                        }
                                        isFindingLyrics = false
                                    }
                                },
                                enabled = !isImporting && !isFindingLyrics,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, studio.accent.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("offline_autofind_lrc_button"),
                            ) {
                                if (isFindingLyrics) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = studio.accentBright,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = studio.accentBright,
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = strings.fetchOnline,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = studio.accentBright,
                                    maxLines = 1,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { lyricsPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                            enabled = !isImporting && !isFindingLyrics,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, studio.border),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("offline_pick_lrc_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (lrcFileSelected) strings.offlineLrcImportedToast else strings.offlinePickLrc,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                    autoFindInfo?.let { info ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = studio.successBg,
                            border = BorderStroke(1.dp, studio.successText.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = info,
                                style = MaterialTheme.typography.labelSmall,
                                color = studio.successText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = rawLrc,
                    onValueChange = { rawLrc = it },
                    placeholder = { Text(strings.offlineLyricsOptionalHint, color = studio.textMuted) },
                    enabled = !isImporting,
                    shape = RoundedCornerShape(10.dp),
                    colors = textFieldColors,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .testTag("offline_lrc_input"),
                )

                errorMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = studio.warningBg,
                        border = BorderStroke(1.dp, studio.warningText.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = studio.warningText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isImporting,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, studio.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(strings.offlineCancel)
                    }
                    Button(
                        onClick = {
                            val uri = selectedAudioUri
                            if (uri == null) {
                                errorMessage = strings.offlineNeedAudioError
                                return@Button
                            }
                            errorMessage = null
                            onSave(uri, title, artist, rawLrc) { ok, err ->
                                if (ok) {
                                    onDismiss()
                                } else {
                                    errorMessage = err
                                }
                            }
                        },
                        enabled = !isImporting && !isInspecting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = studio.accent),
                        modifier = Modifier.weight(1.4f).testTag("offline_save_song_button"),
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = studio.onAccent,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.offlineImporting, color = studio.onAccent, maxLines = 1)
                        } else {
                            Text(strings.offlineSaveSong, color = studio.onAccent, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
