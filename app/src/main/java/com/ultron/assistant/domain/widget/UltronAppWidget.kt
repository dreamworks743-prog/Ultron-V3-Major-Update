package com.ultron.assistant.domain.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.ultron.assistant.R

/**
 * Home-screen widget: mic button + last answer. Visible, user-placed.
 * Always dismissable/disdisableable by the user.
 */
class UltronAppWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.ultron_widget)
            views.setOnClickPendingIntent(
                R.id.widgetMic,
                buildButtonPendingIntent(context, appWidgetId, "MIC")
            )
            views.setOnClickPendingIntent(
                R.id.widgetLastAnswer,
                buildButtonPendingIntent(context, appWidgetId, "ANSWER")
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun buildButtonPendingIntent(context: Context, appWidgetId: Int, action: String): android.app.PendingIntent {
        val intent = android.content.Intent(context, UltronAppWidget::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        }
        return android.app.PendingIntent.getBroadcast(
            context, appWidgetId.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onReceive(context: Context, intent: android.content.Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(context)

        when (action) {
            "MIC" -> {
                // Open Ultron chat with voice input ready.
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) context.startActivity(launch)
            }
            "ANSWER" -> {
                // Show last answer — handled by the app when opened.
            }
        }
    }
}
