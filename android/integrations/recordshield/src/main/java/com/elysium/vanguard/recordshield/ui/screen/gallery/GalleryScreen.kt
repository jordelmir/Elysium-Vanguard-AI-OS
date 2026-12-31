package com.elysium.vanguard.recordshield.ui.screen.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.elysium.vanguard.recordshield.domain.model.CameraRole
import com.elysium.vanguard.recordshield.domain.model.Recording
import com.elysium.vanguard.recordshield.domain.model.RecordingStatus
import com.elysium.vanguard.recordshield.domain.model.RecordingType
import com.elysium.vanguard.recordshield.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    recordings: List<Recording>,
    onRecordingClick: (Recording) -> Unit,
    onBackClick: () -> Unit,
    onDeleteRecording: (Recording) -> Unit,
    onShareRecording: ((Recording) -> Unit)? = null,
    onDownloadRecording: ((Recording) -> Unit)? = null,
) {
    val configuration = LocalConfiguration.current
    val isLargeScreen = configuration.screenWidthDp > 600

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        GalleryTopBar(
            recordingCount = recordings.size,
            onBackClick = onBackClick
        )

        if (recordings.isEmpty()) {
            EmptyGalleryState()
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (isLargeScreen) 2 else 1),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items = recordings, key = { it.id }) { recording ->
                    RecordingCard(
                        recording = recording,
                        isLargeScreen = isLargeScreen,
                        onClick = { onRecordingClick(recording) },
                        onDelete = { onDeleteRecording(recording) },
                        onShare = onShareRecording?.let { share -> { share(recording) } },
                        onDownload = onDownloadRecording?.let { dl -> { dl(recording) } },
                    )
                }
            }
        }
    }
}

@Composable
fun GalleryTopBar(recordingCount: Int, onBackClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBackClick,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(GlassSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Volver",
                tint = TextPrimary
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "EVIDENCE VAULT",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                letterSpacing = 2.sp
            )
            Text(
                text = "$recordingCount grabación${if (recordingCount != 1) "es" else ""} guardada${if (recordingCount != 1) "s" else ""} localmente",
                style = MaterialTheme.typography.labelSmall,
                color = MatrixGreen,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
fun RecordingCard(
    recording: Recording,
    isLargeScreen: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onShare: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
) {
    val isVideo = recording.type == RecordingType.VIDEO
    val roleColor = when (recording.cameraRole) {
        CameraRole.FRONT -> MatrixGreen
        CameraRole.REAR -> ElectricBlue
        CameraRole.SINGLE -> if (isVideo) ElectricBlue else DeepPurple
    }
    val typeIcon = when {
        !isVideo -> Icons.Default.Mic
        recording.cameraRole == CameraRole.FRONT -> Icons.Default.CameraFront
        else -> Icons.Default.Videocam
    }
    val roleBadge = when {
        !isVideo -> "AUDIO"
        recording.cameraRole == CameraRole.FRONT -> "FRONT · FRONTAL"
        recording.cameraRole == CameraRole.REAR -> "REAR · TRASERA"
        else -> "VIDEO · REAR"
    }

    val statusColor = when (recording.status) {
        RecordingStatus.COMPLETED -> SuccessGreen
        RecordingStatus.RECORDING -> RecordingRed
        RecordingStatus.INTERRUPTED -> WarningAmber
        RecordingStatus.UPLOADING -> ElectricBlue
    }

    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()) }
    val duration = recording.endedAt?.let {
        val totalSec = ((it - recording.startedAt) / 1000).coerceAtLeast(0L)
        "${totalSec / 60}m ${totalSec % 60}s"
    } ?: "Grabando..."

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(CardSurface, CardSurface.copy(alpha = 0.85f))))
            .border(1.dp, roleColor.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(if (isLargeScreen) 18.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (isLargeScreen) 50.dp else 44.dp)
                    .drawBehind {
                        drawCircle(color = roleColor.copy(alpha = 0.14f), radius = size.minDimension / 2 + 6f)
                    }
                    .clip(CircleShape)
                    .background(roleColor.copy(alpha = 0.12f))
                    .border(1.dp, roleColor.copy(alpha = 0.4f), CircleShape)
            ) {
                Icon(
                    imageVector = typeIcon,
                    contentDescription = null,
                    tint = roleColor,
                    modifier = Modifier.size(if (isLargeScreen) 24.dp else 20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = roleColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(0.8.dp, roleColor.copy(alpha = 0.65f)),
                    ) {
                        Text(
                            text = roleBadge,
                            color = roleColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.7.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    recording.sessionId?.let { sid ->
                        Text(
                            text = "Sesión ${sid.take(6).uppercase(Locale.US)}",
                            color = TextTertiary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                }

                Text(
                    text = dateFormat.format(Date(recording.startedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )

                recording.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatChip(Icons.Default.Timer, duration, TextSecondary)
                    StatChip(Icons.Default.Layers, "${recording.totalChunks} arch.", TextSecondary)
                    StatChip(Icons.Default.Storage, formatBytes(recording.totalSizeBytes), TextSecondary)
                }
            }
        }

        // Dedicated action row: Download to phone gallery + Share + Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDownload != null) {
                OutlinedButton(
                    onClick = onDownload,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MatrixGreen.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = MatrixGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("GUARDAR EN TEL.", color = MatrixGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            if (onShare != null) {
                OutlinedButton(
                    onClick = onShare,
                    border = androidx.compose.foundation.BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("COMPARTIR", color = ElectricBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x22FF5252))
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = TextTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun StatChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    color: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
fun EmptyGalleryState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Shield, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(64.dp))
            Spacer(modifier = Modifier.height(16.dp))
            Text("SIN GRABACIONES AÚN", style = MaterialTheme.typography.titleMedium, color = TextTertiary, letterSpacing = 2.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Text("Inicia una grabación simple o dual (REAR + FRONT)", style = MaterialTheme.typography.bodyMedium, color = TextTertiary)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    bytes < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.1fGB", bytes / (1024.0 * 1024.0 * 1024.0))
}
