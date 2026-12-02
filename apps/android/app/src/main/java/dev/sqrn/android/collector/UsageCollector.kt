package dev.sqrn.android.collector

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.engine.AppInfoCache
import dev.sqrn.android.engine.isSystemNoisePackage
import dev.sqrn.android.engine.normalizeAndroidPackageToAppId
import dev.sqrn.android.engine.suggestCategory
import java.time.Instant
import java.time.ZoneId

object UsageCollector {

    // Stable UsageEvents.Event integer constants across API 26..36
    private const val EVENT_ACTIVITY_RESUMED = 1       // MOVE_TO_FOREGROUND / ACTIVITY_RESUMED
    private const val EVENT_ACTIVITY_PAUSED = 2        // MOVE_TO_BACKGROUND / ACTIVITY_PAUSED
    private const val EVENT_SCREEN_NON_INTERACTIVE = 16
    private const val EVENT_KEYGUARD_SHOWN = 17
    private const val EVENT_ACTIVITY_STOPPED = 23
    private const val EVENT_DEVICE_SHUTDOWN = 26

    private const val MIN_SEGMENT_DURATION_MS = 1_000L

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            if (mode == AppOpsManager.MODE_DEFAULT) {
                context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                mode == AppOpsManager.MODE_ALLOWED
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun collectEvents(
        context: Context,
        sinceUtcMs: Long,
        untilUtcMs: Long,
        deviceId: String,
        bootId: String,
        startSeqNo: Long,
        appInfoCache: AppInfoCache? = null,
    ): List<ActivitySegmentEntity> {
        if (untilUtcMs <= sinceUtcMs) return emptyList()
        if (!hasUsageAccess(context)) return emptyList()

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()

        val usageEvents = try {
            usm.queryEvents(sinceUtcMs, untilUtcMs)
        } catch (_: SecurityException) {
            return emptyList()
        } catch (_: RuntimeException) {
            return emptyList()
        } ?: return emptyList()

        val zone = ZoneId.systemDefault()
        val devicePrefix = deviceId.take(8)
        val segments = ArrayList<ActivitySegmentEntity>()
        val event = UsageEvents.Event()

        var activePkg: String? = null
        var activeClass: String? = null
        var activeStartMs = 0L
        var seqNo = startSeqNo

        fun flushOpenSegment(endMs: Long) {
            val pkg = activePkg ?: return
            activePkg = null
            activeClass = null

            val startMs = activeStartMs.coerceAtLeast(sinceUtcMs)
            val clampedEndMs = endMs.coerceAtMost(untilUtcMs)
            val durationMs = clampedEndMs - startMs
            if (durationMs < MIN_SEGMENT_DURATION_MS) return
            if (isSystemNoisePackage(pkg)) return

            val appId = normalizeAndroidPackageToAppId(pkg)
            val appName = appInfoCache?.getLabel(pkg) ?: resolveLabelFallback(context, pkg)
            val category = suggestCategory(appId, appName)
            val tzOffsetMin = zone.rules.getOffset(Instant.ofEpochMilli(startMs)).totalSeconds / 60
            val segmentId = "and-$devicePrefix-$startMs-$clampedEndMs-${appId.hashCode()}"
            seqNo += 1L

            segments.add(
                ActivitySegmentEntity(
                    segmentId = segmentId,
                    deviceId = deviceId,
                    seqNo = seqNo,
                    bootId = bootId,
                    rawStartUtcMs = startMs,
                    rawEndUtcMs = clampedEndMs,
                    startUtcMs = startMs,
                    endUtcMs = clampedEndMs,
                    durationMs = durationMs,
                    ianaTz = zone.id,
                    tzOffsetMin = tzOffsetMin,
                    activityState = "active",
                    appId = appId,
                    packageName = pkg,
                    appName = appName,
                    category = category,
                    privacyMode = "visible",
                    confidenceScore = 1.0f,
                    sourceKind = "android_usage_events",
                    updatedUtcMs = untilUtcMs,
                )
            )
        }

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val ts = event.timeStamp
            val pkg = event.packageName
            val cls = event.className

            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    if (pkg.isNullOrBlank()) continue
                    if (activePkg == null) {
                        if (!isSystemNoisePackage(pkg)) {
                            activePkg = pkg
                            activeClass = cls
                            activeStartMs = ts
                        }
                    } else if (activePkg == pkg) {
                        activeClass = cls
                    } else {
                        flushOpenSegment(ts)
                        if (!isSystemNoisePackage(pkg)) {
                            activePkg = pkg
                            activeClass = cls
                            activeStartMs = ts
                        }
                    }
                }

                EVENT_ACTIVITY_PAUSED,
                EVENT_ACTIVITY_STOPPED -> {
                    if (activePkg != null && activePkg == pkg) {
                        val sameClass = activeClass == null || cls == null || activeClass == cls
                        if (sameClass) {
                            flushOpenSegment(ts)
                        }
                    }
                }

                EVENT_SCREEN_NON_INTERACTIVE,
                EVENT_KEYGUARD_SHOWN,
                EVENT_DEVICE_SHUTDOWN -> {
                    flushOpenSegment(ts)
                }
            }
        }

        return segments
    }

    /**
     * Returns the currently active (unclosed) non-noise foreground package and its start timestamp,
     * used for live daily limit calculations without writing non-deterministic partial rows to Room.
     */
    fun queryOngoingForegroundSession(
        context: Context,
        nowUtcMs: Long = System.currentTimeMillis(),
        lookbackMs: Long = 6L * 3_600_000L,
    ): Pair<String, Long>? {
        if (!hasUsageAccess(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val usageEvents = try {
            usm.queryEvents((nowUtcMs - lookbackMs).coerceAtLeast(0L), nowUtcMs)
        } catch (_: SecurityException) {
            return null
        } catch (_: RuntimeException) {
            return null
        } ?: return null

        val event = UsageEvents.Event()
        var activePkg: String? = null
        var activeClass: String? = null
        var activeStartMs = 0L

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val ts = event.timeStamp
            val pkg = event.packageName
            val cls = event.className

            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    if (pkg.isNullOrBlank()) continue
                    if (activePkg != pkg) {
                        if (isSystemNoisePackage(pkg)) {
                            activePkg = null
                            activeClass = null
                        } else {
                            activePkg = pkg
                            activeClass = cls
                            activeStartMs = ts
                        }
                    } else {
                        activeClass = cls
                    }
                }

                EVENT_ACTIVITY_PAUSED,
                EVENT_ACTIVITY_STOPPED -> {
                    if (activePkg != null && activePkg == pkg) {
                        val sameClass = activeClass == null || cls == null || activeClass == cls
                        if (sameClass) {
                            activePkg = null
                            activeClass = null
                        }
                    }
                }

                EVENT_SCREEN_NON_INTERACTIVE,
                EVENT_KEYGUARD_SHOWN,
                EVENT_DEVICE_SHUTDOWN -> {
                    activePkg = null
                    activeClass = null
                }
            }
        }

        val pkg = activePkg ?: return null
        return if (activeStartMs in 1L until nowUtcMs) pkg to activeStartMs else null
    }

    private fun resolveLabelFallback(context: Context, packageName: String): String {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(info).toString().trim().ifEmpty { packageName }
        } catch (_: Throwable) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
