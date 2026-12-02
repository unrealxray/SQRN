package dev.sqrn.android.collector

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.sqrn.android.MainActivity
import dev.sqrn.android.R
import dev.sqrn.android.data.model.FocusSessionModel
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.engine.RuleDecision
import dev.sqrn.android.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class FocusEnforcerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var lastNotificationSignature: String = ""
    private var lastDetectedForegroundPkg: String? = null
    private var lastHardBlockAtMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val initialNotification = buildNotification(session = null, language = Language.EN)
        startForegroundCompat(initialNotification)

        when (intent?.action) {
            ACTION_STOP_FOCUS -> {
                serviceScope.launch {
                    runCatching {
                        val repo = SqrnRepository.getInstance(applicationContext)
                        repo.initialize()
                        repo.stopFocusSession()
                        SoftNudgeOverlay.dismiss()
                        WidgetUpdater.refreshAllWidgets(applicationContext)
                        WidgetUpdater.requestTileRefresh(applicationContext)
                    }
                    stopServiceGracefully()
                }
                return START_NOT_STICKY
            }

            ACTION_SYNC -> {
                serviceScope.launch {
                    val repo = SqrnRepository.getInstance(applicationContext)
                    repo.initialize()
                    val active = repo.getActiveFocusSession()
                    val prefs = repo.getPreferences()
                    if (active == null || !active.active) {
                        WidgetUpdater.requestTileRefresh(applicationContext)
                        stopServiceGracefully()
                    } else {
                        updateNotificationIfChanged(active, prefs.language)
                        ensurePollingLoop()
                    }
                }
                return START_STICKY
            }

            else -> {
                ensurePollingLoop()
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        running = false
        loopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensurePollingLoop() {
        if (loopJob?.isActive == true) return
        loopJob = serviceScope.launch {
            val appContext = applicationContext
            val repo = SqrnRepository.getInstance(appContext)
            repo.initialize()

            while (isActive) {
                runCatching {
                    val prefs = repo.getPreferences()
                    val activeSession = repo.getActiveFocusSession()
                    val now = System.currentTimeMillis()

                    // Auto-complete timed Focus Session when deadline is reached
                    if (activeSession != null && activeSession.active) {
                        val endMs = activeSession.plannedEndUtcMs
                        if (endMs != null && now >= endMs) {
                            repo.stopFocusSession()
                            SoftNudgeOverlay.dismiss()
                            WidgetUpdater.refreshAllWidgets(appContext)
                            WidgetUpdater.requestTileRefresh(appContext)
                            stopServiceGracefully()
                            return@launch
                        }
                        updateNotificationIfChanged(activeSession, prefs.language)
                    } else {
                        updateNotificationIfChanged(null, prefs.language)
                    }

                    // Fallback polling when AccessibilityService is not enabled
                    if (!SqrnAccessibilityService.isEnabled(appContext) && isScreenInteractive(appContext)) {
                        val fgPkg = queryForegroundPackage(appContext)
                        if (fgPkg != null && !shouldIgnorePackage(appContext, fgPkg)) {
                            val decision = repo.evaluateForegroundApp(fgPkg)
                            when (decision) {
                                is RuleDecision.Allow -> {
                                    if (SoftNudgeOverlay.isShowing() && !SoftNudgeOverlay.isShowingFor(fgPkg)) {
                                        SoftNudgeOverlay.dismiss()
                                    }
                                }

                                is RuleDecision.SoftNudge -> {
                                    val label = repo.appInfoCache.getAppLabel(fgPkg, fgPkg)
                                    SoftNudgeOverlay.show(appContext, fgPkg, label, decision, prefs.language)
                                }

                                is RuleDecision.HardBlock -> {
                                    SoftNudgeOverlay.dismiss()
                                    if (now - lastHardBlockAtMs >= HARD_BLOCK_COOLDOWN_MS) {
                                        lastHardBlockAtMs = now
                                        if (!SqrnAccessibilityService.performHomeIfAvailable()) {
                                            goHomeFallback(appContext)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun queryForegroundPackage(context: Context): String? {
        if (!hasUsageStatsPermission(context)) {
            lastDetectedForegroundPkg = null
            return null
        }
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(now - USAGE_QUERY_WINDOW_MS, now) }.getOrNull()
            ?: return lastDetectedForegroundPkg

        val event = UsageEvents.Event()
        var latestPkg: String? = null
        var sawScreenOff = false

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isResumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            val isScreenOff = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                event.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE

            when {
                isResumed -> {
                    if (!event.packageName.isNullOrBlank()) {
                        latestPkg = event.packageName
                        sawScreenOff = false
                    }
                }

                isScreenOff -> {
                    latestPkg = null
                    sawScreenOff = true
                }
            }
        }

        if (latestPkg != null) {
            lastDetectedForegroundPkg = latestPkg
            return latestPkg
        }
        if (sawScreenOff) {
            lastDetectedForegroundPkg = null
            return null
        }
        return lastDetectedForegroundPkg
    }

    private fun shouldIgnorePackage(context: Context, packageName: String): Boolean {
        if (packageName == context.packageName) return true
        if (packageName == "android" || packageName == "com.android.systemui") return true
        val homePkg = resolveHomeLauncherPackage(context)
        return homePkg != null && packageName == homePkg
    }

    private fun resolveHomeLauncherPackage(context: Context): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrNull()
        return resolved?.activityInfo?.packageName
    }

    private fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    private fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "SQRN Focus Session",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Active focus timer and gentle app-limit reminder status"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun updateNotificationIfChanged(session: FocusSessionModel?, language: Language) {
        val remainingMin = session?.plannedEndUtcMs?.let { endMs ->
            val rem = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
            ((rem + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
        }
        val sig = "${session?.sessionId}|${session?.active}|$remainingMin|${language.wire}"
        if (sig == lastNotificationSignature) return
        lastNotificationSignature = sig

        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.notify(NOTIFICATION_ID, buildNotification(session, language))
        }
    }

    private fun buildNotification(session: FocusSessionModel?, language: Language): Notification {
        val isRu = language == Language.RU
        val title = if (session != null && session.active) {
            val endMs = session.plannedEndUtcMs
            if (endMs != null) {
                val remMs = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
                val remMin = ((remMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                if (isRu) "Фокус активен · ${remMin}м" else "Focus active · ${remMin}m left"
            } else {
                if (isRu) "Фокус-сессия активна" else "Focus session active"
            }
        } else {
            if (isRu) "SQRN Фокус готов" else "SQRN Focus active"
        }

        val body = if (isRu) {
            "Защита от отвлекающих приложений включена"
        } else {
            "App-limit guard is active"
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("sqrn_tab", "focus")
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_FOCUS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, FocusEnforcerService::class.java).apply {
            action = ACTION_STOP_FOCUS
        }
        val stopPending = PendingIntent.getService(
            this,
            REQUEST_STOP_FOCUS,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopLabel = if (isRu) "Стоп" else "Stop"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_focus)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, stopLabel, stopPending)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun stopServiceGracefully() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    companion object {
        const val CHANNEL_ID = "sqrn_focus_enforcer"
        const val NOTIFICATION_ID = 4102

        const val ACTION_START = "dev.sqrn.android.action.FOCUS_ENFORCER_START"
        const val ACTION_STOP_FOCUS = "dev.sqrn.android.action.FOCUS_ENFORCER_STOP_FOCUS"
        const val ACTION_SYNC = "dev.sqrn.android.action.FOCUS_ENFORCER_SYNC"

        private const val REQUEST_OPEN_FOCUS = 41021
        private const val REQUEST_STOP_FOCUS = 41022
        private const val POLL_INTERVAL_MS = 2_000L
        private const val USAGE_QUERY_WINDOW_MS = 120_000L
        private const val HARD_BLOCK_COOLDOWN_MS = 1_200L

        @Volatile
        private var running: Boolean = false

        fun isRunning(): Boolean = running

        fun start(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, FocusEnforcerService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, FocusEnforcerService::class.java))
            }
        }

        fun syncState(context: Context) {
            val appContext = context.applicationContext
            if (!running) return
            val intent = Intent(appContext, FocusEnforcerService::class.java).apply {
                action = ACTION_SYNC
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }
        }

        fun goHomeFallback(context: Context) {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.applicationContext.startActivity(homeIntent)
            }
        }
    }
}
