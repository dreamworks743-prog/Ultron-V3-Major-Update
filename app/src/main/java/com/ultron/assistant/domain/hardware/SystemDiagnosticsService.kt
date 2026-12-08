package com.ultron.assistant.domain.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.ultron.assistant.core.common.UltronEmoji
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct System Diagnostics — Zero UI Taps.
 *
 * Inspects device performance metrics natively in real-time:
 *   - RAM: Active memory usage (MB) and free buffer capacity
 *   - Storage: Total internal ROM (GB), available space, filesystem health
 *   - Thermals & Battery: Core battery temperature (°C), capacity %, charging state
 *
 * Voice-queryable: "Jarvis, system diagnostics" or "How much RAM is free?"
 *
 * All data is read locally — nothing leaves the phone.
 */
@Singleton
class SystemDiagnosticsService @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val _scanning = androidx.lifecycle.MutableLiveData(false)
    val scanning: androidx.lifecycle.LiveData<Boolean> = _scanning

    /** Get full system diagnostics report. */
    suspend fun getDiagnostics(): SystemDiagnostics {
        _scanning.value = true
        return try {
            val ram = getRamInfo()
            val storage = getStorageInfo()
            val battery = getBatteryInfo()
            val thermals = getThermalInfo()
            val device = getDeviceInfo()

            UltronLog.i(TAG) { "System diagnostics gathered" }

            SystemDiagnostics(
                memory = ram,
                storage = storage,
                battery = battery,
                thermals = thermals,
                device = device
            )
        } catch (e: Exception) {
            UltronLog.w(TAG, e) { "Diagnostics failed" }
            throw e
        } finally {
            _scanning.value = false
        }
    }

    /** Get a short spoken summary for voice response. */
    suspend fun getSpokenSummary(): String {
        val diag = getDiagnostics()
        return "${UltronEmoji.DEVICE} System diagnostics: ${diag.device.manufacturer} ${diag.device.model}, " +
            "Android ${diag.device.androidVersion}. RAM: ${diag.memory.totalMb}MB total, ${diag.memory.freeMb}MB free. " +
            "Storage: ${diag.storage.totalGb}GB total, ${diag.storage.availableGb}GB available. " +
            "Battery: ${diag.battery.levelPercent}%${if (diag.battery.isCharging) " (charging)" else ""}. " +
            "Temperature: ${diag.thermals.batteryCelsius}°C."
    }

    private fun getRamInfo(): RamInfo {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        return RamInfo(
            totalMb = (memoryInfo.totalMem / 1024 / 1024).toInt(),
            availableMb = (memoryInfo.availMem / 1024 / 1024).toInt(),
            freeMb = (memoryInfo.availMem / 1024 / 1024).toInt(),
            lowMemory = memoryInfo.lowMemory
        )
    }

    private fun getStorageInfo(): StorageInfo {
        val root = Environment.getRootDirectory()
        val dataDir = Environment.getDataDirectory()

        val rootStats = StatFs(root.path)
        val dataStats = StatFs(dataDir.path)

        val totalBytes = dataStats.blockCountLong * dataStats.blockSizeLong
        val availableBytes = dataStats.availableBlocksLong * dataStats.blockSizeLong

        return StorageInfo(
            totalGb = (totalBytes / 1024 / 1024 / 1024).toInt(),
            availableGb = (availableBytes / 1024 / 1024 / 1024).toInt(),
            usedGb = ((totalBytes - availableBytes) / 1024 / 1024 / 1024).toInt()
        )
    }

    private fun getBatteryInfo(): BatteryInfo {
        val batteryIntent = ContextCompat.registerReceiver(
            context,
            null,
            android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        ) ?: return BatteryInfo(0, false, 0f, 0)

        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val percent = (level * 100 / scale)
        val isCharging = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
        val temp = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0f
        val voltage = batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)

        return BatteryInfo(percent, isCharging, temp, voltage)
    }

    private fun getThermalInfo(): ThermalInfo {
        val battery = getBatteryInfo()
        return ThermalInfo(
            batteryCelsius = battery.temperatureCelsius,
            throttling = false // Would require thermal headroom API on API 31+
        )
    }

    private fun getDeviceInfo(): DeviceInfo {
        return DeviceInfo(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            hardware = Build.HARDWARE,
            board = Build.BOARD
        )
    }

    companion object {
        private const val TAG = "SystemDiagnostics"
    }
}

/** RAM memory information. */
data class RamInfo(
    val totalMb: Int,
    val availableMb: Int,
    val freeMb: Int,
    val lowMemory: Boolean
)

/** Storage information. */
data class StorageInfo(
    val totalGb: Int,
    val availableGb: Int,
    val usedGb: Int
)

/** Battery information. */
data class BatteryInfo(
    val levelPercent: Int,
    val isCharging: Boolean,
    val temperatureCelsius: Float,
    val voltageMillivolts: Int
)

/** Thermal information. */
data class ThermalInfo(
    val batteryCelsius: Float,
    val throttling: Boolean
)

/** Device identification. */
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val hardware: String,
    val board: String
)

/** Complete system diagnostics. */
data class SystemDiagnostics(
    val memory: RamInfo,
    val storage: StorageInfo,
    val battery: BatteryInfo,
    val thermals: ThermalInfo,
    val device: DeviceInfo
)
