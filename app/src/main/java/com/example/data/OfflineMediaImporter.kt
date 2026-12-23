package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class AudioMetadataPreview(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val hasEmbeddedArt: Boolean,
)

sealed class ImportResult<out T> {
    data class Success<T>(val data: T) : ImportResult<T>()
    data class Error(val messageId: String, val messageEn: String) : ImportResult<Nothing>()
}

/**
 * Zero-permission Storage Access Framework (SAF) importer for offline audio & LRC lyric files.
 * Copies audio into app-private storage so playback stays 100% instant, reliable, and offline
 * even if the user moves or deletes the original file.
 */
object OfflineMediaImporter {

    private const val MAX_AUDIO_BYTES = 85L * 1024L * 1024L // 85 MB per track safety cap
    private const val MAX_LYRICS_BYTES = 1024L * 1024L // 1 MB max text/LRC file
    private const val MAX_ART_PX = 256

    fun buildSongKey(artist: String, title: String): String =
        "${artist.trim().replace(Regex("\\s+"), " ").lowercase()}|${title.trim().replace(Regex("\\s+"), " ").lowercase()}"

    suspend fun inspectAudioUri(context: Context, uri: Uri): ImportResult<AudioMetadataPreview> =
        withContext(Dispatchers.IO) {
            val fileName = queryDisplayName(context, uri)
            val fileSize = queryFileSize(context, uri)
            if (fileSize > MAX_AUDIO_BYTES) {
                return@withContext ImportResult.Error(
                    messageId = "Ukuran file audio terlalu besar (maks. 85 MB).",
                    messageEn = "Audio file is too large (max 85 MB).",
                )
            }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                val metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val hasArt = retriever.embeddedPicture != null

                val fallbackTitle = fileName
                    ?.substringBeforeLast('.')
                    ?.replace('_', ' ')
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "Lagu Offline"

                ImportResult.Success(
                    AudioMetadataPreview(
                        title = metaTitle?.takeIf { it.isNotEmpty() } ?: fallbackTitle,
                        artist = metaArtist?.takeIf { it.isNotEmpty() } ?: "Offline",
                        durationMs = durationMs.coerceAtLeast(0L),
                        fileSizeBytes = fileSize,
                        hasEmbeddedArt = hasArt,
                    ),
                )
            } catch (_: Exception) {
                ImportResult.Error(
                    messageId = "File audio tidak dapat dibaca. Gunakan format MP3, M4A, WAV, FLAC, atau OGG.",
                    messageEn = "Cannot read audio file. Please choose MP3, M4A, WAV, FLAC, or OGG.",
                )
            } finally {
                runCatching { retriever.release() }
            }
        }

    suspend fun readLyricsFile(context: Context, uri: Uri): ImportResult<String> =
        withContext(Dispatchers.IO) {
            val size = queryFileSize(context, uri)
            if (size > MAX_LYRICS_BYTES) {
                return@withContext ImportResult.Error(
                    messageId = "File lirik terlalu besar (maks. 1 MB).",
                    messageEn = "Lyrics file is too large (max 1 MB).",
                )
            }
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes()
                } ?: return@withContext ImportResult.Error(
                    messageId = "Gagal membuka file lirik.",
                    messageEn = "Failed to open lyrics file.",
                )
                if (bytes.size > MAX_LYRICS_BYTES) {
                    return@withContext ImportResult.Error(
                        messageId = "File lirik terlalu besar (maks. 1 MB).",
                        messageEn = "Lyrics file is too large (max 1 MB).",
                    )
                }
                val text = bytes.toString(Charsets.UTF_8)
                    .removePrefix("\uFEFF")
                    .replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .trim()
                if (text.isEmpty()) {
                    return@withContext ImportResult.Error(
                        messageId = "File lirik kosong.",
                        messageEn = "Lyrics file is empty.",
                    )
                }
                ImportResult.Success(text)
            } catch (_: Exception) {
                ImportResult.Error(
                    messageId = "Gagal membaca file lirik (.lrc / .txt).",
                    messageEn = "Failed to read lyrics file (.lrc / .txt).",
                )
            }
        }

    suspend fun importAudioTrack(
        context: Context,
        audioUri: Uri,
        title: String,
        artist: String,
        rawLrc: String,
    ): ImportResult<OfflineTrackEntity> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifEmpty { "Lagu Offline" }
        val cleanArtist = artist.trim().ifEmpty { "Offline" }
        val id = UUID.randomUUID().toString()

        val audioDir = File(context.filesDir, "offline_audio").apply { mkdirs() }
        val artDir = File(context.filesDir, "offline_art").apply { mkdirs() }
        val ext = resolveExtension(context, audioUri)
        val audioFile = File(audioDir, "$id.$ext")

        try {
            var totalBytes = 0L
            val opened = context.contentResolver.openInputStream(audioUri)?.use { input ->
                FileOutputStream(audioFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_AUDIO_BYTES) {
                            throw IllegalStateException("FILE_TOO_LARGE")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
                true
            } ?: false

            if (!opened || totalBytes == 0L) {
                audioFile.delete()
                return@withContext ImportResult.Error(
                    messageId = "Gagal menyalin file audio ke penyimpanan offline.",
                    messageEn = "Failed to copy audio file for offline playback.",
                )
            }

            var durationMs = 0L
            var savedArtPath: String? = null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(audioFile.absolutePath)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    savedArtPath = saveScaledArtwork(artBytes, File(artDir, "$id.jpg"))
                }
            } catch (_: Exception) {
                audioFile.delete()
                return@withContext ImportResult.Error(
                    messageId = "Format audio tidak didukung. Gunakan MP3, M4A, WAV, FLAC, atau OGG.",
                    messageEn = "Unsupported audio format. Use MP3, M4A, WAV, FLAC, or OGG.",
                )
            } finally {
                runCatching { retriever.release() }
            }

            val cleanLrc = rawLrc.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
            ImportResult.Success(
                OfflineTrackEntity(
                    id = id,
                    songKey = buildSongKey(cleanArtist, cleanTitle),
                    title = cleanTitle,
                    artist = cleanArtist,
                    audioPath = audioFile.absolutePath,
                    artPath = savedArtPath,
                    durationMs = durationMs.coerceAtLeast(1_000L),
                    rawLrc = cleanLrc,
                ),
            )
        } catch (e: IllegalStateException) {
            audioFile.delete()
            if (e.message == "FILE_TOO_LARGE") {
                ImportResult.Error(
                    messageId = "Ukuran file audio terlalu besar (maks. 85 MB).",
                    messageEn = "Audio file is too large (max 85 MB).",
                )
            } else {
                ImportResult.Error(
                    messageId = "Gagal mengimpor lagu offline.",
                    messageEn = "Failed to import offline song.",
                )
            }
        } catch (_: Exception) {
            audioFile.delete()
            ImportResult.Error(
                messageId = "Gagal mengimpor lagu offline.",
                messageEn = "Failed to import offline song.",
            )
        }
    }

    fun loadArtBitmap(artPath: String?): Bitmap? {
        if (artPath.isNullOrBlank()) return null
        val file = File(artPath)
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeFile(artPath, opts) }.getOrNull()
    }

    fun deleteTrackFiles(track: OfflineTrackEntity) {
        runCatching { File(track.audioPath).takeIf { it.exists() }?.delete() }
        track.artPath?.let { p -> runCatching { File(p).takeIf { it.exists() }?.delete() } }
    }

    private fun saveScaledArtwork(rawBytes: ByteArray, dest: File): String? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            var sample = 1
            val maxDim = max(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > MAX_ART_PX * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
            val scale = MAX_ART_PX.toFloat() / max(bmp.width, bmp.height).coerceAtLeast(1)
            val finalBmp = if (scale < 1f) {
                val tw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
                val th = (bmp.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, tw, th, true).also {
                    if (it !== bmp) bmp.recycle()
                }
            } else {
                bmp
            }
            FileOutputStream(dest).use { out ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            finalBmp.recycle()
            dest.absolutePath
        }.getOrNull()
    }

    private fun resolveExtension(context: Context, uri: Uri): String {
        val fromName = queryDisplayName(context, uri)?.substringAfterLast('.', "")?.lowercase()
        if (!fromName.isNullOrBlank() && fromName.length in 2..5 && fromName.all { it.isLetterOrDigit() }) {
            return fromName
        }
        val mime = context.contentResolver.getType(uri)
        val fromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.lowercase()
        return fromMime?.takeIf { it.isNotBlank() } ?: "mp3"
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
}
