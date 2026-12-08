package com.ultron.assistant.data.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.MainDispatcher
import com.ultron.assistant.domain.tools.DeviceActionResult
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.DeviceStatusSnapshot
import com.ultron.assistant.domain.tools.InstalledAppInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidDeviceBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher
) : DeviceGateway {

    override suspend fun status(): DeviceStatusSnapshot = withContext(io) {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
        val bStatus = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) ?: -1
        val charging = bStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            bStatus == BatteryManager.BATTERY_STATUS_FULL

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val network = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMb = rt.maxMemory() / (1024 * 1024)
        DeviceStatusSnapshot(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            sdkInt = Build.VERSION.SDK_INT,
            batteryPercent = pct,
            charging = charging,
            networkTransport = network,
            appUsedRamMb = usedMb,
            appMaxRamMb = maxMb
        )
    }

    override suspend fun listApps(limit: Int): List<InstalledAppInfo> = withContext(io) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                InstalledAppInfo(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .take(limit)
    }

    override suspend fun launchApp(nameOrPackage: String): DeviceActionResult = withContext(io) {
        val query = nameOrPackage.trim()
        if (query.isBlank()) {
            return@withContext DeviceActionResult(false, "Please specify which app to open.")
        }
        val pm = context.packageManager
        val directIntent = pm.getLaunchIntentForPackage(query)
        val matchedApp: InstalledAppInfo?
        val launchIntent = if (directIntent != null) {
            matchedApp = InstalledAppInfo(query, query)
            directIntent
        } else {
            val installed = listApps(200)
            val lower = query.lowercase()
            val pick = installed.firstOrNull { it.label.equals(query, ignoreCase = true) }
                ?: installed.firstOrNull { it.label.lowercase().startsWith(lower) }
                ?: installed.firstOrNull { it.label.lowercase().contains(lower) }
                ?: installed.firstOrNull { it.packageName.lowercase().contains(lower) }
            matchedApp = pick
            pick?.let { pm.getLaunchIntentForPackage(it.packageName) }
        }

        if (launchIntent == null || matchedApp == null) {
            val suggestions = listApps(150)
                .filter { it.label.contains(query.take(3), ignoreCase = true) }
                .take(4)
                .joinToString { it.label }
            val detail = if (suggestions.isNotBlank()) "Similar apps: $suggestions" else null
            return@withContext DeviceActionResult(false, "Could not find an installed app matching '$query'.", detail)
        }

        runCatching {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        }.fold(
            onSuccess = {
                DeviceActionResult(true, "Opened ${matchedApp.label}.", matchedApp.packageName)
            },
            onFailure = { err ->
                DeviceActionResult(false, "Could not launch ${matchedApp.label}: ${err.message}")
            }
        )
    }

    override suspend fun openUrl(rawUrl: String): DeviceActionResult {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return DeviceActionResult(false, "URL is empty.")
        val normalized = if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean"
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.fold(
            onSuccess = { DeviceActionResult(true, "Opened $normalized in your browser.", normalized) },
            onFailure = { DeviceActionResult(false, "Could not open URL: ${it.message}") }
        )
    }

    override suspend fun openWebSearch(query: String): DeviceActionResult {
        val clean = query.trim()
        if (clean.isBlank()) return DeviceActionResult(false, "Give me a search query.")
        val url = "https://www.google.com/search?q=" + Uri.encode(clean)
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.fold(
            onSuccess = { DeviceActionResult(true, "Opened web search for \"$clean\".", url) },
            onFailure = { DeviceActionResult(false, "Could not open browser search: ${it.message}") }
        )
    }

    override suspend fun setTimer(seconds: Int, label: String): DeviceActionResult {
        if (seconds <= 0) return DeviceActionResult(false, "Timer duration must be greater than 0 seconds.")
        return runCatching {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Ultron timer" })
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.fold(
            onSuccess = {
                val human = when {
                    seconds % 3600 == 0 -> "${seconds / 3600}h"
                    seconds % 60 == 0 -> "${seconds / 60}m"
                    else -> "${seconds}s"
                }
                DeviceActionResult(true, "Set timer for $human ($label).", "${seconds}s")
            },
            onFailure = { DeviceActionResult(false, "Could not open clock timer: ${it.message}") }
        )
    }

    override suspend fun setAlarm(hour: Int, minute: Int, label: String): DeviceActionResult {
        if (hour !in 0..23 || minute !in 0..59) {
            return DeviceActionResult(false, "Alarm time must use 24h HH:MM (e.g. 07:30 or 19:45).")
        }
        return runCatching {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Ultron alarm" })
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.fold(
            onSuccess = {
                val formatted = "%02d:%02d".format(hour, minute)
                DeviceActionResult(true, "Set alarm for $formatted ($label).", formatted)
            },
            onFailure = { DeviceActionResult(false, "Could not set alarm: ${it.message}") }
        )
    }

    override suspend fun readClipboard(): DeviceActionResult = withContext(mainDispatcher) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (clip.isBlank()) DeviceActionResult(true, "Clipboard is empty.", "")
            else DeviceActionResult(true, clip.take(2000), clip.length.toString())
        }.getOrElse {
            DeviceActionResult(false, "Could not read clipboard: ${it.message}")
        }
    }

    override suspend fun copyClipboard(text: String): DeviceActionResult = withContext(mainDispatcher) {
        if (text.isBlank()) return@withContext DeviceActionResult(false, "Nothing to copy.")
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Ultron", text))
            DeviceActionResult(true, "Copied to clipboard.", "${text.length} chars")
        }.getOrElse {
            DeviceActionResult(false, "Could not copy to clipboard: ${it.message}")
        }
    }

    override suspend fun openSettings(section: String?): DeviceActionResult {
        val action = when (section?.trim()?.lowercase()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "sound", "audio", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            else -> Settings.ACTION_SETTINGS
        }
        return runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.fold(
            onSuccess = { DeviceActionResult(true, "Opened ${section ?: "device"} settings.") },
            onFailure = { DeviceActionResult(false, "Could not open settings: ${it.message}") }
        )
    }

    override suspend fun setFlashlight(enabled: Boolean): DeviceActionResult = withContext(io) {
        runCatching {
            val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camMgr.cameraIdList.firstOrNull { id ->
                val chars = camMgr.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: camMgr.cameraIdList.firstOrNull { id ->
                camMgr.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return@withContext DeviceActionResult(false, "No camera flashlight found on this device.")

            camMgr.setTorchMode(cameraId, enabled)
            DeviceActionResult(true, if (enabled) "Flashlight turned on." else "Flashlight turned off.")
        }.getOrElse {
            DeviceActionResult(false, "Could not toggle flashlight: ${it.message}")
        }
    }
}
