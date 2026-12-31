package com.elysium.vanguard.recordshield.domain.model

import java.util.UUID

/**
 * Domain models for Elysium Record Shield.
 */

enum class CameraRole(val value: String, val badge: String, val displayLabel: String) {
    SINGLE("single", "SINGLE", "Cámara trasera"),
    REAR("rear", "REAR", "REAR · Trasera"),
    FRONT("front", "FRONT", "FRONT · Frontal");

    companion object {
        fun fromValue(raw: String?): CameraRole =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: SINGLE
    }
}

/** Represents a recording session (or one individual camera stream of a dual session). */
data class Recording(
    val id: String = UUID.randomUUID().toString(),
    val deviceId: String,
    val type: RecordingType,
    val status: RecordingStatus = RecordingStatus.RECORDING,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val totalChunks: Int = 0,
    val totalSizeBytes: Long = 0L,
    val cameraRole: CameraRole = CameraRole.SINGLE,
    val sessionId: String? = null,
    val description: String? = null,
)

/** Represents a single evidence media fragment (continuous dual file or 10s chunk). */
data class EvidenceChunk(
    val id: String = UUID.randomUUID().toString(),
    val recordingId: String,
    val chunkIndex: Int,
    val localPath: String,
    val storagePath: String? = null,
    val sizeBytes: Long,
    val durationMs: Int,
    val mimeType: String = "video/mp4",
    val sha256Hash: String,
    val uploadStatus: UploadStatus = UploadStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis()
)

enum class RecordingType(val value: String) {
    AUDIO("audio"),
    VIDEO("video")
}

enum class RecordingStatus(val value: String) {
    RECORDING("recording"),
    COMPLETED("completed"),
    INTERRUPTED("interrupted"),
    UPLOADING("uploading")
}

enum class UploadStatus {
    PENDING,
    UPLOADING,
    UPLOADED,
    FAILED
}
