package com.ailecemberi.app.mesh

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ailecemberi.app.MainActivity
import com.ailecemberi.app.cloud.FirestoreCloudClient
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.hardware.BatteryMonitor
import com.ailecemberi.app.hardware.NetworkMonitor
import com.ailecemberi.app.model.FamilyPeer
import com.ailecemberi.app.model.NetworkKind
import com.ailecemberi.app.protocol.BeaconCodec
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unified Automatic Family Guardian Foreground Service:
 * - Priority 1 (Wi-Fi / Mobile Internet): Automatically keeps GPS fresh in background,
 *   publishes member card & live location to Firestore, and responds within seconds whenever
 *   any family member sends an on-demand locate ping.
 * - Priority 2 (Automatic Zero-Internet Failover): Automatically activates Bluetooth + BLE +
 *   Wi-Fi Direct multi-hop mesh whenever internet drops, OR runs a 45-second mesh search burst
 *   when tapping a family member who is offline on cloud.
 */
class OfflineMeshService : Service() {
    companion object {
        const val ACTION_START_AUTO = "com.ailecemberi.app.action.START_AUTO_GUARDIAN"
        const val ACTION_START = "com.ailecemberi.app.action.START_MESH"
        const val ACTION_STOP_MANUAL_MESH = "com.ailecemberi.app.action.STOP_MANUAL_MESH"
        const val ACTION_LOCATE_BURST = "com.ailecemberi.app.action.LOCATE_BURST"
        const val ACTION_STOP = "com.ailecemberi.app.action.STOP_MESH"
        const val ACTION_BROADCAST_NOW = "com.ailecemberi.app.action.BROADCAST_NOW"
        const val EXTRA_TARGET_NAME = "target_name"

        private const val CHANNEL_MESH = "ailecemberi_mesh_channel"
        private const val CHANNEL_SOS = "ailecemberi_sos_channel"
        private const val NOTIF_ID_MESH = 1001
        private const val NOTIF_ID_SOS_BASE = 2000

        fun startAutoGuardian(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_START_AUTO)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startMesh(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopManualMesh(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_STOP_MANUAL_MESH)
            runCatching { context.startService(intent) }
        }

        fun triggerLocateBurst(context: Context, targetName: String = "") {
            val intent = Intent(context, OfflineMeshService::class.java)
                .setAction(ACTION_LOCATE_BURST)
                .putExtra(EXTRA_TARGET_NAME, targetName)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopMesh(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }

        fun broadcastNow(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_BROADCAST_NOW)
            runCatching { context.startService(intent) }
        }

        fun showSosNotification(context: Context, peer: FamilyPeer) {
            ensureChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                peer.id.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val body = buildString {
                append("${peer.displayName} جىددىي ياردەم كۈتۈۋاتىدۇ!")
                if (peer.sosMessage.isNotBlank()) append(" — «${peer.sosMessage}»")
                if (peer.batteryLevel >= 0) append(" (توك %${peer.batteryLevel})")
            }

            val notif = NotificationCompat.Builder(context, CHANNEL_SOS)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("جىددىي SOS — ئائىلە چەمبىرى")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID_SOS_BASE + (peer.id.hashCode() and 0xFF), notif)

            try {
                val pattern = longArrayOf(0, 450, 180, 450, 180, 700)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    @Suppress("DEPRECATION")
                    vib?.vibrate(VibrationEffect.createWaveform(pattern, -1))
                }
            } catch (_: Exception) {
                // Ignore vibration failures
            }
        }

        private fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_MESH) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_MESH,
                        "ئائىلە جانلىق ئورۇن ۋە تورسىز تور",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Wi-Fi/تور ئارقىلىق جانلىق ئورۇن ۋە تور يوق چاغدا Bluetooth/Wi-Fi Direct تورىنى ئاپتوماتىك باشقۇرىدۇ"
                    }
                )
            }
            if (nm.getNotificationChannel(CHANNEL_SOS) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_SOS,
                        "جىددىي ياردەم (SOS)",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "ئائىلە ئەزالىرىدىن كەلگەن جىددىي SOS سىگناللىرى"
                        enableVibration(true)
                    }
                )
            }
        }
    }

    private lateinit var meshManager: NearbyMeshManager
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var serviceNetworkMonitor: NetworkMonitor
    private lateinit var serviceBatteryMonitor: BatteryMonitor
    private var locationManager: LocationManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var networkObserverJob: Job? = null
    private var cloudSyncLoopJob: Job? = null
    private var pingWatcherJob: Job? = null
    private var meshBurstExpiryMs: Long = 0L
    private var lastCloudPushMs: Long = 0L
    private var lastCloudLat: Double? = null
    private var lastCloudLng: Double? = null
    private var lastHandledPingMs: Long = 0L
    private var locationUpdatesStarted = false

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handleNewLocation(loc)
        }
    }

    private val gpsFallbackListener = LocationListener { loc -> handleNewLocation(loc) }

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            evaluateAutoFailover()
            if (::meshManager.isInitialized && meshManager.isRunning) {
                meshManager.broadcastMyLocationNow()
            }
            handler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppStateRepository.init(this)
        runCatching { FirebaseApp.initializeApp(this) }
        ensureChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        serviceNetworkMonitor = NetworkMonitor(this)
        serviceBatteryMonitor = BatteryMonitor(this)
        meshManager = NearbyMeshManager(
            context = this,
            onSosPeerReceived = { sosPeer -> showSosNotification(this, sosPeer) },
            onLocatePingReceived = { _ ->
                // Another family phone pinged us over Bluetooth/Wi-Fi Direct -> grab fresh GPS & broadcast!
                requestImmediateGpsFix {
                    meshManager.broadcastMyLocationNow()
                }
            }
        )
        serviceNetworkMonitor.start()
        serviceBatteryMonitor.start()
        startNetworkFailoverObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                AppStateRepository.setManualMeshPinned(false)
                stopTrackingAndMesh()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP_MANUAL_MESH -> {
                AppStateRepository.setManualMeshPinned(false)
                meshBurstExpiryMs = 0L
                evaluateAutoFailover()
                updateForegroundNotification()
                return START_STICKY
            }

            ACTION_LOCATE_BURST -> {
                startInForegroundSafely()
                startLocationUpdates()
                startCloudLoops()
                val targetName = intent.getStringExtra(EXTRA_TARGET_NAME).orEmpty()
                meshBurstExpiryMs = System.currentTimeMillis() + 45_000L
                if (hasNearbyPermissions()) {
                    meshManager.setBurstTarget(targetName)
                    if (!meshManager.isRunning) {
                        meshManager.start()
                    }
                    meshManager.broadcastMyLocationNow()
                    meshManager.sendLocatePingNow(targetName)
                    AppStateRepository.addLog("يېقىن Bluetooth/Wi-Fi Direct توردىن ئىزدەش قوزغىتىلدى")
                }
                handler.removeCallbacks(heartbeatRunnable)
                handler.postDelayed(heartbeatRunnable, 5_000L)
                updateForegroundNotification()
                return START_STICKY
            }

            ACTION_BROADCAST_NOW -> {
                if (::meshManager.isInitialized && meshManager.isRunning) {
                    meshManager.broadcastMyLocationNow()
                }
                serviceScope.launch { pushCloudLocationIfEligible(force = true) }
                return START_STICKY
            }

            ACTION_START -> {
                // User manually pinned Bluetooth/Wi-Fi Direct Dual Mode ON
                AppStateRepository.setManualMeshPinned(true)
                startInForegroundSafely()
                startLocationUpdates()
                startCloudLoops()
                if (hasNearbyPermissions()) {
                    meshManager.start()
                }
                handler.removeCallbacks(heartbeatRunnable)
                handler.postDelayed(heartbeatRunnable, 5_000L)
                updateForegroundNotification()
                return START_STICKY
            }

            else -> {
                // ACTION_START_AUTO (default Wi-Fi/Internet priority + auto offline failover)
                startInForegroundSafely()
                startLocationUpdates()
                startCloudLoops()
                evaluateAutoFailover()
                handler.removeCallbacks(heartbeatRunnable)
                handler.postDelayed(heartbeatRunnable, 5_000L)
                updateForegroundNotification()
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        networkObserverJob?.cancel()
        cloudSyncLoopJob?.cancel()
        pingWatcherJob?.cancel()
        serviceScope.cancel()
        stopTrackingAndMesh()
        runCatching { serviceBatteryMonitor.stop() }
        runCatching { serviceNetworkMonitor.stop() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startNetworkFailoverObserver() {
        networkObserverJob?.cancel()
        networkObserverJob = serviceScope.launch {
            AppStateRepository.myState
                .map { Triple(it.networkKind, it.autoFallbackEnabled, it.manualMeshPinned) }
                .distinctUntilChanged()
                .collectLatest { (kind, _, _) ->
                    handler.post {
                        evaluateAutoFailover()
                        updateForegroundNotification()
                    }
                    if (kind != NetworkKind.OFFLINE) {
                        // Wi-Fi / Internet came back! Immediately flush location to Firestore!
                        pushCloudLocationIfEligible(force = true, isOfflineSync = AppStateRepository.myState.value.pendingCloudSync)
                    }
                }
        }
    }

    private fun evaluateAutoFailover() {
        val st = AppStateRepository.myState.value
        val now = System.currentTimeMillis()
        val burstActive = now < meshBurstExpiryMs
        if (!burstActive && ::meshManager.isInitialized) {
            meshManager.setBurstTarget(null)
        }

        val shouldRunMesh = hasNearbyPermissions() && (
            st.manualMeshPinned ||
                burstActive ||
                st.sosActive ||
                (st.networkKind == NetworkKind.OFFLINE && st.autoFallbackEnabled)
            )

        if (shouldRunMesh && !meshManager.isRunning) {
            if (st.networkKind == NetworkKind.OFFLINE && !st.manualMeshPinned && !burstActive) {
                AppStateRepository.addLog("تور ئۈزۈلدى → Bluetooth / Wi-Fi Direct ئاپتوماتىك قوزغىتىلدى")
            }
            meshManager.start()
            updateForegroundNotification()
        } else if (!shouldRunMesh && meshManager.isRunning) {
            AppStateRepository.addLog("Wi-Fi / تور ئەسلىگە كەلدى → ئالدىنلىق تورغا ئۆتتى")
            meshManager.stop()
            updateForegroundNotification()
        }
    }

    private fun startCloudLoops() {
        if (cloudSyncLoopJob?.isActive != true) {
            cloudSyncLoopJob = serviceScope.launch {
                while (isActive) {
                    pushCloudLocationIfEligible(force = false)
                    delay(20_000L)
                }
            }
        }

        if (pingWatcherJob?.isActive != true) {
            pingWatcherJob = serviceScope.launch {
                while (isActive) {
                    checkIncomingCloudLocatePing()
                    delay(3_500L)
                }
            }
        }
    }

    private suspend fun checkIncomingCloudLocatePing() {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank() || st.networkKind == NetworkKind.OFFLINE || !st.isCloudSharing) return

        val ping = runCatching { FirestoreCloudClient.fetchMyLocatePing(famId, user.uid) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        // Only react to fresh pings (last 2 minutes) that we haven't already answered
        if (ping.requestedAtMs > lastHandledPingMs && (now - ping.requestedAtMs) <= 120_000L) {
            lastHandledPingMs = ping.requestedAtMs
            AppStateRepository.addLog("${ping.requesterName} جانلىق ئورنىڭىزنى سورىدى → يېڭىلىنىۋاتىدۇ")
            requestImmediateGpsFix {
                serviceScope.launch { pushCloudLocationIfEligible(force = true) }
            }
        }
    }

    private suspend fun pushCloudLocationIfEligible(
        force: Boolean,
        isOfflineSync: Boolean = false
    ) {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank() || !st.isCloudSharing) return

        if (st.networkKind == NetworkKind.OFFLINE) {
            AppStateRepository.setPendingCloudSync(true)
            return
        }

        val now = System.currentTimeMillis()
        val lat = st.lat
        val lng = st.lng

        // Always keep member directory card updated with live Wi-Fi SSID & battery (even before GPS lock)
        val shouldPushCard = force || (now - lastCloudPushMs) >= 24_000L
        if (shouldPushCard) {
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

        if (lat == null || lng == null) return

        val movedFar = lastCloudLat == null || lastCloudLng == null ||
            BeaconCodec.haversineDistanceMeters(lastCloudLat!!, lastCloudLng!!, lat, lng) >= 20.0
        val dueByTime = (now - lastCloudPushMs) >= 24_000L

        if (!force && !movedFar && !dueByTime && !st.pendingCloudSync) return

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
                isSharing = true,
                sosActive = st.sosActive,
                sosMessage = st.sosMessage,
                connectionMode = if (isOfflineSync || st.pendingCloudSync) "offline-sync" else "online"
            )
            lastCloudPushMs = now
            lastCloudLat = lat
            lastCloudLng = lng
            AppStateRepository.setPendingCloudSync(false)
        } catch (_: Exception) {
            AppStateRepository.setPendingCloudSync(true)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestImmediateGpsFix(onComplete: () -> Unit) {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            onComplete()
            return
        }
        try {
            val cts = CancellationTokenSource()
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { loc ->
                    if (loc != null) handleNewLocation(loc)
                    onComplete()
                }
                .addOnFailureListener { onComplete() }
        } catch (_: Exception) {
            onComplete()
        }
    }

    private fun startInForegroundSafely() {
        val notification = buildGuardianNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = 0
            if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
                hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            ) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT) ||
                    hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE) ||
                    hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
                ) {
                    serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                }
            }
            try {
                if (serviceType != 0) {
                    startForeground(NOTIF_ID_MESH, notification, serviceType)
                } else {
                    startForeground(NOTIF_ID_MESH, notification)
                }
            } catch (_: SecurityException) {
                startForeground(NOTIF_ID_MESH, notification)
            }
        } else {
            startForeground(NOTIF_ID_MESH, notification)
        }
    }

    private fun updateForegroundNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID_MESH, buildGuardianNotification())
        }
    }

    private fun buildGuardianNotification(): Notification {
        val st = AppStateRepository.myState.value
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, OfflineMeshService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            st.networkKind == NetworkKind.WIFI -> "ئائىلە چەمبىرى · ${st.networkLabel}"
            st.networkKind != NetworkKind.OFFLINE -> "ئائىلە چەمبىرى · جانلىق توردا"
            st.meshRunning -> "ئائىلە چەمبىرى · تورسىز Bluetooth/Wi-Fi Direct"
            else -> "ئائىلە چەمبىرى · تورسىز ھالەت"
        }
        val text = when {
            st.networkKind != NetworkKind.OFFLINE && st.meshRunning ->
                "تور ئالدىنلىقى + يېقىن Bluetooth تورى بىللە ئاكتىپ"
            st.networkKind != NetworkKind.OFFLINE ->
                "ئائىلە ئەزالىرى بىلەن جانلىق ئورۇن ئاپتوماتىك ماسقەدەملەنمەكتە"
            st.meshRunning ->
                "تور يوق: يېقىن ئۈسكۈنىلەر ئارا ئاپتوماتىك ئورۇن يەتكۈزۈۋاتىدۇ"
            else ->
                "GPS سۈنئىي ھەمراھ تەييار · تور قايتقاندا ئاپتوماتىك يوللايدۇ"
        }

        return NotificationCompat.Builder(this, CHANNEL_MESH)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "توختىتىش", stopPending)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (locationUpdatesStarted) return
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            return
        }
        locationUpdatesStarted = true
        try {
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 12_000L)
                .setMinUpdateIntervalMillis(5_000L)
                .build()
            fusedClient.requestLocationUpdates(req, fusedCallback, Looper.getMainLooper())
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) handleNewLocation(loc)
            }
        } catch (_: Exception) {
            // Fallback below
        }

        try {
            locationManager?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                15_000L,
                8f,
                gpsFallbackListener,
                Looper.getMainLooper()
            )
        } catch (_: Exception) {
            // Ignore if GPS provider unavailable
        }
    }

    private fun handleNewLocation(loc: Location) {
        AppStateRepository.updateLocation(
            lat = loc.latitude,
            lng = loc.longitude,
            accuracy = loc.accuracy,
            timestampMs = System.currentTimeMillis()
        )
        serviceScope.launch { pushCloudLocationIfEligible(force = false) }
    }

    private fun stopTrackingAndMesh() {
        locationUpdatesStarted = false
        handler.removeCallbacks(heartbeatRunnable)
        if (::meshManager.isInitialized) {
            meshManager.stop()
        }
        try {
            fusedClient.removeLocationUpdates(fusedCallback)
        } catch (_: Exception) {
            // Ignore
        }
        try {
            locationManager?.removeUpdates(gpsFallbackListener)
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun hasNearbyPermissions(): Boolean {
        val loc = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!loc) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bt = hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE) &&
                hasPermission(Manifest.permission.BLUETOOTH_CONNECT) &&
                hasPermission(Manifest.permission.BLUETOOTH_SCAN)
            if (!bt) return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)) return false
        }
        return true
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
