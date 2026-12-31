package com.elysium.vanguard.recordshield.data.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.elysium.vanguard.recordshield.domain.model.EvidenceChunk
import com.elysium.vanguard.recordshield.domain.model.Recording
import com.elysium.vanguard.recordshield.domain.model.RecordingType
import com.elysium.vanguard.recordshield.util.SafeLog as Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-initiated evidence sharing via FileProvider (`recordshield_share` / `recordshield_recordings`).
 * Always stages real `.mp4`/`.m4a` files with explicit `front`/`rear` names and metadata text.
 */
@Singleton
class SharingManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "SharingManager"
        private const val SHARE_DIR = "recordshield_share"
    }

    /** Recursively collect real playable media files (never chunk subdirectories). */
    fun getRecordingFiles(recording: Recording): List<File> {
        val dir = File(context.filesDir, "recordings/${recording.id}")
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown()
            .filter {
                it.isFile &&
                    (it.extension.equals("mp4", true) || it.extension.equals("m4a", true)) &&
                    it.length() > 0L
            }
            .sortedBy { it.absolutePath }
            .toList()
    }

    fun shareChunk(
        chunk: EvidenceChunk,
        recording: Recording,
        mimeType: String = chunk.mimeType,
    ) {
        val file = File(chunk.localPath)
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(context, "El archivo local no está disponible.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val ext = file.extension.ifBlank { if (recording.type == RecordingType.AUDIO) "m4a" else "mp4" }
            val stagedName = LocalVideoExporter.buildExportFileName(recording, chunk.chunkIndex, 2, ext)
            val staged = stageForShare(file, stagedName)
            val uri = getFileUri(staged)
            val shareIntent = createShareIntent(uri, mimeType, recording, chunk)
            launchChooser(shareIntent, "Compartir ${recording.cameraRole.displayLabel}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share chunk", e)
            Toast.makeText(context, "No se pudo compartir: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun shareRecording(recording: Recording, chunks: List<EvidenceChunk> = emptyList()) {
        val mimeType = if (recording.type == RecordingType.AUDIO) "audio/mp4" else "video/mp4"
        val sourceEntries: List<Pair<File, EvidenceChunk?>> = if (chunks.isNotEmpty()) {
            chunks.sortedBy { it.chunkIndex }
                .map { File(it.localPath) to it }
                .filter { it.first.exists() && it.first.length() > 0L }
        } else {
            getRecordingFiles(recording).map { it to null }
        }

        if (sourceEntries.isEmpty()) {
            Log.w(TAG, "No local media files found for recording ${recording.id}")
            Toast.makeText(context, "No hay archivos locales para compartir en esta grabación.", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            clearOldStagedFiles()
            val uris = sourceEntries.mapIndexed { idx, (file, chunk) ->
                val ext = file.extension.ifBlank { if (recording.type == RecordingType.AUDIO) "m4a" else "mp4" }
                val stagedName = LocalVideoExporter.buildExportFileName(recording, idx, sourceEntries.size, ext)
                val staged = stageForShare(file, stagedName)
                getFileUri(staged) to chunk
            }
            val intent = if (uris.size == 1) {
                createShareIntent(uris[0].first, mimeType, recording, uris[0].second)
            } else {
                createMultipleShareIntent(uris.map { it.first }, mimeType, recording)
            }
            launchChooser(intent, "Compartir ${recording.cameraRole.displayLabel}")
            Log.i(TAG, "Sharing recording ${recording.id} (${recording.cameraRole.value}, ${uris.size} files)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share recording", e)
            Toast.makeText(context, "Error al compartir: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun hasLocalFiles(recording: Recording): Boolean = getRecordingFiles(recording).isNotEmpty()

    private fun stageForShare(source: File, targetName: String): File {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        val target = File(dir, targetName)
        source.copyTo(target, overwrite = true)
        return target
    }

    private fun clearOldStagedFiles() {
        val dir = File(context.cacheDir, SHARE_DIR)
        if (!dir.exists()) return
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) f.delete()
        }
    }

    private fun getFileUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun launchChooser(intent: Intent, title: String) {
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    private fun createShareIntent(
        uri: Uri,
        mimeType: String,
        recording: Recording,
        chunk: EvidenceChunk?,
    ): Intent {
        val meta = LocalVideoExporter.buildExportDescription(recording, chunk)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Elysium RecordShield — ${recording.cameraRole.displayLabel}")
            putExtra(Intent.EXTRA_TEXT, meta)
            clipData = ClipData.newRawUri(recording.cameraRole.displayLabel, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun createMultipleShareIntent(
        uris: List<Uri>,
        mimeType: String,
        recording: Recording,
    ): Intent {
        val meta = LocalVideoExporter.buildExportDescription(recording, null)
        val clip = ClipData.newRawUri(recording.cameraRole.displayLabel, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeType
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            putExtra(Intent.EXTRA_SUBJECT, "Elysium RecordShield — ${recording.cameraRole.displayLabel}")
            putExtra(Intent.EXTRA_TEXT, "$meta | archivos=${uris.size}")
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
