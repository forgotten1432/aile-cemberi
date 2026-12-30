package com.ailecemberi.app.protocol

import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.PeerSource
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class DecodedMeshPacket(
    val messageId: String,
    val familyCode: String,
    val hops: Int,
    val ttl: Int,
    val peer: FamilyPeer
)

data class DecodedMeshPing(
    val messageId: String,
    val familyCode: String,
    val hops: Int,
    val ttl: Int,
    val requesterName: String,
    val targetHint: String
)

object BeaconCodec {
    private const val EARTH_RADIUS_METERS = 6371000.0

    /**
     * Web PWA & SMS interoperable compact format:
     * AC1|<name>|<lat>,<lng>|b:<battery>|s:<0|1>|t:<unixSeconds>|<optionalNote>
     */
    fun encodeAc1(
        displayName: String,
        lat: Double,
        lng: Double,
        batteryLevel: Int,
        sosActive: Boolean,
        sosMessage: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val safeName = sanitizeField(displayName, 32).ifBlank { "ئائىلە ئەزاسى" }
        val safeNote = sanitizeField(sosMessage, 80)
        val tsSec = timestampMs / 1000L
        val bat = batteryLevel.coerceIn(-1, 100)
        val coords = String.format(Locale.US, "%.5f,%.5f", lat, lng)
        val parts = mutableListOf(
            "AC1",
            safeName,
            coords,
            "b:$bat",
            "s:${if (sosActive) 1 else 0}",
            "t:$tsSec"
        )
        if (safeNote.isNotEmpty()) parts.add(safeNote)
        return parts.joinToString("|")
    }

    /**
     * Extended multi-hop Nearby Mesh format (Bluetooth / Wi-Fi Direct):
     * AC2|<msgId>|<familyCode>|<hops>|<ttl>|<name>|<lat>,<lng>|b:<bat>|c:<0|1>|s:<0|1>|n:<net>|t:<ts>|<note>[|u:<uid>]
     */
    fun encodeAc2Mesh(
        messageId: String,
        familyCode: String,
        hops: Int,
        ttl: Int,
        displayName: String,
        lat: Double,
        lng: Double,
        batteryLevel: Int,
        isCharging: Boolean,
        sosActive: Boolean,
        networkName: String,
        sosMessage: String = "",
        timestampMs: Long = System.currentTimeMillis(),
        senderUid: String = ""
    ): String {
        val safeId = sanitizeField(messageId, 24).ifBlank { "m${timestampMs.toString(36)}" }
        val safeCode = familyCode.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "").take(12)
        val safeName = sanitizeField(displayName, 32).ifBlank { "ئائىلە ئەزاسى" }
        val safeNet = sanitizeField(networkName, 32)
        val safeNote = sanitizeField(sosMessage, 80)
        val safeUid = sanitizeField(senderUid, 64)
        val coords = String.format(Locale.US, "%.5f,%.5f", lat, lng)
        val bat = batteryLevel.coerceIn(-1, 100)
        val tsSec = timestampMs / 1000L
        val parts = mutableListOf(
            "AC2",
            safeId,
            safeCode,
            hops.coerceAtLeast(0).toString(),
            ttl.coerceIn(1, 5).toString(),
            safeName,
            coords,
            "b:$bat",
            "c:${if (isCharging) 1 else 0}",
            "s:${if (sosActive) 1 else 0}",
            "n:$safeNet",
            "t:$tsSec",
            safeNote
        )
        if (safeUid.isNotEmpty()) {
            parts.add("u:$safeUid")
        }
        return parts.joinToString("|")
    }

    fun decodeAc2Mesh(raw: String, endpointId: String? = null): DecodedMeshPacket? {
        val match = Regex("AC2\\|[^\\r\\n]+").find(raw.trim()) ?: return null
        val parts = match.value.split("|")
        if (parts.size < 12) return null

        val messageId = parts[1].trim().ifBlank { return null }
        val familyCode = parts[2].trim().uppercase(Locale.US)
        val hops = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0
        val ttl = parts[4].toIntOrNull()?.coerceIn(1, 5) ?: 3
        val displayName = parts[5].trim().take(60).ifBlank { "يېقىن ئەزا" }
        val (lat, lng) = parseCoords(parts[6]) ?: return null
        val bat = parseIntPrefix(parts[7], "b:")?.coerceIn(-1, 100) ?: -1
        val charging = parts[8] == "c:1"
        val sosActive = parts[9] == "s:1"
        val netName = if (parts[10].startsWith("n:")) parts[10].removePrefix("n:").trim().take(32) else ""
        val tsSec = parseLongPrefix(parts[11], "t:")
        val updatedAtMs = if (tsSec != null && tsSec > 0) tsSec * 1000L else System.currentTimeMillis()
        val sosMessage = parts.getOrNull(12)?.trim()?.take(160) ?: ""
        val rawUidToken = parts.getOrNull(13)?.trim().orEmpty()
        val senderUid = if (rawUidToken.startsWith("u:")) rawUidToken.removePrefix("u:").trim().take(64) else ""

        val peerId = senderUid.ifBlank { "mesh_${stableHash(displayName.lowercase(Locale.ROOT))}" }
        val peer = FamilyPeer(
            id = peerId,
            displayName = displayName,
            lat = lat,
            lng = lng,
            hasLocation = true,
            isLiveOnline = true,
            accuracyMeters = 20f,
            batteryLevel = bat,
            isCharging = charging,
            sosActive = sosActive,
            sosMessage = sosMessage,
            networkName = netName,
            source = PeerSource.NEARBY_MESH,
            hops = hops + 1,
            updatedAtMs = updatedAtMs,
            endpointId = endpointId
        )
        return DecodedMeshPacket(
            messageId = messageId,
            familyCode = familyCode,
            hops = hops,
            ttl = ttl,
            peer = peer
        )
    }

    /**
     * Multi-hop Nearby Mesh on-demand locate ping:
     * AC2P|<msgId>|<familyCode>|<hops>|<ttl>|<requesterName>|<targetHint>
     */
    fun encodeAc2Ping(
        messageId: String,
        familyCode: String,
        hops: Int,
        ttl: Int,
        requesterName: String,
        targetHint: String = ""
    ): String {
        val safeId = sanitizeField(messageId, 24).ifBlank { "p${System.currentTimeMillis().toString(36)}" }
        val safeCode = familyCode.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "").take(12)
        val safeReq = sanitizeField(requesterName, 32).ifBlank { "ئائىلە ئەزاسى" }
        val safeTarget = sanitizeField(targetHint, 32)
        return listOf(
            "AC2P",
            safeId,
            safeCode,
            hops.coerceAtLeast(0).toString(),
            ttl.coerceIn(1, 5).toString(),
            safeReq,
            safeTarget
        ).joinToString("|")
    }

    fun decodeAc2Ping(raw: String): DecodedMeshPing? {
        val match = Regex("AC2P\\|[^\\r\\n]+").find(raw.trim()) ?: return null
        val parts = match.value.split("|")
        if (parts.size < 6) return null
        val messageId = parts[1].trim().ifBlank { return null }
        val familyCode = parts[2].trim().uppercase(Locale.US)
        val hops = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0
        val ttl = parts[4].toIntOrNull()?.coerceIn(1, 5) ?: 3
        val requesterName = parts[5].trim().take(60).ifBlank { "ئائىلە ئەزاسى" }
        val targetHint = parts.getOrNull(6)?.trim()?.take(60) ?: ""
        return DecodedMeshPing(
            messageId = messageId,
            familyCode = familyCode,
            hops = hops,
            ttl = ttl,
            requesterName = requesterName,
            targetHint = targetHint
        )
    }

    fun decodeAc1OrCoords(
        raw: String,
        source: PeerSource = PeerSource.SMS,
        fallbackName: String = "ھەمبەھىرلەنگەن ئورۇن"
    ): FamilyPeer? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val ac1 = Regex("AC1\\|[^\\r\\n]+").find(trimmed)
        if (ac1 != null) {
            val parts = ac1.value.split("|")
            if (parts.size < 6) return null
            val displayName = parts[1].trim().take(60).ifBlank { fallbackName }
            val (lat, lng) = parseCoords(parts[2]) ?: return null
            val bat = parseIntPrefix(parts[3], "b:")?.coerceIn(-1, 100) ?: -1
            val sosActive = parts[4] == "s:1"
            val tsSec = parseLongPrefix(parts[5], "t:")
            val updatedAtMs = if (tsSec != null && tsSec > 0) tsSec * 1000L else System.currentTimeMillis()
            val sosMessage = parts.getOrNull(6)?.trim()?.take(160) ?: ""

            val prefix = if (source == PeerSource.SMS) "sms" else "manual"
            return FamilyPeer(
                id = "${prefix}_${stableHash(displayName.lowercase(Locale.ROOT))}",
                displayName = displayName,
                lat = lat,
                lng = lng,
                accuracyMeters = 25f,
                batteryLevel = bat,
                isCharging = false,
                sosActive = sosActive,
                sosMessage = sosMessage,
                networkName = "",
                source = source,
                hops = 1,
                updatedAtMs = updatedAtMs
            )
        }

        val coordMatch = Regex("(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})").find(trimmed)
        if (coordMatch != null) {
            val lat = coordMatch.groupValues[1].toDoubleOrNull() ?: return null
            val lng = coordMatch.groupValues[2].toDoubleOrNull() ?: return null
            if (!isValidLatLng(lat, lng)) return null
            return FamilyPeer(
                id = "coord_${String.format(Locale.US, "%.4f_%.4f", lat, lng)}",
                displayName = fallbackName,
                lat = lat,
                lng = lng,
                accuracyMeters = 30f,
                source = source,
                updatedAtMs = System.currentTimeMillis()
            )
        }

        return null
    }

    fun haversineDistanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return 2 * EARTH_RADIUS_METERS * atan2(sqrt(a), sqrt(1 - a))
    }

    fun computeBearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(rLat2)
        val x = cos(rLat1) * sin(rLat2) - sin(rLat1) * cos(rLat2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun bearingToUyghurCardinal(deg: Double): String {
        val dirs = arrayOf(
            "شىمال",
            "شىمالىي شەرق",
            "شەرق",
            "جەنۇبىي شەرق",
            "جەنۇب",
            "جەنۇبىي غەرب",
            "غەرب",
            "شىمالىي غەرب"
        )
        val normalized = ((deg % 360.0) + 360.0) % 360.0
        return dirs[((normalized / 45.0).roundToInt()) % 8]
    }

    fun formatDistanceUg(meters: Double): String {
        return if (meters < 1000.0) {
            "${meters.roundToInt()} مېتىر"
        } else {
            String.format(Locale.US, "%.1f كىلومېتىر", meters / 1000.0)
        }
    }

    fun formatShortDistanceUg(meters: Double): String {
        return if (meters < 1000.0) {
            "${meters.roundToInt()} م"
        } else {
            String.format(Locale.US, "%.1f كم", meters / 1000.0)
        }
    }

    fun formatRelativeTimeUg(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 15L -> "بايا"
            diffSec < 60L -> "$diffSec سېكۇنت بۇرۇن"
            diffSec < 3600L -> "${diffSec / 60L} مىنۇت بۇرۇن"
            diffSec < 86400L -> "${diffSec / 3600L} سائەت بۇرۇن"
            else -> "${diffSec / 86400L} كۈن بۇرۇن"
        }
    }

    fun getUyghurAvatarText(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "ئە"
        val parts = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val first = parts[0]
        if (first.any { it in '\u0600'..'\u06FF' }) {
            return first.take(2)
        }
        return if (parts.size == 1) {
            first.take(2).uppercase(Locale.ROOT)
        } else {
            "${first[0]}${parts.last()[0]}".uppercase(Locale.ROOT)
        }
    }

    private fun sanitizeField(value: String, maxLen: Int): String =
        value.replace("|", " ").replace("\r", " ").replace("\n", " ").trim().take(maxLen)

    private fun parseCoords(raw: String): Pair<Double, Double>? {
        val parts = raw.split(",")
        if (parts.size != 2) return null
        val lat = parts[0].trim().toDoubleOrNull() ?: return null
        val lng = parts[1].trim().toDoubleOrNull() ?: return null
        if (!isValidLatLng(lat, lng)) return null
        return lat to lng
    }

    private fun isValidLatLng(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && abs(lat) <= 90.0 && abs(lng) <= 180.0

    private fun parseIntPrefix(token: String, prefix: String): Int? =
        if (token.startsWith(prefix)) token.removePrefix(prefix).toIntOrNull() else null

    private fun parseLongPrefix(token: String, prefix: String): Long? =
        if (token.startsWith(prefix)) token.removePrefix(prefix).toLongOrNull() else null

    private fun stableHash(value: String): String {
        var h = 0
        for (ch in value) {
            h = (h * 31) + ch.code
        }
        return abs(h).toString(36)
    }
}
