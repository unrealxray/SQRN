package dev.sqrn.android.engine

import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.data.model.*

/**
 * Pluggable core calculation boundary.
 * v1 ships with Pure Kotlin KotlinSqrnCoreEngine (zero NDK overhead, wire-compatible with Rust sqrn-core).
 * Can be swapped to UniFFI Rust sqrn-core.so later without modifying UI, Collector, Sync or Widgets.
 */
interface SqrnCoreEngine {
    fun computeSweepLine(segments: List<ActivitySegmentEntity>): SweepLineResult

    fun computeDayStats(
        dateIso: String,
        segments: List<ActivitySegmentEntity>,
        prev14dDailyTotalsMs: List<Long>,
        groupBy: GroupBy,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
        devices: Map<String, DeviceInfo>,
    ): DayStats

    fun computeWeekStats(
        weekStartIso: String,
        segments: List<ActivitySegmentEntity>,
        prevWeekTotalMs: Long?,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): WeekStats

    fun computeMonthStats(
        year: Int,
        month: Int,
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): MonthStats

    fun computeYearStats(
        year: Int,
        segments: List<ActivitySegmentEntity>,
        categories: Map<String, CategoryModel>,
        overrides: Map<String, AppOverrideModel>,
    ): YearStats

    fun evaluateFocusRules(
        rules: List<FocusRuleModel>,
        appId: String,
        appName: String,
        categoryId: String,
        nowUtcMs: Long,
        appUsageTodayMs: Long,
        categoryUsageTodayMs: Long,
        activeSession: FocusSessionModel?,
        snoozes: SnoozeTracker,
    ): RuleDecision
}

data class SweepLineSlice(
    val startUtcMs: Long,
    val endUtcMs: Long,
    val activeDeviceIds: Set<String>,
) {
    val durationMs: Long get() = (endUtcMs - startUtcMs).coerceAtLeast(0L)
}

data class SweepLineResult(
    val uniqueActiveMs: Long,
    val deviceTimeMs: Map<String, Long>,
    val overlapMs: Long,
    val slices: List<SweepLineSlice>,
)

sealed class RuleDecision {
    data object Allow : RuleDecision()
    data class SoftNudge(
        val ruleId: String,
        val ruleName: String,
        val delaySec: Int,
        val snoozeMin: Int,
        val reason: String,
    ) : RuleDecision()

    data class HardBlock(
        val ruleId: String,
        val ruleName: String,
        val reason: String,
    ) : RuleDecision()
}

class SnoozeTracker {
    private val untilMap = mutableMapOf<String, Long>()

    @Synchronized
    fun grantSnooze(ruleId: String, nowUtcMs: Long, snoozeMin: Int) {
        untilMap[ruleId] = nowUtcMs + snoozeMin.coerceAtLeast(1) * 60_000L
    }

    @Synchronized
    fun isSnoozed(ruleId: String, nowUtcMs: Long): Boolean {
        val exp = untilMap[ruleId] ?: return false
        return nowUtcMs < exp
    }

    @Synchronized
    fun clearExpired(nowUtcMs: Long) {
        untilMap.entries.removeIf { it.value <= nowUtcMs }
    }
}
