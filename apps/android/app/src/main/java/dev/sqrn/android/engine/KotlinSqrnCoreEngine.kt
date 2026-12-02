package dev.sqrn.android.engine

import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.data.model.AppOverrideModel
import dev.sqrn.android.data.model.AppUsageRow
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DayBarBucket
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.DeviceInfo
import dev.sqrn.android.data.model.DonutSlice
import dev.sqrn.android.data.model.EnforcementMode
import dev.sqrn.android.data.model.FocusCondition
import dev.sqrn.android.data.model.FocusRuleModel
import dev.sqrn.android.data.model.FocusSessionModel
import dev.sqrn.android.data.model.FocusTargetKind
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.MonthDayCell
import dev.sqrn.android.data.model.MonthStats
import dev.sqrn.android.data.model.Platform
import dev.sqrn.android.data.model.WeekStats
import dev.sqrn.android.data.model.YearGridDay
import dev.sqrn.android.data.model.YearMonthBar
import dev.sqrn.android.data.model.YearStats
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class KotlinSqrnCoreEngine(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : SqrnCoreEngine {

    private data class SweepEvent(
        val timeMs: Long,
        val delta: Int,
        val deviceId: String,
    )

    override fun computeSweepLine(segments: List<ActivitySegmentEntity>): SweepLineResult {
        if (segments.isEmpty()) {
            return SweepLineResult(
                uniqueActiveMs = 0L,
                deviceTimeMs = emptyMap(),
                overlapMs = 0L,
                slices = emptyList(),
            )
        }

        val events = ArrayList<SweepEvent>(segments.size * 2)
        for (seg in segments) {
            if (seg.endUtcMs > seg.startUtcMs) {
                events.add(SweepEvent(seg.startUtcMs, +1, seg.deviceId))
                events.add(SweepEvent(seg.endUtcMs, -1, seg.deviceId))
            }
        }
        if (events.isEmpty()) {
            return SweepLineResult(
                uniqueActiveMs = 0L,
                deviceTimeMs = emptyMap(),
                overlapMs = 0L,
                slices = emptyList(),
            )
        }

        events.sortBy { it.timeMs }

        val activeCounts = HashMap<String, Int>()
        val activeDevices = LinkedHashSet<String>()
        val deviceTimeMs = LinkedHashMap<String, Long>()
        var uniqueActiveMs = 0L
        var overlapMs = 0L
        val slices = ArrayList<SweepLineSlice>()

        var idx = 0
        var prevTime = events[0].timeMs

        while (idx < events.size) {
            val currentTime = events[idx].timeMs
            val dt = currentTime - prevTime
            if (dt > 0L && activeDevices.isNotEmpty()) {
                uniqueActiveMs += dt
                for (devId in activeDevices) {
                    deviceTimeMs[devId] = (deviceTimeMs[devId] ?: 0L) + dt
                }
                if (activeDevices.size >= 2) {
                    overlapMs += dt
                }
                val activeSnapshot = activeDevices.toSet()
                val last = slices.lastOrNull()
                if (last != null && last.endUtcMs == prevTime && last.activeDeviceIds == activeSnapshot) {
                    slices[slices.lastIndex] = last.copy(endUtcMs = currentTime)
                } else {
                    slices.add(
                        SweepLineSlice(
                            startUtcMs = prevTime,
                            endUtcMs = currentTime,
                            activeDeviceIds = activeSnapshot,
                        )
                    )
                }
            }

            while (idx < events.size && events[idx].timeMs == currentTime) {
                val ev = events[idx]
                val nextCount = (activeCounts[ev.deviceId] ?: 0) + ev.delta
                if (nextCount > 0) {
                    activeCounts[ev.deviceId] = nextCount
                    activeDevices.add(ev.deviceId)
                } else {
                    activeCounts.remove(ev.deviceId)
                    activeDevices.remove(ev.deviceId)
                }
                idx++
            }
            prevTime = currentTime
        }

        return SweepLineResult(
            uniqueActiveMs = uniqueActiveMs,
            deviceTimeMs = deviceTimeMs,
            overlapMs = overlapMs,
            slices = slices,
        )
    }

    override fun computeDayStats(
        dateIso: String,
        segments: List<ActivitySegmentEntity>,
        prev14dDailyTotalsMs: List<Long>,
        groupBy: GroupBy,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
        devices: Map<String, DeviceInfo>,
    ): DayStats {
        val date = LocalDate.parse(dateIso)
        val (dayStartMs, dayEndMs) = dayBoundsUtcMs(date)
        val clipped = clipSegments(segments, dayStartMs, dayEndMs)
        val sweep = computeSweepLine(clipped)

        val nonZeroPrev = prev14dDailyTotalsMs.filter { it > 0L }
        val avg14dMs = if (nonZeroPrev.isNotEmpty()) {
            nonZeroPrev.sum() / nonZeroPrev.size
        } else {
            null
        }
        val deltaVs14dMs = avg14dMs?.let { sweep.uniqueActiveMs - it }

        val apps = buildAppUsageRows(clipped, categories, overrides, devices)
        val donutSlices = when (groupBy) {
            GroupBy.CATEGORY -> buildCategorySlices(clipped, categories, overrides)
            GroupBy.APP -> buildAppDonutSlices(apps)
        }

        return DayStats(
            dateIso = dateIso,
            groupBy = groupBy,
            uniqueActiveMs = sweep.uniqueActiveMs,
            deviceTimeMs = sweep.deviceTimeMs,
            overlapMs = sweep.overlapMs,
            avg14dMs = avg14dMs,
            deltaVs14dMs = deltaVs14dMs,
            donutSlices = donutSlices,
            apps = apps,
        )
    }

    override fun computeWeekStats(
        weekStartIso: String,
        segments: List<ActivitySegmentEntity>,
        prevWeekTotalMs: Long?,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): WeekStats {
        val startDate = LocalDate.parse(weekStartIso)
        val endDate = startDate.plusDays(6)
        val weekStartMs = dayStartUtcMs(startDate)
        val weekEndExclusiveMs = dayStartUtcMs(startDate.plusDays(7))
        val weekClipped = clipSegments(segments, weekStartMs, weekEndExclusiveMs)
        val byDate = bucketSegmentsByLocalDate(weekClipped)

        val days = (0..6).map { offset ->
            val date = startDate.plusDays(offset.toLong())
            val daySegs = byDate[date].orEmpty()
            val sweep = computeSweepLine(daySegs)
            val slices = buildCategorySlices(daySegs, categories, overrides)
            DayBarBucket(
                dateIso = date.toString(),
                weekday = date.dayOfWeek.value,
                uniqueActiveMs = sweep.uniqueActiveMs,
                overlapMs = sweep.overlapMs,
                categorySlices = slices,
            )
        }

        val totalUniqueActiveMs = days.sumOf { it.uniqueActiveMs }
        val activeDays = days.count { it.uniqueActiveMs > 0L }
        val dailyAvgMs = if (activeDays > 0) totalUniqueActiveMs / activeDays else 0L
        val deltaVsPrevWeekPct = if (prevWeekTotalMs != null && prevWeekTotalMs > 0L) {
            ((totalUniqueActiveMs - prevWeekTotalMs).toFloat() / prevWeekTotalMs.toFloat()) * 100f
        } else {
            null
        }
        val categoryTotals = buildCategorySlices(weekClipped, categories, overrides)

        return WeekStats(
            weekStartIso = weekStartIso,
            weekEndIso = endDate.toString(),
            days = days,
            totalUniqueActiveMs = totalUniqueActiveMs,
            dailyAvgMs = dailyAvgMs,
            deltaVsPrevWeekPct = deltaVsPrevWeekPct,
            categoryTotals = categoryTotals,
        )
    }

    override fun computeMonthStats(
        year: Int,
        month: Int,
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): MonthStats {
        val ym = YearMonth.of(year, month)
        val firstDay = ym.atDay(1)
        val monthStartMs = dayStartUtcMs(firstDay)
        val monthEndExclusiveMs = dayStartUtcMs(firstDay.plusMonths(1))
        val monthClipped = clipSegments(segments, monthStartMs, monthEndExclusiveMs)
        val byDate = bucketSegmentsByLocalDate(monthClipped)

        val days = (1..ym.lengthOfMonth()).map { dayOfMonth ->
            val date = ym.atDay(dayOfMonth)
            val daySegs = byDate[date].orEmpty()
            val sweep = computeSweepLine(daySegs)
            val strip = buildCategorySlices(daySegs, categories, overrides).take(4)
            MonthDayCell(
                dateIso = date.toString(),
                dayOfMonth = dayOfMonth,
                weekday = date.dayOfWeek.value,
                uniqueActiveMs = sweep.uniqueActiveMs,
                heatLevel = computeHeatLevel(sweep.uniqueActiveMs),
                categoryStrip = strip,
            )
        }

        val totalUniqueActiveMs = days.sumOf { it.uniqueActiveMs }
        val activeCells = days.filter { it.uniqueActiveMs > 0L }
        val activeDays = activeCells.size
        val dailyAvgMs = if (activeDays > 0) totalUniqueActiveMs / activeDays else 0L
        val heaviestDay = activeCells.maxByOrNull { it.uniqueActiveMs }
        val lightestDay = activeCells.minByOrNull { it.uniqueActiveMs }
        val categoryTotals = buildCategorySlices(monthClipped, categories, overrides)

        return MonthStats(
            year = year,
            month = month,
            days = days,
            totalUniqueActiveMs = totalUniqueActiveMs,
            dailyAvgMs = dailyAvgMs,
            activeDays = activeDays,
            heaviestDay = heaviestDay,
            lightestDay = lightestDay,
            categoryTotals = categoryTotals,
        )
    }

    override fun computeYearStats(
        year: Int,
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): YearStats {
        val firstDay = LocalDate.of(year, 1, 1)
        val yearStartMs = dayStartUtcMs(firstDay)
        val nextYearStartMs = dayStartUtcMs(LocalDate.of(year + 1, 1, 1))
        val yearClipped = clipSegments(segments, yearStartMs, nextYearStartMs)
        val byDate = bucketSegmentsByLocalDate(yearClipped)

        val totalDaysInYear = firstDay.lengthOfYear()
        val gridDays = ArrayList<YearGridDay>(totalDaysInYear)
        val monthTotals = LongArray(13)
        val monthSegments = Array(13) { ArrayList<ActivitySegmentEntity>() }

        for (dayIndex in 0 until totalDaysInYear) {
            val date = firstDay.plusDays(dayIndex.toLong())
            val daySegs = byDate[date].orEmpty()
            val uniqueMs = computeSweepLine(daySegs).uniqueActiveMs
            gridDays.add(
                YearGridDay(
                    dateIso = date.toString(),
                    uniqueActiveMs = uniqueMs,
                    heatLevel = computeHeatLevel(uniqueMs),
                )
            )
            monthTotals[date.monthValue] += uniqueMs
            if (daySegs.isNotEmpty()) {
                monthSegments[date.monthValue].addAll(daySegs)
            }
        }

        val monthlyBars = (1..12).map { m ->
            YearMonthBar(
                month = m,
                uniqueActiveMs = monthTotals[m],
                categorySlices = buildCategorySlices(monthSegments[m], categories, overrides),
            )
        }

        val totalUniqueActiveMs = gridDays.sumOf { it.uniqueActiveMs }
        val activeDays = gridDays.count { it.uniqueActiveMs > 0L }
        val dailyAvgMs = if (activeDays > 0) totalUniqueActiveMs / activeDays else 0L
        val daysUnder4h = gridDays.count { it.uniqueActiveMs in 1L until FOUR_HOURS_MS }

        val topAppName = findTopAppName(yearClipped, overrides)

        return YearStats(
            year = year,
            gridDays = gridDays,
            monthlyBars = monthlyBars,
            totalUniqueActiveMs = totalUniqueActiveMs,
            dailyAvgMs = dailyAvgMs,
            activeDays = activeDays,
            daysUnder4h = daysUnder4h,
            topAppName = topAppName,
        )
    }

    override fun evaluateFocusRules(
        rules: List<FocusRuleModel>,
        appId: String,
        appName: String,
        categoryId: String,
        nowUtcMs: Long,
        appUsageTodayMs: Long,
        categoryUsageTodayMs: Long,
        activeSession: FocusSessionModel?,
        snoozes: SnoozeTracker,
    ): RuleDecision {
        if (rules.isEmpty()) return RuleDecision.Allow
        snoozes.clearExpired(nowUtcMs)

        var pendingSoftNudge: RuleDecision.SoftNudge? = null

        for (rule in rules) {
            if (!rule.enabled || rule.deleted) continue
            if (!ruleMatchesTarget(rule, appId, appName, categoryId)) continue

            val reason = evaluateCondition(
                rule = rule,
                nowUtcMs = nowUtcMs,
                appUsageTodayMs = appUsageTodayMs,
                categoryUsageTodayMs = categoryUsageTodayMs,
                activeSession = activeSession,
            ) ?: continue

            when (rule.enforcement) {
                EnforcementMode.HARD_BLOCK -> {
                    return RuleDecision.HardBlock(
                        ruleId = rule.ruleId,
                        ruleName = rule.name,
                        reason = reason,
                    )
                }
                EnforcementMode.SOFT_NUDGE -> {
                    if (pendingSoftNudge == null && !snoozes.isSnoozed(rule.ruleId, nowUtcMs)) {
                        pendingSoftNudge = RuleDecision.SoftNudge(
                            ruleId = rule.ruleId,
                            ruleName = rule.name,
                            delaySec = rule.nudgeDelaySec.coerceAtLeast(0),
                            snoozeMin = rule.snoozeMin.coerceAtLeast(1),
                            reason = reason,
                        )
                    }
                }
            }
        }

        return pendingSoftNudge ?: RuleDecision.Allow
    }

    private fun ruleMatchesTarget(
        rule: FocusRuleModel,
        appId: String,
        appName: String,
        categoryId: String,
    ): Boolean {
        if (rule.targetApps.isEmpty()) return false
        return when (rule.targetKind) {
            FocusTargetKind.APP -> rule.targetApps.any { target ->
                val trimmed = target.trim()
                trimmed.isNotEmpty() && (
                    trimmed.equals(appId, ignoreCase = true) ||
                        globMatchCi(trimmed, appId) ||
                        globMatchCi(trimmed, appName)
                    )
            }
            FocusTargetKind.CATEGORY -> rule.targetApps.any { target ->
                target.trim().equals(categoryId, ignoreCase = true)
            }
        }
    }

    private fun evaluateCondition(
        rule: FocusRuleModel,
        nowUtcMs: Long,
        appUsageTodayMs: Long,
        categoryUsageTodayMs: Long,
        activeSession: FocusSessionModel?,
    ): String? {
        return when (val cond = rule.condition) {
            is FocusCondition.DailyLimit -> {
                val limitMs = cond.maxMinutes.coerceAtLeast(0).toLong() * 60_000L
                val usageMs = when (rule.targetKind) {
                    FocusTargetKind.CATEGORY -> categoryUsageTodayMs
                    FocusTargetKind.APP -> appUsageTodayMs
                }
                if (usageMs >= limitMs) {
                    val usedMin = usageMs / 60_000L
                    "Daily limit reached (${usedMin}m / ${cond.maxMinutes}m)"
                } else {
                    null
                }
            }
            is FocusCondition.Schedule -> {
                if (cond.windows.any { scheduleMatches(it, nowUtcMs, zoneId) }) {
                    "Blocked by schedule (${rule.name})"
                } else {
                    null
                }
            }
            is FocusCondition.FocusSessionOnly -> {
                val session = activeSession ?: return null
                if (!session.active) return null
                val plannedEnd = session.plannedEndUtcMs
                if (plannedEnd != null && nowUtcMs >= plannedEnd) return null
                val requiredProfile = cond.profile?.trim().orEmpty()
                if (requiredProfile.isNotEmpty() && !session.profile.equals(requiredProfile, ignoreCase = true)) {
                    return null
                }
                "Active focus session (${session.profile})"
            }
        }
    }

    private fun dayStartUtcMs(date: LocalDate): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    private fun dayBoundsUtcMs(date: LocalDate): Pair<Long, Long> =
        dayStartUtcMs(date) to dayStartUtcMs(date.plusDays(1))

    private fun clipSegments(
        segments: List<ActivitySegmentEntity>,
        windowStartMs: Long,
        windowEndMs: Long,
    ): List<ActivitySegmentEntity> {
        if (segments.isEmpty()) return emptyList()
        val out = ArrayList<ActivitySegmentEntity>(segments.size)
        for (seg in segments) {
            val s = maxOf(seg.startUtcMs, windowStartMs)
            val e = minOf(seg.endUtcMs, windowEndMs)
            if (e > s) {
                out.add(
                    if (s == seg.startUtcMs && e == seg.endUtcMs) {
                        seg
                    } else {
                        seg.copy(startUtcMs = s, endUtcMs = e, durationMs = e - s)
                    }
                )
            }
        }
        return out
    }

    private fun bucketSegmentsByLocalDate(
        segments: List<ActivitySegmentEntity>,
    ): Map<LocalDate, MutableList<ActivitySegmentEntity>> {
        val map = HashMap<LocalDate, MutableList<ActivitySegmentEntity>>()
        for (seg in segments) {
            if (seg.endUtcMs <= seg.startUtcMs) continue
            val startDate = Instant.ofEpochMilli(seg.startUtcMs).atZone(zoneId).toLocalDate()
            val endDate = Instant.ofEpochMilli(seg.endUtcMs - 1L).atZone(zoneId).toLocalDate()
            if (startDate == endDate) {
                map.getOrPut(startDate) { ArrayList() }.add(seg)
            } else {
                var d = startDate
                while (!d.isAfter(endDate)) {
                    val (dStart, dEnd) = dayBoundsUtcMs(d)
                    val s = maxOf(seg.startUtcMs, dStart)
                    val e = minOf(seg.endUtcMs, dEnd)
                    if (e > s) {
                        map.getOrPut(d) { ArrayList() }.add(
                            seg.copy(startUtcMs = s, endUtcMs = e, durationMs = e - s)
                        )
                    }
                    d = d.plusDays(1)
                }
            }
        }
        return map
    }

    private fun resolveCategoryId(
        seg: ActivitySegmentEntity,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): String {
        if (seg.privacyMode == "masked") return DEFAULT_UNCATEGORIZED.categoryId
        val overrideCat = overrides[seg.appId]?.categoryId
        if (!overrideCat.isNullOrBlank() && categories.containsKey(overrideCat)) {
            return overrideCat
        }
        if (seg.category.isNotBlank() && categories.containsKey(seg.category)) {
            return seg.category
        }
        val suggested = suggestCategory(seg.appId, seg.appName)
        return if (categories.containsKey(suggested)) suggested else DEFAULT_UNCATEGORIZED.categoryId
    }

    private fun buildCategorySlices(
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): List<DonutSlice> {
        if (segments.isEmpty()) return emptyList()

        val grouped = HashMap<String, MutableList<ActivitySegmentEntity>>()
        for (seg in segments) {
            val catId = resolveCategoryId(seg, categories, overrides)
            grouped.getOrPut(catId) { ArrayList() }.add(seg)
        }

        val rawDurations = grouped.mapNotNull { (catId, catSegs) ->
            val dur = unionDurationMs(catSegs)
            if (dur > 0L) {
                val cat = categories[catId] ?: DEFAULT_UNCATEGORIZED
                cat to dur
            } else {
                null
            }
        }.sortedWith(
            compareByDescending<Pair<CategoryModel, Long>> { it.second }
                .thenBy { it.first.sortOrder }
        )

        val totalMs = rawDurations.sumOf { it.second }
        if (totalMs <= 0L) return emptyList()

        return rawDurations.map { (cat, dur) ->
            DonutSlice(
                id = cat.categoryId,
                label = cat.name,
                colorDark = cat.colorDark,
                colorLight = cat.colorLight,
                iconKey = cat.iconKey,
                durationMs = dur,
                share = dur.toFloat() / totalMs.toFloat(),
            )
        }
    }

    private fun buildAppUsageRows(
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
        devices: Map<String, DeviceInfo>,
    ): List<AppUsageRow> {
        if (segments.isEmpty()) return emptyList()

        val byApp = segments.groupBy { it.appId }
        val prelim = ArrayList<AppUsageRow>(byApp.size)

        for ((appId, appSegs) in byApp) {
            val dur = unionDurationMs(appSegs)
            if (dur <= 0L) continue

            val latest = appSegs.maxByOrNull { it.endUtcMs } ?: appSegs.first()
            val ov = overrides[appId]
            val catId = resolveCategoryId(latest, categories, overrides)
            val cat = categories[catId] ?: DEFAULT_UNCATEGORIZED

            val resolvedName = if (latest.privacyMode == "masked") {
                "Private Session"
            } else {
                ov?.displayName?.takeIf { it.isNotBlank() }
                    ?: latest.appName.takeIf { it.isNotBlank() }
                    ?: appId
            }

            val resolvedPkg = ov?.packageName ?: appSegs.firstNotNullOfOrNull { it.packageName }
            val customColor = ov?.customColor?.takeIf { it.isNotBlank() }

            val platforms = appSegs.map { seg ->
                devices[seg.deviceId]?.platform ?: inferPlatform(seg.sourceKind)
            }.distinct().sortedBy { it.ordinal }

            prelim.add(
                AppUsageRow(
                    appId = appId,
                    packageName = resolvedPkg,
                    appName = resolvedName,
                    categoryId = cat.categoryId,
                    categoryName = cat.name,
                    colorDark = customColor ?: cat.colorDark,
                    colorLight = customColor ?: cat.colorLight,
                    customColor = customColor,
                    durationMs = dur,
                    share = 0f,
                    platforms = platforms,
                )
            )
        }

        prelim.sortWith(
            compareByDescending<AppUsageRow> { it.durationMs }
                .thenBy { it.appName.lowercase() }
        )

        val totalMs = prelim.sumOf { it.durationMs }
        if (totalMs <= 0L) return emptyList()

        return prelim.map { row ->
            row.copy(share = row.durationMs.toFloat() / totalMs.toFloat())
        }
    }

    private fun buildAppDonutSlices(apps: List<AppUsageRow>): List<DonutSlice> {
        if (apps.isEmpty()) return emptyList()
        return apps.mapIndexed { index, app ->
            val dark = app.customColor ?: MODERN_PALETTE_DARK[index % MODERN_PALETTE_DARK.size]
            val light = app.customColor ?: MODERN_PALETTE_LIGHT[index % MODERN_PALETTE_LIGHT.size]
            DonutSlice(
                id = app.appId,
                label = app.appName,
                colorDark = dark,
                colorLight = light,
                iconKey = null,
                durationMs = app.durationMs,
                share = app.share,
            )
        }
    }

    private fun findTopAppName(
        segments: List<ActivitySegmentEntity>,
        overrides: Map<String, AppOverrideModel>,
    ): String? {
        if (segments.isEmpty()) return null
        val byApp = segments.groupBy { it.appId }
        val nonPrivate = byApp.filterKeys { it != "sqrn.private" }
        val pool = if (nonPrivate.isNotEmpty()) nonPrivate else byApp
        val topEntry = pool.entries.maxByOrNull { (_, segs) -> unionDurationMs(segs) } ?: return null
        val appId = topEntry.key
        val latest = topEntry.value.maxByOrNull { it.endUtcMs } ?: topEntry.value.first()
        return overrides[appId]?.displayName?.takeIf { it.isNotBlank() }
            ?: latest.appName.takeIf { it.isNotBlank() }
            ?: appId
    }

    private fun unionDurationMs(segments: List<ActivitySegmentEntity>): Long {
        if (segments.isEmpty()) return 0L
        if (segments.size == 1) {
            return (segments[0].endUtcMs - segments[0].startUtcMs).coerceAtLeast(0L)
        }
        val sorted = segments
            .filter { it.endUtcMs > it.startUtcMs }
            .sortedBy { it.startUtcMs }
        if (sorted.isEmpty()) return 0L

        var total = 0L
        var curStart = sorted[0].startUtcMs
        var curEnd = sorted[0].endUtcMs
        for (i in 1 until sorted.size) {
            val s = sorted[i].startUtcMs
            val e = sorted[i].endUtcMs
            if (s <= curEnd) {
                if (e > curEnd) curEnd = e
            } else {
                total += (curEnd - curStart)
                curStart = s
                curEnd = e
            }
        }
        total += (curEnd - curStart)
        return total
    }

    private fun inferPlatform(sourceKind: String): Platform = when {
        sourceKind.contains("win", ignoreCase = true) -> Platform.WINDOWS
        sourceKind.contains("mac", ignoreCase = true) -> Platform.MACOS
        sourceKind.contains("ios", ignoreCase = true) -> Platform.IOS
        else -> Platform.ANDROID
    }

    private fun computeHeatLevel(uniqueActiveMs: Long): Int = when {
        uniqueActiveMs <= 0L -> 0
        uniqueActiveMs < TWO_HOURS_MS -> 1
        uniqueActiveMs < FOUR_HOURS_MS -> 2
        uniqueActiveMs < SEVEN_HOURS_MS -> 3
        else -> 4
    }

    companion object {
        private const val TWO_HOURS_MS = 2L * 3_600_000L
        private const val FOUR_HOURS_MS = 4L * 3_600_000L
        private const val SEVEN_HOURS_MS = 7L * 3_600_000L
    }
}
