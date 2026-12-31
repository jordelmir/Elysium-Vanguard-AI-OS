package com.elysium369.meet.ui.screens.ride

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Streetview
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.elysium369.meet.ui.theme.MeetColors
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Pure helper functions for Uber-style visual pickup/dropoff confirmation:
 * - Free real satellite thumbnail via Esri World Imagery XYZ tile (z=18, zero API key)
 * - 1-tap Google Street View launch (`google.streetview:cbll=...` + web panorama fallback)
 * - Free open-source Mapillary street-level fallback
 * - Honest coordinate validation & driver profitability (`₡/km`) formatting
 */
object RidePlaceVisualHelper {
    const val DEFAULT_IMAGERY_ZOOM = 18

    fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (lat == 0.0 && lng == 0.0) return false
        return lat in -85.0511..85.0511 && lng in -180.0..180.0
    }

    /** Computes Web Mercator XYZ tile indices `(tileX, tileY)` for a real coordinate. */
    fun latLngToTileXY(lat: Double, lng: Double, zoom: Int = DEFAULT_IMAGERY_ZOOM): Pair<Int, Int> {
        val z = zoom.coerceIn(0, 19)
        val n = 1 shl z
        val safeLat = lat.coerceIn(-85.0511, 85.0511)
        val rad = safeLat * PI / 180.0
        val x = floor((lng + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val y = floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    /** Real free satellite image tile URL (Esri World Imagery, HTTP 200 JPEG, no API key). */
    fun worldImageryTileUrl(lat: Double, lng: Double, zoom: Int = DEFAULT_IMAGERY_ZOOM): String? {
        if (!isValidCoordinate(lat, lng)) return null
        val (x, y) = latLngToTileXY(lat, lng, zoom)
        return "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x"
    }

    fun streetViewAppUriString(lat: Double, lng: Double): String =
        String.format(Locale.US, "google.streetview:cbll=%.6f,%.6f", lat, lng)

    fun streetViewWebUrl(lat: Double, lng: Double): String =
        String.format(Locale.US, "https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=%.6f,%.6f", lat, lng)

    fun googleMapsPinUriString(lat: Double, lng: Double, label: String): String {
        val encoded = URLEncoder.encode(label.ifBlank { "Ubicación" }, "UTF-8")
        return String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lng, lat, lng, encoded)
    }

    fun mapillaryWebUrl(lat: Double, lng: Double, zoom: Int = 18): String =
        String.format(Locale.US, "https://www.mapillary.com/app/?lat=%.6f&lon=%.6f&z=%d", lat, lng, zoom)

    fun formatCoords(lat: Double, lng: Double): String =
        String.format(Locale.US, "%.5f, %.5f", lat, lng)

    /** Driver earnings efficiency metric (`₡/km`), strictly derived from real offer / real distance. */
    fun formatFarePerKm(priceOffer: Double, distanceKm: Double, currency: String): String? {
        if (!priceOffer.isFinite() || !distanceKm.isFinite()) return null
        if (priceOffer <= 0.0 || distanceKm < 0.1) return null
        val perKm = (priceOffer / distanceKm).toInt()
        return "$currency $perKm/km"
    }
}

fun openGoogleStreetView(context: Context, lat: Double, lng: Double) {
    if (!RidePlaceVisualHelper.isValidCoordinate(lat, lng)) {
        Toast.makeText(context, "Coordenadas GPS no disponibles para vista de calle.", Toast.LENGTH_SHORT).show()
        return
    }
    val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(RidePlaceVisualHelper.streetViewAppUriString(lat, lng))).apply {
        setPackage("com.google.android.apps.maps")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(RidePlaceVisualHelper.streetViewWebUrl(lat, lng))).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val fallbackGeo = Intent(Intent.ACTION_VIEW, Uri.parse(RidePlaceVisualHelper.googleMapsPinUriString(lat, lng, "Punto"))).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val opened = runCatching { context.startActivity(appIntent); true }.getOrDefault(false)
        || runCatching { context.startActivity(webIntent); true }.getOrDefault(false)
        || runCatching { context.startActivity(fallbackGeo); true }.getOrDefault(false)
    if (!opened) {
        Toast.makeText(context, "No se encontró Google Maps ni navegador para Street View.", Toast.LENGTH_LONG).show()
    }
}

fun openGoogleMapsPin(context: Context, lat: Double, lng: Double, label: String) {
    if (!RidePlaceVisualHelper.isValidCoordinate(lat, lng)) {
        Toast.makeText(context, "Coordenadas GPS no disponibles.", Toast.LENGTH_SHORT).show()
        return
    }
    val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse(RidePlaceVisualHelper.googleMapsPinUriString(lat, lng, label))).apply {
        setPackage("com.google.android.apps.maps")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val webIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(String.format(Locale.US, "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", lat, lng)),
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    val opened = runCatching { context.startActivity(geoIntent); true }.getOrDefault(false)
        || runCatching { context.startActivity(webIntent); true }.getOrDefault(false)
    if (!opened) {
        Toast.makeText(context, "No se pudo abrir Google Maps en este dispositivo.", Toast.LENGTH_SHORT).show()
    }
}

fun openMapillaryStreetLevel(context: Context, lat: Double, lng: Double) {
    if (!RidePlaceVisualHelper.isValidCoordinate(lat, lng)) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RidePlaceVisualHelper.mapillaryWebUrl(lat, lng))).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "No se encontró navegador para abrir Mapillary.", Toast.LENGTH_SHORT).show()
    }
}

fun copyTextToClipboard(context: Context, label: String, text: String, confirmation: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, confirmation, Toast.LENGTH_SHORT).show()
}

/**
 * Compact Uber-style visual confirmation card with real Esri satellite tile
 * + 1-tap Google Street View & Expand actions.
 */
@Composable
fun RidePlaceVisualPreviewCard(
    title: String,
    address: String,
    latitude: Double,
    longitude: Double,
    accentColor: Color = MeetColors.cyberCyan,
    onOpenWaze: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (!RidePlaceVisualHelper.isValidCoordinate(latitude, longitude)) return
    val context = LocalContext.current
    var showFullDialog by remember { mutableStateOf(false) }
    val tileUrl = remember(latitude, longitude) {
        RidePlaceVisualHelper.worldImageryTileUrl(latitude, longitude, zoom = 18)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { showFullDialog = true },
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF091322),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.40f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Real Esri World Imagery satellite thumbnail with centered pin reticle
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF102038))
                    .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (tileUrl != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(tileUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Vista satelital real de $title",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.25f))
                        .border(1.5.dp, accentColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
                Surface(
                    color = Color(0xBB000000),
                    shape = RoundedCornerShape(topStart = 5.dp),
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) {
                    Text(
                        "© Esri",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 7.sp,
                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.Streetview,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        "VISTA REAL DEL PUNTO",
                        color = accentColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                    )
                }
                Text(
                    text = address.ifBlank { RidePlaceVisualHelper.formatCoords(latitude, longitude) },
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { openGoogleStreetView(context, latitude, longitude) },
                        shape = RoundedCornerShape(8.dp),
                        color = accentColor.copy(alpha = 0.18f),
                        border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Streetview, null, tint = accentColor, modifier = Modifier.size(13.dp))
                            Text("Street View", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                    Surface(
                        onClick = { showFullDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF132238),
                        border = BorderStroke(0.8.dp, MeetColors.borderSubtle),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Default.OpenInFull, null, tint = MeetColors.textSecondary, modifier = Modifier.size(12.dp))
                            Text("Ampliar", color = MeetColors.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }

    if (showFullDialog) {
        RidePlaceVisualPreviewDialog(
            title = title,
            address = address,
            latitude = latitude,
            longitude = longitude,
            accentColor = accentColor,
            onOpenWaze = onOpenWaze,
            onDismiss = { showFullDialog = false },
        )
    }
}

/**
 * Expanded visual confirmation dialog showing satellite imagery, exact coordinates,
 * and 1-tap actions for Google Street View, Google Maps, Mapillary (open-source), and Waze.
 */
@Composable
fun RidePlaceVisualPreviewDialog(
    title: String,
    address: String,
    latitude: Double,
    longitude: Double,
    accentColor: Color = MeetColors.cyberCyan,
    onOpenWaze: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val valid = RidePlaceVisualHelper.isValidCoordinate(latitude, longitude)
    val tileUrl = remember(latitude, longitude) {
        RidePlaceVisualHelper.worldImageryTileUrl(latitude, longitude, zoom = 18)
    }
    val coordsText = remember(latitude, longitude) {
        RidePlaceVisualHelper.formatCoords(latitude, longitude)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF0A1424),
            border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.55f)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title.uppercase(Locale.US),
                            color = accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                        )
                        Text(
                            address.ifBlank { coordsText },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = MeetColors.textSecondary)
                    }
                }

                // High-zoom real satellite preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF102038))
                        .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (tileUrl != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(tileUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Imagen satelital del punto seleccionado",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text("Coordenadas no disponibles", color = MeetColors.textMuted, fontSize = 12.sp)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.72f to Color.Transparent,
                                    1f to Color(0xCC060C16),
                                )
                            )
                    )
                    if (valid) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.25f))
                                .border(2.dp, accentColor, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Place, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(coordsText, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("Satélite real · © Esri World Imagery", color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp)
                        }
                    }
                }

                // Primary CTA: Google Street View (no API key required!)
                Button(
                    onClick = { openGoogleStreetView(context, latitude, longitude) },
                    enabled = valid,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Default.Streetview, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("VER EN GOOGLE STREET VIEW", fontWeight = FontWeight.Black, fontSize = 12.sp)
                }

                // Secondary quick actions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { openGoogleMapsPin(context, latitude, longitude, address.ifBlank { title }) },
                        enabled = valid,
                        border = BorderStroke(1.dp, MeetColors.electricBlue),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Map, null, tint = MeetColors.electricBlue, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Maps", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { openMapillaryStreetLevel(context, latitude, longitude) },
                        enabled = valid,
                        border = BorderStroke(1.dp, MeetColors.neonGreen.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Public, null, tint = MeetColors.neonGreen, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mapillary", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { copyTextToClipboard(context, "Coordenadas", coordsText, "Coordenadas copiadas: $coordsText") },
                        enabled = valid,
                        border = BorderStroke(1.dp, MeetColors.borderSubtle),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.ContentCopy, null, tint = MeetColors.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copiar", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                if (onOpenWaze != null && valid) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenWaze()
                        },
                        border = BorderStroke(1.dp, Color(0xFF33CCFF)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Navigation, null, tint = Color(0xFF33CCFF), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("NAVEGAR CON WAZE", color = Color(0xFF33CCFF), fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
        }
    }
}
