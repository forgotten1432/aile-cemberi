package com.ailecemberi.app.cloud

import com.ailecemberi.app.model.CloudFamilyGroup
import com.ailecemberi.app.model.CloudMemberCard
import com.ailecemberi.app.model.CloudSosAlert
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.LocatePingInfo
import com.ailecemberi.app.model.PeerSource
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class CloudUserProfile(
    val uid: String,
    val displayName: String,
    val photoUrl: String,
    val activeFamilyId: String,
    val avatarColorHex: String
)

/**
 * Direct Firestore Enterprise REST v1 client authenticated with the native Firebase Auth ID token.
 * Enforces exact compatibility with firestore.rules (using server REQUEST_TIME transforms and
 * atomic appendMissingElements for invite-proof family joining).
 */
object FirestoreCloudClient {
    private const val PROJECT_ID = "carbide-glider-t4flp"
    private const val DATABASE_ID = "aile-konum-db"
    private const val DOC_ROOT = "projects/$PROJECT_ID/databases/$DATABASE_ID/documents"
    private const val BASE_URL = "https://firestore.googleapis.com/v1/$DOC_ROOT"
    private const val INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val AVATAR_PALETTE = listOf("#0F5C46", "#1D4ED8", "#7C3AED", "#B45309", "#BE123C", "#0369A1")
    private val secureRandom = SecureRandom()

    fun generateInviteCode(): String =
        buildString(8) {
            repeat(8) {
                append(INVITE_ALPHABET[secureRandom.nextInt(INVITE_ALPHABET.length)])
            }
        }

    fun colorForUid(uid: String): String {
        var h = 0
        for (ch in uid) h = (h * 31) + ch.code
        return AVATAR_PALETTE[kotlin.math.abs(h) % AVATAR_PALETTE.size]
    }

    private suspend fun getIdToken(forceRefresh: Boolean = false): String {
        val user = FirebaseAuth.getInstance().currentUser
            ?: throw IllegalStateException("ھېسابىڭىزغا كىرمىدىڭىز")
        return suspendCancellableCoroutine { cont ->
            user.getIdToken(forceRefresh)
                .addOnSuccessListener { res ->
                    val token = res.token
                    if (token != null) cont.resume(token)
                    else cont.resumeWithException(IllegalStateException("كىرىش بەلگىسى ئېلىنمىدى"))
                }
                .addOnFailureListener { err -> cont.resumeWithException(err) }
        }
    }

    suspend fun ensureUserProfile(user: FirebaseUser): CloudUserProfile = withContext(Dispatchers.IO) {
        val existing = getDocument("users/${user.uid}")
        if (existing != null) {
            val fields = existing.optJSONObject("fields") ?: JSONObject()
            return@withContext CloudUserProfile(
                uid = user.uid,
                displayName = fields.str("displayName").ifBlank { user.displayName ?: "ئائىلە ئەزاسى" },
                photoUrl = fields.str("photoURL"),
                activeFamilyId = fields.str("activeFamilyId"),
                avatarColorHex = fields.str("avatarColor").ifBlank { colorForUid(user.uid) }
            )
        }

        val name = (user.displayName ?: "ئائىلە ئەزاسى").trim().take(60).ifBlank { "ئائىلە ئەزاسى" }
        val photo = (user.photoUrl?.toString() ?: "").take(500)
        val color = colorForUid(user.uid)

        val fields = JSONObject().apply {
            put("uid", strVal(user.uid))
            put("displayName", strVal(name))
            put("photoURL", strVal(photo))
            put("activeFamilyId", strVal(""))
            put("avatarColor", strVal(color))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "users/${user.uid}",
                    fields = fields,
                    serverTimestampFields = listOf("updatedAt")
                )
            )
        )
        CloudUserProfile(user.uid, name, photo, "", color)
    }

    suspend fun updateUserProfile(
        uid: String,
        displayName: String,
        photoUrl: String,
        activeFamilyId: String,
        avatarColorHex: String
    ) = withContext(Dispatchers.IO) {
        val cleanName = displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }
        val fields = JSONObject().apply {
            put("uid", strVal(uid))
            put("displayName", strVal(cleanName))
            put("photoURL", strVal(photoUrl.take(500)))
            put("activeFamilyId", strVal(activeFamilyId.take(64)))
            put("avatarColor", strVal(avatarColorHex.ifBlank { colorForUid(uid) }))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "users/$uid",
                    fields = fields,
                    serverTimestampFields = listOf("updatedAt")
                )
            )
        )
    }

    suspend fun createFamilyGroup(
        user: FirebaseUser,
        familyName: String,
        displayName: String,
        avatarColorHex: String,
        networkLabel: String = "",
        batteryLevel: Int = -1,
        isCharging: Boolean = false
    ): CloudFamilyGroup = withContext(Dispatchers.IO) {
        val cleanName = familyName.trim().take(60)
        require(cleanName.length >= 2) { "ئائىلە گۇرۇپپىسىنىڭ ئىسمى كەم دېگەندە 2 ھەرپ بولسۇن" }

        val familyId = UUID.randomUUID().toString().replace("-", "").take(20)
        val inviteCode = generateInviteCode()
        val safeDisplay = displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }
        val safeColor = avatarColorHex.ifBlank { colorForUid(user.uid) }

        // Step 1: Create family doc first (rules check family existence when creating invite/member/user)
        val famFields = JSONObject().apply {
            put("name", strVal(cleanName))
            put("inviteCode", strVal(inviteCode))
            put("ownerId", strVal(user.uid))
            put("memberIds", arrVal(listOf(user.uid)))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId",
                    fields = famFields,
                    serverTimestampFields = listOf("createdAt", "updatedAt")
                )
            )
        )

        // Step 2: Create invite lookup doc + member directory card + update user's activeFamilyId
        val invFields = JSONObject().apply {
            put("familyId", strVal(familyId))
            put("familyName", strVal(cleanName))
            put("ownerId", strVal(user.uid))
        }
        val memberFields = JSONObject().apply {
            put("userId", strVal(user.uid))
            put("displayName", strVal(safeDisplay))
            put("avatarColor", strVal(safeColor))
            put("networkLabel", strVal(networkLabel.trim().take(64)))
            put("batteryLevel", intVal(batteryLevel.coerceIn(-1, 100)))
            put("isCharging", boolVal(isCharging))
        }
        val userFields = JSONObject().apply {
            put("uid", strVal(user.uid))
            put("displayName", strVal(safeDisplay))
            put("photoURL", strVal((user.photoUrl?.toString() ?: "").take(500)))
            put("activeFamilyId", strVal(familyId))
            put("avatarColor", strVal(safeColor))
        }
        commitWrites(
            JSONArray()
                .put(writeUpdate("invites/$inviteCode", invFields, serverTimestampFields = listOf("createdAt")))
                .put(writeUpdate("families/$familyId/members/${user.uid}", memberFields, serverTimestampFields = listOf("updatedAt")))
                .put(writeUpdate("users/${user.uid}", userFields, serverTimestampFields = listOf("updatedAt")))
        )

        CloudFamilyGroup(
            id = familyId,
            name = cleanName,
            inviteCode = inviteCode,
            ownerId = user.uid,
            memberIds = listOf(user.uid)
        )
    }

    suspend fun joinFamilyByInviteCode(
        user: FirebaseUser,
        rawCode: String,
        displayName: String,
        avatarColorHex: String,
        networkLabel: String = "",
        batteryLevel: Int = -1,
        isCharging: Boolean = false
    ): CloudFamilyGroup = withContext(Dispatchers.IO) {
        val code = rawCode.trim().uppercase().replace(Regex("[^A-Z2-9]"), "")
        require(code.length == 8) { "تەكلىپ كودى 8 خانىلىق بولۇشى كېرەك" }

        val inviteDoc = getDocument("invites/$code")
            ?: throw IllegalArgumentException("بۇ تەكلىپ كودىغا ماس كېلىدىغان گۇرۇپپا تېپىلمىدى")
        val invFields = inviteDoc.optJSONObject("fields") ?: JSONObject()
        val familyId = invFields.str("familyId")
        val familyName = invFields.str("familyName").ifBlank { "ئائىلە گۇرۇپپىسى" }

        // Atomic join using appendMissingElements + lastJoinProof (exact match for firestore.rules!)
        val joinWrite = JSONObject().apply {
            put(
                "update",
                JSONObject().apply {
                    put("name", "$DOC_ROOT/families/$familyId")
                    put(
                        "fields",
                        JSONObject().apply {
                            put("lastJoinProof", strVal("${code}_${user.uid}"))
                        }
                    )
                }
            )
            put(
                "updateMask",
                JSONObject().apply {
                    put("fieldPaths", JSONArray().put("lastJoinProof"))
                }
            )
            put(
                "updateTransforms",
                JSONArray()
                    .put(
                        JSONObject().apply {
                            put("fieldPath", "memberIds")
                            put(
                                "appendMissingElements",
                                JSONObject().apply {
                                    put("values", JSONArray().put(strVal(user.uid)))
                                }
                            )
                        }
                    )
                    .put(
                        JSONObject().apply {
                            put("fieldPath", "updatedAt")
                            put("setToServerValue", "REQUEST_TIME")
                        }
                    )
            )
        }
        commitWrites(JSONArray().put(joinWrite))

        // Immediately register member card so this user appears in the Family Members list right away
        runCatching {
            upsertFamilyMemberCard(
                familyId = familyId,
                uid = user.uid,
                displayName = displayName,
                avatarColorHex = avatarColorHex,
                networkLabel = networkLabel,
                batteryLevel = batteryLevel,
                isCharging = isCharging
            )
        }

        updateUserProfile(
            uid = user.uid,
            displayName = displayName,
            photoUrl = user.photoUrl?.toString() ?: "",
            activeFamilyId = familyId,
            avatarColorHex = avatarColorHex
        )

        getFamilyGroup(familyId) ?: CloudFamilyGroup(
            id = familyId,
            name = familyName,
            inviteCode = code,
            ownerId = "",
            memberIds = listOf(user.uid)
        )
    }

    suspend fun leaveFamilyGroup(
        user: FirebaseUser,
        family: CloudFamilyGroup,
        displayName: String,
        avatarColorHex: String
    ) = withContext(Dispatchers.IO) {
        // Best-effort purge of own location, member card, and locate ping docs
        runCatching { deleteDocument("families/${family.id}/locations/${user.uid}") }
        runCatching { deleteDocument("families/${family.id}/members/${user.uid}") }
        runCatching { deleteDocument("families/${family.id}/locatePings/${user.uid}") }

        val remaining = family.memberIds.filter { it != user.uid }
        if (remaining.isEmpty()) {
            runCatching { deleteDocument("invites/${family.inviteCode}") }
            deleteDocument("families/${family.id}")
        } else if (family.ownerId == user.uid) {
            val fields = JSONObject().apply {
                put("memberIds", arrVal(remaining))
                put("ownerId", strVal(remaining.first()))
            }
            commitWrites(
                JSONArray().put(
                    writeUpdate(
                        docPath = "families/${family.id}",
                        fields = fields,
                        maskPaths = listOf("memberIds", "ownerId"),
                        serverTimestampFields = listOf("updatedAt")
                    )
                )
            )
        } else {
            val fields = JSONObject().apply {
                put("memberIds", arrVal(remaining))
            }
            commitWrites(
                JSONArray().put(
                    writeUpdate(
                        docPath = "families/${family.id}",
                        fields = fields,
                        maskPaths = listOf("memberIds"),
                        serverTimestampFields = listOf("updatedAt")
                    )
                )
            )
        }

        updateUserProfile(
            uid = user.uid,
            displayName = displayName,
            photoUrl = user.photoUrl?.toString() ?: "",
            activeFamilyId = "",
            avatarColorHex = avatarColorHex
        )
    }

    suspend fun getFamilyGroup(familyId: String): CloudFamilyGroup? = withContext(Dispatchers.IO) {
        if (familyId.isBlank()) return@withContext null
        val doc = getDocument("families/$familyId") ?: return@withContext null
        val fields = doc.optJSONObject("fields") ?: return@withContext null
        CloudFamilyGroup(
            id = familyId,
            name = fields.str("name").ifBlank { "ئائىلە گۇرۇپپىسى" },
            inviteCode = fields.str("inviteCode"),
            ownerId = fields.str("ownerId"),
            memberIds = fields.strList("memberIds")
        )
    }

    suspend fun upsertFamilyMemberCard(
        familyId: String,
        uid: String,
        displayName: String,
        avatarColorHex: String,
        networkLabel: String,
        batteryLevel: Int,
        isCharging: Boolean
    ) = withContext(Dispatchers.IO) {
        if (familyId.isBlank() || uid.isBlank()) return@withContext
        val fields = JSONObject().apply {
            put("userId", strVal(uid))
            put("displayName", strVal(displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }))
            put("avatarColor", strVal(avatarColorHex.ifBlank { colorForUid(uid) }))
            put("networkLabel", strVal(networkLabel.trim().take(64)))
            put("batteryLevel", intVal(batteryLevel.coerceIn(-1, 100)))
            put("isCharging", boolVal(isCharging))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId/members/$uid",
                    fields = fields,
                    serverTimestampFields = listOf("updatedAt")
                )
            )
        )
    }

    suspend fun fetchFamilyMembers(familyId: String): List<CloudMemberCard> = withContext(Dispatchers.IO) {
        if (familyId.isBlank()) return@withContext emptyList()
        val resp = httpRequest("GET", "$BASE_URL/families/$familyId/members?pageSize=30")
            ?: return@withContext emptyList()
        val docs = resp.optJSONArray("documents") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val docId = doc.optString("name").substringAfterLast('/')
                add(
                    CloudMemberCard(
                        userId = fields.str("userId").ifBlank { docId },
                        displayName = fields.str("displayName").ifBlank { "ئائىلە ئەزاسى" },
                        avatarColorHex = fields.str("avatarColor").ifBlank { colorForUid(docId) },
                        networkLabel = fields.str("networkLabel"),
                        batteryLevel = fields.intOrDefault("batteryLevel", -1),
                        isCharging = fields.bool("isCharging"),
                        updatedAtMs = fields.tsMillis("updatedAt")
                    )
                )
            }
        }
    }

    suspend fun sendLocatePing(
        familyId: String,
        targetUserId: String,
        requesterId: String,
        requesterName: String
    ) = withContext(Dispatchers.IO) {
        if (familyId.isBlank() || targetUserId.isBlank() || requesterId.isBlank()) return@withContext
        val fields = JSONObject().apply {
            put("targetUserId", strVal(targetUserId))
            put("requesterId", strVal(requesterId))
            put("requesterName", strVal(requesterName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId/locatePings/$targetUserId",
                    fields = fields,
                    serverTimestampFields = listOf("requestedAt")
                )
            )
        )
    }

    suspend fun fetchMyLocatePing(familyId: String, myUid: String): LocatePingInfo? = withContext(Dispatchers.IO) {
        if (familyId.isBlank() || myUid.isBlank()) return@withContext null
        val doc = getDocument("families/$familyId/locatePings/$myUid") ?: return@withContext null
        val fields = doc.optJSONObject("fields") ?: return@withContext null
        LocatePingInfo(
            targetUserId = fields.str("targetUserId").ifBlank { myUid },
            requesterId = fields.str("requesterId"),
            requesterName = fields.str("requesterName").ifBlank { "ئائىلە ئەزاسى" },
            requestedAtMs = fields.tsMillis("requestedAt")
        )
    }

    suspend fun clearMyLocatePing(familyId: String, myUid: String) = withContext(Dispatchers.IO) {
        if (familyId.isBlank() || myUid.isBlank()) return@withContext
        deleteDocument("families/$familyId/locatePings/$myUid")
    }

    suspend fun fetchSingleMemberLocation(familyId: String, targetUid: String): FamilyPeer? = withContext(Dispatchers.IO) {
        if (familyId.isBlank() || targetUid.isBlank()) return@withContext null
        val doc = getDocument("families/$familyId/locations/$targetUid") ?: return@withContext null
        val fields = doc.optJSONObject("fields") ?: return@withContext null
        val lat = fields.dbl("lat") ?: return@withContext null
        val lng = fields.dbl("lng") ?: return@withContext null
        val updatedAtMs = fields.tsMillis("updatedAt")
        val fresh = (System.currentTimeMillis() - updatedAtMs) <= 180_000L
        FamilyPeer(
            id = fields.str("userId").ifBlank { targetUid },
            displayName = fields.str("displayName").ifBlank { "ئائىلە ئەزاسى" },
            lat = lat,
            lng = lng,
            hasLocation = true,
            isLiveOnline = fresh,
            accuracyMeters = (fields.dbl("accuracy") ?: 20.0).toFloat(),
            batteryLevel = fields.intOrDefault("batteryLevel", -1),
            isCharging = fields.bool("isCharging"),
            sosActive = fields.bool("sosActive"),
            sosMessage = fields.str("sosMessage"),
            avatarColorHex = fields.str("avatarColor").ifBlank { "#0F5C46" },
            source = PeerSource.CLOUD,
            hops = 0,
            updatedAtMs = updatedAtMs
        )
    }

    suspend fun publishMemberLocation(
        familyId: String,
        uid: String,
        displayName: String,
        avatarColorHex: String,
        lat: Double,
        lng: Double,
        accuracyMeters: Float,
        batteryLevel: Int,
        isCharging: Boolean,
        isSharing: Boolean,
        sosActive: Boolean,
        sosMessage: String,
        connectionMode: String = "online"
    ) = withContext(Dispatchers.IO) {
        val fields = JSONObject().apply {
            put("userId", strVal(uid))
            put("displayName", strVal(displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }))
            put("avatarColor", strVal(avatarColorHex.ifBlank { colorForUid(uid) }))
            put("lat", doubleVal(lat))
            put("lng", doubleVal(lng))
            put("accuracy", doubleVal(accuracyMeters.toDouble().coerceIn(0.0, 100000.0)))
            put("batteryLevel", intVal(batteryLevel.coerceIn(-1, 100)))
            put("isCharging", boolVal(isCharging))
            put("isSharing", boolVal(isSharing))
            put("sosActive", boolVal(sosActive))
            put("sosMessage", strVal(sosMessage.take(160)))
            put("connectionMode", strVal(connectionMode))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId/locations/$uid",
                    fields = fields,
                    serverTimestampFields = listOf("updatedAt")
                )
            )
        )
    }

    suspend fun fetchFamilyLocations(familyId: String): List<FamilyPeer> = withContext(Dispatchers.IO) {
        if (familyId.isBlank()) return@withContext emptyList()
        val resp = httpRequest("GET", "$BASE_URL/families/$familyId/locations?pageSize=30") ?: return@withContext emptyList()
        val docs = resp.optJSONArray("documents") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val docId = doc.optString("name").substringAfterLast('/')
                val lat = fields.dbl("lat") ?: continue
                val lng = fields.dbl("lng") ?: continue
                val updatedAtMs = fields.tsMillis("updatedAt")
                val fresh = (System.currentTimeMillis() - updatedAtMs) <= 180_000L
                add(
                    FamilyPeer(
                        id = fields.str("userId").ifBlank { docId },
                        displayName = fields.str("displayName").ifBlank { "ئائىلە ئەزاسى" },
                        lat = lat,
                        lng = lng,
                        hasLocation = true,
                        isLiveOnline = fresh,
                        accuracyMeters = (fields.dbl("accuracy") ?: 20.0).toFloat(),
                        batteryLevel = fields.intOrDefault("batteryLevel", -1),
                        isCharging = fields.bool("isCharging"),
                        sosActive = fields.bool("sosActive"),
                        sosMessage = fields.str("sosMessage"),
                        avatarColorHex = fields.str("avatarColor").ifBlank { "#0F5C46" },
                        source = PeerSource.CLOUD,
                        hops = 0,
                        updatedAtMs = updatedAtMs
                    )
                )
            }
        }
    }

    suspend fun createSosAlert(
        familyId: String,
        uid: String,
        displayName: String,
        message: String,
        lat: Double,
        lng: Double,
        batteryLevel: Int
    ): String = withContext(Dispatchers.IO) {
        val alertId = UUID.randomUUID().toString().replace("-", "").take(20)
        val fields = JSONObject().apply {
            put("userId", strVal(uid))
            put("displayName", strVal(displayName.trim().take(60).ifBlank { "ئائىلە ئەزاسى" }))
            put("message", strVal(message.take(200)))
            put("lat", doubleVal(lat))
            put("lng", doubleVal(lng))
            put("batteryLevel", intVal(batteryLevel.coerceIn(-1, 100)))
            put("status", strVal("active"))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId/sosAlerts/$alertId",
                    fields = fields,
                    serverTimestampFields = listOf("createdAt")
                )
            )
        )
        alertId
    }

    suspend fun resolveSosAlert(familyId: String, alertId: String) = withContext(Dispatchers.IO) {
        val fields = JSONObject().apply {
            put("status", strVal("resolved"))
        }
        commitWrites(
            JSONArray().put(
                writeUpdate(
                    docPath = "families/$familyId/sosAlerts/$alertId",
                    fields = fields,
                    maskPaths = listOf("status"),
                    serverTimestampFields = listOf("resolvedAt")
                )
            )
        )
    }

    suspend fun fetchRecentSosAlerts(familyId: String): List<CloudSosAlert> = withContext(Dispatchers.IO) {
        if (familyId.isBlank()) return@withContext emptyList()
        val body = JSONObject().apply {
            put(
                "structuredQuery",
                JSONObject().apply {
                    put("from", JSONArray().put(JSONObject().put("collectionId", "sosAlerts")))
                    put(
                        "orderBy",
                        JSONArray().put(
                            JSONObject().apply {
                                put("field", JSONObject().put("fieldPath", "createdAt"))
                                put("direction", "DESCENDING")
                            }
                        )
                    )
                    put("limit", 15)
                }
            )
        }
        val rawText = httpRequestRaw("POST", "$BASE_URL/families/$familyId:runQuery", body.toString())
            ?: return@withContext emptyList()
        val arr = JSONArray(rawText)
        buildList {
            for (i in 0 until arr.length()) {
                val doc = arr.optJSONObject(i)?.optJSONObject("document") ?: continue
                val fields = doc.optJSONObject("fields") ?: continue
                val docId = doc.optString("name").substringAfterLast('/')
                add(
                    CloudSosAlert(
                        id = docId,
                        userId = fields.str("userId"),
                        displayName = fields.str("displayName").ifBlank { "ئائىلە ئەزاسى" },
                        message = fields.str("message"),
                        lat = fields.dbl("lat") ?: 0.0,
                        lng = fields.dbl("lng") ?: 0.0,
                        batteryLevel = fields.intOrDefault("batteryLevel", -1),
                        status = fields.str("status").ifBlank { "active" },
                        createdAtMs = fields.tsMillis("createdAt")
                    )
                )
            }
        }
    }

    private suspend fun getDocument(path: String): JSONObject? =
        httpRequest("GET", "$BASE_URL/$path", allowNotFound = true)

    private suspend fun deleteDocument(path: String) {
        httpRequest("DELETE", "$BASE_URL/$path", allowNotFound = true)
    }

    private suspend fun commitWrites(writes: JSONArray) {
        val body = JSONObject().put("writes", writes)
        httpRequest("POST", "$BASE_URL:commit", body.toString())
    }

    private fun writeUpdate(
        docPath: String,
        fields: JSONObject,
        maskPaths: List<String>? = null,
        serverTimestampFields: List<String> = emptyList()
    ): JSONObject = JSONObject().apply {
        put(
            "update",
            JSONObject().apply {
                put("name", "$DOC_ROOT/$docPath")
                put("fields", fields)
            }
        )
        if (maskPaths != null) {
            put("updateMask", JSONObject().put("fieldPaths", JSONArray(maskPaths)))
        }
        if (serverTimestampFields.isNotEmpty()) {
            val transforms = JSONArray()
            for (fp in serverTimestampFields) {
                transforms.put(
                    JSONObject().apply {
                        put("fieldPath", fp)
                        put("setToServerValue", "REQUEST_TIME")
                    }
                )
            }
            put("updateTransforms", transforms)
        }
    }

    private suspend fun httpRequest(
        method: String,
        urlStr: String,
        jsonBody: String? = null,
        allowNotFound: Boolean = false
    ): JSONObject? {
        val raw = httpRequestRaw(method, urlStr, jsonBody, allowNotFound) ?: return null
        if (raw.isBlank()) return JSONObject()
        return JSONObject(raw)
    }

    private suspend fun httpRequestRaw(
        method: String,
        urlStr: String,
        jsonBody: String? = null,
        allowNotFound: Boolean = false
    ): String? {
        val token = getIdToken()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (allowNotFound && code == 404) return null
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("Firestore HTTP $code: ${text.take(240)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun strVal(v: String) = JSONObject().put("stringValue", v)
    private fun boolVal(v: Boolean) = JSONObject().put("booleanValue", v)
    private fun intVal(v: Int) = JSONObject().put("integerValue", v.toString())
    private fun doubleVal(v: Double) = JSONObject().put("doubleValue", v)
    private fun arrVal(items: List<String>) = JSONObject().put(
        "arrayValue",
        JSONObject().put("values", JSONArray().apply { items.forEach { put(strVal(it)) } })
    )

    private fun JSONObject.str(key: String): String = optJSONObject(key)?.optString("stringValue", "") ?: ""
    private fun JSONObject.bool(key: String): Boolean = optJSONObject(key)?.optBoolean("booleanValue", false) ?: false
    private fun JSONObject.intOrDefault(key: String, def: Int): Int {
        val obj = optJSONObject(key) ?: return def
        return obj.optString("integerValue", "").toIntOrNull()
            ?: obj.optDouble("doubleValue", Double.NaN).takeIf { !it.isNaN() }?.toInt()
            ?: def
    }

    private fun JSONObject.dbl(key: String): Double? {
        val obj = optJSONObject(key) ?: return null
        if (obj.has("doubleValue")) return obj.optDouble("doubleValue")
        if (obj.has("integerValue")) return obj.optString("integerValue").toDoubleOrNull()
        return null
    }

    private fun JSONObject.strList(key: String): List<String> {
        val values = optJSONObject(key)?.optJSONObject("arrayValue")?.optJSONArray("values") ?: return emptyList()
        return buildList {
            for (i in 0 until values.length()) {
                val s = values.optJSONObject(i)?.optString("stringValue", "") ?: ""
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    private fun JSONObject.tsMillis(key: String): Long {
        val iso = optJSONObject(key)?.optString("timestampValue", "") ?: return System.currentTimeMillis()
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
    }
}
