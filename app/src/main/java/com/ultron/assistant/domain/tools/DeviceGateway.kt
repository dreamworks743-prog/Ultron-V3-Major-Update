package com.ultron.assistant.domain.tools

data class DeviceStatusSnapshot(
    val deviceModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val batteryPercent: Int,
    val charging: Boolean,
    val networkTransport: String,
    val appUsedRamMb: Long,
    val appMaxRamMb: Long
)

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class DeviceActionResult(
    val ok: Boolean,
    val message: String,
    val detail: String? = null
)

/**
 * Clean boundary between Ultron's domain tools / fast-action router and Android OS APIs.
 */
interface DeviceGateway {
    suspend fun status(): DeviceStatusSnapshot
    suspend fun listApps(limit: Int = 50): List<InstalledAppInfo>
    suspend fun launchApp(nameOrPackage: String): DeviceActionResult
    suspend fun openUrl(rawUrl: String): DeviceActionResult
    suspend fun openWebSearch(query: String): DeviceActionResult
    suspend fun setTimer(seconds: Int, label: String = "Ultron timer"): DeviceActionResult
    suspend fun setAlarm(hour: Int, minute: Int, label: String = "Ultron alarm"): DeviceActionResult
    suspend fun readClipboard(): DeviceActionResult
    suspend fun copyClipboard(text: String): DeviceActionResult
    suspend fun openSettings(section: String? = null): DeviceActionResult
    suspend fun setFlashlight(enabled: Boolean): DeviceActionResult
}
