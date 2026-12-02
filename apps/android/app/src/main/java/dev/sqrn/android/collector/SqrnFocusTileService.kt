package dev.sqrn.android.collector

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.sqrn.android.R
import dev.sqrn.android.data.model.FocusSessionModel
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SqrnFocusTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val appContext = applicationContext
        serviceScope.launch {
            runCatching {
                val repo = SqrnRepository.getInstance(appContext)
                repo.initialize()
                val prefs = repo.getPreferences()
                val current = repo.getActiveFocusSession()

                val updatedSession: FocusSessionModel? = if (current == null || !current.active) {
                    val started = repo.startFocusSession(durationMin = prefs.defaultFocusDurationMin)
                    FocusEnforcerService.start(appContext)
                    started
                } else {
                    repo.stopFocusSession()
                    SoftNudgeOverlay.dismiss()
                    FocusEnforcerService.syncState(appContext)
                    null
                }

                applyTileState(updatedSession, prefs.language)
                WidgetUpdater.refreshAllWidgets(appContext)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        val appContext = applicationContext
        serviceScope.launch {
            runCatching {
                val repo = SqrnRepository.getInstance(appContext)
                repo.initialize()
                val prefs = repo.getPreferences()
                val active = repo.getActiveFocusSession()
                applyTileState(active, prefs.language)
            }
        }
    }

    private suspend fun applyTileState(session: FocusSessionModel?, language: Language) {
        withContext(Dispatchers.Main) {
            val tile = qsTile ?: return@withContext
            val isRu = language == Language.RU
            val labelText = if (isRu) "SQRN Фокус" else "SQRN Focus"

            tile.label = labelText
            tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_tile_focus)

            if (session != null && session.active) {
                tile.state = Tile.STATE_ACTIVE
                val subtitleText = formatRemainingSubtitle(session, isRu)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = subtitleText
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    tile.contentDescription = "$labelText, $subtitleText"
                }
            } else {
                tile.state = Tile.STATE_INACTIVE
                val offText = if (isRu) "Выкл" else "Off"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = offText
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    tile.contentDescription = "$labelText, $offText"
                }
            }
            tile.updateTile()
        }
    }

    private fun formatRemainingSubtitle(session: FocusSessionModel, isRu: Boolean): String {
        val endMs = session.plannedEndUtcMs
        if (endMs == null) {
            return if (isRu) "Активен" else "Active"
        }
        val remainingMs = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val remainingMin = ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
        return if (isRu) "${remainingMin}м" else "${remainingMin}m left"
    }

    companion object {
        fun requestAddTileToShade(
            context: Context,
            onResult: ((Boolean) -> Unit)? = null,
        ) {
            val appContext = context.applicationContext
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                onResult?.invoke(false)
                return
            }
            val statusBarManager = appContext.getSystemService(StatusBarManager::class.java)
            if (statusBarManager == null) {
                onResult?.invoke(false)
                return
            }
            val label = runCatching { appContext.getString(R.string.qs_tile_focus_label) }
                .getOrDefault("SQRN Focus")
            val component = ComponentName(appContext, SqrnFocusTileService::class.java)
            val icon = Icon.createWithResource(appContext, R.drawable.ic_tile_focus)

            runCatching {
                statusBarManager.requestAddTileService(
                    component,
                    label,
                    icon,
                    appContext.mainExecutor,
                ) { resultCode ->
                    val added = resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                        resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                    onResult?.invoke(added)
                }
            }.onFailure {
                onResult?.invoke(false)
            }
        }
    }
}
