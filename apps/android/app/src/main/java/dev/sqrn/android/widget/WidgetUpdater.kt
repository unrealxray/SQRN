package dev.sqrn.android.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import dev.sqrn.android.collector.SqrnFocusTileService

object WidgetUpdater {

    fun refreshAllWidgets(context: Context) {
        val appContext = context.applicationContext
        refreshTop3Widgets(appContext)
        refreshDonutWidgets(appContext)
    }

    fun refreshTop3Widgets(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appContext, Top3WidgetProvider::class.java))
        if (ids.isEmpty()) return
        val intent = Intent(appContext, Top3WidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        }
        appContext.sendBroadcast(intent)
    }

    fun refreshDonutWidgets(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appContext, DonutWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val intent = Intent(appContext, DonutWidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        }
        appContext.sendBroadcast(intent)
    }

    fun requestTileRefresh(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, SqrnFocusTileService::class.java),
            )
        }
    }
}
