package com.ailecemberi.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.ailecemberi.app.cloud.FirestoreCloudClient
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.hardware.BatteryMonitor
import com.ailecemberi.app.hardware.NetworkMonitor
import com.ailecemberi.app.mesh.OfflineMeshService
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.NetworkKind
import com.ailecemberi.app.model.PeerSource
import com.ailecemberi.app.protocol.BeaconCodec
import com.ailecemberi.app.sms.SmsLocationBridge
import com.ailecemberi.app.ui.MainScreen
import com.ailecemberi.app.ui.theme.AileCemberiTheme
import com.ailecemberi.app.update.AppUpdateManager
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Suppress("DEPRECATION")
class MainActivity : ComponentActivity() {
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var batteryMonitor: BatteryMonitor
    private lateinit var firebaseAuth: FirebaseAuth
    private lateinit var googleSignInClient: GoogleSignInClient

    private var hasCorePermissions by mutableStateOf(false)
    private var isCloudBusy by mutableStateOf(false)
    private var cloudPollingJob: Job? = null
    private var activeLocateJob: Job? = null
    private var pendingAfterSignIn: (() -> Unit)? = null

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        val user = auth.currentUser
        if (user == null) {
            AppStateRepository.updateAuthUser(null, null, null, null, "", "#0F5C46")
            stopCloudPolling()
        } else {
            syncAuthenticatedUser(user)
        }
    }

    private val corePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionFlags()
        networkMonitor.restart()
    }

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account?.idToken
            if (idToken.isNullOrBlank()) {
                isCloudBusy = false
                pendingAfterSignIn = null
                Toast.makeText(
                    this,
                    "Google كىملىك بەلگىسى ئېلىنمىدى، قايتا سىناڭ",
                    Toast.LENGTH_LONG
                ).show()
                return@registerForActivityResult
            }
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            firebaseAuth.signInWithCredential(credential)
                .addOnSuccessListener { authResult ->
                    isCloudBusy = false
                    val user = authResult.user
                    if (user != null) {
                        Toast.makeText(
                            this,
                            "خۇش كەپسىز، ${user.displayName ?: "ئائىلە ئەزاسى"}!",
                            Toast.LENGTH_SHORT
                        ).show()
                        syncAuthenticatedUser(user)
                        pendingAfterSignIn?.invoke()
                    }
                    pendingAfterSignIn = null
                }
                .addOnFailureListener { err ->
                    isCloudBusy = false
                    pendingAfterSignIn = null
                    Toast.makeText(
                        this,
                        "ھېسابقا كىرىش مەغلۇپ بولدى: ${err.localizedMessage ?: "قايتا سىناڭ"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
        } catch (e: ApiException) {
            isCloudBusy = false
            pendingAfterSignIn = null
            if (e.statusCode == CommonStatusCodes.CANCELED || e.statusCode == 12501) {
                Toast.makeText(this, "كىرىش بىكار قىلىندى", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    this,
                    "Google بىلەن كىرىش مەغلۇپ بولدى (كود ${e.statusCode}): ${e.localizedMessage ?: "قايتا سىناڭ"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        super.onCreate(savedInstanceState)
        AppStateRepository.init(this)
        FirebaseApp.initializeApp(this)
        firebaseAuth = FirebaseAuth.getInstance()

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.default_web_client_id))
            .requestEmail()
            .build()
        googleSignInClient = GoogleSignIn.getClient(this, gso)

        networkMonitor = NetworkMonitor(this)
        batteryMonitor = BatteryMonitor(this)

        refreshPermissionFlags()
        handleIncomingShareIntent(intent)

        setContent {
            AileCemberiTheme {
                MainScreen(
                    hasCorePermissions = hasCorePermissions,
                    isCloudBusy = isCloudBusy,
                    onRequestCorePermissions = { requestCorePermissions() },
                    onSignInGoogle = { startGoogleSignIn() },
                    onSignOutGoogle = { signOutGoogle() },
                    onCreateFamily = { name -> createFamilyGroup(name) },
                    onJoinFamily = { code -> joinFamilyGroup(code) },
                    onLeaveFamily = { leaveFamilyGroup() },
                    onSaveDisplayName = { name, code -> saveDisplayNameAndCode(name, code) },
                    onLocateMember = { peer -> locateMemberWithCascade(peer) },
                    onRefreshAll = { refreshAllFamilyNow() },
                    onToggleAutoSharing = { toggleAutoSharing() },
                    onToggleAutoFallback = { toggleAutoFallback() },
                    onToggleBackgroundListener = { toggleBackgroundListener() },
                    onToggleManualMesh = { toggleManualMesh() },
                    onRefreshGps = { fetchSingleGpsFix(publishToCloud = false) },
                    onScanQrCode = { launchQrScanner() },
                    onTriggerSos = { note, openSms -> triggerSos(note, openSms) },
                    onClearSos = { clearSos() },
                    onCheckUpdates = {
                        lifecycleScope.launch { AppUpdateManager.checkForUpdates(silent = false) }
                    },
                    onDownloadInstallUpdate = {
                        lifecycleScope.launch { AppUpdateManager.downloadAndInstall(this@MainActivity) }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        refreshPermissionFlags()
        networkMonitor.start()
        batteryMonitor.start()
        firebaseAuth.addAuthStateListener(authStateListener)
        // ZERO automatic GPS on launch! Only start optional background listener if user explicitly enabled it.
        syncBackgroundListenerState()
        if (firebaseAuth.currentUser != null) {
            startForegroundPingWatch()
        }
        // Automatically check for new app releases silently in background
        lifecycleScope.launch {
            AppUpdateManager.checkForUpdates(silent = true)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionFlags()
        networkMonitor.refresh()
        AppUpdateManager.resumePendingInstallIfPermitted(this)
    }

    override fun onStop() {
        firebaseAuth.removeAuthStateListener(authStateListener)
        stopCloudPolling()
        batteryMonitor.stop()
        networkMonitor.stop()
        super.onStop()
    }

    private fun syncBackgroundListenerState() {
        val st = AppStateRepository.myState.value
        if (st.backgroundListenerEnabled && hasLocationPermission()) {
            OfflineMeshService.startBackgroundListener(this)
        } else if (!st.manualMeshPinned && !st.sosActive) {
            OfflineMeshService.stopAll(this)
        }
    }

    private fun startGoogleSignIn(afterSuccess: (() -> Unit)? = null) {
        pendingAfterSignIn = afterSuccess
        val current = firebaseAuth.currentUser
        if (current != null) {
            afterSuccess?.invoke()
            pendingAfterSignIn = null
            return
        }
        isCloudBusy = true
        googleSignInClient.signOut().addOnCompleteListener {
            try {
                googleSignInLauncher.launch(googleSignInClient.signInIntent)
            } catch (e: Exception) {
                isCloudBusy = false
                pendingAfterSignIn = null
                Toast.makeText(
                    this,
                    "Google بىلەن كىرىش ئېچىلمىدى: ${e.localizedMessage ?: "قايتا سىناڭ"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun signOutGoogle() {
        stopCloudPolling()
        activeLocateJob?.cancel()
        firebaseAuth.signOut()
        googleSignInClient.signOut()
        AppStateRepository.updateAuthUser(null, null, null, null, "", "#0F5C46")
        Toast.makeText(this, "ھېسابتىن چىقتىڭىز", Toast.LENGTH_SHORT).show()
    }

    private fun syncAuthenticatedUser(user: FirebaseUser) {
        lifecycleScope.launch {
            try {
                val profile = FirestoreCloudClient.ensureUserProfile(user)
                AppStateRepository.updateAuthUser(
                    uid = user.uid,
                    email = user.email,
                    displayName = profile.displayName,
                    photoUrl = profile.photoUrl,
                    activeFamilyId = profile.activeFamilyId,
                    avatarColorHex = profile.avatarColorHex
                )
                if (profile.activeFamilyId.isNotBlank()) {
                    val fam = FirestoreCloudClient.getFamilyGroup(profile.activeFamilyId)
                    AppStateRepository.updateCloudFamily(fam)
                    // Update member directory card (name/network/battery, NO GPS!) and load family once
                    pushOwnMemberCardOnly()
                    refreshCloudFamilyData()
                    checkAndAnswerIncomingPingOnce()
                } else {
                    AppStateRepository.updateCloudFamily(null)
                }
                startForegroundPingWatch()
            } catch (_: Exception) {
                AppStateRepository.updateAuthUser(
                    uid = user.uid,
                    email = user.email,
                    displayName = user.displayName,
                    photoUrl = user.photoUrl?.toString(),
                    activeFamilyId = AppStateRepository.cloudFamily.value?.id ?: "",
                    avatarColorHex = FirestoreCloudClient.colorForUid(user.uid)
                )
                startForegroundPingWatch()
            }
        }
    }

    /**
     * Lightweight foreground-only watcher: checks ONLY 1 tiny document (locatePings/{myUid})
     * every 8 seconds while the app is open on screen. ZERO GPS and ZERO full-family polling!
     */
    private fun startForegroundPingWatch() {
        if (cloudPollingJob?.isActive == true) return
        cloudPollingJob = lifecycleScope.launch {
            while (isActive) {
                delay(8_000L)
                checkAndAnswerIncomingPingOnce()
            }
        }
    }

    private suspend fun checkAndAnswerIncomingPingOnce() {
        val user = firebaseAuth.currentUser ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank() || st.networkKind == NetworkKind.OFFLINE || !st.isCloudSharing) return

        val ping = runCatching { FirestoreCloudClient.fetchMyLocatePing(famId, user.uid) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        if ((now - ping.requestedAtMs) <= 180_000L) {
            // Someone explicitly tapped our name -> grab ONE single GPS fix, upload it, clear ping, release GPS!
            fetchSingleGpsFix(publishToCloud = true) {
                lifecycleScope.launch {
                    runCatching { FirestoreCloudClient.clearMyLocatePing(famId, user.uid) }
                }
            }
        }
    }

    private fun stopCloudPolling() {
        cloudPollingJob?.cancel()
        cloudPollingJob = null
    }

    private fun refreshAllFamilyNow() {
        val st = AppStateRepository.myState.value
        if (st.networkKind != NetworkKind.OFFLINE && firebaseAuth.currentUser != null) {
            lifecycleScope.launch {
                pushOwnMemberCardOnly()
                refreshCloudFamilyData()
                checkAndAnswerIncomingPingOnce()
            }
        } else if (hasCorePermissions && st.autoFallbackEnabled) {
            OfflineMeshService.triggerLocateBurst(this)
        }
    }

    /**
     * Strictly On-Demand Member Locate:
     * - Nothing runs when idle.
     * - Tapping yourself grabs ONE single GPS fix and updates your pin.
     * - Tapping another member sends ONE locatePing, then polls ONLY that single member's location doc.
     * - Only if offline (or no cloud reply after ~3s with fallback enabled) runs a short 20s Bluetooth burst.
     */
    private fun locateMemberWithCascade(peer: FamilyPeer) {
        activeLocateJob?.cancel()
        val myUid = firebaseAuth.currentUser?.uid
        if (myUid != null && peer.id == myUid) {
            AppStateRepository.setLocatingState(peer.id, "يېڭىلىنىۋاتىدۇ...")
            fetchSingleGpsFix(publishToCloud = true) {
                AppStateRepository.setLocatingState(null, "")
            }
            return
        }

        activeLocateJob = lifecycleScope.launch {
            val st = AppStateRepository.myState.value
            val fam = AppStateRepository.cloudFamily.value
            val famId = fam?.id ?: st.activeFamilyId
            val isOnline = st.networkKind != NetworkKind.OFFLINE
            val isCloudMember = famId.isNotBlank() && myUid != null &&
                (fam?.memberIds?.contains(peer.id) == true || peer.source == PeerSource.CLOUD || peer.source == PeerSource.CACHED_CLOUD)
            val initialUpdatedAt = peer.updatedAtMs
            val hadLocationInitially = peer.hasLocation

            AppStateRepository.setLocatingState(peer.id, "يېڭىلىنىۋاتىدۇ...")

            if (isOnline && isCloudMember) {
                // 1. Send locate ping and wait for confirmation (~150ms) before polling
                runCatching {
                    FirestoreCloudClient.sendLocatePing(
                        familyId = famId,
                        targetUserId = peer.id,
                        requesterId = myUid!!,
                        requesterName = st.displayName
                    )
                }

                var meshBurstStarted = false

                // 2. Poll ONLY this single member's location doc (1 tiny GET per step)
                for (step in 0 until 6) {
                    delay(1_500L)
                    val fetched = runCatching {
                        FirestoreCloudClient.fetchSingleMemberLocation(famId, peer.id)
                    }.getOrNull()
                    if (fetched != null) {
                        AppStateRepository.upsertSingleCloudLocation(fetched)
                        if (!hadLocationInitially || fetched.updatedAtMs > initialUpdatedAt) {
                            AppStateRepository.setLocatingState(null, "")
                            return@launch
                        }
                    }

                    // Short 20s on-demand Bluetooth/Wi-Fi Direct burst ONLY if no cloud reply after ~3s
                    if (!meshBurstStarted && step == 1 && st.autoFallbackEnabled && hasCorePermissions) {
                        meshBurstStarted = true
                        OfflineMeshService.triggerLocateBurst(this@MainActivity, peer.displayName)
                    }
                }
                AppStateRepository.setLocatingState(null, "")
            } else {
                // Offline on-demand 20s Bluetooth / Wi-Fi Direct search
                if (st.autoFallbackEnabled && hasCorePermissions) {
                    OfflineMeshService.triggerLocateBurst(this@MainActivity, peer.displayName)
                    for (step in 0 until 5) {
                        delay(1_600L)
                        val latest = AppStateRepository.peers.value.firstOrNull { it.id == peer.id }
                        if (latest != null && latest.hasLocation &&
                            (!hadLocationInitially || latest.updatedAtMs > initialUpdatedAt)
                        ) {
                            AppStateRepository.setLocatingState(null, "")
                            return@launch
                        }
                    }
                }
                AppStateRepository.setLocatingState(null, "")
            }
        }
    }

    private suspend fun refreshCloudFamilyData() {
        val famId = AppStateRepository.cloudFamily.value?.id
            ?: AppStateRepository.myState.value.activeFamilyId
        if (famId.isBlank()) return
        coroutineScope {
            val famDef = async { runCatching { FirestoreCloudClient.getFamilyGroup(famId) }.getOrNull() }
            val membersDef = async { runCatching { FirestoreCloudClient.fetchFamilyMembers(famId) }.getOrNull() }
            val locsDef = async { runCatching { FirestoreCloudClient.fetchFamilyLocations(famId) }.getOrNull() }
            val alertsDef = async { runCatching { FirestoreCloudClient.fetchRecentSosAlerts(famId) }.getOrNull() }

            famDef.await()?.let { AppStateRepository.updateCloudFamily(it) }
            membersDef.await()?.let { AppStateRepository.updateCloudMembers(it) }
            locsDef.await()?.let { AppStateRepository.updateCloudLocations(it) }
            alertsDef.await()?.let { AppStateRepository.updateCloudSosAlerts(it) }
        }
    }

    private suspend fun pushOwnMemberCardOnly() {
        val user = firebaseAuth.currentUser ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank() || st.networkKind == NetworkKind.OFFLINE) return
        runCatching {
            FirestoreCloudClient.upsertFamilyMemberCard(
                familyId = famId,
                uid = user.uid,
                displayName = st.displayName,
                avatarColorHex = st.avatarColorHex,
                networkLabel = st.networkLabel,
                batteryLevel = st.batteryLevel,
                isCharging = st.isCharging
            )
        }
    }

    private suspend fun pushOwnMemberCardAndLocation(
        force: Boolean = false,
        isOfflineSync: Boolean = false,
        sharingOverride: Boolean? = null,
        sosOverride: Boolean? = null,
        sosMsgOverride: String? = null
    ) {
        val user = firebaseAuth.currentUser ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank()) return

        if (st.networkKind == NetworkKind.OFFLINE) {
            AppStateRepository.setPendingCloudSync(true)
            return
        }

        pushOwnMemberCardOnly()

        val lat = st.lat ?: return
        val lng = st.lng ?: return
        if (!force && !(sharingOverride ?: st.isCloudSharing) && !st.pendingCloudSync) return

        try {
            FirestoreCloudClient.publishMemberLocation(
                familyId = famId,
                uid = user.uid,
                displayName = st.displayName,
                avatarColorHex = st.avatarColorHex,
                lat = lat,
                lng = lng,
                accuracyMeters = st.accuracyMeters,
                batteryLevel = st.batteryLevel,
                isCharging = st.isCharging,
                isSharing = sharingOverride ?: st.isCloudSharing,
                sosActive = sosOverride ?: st.sosActive,
                sosMessage = sosMsgOverride ?: st.sosMessage,
                connectionMode = if (isOfflineSync) "offline-sync" else "online"
            )
            AppStateRepository.setPendingCloudSync(false)
        } catch (_: Exception) {
            AppStateRepository.setPendingCloudSync(true)
        }
    }

    private fun createFamilyGroup(familyName: String) {
        val user = firebaseAuth.currentUser
        if (user == null) {
            startGoogleSignIn { createFamilyGroup(familyName) }
            return
        }
        lifecycleScope.launch {
            isCloudBusy = true
            try {
                val st = AppStateRepository.myState.value
                val fam = FirestoreCloudClient.createFamilyGroup(
                    user = user,
                    familyName = familyName,
                    displayName = st.displayName,
                    avatarColorHex = st.avatarColorHex,
                    networkLabel = st.networkLabel,
                    batteryLevel = st.batteryLevel,
                    isCharging = st.isCharging
                )
                AppStateRepository.setCloudSharing(true)
                AppStateRepository.updateCloudFamily(fam)
                pushOwnMemberCardOnly()
                refreshCloudFamilyData()
                Toast.makeText(
                    this@MainActivity,
                    "«${fam.name}» گۇرۇپپىسى قۇرۇلدى! كود: ${fam.inviteCode}",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "گۇرۇپپا قۇرۇلمىدى: ${e.localizedMessage ?: "تور ئۇلىنىشىنى تەكشۈرۈڭ"}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isCloudBusy = false
            }
        }
    }

    private fun joinFamilyGroup(inviteCode: String) {
        val user = firebaseAuth.currentUser
        if (user == null) {
            startGoogleSignIn { joinFamilyGroup(inviteCode) }
            return
        }
        lifecycleScope.launch {
            isCloudBusy = true
            try {
                val st = AppStateRepository.myState.value
                val fam = FirestoreCloudClient.joinFamilyByInviteCode(
                    user = user,
                    rawCode = inviteCode,
                    displayName = st.displayName,
                    avatarColorHex = st.avatarColorHex,
                    networkLabel = st.networkLabel,
                    batteryLevel = st.batteryLevel,
                    isCharging = st.isCharging
                )
                AppStateRepository.setCloudSharing(true)
                AppStateRepository.updateCloudFamily(fam)
                pushOwnMemberCardOnly()
                refreshCloudFamilyData()
                Toast.makeText(
                    this@MainActivity,
                    "«${fam.name}» گۇرۇپپىسىغا قوشۇلدىڭىز!",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    e.localizedMessage ?: "تەكلىپ كودى تېپىلمىدى ياكى تور ئۈزۈلدى",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isCloudBusy = false
            }
        }
    }

    private fun leaveFamilyGroup() {
        val user = firebaseAuth.currentUser ?: return
        val fam = AppStateRepository.cloudFamily.value ?: return
        lifecycleScope.launch {
            isCloudBusy = true
            try {
                val st = AppStateRepository.myState.value
                FirestoreCloudClient.leaveFamilyGroup(user, fam, st.displayName, st.avatarColorHex)
                AppStateRepository.updateCloudFamily(null)
                Toast.makeText(this@MainActivity, "گۇرۇپپىدىن چېكىندىڭىز", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "چېكىنىش مەغلۇپ بولدى: ${e.localizedMessage ?: "قايتا سىناڭ"}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isCloudBusy = false
            }
        }
    }

    private fun saveDisplayNameAndCode(name: String, meshCode: String) {
        AppStateRepository.updateProfile(name, meshCode)
        val user = firebaseAuth.currentUser
        if (user != null && AppStateRepository.myState.value.networkKind != NetworkKind.OFFLINE) {
            lifecycleScope.launch {
                val st = AppStateRepository.myState.value
                runCatching {
                    FirestoreCloudClient.updateUserProfile(
                        uid = user.uid,
                        displayName = st.displayName,
                        photoUrl = st.photoUrl,
                        activeFamilyId = st.activeFamilyId,
                        avatarColorHex = st.avatarColorHex
                    )
                }
                pushOwnMemberCardOnly()
            }
        }
        Toast.makeText(this, "تەڭشەكلەر ساقلاندى", Toast.LENGTH_SHORT).show()
    }

    private fun toggleAutoSharing() {
        val next = !AppStateRepository.myState.value.isCloudSharing
        AppStateRepository.setCloudSharing(next)
        if (next && !hasLocationPermission()) {
            requestCorePermissions()
        }
    }

    private fun toggleAutoFallback() {
        val next = !AppStateRepository.myState.value.autoFallbackEnabled
        AppStateRepository.setAutoFallbackEnabled(next)
    }

    private fun toggleBackgroundListener() {
        val next = !AppStateRepository.myState.value.backgroundListenerEnabled
        AppStateRepository.setBackgroundListenerEnabled(next)
        if (next) {
            if (!hasLocationPermission()) {
                requestCorePermissions()
            } else {
                OfflineMeshService.startBackgroundListener(this)
            }
        } else {
            OfflineMeshService.stopAll(this)
        }
    }

    private fun toggleManualMesh() {
        if (AppStateRepository.myState.value.manualMeshPinned || AppStateRepository.myState.value.meshRunning) {
            OfflineMeshService.stopManualMesh(this)
            Toast.makeText(this, "قوش تورسىز تور ئۆچۈرۈلدى (تور يوق چاغدا يەنىلا ئاپتوماتىك ئېچىلىدۇ)", Toast.LENGTH_SHORT).show()
            return
        }
        if (!hasCorePermissions) {
            requestCorePermissions()
            Toast.makeText(this, "ئاۋۋال ئورۇن ۋە Bluetooth رۇخسىتى بېرىڭ", Toast.LENGTH_LONG).show()
            return
        }
        fetchSingleGpsFix()
        OfflineMeshService.startMesh(this)
        Toast.makeText(this, "تورسىز Bluetooth / Wi-Fi Direct تورى قوزغىتىلدى", Toast.LENGTH_SHORT).show()
    }

    private fun launchQrScanner() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        val scanner = GmsBarcodeScanning.getClient(this, options)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue ?: return@addOnSuccessListener
                val peer = BeaconCodec.decodeAc1OrCoords(raw, PeerSource.MANUAL)
                if (peer != null) {
                    AppStateRepository.upsertPeer(peer)
                    Toast.makeText(this, "${peer.displayName} QR دىن خەرىتىگە قوشۇلدى!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "بۇ QR كودتا ئورۇن ئۇچۇرى تېپىلمىدى", Toast.LENGTH_SHORT).show()
                }
            }
            .addOnFailureListener {
                Toast.makeText(this, "QR سىكاننېر ئېچىلمىدى؛ كودنى قولدا چاپلىيالايسىز", Toast.LENGTH_SHORT).show()
            }
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_SEND || incoming.type != "text/plain") return
        val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val peer = BeaconCodec.decodeAc1OrCoords(sharedText, PeerSource.SMS) ?: return
        AppStateRepository.upsertPeer(peer)
        AppStateRepository.addLog(
            text = if (peer.sosActive) {
                "ھەمبەھىرلەنگەن ئۇچۇردىن جىددىي SOS قوشۇلدى: ${peer.displayName}"
            } else {
                "ھەمبەھىرلەنگەن SMS تىن ئورۇن قوشۇلدى: ${peer.displayName}"
            },
            isAlert = peer.sosActive
        )
        Toast.makeText(this, "${peer.displayName} خەرىتە ۋە رادارغا قوشۇلدى!", Toast.LENGTH_LONG).show()
    }

    private fun requiredCorePermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            list.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun requestCorePermissions() {
        corePermissionLauncher.launch(requiredCorePermissions())
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun refreshPermissionFlags() {
        hasCorePermissions = requiredCorePermissions().all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchSingleGpsFix(
        publishToCloud: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        if (!hasLocationPermission()) {
            requestCorePermissions()
            onDone?.invoke()
            return
        }
        val fused = LocationServices.getFusedLocationProviderClient(this)
        if (AppStateRepository.myState.value.lat == null) {
            fused.lastLocation.addOnSuccessListener { quickLoc ->
                if (quickLoc != null && AppStateRepository.myState.value.lat == null) {
                    AppStateRepository.updateLocation(
                        quickLoc.latitude,
                        quickLoc.longitude,
                        quickLoc.accuracy,
                        System.currentTimeMillis()
                    )
                }
            }
        }
        val cts = CancellationTokenSource()
        val cancelJob = lifecycleScope.launch {
            delay(8_000L)
            runCatching { cts.cancel() }
        }
        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
            .addOnSuccessListener { loc ->
                cancelJob.cancel()
                if (loc != null) {
                    AppStateRepository.updateLocation(
                        loc.latitude,
                        loc.longitude,
                        loc.accuracy,
                        System.currentTimeMillis()
                    )
                    if (AppStateRepository.myState.value.meshRunning) {
                        OfflineMeshService.broadcastNow(this)
                    }
                    if (publishToCloud) {
                        lifecycleScope.launch {
                            pushOwnMemberCardAndLocation(force = true)
                            onDone?.invoke()
                        }
                    } else {
                        onDone?.invoke()
                    }
                } else {
                    fallbackLastKnownGps(publishToCloud)
                    onDone?.invoke()
                }
            }
            .addOnFailureListener {
                cancelJob.cancel()
                fallbackLastKnownGps(publishToCloud)
                onDone?.invoke()
            }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackLastKnownGps(publishToCloud: Boolean = false) {
        if (!hasLocationPermission()) return
        val lm = getSystemService(LOCATION_SERVICE) as? LocationManager ?: return
        val loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        if (loc != null) {
            AppStateRepository.updateLocation(
                loc.latitude,
                loc.longitude,
                loc.accuracy,
                System.currentTimeMillis()
            )
            if (publishToCloud) {
                lifecycleScope.launch { pushOwnMemberCardAndLocation(force = true) }
            }
        }
    }

    private fun triggerSos(note: String, openSms: Boolean) {
        AppStateRepository.updateSos(active = true, message = note)
        if (hasLocationPermission()) {
            fetchSingleGpsFix(publishToCloud = true)
        }
        if (AppStateRepository.myState.value.meshRunning) {
            OfflineMeshService.broadcastNow(this)
        } else if (hasCorePermissions) {
            OfflineMeshService.startMesh(this)
        }

        val user = firebaseAuth.currentUser
        val famId = AppStateRepository.cloudFamily.value?.id ?: AppStateRepository.myState.value.activeFamilyId
        if (user != null && famId.isNotBlank()) {
            AppStateRepository.setCloudSharing(true)
            lifecycleScope.launch {
                pushOwnMemberCardAndLocation(
                    force = true,
                    sharingOverride = true,
                    sosOverride = true,
                    sosMsgOverride = note
                )
                val st = AppStateRepository.myState.value
                if (st.networkKind != NetworkKind.OFFLINE && st.lat != null && st.lng != null) {
                    runCatching {
                        val alertId = FirestoreCloudClient.createSosAlert(
                            familyId = famId,
                            uid = user.uid,
                            displayName = st.displayName,
                            message = note,
                            lat = st.lat,
                            lng = st.lng,
                            batteryLevel = st.batteryLevel
                        )
                        AppStateRepository.setActiveSosAlertId(alertId)
                        refreshCloudFamilyData()
                    }
                }
            }
        }

        if (openSms) {
            SmsLocationBridge.openSmsComposerForContacts(this, AppStateRepository.contacts.value)
        }
        Toast.makeText(this, "جىددىي SOS سىگنالى قوزغىتىلدى!", Toast.LENGTH_LONG).show()
    }

    private fun clearSos() {
        val alertId = AppStateRepository.myState.value.activeSosAlertId
        val famId = AppStateRepository.cloudFamily.value?.id ?: AppStateRepository.myState.value.activeFamilyId
        AppStateRepository.updateSos(active = false, message = "")
        if (AppStateRepository.myState.value.meshRunning) {
            OfflineMeshService.broadcastNow(this)
        }
        if (firebaseAuth.currentUser != null && famId.isNotBlank()) {
            lifecycleScope.launch {
                pushOwnMemberCardAndLocation(force = true, sosOverride = false, sosMsgOverride = "")
                if (alertId != null && AppStateRepository.myState.value.networkKind != NetworkKind.OFFLINE) {
                    runCatching {
                        FirestoreCloudClient.resolveSosAlert(famId, alertId)
                        AppStateRepository.setActiveSosAlertId(null)
                        refreshCloudFamilyData()
                    }
                }
            }
        }
        Toast.makeText(this, "ھالىتىڭىز «مەن ئامان» دەپ يېڭىلاندى", Toast.LENGTH_SHORT).show()
    }
}
