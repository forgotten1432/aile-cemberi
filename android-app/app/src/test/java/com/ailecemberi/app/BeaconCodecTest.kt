package com.ailecemberi.app

import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.protocol.BeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeaconCodecTest {
    @Test
    fun ac1RoundTripPreservesUyghurNameBatteryAndSos() {
        val packet = BeaconCodec.encodeAc1(
            displayName = "ئايگۈل",
            lat = 41.00821,
            lng = 28.97843,
            batteryLevel = 64,
            sosActive = true,
            sosMessage = "ماشىنا بۇزۇلدى",
            timestampMs = 1_735_568_400_000L
        )
        assertTrue(packet.startsWith("AC1|ئايگۈل|41.00821,28.97843|b:64|s:1|t:1735568400|ماشىنا بۇزۇلدى"))

        val decoded = BeaconCodec.decodeAc1OrCoords("جىددىي SOS: $packet", PeerSource.SMS)
        assertNotNull(decoded)
        assertEquals("ئايگۈل", decoded!!.displayName)
        assertEquals(41.00821, decoded.lat, 0.0001)
        assertEquals(28.97843, decoded.lng, 0.0001)
        assertEquals(64, decoded.batteryLevel)
        assertTrue(decoded.sosActive)
        assertEquals("ماشىنا بۇزۇلدى", decoded.sosMessage)
    }

    @Test
    fun ac2MeshPacketRoundTripPreservesHopsNetworkAndFamilyCode() {
        val raw = BeaconCodec.encodeAc2Mesh(
            messageId = "msg12345",
            familyCode = "K7M9P2X4",
            hops = 1,
            ttl = 3,
            displayName = "تۇرسۇن",
            lat = 39.92550,
            lng = 32.86630,
            batteryLevel = 88,
            isCharging = true,
            sosActive = false,
            networkName = "Wi-Fi: Ev_5G",
            sosMessage = "",
            timestampMs = 1_735_568_400_000L
        )
        val decoded = BeaconCodec.decodeAc2Mesh(raw, endpointId = "ep_1")
        assertNotNull(decoded)
        assertEquals("msg12345", decoded!!.messageId)
        assertEquals("K7M9P2X4", decoded.familyCode)
        assertEquals(1, decoded.hops)
        assertEquals(2, decoded.peer.hops)
        assertEquals("تۇرسۇن", decoded.peer.displayName)
        assertEquals("Wi-Fi: Ev_5G", decoded.peer.networkName)
        assertTrue(decoded.peer.isCharging)
    }

    @Test
    fun rejectsOutOfRangeCoordinates() {
        assertNull(BeaconCodec.decodeAc1OrCoords("AC1|Test|99.12345,28.97840|b:50|s:0|t:1700000000"))
    }

    @Test
    fun computesDistanceAndUyghurCardinalsAccurately() {
        val dist = BeaconCodec.haversineDistanceMeters(41.0000, 29.0000, 41.0090, 29.0000)
        assertTrue("Expected ~1000m, got $dist", dist in 950.0..1050.0)

        val bearingNorth = BeaconCodec.computeBearingDegrees(41.0, 29.0, 42.0, 29.0)
        assertEquals("شىمال", BeaconCodec.bearingToUyghurCardinal(bearingNorth))

        val bearingEast = BeaconCodec.computeBearingDegrees(41.0, 29.0, 41.0, 30.0)
        assertEquals("شەرق", BeaconCodec.bearingToUyghurCardinal(bearingEast))
    }

    @Test
    fun qrCodeEncoderProducesValidMatrixWithFinderPatterns() {
        val packet = BeaconCodec.encodeAc1(
            displayName = "ئايگۈل",
            lat = 41.00821,
            lng = 28.97843,
            batteryLevel = 82,
            sosActive = false
        )
        val matrix = com.ailecemberi.app.protocol.QrCodeEncoder.encodeMatrix(packet)
        assertNotNull(matrix)
        val n = matrix!!.size
        assertTrue("Expected valid QR size >= 21, got $n", n >= 21 && (n - 17) % 4 == 0)
        // Top-left 7x7 finder outer ring corner and center 3x3 must be dark
        assertTrue(matrix[0][0])
        assertTrue(matrix[3][3])
        // Dark module at (n - 8, 8) must be true
        assertTrue(matrix[n - 8][8])
    }

    @Test
    fun ac2MeshPreservesSenderUidAndDecodesAc2Ping() {
        val raw = BeaconCodec.encodeAc2Mesh(
            messageId = "msgUid99",
            familyCode = "K7M9P2X4",
            hops = 0,
            ttl = 3,
            displayName = "تۇرسۇن",
            lat = 41.01234,
            lng = 28.97654,
            batteryLevel = 77,
            isCharging = false,
            sosActive = false,
            networkName = "تورسىز ھالەت",
            timestampMs = 1_735_568_400_000L,
            senderUid = "uid_abc123"
        )
        val decoded = BeaconCodec.decodeAc2Mesh(raw, endpointId = "ep_2")
        assertNotNull(decoded)
        assertEquals("uid_abc123", decoded!!.peer.id)
        assertTrue(decoded.peer.hasLocation)

        val pingRaw = BeaconCodec.encodeAc2Ping(
            messageId = "p12345",
            familyCode = "K7M9P2X4",
            hops = 1,
            ttl = 3,
            requesterName = "ئايگۈل",
            targetHint = "تۇرسۇن"
        )
        val ping = BeaconCodec.decodeAc2Ping(pingRaw)
        assertNotNull(ping)
        assertEquals("p12345", ping!!.messageId)
        assertEquals("K7M9P2X4", ping.familyCode)
        assertEquals(1, ping.hops)
        assertEquals("ئايگۈل", ping.requesterName)
        assertEquals("تۇرسۇن", ping.targetHint)
    }
}
