package com.ailecemberi.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.util.LruCache
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.MyDeviceState
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.protocol.BeaconCodec
import com.ailecemberi.app.ui.theme.AmberAccent
import com.ailecemberi.app.ui.theme.BrandObsidian
import com.ailecemberi.app.ui.theme.BrandPrimary
import com.ailecemberi.app.ui.theme.DangerRed
import com.ailecemberi.app.ui.theme.GlassBorder
import com.ailecemberi.app.ui.theme.GlassWhite
import com.ailecemberi.app.ui.theme.LiveEmerald
import com.ailecemberi.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_PX = 256.0

enum class MapTileLayer(val id: String, val servicePath: String, val labelUg: String) {
    STREET("street", "World_Street_Map", "خەرىتە"),
    SATELLITE("satellite", "World_Imagery", "سۈنئىي ھەمراھ")
}

private class MarkerHitStore {
    @Volatile
    var positions: List<Pair<FamilyPeer, Offset>> = emptyList()
}

/**
 * High-speed Memory + Disk ImageBitmap tile cache with parent-tile upscaling fallback.
 * Eliminates blank gray tiles during zoom/pan and avoids per-frame Bitmap allocations.
 */
object OfflineTileCache {
    private val memCache = object : LruCache<String, ImageBitmap>(180) {}
    private val inFlight = Collections.synchronizedSet(mutableSetOf<String>())
    private val fetchLimiter = Semaphore(10)

    @Volatile
    private var legacyCleared = false

    fun getMemoryTile(layer: MapTileLayer, z: Int, x: Int, y: Int): ImageBitmap? =
        memCache.get("${layer.id}/$z/$y/$x")

    fun isInFlight(layer: MapTileLayer, z: Int, x: Int, y: Int): Boolean =
        inFlight.contains("${layer.id}/$z/$y/$x")

    /**
     * Finds a cached parent tile (z-1 or z-2) to draw immediately while the crisp tile downloads.
     */
    fun getParentFallback(layer: MapTileLayer, z: Int, x: Int, y: Int): Triple<ImageBitmap, IntOffset, IntSize>? {
        for (delta in 1..2) {
            val pz = z - delta
            if (pz < 2) break
            val factor = 1 shl delta
            val px = x / factor
            val py = y / factor
            val parentBmp = memCache.get("${layer.id}/$pz/$py/$px") ?: continue
            val subX = x % factor
            val subY = y % factor
            val tileW = parentBmp.width / factor
            val tileH = parentBmp.height / factor
            return Triple(
                parentBmp,
                IntOffset(subX * tileW, subY * tileH),
                IntSize(tileW.coerceAtLeast(1), tileH.coerceAtLeast(1))
            )
        }
        return null
    }

    suspend fun loadTile(context: Context, layer: MapTileLayer, z: Int, x: Int, y: Int): ImageBitmap? {
        if (!legacyCleared) {
            legacyCleared = true
            runCatching { File(context.cacheDir, "osm_tiles").deleteRecursively() }
        }

        val key = "${layer.id}/$z/$y/$x"
        memCache.get(key)?.let { return it }
        if (!inFlight.add(key)) return null

        return try {
            withContext(Dispatchers.IO) {
                val diskFile = File(File(context.cacheDir, "esri_tiles_v1/${layer.id}/$z/$y"), "$x.jpg")
                if (diskFile.exists() && diskFile.length() > 300L) {
                    val bmp = BitmapFactory.decodeFile(diskFile.absolutePath)
                    if (bmp != null) {
                        val img = bmp.asImageBitmap()
                        memCache.put(key, img)
                        return@withContext img
                    }
                }
                fetchLimiter.withPermit {
                    val urlStr =
                        "https://server.arcgisonline.com/ArcGIS/rest/services/${layer.servicePath}/MapServer/tile/$z/$y/$x"
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4_500
                        readTimeout = 6_000
                        setRequestProperty("User-Agent", "AileCemberiAndroid/4.1")
                    }
                    try {
                        if (conn.responseCode == 200) {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) {
                                diskFile.parentFile?.mkdirs()
                                runCatching { diskFile.writeBytes(bytes) }
                                val img = bmp.asImageBitmap()
                                memCache.put(key, img)
                                return@withPermit img
                            }
                        }
                        null
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            inFlight.remove(key)
        }
    }
}

private fun latLngToWorldPx(lat: Double, lng: Double, zoom: Double): Pair<Double, Double> {
    val scale = TILE_PX * 2.0.pow(zoom)
    val clampedLat = lat.coerceIn(-85.0511, 85.0511)
    val latRad = Math.toRadians(clampedLat)
    val x = (lng + 180.0) / 360.0 * scale
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
    return x to y
}

private fun worldPxToLatLng(wx: Double, wy: Double, zoom: Double): Pair<Double, Double> {
    val scale = TILE_PX * 2.0.pow(zoom)
    val lng = wx / scale * 360.0 - 180.0
    val n = PI - 2.0 * PI * wy / scale
    val lat = Math.toDegrees(atan(sinh(n)))
    return lat.coerceIn(-85.0511, 85.0511) to ((lng + 540.0) % 360.0 - 180.0)
}

@Composable
fun NativeInteractiveMap(
    myState: MyDeviceState,
    peers: List<FamilyPeer>,
    selectedPeerId: String?,
    focusTarget: Triple<Double, Double, Long>?,
    onSelectPeer: (String?) -> Unit,
    onRequestGps: () -> Unit,
    controlsBottomPadding: Dp = 24.dp,
    mapVerticalBiasOffsetPx: Float = 0f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val locatedPeers = remember(peers) { peers.filter { it.hasLocation } }
    val selectedPeer = remember(locatedPeers, selectedPeerId) {
        locatedPeers.firstOrNull { it.id == selectedPeerId }
    }

    var activeLayer by remember { mutableStateOf(MapTileLayer.STREET) }
    var centerLat by remember {
        mutableDoubleStateOf(myState.lat ?: locatedPeers.firstOrNull()?.lat ?: 39.9255)
    }
    var centerLng by remember {
        mutableDoubleStateOf(myState.lng ?: locatedPeers.firstOrNull()?.lng ?: 32.8663)
    }
    var zoom by remember {
        mutableDoubleStateOf(if (myState.lat != null || locatedPeers.isNotEmpty()) 14.8 else 6.0)
    }
    var tileTick by remember { mutableIntStateOf(0) }
    var hasAutoCentered by remember { mutableStateOf(myState.lat != null) }
    var autoFollowSelected by remember { mutableStateOf(false) }
    var glideJob by remember { mutableStateOf<Job?>(null) }

    // Non-state hit store so pointerInput NEVER cancels or recomposes on draw!
    val hitStore = remember { MarkerHitStore() }

    // Pre-allocated Paints (zero GC pressure during pan/zoom!)
    val labelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = 27f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val badgeBgPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(226, 20, 27, 45)
            style = Paint.Style.FILL
        }
    }
    val avatarTextPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = 30f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    fun glideCameraTo(targetLat: Double, targetLng: Double, targetZoom: Double) {
        glideJob?.cancel()
        val startLat = centerLat
        val startLng = centerLng
        val startZoom = zoom
        glideJob = scope.launch {
            val steps = 14
            for (i in 1..steps) {
                val t = i / steps.toFloat()
                val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                centerLat = startLat + (targetLat - startLat) * eased
                centerLng = startLng + (targetLng - startLng) * eased
                zoom = startZoom + (targetZoom - startZoom) * eased
                delay(16L)
            }
            centerLat = targetLat
            centerLng = targetLng
            zoom = targetZoom
        }
    }

    LaunchedEffect(myState.lat, myState.lng) {
        if (!hasAutoCentered && selectedPeerId == null && myState.lat != null && myState.lng != null) {
            glideCameraTo(myState.lat, myState.lng, 15.2)
            hasAutoCentered = true
        }
    }

    LaunchedEffect(focusTarget) {
        if (focusTarget != null) {
            val targetZ = if (zoom < 14.8) 15.6 else zoom
            glideCameraTo(focusTarget.first, focusTarget.second, targetZ)
            autoFollowSelected = true
        }
    }

    LaunchedEffect(selectedPeer?.id, selectedPeer?.lat, selectedPeer?.lng, selectedPeer?.updatedAtMs) {
        if (autoFollowSelected && selectedPeer != null && selectedPeer.hasLocation) {
            val targetZ = if (zoom < 14.8) 15.6 else zoom
            glideCameraTo(selectedPeer.lat, selectedPeer.lng, targetZ)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFECF1F6))
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    glideJob?.cancel()
                    if (hypot(pan.x.toDouble(), pan.y.toDouble()) > 6.0) {
                        autoFollowSelected = false
                    }
                    val nextZoom = (zoom + ln(gestureZoom.toDouble()) / ln(2.0)).coerceIn(3.0, 18.0)
                    val (cx, cy) = latLngToWorldPx(centerLat, centerLng, nextZoom)
                    val (newLat, newLng) = worldPxToLatLng(cx - pan.x, cy - pan.y, nextZoom)
                    zoom = nextZoom
                    centerLat = newLat
                    centerLng = newLng
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        glideCameraTo(centerLat, centerLng, (zoom + 1.5).coerceAtMost(18.0))
                    },
                    onTap = { tap ->
                        val hit = hitStore.positions.minByOrNull { (_, pos) ->
                            hypot((tap.x - pos.x).toDouble(), (tap.y - pos.y).toDouble())
                        }
                        if (hit != null && hypot((tap.x - hit.second.x).toDouble(), (tap.y - hit.second.y).toDouble()) <= 82.0) {
                            autoFollowSelected = true
                            onSelectPeer(hit.first.id)
                        }
                    }
                )
            }
    ) {
        // LAYER 1: Static/Reactive Map Tile Canvas (ZERO infinite animations -> zero idle GPU/CPU cost!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tick = tileTick
            if (tick < 0) return@Canvas

            val intZoom = zoom.roundToInt().coerceIn(3, 18)
            val zoomScale = 2.0.pow(zoom - intZoom)
            val tileDrawSize = (TILE_PX * zoomScale).toFloat()
            val maxTileIndex = (1 shl intZoom)

            val (centerWorldX, centerWorldY) = latLngToWorldPx(centerLat, centerLng, zoom)
            val effectiveCenterY = size.height / 2.0 - mapVerticalBiasOffsetPx
            val topLeftWorldX = centerWorldX - size.width / 2.0
            val topLeftWorldY = centerWorldY - effectiveCenterY

            val minTileX = floor(topLeftWorldX / tileDrawSize).toInt()
            val maxTileX = ceil((topLeftWorldX + size.width) / tileDrawSize).toInt()
            val minTileY = floor(topLeftWorldY / tileDrawSize).toInt().coerceAtLeast(0)
            val maxTileY = ceil((topLeftWorldY + size.height) / tileDrawSize).toInt().coerceAtMost(maxTileIndex - 1)

            val layerNow = activeLayer
            for (ty in minTileY..maxTileY) {
                for (tx in minTileX..maxTileX) {
                    val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                    val screenX = (tx * tileDrawSize - topLeftWorldX).roundToInt()
                    val screenY = (ty * tileDrawSize - topLeftWorldY).roundToInt()
                    val drawDim = ceil(tileDrawSize).toInt() + 1

                    val img = OfflineTileCache.getMemoryTile(layerNow, intZoom, wrappedX, ty)
                    if (img != null) {
                        drawImage(
                            image = img,
                            dstOffset = IntOffset(screenX, screenY),
                            dstSize = IntSize(drawDim, drawDim)
                        )
                    } else {
                        // Draw instant cached parent quadrant while crisp tile streams in
                        val fallback = OfflineTileCache.getParentFallback(layerNow, intZoom, wrappedX, ty)
                        if (fallback != null) {
                            drawImage(
                                image = fallback.first,
                                srcOffset = fallback.second,
                                srcSize = fallback.third,
                                dstOffset = IntOffset(screenX, screenY),
                                dstSize = IntSize(drawDim, drawDim)
                            )
                        }
                        if (!OfflineTileCache.isInFlight(layerNow, intZoom, wrappedX, ty)) {
                            scope.launch {
                                val loaded = OfflineTileCache.loadTile(context, layerNow, intZoom, wrappedX, ty)
                                if (loaded != null) tileTick++
                            }
                        }
                    }
                }
            }
        }

        // LAYER 2: Zero-Idle-Cost Pin Overlay Canvas (0 FPS when idle; animates ONLY during active locate or SOS!)
        val isActivelyLocating = myState.locatingTargetId != null && myState.locatingStatusUg.isNotBlank()
        MapMarkersOverlay(
            myLat = myState.lat,
            myLng = myState.lng,
            locatedPeers = locatedPeers,
            selectedPeerId = selectedPeerId,
            isActivelyLocating = isActivelyLocating,
            centerLat = centerLat,
            centerLng = centerLng,
            zoom = zoom,
            mapVerticalBiasOffsetPx = mapVerticalBiasOffsetPx,
            hitStore = hitStore,
            labelPaint = labelPaint,
            badgeBgPaint = badgeBgPaint,
            avatarTextPaint = avatarTextPaint
        )

        // Subtle top gradient for contrast with floating buttons
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x280F172A), Color.Transparent)
                    )
                )
        )

        // Minimal Floating Map Buttons: ONLY Layer Toggle + My Location
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = controlsBottomPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = {
                    activeLayer = if (activeLayer == MapTileLayer.STREET) {
                        MapTileLayer.SATELLITE
                    } else {
                        MapTileLayer.STREET
                    }
                    tileTick++
                },
                shape = CircleShape,
                color = if (activeLayer == MapTileLayer.SATELLITE) BrandObsidian else GlassWhite,
                border = BorderStroke(1.dp, if (activeLayer == MapTileLayer.SATELLITE) Color.Transparent else GlassBorder),
                shadowElevation = 5.dp,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = activeLayer.labelUg,
                        tint = if (activeLayer == MapTileLayer.SATELLITE) Color.White else BrandObsidian,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Surface(
                onClick = {
                    autoFollowSelected = false
                    onRequestGps()
                    if (myState.lat != null && myState.lng != null) {
                        glideCameraTo(myState.lat, myState.lng, 15.6)
                    }
                },
                shape = CircleShape,
                color = GlassWhite,
                border = BorderStroke(1.dp, GlassBorder),
                shadowElevation = 5.dp,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "مېنىڭ ئورنۇم",
                        tint = BrandPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Tiny discreet attribution
        Surface(
            color = Color(0x90FFFFFF),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = controlsBottomPadding)
        ) {
            Text(
                text = "Esri",
                fontSize = 9.sp,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun MapMarkersOverlay(
    myLat: Double?,
    myLng: Double?,
    locatedPeers: List<FamilyPeer>,
    selectedPeerId: String?,
    isActivelyLocating: Boolean,
    centerLat: Double,
    centerLng: Double,
    zoom: Double,
    mapVerticalBiasOffsetPx: Float,
    hitStore: MarkerHitStore,
    labelPaint: Paint,
    badgeBgPaint: Paint,
    avatarTextPaint: Paint
) {
    val shouldAnimatePulse = isActivelyLocating || locatedPeers.any { it.sosActive }
    val pulseProgress = if (shouldAnimatePulse) {
        val infiniteTransition = rememberInfiniteTransition(label = "pinPulse")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseWave"
        ).value
    } else {
        -1f
    }

    val orderedPeers = remember(locatedPeers, selectedPeerId) {
        locatedPeers.sortedBy { if (it.id == selectedPeerId) 1 else 0 }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val (centerWorldX, centerWorldY) = latLngToWorldPx(centerLat, centerLng, zoom)
        val effectiveCenterY = size.height / 2.0 - mapVerticalBiasOffsetPx
        val topLeftWorldX = centerWorldX - size.width / 2.0
        val topLeftWorldY = centerWorldY - effectiveCenterY

        // Self blue dot (static calm halo when idle -> 0 GPU cost!)
        if (myLat != null && myLng != null) {
            val (wx, wy) = latLngToWorldPx(myLat, myLng, zoom)
            val sx = (wx - topLeftWorldX).toFloat()
            val sy = (wy - topLeftWorldY).toFloat()
            drawCircle(color = BrandPrimary.copy(alpha = 0.16f), radius = 34f, center = Offset(sx, sy))
            drawCircle(color = Color(0x280F172A), radius = 22f, center = Offset(sx, sy + 2.5f))
            drawCircle(color = Color.White, radius = 19f, center = Offset(sx, sy))
            drawCircle(color = BrandPrimary, radius = 13f, center = Offset(sx, sy))
        }

        val screenPts = ArrayList<Pair<FamilyPeer, Offset>>(orderedPeers.size)
        for (peer in orderedPeers) {
            val (wx, wy) = latLngToWorldPx(peer.lat, peer.lng, zoom)
            val sx = (wx - topLeftWorldX).toFloat()
            val sy = (wy - topLeftWorldY).toFloat()
            screenPts.add(peer to Offset(sx, sy))

            val isSelected = peer.id == selectedPeerId
            val pinColor = if (peer.sosActive) DangerRed else runCatching {
                Color(android.graphics.Color.parseColor(peer.avatarColorHex))
            }.getOrDefault(BrandPrimary)

            if (peer.sosActive && pulseProgress >= 0f) {
                drawCircle(
                    color = DangerRed.copy(alpha = (1f - pulseProgress) * 0.45f),
                    radius = 40f + pulseProgress * 58f,
                    center = Offset(sx, sy)
                )
            } else if (isSelected) {
                if (pulseProgress >= 0f) {
                    drawCircle(
                        color = pinColor.copy(alpha = (1f - pulseProgress) * 0.34f),
                        radius = 42f + pulseProgress * 50f,
                        center = Offset(sx, sy)
                    )
                } else {
                    drawCircle(
                        color = pinColor.copy(alpha = 0.18f),
                        radius = 50f,
                        center = Offset(sx, sy)
                    )
                }
            }

            val r = if (isSelected) 39f else 31f
            drawCircle(color = Color(0x2C0F172A), radius = r + 5.5f, center = Offset(sx, sy + 4f))
            drawCircle(color = Color.White, radius = r + 5f, center = Offset(sx, sy))
            drawCircle(color = pinColor, radius = r, center = Offset(sx, sy))

            val initials = BeaconCodec.getUyghurAvatarText(peer.displayName)
            drawContext.canvas.nativeCanvas.drawText(initials, sx, sy + 10.5f, avatarTextPaint)

            val dotColor = when {
                peer.sosActive -> DangerRed
                peer.isLiveOnline || peer.source == PeerSource.NEARBY_MESH -> LiveEmerald
                else -> AmberAccent
            }
            val dotCenter = Offset(sx + r * 0.72f, sy - r * 0.72f)
            drawCircle(color = Color.White, radius = 9.5f, center = dotCenter)
            drawCircle(color = dotColor, radius = 6.8f, center = dotCenter)

            val shortLabel = peer.displayName.split(" ").first().take(12)
            val textW = labelPaint.measureText(shortLabel)
            val pillTop = sy + r + 10f
            drawContext.canvas.nativeCanvas.drawRoundRect(
                sx - textW / 2f - 17f,
                pillTop,
                sx + textW / 2f + 17f,
                pillTop + 36f,
                18f,
                18f,
                badgeBgPaint
            )
            drawContext.canvas.nativeCanvas.drawText(shortLabel, sx, pillTop + 26f, labelPaint)
        }
        hitStore.positions = screenPts
    }
}
