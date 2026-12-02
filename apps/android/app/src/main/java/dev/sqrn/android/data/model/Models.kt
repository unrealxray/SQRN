package dev.sqrn.android.data.model

enum class Platform(val wire: String) {
    WINDOWS("windows"),
    MACOS("macos"),
    ANDROID("android"),
    IOS("ios");

    companion object {
        fun fromWire(raw: String): Platform =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: ANDROID
    }
}

enum class ThemePreference(val wire: String) {
    DARK("dark"),
    LIGHT("light"),
    SYSTEM("system");

    companion object {
        fun fromWire(raw: String?): ThemePreference =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: DARK
    }
}

enum class Language(val wire: String) {
    EN("en"),
    RU("ru");

    companion object {
        fun fromWire(raw: String?): Language =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: EN
    }
}

enum class GroupBy(val wire: String) {
    CATEGORY("category"),
    APP("app");

    companion object {
        fun fromWire(raw: String?): GroupBy =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: CATEGORY
    }
}

enum class WeekBarMode(val wire: String) {
    STACKED("stacked"),
    TOTAL("total");

    companion object {
        fun fromWire(raw: String?): WeekBarMode =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: STACKED
    }
}

enum class ActivityPeriod { DAY, WEEK, MONTH, YEAR }
enum class MainTab { ACTIVITY, FOCUS, SETTINGS }

enum class EnforcementMode(val wire: String) {
    SOFT_NUDGE("soft_nudge"),
    HARD_BLOCK("hard_block");

    companion object {
        fun fromWire(raw: String?): EnforcementMode =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: SOFT_NUDGE
    }
}

enum class FocusTargetKind(val wire: String) {
    APP("app"),
    CATEGORY("category");

    companion object {
        fun fromWire(raw: String?): FocusTargetKind =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: APP
    }
}

enum class PrivacyAction(val wire: String) {
    DROP("drop"),
    MASK("mask");

    companion object {
        fun fromWire(raw: String?): PrivacyAction =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: MASK
    }
}

data class DailyScheduleWindow(
    val startMin: Int,
    val endMin: Int,
    val daysOfWeek: List<Int> = emptyList(), // empty = every day; 1=Mon..7=Sun
)

sealed class FocusCondition {
    data class DailyLimit(val maxMinutes: Int) : FocusCondition()
    data class Schedule(val windows: List<DailyScheduleWindow>) : FocusCondition()
    data class FocusSessionOnly(val profile: String? = null) : FocusCondition()
}

data class DeviceInfo(
    val deviceId: String,
    val name: String,
    val platform: Platform,
    val osVersion: String,
    val appVersion: String,
    val visibleInStats: Boolean,
    val lastSeenUtcMs: Long,
    val clockOffsetMs: Long = 0L,
    val clockUncertMs: Long = 5000L,
    val isThisDevice: Boolean = false,
)

data class CategoryModel(
    val categoryId: String,
    val name: String,
    val iconKey: String,
    val colorDark: String,
    val colorLight: String,
    val sortOrder: Int,
    val isSystem: Boolean,
    val version: Long = 1L,
    val deleted: Boolean = false,
    val updatedUtcMs: Long = 0L,
)

data class AppOverrideModel(
    val appId: String,
    val packageName: String?,
    val categoryId: String,
    val customColor: String?,
    val displayName: String?,
    val isManual: Boolean,
    val version: Long = 1L,
    val updatedUtcMs: Long = 0L,
)

data class FocusRuleModel(
    val ruleId: String,
    val name: String,
    val enforcement: EnforcementMode,
    val targetKind: FocusTargetKind,
    val targetApps: List<String>,
    val condition: FocusCondition,
    val nudgeDelaySec: Int = 10,
    val snoozeMin: Int = 10,
    val enabled: Boolean = true,
    val version: Long = 1L,
    val deleted: Boolean = false,
    val updatedUtcMs: Long = 0L,
    val usedTodayMin: Int? = null,
)

data class PrivacyRuleModel(
    val ruleId: String,
    val name: String,
    val mode: PrivacyAction,
    val matchAppGlob: String?,
    val schedule: DailyScheduleWindow? = null,
    val enabled: Boolean = true,
    val version: Long = 1L,
    val deleted: Boolean = false,
    val updatedUtcMs: Long = 0L,
)

data class FocusSessionModel(
    val sessionId: String,
    val profile: String,
    val startedUtcMs: Long,
    val plannedEndUtcMs: Long?,
    val endedUtcMs: Long?,
    val active: Boolean,
)

data class UiPreferencesModel(
    val theme: ThemePreference = ThemePreference.DARK,
    val language: Language = Language.EN,
    val dayGroupBy: GroupBy = GroupBy.CATEGORY,
    val weekMode: WeekBarMode = WeekBarMode.STACKED,
    val widgetDonutGroupBy: GroupBy = GroupBy.CATEGORY,
    val defaultFocusDurationMin: Int = 45,
    val trackingPaused: Boolean = false,
    val syncServerUrl: String = "",
    val syncBearerToken: String = "",
)

data class DonutSlice(
    val id: String,
    val label: String,
    val colorDark: String,
    val colorLight: String,
    val iconKey: String?,
    val durationMs: Long,
    val share: Float,
)

data class AppUsageRow(
    val appId: String,
    val packageName: String?,
    val appName: String,
    val categoryId: String,
    val categoryName: String,
    val colorDark: String,
    val colorLight: String,
    val customColor: String?,
    val durationMs: Long,
    val share: Float,
    val platforms: List<Platform>,
)

data class DayStats(
    val dateIso: String,
    val groupBy: GroupBy,
    val uniqueActiveMs: Long,
    val deviceTimeMs: Map<String, Long>,
    val overlapMs: Long,
    val avg14dMs: Long?,
    val deltaVs14dMs: Long?,
    val donutSlices: List<DonutSlice>,
    val apps: List<AppUsageRow>,
)

data class DayBarBucket(
    val dateIso: String,
    val weekday: Int, // 1=Mon..7=Sun
    val uniqueActiveMs: Long,
    val overlapMs: Long,
    val categorySlices: List<DonutSlice>,
)

data class WeekStats(
    val weekStartIso: String,
    val weekEndIso: String,
    val days: List<DayBarBucket>,
    val totalUniqueActiveMs: Long,
    val dailyAvgMs: Long,
    val deltaVsPrevWeekPct: Float?,
    val categoryTotals: List<DonutSlice>,
)

data class MonthDayCell(
    val dateIso: String,
    val dayOfMonth: Int,
    val weekday: Int, // 1=Mon..7=Sun
    val uniqueActiveMs: Long,
    val heatLevel: Int, // 0..4
    val categoryStrip: List<DonutSlice>,
)

data class MonthStats(
    val year: Int,
    val month: Int,
    val days: List<MonthDayCell>,
    val totalUniqueActiveMs: Long,
    val dailyAvgMs: Long,
    val activeDays: Int,
    val heaviestDay: MonthDayCell?,
    val lightestDay: MonthDayCell?,
    val categoryTotals: List<DonutSlice>,
)

data class YearGridDay(
    val dateIso: String,
    val uniqueActiveMs: Long,
    val heatLevel: Int,
)

data class YearMonthBar(
    val month: Int,
    val uniqueActiveMs: Long,
    val categorySlices: List<DonutSlice>,
)

data class YearStats(
    val year: Int,
    val gridDays: List<YearGridDay>,
    val monthlyBars: List<YearMonthBar>,
    val totalUniqueActiveMs: Long,
    val dailyAvgMs: Long,
    val activeDays: Int,
    val daysUnder4h: Int,
    val topAppName: String?,
)

data class SyncStatusInfo(
    val connected: Boolean,
    val lastSyncUtcMs: Long?,
    val clockOffsetMs: Long,
    val clockUncertMs: Long,
    val outboxPending: Int,
    val lastError: String? = null,
)
