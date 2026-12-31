package com.elysium.vanguard.recordshield

import com.elysium.vanguard.recordshield.data.share.LocalVideoExporter
import com.elysium.vanguard.recordshield.domain.model.CameraRole
import com.elysium.vanguard.recordshield.domain.model.EvidenceChunk
import com.elysium.vanguard.recordshield.domain.model.Recording
import com.elysium.vanguard.recordshield.domain.model.RecordingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVideoExporterTest {

    @Test
    fun `camera role parsing defaults safely`() {
        assertEquals(CameraRole.REAR, CameraRole.fromValue("rear"))
        assertEquals(CameraRole.FRONT, CameraRole.fromValue("FRONT"))
        assertEquals(CameraRole.SINGLE, CameraRole.fromValue("single"))
        assertEquals(CameraRole.SINGLE, CameraRole.fromValue(null))
        assertEquals(CameraRole.SINGLE, CameraRole.fromValue("unexpected"))
    }

    @Test
    fun `export file name and description clearly label front vs rear and session`() {
        val rearRec = Recording(
            id = "rec-rear",
            deviceId = "dev-1",
            type = RecordingType.VIDEO,
            startedAt = 1_767_140_000_000L,
            cameraRole = CameraRole.REAR,
            sessionId = "abcdef12-3456-7890",
            description = "Dual rear stream",
        )
        val frontRec = rearRec.copy(
            id = "rec-front",
            cameraRole = CameraRole.FRONT,
            description = "Dual front stream",
        )
        val chunk = EvidenceChunk(
            recordingId = rearRec.id,
            chunkIndex = 0,
            localPath = "/tmp/rear.mp4",
            sizeBytes = 1024L,
            durationMs = 5000,
            sha256Hash = "deadbeef0123",
        )

        val rearName = LocalVideoExporter.buildExportFileName(rearRec, 0, 1, "mp4")
        val frontName = LocalVideoExporter.buildExportFileName(frontRec, 0, 1, "mp4")
        assertTrue(rearName.contains("REAR"))
        assertTrue(rearName.contains("_SABCDEF"))
        assertTrue(rearName.endsWith(".mp4"))
        assertTrue(frontName.contains("FRONT"))
        assertTrue(frontName.contains("_SABCDEF"))

        val rearDesc = LocalVideoExporter.buildExportDescription(rearRec, chunk)
        val frontDesc = LocalVideoExporter.buildExportDescription(frontRec, null)
        assertTrue(rearDesc.contains("camera=rear"))
        assertTrue(rearDesc.contains("audio=yes"))
        assertTrue(rearDesc.contains("session=abcdef12-3456-7890"))
        assertTrue(rearDesc.contains("sha256=deadbeef0123"))
        assertTrue(frontDesc.contains("camera=front"))
        assertTrue(frontDesc.contains("audio=no"))
    }
}
