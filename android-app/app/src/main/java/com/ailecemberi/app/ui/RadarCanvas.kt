package com.ailecemberi.app.ui

import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.hardware.CompassSensor
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.MyDeviceState
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.protocol.BeaconCodec
import com.ailecemberi.app.ui.theme.DangerRed
import com.ailecemberi.app.ui.theme.RadarDeepBg
import com.ailecemberi.app.ui.theme.RadarEmerald
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val RANGES = listOf(250.0, 1000.0, 5000.0, 25000.0)

@Composable
fun OfflineRadarPanel(
    myState: MyDeviceState,
    peers: List<FamilyPeer>,
    selectedPeerId: String?,
    onSelectPeer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val sensor = CompassSensor(context)
        sensor.start()
        onDispose { sensor.stop() }
    }

    val compassHeading by AppStateRepository.compassHeading.collectAsStateWithLifecycle()
    val compassAvailable by AppStateRepository.compassAvailable.collectAsStateWithLifecycle()

    var rangeMeters by remember { mutableDoubleStateOf(1000.0) }
    var rotateWithCompass by remember { mutableStateOf(true) }

    val locatedPeers = remember(peers) { peers.filter { it.hasLocation } }
    val originLat = myState.lat ?: locatedPeers.firstOrNull()?.lat
    val originLng = myState.lng ?: locatedPeers.firstOrNull()?.lng
    val heading = if (rotateWithCompass && compassAvailable) compassHeading else 0f

    val selectedPeer = remember(locatedPeers, selectedPeerId) {
        locatedPeers.firstOrNull { it.id == selectedPeerId } ?: locatedPeers.firstOrNull()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "radarSweep")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepAngle"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E2930), RadarDeepBg)
                ),
                shape = RoundedCornerShape(28.dp)
            )
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "تورسىز كومپاس رادارى",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (compassAvailable && rotateWithCompass) {
                        "جانلىق كومپاس · ${compassHeading.roundToInt()}°"
                    } else {
                        "شىمال ئۈستىدە"
                    },
                    color = RadarEmerald.copy(alpha = 0.85f),
                    fontSize = 11.sp
                )
            }

            if (compassAvailable) {
                Surface(
                    onClick = { rotateWithCompass = !rotateWithCompass },
                    color = if (rotateWithCompass) RadarEmerald.copy(alpha = 0.20f) else Color(0x18FFFFFF),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (rotateWithCompass) "جانلىق" else "مۇقىم",
                        color = if (rotateWithCompass) RadarEmerald else Color(0xCCFFFFFF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        var plottedPoints by remember { mutableStateOf<List<Pair<FamilyPeer, Offset>>>(emptyList()) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .pointerInput(plottedPoints) {
                    detectTapGestures { tapOffset ->
                        val hit = plottedPoints.minByOrNull { (_, pt) ->
                            hypot((tapOffset.x - pt.x).toDouble(), (tapOffset.y - pt.y).toDouble())
                        }
                        if (hit != null) {
                            val distPx = hypot(
                                (tapOffset.x - hit.second.x).toDouble(),
                                (tapOffset.y - hit.second.y).toDouble()
                            )
                            if (distPx <= 74.0) {
                                onSelectPeer(hit.first.id)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = min(cx, cy) * 0.82f
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 10f))

                // Soft glowing backdrop disc
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(RadarEmerald.copy(alpha = 0.14f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = radius
                    ),
                    radius = radius,
                    center = Offset(cx, cy)
                )

                // Animated subtle radar sweep line
                val sweepRad = Math.toRadians(sweepAngle.toDouble() - 90.0)
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(RadarEmerald.copy(alpha = 0.08f), RadarEmerald.copy(alpha = 0.55f)),
                        start = Offset(cx, cy),
                        end = Offset(
                            cx + (cos(sweepRad) * radius).toFloat(),
                            cy + (sin(sweepRad) * radius).toFloat()
                        )
                    ),
                    start = Offset(cx, cy),
                    end = Offset(
                        cx + (cos(sweepRad) * radius).toFloat(),
                        cy + (sin(sweepRad) * radius).toFloat()
                    ),
                    strokeWidth = 3f
                )

                // Concentric precision rings
                drawCircle(
                    color = RadarEmerald.copy(alpha = 0.42f),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2f)
                )
                drawCircle(
                    color = RadarEmerald.copy(alpha = 0.24f),
                    radius = radius * 0.66f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.6f, pathEffect = dash)
                )
                drawCircle(
                    color = RadarEmerald.copy(alpha = 0.18f),
                    radius = radius * 0.33f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.6f, pathEffect = dash)
                )

                // Crosshairs
                drawLine(
                    color = RadarEmerald.copy(alpha = 0.14f),
                    start = Offset(cx, cy - radius),
                    end = Offset(cx, cy + radius),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = RadarEmerald.copy(alpha = 0.14f),
                    start = Offset(cx - radius, cy),
                    end = Offset(cx + radius, cy),
                    strokeWidth = 1.5f
                )

                val labelPaint = Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.parseColor("#99F6E4")
                    textSize = size.width * 0.038f
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                }
                val peerPaint = Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.WHITE
                    textSize = size.width * 0.036f
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                }

                val cardinals = listOf(
                    0.0 to "شىمال",
                    90.0 to "شەرق",
                    180.0 to "جەنۇب",
                    270.0 to "غەرب"
                )
                for ((deg, lbl) in cardinals) {
                    val rad = Math.toRadians(deg - heading - 90.0)
                    val lx = cx + (cos(rad) * (radius + size.width * 0.06f)).toFloat()
                    val ly = cy + (sin(rad) * (radius + size.width * 0.06f)).toFloat() + size.width * 0.014f
                    drawContext.canvas.nativeCanvas.drawText(lbl, lx, ly, labelPaint)
                }

                val computed = mutableListOf<Pair<FamilyPeer, Offset>>()
                if (originLat != null && originLng != null) {
                    for (peer in locatedPeers) {
                        val distM = BeaconCodec.haversineDistanceMeters(originLat, originLng, peer.lat, peer.lng)
                        val bearingDeg = BeaconCodec.computeBearingDegrees(originLat, originLng, peer.lat, peer.lng)
                        val ratio = (distM / rangeMeters).coerceAtMost(0.92).toFloat()
                        val angleRad = Math.toRadians(bearingDeg - heading - 90.0)
                        val px = cx + (cos(angleRad) * radius * ratio).toFloat()
                        val py = cy + (sin(angleRad) * radius * ratio).toFloat()
                        val pt = Offset(px, py)
                        computed.add(peer to pt)

                        val isSelected = selectedPeer?.id == peer.id
                        drawLine(
                            color = if (peer.sosActive) DangerRed else RadarEmerald.copy(alpha = if (isSelected) 0.9f else 0.35f),
                            start = Offset(cx, cy),
                            end = pt,
                            strokeWidth = if (isSelected) 3.5f else 1.8f,
                            pathEffect = if (distM > rangeMeters) dash else null
                        )
                        if (peer.sosActive || isSelected) {
                            drawCircle(
                                color = (if (peer.sosActive) DangerRed else RadarEmerald).copy(alpha = 0.25f),
                                radius = 32f,
                                center = pt
                            )
                        }
                        val dotColor = when {
                            peer.sosActive -> DangerRed
                            peer.source == PeerSource.SMS -> Color(0xFF38BDF8)
                            else -> RadarEmerald
                        }
                        drawCircle(color = Color.White, radius = if (isSelected) 20f else 15f, center = pt)
                        drawCircle(color = dotColor, radius = if (isSelected) 15f else 11f, center = pt)

                        drawContext.canvas.nativeCanvas.drawText(
                            peer.displayName.split(" ").first().take(10),
                            px,
                            py - 26f,
                            peerPaint
                        )
                    }
                }
                plottedPoints = computed

                // Self origin dot
                drawCircle(color = RadarEmerald.copy(alpha = 0.28f), radius = 22f, center = Offset(cx, cy))
                drawCircle(color = Color.White, radius = 13f, center = Offset(cx, cy))
                drawCircle(color = RadarEmerald, radius = 8.5f, center = Offset(cx, cy))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Clean segmented range pills
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RANGES.forEach { r ->
                val selected = rangeMeters == r
                Surface(
                    onClick = { rangeMeters = r },
                    color = if (selected) RadarEmerald else Color(0x16FFFFFF),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = BeaconCodec.formatShortDistanceUg(r),
                        color = if (selected) RadarDeepBg else Color(0xCCFFFFFF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (selectedPeer != null && originLat != null && originLng != null) {
            val dist = BeaconCodec.haversineDistanceMeters(originLat, originLng, selectedPeer.lat, selectedPeer.lng)
            val bearing = BeaconCodec.computeBearingDegrees(originLat, originLng, selectedPeer.lat, selectedPeer.lng)
            val cardinal = BeaconCodec.bearingToUyghurCardinal(bearing)

            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                color = if (selectedPeer.sosActive) Color(0x38EF4444) else Color(0x16FFFFFF),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedPeer.displayName,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = BeaconCodec.formatRelativeTimeUg(selectedPeer.updatedAtMs),
                            color = Color(0x99FFFFFF),
                            fontSize = 12.sp
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = BeaconCodec.formatDistanceUg(dist),
                            color = RadarEmerald,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp
                        )
                        Text(
                            text = "$cardinal · ${bearing.roundToInt()}°",
                            color = Color(0xCCFFFFFF),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}
