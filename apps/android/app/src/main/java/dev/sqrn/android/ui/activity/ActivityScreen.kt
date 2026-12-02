package dev.sqrn.android.ui.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sqrn.android.collector.UsageCollector
import dev.sqrn.android.data.model.ActivityPeriod
import dev.sqrn.android.data.model.AppOverrideModel
import dev.sqrn.android.data.model.AppUsageRow
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.DeviceInfo
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.MonthDayCell
import dev.sqrn.android.data.model.MonthStats
import dev.sqrn.android.data.model.Platform
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.model.WeekBarMode
import dev.sqrn.android.data.model.WeekStats
import dev.sqrn.android.data.model.YearStats
import dev.sqrn.android.data.repo.SqrnRepository
import dev.sqrn.android.ui.components.AppIconImage
import dev.sqrn.android.ui.components.CategoryBadge
import dev.sqrn.android.ui.components.DonutChartCanvas
import dev.sqrn.android.ui.components.MonthCalendarGrid
import dev.sqrn.android.ui.components.WeekBarChartCanvas
import dev.sqrn.android.ui.components.YearHeatmapGrid
import dev.sqrn.android.ui.i18n.SqrnStrings
import dev.sqrn.android.ui.i18n.fmtDuration
import dev.sqrn.android.ui.i18n.sqrnStrings
import dev.sqrn.android.ui.theme.LocalSqrnColors
import dev.sqrn.android.ui.theme.resolveColor
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private const val DEFAULT_COLLAPSED_APP_COUNT = 8
private const val SWIPE_STEP_THRESHOLD_PX = 72f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    repo: SqrnRepository,
    prefs: UiPreferencesModel,
    devices: List<DeviceInfo>,
    categories: List<CategoryModel>,
    overrides: List<AppOverrideModel>,
    onOpenUsageSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val palette = LocalSqrnColors.current
    val lang = prefs.language
    val s = remember(lang) { sqrnStrings(lang) }

    var hasUsageAccess by remember { mutableStateOf(UsageCollector.hasUsageAccess(context)) }
    var resumeTick by remember { mutableIntStateOf(0) }

    // Re-evaluate Usage Access permission & trigger fresh usage scrape whenever returning from Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasUsageAccess = UsageCollector.hasUsageAccess(context)
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasUsageAccess, resumeTick) {
        if (hasUsageAccess) {
            runCatching { repo.refreshUsageStats() }
        }
    }

    var period by remember { mutableStateOf(ActivityPeriod.DAY) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var selectedDeviceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var appsExpanded by remember(selectedDate, period) { mutableStateOf(false) }

    // Drop stale device filter IDs if device list changes
    LaunchedEffect(devices) {
        val validIds = devices.mapTo(mutableSetOf()) { it.deviceId }
        val filtered = selectedDeviceIds.intersect(validIds)
        if (filtered != selectedDeviceIds) {
            selectedDeviceIds = filtered
        }
    }

    val activeDeviceFilter: Set<String>? = remember(selectedDeviceIds) {
        selectedDeviceIds.takeIf { it.isNotEmpty() }
    }

    var dayStats by remember { mutableStateOf<DayStats?>(null) }
    var weekStats by remember { mutableStateOf<WeekStats?>(null) }
    var monthStats by remember { mutableStateOf<MonthStats?>(null) }
    var yearStats by remember { mutableStateOf<YearStats?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(
        period,
        selectedDate,
        activeDeviceFilter,
        prefs.dayGroupBy,
        devices,
        categories,
        overrides,
        resumeTick,
    ) {
        isLoading = true
        runCatching {
            when (period) {
                ActivityPeriod.DAY -> {
                    dayStats = repo.getDayStats(
                        dateIso = selectedDate.toString(),
                        deviceIds = activeDeviceFilter,
                        groupBy = prefs.dayGroupBy,
                    )
                }
                ActivityPeriod.WEEK -> {
                    val monday = selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    weekStats = repo.getWeekStats(
                        weekStartIso = monday.toString(),
                        deviceIds = activeDeviceFilter,
                    )
                }
                ActivityPeriod.MONTH -> {
                    monthStats = repo.getMonthStats(
                        year = selectedDate.year,
                        month = selectedDate.monthValue,
                        deviceIds = activeDeviceFilter,
                    )
                }
                ActivityPeriod.YEAR -> {
                    yearStats = repo.getYearStats(
                        year = selectedDate.year,
                        deviceIds = activeDeviceFilter,
                    )
                }
            }
        }
        isLoading = false
    }

    val today = remember(resumeTick) { LocalDate.now() }
    val todayIso = remember(today) { today.toString() }
    val canGoForward = remember(period, selectedDate, today) {
        when (period) {
            ActivityPeriod.DAY -> selectedDate.isBefore(today)
            ActivityPeriod.WEEK -> {
                val selectedMon = selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val todayMon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                selectedMon.isBefore(todayMon)
            }
            ActivityPeriod.MONTH -> YearMonth.from(selectedDate).isBefore(YearMonth.from(today))
            ActivityPeriod.YEAR -> selectedDate.year < today.year
        }
    }

    fun stepPeriod(delta: Long) {
        val next = when (period) {
            ActivityPeriod.DAY -> selectedDate.plusDays(delta)
            ActivityPeriod.WEEK -> selectedDate.plusWeeks(delta)
            ActivityPeriod.MONTH -> selectedDate.plusMonths(delta)
            ActivityPeriod.YEAR -> selectedDate.plusYears(delta)
        }
        selectedDate = if (next.isAfter(today)) today else next
    }

    fun jumpToDay(iso: String) {
        val parsed = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return
        selectedDate = if (parsed.isAfter(today)) today else parsed
        period = ActivityPeriod.DAY
    }

    val swipeStepBack by rememberUpdatedState { stepPeriod(-1L) }
    val swipeStepForward by rememberUpdatedState {
        if (canGoForward) stepPeriod(1L)
    }

    val horizontalSwipeModifier = Modifier.pointerInput(Unit) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
            onDragEnd = {
                when {
                    totalDrag > SWIPE_STEP_THRESHOLD_PX -> swipeStepBack()
                    totalDrag < -SWIPE_STEP_THRESHOLD_PX -> swipeStepForward()
                }
                totalDrag = 0f
            },
            onDragCancel = { totalDrag = 0f },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Usage Access permission banner (graceful degradation when denied)
        if (!hasUsageAccess) {
            item(key = "usage_access_banner") {
                UsageAccessPermissionCard(
                    strings = s,
                    onGrantClick = onOpenUsageSettings,
                )
            }
        }

        // Subtle tracking paused banner
        if (prefs.trackingPaused) {
            item(key = "tracking_paused_notice") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.warn.copy(alpha = if (palette.isDark) 0.14f else 0.11f))
                        .border(1.dp, palette.warn.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = palette.warn,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = s.trackingPausedNotice,
                        color = palette.ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // 2. Period Segmented Control (Day | Week | Month | Year)
        item(key = "period_selector") {
            val periods = listOf(
                ActivityPeriod.DAY to s.periodDay,
                ActivityPeriod.WEEK to s.periodWeek,
                ActivityPeriod.MONTH to s.periodMonth,
                ActivityPeriod.YEAR to s.periodYear,
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                periods.forEachIndexed { index, (itemPeriod, label) ->
                    val selected = period == itemPeriod
                    SegmentedButton(
                        selected = selected,
                        onClick = { period = itemPeriod },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = periods.size),
                        icon = {},
                        colors = sqrnSegmentedColors(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 3. Date Stepper (< · date/range · >) + horizontal swipe support
        item(key = "date_stepper") {
            val dateLabel = remember(period, selectedDate, today, lang) {
                formatPeriodHeader(period, selectedDate, today, lang)
            }
            DateStepperBar(
                label = dateLabel,
                canGoForward = canGoForward,
                onPrev = { stepPeriod(-1L) },
                onNext = { if (canGoForward) stepPeriod(1L) },
                onJumpToday = {
                    if (canGoForward) selectedDate = today
                },
                modifier = horizontalSwipeModifier,
            )
        }

        // 4. Device filter chips (horizontally scrollable)
        if (devices.isNotEmpty()) {
            item(key = "device_filter_chips") {
                DeviceFilterRow(
                    devices = devices,
                    selectedDeviceIds = selectedDeviceIds,
                    allLabel = s.allDevices,
                    onSelectAll = { selectedDeviceIds = emptySet() },
                    onToggleDevice = { deviceId ->
                        val updated = if (deviceId in selectedDeviceIds) {
                            selectedDeviceIds - deviceId
                        } else {
                            selectedDeviceIds + deviceId
                        }
                        selectedDeviceIds = if (updated.size >= devices.size) emptySet() else updated
                    },
                )
            }
        }

        // Subtle inline progress line while updating stats
        if (isLoading) {
            item(key = "loading_bar") {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = palette.brand,
                    trackColor = palette.surface3,
                )
            }
        }

        // 5. Active Period Content
        when (period) {
            ActivityPeriod.DAY -> {
                val stats = dayStats
                if (stats != null) {
                    // Donut card
                    item(key = "day_donut_card") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = palette.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(horizontalSwipeModifier)
                                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                // Categories | Apps segmented toggle
                                val groupOptions = listOf(
                                    GroupBy.CATEGORY to s.categories,
                                    GroupBy.APP to s.apps,
                                )
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    groupOptions.forEachIndexed { idx, (mode, label) ->
                                        val isSel = prefs.dayGroupBy == mode
                                        SegmentedButton(
                                            selected = isSel,
                                            onClick = {
                                                if (!isSel) {
                                                    scope.launch {
                                                        repo.updatePreferences { it.copy(dayGroupBy = mode) }
                                                    }
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, groupOptions.size),
                                            icon = {},
                                            colors = sqrnSegmentedColors(),
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                fontSize = 13.sp,
                                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                DonutChartCanvas(
                                    slices = stats.donutSlices,
                                    totalMs = stats.uniqueActiveMs,
                                    lang = lang,
                                    isDark = palette.isDark,
                                )
                            }
                        }
                    }

                    // Fact cards: Screen time · (Overlap when 2+ devices) · Daily average
                    item(key = "day_fact_pills") {
                        DayFactPillsRow(
                            stats = stats,
                            deviceCount = devices.size,
                            lang = lang,
                            strings = s,
                        )
                    }

                    // Unified breakdown list: Categories (with icon badges + inline app expand) OR Apps
                    item(key = "day_apps_section") {
                        DayUnifiedBreakdownCard(
                            groupBy = prefs.dayGroupBy,
                            apps = stats.apps,
                            slices = stats.donutSlices,
                            categories = categories,
                            expanded = appsExpanded,
                            onToggleExpanded = { appsExpanded = !appsExpanded },
                            repo = repo,
                            lang = lang,
                            strings = s,
                        )
                    }
                } else if (!isLoading) {
                    item(key = "day_empty") {
                        EmptyStatsCard(strings = s)
                    }
                }
            }

            ActivityPeriod.WEEK -> {
                val stats = weekStats
                if (stats != null) {
                    item(key = "week_summary") {
                        WeekSummaryHeaderCard(stats = stats, lang = lang, strings = s)
                    }

                    item(key = "week_chart_card") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = palette.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(horizontalSwipeModifier)
                                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val modeOptions = listOf(
                                    WeekBarMode.STACKED to s.byCategory,
                                    WeekBarMode.TOTAL to s.totalOnly,
                                )
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    modeOptions.forEachIndexed { idx, (mode, label) ->
                                        val isSel = prefs.weekMode == mode
                                        SegmentedButton(
                                            selected = isSel,
                                            onClick = {
                                                if (!isSel) {
                                                    scope.launch {
                                                        repo.updatePreferences { it.copy(weekMode = mode) }
                                                    }
                                                }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, modeOptions.size),
                                            icon = {},
                                            colors = sqrnSegmentedColors(),
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text(
                                                text = label,
                                                fontSize = 13.sp,
                                                fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                WeekBarChartCanvas(
                                    days = stats.days,
                                    dailyAvgMs = stats.dailyAvgMs,
                                    mode = prefs.weekMode,
                                    lang = lang,
                                    isDark = palette.isDark,
                                    onSelectDate = { iso -> jumpToDay(iso) },
                                )
                            }
                        }
                    }

                    if (stats.categoryTotals.isNotEmpty()) {
                        item(key = "week_categories") {
                            CategoryTotalsCard(
                                title = s.categories,
                                slices = stats.categoryTotals,
                                lang = lang,
                                isDark = palette.isDark,
                            )
                        }
                    }
                } else if (!isLoading) {
                    item(key = "week_empty") {
                        EmptyStatsCard(strings = s)
                    }
                }
            }

            ActivityPeriod.MONTH -> {
                val stats = monthStats
                if (stats != null) {
                    item(key = "month_summary_pills") {
                        MonthSummaryRow(stats = stats, lang = lang, strings = s)
                    }

                    item(key = "month_calendar_card") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = palette.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(horizontalSwipeModifier)
                                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
                        ) {
                            Box(modifier = Modifier.padding(14.dp)) {
                                MonthCalendarGrid(
                                    days = stats.days,
                                    todayIso = todayIso,
                                    lang = lang,
                                    isDark = palette.isDark,
                                    onOpenDay = { iso -> jumpToDay(iso) },
                                )
                            }
                        }
                    }

                    if (stats.heaviestDay != null || stats.lightestDay != null) {
                        item(key = "month_extremes") {
                            MonthExtremesCard(
                                heaviest = stats.heaviestDay,
                                lightest = stats.lightestDay,
                                lang = lang,
                                strings = s,
                                onOpenDay = { iso -> jumpToDay(iso) },
                            )
                        }
                    }

                    if (stats.categoryTotals.isNotEmpty()) {
                        item(key = "month_categories") {
                            CategoryTotalsCard(
                                title = s.categories,
                                slices = stats.categoryTotals,
                                lang = lang,
                                isDark = palette.isDark,
                            )
                        }
                    }
                } else if (!isLoading) {
                    item(key = "month_empty") {
                        EmptyStatsCard(strings = s)
                    }
                }
            }

            ActivityPeriod.YEAR -> {
                val stats = yearStats
                if (stats != null) {
                    item(key = "year_heatmap") {
                        YearHeatmapGrid(
                            stats = stats,
                            lang = lang,
                            isDark = palette.isDark,
                            onSelectDate = { iso -> jumpToDay(iso) },
                        )
                    }
                } else if (!isLoading) {
                    item(key = "year_empty") {
                        EmptyStatsCard(strings = s)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun sqrnSegmentedColors() = with(LocalSqrnColors.current) {
    SegmentedButtonDefaults.colors(
        activeContainerColor = brand.copy(alpha = if (isDark) 0.22f else 0.14f),
        activeContentColor = brand,
        activeBorderColor = brand.copy(alpha = 0.48f),
        inactiveContainerColor = surface,
        inactiveContentColor = ink2,
        inactiveBorderColor = lineStrong,
    )
}

@Composable
private fun UsageAccessPermissionCard(
    strings: SqrnStrings,
    onGrantClick: () -> Unit,
) {
    val palette = LocalSqrnColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.brand.copy(alpha = if (palette.isDark) 0.14f else 0.10f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.brand.copy(alpha = 0.36f), RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(palette.brand.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = palette.brand,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.usageAccessTitle,
                        color = palette.ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = strings.usageAccessBody,
                        color = palette.ink2,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            FilledTonalButton(
                onClick = onGrantClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = strings.grantAccess,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun DateStepperBar(
    label: String,
    canGoForward: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpToday: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onPrev,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = null,
                    tint = palette.ink,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = canGoForward, role = Role.Button, onClick = onJumpToday),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = palette.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }

            IconButton(
                onClick = onNext,
                enabled = canGoForward,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (canGoForward) palette.ink else palette.ink3.copy(alpha = 0.42f),
                )
            }
        }
    }
}

@Composable
private fun DeviceFilterRow(
    devices: List<DeviceInfo>,
    selectedDeviceIds: Set<String>,
    allLabel: String,
    onSelectAll: () -> Unit,
    onToggleDevice: (String) -> Unit,
) {
    val palette = LocalSqrnColors.current
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = palette.surface,
        labelColor = palette.ink2,
        iconColor = palette.ink2,
        selectedContainerColor = palette.brand.copy(alpha = if (palette.isDark) 0.22f else 0.14f),
        selectedLabelColor = palette.brand,
        selectedLeadingIconColor = palette.brand,
    )

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "chip_all_devices") {
            val isAll = selectedDeviceIds.isEmpty()
            FilterChip(
                selected = isAll,
                onClick = onSelectAll,
                label = {
                    Text(
                        text = allLabel,
                        fontSize = 13.sp,
                        fontWeight = if (isAll) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isAll,
                    borderColor = palette.lineStrong,
                    selectedBorderColor = palette.brand.copy(alpha = 0.50f),
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }

        items(items = devices, key = { it.deviceId }) { device ->
            val selected = device.deviceId in selectedDeviceIds
            val icon = when (device.platform) {
                Platform.ANDROID, Platform.IOS -> Icons.Rounded.Smartphone
                Platform.WINDOWS, Platform.MACOS -> Icons.Rounded.Computer
            }
            FilterChip(
                selected = selected,
                onClick = { onToggleDevice(device.deviceId) },
                label = {
                    Text(
                        text = device.name,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = chipColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = palette.lineStrong,
                    selectedBorderColor = palette.brand.copy(alpha = 0.50f),
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun DayFactPillsRow(
    stats: DayStats,
    deviceCount: Int,
    lang: Language,
    strings: SqrnStrings,
) {
    val palette = LocalSqrnColors.current
    val totalDeviceMs = remember(stats.deviceTimeMs) { stats.deviceTimeMs.values.sum() }
    val showOverlap = deviceCount >= 2 || stats.overlapMs > 0L

    val avgDeltaText: String
    val avgDeltaColor: Color
    val avg14 = stats.avg14dMs
    val delta14 = stats.deltaVs14dMs
    if (avg14 != null && avg14 > 0L && delta14 != null) {
        val pct = ((delta14.toDouble() / avg14.toDouble()) * 100.0).roundToInt()
        avgDeltaText = when {
            pct == 0 -> if (lang == Language.RU) "Как обычно" else "On average"
            pct > 0 -> "+$pct% ${strings.aboveAvg}"
            else -> "−${-pct}% ${strings.belowAvg}"
        }
        avgDeltaColor = when {
            pct >= 12 -> palette.warn
            pct <= -10 -> palette.ok
            else -> palette.ink
        }
    } else {
        avgDeltaText = "—"
        avgDeltaColor = palette.ink3
    }

    val valueFontSizeSp = if (showOverlap) 14.sp else 16.sp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FactPillCard(
            label = if (showOverlap) strings.deviceTime else strings.screenTime,
            value = fmtDuration(if (showOverlap) totalDeviceMs else stats.uniqueActiveMs, lang),
            valueColor = palette.ink,
            valueFontSize = valueFontSizeSp,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        if (showOverlap) {
            FactPillCard(
                label = strings.overlap,
                value = fmtDuration(stats.overlapMs, lang),
                valueColor = if (stats.overlapMs > 0L) palette.brand else palette.ink2,
                valueFontSize = valueFontSizeSp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        FactPillCard(
            label = strings.vsAvg14d,
            value = avgDeltaText,
            valueColor = avgDeltaColor,
            valueFontSize = valueFontSizeSp,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun FactPillCard(
    label: String,
    value: String,
    valueColor: Color,
    valueFontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSqrnColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        modifier = modifier.border(1.dp, palette.line, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = label,
                color = palette.ink3,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                color = valueColor,
                fontSize = valueFontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

private data class DayCategoryGroup(
    val categoryId: String,
    val name: String,
    val iconKey: String,
    val color: Color,
    val durationMs: Long,
    val share: Float,
    val apps: List<AppUsageRow>,
)

@Composable
private fun DayUnifiedBreakdownCard(
    groupBy: GroupBy,
    apps: List<AppUsageRow>,
    slices: List<DonutSlice>,
    categories: List<CategoryModel>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    repo: SqrnRepository,
    lang: Language,
    strings: SqrnStrings,
) {
    val palette = LocalSqrnColors.current
    val isRu = lang == Language.RU
    var expandedCatIds by remember(groupBy) { mutableStateOf<Set<String>>(emptySet()) }

    val catMap = remember(categories) { categories.associateBy { it.categoryId } }

    val categoryGroups = remember(apps, slices, catMap, palette.isDark, groupBy) {
        val buckets = LinkedHashMap<String, MutableList<AppUsageRow>>()
        for (app in apps) {
            if (app.durationMs > 0L) {
                buckets.getOrPut(app.categoryId) { mutableListOf() }.add(app)
            }
        }
        val rawGroups = mutableListOf<DayCategoryGroup>()
        for ((catId, catApps) in buckets) {
            val cat = catMap[catId]
            val first = catApps.first()
            val dur = catApps.sumOf { it.durationMs }
            val color = if (cat != null) {
                cat.resolveColor(palette.isDark)
            } else {
                first.resolveColor(palette.isDark)
            }
            rawGroups.add(
                DayCategoryGroup(
                    categoryId = catId,
                    name = cat?.name ?: first.categoryName,
                    iconKey = cat?.iconKey?.ifBlank { "cat_none" } ?: "cat_none",
                    color = color,
                    durationMs = dur,
                    share = 0f,
                    apps = catApps.sortedByDescending { it.durationMs },
                )
            )
        }
        if (groupBy == GroupBy.CATEGORY) {
            for (slice in slices) {
                if (slice.durationMs > 0L && rawGroups.none { it.categoryId == slice.id }) {
                    val cat = catMap[slice.id]
                    rawGroups.add(
                        DayCategoryGroup(
                            categoryId = slice.id,
                            name = cat?.name ?: slice.label,
                            iconKey = cat?.iconKey?.ifBlank { null } ?: slice.iconKey ?: "cat_none",
                            color = cat?.resolveColor(palette.isDark) ?: slice.resolveColor(palette.isDark),
                            durationMs = slice.durationMs,
                            share = slice.share,
                            apps = emptyList(),
                        )
                    )
                }
            }
        }
        val totalMs = rawGroups.sumOf { it.durationMs }.coerceAtLeast(1L)
        rawGroups
            .sortedByDescending { it.durationMs }
            .map { it.copy(share = it.durationMs.toFloat() / totalMs.toFloat()) }
    }

    val visibleApps = remember(apps, expanded) {
        if (expanded) apps else apps.take(DEFAULT_COLLAPSED_APP_COUNT)
    }
    val visibleCategories = remember(categoryGroups, expanded) {
        if (expanded) categoryGroups else categoryGroups.take(DEFAULT_COLLAPSED_APP_COUNT)
    }

    val totalCount = if (groupBy == GroupBy.CATEGORY) categoryGroups.size else apps.size

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (groupBy == GroupBy.CATEGORY) strings.categories else strings.apps,
                    color = palette.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (totalCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(palette.surface2)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = totalCount.toString(),
                            color = palette.ink2,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }

            if (totalCount == 0) {
                Text(
                    text = strings.noDataHint,
                    color = palette.ink3,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else if (groupBy == GroupBy.CATEGORY) {
                val maxCatMs = categoryGroups.firstOrNull()?.durationMs?.coerceAtLeast(1L) ?: 1L
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    visibleCategories.forEachIndexed { idx, grp ->
                        val isCatOpen = grp.categoryId in expandedCatIds
                        CategoryGroupListItem(
                            group = grp,
                            barFraction = (grp.durationMs.toFloat() / maxCatMs.toFloat()).coerceIn(0.03f, 1f),
                            expanded = isCatOpen,
                            isRu = isRu,
                            repo = repo,
                            lang = lang,
                            onToggle = {
                                if (grp.apps.isNotEmpty()) {
                                    expandedCatIds = if (isCatOpen) {
                                        expandedCatIds - grp.categoryId
                                    } else {
                                        expandedCatIds + grp.categoryId
                                    }
                                }
                            },
                        )
                        if (idx < visibleCategories.lastIndex) {
                            HorizontalDivider(
                                color = palette.line,
                                thickness = 0.75.dp,
                                modifier = Modifier.padding(start = 52.dp),
                            )
                        }
                    }
                }

                if (categoryGroups.size > DEFAULT_COLLAPSED_APP_COUNT) {
                    FilledTonalButton(
                        onClick = onToggleExpanded,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (expanded) {
                                strings.collapse
                            } else {
                                "${strings.showAll} (${categoryGroups.size})"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    visibleApps.forEachIndexed { idx, app ->
                        AppUsageListItem(
                            app = app,
                            repo = repo,
                            lang = lang,
                        )
                        if (idx < visibleApps.lastIndex) {
                            HorizontalDivider(
                                color = palette.line,
                                thickness = 0.75.dp,
                                modifier = Modifier.padding(start = 52.dp),
                            )
                        }
                    }
                }

                if (apps.size > DEFAULT_COLLAPSED_APP_COUNT) {
                    FilledTonalButton(
                        onClick = onToggleExpanded,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (expanded) {
                                strings.collapse
                            } else {
                                "${strings.showAll} (${apps.size})"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryGroupListItem(
    group: DayCategoryGroup,
    barFraction: Float,
    expanded: Boolean,
    isRu: Boolean,
    repo: SqrnRepository,
    lang: Language,
    onToggle: () -> Unit,
) {
    val palette = LocalSqrnColors.current
    val sharePct = (group.share * 100f).roundToInt()
    val canExpand = group.apps.isNotEmpty()
    val appsLabel = if (isRu) "${group.apps.size} прил." else "${group.apps.size} apps"

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = canExpand, role = Role.Button, onClick = onToggle)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CategoryBadge(
                iconKey = group.iconKey,
                color = group.color,
                size = 40.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = group.name,
                        color = palette.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = fmtDuration(group.durationMs, lang),
                        color = palette.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = appsLabel,
                            color = palette.ink2,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                        if (canExpand) {
                            Icon(
                                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = palette.ink3,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = "$sharePct%",
                        color = palette.ink3,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(palette.surface3),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(barFraction)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(group.color),
                    )
                }
            }
        }

        if (expanded && group.apps.isNotEmpty()) {
            val maxSubMs = group.apps.first().durationMs.coerceAtLeast(1L)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface2.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                group.apps.forEach { app ->
                    val appAccent = app.resolveColor(palette.isDark)
                    val appFrac = (app.durationMs.toFloat() / maxSubMs.toFloat()).coerceIn(0.04f, 1f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppIconImage(
                            appId = app.appId,
                            packageName = app.packageName,
                            appName = app.appName,
                            appInfoCache = repo.appInfoCache,
                            size = 28.dp,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = app.appName,
                                    color = palette.ink,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = fmtDuration(app.durationMs, lang),
                                    color = palette.ink2,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(palette.surface3),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(appFrac)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(appAccent),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUsageListItem(
    app: AppUsageRow,
    repo: SqrnRepository,
    lang: Language,
) {
    val palette = LocalSqrnColors.current
    val accent = app.resolveColor(palette.isDark)
    val sharePct = (app.share * 100f).roundToInt()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIconImage(
            appId = app.appId,
            packageName = app.packageName,
            appName = app.appName,
            appInfoCache = repo.appInfoCache,
            size = 40.dp,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = app.appName,
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = fmtDuration(app.durationMs, lang),
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Text(
                        text = app.categoryName,
                        color = palette.ink2,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "$sharePct%",
                    color = palette.ink3,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }

            // Proportional share progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(palette.surface3),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(app.share.coerceIn(0.02f, 1f))
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(accent),
                )
            }
        }
    }
}

@Composable
private fun WeekSummaryHeaderCard(
    stats: WeekStats,
    lang: Language,
    strings: SqrnStrings,
) {
    val palette = LocalSqrnColors.current
    val deltaPct = stats.deltaVsPrevWeekPct
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FactPillCard(
            label = strings.total,
            value = fmtDuration(stats.totalUniqueActiveMs, lang),
            valueColor = palette.ink,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        FactPillCard(
            label = "${strings.avgShort} ${strings.perDay}",
            value = fmtDuration(stats.dailyAvgMs, lang),
            valueColor = palette.brand,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        val deltaVal = if (deltaPct != null) {
            val rounded = deltaPct.roundToInt()
            if (rounded >= 0) "+$rounded%" else "−${-rounded}%"
        } else {
            "—"
        }
        val deltaColor = when {
            deltaPct == null -> palette.ink3
            deltaPct >= 10f -> palette.warn
            deltaPct <= -10f -> palette.ok
            else -> palette.ink
        }
        FactPillCard(
            label = strings.vsPrevWeek,
            value = deltaVal,
            valueColor = deltaColor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun MonthSummaryRow(
    stats: MonthStats,
    lang: Language,
    strings: SqrnStrings,
) {
    val palette = LocalSqrnColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FactPillCard(
            label = strings.total,
            value = fmtDuration(stats.totalUniqueActiveMs, lang),
            valueColor = palette.ink,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        FactPillCard(
            label = "${strings.avgShort} ${strings.perDay}",
            value = fmtDuration(stats.dailyAvgMs, lang),
            valueColor = palette.brand,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        FactPillCard(
            label = strings.activeDays,
            value = stats.activeDays.toString(),
            valueColor = palette.ok,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun MonthExtremesCard(
    heaviest: MonthDayCell?,
    lightest: MonthDayCell?,
    lang: Language,
    strings: SqrnStrings,
    onOpenDay: (String) -> Unit,
) {
    val palette = LocalSqrnColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (heaviest != null) {
                ExtremeDayRow(
                    title = strings.heaviestDay,
                    dateIso = heaviest.dateIso,
                    durationMs = heaviest.uniqueActiveMs,
                    accent = palette.warn,
                    lang = lang,
                    onClick = { onOpenDay(heaviest.dateIso) },
                )
            }
            if (heaviest != null && lightest != null) {
                HorizontalDivider(color = palette.line, thickness = 0.75.dp)
            }
            if (lightest != null) {
                ExtremeDayRow(
                    title = strings.lightestDay,
                    dateIso = lightest.dateIso,
                    durationMs = lightest.uniqueActiveMs,
                    accent = palette.ok,
                    lang = lang,
                    onClick = { onOpenDay(lightest.dateIso) },
                )
            }
        }
    }
}

@Composable
private fun ExtremeDayRow(
    title: String,
    dateIso: String,
    durationMs: Long,
    accent: Color,
    lang: Language,
    onClick: () -> Unit,
) {
    val palette = LocalSqrnColors.current
    val dateText = remember(dateIso, lang) { formatMonthDayShort(dateIso, lang) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.ink2,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = dateText,
                color = palette.ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            text = fmtDuration(durationMs, lang),
            color = accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.ink3,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun CategoryTotalsCard(
    title: String,
    slices: List<DonutSlice>,
    lang: Language,
    isDark: Boolean,
) {
    val palette = LocalSqrnColors.current
    val validSlices = remember(slices) { slices.filter { it.durationMs > 0L } }
    if (validSlices.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                color = palette.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )

            validSlices.forEach { slice ->
                val accent = slice.resolveColor(isDark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CategoryBadge(
                        iconKey = slice.iconKey ?: "cat_none",
                        color = accent,
                        size = 34.dp,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = slice.label,
                                color = palette.ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = fmtDuration(slice.durationMs, lang),
                                color = palette.ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.surface3),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(slice.share.coerceIn(0.02f, 1f))
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(accent),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStatsCard(strings: SqrnStrings) {
    val palette = LocalSqrnColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = strings.noData,
                color = palette.ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = strings.noDataHint,
                color = palette.ink2,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun formatPeriodHeader(
    period: ActivityPeriod,
    selected: LocalDate,
    today: LocalDate,
    lang: Language,
): String {
    val s = sqrnStrings(lang)
    return when (period) {
        ActivityPeriod.DAY -> {
            val mon = s.monthsShort.getOrElse(selected.monthValue - 1) { "" }
            val dayPart = if (lang == Language.RU) "${selected.dayOfMonth} $mon" else "$mon ${selected.dayOfMonth}"
            when {
                selected == today -> "${s.today} · $dayPart"
                selected == today.minusDays(1) -> "${s.yesterday} · $dayPart"
                else -> {
                    val dow = s.weekdaysShort.getOrElse(selected.dayOfWeek.value - 1) { "" }
                    "$dow, $dayPart"
                }
            }
        }
        ActivityPeriod.WEEK -> {
            val mon = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val sun = mon.plusDays(6)
            val m1 = s.monthsShort.getOrElse(mon.monthValue - 1) { "" }
            val m2 = s.monthsShort.getOrElse(sun.monthValue - 1) { "" }
            if (lang == Language.RU) {
                if (mon.monthValue == sun.monthValue) {
                    "${mon.dayOfMonth}–${sun.dayOfMonth} $m1"
                } else {
                    "${mon.dayOfMonth} $m1 – ${sun.dayOfMonth} $m2"
                }
            } else {
                if (mon.monthValue == sun.monthValue) {
                    "$m1 ${mon.dayOfMonth}–${sun.dayOfMonth}"
                } else {
                    "$m1 ${mon.dayOfMonth} – $m2 ${sun.dayOfMonth}"
                }
            }
        }
        ActivityPeriod.MONTH -> {
            val monthFull = s.monthsFull.getOrElse(selected.monthValue - 1) { "" }
            "$monthFull ${selected.year}"
        }
        ActivityPeriod.YEAR -> selected.year.toString()
    }
}

private fun formatMonthDayShort(iso: String, lang: Language): String {
    val parsed = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val s = sqrnStrings(lang)
    val dow = s.weekdaysShort.getOrElse(parsed.dayOfWeek.value - 1) { "" }
    val mon = s.monthsShort.getOrElse(parsed.monthValue - 1) { "" }
    return if (lang == Language.RU) {
        "$dow, ${parsed.dayOfMonth} $mon"
    } else {
        "$dow, $mon ${parsed.dayOfMonth}"
    }
}
