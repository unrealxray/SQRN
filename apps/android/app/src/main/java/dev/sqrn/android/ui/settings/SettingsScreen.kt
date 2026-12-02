package dev.sqrn.android.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sqrn.android.collector.SqrnAccessibilityService
import dev.sqrn.android.collector.SqrnFocusTileService
import dev.sqrn.android.collector.UsageCollector
import dev.sqrn.android.data.model.AppOverrideModel
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DailyScheduleWindow
import dev.sqrn.android.data.model.DeviceInfo
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.Platform
import dev.sqrn.android.data.model.PrivacyAction
import dev.sqrn.android.data.model.PrivacyRuleModel
import dev.sqrn.android.data.model.SyncStatusInfo
import dev.sqrn.android.data.model.ThemePreference
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.engine.DEFAULT_UNCATEGORIZED
import dev.sqrn.android.engine.InstalledAppMeta
import dev.sqrn.android.engine.MODERN_PALETTE_DARK
import dev.sqrn.android.engine.MODERN_PALETTE_LIGHT
import dev.sqrn.android.ui.components.AppIconImage
import dev.sqrn.android.ui.components.CATEGORY_ICON_KEYS
import dev.sqrn.android.ui.components.CategoryBadge
import dev.sqrn.android.ui.theme.LocalSqrnColors
import dev.sqrn.android.ui.theme.parseHexColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class SettingsSection { GENERAL, CATEGORIES, PRIVACY, SYNC }

private enum class AppFilter { ALL, UNCATEGORIZED }

private data class AppAssignmentItem(
    val appId: String,
    val packageName: String?,
    val displayName: String,
    val categoryId: String,
    val customColor: String?,
    val overrideModel: AppOverrideModel?,
)

private sealed interface CategoryEditorState {
    data object New : CategoryEditorState
    data class Edit(val category: CategoryModel) : CategoryEditorState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repo: SqrnRepository,
    prefs: UiPreferencesModel,
    devices: List<DeviceInfo>,
    categories: List<CategoryModel>,
    overrides: List<AppOverrideModel>,
    privacyRules: List<PrivacyRuleModel>,
    syncStatus: SyncStatusInfo,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSqrnColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isRu = prefs.language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val snackbarHostState = remember { SnackbarHostState() }
    var activeSection by remember { mutableStateOf(SettingsSection.GENERAL) }

    // Categories & App assignment state
    var categoryEditor by remember { mutableStateOf<CategoryEditorState?>(null) }
    var editingApp by remember { mutableStateOf<AppAssignmentItem?>(null) }
    var appSearch by remember { mutableStateOf("") }
    var appFilter by remember { mutableStateOf(AppFilter.ALL) }

    // Privacy editor state
    var showAddPrivacySheet by remember { mutableStateOf(false) }

    // Sync state
    var syncUrlInput by remember { mutableStateOf(prefs.syncServerUrl) }
    var lastObservedUrl by remember { mutableStateOf(prefs.syncServerUrl) }
    var syncTokenInput by remember { mutableStateOf(prefs.syncBearerToken) }
    var lastObservedToken by remember { mutableStateOf(prefs.syncBearerToken) }
    var showToken by remember { mutableStateOf(false) }
    var isSyncing by remember { mutableStateOf(false) }

    LaunchedEffect(prefs.syncServerUrl) {
        if (prefs.syncServerUrl != lastObservedUrl) {
            syncUrlInput = prefs.syncServerUrl
            lastObservedUrl = prefs.syncServerUrl
        }
    }
    LaunchedEffect(prefs.syncBearerToken) {
        if (prefs.syncBearerToken != lastObservedToken) {
            syncTokenInput = prefs.syncBearerToken
            lastObservedToken = prefs.syncBearerToken
        }
    }

    // Installed apps loaded off the main thread for App Assignments
    var installedApps by remember { mutableStateOf<List<InstalledAppMeta>>(emptyList()) }
    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            runCatching { repo.appInfoCache.listLaunchableApps() }.getOrDefault(emptyList())
        }
    }

    // Android Permissions (re-checked on ON_RESUME)
    var hasUsageAccess by remember { mutableStateOf(UsageCollector.hasUsageAccess(context)) }
    var hasOverlayPermission by remember { mutableStateOf(canDrawOverlaysSafe(context)) }
    var hasAccessibility by remember { mutableStateOf(SqrnAccessibilityService.isEnabled(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasUsageAccess = UsageCollector.hasUsageAccess(context)
                hasOverlayPermission = canDrawOverlaysSafe(context)
                hasAccessibility = SqrnAccessibilityService.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activeCategories = remember(categories) {
        categories.filter { !it.deleted }.sortedBy { it.sortOrder }
    }
    val categoriesById = remember(activeCategories) {
        activeCategories.associateBy { it.categoryId }
    }

    val allApps = remember(overrides, installedApps, categoriesById) {
        val installedById = installedApps.associateBy { it.appId }
        val merged = LinkedHashMap<String, AppAssignmentItem>()
        for (ov in overrides) {
            val inst = installedById[ov.appId]
            val catId = ov.categoryId.takeIf { it in categoriesById } ?: DEFAULT_UNCATEGORIZED.categoryId
            merged[ov.appId] = AppAssignmentItem(
                appId = ov.appId,
                packageName = ov.packageName ?: inst?.packageName,
                displayName = ov.displayName?.takeIf { it.isNotBlank() } ?: inst?.label ?: ov.appId,
                categoryId = catId,
                customColor = ov.customColor,
                overrideModel = ov,
            )
        }
        for (inst in installedApps) {
            if (!merged.containsKey(inst.appId)) {
                merged[inst.appId] = AppAssignmentItem(
                    appId = inst.appId,
                    packageName = inst.packageName,
                    displayName = inst.label,
                    categoryId = DEFAULT_UNCATEGORIZED.categoryId,
                    customColor = null,
                    overrideModel = null,
                )
            }
        }
        merged.values.sortedBy { it.displayName.lowercase(Locale.getDefault()) }
    }

    val appCountByCategory = remember(allApps) {
        allApps.groupingBy { it.categoryId }.eachCount()
    }

    val filteredApps = remember(allApps, appSearch, appFilter) {
        val q = appSearch.trim().lowercase(Locale.getDefault())
        allApps.filter { app ->
            val matchesFilter = when (appFilter) {
                AppFilter.ALL -> true
                AppFilter.UNCATEGORIZED -> app.categoryId == DEFAULT_UNCATEGORIZED.categoryId
            }
            val matchesQuery = q.isEmpty() ||
                app.displayName.lowercase(Locale.getDefault()).contains(q) ||
                app.appId.lowercase(Locale.getDefault()).contains(q) ||
                (app.packageName?.lowercase(Locale.getDefault())?.contains(q) == true)
            matchesFilter && matchesQuery
        }
    }

    val visiblePrivacyRules = remember(privacyRules) {
        privacyRules.filter { !it.deleted }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "settings_title") {
                Text(
                    text = t("Settings", "Настройки"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.ink,
                )
            }

            item(key = "settings_tabs") {
                val sections = listOf(
                    SettingsSection.GENERAL to t("General", "Общие"),
                    SettingsSection.CATEGORIES to t("Categories", "Категории"),
                    SettingsSection.PRIVACY to t("Privacy", "Приватность"),
                    SettingsSection.SYNC to t("Sync", "Синхр."),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    sections.forEachIndexed { idx, (section, label) ->
                        val selected = activeSection == section
                        SegmentedButton(
                            selected = selected,
                            onClick = { activeSection = section },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = sections.size),
                            icon = {},
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                activeContentColor = colors.brand,
                                activeBorderColor = colors.brand.copy(alpha = 0.6f),
                                inactiveContainerColor = colors.surface2,
                                inactiveContentColor = colors.ink2,
                                inactiveBorderColor = colors.line,
                            ),
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            when (activeSection) {
                SettingsSection.GENERAL -> {
                    item(key = "sec_theme") {
                        SettingsCard(title = t("Appearance", "Оформление")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val themes = listOf(
                                    Triple(ThemePreference.DARK, t("Dark", "Тёмная"), Icons.Rounded.DarkMode),
                                    Triple(ThemePreference.LIGHT, t("Light", "Светлая"), Icons.Rounded.LightMode),
                                    Triple(ThemePreference.SYSTEM, t("System", "Система"), Icons.Rounded.SettingsBrightness),
                                )
                                for ((mode, label, icon) in themes) {
                                    val selected = prefs.theme == mode
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 76.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (selected) {
                                            colors.brand.copy(alpha = if (colors.isDark) 0.20f else 0.12f)
                                        } else {
                                            colors.surface2
                                        },
                                        border = BorderStroke(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) colors.brand else colors.line,
                                        ),
                                        onClick = {
                                            scope.launch {
                                                repo.updatePreferences { it.copy(theme = mode) }
                                            }
                                        },
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 12.dp, horizontal = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = if (selected) colors.brand else colors.ink2,
                                                modifier = Modifier.size(22.dp),
                                            )
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) colors.brand else colors.ink,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "sec_language") {
                        SettingsCard(title = t("Language", "Язык интерфейса")) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val langs = listOf(Language.EN to "English", Language.RU to "Русский")
                                langs.forEachIndexed { idx, (lang, label) ->
                                    val selected = prefs.language == lang
                                    SegmentedButton(
                                        selected = selected,
                                        onClick = {
                                            scope.launch {
                                                repo.updatePreferences { it.copy(language = lang) }
                                            }
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, langs.size),
                                        icon = {},
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                            activeContentColor = colors.brand,
                                            activeBorderColor = colors.brand.copy(alpha = 0.6f),
                                            inactiveContainerColor = colors.surface2,
                                            inactiveContentColor = colors.ink2,
                                            inactiveBorderColor = colors.line,
                                        ),
                                        label = {
                                            Text(
                                                text = label,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "sec_devices") {
                        SettingsCard(title = t("Devices in Statistics", "Устройства в статистике")) {
                            if (devices.isEmpty()) {
                                Text(
                                    text = t("No devices registered yet.", "Устройства ещё не зарегистрированы."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink3,
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    devices.forEachIndexed { idx, device ->
                                        if (idx > 0) {
                                            HorizontalDivider(thickness = 1.dp, color = colors.line)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(colors.surface2),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = if (device.platform == Platform.ANDROID || device.platform == Platform.IOS) {
                                                        Icons.Rounded.Smartphone
                                                    } else {
                                                        Icons.Rounded.Laptop
                                                    },
                                                    contentDescription = null,
                                                    tint = if (device.isThisDevice) colors.brand else colors.ink2,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = device.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.ink,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    if (device.isThisDevice) {
                                                        Surface(
                                                            color = colors.brand.copy(alpha = 0.16f),
                                                            shape = RoundedCornerShape(6.dp),
                                                        ) {
                                                            Text(
                                                                text = t("This device", "Это устройство"),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = colors.brand,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = device.osVersion,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.ink3,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Switch(
                                                checked = device.visibleInStats,
                                                onCheckedChange = { visible ->
                                                    scope.launch {
                                                        repo.setDeviceVisibility(device.deviceId, visible)
                                                    }
                                                },
                                                colors = sqrnSwitchColors(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "sec_widgets") {
                        SettingsCard(title = t("Donut & Android Chart Widget", "Кольцевая диаграмма и виджет")) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = t(
                                        "Choose how the Android Donut Chart widget groups today's activity:",
                                        "Группировка активности в виджете кольцевой диаграммы Android:",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink2,
                                )

                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    val modes = listOf(
                                        GroupBy.CATEGORY to t("By Categories", "По категориям"),
                                        GroupBy.APP to t("By Apps", "По приложениям"),
                                    )
                                    modes.forEachIndexed { idx, (groupBy, label) ->
                                        val selected = prefs.widgetDonutGroupBy == groupBy
                                        SegmentedButton(
                                            selected = selected,
                                            onClick = {
                                                scope.launch {
                                                    repo.updatePreferences { it.copy(widgetDonutGroupBy = groupBy) }
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                                            icon = {},
                                            colors = SegmentedButtonDefaults.colors(
                                                activeContainerColor = colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                                activeContentColor = colors.brand,
                                                activeBorderColor = colors.brand.copy(alpha = 0.6f),
                                                inactiveContainerColor = colors.surface2,
                                                inactiveContentColor = colors.ink2,
                                                inactiveBorderColor = colors.line,
                                            ),
                                            label = {
                                                Text(
                                                    text = label,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    maxLines = 1,
                                                )
                                            },
                                        )
                                    }
                                }

                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surface2,
                                    border = BorderStroke(1.dp, colors.line),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = colors.brand,
                                            modifier = Modifier
                                                .padding(top = 1.dp)
                                                .size(18.dp),
                                        )
                                        Text(
                                            text = t(
                                                "2×2 Top-3 widget transparency and background color live in Android's native Widget Menu (long-press the widget → Settings).",
                                                "Прозрачность и цвет фона виджета 2×2 «Топ-3» настраиваются в системном меню виджета Android (долгое нажатие → Настройки).",
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.ink2,
                                            lineHeight = 18.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSection.CATEGORIES -> {
                    item(key = "cat_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = t("Categories & Colors", "Категории и цвета"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            FilledTonalButton(
                                onClick = { categoryEditor = CategoryEditorState.New },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.brand.copy(alpha = if (colors.isDark) 0.20f else 0.14f),
                                    contentColor = colors.brand,
                                ),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(t("New category", "Категория"), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    item(key = "cat_list_card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                activeCategories.forEachIndexed { idx, cat ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = colors.line,
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                        )
                                    }
                                    val catColor = parseHexColor(if (colors.isDark) cat.colorDark else cat.colorLight)
                                    val count = appCountByCategory[cat.categoryId] ?: 0
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 60.dp)
                                            .clickable { categoryEditor = CategoryEditorState.Edit(cat) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        CategoryBadge(
                                            iconKey = cat.iconKey,
                                            color = catColor,
                                            size = 38.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = cat.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (cat.isSystem) {
                                                    Surface(
                                                        color = colors.surface2,
                                                        shape = RoundedCornerShape(6.dp),
                                                    ) {
                                                        Text(
                                                            text = t("Built-in", "Базовая"),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = colors.ink3,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = if (isRu) "$count прил." else "$count apps",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.ink3,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(catColor)
                                                .border(1.dp, colors.lineStrong, CircleShape),
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.ink3,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "app_assignments_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = t("App Assignments", "Назначение приложений"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )

                            OutlinedTextField(
                                value = appSearch,
                                onValueChange = { appSearch = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = {
                                    Text(t("Search apps...", "Поиск приложений..."), color = colors.ink3)
                                },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.ink3)
                                },
                                trailingIcon = {
                                    if (appSearch.isNotEmpty()) {
                                        IconButton(onClick = { appSearch = "" }) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = t("Clear", "Очистить"),
                                                tint = colors.ink3,
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colors.brand,
                                    unfocusedBorderColor = colors.line,
                                    focusedTextColor = colors.ink,
                                    unfocusedTextColor = colors.ink,
                                ),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = appFilter == AppFilter.ALL,
                                    onClick = { appFilter = AppFilter.ALL },
                                    label = {
                                        Text("${t("All", "Все")} (${allApps.size})")
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.brand.copy(alpha = 0.18f),
                                        selectedLabelColor = colors.brand,
                                    ),
                                )
                                val uncatCount = appCountByCategory[DEFAULT_UNCATEGORIZED.categoryId] ?: 0
                                FilterChip(
                                    selected = appFilter == AppFilter.UNCATEGORIZED,
                                    onClick = { appFilter = AppFilter.UNCATEGORIZED },
                                    label = {
                                        Text("${t("Uncategorized", "Без категории")} ($uncatCount)")
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.brand.copy(alpha = 0.18f),
                                        selectedLabelColor = colors.brand,
                                    ),
                                )
                            }
                        }
                    }

                    if (filteredApps.isEmpty()) {
                        item(key = "apps_empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                            ) {
                                Text(
                                    text = t("No apps match this filter.", "Нет приложений по этому фильтру."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink3,
                                    modifier = Modifier.padding(18.dp),
                                )
                            }
                        }
                    } else {
                        items(items = filteredApps, key = { "app_${it.appId}" }) { app ->
                            val cat = categoriesById[app.categoryId] ?: DEFAULT_UNCATEGORIZED
                            val effectiveHex = app.customColor ?: if (colors.isDark) cat.colorDark else cat.colorLight
                            val accentColor = parseHexColor(effectiveHex)

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                                onClick = { editingApp = app },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 60.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AppIconImage(
                                        appId = app.appId,
                                        packageName = app.packageName,
                                        appName = app.displayName,
                                        appInfoCache = repo.appInfoCache,
                                        size = 38.dp,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(accentColor),
                                            )
                                            Text(
                                                text = cat.name,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.ink2,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (app.customColor != null) {
                                                Text(
                                                    text = "· ${t("Custom", "Свой цвет")}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = accentColor,
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.ink3,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSection.PRIVACY -> {
                    item(key = "privacy_pause_card") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surface,
                            border = BorderStroke(
                                1.dp,
                                if (prefs.trackingPaused) colors.warn.copy(alpha = 0.5f) else colors.line,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (prefs.trackingPaused) colors.warn.copy(alpha = 0.16f)
                                            else colors.surface2
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PauseCircleOutline,
                                        contentDescription = null,
                                        tint = if (prefs.trackingPaused) colors.warn else colors.ink2,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = t("Pause all tracking", "Приостановить сбор данных"),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = t(
                                            "Temporarily stop recording screen activity on this device",
                                            "Временно остановить запись экранного времени на этом устройстве",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.ink2,
                                    )
                                }
                                Switch(
                                    checked = prefs.trackingPaused,
                                    onCheckedChange = { paused ->
                                        scope.launch {
                                            repo.updatePreferences { it.copy(trackingPaused = paused) }
                                        }
                                    },
                                    colors = sqrnSwitchColors(),
                                )
                            }
                        }
                    }

                    item(key = "privacy_rules_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = t("Privacy Zones", "Зоны приватности"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            FilledTonalButton(
                                onClick = { showAddPrivacySheet = true },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.brand.copy(alpha = if (colors.isDark) 0.20f else 0.14f),
                                    contentColor = colors.brand,
                                ),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(t("Add zone", "Добавить"), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (visiblePrivacyRules.isEmpty()) {
                        item(key = "privacy_empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Security,
                                        contentDescription = null,
                                        tint = colors.ink3,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Text(
                                        text = t("No privacy zones configured", "Зоны приватности не заданы"),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = t(
                                            "Mask sensitive app names or drop intervals entirely by app pattern or schedule.",
                                            "Маскируйте названия личных приложений или полностью исключайте интервалы из записи.",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.ink2,
                                    )
                                }
                            }
                        }
                    } else {
                        items(items = visiblePrivacyRules, key = { it.ruleId }) { rule ->
                            val isDrop = rule.mode == PrivacyAction.DROP
                            val badgeColor = if (isDrop) colors.danger else colors.warn
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surface,
                                border = BorderStroke(1.dp, colors.line),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Surface(
                                                color = badgeColor.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
                                            ) {
                                                Text(
                                                    text = if (isDrop) "DROP" else "MASK",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = badgeColor,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                            Text(
                                                text = rule.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        val details = buildList {
                                            rule.matchAppGlob?.takeIf { it.isNotBlank() }?.let { add(it) }
                                                ?: add(t("All apps", "Все приложения"))
                                            rule.schedule?.let { win ->
                                                add("${formatMin(win.startMin)}–${formatMin(win.endMin)}")
                                            }
                                        }.joinToString(" · ")
                                        Text(
                                            text = details,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.ink2,
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { enabled ->
                                            scope.launch {
                                                repo.upsertPrivacyRule(rule.copy(enabled = enabled))
                                            }
                                        },
                                        colors = sqrnSwitchColors(),
                                    )
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                repo.deletePrivacyRule(rule.ruleId)
                                                val res = snackbarHostState.showSnackbar(
                                                    message = if (isRu) {
                                                        "Удалена зона «${rule.name}»"
                                                    } else {
                                                        "Deleted \"${rule.name}\""
                                                    },
                                                    actionLabel = t("Undo", "Отменить"),
                                                    duration = SnackbarDuration.Long,
                                                )
                                                if (res == SnackbarResult.ActionPerformed) {
                                                    repo.upsertPrivacyRule(rule.copy(deleted = false))
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = t("Delete privacy zone", "Удалить зону"),
                                            tint = colors.danger,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "privacy_footer") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surface2.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, colors.line),
                        ) {
                            Text(
                                text = t(
                                    "Edge-first privacy: MASK and DROP rules run locally on this device before storage or sync. Dropped intervals never touch disk or leave your phone.",
                                    "Приватность на устройстве: правила MASK и DROP выполняются локально до сохранения и синхронизации. Отброшенные интервалы никогда не записываются и не передаются.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.ink3,
                                lineHeight = 18.sp,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }

                SettingsSection.SYNC -> {
                    item(key = "sync_card") {
                        SettingsCard(title = t("Cross-Device Sync", "Межустройственная синхронизация")) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                // Status badges row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val statusColor = when {
                                        syncStatus.lastError != null -> colors.danger
                                        syncStatus.connected -> colors.ok
                                        else -> colors.ink3
                                    }
                                    Surface(
                                        color = statusColor.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
                                    ) {
                                        Text(
                                            text = when {
                                                syncStatus.lastError != null -> t("Error", "Ошибка")
                                                syncStatus.connected -> t("Connected", "Подключено")
                                                else -> t("Local only", "Локально")
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = statusColor,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }

                                    Surface(
                                        color = colors.surface2,
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, colors.line),
                                    ) {
                                        Text(
                                            text = if (isRu) {
                                                "В очереди: ${syncStatus.outboxPending}"
                                            } else {
                                                "Outbox: ${syncStatus.outboxPending}"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.ink2,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }

                                // SNTP clock offset + last sync
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surface2,
                                    border = BorderStroke(1.dp, colors.line),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "${t("SNTP clock offset", "Сдвиг часов SNTP")}: ${syncStatus.clockOffsetMs} ms (±${syncStatus.clockUncertMs} ms)",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = colors.ink2,
                                        )
                                        val lastSyncText = syncStatus.lastSyncUtcMs?.let { formatTimestamp(it) }
                                            ?: t("Never", "Никогда")
                                        Text(
                                            text = "${t("Last sync", "Последняя синхронизация")}: $lastSyncText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.ink3,
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = syncUrlInput,
                                    onValueChange = { syncUrlInput = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text(t("Sync Server URL", "URL сервера синхронизации")) },
                                    placeholder = { Text("http://192.168.1.10:47821", color = colors.ink3) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colors.brand,
                                        unfocusedBorderColor = colors.line,
                                        focusedTextColor = colors.ink,
                                        unfocusedTextColor = colors.ink,
                                    ),
                                )

                                OutlinedTextField(
                                    value = syncTokenInput,
                                    onValueChange = { syncTokenInput = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text(t("Bearer Token (optional)", "Bearer-токен (опционально)")) },
                                    visualTransformation = if (showToken) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    trailingIcon = {
                                        IconButton(onClick = { showToken = !showToken }) {
                                            Icon(
                                                imageVector = if (showToken) {
                                                    Icons.Rounded.VisibilityOff
                                                } else {
                                                    Icons.Rounded.Visibility
                                                },
                                                contentDescription = t("Toggle token visibility", "Показать токен"),
                                                tint = colors.ink3,
                                            )
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colors.brand,
                                        unfocusedBorderColor = colors.line,
                                        focusedTextColor = colors.ink,
                                        unfocusedTextColor = colors.ink,
                                    ),
                                )

                                if (!syncStatus.lastError.isNullOrBlank()) {
                                    Text(
                                        text = syncStatus.lastError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.danger,
                                    )
                                }

                                val hasUnsavedSyncEdits = syncUrlInput.trim() != prefs.syncServerUrl.trim() ||
                                    syncTokenInput.trim() != prefs.syncBearerToken.trim()

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (hasUnsavedSyncEdits) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val url = syncUrlInput.trim()
                                                    val tok = syncTokenInput.trim()
                                                    repo.updatePreferences {
                                                        it.copy(syncServerUrl = url, syncBearerToken = tok)
                                                    }
                                                    lastObservedUrl = url
                                                    lastObservedToken = tok
                                                    snackbarHostState.showSnackbar(
                                                        t("Sync settings saved", "Настройки синхронизации сохранены"),
                                                        duration = SnackbarDuration.Short,
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, colors.lineStrong),
                                        ) {
                                            Text(t("Save", "Сохранить"), color = colors.ink)
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            if (isSyncing) return@Button
                                            scope.launch {
                                                isSyncing = true
                                                try {
                                                    val url = syncUrlInput.trim()
                                                    val tok = syncTokenInput.trim()
                                                    if (url != prefs.syncServerUrl.trim() || tok != prefs.syncBearerToken.trim()) {
                                                        repo.updatePreferences {
                                                            it.copy(syncServerUrl = url, syncBearerToken = tok)
                                                        }
                                                        lastObservedUrl = url
                                                        lastObservedToken = tok
                                                    }
                                                    if (url.isEmpty()) {
                                                        snackbarHostState.showSnackbar(
                                                            t("Enter a Sync Server URL first", "Сначала введите URL сервера"),
                                                            duration = SnackbarDuration.Short,
                                                        )
                                                    } else {
                                                        val res = repo.syncNow()
                                                        val msg = if (res.isSuccess) {
                                                            t("Sync completed", "Синхронизация завершена")
                                                        } else {
                                                            res.exceptionOrNull()?.message
                                                                ?: t("Sync failed", "Ошибка синхронизации")
                                                        }
                                                        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                                                    }
                                                } finally {
                                                    isSyncing = false
                                                }
                                            }
                                        },
                                        enabled = !isSyncing,
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.brand,
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Sync,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (isSyncing) {
                                                t("Syncing...", "Синхронизация...")
                                            } else {
                                                t("Sync now", "Синхронизировать")
                                            },
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "qs_tile_card") {
                        SettingsCard(title = t("Quick Settings Tile", "Плитка в шторке Android")) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = t(
                                        "Start or stop Focus sessions directly from your notification shade.",
                                        "Запускайте и останавливайте фокус-сессии прямо из шторки уведомлений.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink2,
                                )
                                FilledTonalButton(
                                    onClick = {
                                        SqrnFocusTileService.requestAddTileToShade(context) { added ->
                                            scope.launch {
                                                val msg = when {
                                                    added -> t(
                                                        "SQRN Focus tile is ready in Quick Settings",
                                                        "Плитка SQRN Фокус добавлена в шторку",
                                                    )
                                                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> t(
                                                        "Edit Quick Settings shade to add SQRN Focus",
                                                        "Добавьте плитку SQRN Фокус через редактирование шторки",
                                                    )
                                                    else -> t(
                                                        "Tile request dismissed — add anytime from Quick Settings edit",
                                                        "Запрос отклонён — плитку можно добавить вручную в шторке",
                                                    )
                                                }
                                                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colors.surface2,
                                        contentColor = colors.ink,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Widgets,
                                        contentDescription = null,
                                        tint = colors.brand,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = t(
                                            "Add SQRN Focus to notification shade",
                                            "Добавить SQRN Фокус в шторку",
                                        ),
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "permissions_card") {
                        SettingsCard(title = t("Android Permissions", "Разрешения Android")) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PermissionStatusRow(
                                    title = t("Usage Access", "Доступ к статистике"),
                                    subtitle = t(
                                        "Required to read screen time and enforce daily limits",
                                        "Нужен для учёта экранного времени и дневных лимитов",
                                    ),
                                    granted = hasUsageAccess,
                                    isOptional = false,
                                    language = prefs.language,
                                    onOpen = { openUsageAccessSettingsSafe(context) },
                                )
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                                PermissionStatusRow(
                                    title = t("Display Over Apps", "Поверх других окон"),
                                    subtitle = t(
                                        "Allows the calm 10s Soft Nudge pause overlay",
                                        "Позволяет показывать 10-сек паузу мягкого режима",
                                    ),
                                    granted = hasOverlayPermission,
                                    isOptional = false,
                                    language = prefs.language,
                                    onOpen = { openOverlaySettingsSafe(context) },
                                )
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                                PermissionStatusRow(
                                    title = t("SQRN Focus Helper (Optional)", "Помощник фокуса SQRN (опционально)"),
                                    subtitle = t(
                                        "Accessibility helper for instant window detection; app works without it",
                                        "Ускоряет реакцию фокуса через спецвозможности; работает и без него",
                                    ),
                                    granted = hasAccessibility,
                                    isOptional = true,
                                    language = prefs.language,
                                    onOpen = { openAccessibilitySettingsSafe(context) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Category edit / create ModalBottomSheet
    val currentCatEditor = categoryEditor
    if (currentCatEditor != null) {
        val editingCat = (currentCatEditor as? CategoryEditorState.Edit)?.category
        CategoryEditorSheet(
            initialCategory = editingCat,
            nextSortOrder = (activeCategories
                .filter { it.categoryId != DEFAULT_UNCATEGORIZED.categoryId }
                .maxOfOrNull { it.sortOrder } ?: 10) + 1,
            language = prefs.language,
            onDismiss = { categoryEditor = null },
            onSave = { updated ->
                categoryEditor = null
                scope.launch {
                    repo.upsertCategory(updated)
                }
            },
            onDelete = if (editingCat != null && !editingCat.isSystem) {
                {
                    categoryEditor = null
                    scope.launch {
                        repo.deleteCategory(editingCat.categoryId)
                    }
                }
            } else {
                null
            },
        )
    }

    // App assignment ModalBottomSheet
    val currentApp = editingApp
    if (currentApp != null) {
        AppAssignmentSheet(
            app = currentApp,
            categories = activeCategories,
            repo = repo,
            language = prefs.language,
            onDismiss = { editingApp = null },
            onSave = { newCategoryId, newCustomColor ->
                editingApp = null
                scope.launch {
                    val base = currentApp.overrideModel ?: AppOverrideModel(
                        appId = currentApp.appId,
                        packageName = currentApp.packageName,
                        categoryId = newCategoryId,
                        customColor = newCustomColor,
                        displayName = currentApp.displayName,
                        isManual = true,
                    )
                    repo.upsertAppOverride(
                        base.copy(
                            categoryId = newCategoryId,
                            customColor = newCustomColor,
                            isManual = true,
                        )
                    )
                }
            },
        )
    }

    // Add privacy zone ModalBottomSheet
    if (showAddPrivacySheet) {
        AddPrivacyZoneSheet(
            language = prefs.language,
            onDismiss = { showAddPrivacySheet = false },
            onSave = { rule ->
                showAddPrivacySheet = false
                scope.launch {
                    repo.upsertPrivacyRule(rule)
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = LocalSqrnColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
            )
            content()
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    isOptional: Boolean,
    language: Language,
    onOpen: () -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    val badgeColor = when {
        granted -> colors.ok
        isOptional -> colors.ink3
        else -> colors.warn
    }
    val badgeText = when {
        granted -> if (isRu) "Выдано" else "Granted"
        isOptional -> if (isRu) "Опц." else "Optional"
        else -> if (isRu) "Нужно" else "Needed"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.ink3,
            )
        }
        Icon(
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = if (isRu) "Открыть настройки" else "Open settings",
            tint = colors.brand,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryEditorSheet(
    initialCategory: CategoryModel?,
    nextSortOrder: Int,
    language: Language,
    onDismiss: () -> Unit,
    onSave: (CategoryModel) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initialCategory?.name.orEmpty()) }
    var selectedIconKey by remember {
        mutableStateOf(initialCategory?.iconKey?.ifBlank { null } ?: CATEGORY_ICON_KEYS.firstOrNull().orEmpty())
    }
    var hexInput by remember {
        mutableStateOf(initialCategory?.colorDark ?: MODERN_PALETTE_DARK.first())
    }
    var lightHex by remember {
        mutableStateOf(initialCategory?.colorLight ?: MODERN_PALETTE_LIGHT.first())
    }

    val normalizedHex = normalizeHexOrNull(hexInput)
    val previewColor = parseHexColor(normalizedHex ?: MODERN_PALETTE_DARK.first())
    val canSave = name.trim().isNotEmpty() && normalizedHex != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CategoryBadge(
                    iconKey = selectedIconKey,
                    color = previewColor,
                    size = 44.dp,
                )
                Column {
                    Text(
                        text = if (initialCategory == null) {
                            t("New Category", "Новая категория")
                        } else {
                            t("Edit Category", "Редактировать категорию")
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink,
                    )
                    Text(
                        text = name.ifBlank { t("Preview", "Предпросмотр") },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink2,
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(t("Category name", "Название категории")) },
                placeholder = { Text(t("e.g. Reading", "Например: Чтение")) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.brand,
                    unfocusedBorderColor = colors.line,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                ),
            )

            // 12-swatch modern palette + Hex input
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = t("Color", "Цвет"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                ColorPaletteGrid(
                    selectedHex = normalizedHex,
                    onSelect = { idx, darkHex ->
                        hexInput = darkHex
                        lightHex = MODERN_PALETTE_LIGHT.getOrElse(idx) { darkHex }
                    },
                )
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw.take(7)
                        normalizeHexOrNull(raw)?.let { valid -> lightHex = valid }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = normalizedHex == null,
                    label = { Text(t("Hex color (#RRGGBB)", "HEX-цвет (#RRGGBB)")) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(previewColor)
                                .border(1.dp, colors.lineStrong, CircleShape),
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.brand,
                        unfocusedBorderColor = colors.line,
                        errorBorderColor = colors.danger,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                    ),
                )
            }

            // 28 Vector Icons Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${t("Icon", "Иконка")} (${CATEGORY_ICON_KEYS.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                val rows = remember { CATEGORY_ICON_KEYS.chunked(6) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (rowKeys in rows) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (iconKey in rowKeys) {
                                val selected = selectedIconKey == iconKey
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (selected) previewColor.copy(alpha = 0.22f)
                                            else colors.surface2
                                        )
                                        .border(
                                            width = if (selected) 1.5.dp else 1.dp,
                                            color = if (selected) previewColor else colors.line,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clickable { selectedIconKey = iconKey },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CategoryBadge(
                                        iconKey = iconKey,
                                        color = if (selected) previewColor else colors.ink2,
                                        size = 32.dp,
                                    )
                                }
                            }
                            repeat(6 - rowKeys.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (onDelete != null) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.55f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = t("Delete category", "Удалить категорию"),
                        color = colors.danger,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.lineStrong),
                ) {
                    Text(t("Cancel", "Отмена"), color = colors.ink2)
                }
                Button(
                    onClick = {
                        val finalDark = normalizedHex ?: MODERN_PALETTE_DARK.first()
                        val finalLight = normalizeHexOrNull(lightHex) ?: finalDark
                        val base = initialCategory ?: CategoryModel(
                            categoryId = "",
                            name = name.trim(),
                            iconKey = selectedIconKey,
                            colorDark = finalDark,
                            colorLight = finalLight,
                            sortOrder = nextSortOrder,
                            isSystem = false,
                        )
                        onSave(
                            base.copy(
                                name = name.trim(),
                                iconKey = selectedIconKey,
                                colorDark = finalDark,
                                colorLight = finalLight,
                                deleted = false,
                            )
                        )
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.brand,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(t("Save", "Сохранить"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppAssignmentSheet(
    app: AppAssignmentItem,
    categories: List<CategoryModel>,
    repo: SqrnRepository,
    language: Language,
    onDismiss: () -> Unit,
    onSave: (categoryId: String, customColor: String?) -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategoryId by remember { mutableStateOf(app.categoryId) }
    var customHex by remember { mutableStateOf(app.customColor.orEmpty()) }

    val normalizedCustom = if (customHex.isBlank()) null else normalizeHexOrNull(customHex)
    val customHexValid = customHex.isBlank() || normalizedCustom != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIconImage(
                    appId = app.appId,
                    packageName = app.packageName,
                    appName = app.displayName,
                    appInfoCache = repo.appInfoCache,
                    size = 44.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (app.packageName != null) {
                        Text(
                            text = app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Category picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = t("Category", "Категория"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface2,
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Column {
                        categories.forEachIndexed { idx, cat ->
                            if (idx > 0) {
                                HorizontalDivider(thickness = 1.dp, color = colors.line)
                            }
                            val selected = selectedCategoryId == cat.categoryId
                            val catColor = parseHexColor(if (colors.isDark) cat.colorDark else cat.colorLight)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clickable { selectedCategoryId = cat.categoryId }
                                    .background(
                                        if (selected) colors.brand.copy(alpha = 0.12f)
                                        else Color.Transparent
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CategoryBadge(
                                    iconKey = cat.iconKey,
                                    color = catColor,
                                    size = 32.dp,
                                )
                                Text(
                                    text = cat.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = colors.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.brand,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Per-app custom color + reset
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = t("Custom App Color", "Свой цвет приложения"),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink2,
                    )
                    TextButton(
                        onClick = { customHex = "" },
                        enabled = customHex.isNotBlank(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(t("Reset to category color", "Цвет категории"))
                    }
                }

                ColorPaletteGrid(
                    selectedHex = normalizedCustom,
                    onSelect = { _, hex -> customHex = hex },
                )

                OutlinedTextField(
                    value = customHex,
                    onValueChange = { customHex = it.take(7) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = !customHexValid,
                    label = { Text(t("Hex override (leave empty for category color)", "HEX-цвет (пусто = цвет категории)")) },
                    placeholder = { Text("#5E8BFF", color = colors.ink3) },
                    leadingIcon = {
                        val dotColor = normalizedCustom?.let { parseHexColor(it) } ?: colors.surface3
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.dp, colors.lineStrong, CircleShape),
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.brand,
                        unfocusedBorderColor = colors.line,
                        errorBorderColor = colors.danger,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.lineStrong),
                ) {
                    Text(t("Cancel", "Отмена"), color = colors.ink2)
                }
                Button(
                    onClick = { onSave(selectedCategoryId, normalizedCustom) },
                    enabled = customHexValid,
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.brand,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(t("Save", "Сохранить"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPrivacyZoneSheet(
    language: Language,
    onDismiss: () -> Unit,
    onSave: (PrivacyRuleModel) -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(PrivacyAction.MASK) }
    var appGlob by remember { mutableStateOf("") }
    var useSchedule by remember { mutableStateOf(false) }
    var startMin by remember { mutableIntStateOf(23 * 60) }
    var endMin by remember { mutableIntStateOf(7 * 60) }
    var pickingStart by remember { mutableStateOf<Boolean?>(null) }

    val canSave = appGlob.trim().isNotEmpty() || useSchedule

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = t("Add Privacy Zone", "Новая зона приватности"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(t("Zone name", "Название")) },
                placeholder = { Text(t("e.g. Banking Apps", "Например: Банковские приложения")) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.brand,
                    unfocusedBorderColor = colors.line,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                ),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = t("Privacy action", "Действие"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val options = listOf(
                        PrivacyAction.MASK to t("MASK (Hide name)", "MASK (Скрыть имя)"),
                        PrivacyAction.DROP to t("DROP (Ignore)", "DROP (Игнорировать)"),
                    )
                    options.forEachIndexed { idx, (mode, label) ->
                        val selected = action == mode
                        val accent = if (mode == PrivacyAction.DROP) colors.danger else colors.warn
                        SegmentedButton(
                            selected = selected,
                            onClick = { action = mode },
                            shape = SegmentedButtonDefaults.itemShape(idx, options.size),
                            icon = {},
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = accent.copy(alpha = if (colors.isDark) 0.20f else 0.14f),
                                activeContentColor = accent,
                                activeBorderColor = accent.copy(alpha = 0.55f),
                                inactiveContainerColor = colors.surface2,
                                inactiveContentColor = colors.ink2,
                                inactiveBorderColor = colors.line,
                            ),
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = appGlob,
                onValueChange = { appGlob = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(t("App or package pattern", "Шаблон приложения / пакета")) },
                placeholder = { Text(t("e.g. *bank* or com.example.app", "Например: *bank* или com.example.app")) },
                supportingText = {
                    Text(
                        text = t(
                            "Leave blank when using a schedule to cover all apps.",
                            "Оставьте пустым при расписании, чтобы правило действовало на все приложения.",
                        ),
                        color = colors.ink3,
                    )
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.brand,
                    unfocusedBorderColor = colors.line,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                ),
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.surface2,
                border = BorderStroke(1.dp, colors.line),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = t("Limit to time window", "Ограничить по времени"),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.ink,
                        )
                        Switch(
                            checked = useSchedule,
                            onCheckedChange = { useSchedule = it },
                            colors = sqrnSwitchColors(),
                        )
                    }

                    if (useSchedule) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PrivacyTimeBox(
                                label = t("From", "С"),
                                minutes = startMin,
                                modifier = Modifier.weight(1f),
                                onClick = { pickingStart = true },
                            )
                            PrivacyTimeBox(
                                label = t("Until", "До"),
                                minutes = endMin,
                                modifier = Modifier.weight(1f),
                                onClick = { pickingStart = false },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.lineStrong),
                ) {
                    Text(t("Cancel", "Отмена"), color = colors.ink2)
                }
                Button(
                    onClick = {
                        val trimmedGlob = appGlob.trim().takeIf { it.isNotEmpty() }
                        val resolvedName = name.trim().ifEmpty {
                            trimmedGlob ?: if (action == PrivacyAction.DROP) {
                                t("Private Drop Window", "Скрытое окно (DROP)")
                            } else {
                                t("Private Mask Window", "Скрытое окно (MASK)")
                            }
                        }
                        onSave(
                            PrivacyRuleModel(
                                ruleId = "",
                                name = resolvedName,
                                mode = action,
                                matchAppGlob = trimmedGlob,
                                schedule = if (useSchedule) {
                                    DailyScheduleWindow(startMin = startMin, endMin = endMin)
                                } else {
                                    null
                                },
                                enabled = true,
                            )
                        )
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.brand,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(t("Add zone", "Добавить"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    val startPick = pickingStart
    if (startPick != null) {
        val currentMin = if (startPick) startMin else endMin
        val pickerState = rememberTimePickerState(
            initialHour = (currentMin / 60).coerceIn(0, 23),
            initialMinute = (currentMin % 60).coerceIn(0, 59),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { pickingStart = null },
            containerColor = colors.surface,
            title = {
                Text(
                    text = if (startPick) t("Start time", "Начало") else t("End time", "Конец"),
                    color = colors.ink,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = pickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mins = pickerState.hour * 60 + pickerState.minute
                        if (startPick) startMin = mins else endMin = mins
                        pickingStart = null
                    }
                ) {
                    Text(t("OK", "Готово"), color = colors.brand, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingStart = null }) {
                    Text(t("Cancel", "Отмена"), color = colors.ink2)
                }
            },
        )
    }
}

@Composable
private fun PrivacyTimeBox(
    label: String,
    minutes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSqrnColors.current
    Surface(
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(label, style = MaterialTheme.typography.labelSmall, color = colors.ink3)
                Text(
                    text = formatMin(minutes),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = colors.brand,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ColorPaletteGrid(
    selectedHex: String?,
    onSelect: (index: Int, hex: String) -> Unit,
) {
    val colors = LocalSqrnColors.current
    val rows = remember { MODERN_PALETTE_DARK.withIndex().toList().chunked(6) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (indexed in row) {
                    val swatchHex = indexed.value
                    val swatchColor = parseHexColor(swatchHex)
                    val isSelected = selectedHex.equals(swatchHex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(indexed.index, swatchHex) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) colors.ink else colors.lineStrong,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                repeat(6 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun sqrnSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = LocalSqrnColors.current.brand,
    uncheckedThumbColor = LocalSqrnColors.current.ink2,
    uncheckedTrackColor = LocalSqrnColors.current.surface3,
    uncheckedBorderColor = LocalSqrnColors.current.lineStrong,
)

private fun normalizeHexOrNull(raw: String): String? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    if (!cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return "#${cleaned.uppercase(Locale.US)}"
}

private fun formatMin(minutesOfDay: Int): String {
    val wrapped = ((minutesOfDay % 1440) + 1440) % 1440
    return String.format(Locale.US, "%02d:%02d", wrapped / 60, wrapped % 60)
}

private fun formatTimestamp(utcMs: Long): String = runCatching {
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())
    Instant.ofEpochMilli(utcMs).atZone(ZoneId.systemDefault()).format(formatter)
}.getOrDefault(utcMs.toString())

private fun canDrawOverlaysSafe(context: Context): Boolean = runCatching {
    Settings.canDrawOverlays(context)
}.getOrDefault(false)

private fun openUsageAccessSettingsSafe(context: Context) {
    val primary = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(primary) }
        .onFailure { openAppDetailsFallback(context) }
}

private fun openOverlaySettingsSafe(context: Context) {
    val pkgIntent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(pkgIntent) }
        .onFailure {
            val generic = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(generic) }
                .onFailure { openAppDetailsFallback(context) }
        }
}

private fun openAccessibilitySettingsSafe(context: Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { openAppDetailsFallback(context) }
}

private fun openAppDetailsFallback(context: Context) {
    val fallback = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(fallback) }
}
