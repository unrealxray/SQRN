package dev.sqrn.android.engine

import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.data.model.DailyScheduleWindow
import dev.sqrn.android.data.model.PrivacyAction
import dev.sqrn.android.data.model.PrivacyRuleModel
import java.time.Instant
import java.time.ZoneId

/**
 * Case-insensitive glob matcher supporting '*' (zero or more chars) and '?' (single char).
 * Iterative two-pointer implementation avoids regex escaping issues and backtracking pitfalls.
 */
fun globMatchCi(pattern: String, text: String): Boolean {
    val p = pattern.lowercase()
    val t = text.lowercase()
    var pi = 0
    var ti = 0
    var starIdx = -1
    var matchIdx = 0

    while (ti < t.length) {
        when {
            pi < p.length && (p[pi] == '?' || p[pi] == t[ti]) -> {
                pi++
                ti++
            }
            pi < p.length && p[pi] == '*' -> {
                starIdx = pi
                matchIdx = ti
                pi++
            }
            starIdx != -1 -> {
                pi = starIdx + 1
                matchIdx++
                ti = matchIdx
            }
            else -> return false
        }
    }

    while (pi < p.length && p[pi] == '*') {
        pi++
    }
    return pi == p.length
}

fun scheduleMatches(window: DailyScheduleWindow, timestampUtcMs: Long): Boolean =
    scheduleMatches(window, timestampUtcMs, ZoneId.systemDefault())

fun scheduleMatches(
    window: DailyScheduleWindow,
    timestampUtcMs: Long,
    zoneId: ZoneId,
): Boolean {
    val zdt = Instant.ofEpochMilli(timestampUtcMs).atZone(zoneId)
    val minuteOfDay = zdt.hour * 60 + zdt.minute
    val dow = zdt.dayOfWeek.value // 1=Mon..7=Sun
    val days = window.daysOfWeek

    val start = window.startMin.coerceIn(0, 1440)
    val end = window.endMin.coerceIn(0, 1440)

    return when {
        start == end -> days.isEmpty() || dow in days
        start < end -> {
            (days.isEmpty() || dow in days) && minuteOfDay in start until end
        }
        else -> {
            // Overnight window: [start, 24:00) on `dow` OR [00:00, end) carrying over from `prevDow`
            val inEvening = minuteOfDay >= start && (days.isEmpty() || dow in days)
            val prevDow = if (dow == 1) 7 else dow - 1
            val inMorning = minuteOfDay < end && (days.isEmpty() || prevDow in days)
            inEvening || inMorning
        }
    }
}

fun applyPrivacy(
    segment: ActivitySegmentEntity,
    rules: List<PrivacyRuleModel>,
    zoneId: ZoneId = ZoneId.systemDefault(),
): ActivitySegmentEntity? {
    if (rules.isEmpty()) return segment

    var shouldMask = false

    for (rule in rules) {
        if (!rule.enabled || rule.deleted) continue

        val globPattern = rule.matchAppGlob?.trim().orEmpty()
        val appMatches = if (globPattern.isEmpty()) {
            true
        } else {
            globMatchCi(globPattern, segment.appId) ||
                globMatchCi(globPattern, segment.appName) ||
                (segment.packageName != null && globMatchCi(globPattern, segment.packageName))
        }
        if (!appMatches) continue

        val schedule = rule.schedule
        val timeMatches = if (schedule == null) {
            true
        } else {
            scheduleMatches(schedule, segment.startUtcMs, zoneId)
        }
        if (!timeMatches) continue

        when (rule.mode) {
            PrivacyAction.DROP -> return null
            PrivacyAction.MASK -> shouldMask = true
        }
    }

    return if (shouldMask) {
        segment.copy(
            appId = "sqrn.private",
            packageName = null,
            appName = "Private Session",
            category = "uncategorized",
            privacyMode = "masked",
        )
    } else {
        segment
    }
}
