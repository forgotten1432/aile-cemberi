package com.ailecemberi.app.mesh

import android.content.Context
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.protocol.BeaconCodec
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Zero-internet cross-brand Android peer-to-peer mesh powered by Google Nearby Connections
 * (simultaneous Bluetooth + BLE + Wi-Fi Direct using Strategy.P2P_CLUSTER).
 * Supports multi-hop location forwarding (AC2, TTL=3) and on-demand locate pings (AC2P, TTL=3).
 */
class NearbyMeshManager(
    context: Context,
    private val onSosPeerReceived: (FamilyPeer) -> Unit,
    private val onLocatePingReceived: (requesterName: String) -> Unit = {}
) {
    companion object {
        const val SERVICE_ID = "com.ailecemberi.mesh.v1"
        private const val DEFAULT_TTL = 3
    }

    private val client = Nearby.getConnectionsClient(context.applicationContext)
    private val connectedEndpoints = ConcurrentHashMap<String, String>()
    private val discoveredEndpoints = ConcurrentHashMap<String, String>()

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    private var pendingBurstTarget: String? = null

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            val text = String(bytes, StandardCharsets.UTF_8)

            // 1. Handle on-demand mesh locate ping (AC2P)
            val ping = BeaconCodec.decodeAc2Ping(text)
            if (ping != null) {
                if (!AppStateRepository.markMessageSeen(ping.messageId)) return
                val myCode = AppStateRepository.myState.value.familyCode
                if (myCode.isNotEmpty() && ping.familyCode.isNotEmpty() && ping.familyCode != myCode) {
                    return
                }
                AppStateRepository.addLog("تورسىز تور ئورۇن چاقىرىقى: ${ping.requesterName}")
                onLocatePingReceived(ping.requesterName)

                // Relay locate ping to other connected peers if TTL allows
                val nextHops = ping.hops + 1
                if (nextHops < ping.ttl && connectedEndpoints.size > 1) {
                    val relayedPing = BeaconCodec.encodeAc2Ping(
                        messageId = ping.messageId,
                        familyCode = ping.familyCode,
                        hops = nextHops,
                        ttl = ping.ttl,
                        requesterName = ping.requesterName,
                        targetHint = ping.targetHint
                    )
                    sendToEndpoints(relayedPing, excludeEndpointId = endpointId)
                }
                return
            }

            // 2. Handle multi-hop location beacon (AC2)
            val decoded = BeaconCodec.decodeAc2Mesh(text, endpointId) ?: return
            if (!AppStateRepository.markMessageSeen(decoded.messageId)) {
                return
            }

            val myCode = AppStateRepository.myState.value.familyCode
            if (myCode.isNotEmpty() && decoded.familyCode.isNotEmpty() && decoded.familyCode != myCode) {
                return
            }

            AppStateRepository.upsertPeer(decoded.peer)
            AppStateRepository.addLog(
                text = if (decoded.peer.sosActive) {
                    "جىددىي SOS تاپشۇرۇۋېلىندى: ${decoded.peer.displayName}"
                } else {
                    "تورسىز توردا ئورۇن كەلدى: ${decoded.peer.displayName} (${decoded.peer.hops} قەدەم)"
                },
                isAlert = decoded.peer.sosActive
            )

            if (decoded.peer.sosActive) {
                onSosPeerReceived(decoded.peer)
            }

            // Multi-hop Mesh Relay: forward to other connected peers if TTL allows
            val nextHops = decoded.hops + 1
            if (nextHops < decoded.ttl && connectedEndpoints.size > 1) {
                val relayedUid = if (decoded.peer.id.startsWith("mesh_")) "" else decoded.peer.id
                val relayed = BeaconCodec.encodeAc2Mesh(
                    messageId = decoded.messageId,
                    familyCode = decoded.familyCode,
                    hops = nextHops,
                    ttl = decoded.ttl,
                    displayName = decoded.peer.displayName,
                    lat = decoded.peer.lat,
                    lng = decoded.peer.lng,
                    batteryLevel = decoded.peer.batteryLevel,
                    isCharging = decoded.peer.isCharging,
                    sosActive = decoded.peer.sosActive,
                    networkName = decoded.peer.networkName,
                    sosMessage = decoded.peer.sosMessage,
                    timestampMs = decoded.peer.updatedAtMs,
                    senderUid = relayedUid
                )
                sendToEndpoints(relayed, excludeEndpointId = endpointId)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            client.acceptConnection(endpointId, payloadCallback)
            AppStateRepository.addLog("يېقىن ئۈسكۈنە ئۇلىنىۋاتىدۇ: ${info.endpointName}")
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    val name = discoveredEndpoints[endpointId] ?: "ئائىلە ئۈسكۈنىسى"
                    connectedEndpoints[endpointId] = name
                    syncCounts()
                    AppStateRepository.addLog("تورسىز توردىن ئۇلاندى: $name")
                    broadcastMyLocationNow()
                    pendingBurstTarget?.let { target ->
                        sendLocatePingNow(target)
                    }
                }

                else -> {
                    connectedEndpoints.remove(endpointId)
                    syncCounts()
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            val name = connectedEndpoints.remove(endpointId) ?: "ئۈسكۈنە"
            syncCounts()
            AppStateRepository.addLog("ئۈزۈلدى: $name")
        }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            discoveredEndpoints[endpointId] = info.endpointName
            syncCounts()
            if (!connectedEndpoints.containsKey(endpointId)) {
                val myName = AppStateRepository.myState.value.displayName
                client.requestConnection(myName, endpointId, connectionLifecycleCallback)
                    .addOnFailureListener {
                        // Peer may already be initiating connection in the opposite direction
                    }
            }
        }

        override fun onEndpointLost(endpointId: String) {
            discoveredEndpoints.remove(endpointId)
            syncCounts()
        }
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        syncCounts()

        val myName = AppStateRepository.myState.value.displayName
        val advOptions = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()
        val discOptions = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()

        client.startAdvertising(myName, SERVICE_ID, connectionLifecycleCallback, advOptions)
            .addOnSuccessListener {
                AppStateRepository.addLog("Bluetooth / Wi-Fi Direct تارقىتىش باشلاندى")
            }
            .addOnFailureListener { err ->
                AppStateRepository.addLog("تارقىتىش باشلانمىدى: ${err.localizedMessage ?: "رۇخسەت تەكشۈرۈڭ"}", isAlert = true)
            }

        client.startDiscovery(SERVICE_ID, discoveryCallback, discOptions)
            .addOnSuccessListener {
                AppStateRepository.addLog("يېقىندىكى ئائىلە ئۈسكۈنىلىرى ئىزدىلىۋاتىدۇ...")
            }
            .addOnFailureListener { err ->
                AppStateRepository.addLog("ئىزدەش باشلانمىدى: ${err.localizedMessage ?: "رۇخسەت تەكشۈرۈڭ"}", isAlert = true)
            }
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        pendingBurstTarget = null
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connectedEndpoints.clear()
        discoveredEndpoints.clear()
        syncCounts()
        AppStateRepository.addLog("تورسىز يېقىن تور توختىتىلدى")
    }

    fun setBurstTarget(targetHint: String?) {
        pendingBurstTarget = targetHint
    }

    fun broadcastMyLocationNow(): Boolean {
        val state = AppStateRepository.myState.value
        val lat = state.lat ?: return false
        val lng = state.lng ?: return false
        if (connectedEndpoints.isEmpty()) return false

        val msgId = UUID.randomUUID().toString().replace("-", "").take(12)
        AppStateRepository.markMessageSeen(msgId)
        val packet = BeaconCodec.encodeAc2Mesh(
            messageId = msgId,
            familyCode = state.familyCode,
            hops = 0,
            ttl = DEFAULT_TTL,
            displayName = state.displayName,
            lat = lat,
            lng = lng,
            batteryLevel = state.batteryLevel,
            isCharging = state.isCharging,
            sosActive = state.sosActive,
            networkName = state.networkLabel,
            sosMessage = state.sosMessage,
            timestampMs = System.currentTimeMillis(),
            senderUid = state.uid ?: ""
        )
        sendToEndpoints(packet)
        return true
    }

    fun sendLocatePingNow(targetHint: String = ""): Boolean {
        if (connectedEndpoints.isEmpty()) return false
        val state = AppStateRepository.myState.value
        val msgId = "p" + UUID.randomUUID().toString().replace("-", "").take(11)
        AppStateRepository.markMessageSeen(msgId)
        val packet = BeaconCodec.encodeAc2Ping(
            messageId = msgId,
            familyCode = state.familyCode,
            hops = 0,
            ttl = DEFAULT_TTL,
            requesterName = state.displayName,
            targetHint = targetHint
        )
        sendToEndpoints(packet)
        return true
    }

    private fun sendToEndpoints(packet: String, excludeEndpointId: String? = null) {
        val targets = connectedEndpoints.keys.filter { it != excludeEndpointId }
        if (targets.isEmpty()) return
        val payload = Payload.fromBytes(packet.toByteArray(StandardCharsets.UTF_8))
        client.sendPayload(targets, payload)
    }

    private fun syncCounts() {
        AppStateRepository.updateMeshStatus(
            running = isRunning,
            connectedCount = connectedEndpoints.size,
            discoveredCount = discoveredEndpoints.size
        )
    }
}
