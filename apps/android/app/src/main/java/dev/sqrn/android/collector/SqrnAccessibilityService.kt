package dev.sqrn.android.collector

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.engine.RuleDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Lightweight user-space AccessibilityService used solely for instant foreground package transitions.
 * Never reads screen text, notifications, or accessibility node trees.
 */
class SqrnAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastEvaluatedPackage: String? = null

    @Volatile
    private var lastEvaluatedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (shouldIgnorePackage(pkg)) return

        val now = System.currentTimeMillis()
        if (pkg == lastEvaluatedPackage && (now - lastEvaluatedAtMs) < SAME_PKG_DEBOUNCE_MS) {
            return
        }
        lastEvaluatedPackage = pkg
        lastEvaluatedAtMs = now

        val appContext = applicationContext
        serviceScope.launch {
            runCatching {
                val repo = SqrnRepository.getInstance(appContext)
                repo.initialize()
                val decision = repo.evaluateForegroundApp(pkg)
                when (decision) {
                    is RuleDecision.Allow -> {
                        if (SoftNudgeOverlay.isShowing() && !SoftNudgeOverlay.isShowingFor(pkg)) {
                            SoftNudgeOverlay.dismiss()
                        }
                    }

                    is RuleDecision.SoftNudge -> {
                        val prefs = repo.getPreferences()
                        val label = repo.appInfoCache.getAppLabel(pkg, pkg)
                        SoftNudgeOverlay.show(appContext, pkg, label, decision, prefs.language)
                    }

                    is RuleDecision.HardBlock -> {
                        SoftNudgeOverlay.dismiss()
                        val sentHome = performGlobalAction(GLOBAL_ACTION_HOME)
                        if (!sentHome) {
                            FocusEnforcerService.goHomeFallback(appContext)
                        }
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        // No ongoing speech or node inspection to interrupt.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (activeInstance === this) {
            activeInstance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun shouldIgnorePackage(pkg: String): Boolean {
        if (pkg == packageName) return true
        if (pkg == "android" || pkg == "com.android.systemui") return true

        val homePkg = resolveHomeLauncherPackage()
        if (homePkg != null && pkg == homePkg) return true

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val isKeyboard = runCatching {
            imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        }.getOrDefault(false)
        return isKeyboard
    }

    private fun resolveHomeLauncherPackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrNull()
        return resolved?.activityInfo?.packageName
    }

    companion object {
        private const val SAME_PKG_DEBOUNCE_MS = 350L

        @Volatile
        private var activeInstance: SqrnAccessibilityService? = null

        fun performHomeIfAvailable(): Boolean {
            return runCatching {
                activeInstance?.performGlobalAction(GLOBAL_ACTION_HOME) == true
            }.getOrDefault(false)
        }

        fun isEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val appContext = context.applicationContext
            return runCatching {
                val enabledFlag = Settings.Secure.getInt(
                    appContext.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0,
                )
                if (enabledFlag != 1) return@runCatching false

                val rawList = Settings.Secure.getString(
                    appContext.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ) ?: return@runCatching false

                val expected = ComponentName(appContext, SqrnAccessibilityService::class.java)
                val full = expected.flattenToString()
                val short = expected.flattenToShortString()

                rawList.split(':').any { entry ->
                    entry.equals(full, ignoreCase = true) || entry.equals(short, ignoreCase = true)
                }
            }.getOrDefault(false)
        }
    }
}
