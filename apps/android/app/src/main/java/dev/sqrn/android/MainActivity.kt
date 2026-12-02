package dev.sqrn.android

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.MainTab
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.ui.activity.ActivityScreen
import dev.sqrn.android.ui.focus.FocusScreen
import dev.sqrn.android.ui.settings.SettingsScreen
import dev.sqrn.android.ui.theme.LocalSqrnColors
import dev.sqrn.android.ui.theme.SqrnTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val intentTabFlow = MutableStateFlow<Pair<Long, MainTab>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialTab = resolveTabFromIntent(intent) ?: MainTab.ACTIVITY
        val repo = SqrnRepository.getInstance(applicationContext)

        setContent {
            val prefs by repo.observePreferences().collectAsStateWithLifecycle(
                initialValue = UiPreferencesModel(),
            )
            val devices by repo.observeDevices().collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val categories by repo.observeCategories().collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val overrides by repo.observeAppOverrides().collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val focusRules by repo.observeFocusRules().collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val privacyRules by repo.observePrivacyRules().collectAsStateWithLifecycle(
                initialValue = emptyList(),
            )
            val activeSession by repo.observeActiveFocusSession().collectAsStateWithLifecycle(
                initialValue = null,
            )
            val syncStatus by repo.syncStatus.collectAsStateWithLifecycle()

            var currentTab by rememberSaveable { mutableStateOf(initialTab) }
            val pendingIntentTab by intentTabFlow.collectAsStateWithLifecycle()

            LaunchedEffect(pendingIntentTab) {
                pendingIntentTab?.second?.let { target ->
                    currentTab = target
                }
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            DisposableEffect(lifecycleOwner, repo) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        scope.launch {
                            runCatching { repo.refreshUsageStats() }
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            BackHandler(enabled = currentTab != MainTab.ACTIVITY) {
                currentTab = MainTab.ACTIVITY
            }

            SqrnTheme(themePreference = prefs.theme) {
                val colors = LocalSqrnColors.current

                LaunchedEffect(colors.isDark) {
                    val barStyle = if (colors.isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle,
                    )
                }

                val isFocusActive = activeSession?.active == true
                val destinations = remember(prefs.language) {
                    val isRu = prefs.language == Language.RU
                    listOf(
                        NavDestination(
                            tab = MainTab.ACTIVITY,
                            label = if (isRu) "Активность" else "Activity",
                            icon = Icons.Rounded.BarChart,
                        ),
                        NavDestination(
                            tab = MainTab.FOCUS,
                            label = if (isRu) "Фокус" else "Focus",
                            icon = Icons.Rounded.Timer,
                        ),
                        NavDestination(
                            tab = MainTab.SETTINGS,
                            label = if (isRu) "Настройки" else "Settings",
                            icon = Icons.Rounded.Settings,
                        ),
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bg),
                ) {
                    val useNavigationRail = maxWidth >= 600.dp

                    val screenContent: @Composable () -> Unit = {
                        when (currentTab) {
                            MainTab.ACTIVITY -> ActivityScreen(
                                repo = repo,
                                prefs = prefs,
                                devices = devices,
                                categories = categories,
                                overrides = overrides,
                                onOpenUsageSettings = { openUsageAccessSettings() },
                            )

                            MainTab.FOCUS -> FocusScreen(
                                repo = repo,
                                prefs = prefs,
                                categories = categories,
                                overrides = overrides,
                                rules = focusRules,
                                activeSession = activeSession,
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                repo = repo,
                                prefs = prefs,
                                devices = devices,
                                categories = categories,
                                overrides = overrides,
                                privacyRules = privacyRules,
                                syncStatus = syncStatus,
                            )
                        }
                    }

                    if (useNavigationRail) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            NavigationRail(
                                containerColor = colors.surface,
                                contentColor = colors.ink,
                                windowInsets = WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Vertical + WindowInsetsSides.Start,
                                ),
                                header = {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = "SQRN",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.brand,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                },
                            ) {
                                destinations.forEach { dest ->
                                    val selected = currentTab == dest.tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = dest.tab },
                                        icon = {
                                            NavDestinationIcon(
                                                icon = dest.icon,
                                                showActiveDot = dest.tab == MainTab.FOCUS && isFocusActive,
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = dest.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = colors.brand,
                                            selectedTextColor = colors.brand,
                                            indicatorColor = colors.brand.copy(alpha = if (colors.isDark) 0.20f else 0.14f),
                                            unselectedIconColor = colors.ink2,
                                            unselectedTextColor = colors.ink2,
                                        ),
                                    )
                                }
                            }
                            VerticalDivider(
                                modifier = Modifier.fillMaxHeight(),
                                thickness = 1.dp,
                                color = colors.line,
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .windowInsetsPadding(
                                        WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom,
                                        )
                                    ),
                            ) {
                                screenContent()
                            }
                        }
                    } else {
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = colors.bg,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            bottomBar = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(thickness = 1.dp, color = colors.line)
                                    NavigationBar(
                                        containerColor = colors.surface,
                                        contentColor = colors.ink,
                                        tonalElevation = 0.dp,
                                    ) {
                                        destinations.forEach { dest ->
                                            val selected = currentTab == dest.tab
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { currentTab = dest.tab },
                                                icon = {
                                                    NavDestinationIcon(
                                                        icon = dest.icon,
                                                        showActiveDot = dest.tab == MainTab.FOCUS && isFocusActive,
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = dest.label,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = colors.brand,
                                                    selectedTextColor = colors.brand,
                                                    indicatorColor = colors.brand.copy(alpha = if (colors.isDark) 0.20f else 0.14f),
                                                    unselectedIconColor = colors.ink2,
                                                    unselectedTextColor = colors.ink2,
                                                ),
                                            )
                                        }
                                    }
                                }
                            },
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                            ) {
                                screenContent()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveTabFromIntent(intent)?.let { target ->
            intentTabFlow.value = System.nanoTime() to target
        }
    }

    private fun resolveTabFromIntent(intent: Intent?): MainTab? {
        if (intent == null) return null
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            return MainTab.FOCUS
        }
        return when (intent.getStringExtra(EXTRA_SQRN_TAB)?.trim()?.lowercase()) {
            "focus" -> MainTab.FOCUS
            "settings" -> MainTab.SETTINGS
            "activity" -> MainTab.ACTIVITY
            else -> null
        }
    }

    private fun openUsageAccessSettings() {
        val primary = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(primary) }.onFailure {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(fallback) }
        }
    }

    companion object {
        const val EXTRA_SQRN_TAB = "sqrn_tab"
    }
}

private data class NavDestination(
    val tab: MainTab,
    val label: String,
    val icon: ImageVector,
)

@Composable
private fun NavDestinationIcon(
    icon: ImageVector,
    showActiveDot: Boolean,
) {
    val colors = LocalSqrnColors.current
    if (showActiveDot) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = colors.ok,
                    modifier = Modifier.size(8.dp),
                )
            },
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
            )
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = null,
        )
    }
}
