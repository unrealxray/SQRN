package dev.sqrn.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import dev.sqrn.android.MainActivity
import dev.sqrn.android.R
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.repo.SqrnRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class Top3WidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = SqrnRepository.getInstance(appContext)
                repo.initialize()
                runCatching { repo.refreshUsageStats() }
                val (dayStats, prefs) = repo.getTodaySnapshotForWidgets()
                appWidgetIds.forEach { widgetId ->
                    val options = appWidgetManager.getAppWidgetOptions(widgetId)
                    pushWidget(
                        context = appContext,
                        appWidgetManager = appWidgetManager,
                        appWidgetId = widgetId,
                        options = options,
                        dayStats = dayStats,
                        prefs = prefs,
                        repo = repo,
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = SqrnRepository.getInstance(appContext)
                repo.initialize()
                val (dayStats, prefs) = repo.getTodaySnapshotForWidgets()
                pushWidget(
                    context = appContext,
                    appWidgetManager = appWidgetManager,
                    appWidgetId = appWidgetId,
                    options = newOptions,
                    dayStats = dayStats,
                    prefs = prefs,
                    repo = repo,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { widgetId ->
            Top3WidgetPrefs.delete(context.applicationContext, widgetId)
        }
    }

    companion object {
        private const val DEFAULT_WIDTH_DP = 168
        private const val DEFAULT_HEIGHT_DP = 168
        private const val REQUEST_CODE_OFFSET = 10_000

        suspend fun updateSingleWidget(context: Context, appWidgetId: Int) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext) ?: return
            val repo = SqrnRepository.getInstance(appContext)
            repo.initialize()
            runCatching { repo.refreshUsageStats() }
            val (dayStats, prefs) = repo.getTodaySnapshotForWidgets()
            val options = manager.getAppWidgetOptions(appWidgetId)
            pushWidget(
                context = appContext,
                appWidgetManager = manager,
                appWidgetId = appWidgetId,
                options = options,
                dayStats = dayStats,
                prefs = prefs,
                repo = repo,
            )
        }

        private fun pushWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle?,
            dayStats: DayStats,
            prefs: UiPreferencesModel,
            repo: SqrnRepository,
        ) {
            val (widthPx, heightPx) = resolveWidgetSizePx(context, options)
            val style = Top3WidgetPrefs.load(context, appWidgetId)
            val bitmap = DonutBitmapRenderer.renderTop3WidgetBitmap(
                context = context,
                widthPx = widthPx,
                heightPx = heightPx,
                dayStats = dayStats,
                prefs = prefs,
                widgetStyle = style,
                appInfoCache = repo.appInfoCache,
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("sqrn_tab", "activity")
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OFFSET + appWidgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val views = RemoteViews(context.packageName, R.layout.widget_top3).apply {
                setImageViewBitmap(R.id.widget_canvas_image, bitmap)
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun resolveWidgetSizePx(context: Context, options: Bundle?): Pair<Int, Int> {
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val widthDp = if (options != null) {
                val raw = if (isLandscape) {
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
                } else {
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                }
                if (raw > 0) raw else DEFAULT_WIDTH_DP
            } else {
                DEFAULT_WIDTH_DP
            }
            val heightDp = if (options != null) {
                val raw = if (isLandscape) {
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                } else {
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                }
                if (raw > 0) raw else DEFAULT_HEIGHT_DP
            } else {
                DEFAULT_HEIGHT_DP
            }
            return (widthDp * density).roundToInt() to (heightDp * density).roundToInt()
        }
    }
}
