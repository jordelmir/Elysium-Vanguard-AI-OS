package com.elysium.vanguard.xr.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.elysium.vanguard.xr.core.XrMediaItem
import com.elysium.vanguard.xr.stereo.XrStereoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Local-only SAF media inspector using Android MediaMetadataRetriever + MediaExtractor.
 * Never copies or modifies source media. Missing fields are labeled "No reportado".
 */
object XrMediaInspector {

    suspend fun inspect(context: Context, uri: Uri): XrMediaItem = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment ?: "video_local"
        var sizeBytes = 0L

        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.let { displayName = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
        }

        val containerMime = runCatching { resolver.getType(uri) }.getOrNull() ?: "No reportado"
        var width = 0
        var height = 0
        var durationMs = 0L
        var bitrateBps = 0L
        var rotation = 0
        var colorHint = "No reportado"

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val transfer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()
                colorHint = when (transfer) {
                    MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10 / PQ (ST2084)"
                    MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                    MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR (Rec.709/601)"
                    MediaFormat.COLOR_TRANSFER_LINEAR -> "Linear"
                    else -> "No reportado"
                }
            }
        } catch (_: Exception) {
            // Keep honest defaults; extractor may still succeed.
        } finally {
            runCatching { retriever.release() }
        }

        var videoMime = "No reportado"
        var audioMime = "No reportado"
        var audioTracks = 0
        var fps = 0f

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoMime == "No reportado") {
                    videoMime = mime
                    if (width == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                        width = format.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (height == 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                            .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
                    }
                } else if (mime.startsWith("audio/")) {
                    audioTracks++
                    if (audioMime == "No reportado") audioMime = mime
                }
            }
        } catch (_: Exception) {
            // Leave unavailable values marked honestly as "No reportado".
        } finally {
            runCatching { extractor.release() }
        }

        XrMediaItem(
            uriString = uri.toString(),
            displayName = displayName,
            containerMime = containerMime,
            videoMime = videoMime,
            audioMime = audioMime,
            widthPx = width,
            heightPx = height,
            durationMs = durationMs,
            bitrateBps = bitrateBps,
            frameRateFps = fps,
            audioTrackCount = audioTracks,
            colorTransferHint = colorHint,
            rotationDeg = rotation,
            sizeBytes = sizeBytes,
            addedAtEpochMs = System.currentTimeMillis(),
            detectedLayoutHint = XrStereoMath.guessLayoutFromFilename(displayName),
            isHintHeuristic = true,
        )
    }
}
