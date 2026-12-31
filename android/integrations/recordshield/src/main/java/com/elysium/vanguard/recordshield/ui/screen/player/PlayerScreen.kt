package com.elysium.vanguard.recordshield.ui.screen.player

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.elysium.vanguard.recordshield.domain.model.CameraRole
import com.elysium.vanguard.recordshield.domain.model.EvidenceChunk
import com.elysium.vanguard.recordshield.domain.model.Recording
import com.elysium.vanguard.recordshield.ui.theme.*
import java.io.File
import java.util.Locale

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerScreen(
    recordingId: String,
    recording: Recording? = null,
    chunks: List<EvidenceChunk>,
    onBackClick: () -> Unit,
    onDownloadClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current

    val mediaItems = remember(chunks) {
        chunks
            .filter { File(it.localPath).exists() && File(it.localPath).length() > 0L }
            .sortedBy { it.chunkIndex }
            .map { chunk -> MediaItem.fromUri(Uri.fromFile(File(chunk.localPath))) }
    }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    LaunchedEffect(mediaItems) {
        player.setMediaItems(mediaItems)
        player.prepare()
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
    ) {
        PlayerTopBar(
            recording = recording,
            chunkCount = chunks.size,
            onBackClick = onBackClick,
            onDownloadClick = onDownloadClick,
            onShareClick = onShareClick,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(DeepBlack)
        ) {
            if (mediaItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No se encontró archivo local para reproducir.",
                        color = TextTertiary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (chunks.size > 1) {
            ChunkTimeline(
                chunks = chunks,
                onChunkClick = { index -> player.seekTo(index, 0L) }
            )
        }

        RecordingInfoBar(recording = recording, chunks = chunks)
    }
}

@Composable
fun PlayerTopBar(
    recording: Recording?,
    chunkCount: Int,
    onBackClick: () -> Unit,
    onDownloadClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
) {
    val roleColor = when (recording?.cameraRole) {
        CameraRole.FRONT -> MatrixGreen
        CameraRole.REAR -> ElectricBlue
        else -> ElectricBlue
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(
            onClick = onBackClick,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(GlassSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = TextPrimary)
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = recording?.cameraRole?.displayLabel ?: "EVIDENCE PLAYBACK",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Black,
                    color = roleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                recording?.sessionId?.let { sid ->
                    Surface(
                        color = roleColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(0.6.dp, roleColor.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            "S${sid.take(6).uppercase(Locale.US)}",
                            color = roleColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = recording?.description ?: "$chunkCount fragmento(s) local(es)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (onDownloadClick != null) {
            IconButton(
                onClick = onDownloadClick,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MatrixGreen.copy(alpha = 0.16f))
                    .border(1.dp, MatrixGreen.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            ) {
                Icon(Icons.Default.Download, contentDescription = "Descargar al teléfono", tint = MatrixGreen)
            }
        }
        if (onShareClick != null) {
            IconButton(
                onClick = onShareClick,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(ElectricBlue.copy(alpha = 0.16f))
                    .border(1.dp, ElectricBlue.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            ) {
                Icon(Icons.Default.Share, contentDescription = "Compartir", tint = ElectricBlue)
            }
        }
    }
}

@Composable
fun ChunkTimeline(
    chunks: List<EvidenceChunk>,
    onChunkClick: (Int) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(chunks.sortedBy { it.chunkIndex }) { index, chunk ->
            ChunkTimelineItem(chunk = chunk, index = index, onClick = { onChunkClick(index) })
        }
    }
}

@Composable
fun ChunkTimelineItem(
    chunk: EvidenceChunk,
    index: Int,
    onClick: () -> Unit
) {
    val statusColor = when (chunk.uploadStatus.name) {
        "UPLOADED" -> SuccessGreen
        "UPLOADING" -> ElectricBlue
        "FAILED" -> RecordingRed
        else -> WarningAmber
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 56.dp, height = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(CardSurface)
            .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = "#${index + 1}", style = MaterialTheme.typography.labelSmall, color = TextPrimary, fontWeight = FontWeight.Bold)
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(statusColor))
        }
    }
}

@Composable
fun RecordingInfoBar(recording: Recording?, chunks: List<EvidenceChunk>) {
    val totalSize = chunks.sumOf { it.sizeBytes }
    val formatSize = when {
        totalSize < 1024 -> "${totalSize}B"
        totalSize < 1024 * 1024 -> "${totalSize / 1024}KB"
        else -> String.format(Locale.US, "%.1fMB", totalSize / (1024.0 * 1024.0))
    }
    val hashPreview = chunks.firstOrNull()?.sha256Hash?.take(10)?.uppercase(Locale.US) ?: "N/D"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .background(CardSurface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            InfoItem(label = "CÁMARA", value = recording?.cameraRole?.badge ?: "SINGLE")
            InfoItem(label = "TAMAÑO", value = formatSize)
            InfoItem(label = "SHA-256", value = hashPreview)
        }
    }
}

@Composable
fun InfoItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextTertiary, letterSpacing = 1.sp)
        Text(text = value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MatrixGreen)
    }
}
