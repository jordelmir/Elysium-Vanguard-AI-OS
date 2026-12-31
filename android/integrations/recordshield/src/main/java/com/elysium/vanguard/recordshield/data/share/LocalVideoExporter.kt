package com.elysium.vanguard.recordshield.data.share

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.elysium.vanguard.recordshield.domain.model.CameraRole
import com.elysium.vanguard.recordshield.domain.model.EvidenceChunk
import com.elysium.vanguard.recordshield.domain.model.Recording
import com.elysium.vanguard.recordshield.domain.model.RecordingType
import com.elysium.vanguard.recordshield.util.SafeLog as Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LocalExportResult(
    val savedCount: Int,
    val totalCount: Int,
    val savedNames: List<String>,
    val folderLabel: String,
    val errorMessage: String? = null,
) {
    val isSuccess: Boolean get() = savedCount > 0 && savedCount == totalCount
    val isPartial: Boolean get() = savedCount > 0 && savedCount < totalCount
}

/**
 * Exports Record Shield videos/audio from private vault storage to the phone's
 * public gallery (`Movies/ElysiumRecordShield` or `Music/ElysiumRecordShield`)
 * using Scoped Storage / MediaStore (no broad storage permission on Android 10+).
 *
 * Every exported file includes explicit `front` / `rear` naming and metadata
 * (`TITLE`, `DISPLAY_NAME`, `DESCRIPTION`) plus optional sessionId & SHA-256.
 */
object LocalVideoExporter {
    private const val TAG = "LocalVideoExporter"
    private const val SUBDIR = "ElysiumRecordShield"

    fun buildExportFileName(recording: Recording, chunkIndex: Int, totalChunks: Int, extension: String): String {
        val roleTag = when (recording.cameraRole) {
            CameraRole.FRONT -> "FRONT"
            CameraRole.REAR -> "REAR"
            CameraRole.SINGLE -> if (recording.type == RecordingType.AUDIO) "AUDIO" else "REAR"
        }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(recording.startedAt))
        val sessionTag = recording.sessionId?.take(6)?.uppercase(Locale.US)?.let { "_S$it" } ?: ""
        val partTag = if (totalChunks > 1) "_part${String.format(Locale.US, "%02d", chunkIndex + 1)}" else ""
        return "Elysium_${roleTag}_${ts}${sessionTag}${partTag}.$extension"
    }

    fun buildExportDescription(recording: Recording, chunk: EvidenceChunk?): String {
        val camera = recording.cameraRole.value
        val hasAudio = when {
            recording.type == RecordingType.AUDIO -> "yes"
            recording.cameraRole == CameraRole.FRONT -> "no"
            else -> "yes"
        }
        val parts = mutableListOf(
            "camera=$camera",
            "role=${recording.cameraRole.displayLabel}",
            "audio=$hasAudio",
        )
        recording.sessionId?.let { parts.add("session=$it") }
        recording.description?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        chunk?.sha256Hash?.takeIf { it.isNotBlank() }?.let { parts.add("sha256=$it") }
        return parts.joinToString(" | ")
    }

    suspend fun exportRecordingToGallery(
        context: Context,
        recording: Recording,
        chunks: List<EvidenceChunk>,
    ): LocalExportResult = withContext(Dispatchers.IO) {
        val isAudio = recording.type == RecordingType.AUDIO
        val folderLabel = if (isAudio) "Music/$SUBDIR" else "Movies/$SUBDIR"

        val localEntries: List<Pair<File, EvidenceChunk?>> = if (chunks.isNotEmpty()) {
            chunks.sortedBy { it.chunkIndex }
                .map { File(it.localPath) to it }
                .filter { it.first.exists() && it.first.length() > 0L }
        } else {
            val dir = File(context.filesDir, "recordings/${recording.id}")
            if (!dir.exists()) emptyList()
            else dir.walkTopDown()
                .filter { it.isFile && (it.extension.equals("mp4", true) || it.extension.equals("m4a", true)) && it.length() > 0L }
                .sortedBy { it.absolutePath }
                .map { it to null }
                .toList()
        }

        if (localEntries.isEmpty()) {
            return@withContext LocalExportResult(
                savedCount = 0,
                totalCount = 0,
                savedNames = emptyList(),
                folderLabel = folderLabel,
                errorMessage = "No hay archivos locales disponibles para descargar (verifica si ya fueron subidos/eliminados).",
            )
        }

        val savedNames = mutableListOf<String>()
        var lastError: String? = null

        localEntries.forEachIndexed { idx, (file, chunk) ->
            val ext = file.extension.ifBlank { if (isAudio) "m4a" else "mp4" }
            val mime = chunk?.mimeType ?: if (isAudio) "audio/mp4" else "video/mp4"
            val displayName = buildExportFileName(recording, idx, localEntries.size, ext)
            val title = "Elysium RecordShield - ${recording.cameraRole.displayLabel}"
            val description = buildExportDescription(recording, chunk)

            val saved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                exportViaMediaStore(context, file, displayName, title, description, mime, isAudio)
            } else {
                exportLegacy(context, file, displayName, isAudio)
            }

            if (saved.isSuccess) {
                savedNames.add(displayName)
                Log.i(TAG, "Exported to $folderLabel/$displayName")
            } else {
                lastError = saved.exceptionOrNull()?.message ?: "Error al guardar $displayName"
                Log.e(TAG, "Export failed for $displayName: $lastError")
            }
        }

        LocalExportResult(
            savedCount = savedNames.size,
            totalCount = localEntries.size,
            savedNames = savedNames,
            folderLabel = folderLabel,
            errorMessage = if (savedNames.size < localEntries.size) lastError else null,
        )
    }

    private fun exportViaMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        title: String,
        description: String,
        mimeType: String,
        isAudio: Boolean,
    ): Result<Uri> = runCatching {
        val resolver = context.contentResolver
        val collection = if (isAudio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relPath = if (isAudio) {
            "${Environment.DIRECTORY_MUSIC}/$SUBDIR"
        } else {
            "${Environment.DIRECTORY_MOVIES}/$SUBDIR"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.TITLE, title)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (!isAudio) {
                put(MediaStore.Video.Media.DESCRIPTION, description)
            }
        }
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("MediaStore no pudo crear el archivo de destino.")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                out.flush()
            } ?: throw IllegalStateException("No se pudo abrir el flujo de escritura.")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun exportLegacy(
        context: Context,
        sourceFile: File,
        displayName: String,
        isAudio: Boolean,
    ): Result<File> = runCatching {
        val base = Environment.getExternalStoragePublicDirectory(
            if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        )
        val outDir = File(base, SUBDIR).apply { mkdirs() }
        val target = File(outDir, displayName)
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(target).use { out ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(target.absolutePath),
            arrayOf(if (isAudio) "audio/mp4" else "video/mp4"),
            null,
        )
        target
    }
}
