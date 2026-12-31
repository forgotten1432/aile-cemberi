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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Zero-Continuous-GPS On-Demand Service:
 * - NEVER registers continuous GPS listeners (0% idle GPS usage!).
 * - NOT started by default when opening the app!
 * - Only runs in two strictly bounded scenarios:
 *   1. Short 20-second on-demand Bluetooth/Wi-Fi Direct burst when tapping an offline family member
 *      (stops itself automatically after 20 seconds!).
 *   2. Optional user-enabled "On-Demand Ping Listener" (OFF by default in Settings):
 *      keeps GPS 100% OFF while idle, and grabs ONE single GPS fix ONLY when a family member
 *      explicitly taps your name, then immediately releases GPS again.
 */
class OfflineMeshService : Service() {
    companion object {
        const val ACTION_START_LISTENER = "com.ailecemberi.app.action.START_ON_DEMAND_LISTENER"
        const val ACTION_START = "com.ailecemberi.app.action.START_MESH"
        const val ACTION_STOP_MANUAL_MESH = "com.ailecemberi.app.action.STOP_MANUAL_MESH"
        const val ACTION_LOCATE_BURST = "com.ailecemberi.app.action.LOCATE_BURST"
        const val ACTION_STOP = "com.ailecemberi.app.action.STOP_ALL"
        const val ACTION_BROADCAST_NOW = "com.ailecemberi.app.action.BROADCAST_NOW"
        const val EXTRA_TARGET_NAME = "target_name"

        private const val CHANNEL_MESH = "ailecemberi_mesh_channel"
        private const val CHANNEL_SOS = "ailecemberi_sos_channel"
        private const val NOTIF_ID_MESH = 1001
        private const val NOTIF_ID_SOS_BASE = 2000

        fun startBackgroundListener(context: Context) {
            val intent = Intent(context, OfflineMeshService::class.java).setAction(ACTION_START_LISTENER)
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

        fun stopAll(context: Context) {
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
                        "ئائىلە چەمبىرى چاقىرىق تىڭشىغۇچ",
                        NotificationManager.IMPORTANCE_MIN
                    ).apply {
                        description = "پەقەت ئائىلە ئەزاسى ئورنۇڭىزنى سورىغاندا بىر قېتىم GPS ئالىدۇ"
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
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var pingWatcherJob: Job? = null
    private var burstStopRunnable: Runnable? = null
    private var listenerPinned = false
    private var lastHandledPingMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        AppStateRepository.init(this)
        runCatching { FirebaseApp.initializeApp(this) }
        ensureChannels(this)
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        serviceNetworkMonitor = NetworkMonitor(this)
        serviceBatteryMonitor = BatteryMonitor(this)
        meshManager = NearbyMeshManager(
            context = this,
            onSosPeerReceived = { sosPeer -> showSosNotification(this, sosPeer) },
            onLocatePingReceived = { _ ->
                // On-demand single GPS fix ONLY when a nearby family device explicitly pings us!
                requestSingleOneShotGpsFix {
                    if (meshManager.isRunning) {
                        meshManager.broadcastMyLocationNow()
                    }
                }
            }
        )
        serviceNetworkMonitor.start()
        serviceBatteryMonitor.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                listenerPinned = false
                AppStateRepository.setManualMeshPinned(false)
                shutdownServiceCompletely()
                return START_NOT_STICKY
            }

            ACTION_STOP_MANUAL_MESH -> {
                AppStateRepository.setManualMeshPinned(false)
                if (::meshManager.isInitialized && meshManager.isRunning) {
                    meshManager.stop()
                }
                if (!listenerPinned && !AppStateRepository.myState.value.sosActive) {
                    shutdownServiceCompletely()
                    return START_NOT_STICKY
                }
                updateForegroundNotification()
                return START_NOT_STICKY
            }

            ACTION_LOCATE_BURST -> {
                // Short 20-second on-demand nearby search -> automatically stops itself afterwards!
                startInForegroundSafely(needsLocation = false, needsConnectedDevice = true)
                val targetName = intent.getStringExtra(EXTRA_TARGET_NAME).orEmpty()
                if (hasNearbyPermissions()) {
                    meshManager.setBurstTarget(targetName)
                    if (!meshManager.isRunning) {
                        meshManager.start()
                    }
                    meshManager.sendLocatePingNow(targetName)
                }
                burstStopRunnable?.let { handler.removeCallbacks(it) }
                val stopTask = Runnable {
                    if (::meshManager.isInitialized && !AppStateRepository.myState.value.manualMeshPinned && !AppStateRepository.myState.value.sosActive) {
                        meshManager.setBurstTarget(null)
                        meshManager.stop()
                    }
                    if (!listenerPinned && !AppStateRepository.myState.value.manualMeshPinned && !AppStateRepository.myState.value.sosActive) {
                        shutdownServiceCompletely()
                    }
                }
                burstStopRunnable = stopTask
                handler.postDelayed(stopTask, 20_000L)
                return START_NOT_STICKY
            }

            ACTION_BROADCAST_NOW -> {
                if (::meshManager.isInitialized && meshManager.isRunning) {
                    meshManager.broadcastMyLocationNow()
                }
                return START_NOT_STICKY
            }

            ACTION_START -> {
                AppStateRepository.setManualMeshPinned(true)
                startInForegroundSafely(needsLocation = false, needsConnectedDevice = true)
                if (hasNearbyPermissions()) {
                    meshManager.start()
                }
                updateForegroundNotification()
                return START_STICKY
            }

            ACTION_START_LISTENER -> {
                // Optional user-enabled zero-GPS background ping responder
                listenerPinned = true
                startInForegroundSafely(needsLocation = true, needsConnectedDevice = false)
                startLightweightPingWatcher()
                updateForegroundNotification()
                return START_STICKY
            }

            else -> {
                shutdownServiceCompletely()
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        burstStopRunnable?.let { handler.removeCallbacks(it) }
        pingWatcherJob?.cancel()
        serviceScope.cancel()
        if (::meshManager.isInitialized && meshManager.isRunning) {
            meshManager.stop()
        }
        runCatching { serviceBatteryMonitor.stop() }
        runCatching { serviceNetworkMonitor.stop() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun shutdownServiceCompletely() {
        burstStopRunnable?.let { handler.removeCallbacks(it) }
        pingWatcherJob?.cancel()
        pingWatcherJob = null
        if (::meshManager.isInitialized && meshManager.isRunning) {
            meshManager.stop()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Lightweight, ZERO-GPS ping watcher (runs ONLY if user explicitly enables background listener in Settings).
     * Checks 1 tiny document every 12 seconds; GPS stays 100% OFF until a family member explicitly taps your name!
     */
    private fun startLightweightPingWatcher() {
        if (pingWatcherJob?.isActive == true) return
        pingWatcherJob = serviceScope.launch {
            while (isActive) {
                checkAndAnswerIncomingPing()
                delay(12_000L)
            }
        }
    }

    private suspend fun checkAndAnswerIncomingPing() {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull() ?: return
        val st = AppStateRepository.myState.value
        val famId = AppStateRepository.cloudFamily.value?.id ?: st.activeFamilyId
        if (famId.isBlank() || st.networkKind == NetworkKind.OFFLINE || !st.isCloudSharing) return

        val ping = runCatching { FirestoreCloudClient.fetchMyLocatePing(famId, user.uid) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        if (ping.requestedAtMs > lastHandledPingMs && (now - ping.requestedAtMs) <= 180_000L) {
            lastHandledPingMs = ping.requestedAtMs
            // Wake GPS for ONE single fix, upload it, delete the ping, and immediately let GPS sleep again!
            requestSingleOneShotGpsFix { loc ->
                serviceScope.launch {
                    if (loc != null) {
                        val latest = AppStateRepository.myState.value
                        runCatching {
                            FirestoreCloudClient.publishMemberLocation(
                                familyId = famId,
                                uid = user.uid,
                                displayName = latest.displayName,
                                avatarColorHex = latest.avatarColorHex,
                                lat = loc.latitude,
                                lng = loc.longitude,
                                accuracyMeters = loc.accuracy,
                                batteryLevel = latest.batteryLevel,
                                isCharging = latest.isCharging,
                                isSharing = true,
                                sosActive = latest.sosActive,
                                sosMessage = latest.sosMessage,
                                connectionMode = "online"
                            )
                        }
                    }
                    runCatching { FirestoreCloudClient.clearMyLocatePing(famId, user.uid) }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestSingleOneShotGpsFix(onResult: (Location?) -> Unit) {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            onResult(null)
            return
        }
        try {
            val cts = CancellationTokenSource()
            // Cancel token after 8 seconds max so GPS can NEVER stay stuck on!
            handler.postDelayed({ runCatching { cts.cancel() } }, 8_000L)
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { loc ->
                    val chosen = loc ?: fallbackLastKnown()
                    if (chosen != null) {
                        AppStateRepository.updateLocation(
                            chosen.latitude,
                            chosen.longitude,
                            chosen.accuracy,
                            System.currentTimeMillis()
                        )
                    }
                    onResult(chosen)
                }
                .addOnFailureListener {
                    onResult(fallbackLastKnown())
                }
        } catch (_: Exception) {
            onResult(fallbackLastKnown())
        }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackLastKnown(): Location? {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }.getOrNull()
    }

    private fun startInForegroundSafely(needsLocation: Boolean, needsConnectedDevice: Boolean) {
        val notification = buildMinimalNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = 0
            if (needsLocation && (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
                    hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))
            ) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            if (needsConnectedDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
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
            nm.notify(NOTIF_ID_MESH, buildMinimalNotification())
        }
    }

    private fun buildMinimalNotification(): Notification {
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

        val text = if (st.meshRunning) {
            "يېقىن ئۈسكۈنە ئىزدىلىۋاتىدۇ..."
        } else {
            "تەلەپ كەلگەندىلا بىر قېتىم ئورۇن يوللايدۇ (GPS ئۆچۈك)"
        }

        return NotificationCompat.Builder(this, CHANNEL_MESH)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("ئائىلە چەمبىرى")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "توختىتىش", stopPending)
            .build()
    }

    private fun hasNearbyPermissions(): Boolean {
        val locOk = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE) &&
                hasPermission(Manifest.permission.BLUETOOTH_CONNECT) &&
                hasPermission(Manifest.permission.BLUETOOTH_SCAN)
        } else true
        val wifiOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else true
        return locOk && btOk && wifiOk
    }

    private fun hasPermission(perm: String): Boolean =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
}
