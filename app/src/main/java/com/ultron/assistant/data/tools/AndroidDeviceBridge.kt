package com.ultron.assistant.data.tools

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.MainDispatcher
import com.ultron.assistant.domain.tools.ContactMatch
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

    /* ---------------- contacts, calls, messages ---------------- */

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override suspend fun searchContacts(query: String, limit: Int): Result<List<ContactMatch>> =
        withContext(io) {
            if (query.isBlank()) return@withContext Result.success(emptyList())
            if (!hasPermission(android.Manifest.permission.READ_CONTACTS)) {
                return@withContext Result.failure(
                    SecurityException("Contacts permission is not granted. Open Ultron → Permissions → Contacts and allow it.")
                )
            }
            runCatching {
                val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("%${query.trim()}%")
                val matches = mutableListOf<ContactMatch>()
                context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numberIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (cursor.moveToNext() && matches.size < limit) {
                        val name = cursor.getString(nameIdx)?.trim().orEmpty()
                        val number = cursor.getString(numberIdx)?.trim().orEmpty()
                        if (name.isNotBlank() && number.isNotBlank() &&
                            matches.none { it.name.equals(name, true) && it.number == number }
                        ) {
                            matches += ContactMatch(name, number)
                        }
                    }
                }
                matches
            }
        }

    private suspend fun resolveNumber(nameOrNumber: String): Result<Pair<String?, String>> {
        val raw = nameOrNumber.trim()
        if (raw.isBlank()) return Result.failure(IllegalArgumentException("Who should I contact?"))
        val digits = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (digits.count { it.isDigit() } >= 5 && raw.none { it.isLetter() }) {
            return Result.success(null to digits)
        }
        val contacts = searchContacts(raw, 5).getOrElse { return Result.failure(it) }
        val best = contacts.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: contacts.firstOrNull { it.name.startsWith(raw, ignoreCase = true) }
            ?: contacts.firstOrNull()
            ?: return Result.failure(IllegalStateException("No contact matched \"$raw\"."))
        return Result.success(best.name to best.number)
    }

    override suspend fun call(nameOrNumber: String): DeviceActionResult {
        val resolved = resolveNumber(nameOrNumber).getOrElse {
            return DeviceActionResult(false, it.message ?: "Could not find that contact.")
        }
        val (name, number) = resolved
        val label = name ?: number
        return runCatching {
            val canCall = hasPermission(android.Manifest.permission.CALL_PHONE)
            val intent = if (canCall) {
                Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)))
            } else {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            if (canCall) DeviceActionResult(true, "Calling $label.", number)
            else DeviceActionResult(
                true,
                "Opened the dialer for $label. Direct calling needs the Phone permission (Permissions → Phone).",
                number
            )
        }.getOrElse {
            DeviceActionResult(false, "Could not start the call: ${it.message}")
        }
    }

    override suspend fun sendMessage(target: String, message: String, channel: String?): DeviceActionResult {
        if (message.isBlank()) return DeviceActionResult(false, "The message is empty.")
        val resolved = resolveNumber(target).getOrElse {
            return DeviceActionResult(false, it.message ?: "Could not find that contact.")
        }
        val (name, number) = resolved
        val label = name ?: number
        val where = channel?.trim()?.lowercase().orEmpty()
        return runCatching {
            when (where) {
                "whatsapp", "wa" -> {
                    val digits = number.filter { it.isDigit() }
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://wa.me/$digits?text=" + Uri.encode(message))
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    DeviceActionResult(true, "Opened WhatsApp for $label with the message prefilled — tap send.", number)
                }
                "email", "mail" -> {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                        .putExtra(Intent.EXTRA_TEXT, message)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    DeviceActionResult(true, "Opened email with the message prefilled — enter the address and send.", number)
                }
                "share", "any" -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(Intent.createChooser(intent, "Send with"))
                    DeviceActionResult(true, "Opened the share sheet with the message.", number)
                }
                "preview", "draft" -> {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
                        .putExtra("sms_body", message)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    DeviceActionResult(
                        true,
                        "Opened the message to $label with your text prefilled — tap send.",
                        number
                    )
                }
                else -> {
                    if (hasPermission(android.Manifest.permission.SEND_SMS)) {
                        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.getSystemService(SmsManager::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            SmsManager.getDefault()
                        }
                        sms.sendTextMessage(number, null, message, null, null)
                        DeviceActionResult(true, "SMS sent to $label.", number)
                    } else {
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
                            .putExtra("sms_body", message)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                        DeviceActionResult(
                            true,
                            "Opened the messaging app to $label with the text prefilled — tap send. " +
                                "Direct SMS needs the SMS permission.",
                            number
                        )
                    }
                }
            }
        }.getOrElse {
            DeviceActionResult(false, "Could not send the message: ${it.message}")
        }
    }

    /* ---------------- device controls ---------------- */

    override suspend fun controlDevice(action: String, value: Int?): DeviceActionResult = withContext(io) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return@withContext DeviceActionResult(false, "Audio service unavailable.")
        val act = action.trim().lowercase().replace('-', '_')
        fun mediaKey(keyCode: Int, name: String): DeviceActionResult {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            return DeviceActionResult(true, "$name sent to the active media player.", null)
        }
        runCatching {
            when (act) {
                "volume_up" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    val pct = (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 /
                        am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1))
                    DeviceActionResult(true, "Volume up ($pct%).")
                }
                "volume_down" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    val pct = (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 /
                        am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1))
                    DeviceActionResult(true, "Volume down ($pct%).")
                }
                "set_volume", "volume" -> {
                    val pct = (value ?: 50).coerceIn(0, 100)
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, max * pct / 100, AudioManager.FLAG_SHOW_UI)
                    DeviceActionResult(true, "Volume set to $pct%.")
                }
                "mute", "silent" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    DeviceActionResult(true, "Media muted.")
                }
                "unmute" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    DeviceActionResult(true, "Media unmuted.")
                }
                "ringer_silent" -> {
                    am.ringerMode = AudioManager.RINGER_MODE_SILENT
                    DeviceActionResult(true, "Ringer set to silent.")
                }
                "ringer_vibrate" -> {
                    am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    DeviceActionResult(true, "Ringer set to vibrate.")
                }
                "ringer_normal" -> {
                    am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    DeviceActionResult(true, "Ringer set to normal.")
                }
                "play", "media_play" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "Play")
                "pause", "media_pause" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Pause")
                "play_pause", "toggle" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play/pause")
                "next", "next_song" -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track")
                "previous", "prev" -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track")
                "brightness" -> {
                    val pct = (value ?: 50).coerceIn(1, 100)
                    if (!Settings.System.canWrite(context)) {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        DeviceActionResult(
                            false,
                            "Brightness needs the \"Modify system settings\" permission. " +
                                "I opened the screen where you can allow it, then ask me again."
                        )
                    } else {
                        val raw = (pct * 255 / 100).coerceIn(1, 255)
                        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, raw)
                        DeviceActionResult(true, "Brightness set to $pct%.")
                    }
                }
                "dnd_on", "do_not_disturb" -> {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (nm.isNotificationPolicyAccessGranted) {
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
                        DeviceActionResult(true, "Do Not Disturb is on.")
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        DeviceActionResult(
                            false,
                            "Do Not Disturb needs notification policy access. I opened the settings screen — allow Ultron there, then ask again."
                        )
                    }
                }
                "dnd_off" -> {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (nm.isNotificationPolicyAccessGranted) {
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                        DeviceActionResult(true, "Do Not Disturb is off.")
                    } else {
                        DeviceActionResult(false, "Do Not Disturb access is not granted; I cannot change it.")
                    }
                }
                else -> DeviceActionResult(
                    false,
                    "Unknown device action '$action'. Use volume_up, volume_down, set_volume, mute, unmute, " +
                        "ringer_silent, ringer_vibrate, ringer_normal, play, pause, next, previous, brightness, dnd_on, dnd_off."
                )
            }
        }.getOrElse { DeviceActionResult(false, "Device control failed: ${it.message}") }
    }

    /* ---------------- calendar & navigation ---------------- */

    override suspend fun manageCalendar(
        title: String,
        startMillis: Long?,
        durationMinutes: Int,
        location: String?,
        allDay: Boolean
    ): DeviceActionResult {
        if (title.isBlank()) return DeviceActionResult(false, "The event needs a title.")
        val begin = startMillis ?: System.currentTimeMillis() + 60 * 60 * 1000L
        val durationMs = durationMinutes.coerceIn(1, 24 * 60) * 60_000L
        return runCatching {
            val intent = Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + durationMs)
                .putExtra(CalendarContract.Events.ALL_DAY, allDay)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!location.isNullOrBlank()) intent.putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            context.startActivity(intent)
            DeviceActionResult(
                true,
                "Opened the calendar with \"$title\" prefilled. Confirm Save in the calendar app.",
                java.text.SimpleDateFormat("dd MMM yyyy HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(begin))
            )
        }.getOrElse {
            DeviceActionResult(false, "No calendar app accepted the event: ${it.message}")
        }
    }

    override suspend fun navigateTo(destination: String, mode: String?): DeviceActionResult {
        val dest = destination.trim()
        if (dest.isBlank()) return DeviceActionResult(false, "Where should I navigate?")
        val driving = mode?.trim()?.lowercase() in setOf("drive", "driving", "car")
        return runCatching {
            if (driving) {
                val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
                    .setPackage("com.google.android.apps.maps")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val handled = runCatching { context.startActivity(maps) }.isSuccess
                if (handled) return@runCatching DeviceActionResult(true, "Started navigation to $dest.", dest)
            }
            val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(geo)
            DeviceActionResult(true, "Opened the map for $dest.", dest)
        }.getOrElse {
            DeviceActionResult(false, "No map app could open '$dest': ${it.message}")
        }
    }
}
