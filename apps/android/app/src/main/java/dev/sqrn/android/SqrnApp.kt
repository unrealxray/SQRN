package dev.sqrn.android

import android.app.Application
import dev.sqrn.android.collector.FocusEnforcerService
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.sync.SyncWorker
import dev.sqrn.android.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SqrnApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val appContext = applicationContext

        appScope.launch {
            runCatching {
                val repo = SqrnRepository.getInstance(appContext)
                repo.onWidgetsNeedRefresh = {
                    WidgetUpdater.refreshAllWidgets(appContext)
                    WidgetUpdater.requestTileRefresh(appContext)
                }
                repo.onFocusStateChanged = { session ->
                    if (session != null && session.active) {
                        if (FocusEnforcerService.isRunning()) {
                            FocusEnforcerService.syncState(appContext)
                        } else {
                            FocusEnforcerService.start(appContext)
                        }
                    } else {
                        FocusEnforcerService.syncState(appContext)
                    }
                    WidgetUpdater.requestTileRefresh(appContext)
                }
                repo.initialize()
            }
        }

        runCatching {
            SyncWorker.schedulePeriodic(appContext)
        }
    }
}
