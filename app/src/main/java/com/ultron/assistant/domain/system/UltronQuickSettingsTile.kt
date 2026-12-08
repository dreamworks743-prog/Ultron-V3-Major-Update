package com.ultron.assistant.domain.system

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import com.ultron.assistant.core.common.UltronLog

/**
 * Quick Settings tile: one-tap access to Ultron voice. Visible, user-placed.
 * User adds the tile via system Settings → Quick Settings.
 */
class UltronQuickSettingsTile : TileService() {

    override fun onClick() {
        super.onClick()
        UltronLog.i(TAG) { "Quick Settings tile clicked" }

        val intent = Intent(applicationContext, UltronTileActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // API 34+: startActivityAndCollapse takes a PendingIntent
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private val TAG = "UltronQsTile"
    }
}

// Declared in manifest as a simple stub activity that just brings Ultron to front.
class UltronTileActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
