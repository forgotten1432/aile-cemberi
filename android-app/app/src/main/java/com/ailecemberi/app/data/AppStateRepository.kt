package com.ailecemberi.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.ailecemberi.app.model.CloudFamilyGroup
import com.ailecemberi.app.model.CloudMemberCard
import com.ailecemberi.app.model.CloudSosAlert
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.MeshLogEntry
import com.ailecemberi.app.model.MyDeviceState
import com.ailecemberi.app.model.NetworkKind
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.model.TransportMode
import com.ailecemberi.app.model.TrustedContact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.Locale

object AppStateRepository {
    private const val PREFS_NAME = "aile_cemberi_native_prefs"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_FAMILY_CODE = "family_code"
    private const val KEY_NEARBY_PEERS = "cached_peers"
    private const val KEY_CLOUD_PEERS = "cached_cloud_peers"
    private const val KEY_CLOUD_MEMBERS = "cached_cloud_members"
    private const val KEY_CLOUD_FAMILY = "cached_cloud_family"
    private const val KEY_CONTACTS = "trusted_contacts"
    private const val KEY_AUTO_SHARE = "auto_cloud_share"
    private const val KEY_AUTO_FALLBACK = "auto_offline_fallback"
    private const val KEY_BG_LISTENER = "bg_ping_listener_enabled"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _myState = MutableStateFlow(
        MyDeviceState(
            deviceBrand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            deviceModel = Build.MODEL
        )
    )
    val myState: StateFlow<MyDeviceState> = _myState.asStateFlow()

    private val _cloudFamily = MutableStateFlow<CloudFamilyGroup?>(null)
    val cloudFamily: StateFlow<CloudFamilyGroup?> = _cloudFamily.asStateFlow()

    private val _cloudMembers = MutableStateFlow<List<CloudMemberCard>>(emptyList())
    val cloudMembers: StateFlow<List<CloudMemberCard>> = _cloudMembers.asStateFlow()

    private val _cloudSosAlerts = MutableStateFlow<List<CloudSosAlert>>(emptyList())
    val cloudSosAlerts: StateFlow<List<CloudSosAlert>> = _cloudSosAlerts.asStateFlow()

    private val _cloudPeers = MutableStateFlow<List<FamilyPeer>>(emptyList())
    private val _localPeers = MutableStateFlow<List<FamilyPeer>>(emptyList())

    private val _peers = MutableStateFlow<List<FamilyPeer>>(emptyList())
    val peers: StateFlow<List<FamilyPeer>> = _peers.asStateFlow()

    private val _contacts = MutableStateFlow<List<TrustedContact>>(emptyList())
    val contacts: StateFlow<List<TrustedContact>> = _contacts.asStateFlow()

    private val _logs = MutableStateFlow<List<MeshLogEntry>>(emptyList())
    val logs: StateFlow<List<MeshLogEntry>> = _logs.asStateFlow()

    // Isolated high-frequency sensor flow so compass rotation NEVER recomposes the main map or sheets!
    private val _compassHeading = MutableStateFlow(0f)
    val compassHeading: StateFlow<Float> = _compassHeading.asStateFlow()

    private val _compassAvailable = MutableStateFlow(false)
    val compassAvailable: StateFlow<Boolean> = _compassAvailable.asStateFlow()

    private val seenMeshMessageIds: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        val savedName = sp.getString(KEY_DISPLAY_NAME, null)?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".take(32)
        val savedCode = sp.getString(KEY_FAMILY_CODE, "") ?: ""
        val savedAutoShare = sp.getBoolean(KEY_AUTO_SHARE, true)
        val savedAutoFallback = sp.getBoolean(KEY_AUTO_FALLBACK, true)
        val savedBgListener = sp.getBoolean(KEY_BG_LISTENER, false)

        _myState.update {
            it.copy(
                displayName = savedName,
                familyCode = savedCode,
                isCloudSharing = savedAutoShare,
                autoFallbackEnabled = savedAutoFallback,
                backgroundListenerEnabled = savedBgListener,
                deviceBrand = Build.MANUFACTURER.replaceFirstChar { ch -> ch.uppercase() },
                deviceModel = Build.MODEL
            )
        }
        _cloudFamily.value = loadCloudFamily(sp)
        _cloudMembers.value = loadCloudMembers(sp)
        _cloudPeers.value = loadPeers(sp, KEY_CLOUD_PEERS).map {
            it.copy(source = PeerSource.CACHED_CLOUD, isLiveOnline = false)
        }
        _localPeers.value = loadPeers(sp, KEY_NEARBY_PEERS)
        _contacts.value = loadContacts(sp)
        recomputeMergedPeers()
        recomputeTransportMode()
    }

    fun markMessageSeen(messageId: String): Boolean {
        synchronized(seenMeshMessageIds) {
            if (seenMeshMessageIds.contains(messageId)) return false
            if (seenMeshMessageIds.size > 300) {
                val iter = seenMeshMessageIds.iterator()
                if (iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
            }
            seenMeshMessageIds.add(messageId)
            return true
        }
    }

    fun updateAuthUser(
        uid: String?,
        email: String?,
        displayName: String?,
        photoUrl: String?,
        activeFamilyId: String,
        avatarColorHex: String
    ) {
        _myState.update { prev ->
            prev.copy(
                uid = uid,
                email = email,
                photoUrl = photoUrl ?: "",
                avatarColorHex = avatarColorHex.ifBlank { prev.avatarColorHex },
                displayName = displayName?.takeIf { it.isNotBlank() } ?: prev.displayName,
                activeFamilyId = activeFamilyId
            )
        }
        if (uid == null) {
            _cloudFamily.value = null
            _cloudMembers.value = emptyList()
            _cloudSosAlerts.value = emptyList()
            _cloudPeers.value = emptyList()
            prefs?.edit()
                ?.remove(KEY_CLOUD_FAMILY)
                ?.remove(KEY_CLOUD_MEMBERS)
                ?.remove(KEY_CLOUD_PEERS)
                ?.apply()
            recomputeMergedPeers()
        }
    }

    fun updateCloudFamily(family: CloudFamilyGroup?) {
        _cloudFamily.value = family
        _myState.update { prev ->
            val syncedCode = family?.inviteCode?.ifBlank { prev.familyCode } ?: prev.familyCode
            prev.copy(
                activeFamilyId = family?.id ?: "",
                familyCode = syncedCode
            )
        }
        if (family != null) {
            persistCloudFamily(family)
            if (family.inviteCode.isNotBlank()) {
                prefs?.edit()?.putString(KEY_FAMILY_CODE, family.inviteCode)?.apply()
            }
        } else {
            prefs?.edit()
                ?.remove(KEY_CLOUD_FAMILY)
                ?.remove(KEY_CLOUD_MEMBERS)
                ?.remove(KEY_CLOUD_PEERS)
                ?.apply()
            _cloudMembers.value = emptyList()
            _cloudPeers.value = emptyList()
            _cloudSosAlerts.value = emptyList()
        }
        recomputeMergedPeers()
    }

    fun updateCloudMembers(members: List<CloudMemberCard>) {
        _cloudMembers.value = members
        persistCloudMembers(members)
        recomputeMergedPeers()
    }

    fun updateCloudLocations(cloudList: List<FamilyPeer>) {
        _cloudPeers.value = cloudList
        persistPeers(KEY_CLOUD_PEERS, cloudList)
        recomputeMergedPeers()
    }

    fun upsertSingleCloudLocation(peer: FamilyPeer) {
        val next = _cloudPeers.value.filterNot { it.id == peer.id } + peer
        _cloudPeers.value = next
        persistPeers(KEY_CLOUD_PEERS, next)
        recomputeMergedPeers()
    }

    fun updateCloudSosAlerts(alerts: List<CloudSosAlert>) {
        _cloudSosAlerts.value = alerts
        val uid = _myState.value.uid
        val myOpen = alerts.firstOrNull { it.userId == uid && it.status == "active" }
        if (_myState.value.activeSosAlertId != myOpen?.id) {
            _myState.update { it.copy(activeSosAlertId = myOpen?.id) }
        }
    }

    fun setCloudSharing(enabled: Boolean) {
        _myState.update { it.copy(isCloudSharing = enabled) }
        prefs?.edit()?.putBoolean(KEY_AUTO_SHARE, enabled)?.apply()
    }

    fun setAutoFallbackEnabled(enabled: Boolean) {
        _myState.update { it.copy(autoFallbackEnabled = enabled) }
        prefs?.edit()?.putBoolean(KEY_AUTO_FALLBACK, enabled)?.apply()
        recomputeTransportMode()
    }

    fun setBackgroundListenerEnabled(enabled: Boolean) {
        _myState.update { it.copy(backgroundListenerEnabled = enabled) }
        prefs?.edit()?.putBoolean(KEY_BG_LISTENER, enabled)?.apply()
    }

    fun setManualMeshPinned(pinned: Boolean) {
        _myState.update { it.copy(manualMeshPinned = pinned) }
    }

    fun setLocatingState(targetId: String?, statusUg: String) {
        val cur = _myState.value
        if (cur.locatingTargetId == targetId && cur.locatingStatusUg == statusUg) return
        _myState.update {
            it.copy(locatingTargetId = targetId, locatingStatusUg = statusUg)
        }
    }

    fun setPendingCloudSync(pending: Boolean) {
        if (_myState.value.pendingCloudSync == pending) return
        _myState.update { it.copy(pendingCloudSync = pending) }
    }

    fun setActiveSosAlertId(alertId: String?) {
        if (_myState.value.activeSosAlertId == alertId) return
        _myState.update { it.copy(activeSosAlertId = alertId) }
    }

    fun updateProfile(displayName: String, familyCode: String) {
        val cleanName = displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }
        val cleanCode = familyCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(8)
        _myState.update { it.copy(displayName = cleanName, familyCode = cleanCode) }
        prefs?.edit()
            ?.putString(KEY_DISPLAY_NAME, cleanName)
            ?.putString(KEY_FAMILY_CODE, cleanCode)
            ?.apply()
    }

    fun updateLocation(lat: Double, lng: Double, accuracy: Float, timestampMs: Long) {
        _myState.update {
            it.copy(
                lat = lat,
                lng = lng,
                accuracyMeters = accuracy,
                locationUpdatedAtMs = timestampMs
            )
        }
    }

    fun updateHeading(degrees: Float, available: Boolean) {
        if (_compassAvailable.value != available) {
            _compassAvailable.value = available
        }
        val prev = _compassHeading.value
        val diff = kotlin.math.abs(((degrees - prev + 540f) % 360f) - 180f)
        if (diff >= 1.5f) {
            _compassHeading.value = degrees
        }
    }

    fun updateBattery(level: Int, isCharging: Boolean) {
        val cur = _myState.value
        if (cur.batteryLevel == level && cur.isCharging == isCharging) return
        _myState.update { it.copy(batteryLevel = level, isCharging = isCharging) }
    }

    fun updateNetwork(label: String, kind: NetworkKind) {
        val cur = _myState.value
        if (cur.networkLabel == label && cur.networkKind == kind) return
        val prevKind = cur.networkKind
        _myState.update { it.copy(networkLabel = label, networkKind = kind) }
        recomputeTransportMode()
        if (prevKind != kind) {
            recomputeMergedPeers()
        }
    }

    fun updateSos(active: Boolean, message: String) {
        _myState.update { it.copy(sosActive = active, sosMessage = message.take(160)) }
    }

    fun updateMeshStatus(running: Boolean, connectedCount: Int, discoveredCount: Int) {
        _myState.update {
            it.copy(
                meshRunning = running,
                connectedEndpointsCount = connectedCount,
                discoveredEndpointsCount = discoveredCount
            )
        }
        recomputeTransportMode()
    }

    fun upsertPeer(peer: FamilyPeer) {
        _localPeers.update { current ->
            val next = current.filterNot { it.id == peer.id } + peer
            persistPeers(KEY_NEARBY_PEERS, next)
            next
        }
        recomputeMergedPeers()
    }

    fun removePeer(peerId: String) {
        _localPeers.update { current ->
            val next = current.filterNot { it.id == peerId }
            persistPeers(KEY_NEARBY_PEERS, next)
            next
        }
        recomputeMergedPeers()
    }

    fun addContact(name: String, phone: String) {
        val cleanName = name.trim().take(40)
        val cleanPhone = phone.trim().replace(Regex("[^+0-9]"), "").take(24)
        if (cleanName.isEmpty() || cleanPhone.length < 5) return
        val contact = TrustedContact(
            id = "c_${System.currentTimeMillis()}",
            name = cleanName,
            phone = cleanPhone
        )
        _contacts.update { current ->
            val next = listOf(contact) + current.filterNot { it.phone == cleanPhone }
            persistContacts(next)
            next
        }
    }

    fun removeContact(contactId: String) {
        _contacts.update { current ->
            val next = current.filterNot { it.id == contactId }
            persistContacts(next)
            next
        }
    }

    fun addLog(text: String, isAlert: Boolean = false) {
        _logs.update { current ->
            (listOf(MeshLogEntry(text = text, isAlert = isAlert)) + current).take(25)
        }
    }

    private fun recomputeTransportMode() {
        val st = _myState.value
        val mode = when {
            st.networkKind == NetworkKind.WIFI -> TransportMode.WIFI_PRIORITY
            st.networkKind != NetworkKind.OFFLINE -> TransportMode.INTERNET_PRIORITY
            st.meshRunning -> TransportMode.OFFLINE_MESH_AUTO
            else -> TransportMode.OFFLINE_ALTERNATIVES
        }
        if (st.activeTransportMode != mode) {
            _myState.update { it.copy(activeTransportMode = mode) }
        }
    }

    /**
     * Merges ALL family members (member directory cards + family.memberIds + cloud locations
     * + Bluetooth/Wi-Fi Direct mesh + SMS/QR) into ONE deduplicated list with strict
     * Wi-Fi/Internet Priority -> Nearby Mesh -> Cached/Offline fallback precedence.
     */
    private fun recomputeMergedPeers() {
        val st = _myState.value
        val online = st.networkKind != NetworkKind.OFFLINE
        val now = System.currentTimeMillis()
        val myUid = st.uid
        val fam = _cloudFamily.value

        val memberCardById = _cloudMembers.value.associateBy { it.userId }
        val cloudLocById = _cloudPeers.value.associateBy { it.id }

        val byId = LinkedHashMap<String, FamilyPeer>()

        // 1. Seed every member of the cloud family group (even if they have NOT uploaded GPS yet!)
        val allCloudIds = LinkedHashSet<String>().apply {
            fam?.memberIds?.forEach { add(it) }
            memberCardById.keys.forEach { add(it) }
            cloudLocById.keys.forEach { add(it) }
        }

        for (uid in allCloudIds) {
            val card = memberCardById[uid]
            val loc = cloudLocById[uid]
            val isSelf = myUid != null && uid == myUid

            if (loc != null) {
                val fresh = online && (now - loc.updatedAtMs) <= 180_000L
                val bestNetwork = card?.networkLabel?.ifBlank { loc.networkName } ?: loc.networkName
                val bestBattery = if (loc.batteryLevel >= 0) loc.batteryLevel else (card?.batteryLevel ?: -1)
                val bestCharging = loc.isCharging || (card?.isCharging ?: false)
                byId[uid] = loc.copy(
                    displayName = card?.displayName?.ifBlank { loc.displayName } ?: loc.displayName,
                    avatarColorHex = card?.avatarColorHex?.ifBlank { loc.avatarColorHex } ?: loc.avatarColorHex,
                    networkName = if (isSelf) st.networkLabel else bestNetwork,
                    batteryLevel = if (isSelf && st.batteryLevel >= 0) st.batteryLevel else bestBattery,
                    isCharging = if (isSelf) st.isCharging else bestCharging,
                    hasLocation = true,
                    isLiveOnline = fresh,
                    source = if (online) PeerSource.CLOUD else PeerSource.CACHED_CLOUD
                )
            } else if (isSelf && st.lat != null && st.lng != null) {
                // Self already has local GPS even before cloud location completes
                byId[uid] = FamilyPeer(
                    id = uid,
                    displayName = st.displayName,
                    lat = st.lat,
                    lng = st.lng,
                    hasLocation = true,
                    isLiveOnline = online,
                    accuracyMeters = st.accuracyMeters,
                    batteryLevel = st.batteryLevel,
                    isCharging = st.isCharging,
                    sosActive = st.sosActive,
                    sosMessage = st.sosMessage,
                    networkName = st.networkLabel,
                    avatarColorHex = st.avatarColorHex,
                    source = if (online) PeerSource.CLOUD else PeerSource.CACHED_CLOUD,
                    hops = 0,
                    updatedAtMs = st.locationUpdatedAtMs.takeIf { it > 0L } ?: now
                )
            } else {
                // Member is in the family list even if they haven't shared GPS yet ("paylaşsa paylaşmasa")
                byId[uid] = FamilyPeer(
                    id = uid,
                    displayName = card?.displayName?.ifBlank {
                        if (isSelf) st.displayName else "ئائىلە ئەزاسى"
                    } ?: if (isSelf) st.displayName else "ئائىلە ئەزاسى",
                    lat = 0.0,
                    lng = 0.0,
                    hasLocation = false,
                    isLiveOnline = false,
                    batteryLevel = card?.batteryLevel ?: -1,
                    isCharging = card?.isCharging ?: false,
                    networkName = card?.networkLabel.orEmpty(),
                    avatarColorHex = card?.avatarColorHex ?: "#0F5C46",
                    source = if (online) PeerSource.CLOUD else PeerSource.CACHED_CLOUD,
                    hops = 0,
                    updatedAtMs = card?.updatedAtMs ?: 0L
                )
            }
        }

        // 2. Overlay local offline peers (Bluetooth/Wi-Fi Direct Mesh, SMS, QR) with Wi-Fi/Internet priority!
        for (local in _localPeers.value) {
            if (myUid != null && local.id == myUid) continue

            // Match existing cloud member by exact UID or normalized display name to avoid duplicates
            val matchedKey = when {
                byId.containsKey(local.id) -> local.id
                else -> byId.entries.firstOrNull { (k, existing) ->
                    k != myUid &&
                        existing.displayName.trim().lowercase(Locale.ROOT) ==
                        local.displayName.trim().lowercase(Locale.ROOT)
                }?.key
            }

            if (matchedKey != null) {
                val existing = byId[matchedKey]!!
                val cloudIsFreshAndPreferred = online &&
                    existing.hasLocation &&
                    existing.source == PeerSource.CLOUD &&
                    (existing.updatedAtMs + 30_000L) >= local.updatedAtMs

                if (!cloudIsFreshAndPreferred) {
                    // Offline OR Mesh/SMS is fresher -> seamlessly promote alternative transport!
                    val meshFresh = local.source == PeerSource.NEARBY_MESH && (now - local.updatedAtMs) <= 180_000L
                    byId[matchedKey] = local.copy(
                        id = matchedKey,
                        avatarColorHex = existing.avatarColorHex,
                        hasLocation = true,
                        isLiveOnline = meshFresh
                    )
                }
            } else {
                val meshFresh = local.source == PeerSource.NEARBY_MESH && (now - local.updatedAtMs) <= 180_000L
                byId[local.id] = local.copy(hasLocation = true, isLiveOnline = meshFresh)
            }
        }

        // 3. Sort: Active SOS first -> Other family members before self -> Live/HasLocation -> Freshest
        _peers.value = byId.values.sortedWith(
            compareByDescending<FamilyPeer> { it.sosActive }
                .thenBy { myUid != null && it.id == myUid }
                .thenByDescending { it.hasLocation }
                .thenByDescending { it.updatedAtMs }
        )
    }

    private fun persistCloudFamily(family: CloudFamilyGroup) {
        val obj = JSONObject().apply {
            put("id", family.id)
            put("name", family.name)
            put("inviteCode", family.inviteCode)
            put("ownerId", family.ownerId)
            put("memberIds", JSONArray(family.memberIds))
        }
        prefs?.edit()?.putString(KEY_CLOUD_FAMILY, obj.toString())?.apply()
    }

    private fun loadCloudFamily(sp: SharedPreferences): CloudFamilyGroup? {
        val raw = sp.getString(KEY_CLOUD_FAMILY, null) ?: return null
        return try {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("memberIds") ?: JSONArray()
            val members = buildList {
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
            CloudFamilyGroup(
                id = o.getString("id"),
                name = o.getString("name"),
                inviteCode = o.getString("inviteCode"),
                ownerId = o.optString("ownerId", ""),
                memberIds = members
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun persistCloudMembers(list: List<CloudMemberCard>) {
        val arr = JSONArray()
        list.take(30).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("userId", m.userId)
                    put("displayName", m.displayName)
                    put("avatarColorHex", m.avatarColorHex)
                    put("networkLabel", m.networkLabel)
                    put("batteryLevel", m.batteryLevel)
                    put("isCharging", m.isCharging)
                    put("updatedAtMs", m.updatedAtMs)
                }
            )
        }
        prefs?.edit()?.putString(KEY_CLOUD_MEMBERS, arr.toString())?.apply()
    }

    private fun loadCloudMembers(sp: SharedPreferences): List<CloudMemberCard> {
        val raw = sp.getString(KEY_CLOUD_MEMBERS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        CloudMemberCard(
                            userId = o.getString("userId"),
                            displayName = o.getString("displayName"),
                            avatarColorHex = o.optString("avatarColorHex", "#0F5C46"),
                            networkLabel = o.optString("networkLabel", ""),
                            batteryLevel = o.optInt("batteryLevel", -1),
                            isCharging = o.optBoolean("isCharging", false),
                            updatedAtMs = o.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistPeers(key: String, list: List<FamilyPeer>) {
        val arr = JSONArray()
        list.take(30).forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("displayName", p.displayName)
                    put("lat", p.lat)
                    put("lng", p.lng)
                    put("hasLocation", p.hasLocation)
                    put("accuracyMeters", p.accuracyMeters.toDouble())
                    put("batteryLevel", p.batteryLevel)
                    put("isCharging", p.isCharging)
                    put("sosActive", p.sosActive)
                    put("sosMessage", p.sosMessage)
                    put("networkName", p.networkName)
                    put("avatarColorHex", p.avatarColorHex)
                    put("source", p.source.name)
                    put("hops", p.hops)
                    put("updatedAtMs", p.updatedAtMs)
                }
            )
        }
        prefs?.edit()?.putString(key, arr.toString())?.apply()
    }

    private fun loadPeers(sp: SharedPreferences, key: String): List<FamilyPeer> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FamilyPeer(
                            id = o.getString("id"),
                            displayName = o.getString("displayName"),
                            lat = o.getDouble("lat"),
                            lng = o.getDouble("lng"),
                            hasLocation = o.optBoolean("hasLocation", true),
                            accuracyMeters = o.optDouble("accuracyMeters", 20.0).toFloat(),
                            batteryLevel = o.optInt("batteryLevel", -1),
                            isCharging = o.optBoolean("isCharging", false),
                            sosActive = o.optBoolean("sosActive", false),
                            sosMessage = o.optString("sosMessage", ""),
                            networkName = o.optString("networkName", ""),
                            avatarColorHex = o.optString("avatarColorHex", "#0F5C46"),
                            source = runCatching { PeerSource.valueOf(o.optString("source")) }
                                .getOrDefault(PeerSource.NEARBY_MESH),
                            hops = o.optInt("hops", 1),
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistContacts(list: List<TrustedContact>) {
        val arr = JSONArray()
        list.take(20).forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("phone", c.phone)
                }
            )
        }
        prefs?.edit()?.putString(KEY_CONTACTS, arr.toString())?.apply()
    }

    private fun loadContacts(sp: SharedPreferences): List<TrustedContact> {
        val raw = sp.getString(KEY_CONTACTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        TrustedContact(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            phone = o.getString("phone")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
