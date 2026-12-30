package com.ailecemberi.app.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.ailecemberi.app.data.AppStateRepository
import com.ailecemberi.app.model.NetworkKind
import java.util.Locale

class NetworkMonitor(private val context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    @Volatile
    private var latestWifiSsid: String? = null
    @Volatile
    private var activeWifiNetwork: Network? = null
    @Volatile
    private var started = false

    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var generalCallback: ConnectivityManager.NetworkCallback? = null

    private val wifiAndLocationReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                LocationManager.PROVIDERS_CHANGED_ACTION -> {
                    // Location toggle changed: re-register FLAG_INCLUDE_LOCATION_INFO callback
                    restart()
                }
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                    @Suppress("DEPRECATION")
                    val currentSsid = try {
                        extractValidSsid(wifiManager?.connectionInfo)
                    } catch (_: Exception) {
                        null
                    }
                    if (currentSsid != null) {
                        latestWifiSsid = currentSsid
                    }
                    refresh()
                }
                else -> refresh()
            }
        }
    }

    private fun buildWifiCallback(): ConnectivityManager.NetworkCallback {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) {
                    activeWifiNetwork = network
                    refresh()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    activeWifiNetwork = network
                    val ssid = extractValidSsid(caps.transportInfo as? WifiInfo)
                    if (ssid != null) {
                        latestWifiSsid = ssid
                    }
                    refresh()
                }

                override fun onLost(network: Network) {
                    if (activeWifiNetwork == null || activeWifiNetwork == network) {
                        activeWifiNetwork = null
                        latestWifiSsid = null
                    }
                    refresh()
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    activeWifiNetwork = network
                    refresh()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    activeWifiNetwork = network
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val ssid = extractValidSsid(caps.transportInfo as? WifiInfo)
                        if (ssid != null) {
                            latestWifiSsid = ssid
                        }
                    }
                    refresh()
                }

                override fun onLost(network: Network) {
                    if (activeWifiNetwork == null || activeWifiNetwork == network) {
                        activeWifiNetwork = null
                        latestWifiSsid = null
                    }
                    refresh()
                }
            }
        }
    }

    private fun buildGeneralCallback(): ConnectivityManager.NetworkCallback {
        return object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refresh()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                refresh()
            }

            override fun onLost(network: Network) {
                refresh()
            }
        }
    }

    fun start() {
        if (started) {
            refresh()
            return
        }
        started = true
        try {
            val wCb = buildWifiCallback()
            wifiCallback = wCb
            val wifiRequest = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager.registerNetworkCallback(wifiRequest, wCb)
        } catch (_: Exception) {
            wifiCallback = null
        }

        try {
            val gCb = buildGeneralCallback()
            generalCallback = gCb
            val generalRequest = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(generalRequest, gCb)
        } catch (_: Exception) {
            generalCallback = null
        }

        try {
            val filter = IntentFilter().apply {
                addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                context,
                wifiAndLocationReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
            // Receiver optional; NetworkCallbacks still handle updates
        }

        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        wifiCallback?.let { cb ->
            try {
                connectivityManager.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
                // Ignore if not registered
            }
        }
        wifiCallback = null
        generalCallback?.let { cb ->
            try {
                connectivityManager.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
                // Ignore if not registered
            }
        }
        generalCallback = null
        try {
            context.unregisterReceiver(wifiAndLocationReceiver)
        } catch (_: Exception) {
            // Ignore if not registered
        }
    }

    /**
     * Re-registers NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) after location
     * permission or GPS toggle changes so Android immediately delivers the unredacted SSID.
     */
    fun restart() {
        stop()
        start()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun refresh() {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
        if (caps == null) {
            val offlineWifiSsid = if (activeWifiNetwork != null) resolveWifiSsid(null) else null
            if (offlineWifiSsid != null) {
                AppStateRepository.updateNetwork("Wi-Fi: $offlineWifiSsid", NetworkKind.OFFLINE)
            } else {
                AppStateRepository.updateNetwork("تورسىز ھالەت", NetworkKind.OFFLINE)
            }
            return
        }

        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val ssid = resolveWifiSsid(caps)
                val label = if (ssid != null) "Wi-Fi: $ssid" else "Wi-Fi"
                val kind = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    NetworkKind.WIFI
                } else {
                    NetworkKind.OFFLINE
                }
                AppStateRepository.updateNetwork(label, kind)
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val operator = telephonyManager?.networkOperatorName?.trim().orEmpty()
                val label = if (operator.isNotEmpty()) {
                    operator
                } else {
                    "كۆچمە تور"
                }
                AppStateRepository.updateNetwork(label, NetworkKind.CELLULAR)
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                AppStateRepository.updateNetwork("سىملىق تور", NetworkKind.ETHERNET)
            }

            else -> {
                AppStateRepository.updateNetwork("توردا", NetworkKind.OTHER)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveWifiSsid(caps: NetworkCapabilities?): String? {
        val hasFineLoc = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFineLoc) return null

        // 1. Check active capabilities transportInfo first if unredacted (always freshest)
        if (caps != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            extractValidSsid(caps.transportInfo as? WifiInfo)?.let {
                latestWifiSsid = it
                return it
            }
        }

        // 2. Use unredacted SSID captured by FLAG_INCLUDE_LOCATION_INFO callback
        latestWifiSsid?.let { return it }

        // 3. Fallback to WifiManager.connectionInfo (works on Android 8-15 with Fine Location + GPS on)
        val legacyInfo = try {
            wifiManager?.connectionInfo
        } catch (_: Exception) {
            null
        }
        extractValidSsid(legacyInfo)?.let {
            latestWifiSsid = it
            return it
        }

        return null
    }

    private fun extractValidSsid(info: WifiInfo?): String? {
        val raw = info?.ssid?.trim() ?: return null
        val cleaned = raw.removePrefix("\"").removeSuffix("\"").trim()
        if (cleaned.isBlank() ||
            cleaned.equals("<unknown ssid>", ignoreCase = true) ||
            cleaned.equals("unknown ssid", ignoreCase = true) ||
            cleaned.equals("0x", ignoreCase = true)
        ) {
            return null
        }
        return cleaned
    }
}

class BatteryMonitor(private val context: Context) {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            AppStateRepository.updateBattery(pct, charging)
        }
    }

    fun start() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = context.registerReceiver(receiver, filter)
        if (sticky != null) {
            receiver.onReceive(context, sticky)
        }
    }

    fun stop() {
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {
            // Ignore
        }
    }
}

class CompassSensor(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var smoothedHeading = 0f

    fun start() {
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
            AppStateRepository.updateHeading(smoothedHeading, available = true)
        } else {
            AppStateRepository.updateHeading(0f, available = false)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val azimuth = ((Math.toDegrees(orientation[0].toDouble()).toFloat()) + 360f) % 360f
        // Circular low-pass smoothing
        var diff = azimuth - smoothedHeading
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        smoothedHeading = (smoothedHeading + diff * 0.2f + 360f) % 360f
        AppStateRepository.updateHeading(smoothedHeading, available = true)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

data class BrandOfflineFindInfo(
    val brandTitle: String,
    val systemServiceName: String,
    val descriptionUg: String,
    val webFallbackUrl: String
)

object BrandFindHelper {
    fun detect(): BrandOfflineFindInfo {
        val mfg = Build.MANUFACTURER.lowercase(Locale.ROOT)
        return when {
            mfg.contains("samsung") -> BrandOfflineFindInfo(
                brandTitle = "Samsung (${Build.MODEL})",
                systemServiceName = "SmartThings Find + Google Find Hub",
                descriptionUg = "تېلېفونىڭىز Samsung بولغاچقا، بىزنىڭ تورسىز Bluetooth/Wi-Fi Direct تورىمىزدىن باشقا سىستېمىنىڭ «تورسىز تېپىش» (Offline Finding) ئىقتىدارىنىمۇ ئېچىپ قويسىڭىز باشقا Galaxy تېلېفونلىرى ئارقىلىقمۇ تېپىلىدۇ.",
                webFallbackUrl = "https://smartthingsfind.samsung.com/"
            )

            mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco") -> BrandOfflineFindInfo(
                brandTitle = "Xiaomi (${Build.MODEL})",
                systemServiceName = "Google Find Hub + Xiaomi Find Device",
                descriptionUg = "تېلېفونىڭىز Xiaomi سىستېمىسىدا بولۇپ، تورسىز يېقىن تورىمىز بىلەن بىللە Google Find Hub تەڭشىكىدىكى «تورسىز ئۈسكۈنىلەرنى تېپىش» نى ئېچىپ قويۇش تەۋسىيە قىلىنىدۇ.",
                webFallbackUrl = "https://www.google.com/android/find/"
            )

            mfg.contains("huawei") || mfg.contains("honor") -> BrandOfflineFindInfo(
                brandTitle = "${Build.MANUFACTURER} (${Build.MODEL})",
                systemServiceName = "Find Device + تورسىز Bluetooth/SMS تورى",
                descriptionUg = "بۇ ئۈسكۈنىدە Bluetooth/Wi-Fi Direct يېقىن تورىمىز ۋە تورسىز SMS يوللاش بىۋاسىتە ئىشلەيدۇ؛ قوشۇمچە سىستېما تەڭشىكىدىن «ئۈسكۈنە تېپىش» نى ئاكتىپلاپ قويۇڭ.",
                webFallbackUrl = "https://cloud.huawei.com/"
            )

            else -> BrandOfflineFindInfo(
                brandTitle = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} (${Build.MODEL})",
                systemServiceName = "Google Find Hub (تورسىز Android تورى)",
                descriptionUg = "تورسىز يېقىن Bluetooth/Wi-Fi Direct تورىمىزدىن باشقا، Android تەڭشىكىدىن «Find Hub — تورسىز ئۈسكۈنىلەرنى تېپىش» نى ئېچىپ قويسىڭىز ئەتراپتىكى باشقا Android تېلېفونلىرى ئارقىلىقمۇ تېپىلىدۇ.",
                webFallbackUrl = "https://www.google.com/android/find/"
            )
        }
    }

    fun openSystemFindSettings(context: Context) {
        val candidates = listOf(
            Intent("com.google.android.gms.settings.ADM_SETTINGS"),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                // Try next settings target
            }
        }
    }
}
