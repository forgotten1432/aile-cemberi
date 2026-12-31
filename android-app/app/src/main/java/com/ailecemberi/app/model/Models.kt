package com.ailecemberi.app.model

enum class PeerSource {
    CLOUD,
    CACHED_CLOUD,
    NEARBY_MESH,
    SMS,
    MANUAL
}

enum class NetworkKind {
    OFFLINE,
    WIFI,
    CELLULAR,
    ETHERNET,
    OTHER
}

enum class TransportMode {
    WIFI_PRIORITY,
    INTERNET_PRIORITY,
    OFFLINE_MESH_AUTO,
    OFFLINE_ALTERNATIVES
}

data class FamilyPeer(
    val id: String,
    val displayName: String,
    val lat: Double,
    val lng: Double,
    val hasLocation: Boolean = true,
    val isLiveOnline: Boolean = false,
    val accuracyMeters: Float = 20f,
    val batteryLevel: Int = -1,
    val isCharging: Boolean = false,
    val sosActive: Boolean = false,
    val sosMessage: String = "",
    val networkName: String = "",
    val avatarColorHex: String = "#0F5C46",
    val source: PeerSource = PeerSource.NEARBY_MESH,
    val hops: Int = 1,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val endpointId: String? = null
)

data class CloudMemberCard(
    val userId: String,
    val displayName: String,
    val avatarColorHex: String = "#0F5C46",
    val networkLabel: String = "",
    val batteryLevel: Int = -1,
    val isCharging: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class LocatePingInfo(
    val targetUserId: String,
    val requesterId: String,
    val requesterName: String,
    val requestedAtMs: Long
)

data class CloudFamilyGroup(
    val id: String,
    val name: String,
    val inviteCode: String,
    val ownerId: String,
    val memberIds: List<String>
)

data class CloudSosAlert(
    val id: String,
    val userId: String,
    val displayName: String,
    val message: String,
    val lat: Double,
    val lng: Double,
    val batteryLevel: Int,
    val status: String,
    val createdAtMs: Long
)

data class TrustedContact(
    val id: String,
    val name: String,
    val phone: String
)

data class MeshLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val text: String,
    val isAlert: Boolean = false
)

data class MyDeviceState(
    val uid: String? = null,
    val email: String? = null,
    val photoUrl: String = "",
    val avatarColorHex: String = "#0F5C46",
    val displayName: String = "ئائىلە ئەزاسى",
    val activeFamilyId: String = "",
    val familyCode: String = "",
    val isCloudSharing: Boolean = true,
    val autoFallbackEnabled: Boolean = true,
    // Strictly OFF by default: app uses ZERO GPS and ZERO background services when idle!
    val backgroundListenerEnabled: Boolean = false,
    val manualMeshPinned: Boolean = false,
    val activeTransportMode: TransportMode = TransportMode.OFFLINE_ALTERNATIVES,
    val locatingTargetId: String? = null,
    val locatingStatusUg: String = "",
    val activeSosAlertId: String? = null,
    val pendingCloudSync: Boolean = false,
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyMeters: Float = 0f,
    val locationUpdatedAtMs: Long = 0L,
    val headingDegrees: Float = 0f,
    val compassAvailable: Boolean = false,
    val batteryLevel: Int = -1,
    val isCharging: Boolean = false,
    val networkLabel: String = "تورسىز ھالەت",
    val networkKind: NetworkKind = NetworkKind.OFFLINE,
    val sosActive: Boolean = false,
    val sosMessage: String = "",
    val meshRunning: Boolean = false,
    val connectedEndpointsCount: Int = 0,
    val discoveredEndpointsCount: Int = 0,
    val deviceBrand: String = "",
    val deviceModel: String = ""
)
