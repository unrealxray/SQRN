package dev.sqrn.android

import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.data.model.DailyScheduleWindow
import dev.sqrn.android.data.model.EnforcementMode
import dev.sqrn.android.data.model.FocusCondition
import dev.sqrn.android.data.model.FocusRuleModel
import dev.sqrn.android.data.model.FocusTargetKind
import dev.sqrn.android.data.model.PrivacyAction
import dev.sqrn.android.data.model.PrivacyRuleModel
import dev.sqrn.android.engine.KotlinSqrnCoreEngine
import dev.sqrn.android.engine.RuleDecision
import dev.sqrn.android.engine.SEEDED_CATEGORIES
import dev.sqrn.android.engine.SnoozeTracker
import dev.sqrn.android.engine.applyPrivacy
import dev.sqrn.android.engine.globMatchCi
import dev.sqrn.android.engine.normalizeAndroidPackageToAppId
import dev.sqrn.android.engine.scheduleMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class SweepLineCanonicalTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val engine = KotlinSqrnCoreEngine(utc)
    private val baseDay: LocalDate = LocalDate.of(2026, 4, 10) // Friday

    private fun utcMs(hour: Int, minute: Int, day: LocalDate = baseDay): Long =
        LocalDateTime.of(day.year, day.month, day.dayOfMonth, hour, minute)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

    private fun localMs(hour: Int, minute: Int, day: LocalDate = baseDay): Long =
        LocalDateTime.of(day.year, day.month, day.dayOfMonth, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private fun segment(
        id: String,
        deviceId: String,
        startMs: Long,
        endMs: Long,
        appId: String = "com.example.app",
        appName: String = "Example",
        category: String = "dev",
        sourceKind: String = if (deviceId == "win") "win32_hook" else "android_usage_events",
    ): ActivitySegmentEntity = ActivitySegmentEntity(
        segmentId = id,
        deviceId = deviceId,
        seqNo = 1L,
        bootId = "boot-1",
        rawStartUtcMs = startMs,
        rawEndUtcMs = endMs,
        startUtcMs = startMs,
        endUtcMs = endMs,
        durationMs = endMs - startMs,
        ianaTz = "UTC",
        tzOffsetMin = 0,
        activityState = "active",
        appId = appId,
        packageName = if (deviceId == "android") appId else null,
        appName = appName,
        category = category,
        privacyMode = "visible",
        confidenceScore = 1.0f,
        sourceKind = sourceKind,
        updatedUtcMs = endMs,
    )

    @Test
    fun canonicalCrossDeviceSweepLineScenario() {
        // Windows: 10:00-11:30 (90m) & 12:00-12:40 (40m) = 130m
        // Android: 10:50-11:50 (60m)
        // Expected: 150m unique, 40m overlap (10:50-11:30), 130m win, 60m android
        val segments = listOf(
            segment("w1", "win", utcMs(10, 0), utcMs(11, 30), appId = "vscode", appName = "VS Code", category = "dev"),
            segment("w2", "win", utcMs(12, 0), utcMs(12, 40), appId = "google.chrome", appName = "Chrome", category = "browse"),
            segment("a1", "android", utcMs(10, 50), utcMs(11, 50), appId = "telegram.desktop", appName = "Telegram", category = "comm"),
        )

        val result = engine.computeSweepLine(segments)

        assertEquals(150L * 60_000L, result.uniqueActiveMs)
        assertEquals(40L * 60_000L, result.overlapMs)
        assertEquals(130L * 60_000L, result.deviceTimeMs["win"])
        assertEquals(60L * 60_000L, result.deviceTimeMs["android"])
        assertEquals(4, result.slices.size)
        assertEquals(setOf("win"), result.slices[0].activeDeviceIds)
        assertEquals(setOf("win", "android"), result.slices[1].activeDeviceIds)
        assertEquals(40L * 60_000L, result.slices[1].durationMs)
        assertEquals(setOf("android"), result.slices[2].activeDeviceIds)
        assertEquals(setOf("win"), result.slices[3].activeDeviceIds)
    }

    @Test
    fun sameDeviceOverlappingSegmentsDeduplicateWithoutCrossDeviceOverlap() {
        val segments = listOf(
            segment("a1", "android", utcMs(10, 0), utcMs(10, 30)),
            segment("a2", "android", utcMs(10, 20), utcMs(10, 40)),
        )

        val result = engine.computeSweepLine(segments)

        assertEquals(40L * 60_000L, result.uniqueActiveMs)
        assertEquals(40L * 60_000L, result.deviceTimeMs["android"])
        assertEquals(0L, result.overlapMs)
        assertEquals(1, result.slices.size)
    }

    @Test
    fun overnightScheduleMatchesLateNightAndEarlyMorningButNotNoon() {
        val overnight = DailyScheduleWindow(
            startMin = 22 * 60, // 22:00
            endMin = 6 * 60,    // 06:00
            daysOfWeek = emptyList(),
        )

        assertTrue(scheduleMatches(overnight, localMs(23, 30)))
        assertTrue(scheduleMatches(overnight, localMs(2, 15)))
        assertFalse(scheduleMatches(overnight, localMs(12, 0)))

        // Weekday-restricted overnight window: Friday (5) 22:00 -> Saturday 06:00
        val fridayOvernight = DailyScheduleWindow(
            startMin = 22 * 60,
            endMin = 6 * 60,
            daysOfWeek = listOf(5),
        )
        val friday = LocalDate.of(2026, 4, 10)   // ISO dayOfWeek = 5
        val saturday = LocalDate.of(2026, 4, 11) // ISO dayOfWeek = 6

        assertTrue(scheduleMatches(fridayOvernight, utcMs(23, 30, friday), utc))
        assertTrue(scheduleMatches(fridayOvernight, utcMs(2, 15, saturday), utc))
        assertFalse(scheduleMatches(fridayOvernight, utcMs(2, 15, friday), utc))
        assertFalse(scheduleMatches(fridayOvernight, utcMs(23, 30, saturday), utc))
    }

    @Test
    fun hardBlockOverridesSoftNudgeAndSnoozeSuppressesSoftNudgeFor10Minutes() {
        val now = utcMs(15, 0)
        val snoozes = SnoozeTracker()

        val softRule = FocusRuleModel(
            ruleId = "soft-yt",
            name = "YouTube Soft Nudge",
            enforcement = EnforcementMode.SOFT_NUDGE,
            targetKind = FocusTargetKind.APP,
            targetApps = listOf("google.youtube"),
            condition = FocusCondition.DailyLimit(maxMinutes = 30),
            nudgeDelaySec = 10,
            snoozeMin = 10,
            enabled = true,
        )

        val hardRule = FocusRuleModel(
            ruleId = "hard-yt",
            name = "YouTube Hard Block",
            enforcement = EnforcementMode.HARD_BLOCK,
            targetKind = FocusTargetKind.APP,
            targetApps = listOf("google.youtube"),
            condition = FocusCondition.DailyLimit(maxMinutes = 30),
            enabled = true,
        )

        // HardBlock takes precedence even when SoftNudge appears earlier in rule list
        val combinedDecision = engine.evaluateFocusRules(
            rules = listOf(softRule, hardRule),
            appId = "google.youtube",
            appName = "YouTube",
            categoryId = "ent",
            nowUtcMs = now,
            appUsageTodayMs = 35L * 60_000L,
            categoryUsageTodayMs = 35L * 60_000L,
            activeSession = null,
            snoozes = snoozes,
        )
        assertTrue(combinedDecision is RuleDecision.HardBlock)
        assertEquals("hard-yt", (combinedDecision as RuleDecision.HardBlock).ruleId)

        // SoftNudge triggers before snooze
        val initialSoft = engine.evaluateFocusRules(
            rules = listOf(softRule),
            appId = "google.youtube",
            appName = "YouTube",
            categoryId = "ent",
            nowUtcMs = now,
            appUsageTodayMs = 35L * 60_000L,
            categoryUsageTodayMs = 35L * 60_000L,
            activeSession = null,
            snoozes = snoozes,
        )
        assertTrue(initialSoft is RuleDecision.SoftNudge)

        // Grant 10-minute snooze
        snoozes.grantSnooze(softRule.ruleId, now, snoozeMin = 10)

        // Suppressed at +5 min and +9m59s
        val at5m = engine.evaluateFocusRules(
            rules = listOf(softRule),
            appId = "google.youtube",
            appName = "YouTube",
            categoryId = "ent",
            nowUtcMs = now + 5L * 60_000L,
            appUsageTodayMs = 40L * 60_000L,
            categoryUsageTodayMs = 40L * 60_000L,
            activeSession = null,
            snoozes = snoozes,
        )
        assertEquals(RuleDecision.Allow, at5m)

        val at9m59s = engine.evaluateFocusRules(
            rules = listOf(softRule),
            appId = "google.youtube",
            appName = "YouTube",
            categoryId = "ent",
            nowUtcMs = now + 10L * 60_000L - 1_000L,
            appUsageTodayMs = 45L * 60_000L,
            categoryUsageTodayMs = 45L * 60_000L,
            activeSession = null,
            snoozes = snoozes,
        )
        assertEquals(RuleDecision.Allow, at9m59s)

        // Triggers again once 10-minute snooze expires
        val at10m = engine.evaluateFocusRules(
            rules = listOf(softRule),
            appId = "google.youtube",
            appName = "YouTube",
            categoryId = "ent",
            nowUtcMs = now + 10L * 60_000L,
            appUsageTodayMs = 45L * 60_000L,
            categoryUsageTodayMs = 45L * 60_000L,
            activeSession = null,
            snoozes = snoozes,
        )
        assertTrue(at10m is RuleDecision.SoftNudge)
    }

    @Test
    fun privacyEngineAppliesMaskDropAndGlobMatching() {
        assertTrue(globMatchCi("*bank*", "MyBankApp"))
        assertTrue(globMatchCi("com.example.?", "COM.EXAMPLE.X"))
        assertFalse(globMatchCi("com.example.?", "com.example.xy"))

        val seg = segment(
            id = "s1",
            deviceId = "android",
            startMs = utcMs(14, 0),
            endMs = utcMs(14, 15),
            appId = "com.mybank.mobile",
            appName = "MyBank",
            category = "util",
        )

        val maskRule = PrivacyRuleModel(
            ruleId = "p1",
            name = "Mask Banking",
            mode = PrivacyAction.MASK,
            matchAppGlob = "*bank*",
        )
        val masked = applyPrivacy(seg, listOf(maskRule), utc)
        assertNotNull(masked)
        assertEquals("sqrn.private", masked!!.appId)
        assertEquals("Private Session", masked.appName)
        assertEquals("masked", masked.privacyMode)
        assertNull(masked.packageName)

        val dropRule = PrivacyRuleModel(
            ruleId = "p2",
            name = "Drop Banking",
            mode = PrivacyAction.DROP,
            matchAppGlob = "*bank*",
        )
        assertNull(applyPrivacy(seg, listOf(maskRule, dropRule), utc))
    }

    @Test
    fun canonicalPackageMappingsAndPeriodStatsShapes() {
        assertEquals("google.youtube", normalizeAndroidPackageToAppId("com.google.android.youtube"))
        assertEquals("telegram.desktop", normalizeAndroidPackageToAppId("org.telegram.messenger"))
        assertEquals("telegram.desktop", normalizeAndroidPackageToAppId("org.telegram.messenger.web"))
        assertEquals("tencent.wechat", normalizeAndroidPackageToAppId("com.tencent.mm"))
        assertEquals("anki.desktop", normalizeAndroidPackageToAppId("com.ichi2.anki"))
        assertEquals("bytedance.tiktok", normalizeAndroidPackageToAppId("com.ss.android.ugc.aweme"))
        assertEquals("octa.praytime", normalizeAndroidPackageToAppId("dev.octa.praytime"))
        assertEquals("com.custom.tool", normalizeAndroidPackageToAppId("COM.Custom.Tool"))

        val categories = SEEDED_CATEGORIES.associateBy { it.categoryId }
        val segs = listOf(
            segment("s1", "android", utcMs(9, 0, LocalDate.of(2026, 2, 10)), utcMs(11, 30, LocalDate.of(2026, 2, 10))),
        )

        val week = engine.computeWeekStats("2026-02-09", segs, null, categories, emptyMap())
        assertEquals(7, week.days.size)
        assertEquals(150L * 60_000L, week.totalUniqueActiveMs)

        val month = engine.computeMonthStats(2026, 2, segs, categories, emptyMap())
        assertEquals(28, month.days.size)
        assertEquals(1, month.activeDays)
        assertTrue(month.days.all { it.heatLevel in 0..4 && it.categoryStrip.size <= 4 })

        val year = engine.computeYearStats(2026, segs, categories, emptyMap())
        assertEquals(365, year.gridDays.size)
        assertEquals(12, year.monthlyBars.size)
        assertEquals(1, year.daysUnder4h)
        assertEquals("Example", year.topAppName)
    }
}
