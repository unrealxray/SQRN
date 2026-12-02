package dev.sqrn.android.ui.focus

import android.os.Build
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sqrn.android.collector.FocusEnforcerService
import dev.sqrn.android.collector.SqrnFocusTileService
import dev.sqrn.android.data.model.AppOverrideModel
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DailyScheduleWindow
import dev.sqrn.android.data.model.EnforcementMode
import dev.sqrn.android.data.model.FocusCondition
import dev.sqrn.android.data.model.FocusRuleModel
import dev.sqrn.android.data.model.FocusSessionModel
import dev.sqrn.android.data.model.FocusTargetKind
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.engine.DEFAULT_UNCATEGORIZED
import dev.sqrn.android.engine.InstalledAppMeta
import dev.sqrn.android.ui.components.AppIconImage
import dev.sqrn.android.ui.components.CategoryBadge
import dev.sqrn.android.ui.i18n.fmtDuration
import dev.sqrn.android.ui.theme.LocalSqrnColors
import dev.sqrn.android.ui.theme.parseHexColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val FOCUS_PRESETS_MIN = listOf(25, 45, 60, 90)
private val WEEKDAYS_LIST = listOf(1, 2, 3, 4, 5)

private enum class ConditionTab { DAILY_LIMIT, SCHEDULE, FOCUS_ONLY }

private data class AppPickerOption(
    val appId: String,
    val packageName: String?,
    val label: String,
)

private sealed interface RuleEditorState {
    data object New : RuleEditorState
    data class Edit(val rule: FocusRuleModel) : RuleEditorState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(
    repo: SqrnRepository,
    prefs: UiPreferencesModel,
    categories: List<CategoryModel>,
    overrides: List<AppOverrideModel>,
    rules: List<FocusRuleModel>,
    activeSession: FocusSessionModel?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSqrnColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isRu = prefs.language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val snackbarHostState = remember { SnackbarHostState() }
    var editorState by remember { mutableStateOf<RuleEditorState?>(null) }

    var installedApps by remember { mutableStateOf<List<InstalledAppMeta>>(emptyList()) }
    LaunchedEffect(Unit) {
        installedApps = withContext(Dispatchers.IO) {
            runCatching { repo.appInfoCache.listLaunchableApps() }.getOrDefault(emptyList())
        }
    }

    val categoriesById = remember(categories) { categories.associateBy { it.categoryId } }
    val overridesById = remember(overrides) { overrides.associateBy { it.appId } }
    val installedById = remember(installedApps) { installedApps.associateBy { it.appId } }

    val allAppOptions = remember(overrides, installedApps) {
        val map = LinkedHashMap<String, AppPickerOption>()
        for (ov in overrides) {
            val installed = installedById[ov.appId]
            val label = ov.displayName?.takeIf { it.isNotBlank() }
                ?: installed?.label
                ?: ov.appId
            map[ov.appId] = AppPickerOption(
                appId = ov.appId,
                packageName = ov.packageName ?: installed?.packageName,
                label = label,
            )
        }
        for (app in installedApps) {
            if (!map.containsKey(app.appId)) {
                map[app.appId] = AppPickerOption(
                    appId = app.appId,
                    packageName = app.packageName,
                    label = app.label,
                )
            }
        }
        map.values.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    val visibleRules = remember(rules) { rules.filter { !it.deleted } }
    val enabledCount = remember(visibleRules) { visibleRules.count { it.enabled } }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editorState = RuleEditorState.New },
                containerColor = colors.brand,
                contentColor = Color.White,
                shape = RoundedCornerShape(18.dp),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        text = t("Add rule", "Правило"),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "focus_header") {
                Text(
                    text = t("Focus", "Фокус"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.ink,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }

            item(key = "focus_session_card") {
                FocusSessionCard(
                    activeSession = activeSession,
                    defaultDurationMin = prefs.defaultFocusDurationMin,
                    language = prefs.language,
                    onSelectDuration = { presetMin ->
                        scope.launch {
                            repo.updatePreferences { it.copy(defaultFocusDurationMin = presetMin) }
                        }
                    },
                    onStartSession = { durationMin ->
                        scope.launch {
                            repo.startFocusSession(durationMin = durationMin)
                            FocusEnforcerService.start(context)
                        }
                    },
                    onStopSession = {
                        scope.launch {
                            repo.stopFocusSession()
                            FocusEnforcerService.syncState(context)
                        }
                    },
                    onAddQuickSettingsTile = {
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
                )
            }

            item(key = "rules_section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = t("Active Rules", "Активные правила"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Surface(
                        color = colors.surface2,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, colors.line),
                    ) {
                        Text(
                            text = if (isRu) {
                                "$enabledCount из ${visibleRules.size} вкл."
                            } else {
                                "$enabledCount of ${visibleRules.size} on"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.ink2,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (visibleRules.isEmpty()) {
                item(key = "empty_rules") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.ink3,
                                modifier = Modifier.size(32.dp),
                            )
                            Text(
                                text = t("No focus rules yet", "Правил фокуса пока нет"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            Text(
                                text = t(
                                    "Tap + Add rule to set a daily limit, quiet schedule, or focus-only guard for any app or category.",
                                    "Нажмите «+ Правило», чтобы задать дневной лимит, расписание или блокировку на время фокуса.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.ink2,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                items(items = visibleRules, key = { it.ruleId }) { rule ->
                    FocusRuleCard(
                        rule = rule,
                        language = prefs.language,
                        repo = repo,
                        categoriesById = categoriesById,
                        overridesById = overridesById,
                        installedById = installedById,
                        onToggleEnabled = { enabled ->
                            scope.launch {
                                repo.upsertFocusRule(rule.copy(enabled = enabled))
                            }
                        },
                        onChangeEnforcement = { mode ->
                            if (rule.enforcement != mode) {
                                scope.launch {
                                    repo.upsertFocusRule(rule.copy(enforcement = mode))
                                }
                            }
                        },
                        onEdit = { editorState = RuleEditorState.Edit(rule) },
                        onDelete = {
                            scope.launch {
                                repo.deleteFocusRule(rule.ruleId)
                                val result = snackbarHostState.showSnackbar(
                                    message = if (isRu) {
                                        "Удалено правило «${rule.name}»"
                                    } else {
                                        "Deleted \"${rule.name}\""
                                    },
                                    actionLabel = t("Undo", "Отменить"),
                                    duration = SnackbarDuration.Long,
                                )
                                if (result == SnackbarResult.ActionPerformed) {
                                    repo.upsertFocusRule(rule.copy(deleted = false))
                                }
                            }
                        },
                    )
                }
            }

            item(key = "user_space_footer") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface2.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Text(
                        text = t(
                            "User-space enforcement only: Soft Nudge shows a 10s pause overlay; Hard Block returns to Home. No Device Admin, root, or anti-uninstall locks.",
                            "Только user-space контроль: мягкий режим показывает 10-сек паузу, жёсткий возвращает на рабочий стол. Без Device Admin, root и запрета удаления.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.ink3,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

    val currentEditor = editorState
    if (currentEditor != null) {
        FocusRuleEditorSheet(
            initialRule = (currentEditor as? RuleEditorState.Edit)?.rule,
            language = prefs.language,
            repo = repo,
            categories = categories,
            appOptions = allAppOptions,
            onDismiss = { editorState = null },
            onSave = { savedRule ->
                editorState = null
                scope.launch {
                    repo.upsertFocusRule(savedRule)
                }
            },
        )
    }
}

@Composable
private fun FocusSessionCard(
    activeSession: FocusSessionModel?,
    defaultDurationMin: Int,
    language: Language,
    onSelectDuration: (Int) -> Unit,
    onStartSession: (Int) -> Unit,
    onStopSession: () -> Unit,
    onAddQuickSettingsTile: () -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    var selectedPresetMin by remember(defaultDurationMin) {
        mutableIntStateOf(
            if (defaultDurationMin in FOCUS_PRESETS_MIN) defaultDurationMin
            else defaultDurationMin.coerceIn(5, 480)
        )
    }

    val isActive = activeSession != null && activeSession.active
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(
        activeSession?.sessionId,
        activeSession?.active,
        activeSession?.startedUtcMs,
        activeSession?.plannedEndUtcMs,
    ) {
        nowMs = System.currentTimeMillis()
        if (activeSession == null || !activeSession.active) return@LaunchedEffect

        val plannedEnd = activeSession.plannedEndUtcMs
        while (true) {
            val current = System.currentTimeMillis()
            nowMs = current
            if (plannedEnd != null && current >= plannedEnd) {
                onStopSession()
                break
            }
            delay(500L)
        }
    }

    val timerDisplay: String
    val progressFraction: Float?

    if (isActive && activeSession != null) {
        val effectiveNow = maxOf(nowMs, activeSession.startedUtcMs)
        val plannedEnd = activeSession.plannedEndUtcMs
        if (plannedEnd != null) {
            val maxSessionMs = (plannedEnd - activeSession.startedUtcMs).coerceAtLeast(0L)
            val remainingMs = (plannedEnd - effectiveNow).coerceIn(0L, maxSessionMs)
            val maxSeconds = maxSessionMs / 1000L
            val displaySeconds = ((remainingMs + 999L) / 1000L).coerceIn(0L, maxSeconds)
            timerDisplay = formatClockSeconds(displaySeconds)
            progressFraction = if (maxSessionMs > 0L) {
                ((maxSessionMs - remainingMs).toFloat() / maxSessionMs.toFloat()).coerceIn(0f, 1f)
            } else {
                1f
            }
        } else {
            val elapsedSec = ((effectiveNow - activeSession.startedUtcMs).coerceAtLeast(0L)) / 1000L
            timerDisplay = formatClockSeconds(elapsedSec)
            progressFraction = null
        }
    } else {
        timerDisplay = formatClockSeconds(selectedPresetMin.toLong() * 60L)
        progressFraction = null
    }

    val cardBorderColor by animateColorAsState(
        targetValue = if (isActive) colors.brand.copy(alpha = 0.55f) else colors.line,
        label = "focusCardBorder",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, cardBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isActive) colors.brand.copy(alpha = 0.18f)
                                else colors.surface2
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = if (isActive) colors.brand else colors.ink2,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = t("Focus Session", "Фокус-сессия"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.ink,
                        )
                        Text(
                            text = if (isActive) {
                                t("Focus rules active now", "Правила фокуса сейчас активны")
                            } else {
                                t("Pick duration and lock in", "Выберите длительность и начните")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.ink2,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isActive) colors.ok.copy(alpha = 0.16f) else colors.surface2,
                    border = BorderStroke(
                        1.dp,
                        if (isActive) colors.ok.copy(alpha = 0.4f) else colors.line,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isActive) colors.ok else colors.ink3),
                        )
                        Text(
                            text = if (isActive) t("Active", "Активен") else t("Ready", "Готов"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isActive) colors.ok else colors.ink2,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = timerDisplay,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        letterSpacing = 1.sp,
                    ),
                    color = if (isActive) colors.brand else colors.ink,
                )

                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = colors.brand,
                        trackColor = colors.surface3,
                        strokeCap = StrokeCap.Round,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in FOCUS_PRESETS_MIN) {
                    val selected = selectedPresetMin == preset
                    val bgColor = when {
                        selected -> colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                        else -> colors.surface2
                    }
                    val borderColor = when {
                        selected -> colors.brand
                        else -> colors.line
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .alpha(if (isActive && !selected) 0.55f else 1f),
                        shape = RoundedCornerShape(14.dp),
                        color = bgColor,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
                        onClick = {
                            if (!isActive) {
                                selectedPresetMin = preset
                                onSelectDuration(preset)
                            }
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (isRu) "${preset}м" else "${preset}m",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.brand else colors.ink2,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (isActive) onStopSession() else onStartSession(selectedPresetMin)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) colors.danger else colors.brand,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isActive) {
                        t("Stop Focus", "Остановить фокус")
                    } else {
                        t("Start Focus (${selectedPresetMin}m)", "Начать фокус (${selectedPresetMin}м)")
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            FilledTonalButton(
                onClick = onAddQuickSettingsTile,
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
                    text = t("Add to Quick Settings", "Добавить в шторку"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FocusRuleCard(
    rule: FocusRuleModel,
    language: Language,
    repo: SqrnRepository,
    categoriesById: Map<String, CategoryModel>,
    overridesById: Map<String, AppOverrideModel>,
    installedById: Map<String, InstalledAppMeta>,
    onToggleEnabled: (Boolean) -> Unit,
    onChangeEnforcement: (EnforcementMode) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val primaryTarget = rule.targetApps.firstOrNull().orEmpty()
    val extraTargets = (rule.targetApps.size - 1).coerceAtLeast(0)

    val conditionSummary = formatConditionSummary(rule.condition, rule.usedTodayMin, language)
    val isOverDailyLimit = rule.condition is FocusCondition.DailyLimit &&
        (rule.usedTodayMin ?: 0) >= rule.condition.maxMinutes

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (rule.enabled) 1f else 0.65f),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (rule.targetKind) {
                    FocusTargetKind.APP -> {
                        val ov = overridesById[primaryTarget]
                        val inst = installedById[primaryTarget]
                        val pkg = ov?.packageName ?: inst?.packageName
                        val appLabel = ov?.displayName?.takeIf { it.isNotBlank() }
                            ?: inst?.label
                            ?: rule.name
                        AppIconImage(
                            appId = primaryTarget.ifBlank { rule.name },
                            packageName = pkg,
                            appName = appLabel,
                            appInfoCache = repo.appInfoCache,
                            size = 40.dp,
                        )
                    }
                    FocusTargetKind.CATEGORY -> {
                        val cat = categoriesById[primaryTarget] ?: DEFAULT_UNCATEGORIZED
                        val catColor = parseHexColor(if (colors.isDark) cat.colorDark else cat.colorLight)
                        CategoryBadge(
                            iconKey = cat.iconKey,
                            color = catColor,
                            size = 40.dp,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = rule.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            color = colors.surface2,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, colors.line),
                        ) {
                            val tagBase = if (rule.targetKind == FocusTargetKind.APP) {
                                t("App", "Приложение")
                            } else {
                                t("Category", "Категория")
                            }
                            val tagText = if (extraTargets > 0) "$tagBase +$extraTargets" else tagBase
                            Text(
                                text = tagText,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink2,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Text(
                        text = conditionSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOverDailyLimit && rule.enabled) colors.warn else colors.ink2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.brand,
                        uncheckedThumbColor = colors.ink2,
                        uncheckedTrackColor = colors.surface3,
                        uncheckedBorderColor = colors.lineStrong,
                    ),
                )
            }

            HorizontalDivider(thickness = 1.dp, color = colors.line)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.weight(1f),
                ) {
                    val modes = listOf(EnforcementMode.SOFT_NUDGE, EnforcementMode.HARD_BLOCK)
                    modes.forEachIndexed { idx, mode ->
                        val selected = rule.enforcement == mode
                        val accentColor = if (mode == EnforcementMode.HARD_BLOCK) colors.danger else colors.brand
                        SegmentedButton(
                            selected = selected,
                            onClick = { onChangeEnforcement(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                            icon = {},
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = accentColor.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                activeContentColor = accentColor,
                                activeBorderColor = accentColor.copy(alpha = 0.55f),
                                inactiveContainerColor = colors.surface2,
                                inactiveContentColor = colors.ink2,
                                inactiveBorderColor = colors.line,
                            ),
                            label = {
                                Text(
                                    text = if (mode == EnforcementMode.SOFT_NUDGE) {
                                        t("Soft Nudge", "Мягкий")
                                    } else {
                                        t("Hard Block", "Жёсткий")
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = t("Edit rule", "Редактировать правило"),
                        tint = colors.ink2,
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = t("Delete rule", "Удалить правило"),
                        tint = colors.danger,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FocusRuleEditorSheet(
    initialRule: FocusRuleModel?,
    language: Language,
    repo: SqrnRepository,
    categories: List<CategoryModel>,
    appOptions: List<AppPickerOption>,
    onDismiss: () -> Unit,
    onSave: (FocusRuleModel) -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    fun t(en: String, ru: String): String = if (isRu) ru else en

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var targetKind by remember {
        mutableStateOf(initialRule?.targetKind ?: FocusTargetKind.APP)
    }
    var selectedTargets by remember {
        mutableStateOf(initialRule?.targetApps.orEmpty().toSet())
    }
    var searchQuery by remember { mutableStateOf("") }
    var ruleName by remember { mutableStateOf(initialRule?.name.orEmpty()) }
    var userEditedName by remember { mutableStateOf(initialRule != null) }

    val initialConditionTab = when (initialRule?.condition) {
        is FocusCondition.DailyLimit, null -> ConditionTab.DAILY_LIMIT
        is FocusCondition.Schedule -> ConditionTab.SCHEDULE
        is FocusCondition.FocusSessionOnly -> ConditionTab.FOCUS_ONLY
    }
    var conditionTab by remember { mutableStateOf(initialConditionTab) }

    val initialLimitMin = (initialRule?.condition as? FocusCondition.DailyLimit)?.maxMinutes ?: 30
    var dailyLimitText by remember { mutableStateOf(initialLimitMin.toString()) }

    val initialWindow = (initialRule?.condition as? FocusCondition.Schedule)?.windows?.firstOrNull()
    var scheduleStartMin by remember { mutableIntStateOf(initialWindow?.startMin ?: (22 * 60)) }
    var scheduleEndMin by remember { mutableIntStateOf(initialWindow?.endMin ?: (6 * 60)) }
    var weekdaysOnly by remember {
        mutableStateOf(
            initialWindow != null &&
                initialWindow.daysOfWeek.sorted() == WEEKDAYS_LIST
        )
    }
    var pickingTimeForStart by remember { mutableStateOf<Boolean?>(null) }

    var enforcement by remember {
        mutableStateOf(initialRule?.enforcement ?: EnforcementMode.SOFT_NUDGE)
    }

    val filteredApps = remember(appOptions, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        if (q.isEmpty()) appOptions
        else appOptions.filter {
            it.label.lowercase(Locale.getDefault()).contains(q) ||
                it.appId.lowercase(Locale.getDefault()).contains(q) ||
                (it.packageName?.lowercase(Locale.getDefault())?.contains(q) == true)
        }
    }

    val sortedCategories = remember(categories, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        categories
            .filter { !it.deleted }
            .sortedBy { it.sortOrder }
            .filter {
                q.isEmpty() ||
                    it.name.lowercase(Locale.getDefault()).contains(q) ||
                    it.categoryId.lowercase(Locale.getDefault()).contains(q)
            }
    }

    fun refreshAutoName(newTargets: Set<String>, kind: FocusTargetKind) {
        if (userEditedName) return
        val first = newTargets.firstOrNull()
        if (first == null) {
            ruleName = ""
            return
        }
        val baseLabel = if (kind == FocusTargetKind.APP) {
            appOptions.firstOrNull { it.appId == first }?.label ?: first
        } else {
            categories.firstOrNull { it.categoryId == first }?.name ?: first
        }
        ruleName = if (newTargets.size > 1) "$baseLabel +${newTargets.size - 1}" else baseLabel
    }

    val parsedLimitMin = dailyLimitText.trim().toIntOrNull()
    val limitValid = conditionTab != ConditionTab.DAILY_LIMIT ||
        (parsedLimitMin != null && parsedLimitMin in 1..600)
    val canSave = selectedTargets.isNotEmpty() && limitValid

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
                text = if (initialRule == null) {
                    t("New Focus Rule", "Новое правило фокуса")
                } else {
                    t("Edit Focus Rule", "Редактировать правило")
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
            )

            // Target kind
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = t("Target", "Объект"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val kinds = listOf(FocusTargetKind.APP, FocusTargetKind.CATEGORY)
                    kinds.forEachIndexed { idx, kind ->
                        val selected = targetKind == kind
                        SegmentedButton(
                            selected = selected,
                            onClick = {
                                if (targetKind != kind) {
                                    targetKind = kind
                                    selectedTargets = emptySet()
                                    searchQuery = ""
                                    refreshAutoName(emptySet(), kind)
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = kinds.size),
                            icon = {
                                Icon(
                                    imageVector = if (kind == FocusTargetKind.APP) {
                                        Icons.Rounded.Apps
                                    } else {
                                        Icons.Rounded.Category
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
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
                                    text = if (kind == FocusTargetKind.APP) {
                                        t("App", "Приложение")
                                    } else {
                                        t("Category", "Категория")
                                    },
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            }

            // Searchable picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = if (targetKind == FocusTargetKind.APP) {
                                t("Search installed or observed apps...", "Поиск приложений...")
                            } else {
                                t("Search categories...", "Поиск категорий...")
                            },
                            color = colors.ink3,
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.ink3)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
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

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface2,
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    if (targetKind == FocusTargetKind.APP) {
                        if (filteredApps.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = t("No matching apps found", "Приложения не найдены"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                items(filteredApps, key = { it.appId }) { app ->
                                    val isSelected = app.appId in selectedTargets
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .clickable {
                                                val next = if (isSelected) {
                                                    selectedTargets - app.appId
                                                } else {
                                                    selectedTargets + app.appId
                                                }
                                                selectedTargets = next
                                                refreshAutoName(next, targetKind)
                                            }
                                            .background(
                                                if (isSelected) colors.brand.copy(alpha = 0.12f)
                                                else Color.Transparent
                                            )
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        AppIconImage(
                                            appId = app.appId,
                                            packageName = app.packageName,
                                            appName = app.label,
                                            appInfoCache = repo.appInfoCache,
                                            size = 34.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = app.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = colors.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (app.packageName != null) {
                                                Text(
                                                    text = app.packageName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.ink3,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (isSelected) {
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
                    } else {
                        if (sortedCategories.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = t("No matching categories", "Категории не найдены"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink3,
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                items(sortedCategories, key = { it.categoryId }) { cat ->
                                    val isSelected = cat.categoryId in selectedTargets
                                    val catColor = parseHexColor(if (colors.isDark) cat.colorDark else cat.colorLight)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .clickable {
                                                val next = if (isSelected) {
                                                    selectedTargets - cat.categoryId
                                                } else {
                                                    selectedTargets + cat.categoryId
                                                }
                                                selectedTargets = next
                                                refreshAutoName(next, targetKind)
                                            }
                                            .background(
                                                if (isSelected) colors.brand.copy(alpha = 0.12f)
                                                else Color.Transparent
                                            )
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        CategoryBadge(
                                            iconKey = cat.iconKey,
                                            color = catColor,
                                            size = 34.dp,
                                        )
                                        Text(
                                            text = cat.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = colors.ink,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (isSelected) {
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
                }
            }

            // Rule Name
            OutlinedTextField(
                value = ruleName,
                onValueChange = {
                    ruleName = it
                    userEditedName = it.isNotBlank()
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(t("Rule name", "Название правила")) },
                placeholder = { Text(t("e.g. Social Media Limit", "Например: Лимит соцсетей")) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.brand,
                    unfocusedBorderColor = colors.line,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                ),
            )

            // Condition selector
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = t("Condition", "Условие"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val tabs = listOf(
                        ConditionTab.DAILY_LIMIT to t("Daily limit", "Лимит"),
                        ConditionTab.SCHEDULE to t("Schedule", "Расписание"),
                        ConditionTab.FOCUS_ONLY to t("Focus only", "В фокусе"),
                    )
                    tabs.forEachIndexed { idx, (tab, label) ->
                        SegmentedButton(
                            selected = conditionTab == tab,
                            onClick = { conditionTab = tab },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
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
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                when (conditionTab) {
                    ConditionTab.DAILY_LIMIT -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surface2,
                                    border = BorderStroke(1.dp, colors.line),
                                    onClick = {
                                        val cur = dailyLimitText.toIntOrNull() ?: 30
                                        dailyLimitText = (cur - 1).coerceIn(1, 600).toString()
                                    },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.Remove,
                                            contentDescription = t("Decrease 1 minute", "Уменьшить на 1 минуту"),
                                            tint = colors.ink,
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = dailyLimitText,
                                    onValueChange = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(3)
                                        dailyLimitText = digits
                                    },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    isError = !limitValid,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    label = { Text(t("Minutes per day (1–600)", "Минут в день (1–600)")) },
                                    suffix = {
                                        Text(
                                            text = t("min", "мин"),
                                            color = colors.ink2,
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

                                Surface(
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.surface2,
                                    border = BorderStroke(1.dp, colors.line),
                                    onClick = {
                                        val cur = dailyLimitText.toIntOrNull() ?: 30
                                        dailyLimitText = (cur + 1).coerceIn(1, 600).toString()
                                    },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.Add,
                                            contentDescription = t("Increase 1 minute", "Увеличить на 1 минуту"),
                                            tint = colors.ink,
                                        )
                                    }
                                }
                            }

                            if (!limitValid) {
                                Text(
                                    text = t("Enter a whole number from 1 to 600", "Введите целое число от 1 до 600"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.danger,
                                )
                            } else if (parsedLimitMin != null) {
                                Text(
                                    text = "${t("Allowance", "Лимит")}: ${fmtDuration(parsedLimitMin.toLong() * 60_000L, language)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.ink3,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (quick in listOf(15, 30, 60, 120)) {
                                    FilterChip(
                                        selected = parsedLimitMin == quick,
                                        onClick = { dailyLimitText = quick.toString() },
                                        label = { Text(if (isRu) "${quick}м" else "${quick}m") },
                                        modifier = Modifier.weight(1f),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = colors.brand.copy(alpha = 0.18f),
                                            selectedLabelColor = colors.brand,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    ConditionTab.SCHEDULE -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TimeSlotButton(
                                    label = t("From", "С"),
                                    minutesOfDay = scheduleStartMin,
                                    modifier = Modifier.weight(1f),
                                    onClick = { pickingTimeForStart = true },
                                )
                                TimeSlotButton(
                                    label = t("Until", "До"),
                                    minutesOfDay = scheduleEndMin,
                                    modifier = Modifier.weight(1f),
                                    onClick = { pickingTimeForStart = false },
                                )
                            }

                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                SegmentedButton(
                                    selected = !weekdaysOnly,
                                    onClick = { weekdaysOnly = false },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                    icon = {},
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                        activeContentColor = colors.brand,
                                        activeBorderColor = colors.brand.copy(alpha = 0.6f),
                                        inactiveContainerColor = colors.surface2,
                                        inactiveContentColor = colors.ink2,
                                        inactiveBorderColor = colors.line,
                                    ),
                                    label = { Text(t("Every day", "Каждый день")) },
                                )
                                SegmentedButton(
                                    selected = weekdaysOnly,
                                    onClick = { weekdaysOnly = true },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                    icon = {},
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.brand.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                                        activeContentColor = colors.brand,
                                        activeBorderColor = colors.brand.copy(alpha = 0.6f),
                                        inactiveContainerColor = colors.surface2,
                                        inactiveContentColor = colors.ink2,
                                        inactiveBorderColor = colors.line,
                                    ),
                                    label = { Text(t("Weekdays (Mon–Fri)", "Будни (Пн–Пт)")) },
                                )
                            }
                        }
                    }

                    ConditionTab.FOCUS_ONLY -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surface2,
                            border = BorderStroke(1.dp, colors.line),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = colors.brand,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = t(
                                        "Enforced automatically whenever a Focus Session is running.",
                                        "Срабатывает автоматически, пока активна фокус-сессия.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.ink2,
                                )
                            }
                        }
                    }
                }
            }

            // Enforcement mode (strictly 2 user-space modes)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = t("Enforcement mode", "Режим ограничения"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink2,
                )
                EnforcementChoiceCard(
                    title = t("Soft Nudge", "Мягкое напоминание"),
                    subtitle = t(
                        "10s pause overlay with a 10m snooze option",
                        "Пауза 10 сек поверх экрана и отсрочка на 10 мин",
                    ),
                    icon = Icons.Rounded.Shield,
                    accent = colors.brand,
                    selected = enforcement == EnforcementMode.SOFT_NUDGE,
                    onClick = { enforcement = EnforcementMode.SOFT_NUDGE },
                )
                EnforcementChoiceCard(
                    title = t("Hard User-Space Block", "Жёсткий блок (user-space)"),
                    subtitle = t(
                        "Instant return to Home screen · Zero Device Admin",
                        "Мгновенный возврат на рабочий стол · Без Device Admin",
                    ),
                    icon = Icons.Rounded.Block,
                    accent = colors.danger,
                    selected = enforcement == EnforcementMode.HARD_BLOCK,
                    onClick = { enforcement = EnforcementMode.HARD_BLOCK },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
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
                        val condition = when (conditionTab) {
                            ConditionTab.DAILY_LIMIT -> FocusCondition.DailyLimit(
                                maxMinutes = (parsedLimitMin ?: 30).coerceIn(1, 600),
                            )
                            ConditionTab.SCHEDULE -> FocusCondition.Schedule(
                                windows = listOf(
                                    DailyScheduleWindow(
                                        startMin = scheduleStartMin,
                                        endMin = scheduleEndMin,
                                        daysOfWeek = if (weekdaysOnly) WEEKDAYS_LIST else emptyList(),
                                    )
                                )
                            )
                            ConditionTab.FOCUS_ONLY -> FocusCondition.FocusSessionOnly()
                        }

                        val finalName = ruleName.trim().ifEmpty {
                            val first = selectedTargets.first()
                            if (targetKind == FocusTargetKind.APP) {
                                appOptions.firstOrNull { it.appId == first }?.label ?: first
                            } else {
                                categories.firstOrNull { it.categoryId == first }?.name ?: first
                            }
                        }

                        val base = initialRule ?: FocusRuleModel(
                            ruleId = "",
                            name = finalName,
                            enforcement = enforcement,
                            targetKind = targetKind,
                            targetApps = selectedTargets.toList(),
                            condition = condition,
                            nudgeDelaySec = 10,
                            snoozeMin = 10,
                            enabled = true,
                        )
                        onSave(
                            base.copy(
                                name = finalName,
                                enforcement = enforcement,
                                targetKind = targetKind,
                                targetApps = selectedTargets.toList(),
                                condition = condition,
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
                    Text(
                        text = t("Save rule", "Сохранить"),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    val isPickingStart = pickingTimeForStart
    if (isPickingStart != null) {
        val currentMinutes = if (isPickingStart) scheduleStartMin else scheduleEndMin
        ScheduleTimePickerDialog(
            title = if (isPickingStart) t("Start time", "Начало") else t("End time", "Конец"),
            initialHour = (currentMinutes / 60).coerceIn(0, 23),
            initialMinute = (currentMinutes % 60).coerceIn(0, 59),
            language = language,
            onDismiss = { pickingTimeForStart = null },
            onConfirm = { hour, minute ->
                val totalMin = hour * 60 + minute
                if (isPickingStart) scheduleStartMin = totalMin else scheduleEndMin = totalMin
                pickingTimeForStart = null
            },
        )
    }
}

@Composable
private fun TimeSlotButton(
    label: String,
    minutesOfDay: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSqrnColors.current
    Surface(
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface2,
        border = BorderStroke(1.dp, colors.line),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink3,
                )
                Text(
                    text = formatMinutesOfDay(minutesOfDay),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = colors.brand,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTimePickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    language: Language,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val colors = LocalSqrnColors.current
    val isRu = language == Language.RU
    val pickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        titleContentColor = colors.ink,
        textContentColor = colors.ink,
        title = {
            Text(text = title, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pickerState.hour, pickerState.minute) }) {
                Text(if (isRu) "Готово" else "OK", color = colors.brand, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isRu) "Отмена" else "Cancel", color = colors.ink2)
            }
        },
    )
}

@Composable
private fun EnforcementChoiceCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalSqrnColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = if (colors.isDark) 0.16f else 0.10f) else colors.surface2,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else colors.line),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else colors.ink2,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) colors.ink else colors.ink2,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.ink3,
                )
            }
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = if (selected) accent else colors.ink3,
                        shape = CircleShape,
                    )
                    .background(if (selected) accent else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

private fun formatClockSeconds(totalSeconds: Long): String {
    val safeSec = totalSeconds.coerceAtLeast(0L)
    val hours = safeSec / 3600L
    val mins = (safeSec % 3600L) / 60L
    val secs = safeSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

private fun formatMinutesOfDay(minutesOfDay: Int): String {
    val wrapped = ((minutesOfDay % 1440) + 1440) % 1440
    val h = wrapped / 60
    val m = wrapped % 60
    return String.format(Locale.US, "%02d:%02d", h, m)
}

private fun formatConditionSummary(
    condition: FocusCondition,
    usedTodayMin: Int?,
    language: Language,
): String {
    val isRu = language == Language.RU
    return when (condition) {
        is FocusCondition.DailyLimit -> {
            val used = (usedTodayMin ?: 0).coerceAtLeast(0)
            val max = condition.maxMinutes.coerceAtLeast(1)
            if (isRu) {
                "Дневной лимит · ${max}м · ${used}м/${max}м"
            } else {
                "Daily limit · ${max}m · ${used}m/${max}m"
            }
        }
        is FocusCondition.Schedule -> {
            val win = condition.windows.firstOrNull()
            if (win == null) {
                if (isRu) "Расписание" else "Schedule"
            } else {
                val range = "${formatMinutesOfDay(win.startMin)}–${formatMinutesOfDay(win.endMin)}"
                val days = formatDaysScope(win.daysOfWeek, isRu)
                if (isRu) "Расписание · $range · $days" else "Schedule · $range · $days"
            }
        }
        is FocusCondition.FocusSessionOnly -> {
            if (isRu) "Только в фокусе" else "Focus only"
        }
    }
}

private fun formatDaysScope(daysOfWeek: List<Int>, isRu: Boolean): String {
    val sorted = daysOfWeek.distinct().sorted()
    return when {
        sorted.isEmpty() || sorted.size == 7 -> if (isRu) "Каждый день" else "Every day"
        sorted == WEEKDAYS_LIST -> if (isRu) "Будни" else "Weekdays"
        sorted == listOf(6, 7) -> if (isRu) "Выходные" else "Weekends"
        else -> {
            val names = if (isRu) {
                listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
            } else {
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            }
            sorted.mapNotNull { names.getOrNull(it - 1) }.joinToString(", ")
        }
    }
}
