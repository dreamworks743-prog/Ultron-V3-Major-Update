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

data class ContactMatch(
    val name: String,
    val number: String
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

    /** Reads the address book. Fails with a permission message when not granted. */
    suspend fun searchContacts(query: String, limit: Int = 5): Result<List<ContactMatch>>

    /** Places a call by contact name or raw number, dialling as a fallback. */
    suspend fun call(nameOrNumber: String): DeviceActionResult

    /** Sends a message through SMS, WhatsApp, email, or the system share sheet. */
    suspend fun sendMessage(target: String, message: String, channel: String? = null): DeviceActionResult

    /** Volume, brightness, ringer and media transport keys. */
    suspend fun controlDevice(action: String, value: Int? = null): DeviceActionResult

    /** Opens the system calendar with a prefilled event the user confirms. */
    suspend fun manageCalendar(
        title: String,
        startMillis: Long?,
        durationMinutes: Int,
        location: String?,
        allDay: Boolean
    ): DeviceActionResult

    /** Opens turn-by-turn navigation or a map search. */
    suspend fun navigateTo(destination: String, mode: String? = null): DeviceActionResult
}
