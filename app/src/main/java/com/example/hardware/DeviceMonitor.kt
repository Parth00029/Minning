package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock

data class HardwareSnapshot(
    val cpuUsagePercent: Float,
    val cpuLabel: String,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val temperatureCelsius: Float?,
    val thermalStatusLabel: String,
    val isInternetConnected: Boolean,
    val networkTransportLabel: String,
    val isCharging: Boolean,
    val isScreenInteractive: Boolean,
    val availableCores: Int
)

/**
 * Reads genuine Android device telemetry (RAM, app CPU usage, battery/thermal temperature,
 * network connectivity, charging, and screen-interactive state) with zero simulated fallbacks.
 */
class DeviceMonitor(private val context: Context) {

    private var lastCpuTimeMs: Long = Process.getElapsedCpuTime()
    private var lastWallTimeMs: Long = SystemClock.elapsedRealtime()

    fun sample(): HardwareSnapshot {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        // Real process CPU usage normalized across available cores
        val nowCpu = Process.getElapsedCpuTime()
        val nowWall = SystemClock.elapsedRealtime()
        val deltaWall = (nowWall - lastWallTimeMs).coerceAtLeast(1L)
        val deltaCpu = (nowCpu - lastCpuTimeMs).coerceAtLeast(0L)
        lastCpuTimeMs = nowCpu
        lastWallTimeMs = nowWall
        val appCpuPercent = ((deltaCpu.toFloat() / (deltaWall.toFloat() * cores)) * 100f)
            .coerceIn(0f, 100f)

        // Real device RAM usage
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val usedRamMb = ((memInfo.totalMem - memInfo.availMem).coerceAtLeast(0L)) / (1024L * 1024L)

        // Real battery temperature & charging status (sticky broadcast)
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempCelsius = if (rawTemp != null && rawTemp != Int.MIN_VALUE && rawTemp > -200) {
            rawTemp / 10f
        } else {
            null
        }
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = plugged != 0

        // Thermal status (API 29+)
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermalLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Nominal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
                else -> "Unknown"
            }
        } else {
            if (tempCelsius != null && tempCelsius >= 45f) "Elevated" else "Nominal"
        }

        // Real internet connectivity status
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        val caps = if (activeNetwork != null) cm.getNetworkCapabilities(activeNetwork) else null
        val isConnected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val transport = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Online"
        }

        return HardwareSnapshot(
            cpuUsagePercent = appCpuPercent,
            cpuLabel = "App CPU",
            ramUsedMb = usedRamMb,
            ramTotalMb = totalRamMb,
            temperatureCelsius = tempCelsius,
            thermalStatusLabel = thermalLabel,
            isInternetConnected = isConnected,
            networkTransportLabel = transport,
            isCharging = isCharging,
            isScreenInteractive = powerManager.isInteractive,
            availableCores = cores
        )
    }
}
