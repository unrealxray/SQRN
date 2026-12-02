package dev.sqrn.android.data.repo

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.sqrn.android.collector.UsageCollector
import dev.sqrn.android.data.db.ActivitySegmentEntity
import dev.sqrn.android.data.db.AppOverrideEntity
import dev.sqrn.android.data.db.CategoryEntity
import dev.sqrn.android.data.db.DeviceEntity
import dev.sqrn.android.data.db.FocusRuleEntity
import dev.sqrn.android.data.db.FocusSessionEntity
import dev.sqrn.android.data.db.PrivacyRuleEntity
import dev.sqrn.android.data.db.SqrnDao
import dev.sqrn.android.data.db.SqrnDatabase
import dev.sqrn.android.data.db.SyncOutboxEntity
import dev.sqrn.android.data.db.SyncStateEntity
import dev.sqrn.android.data.db.UiPreferenceEntity
import dev.sqrn.android.data.model.AppOverrideModel
import dev.sqrn.android.data.model.CategoryModel
import dev.sqrn.android.data.model.DailyScheduleWindow
import dev.sqrn.android.data.model.DayStats
import dev.sqrn.android.data.model.DeviceInfo
import dev.sqrn.android.data.model.EnforcementMode
import dev.sqrn.android.data.model.FocusCondition
import dev.sqrn.android.data.model.FocusRuleModel
import dev.sqrn.android.data.model.FocusSessionModel
import dev.sqrn.android.data.model.FocusTargetKind
import dev.sqrn.android.data.model.GroupBy
import dev.sqrn.android.data.model.Language
import dev.sqrn.android.data.model.MonthStats
import dev.sqrn.android.data.model.Platform
import dev.sqrn.android.data.model.PrivacyAction
import dev.sqrn.android.data.model.PrivacyRuleModel
import dev.sqrn.android.data.model.SyncStatusInfo
import dev.sqrn.android.data.model.ThemePreference
import dev.sqrn.android.data.model.UiPreferencesModel
import dev.sqrn.android.data.model.WeekBarMode
import dev.sqrn.android.data.model.WeekStats
import dev.sqrn.android.data.model.YearStats
import dev.sqrn.android.engine.AppInfoCache
import dev.sqrn.android.engine.DEFAULT_UNCATEGORIZED
import dev.sqrn.android.engine.KotlinSqrnCoreEngine
import dev.sqrn.android.engine.RuleDecision
import dev.sqrn.android.engine.SnoozeTracker
import dev.sqrn.android.engine.SqrnCoreEngine
import dev.sqrn.android.engine.applyPrivacy
import dev.sqrn.android.engine.isSystemNoisePackage
import dev.sqrn.android.engine.normalizeAndroidPackageToAppId
import dev.sqrn.android.engine.seededCategoryEntities
import dev.sqrn.android.engine.suggestCategory
import dev.sqrn.android.sync.DeviceRegisterPayload
import dev.sqrn.android.sync.SyncClient
import dev.sqrn.android.sync.SyncItemWire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

class SqrnRepository private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val db: SqrnDatabase = SqrnDatabase.getInstance(appContext)
    private val dao: SqrnDao = db.dao()
    private val gson: Gson = Gson()
    private val syncClient: SyncClient = SyncClient(gson)

    val snoozes: SnoozeTracker = SnoozeTracker()
    val appInfoCache: AppInfoCache = AppInfoCache(appContext)
    val engine: SqrnCoreEngine = KotlinSqrnCoreEngine()

    private val _syncStatus = MutableStateFlow(
        SyncStatusInfo(
            connected = false,
            lastSyncUtcMs = null,
            clockOffsetMs = 0L,
            clockUncertMs = 5_000L,
            outboxPending = 0,
            lastError = null,
        )
    )
    val syncStatus: StateFlow<SyncStatusInfo> = _syncStatus.asStateFlow()

    var onWidgetsNeedRefresh: (() -> Unit)? = null
    var onFocusStateChanged: ((FocusSessionModel?) -> Unit)? = null

    private val initMutex = Mutex()
    private val collectMutex = Mutex()
    private val syncMutex = Mutex()

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var localDeviceId: String = ""

    private val bootId: String by lazy {
        val bootEpochMin = (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L
        "boot-$bootEpochMin"
    }

    // -------------------------------------------------------------------------
    // Reactive Flows
    // -------------------------------------------------------------------------

    fun observeDevices(): Flow<List<DeviceInfo>> =
        dao.observeDevices().map { list ->
            val myId = resolveLocalDeviceId()
            list.map { it.toModel(isThisDevice = it.deviceId == myId) }
        }

    fun observeCategories(): Flow<List<CategoryModel>> =
        dao.observeCategories().map { list -> list.map { it.toModel() } }

    fun observeAppOverrides(): Flow<List<AppOverrideModel>> =
        dao.observeAppOverrides().map { list -> list.map { it.toModel() } }

    fun observePreferences(): Flow<UiPreferencesModel> =
        dao.observePreferences().map { rows -> rows.toPreferencesModel() }

    fun observeFocusRules(): Flow<List<FocusRuleModel>> =
        dao.observeFocusRules().map { entities ->
            val models = entities.map { it.toModel() }
            val hasDailyLimit = models.any { it.enabled && it.condition is FocusCondition.DailyLimit }
            if (!hasDailyLimit) {
                models
            } else {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val overrides = dao.listAppOverrides().associateBy { it.appId }
                    val todaySegments = queryTodayVisibleSegmentsWithOngoing(now, overrides)
                    models.map { rule ->
                        if (rule.condition is FocusCondition.DailyLimit) {
                            val usedMs = computeRuleUsageTodayMs(rule, todaySegments, overrides)
                            rule.copy(usedTodayMin = (usedMs / 60_000L).toInt())
                        } else {
                            rule
                        }
                    }
                }
            }
        }

    fun observePrivacyRules(): Flow<List<PrivacyRuleModel>> =
        dao.observePrivacyRules().map { list -> list.map { it.toModel() } }

    fun observeActiveFocusSession(): Flow<FocusSessionModel?> =
        dao.observeActiveFocusSession().map { entity ->
            if (entity == null) return@map null
            val now = System.currentTimeMillis()
            val plannedEnd = entity.plannedEndUtcMs
            if (plannedEnd != null && now >= plannedEnd) null else entity.toModel()
        }

    // -------------------------------------------------------------------------
    // Initialization & Usage Collection
    // -------------------------------------------------------------------------

    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        initMutex.withLock {
            if (initialized) return@withLock

            val now = System.currentTimeMillis()
            dao.insertCategoriesIgnore(seededCategoryEntities(now))

            val devId = resolveLocalDeviceId()
            val existingDevice = dao.listDevices().firstOrNull { it.deviceId == devId }
            val deviceEntity = DeviceEntity(
                deviceId = devId,
                name = buildFriendlyDeviceName(),
                platform = Platform.ANDROID.wire,
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                appVersion = resolveAppVersion(),
                visibleInStats = existingDevice?.visibleInStats ?: true,
                lastSeenUtcMs = now,
                clockOffsetMs = existingDevice?.clockOffsetMs ?: 0L,
                clockUncertMs = existingDevice?.clockUncertMs ?: 5_000L,
                createdUtcMs = existingDevice?.createdUtcMs ?: now,
            )
            dao.upsertDevice(deviceEntity)

            seedInstalledAppsIfNeeded(now)

            val lastSync = dao.getSyncState(STATE_LAST_SYNC_UTC_MS)?.toLongOrNull()
            val pending = dao.countOutbox()
            _syncStatus.value = _syncStatus.value.copy(
                lastSyncUtcMs = lastSync,
                clockOffsetMs = deviceEntity.clockOffsetMs,
                clockUncertMs = deviceEntity.clockUncertMs,
                outboxPending = pending,
            )

            initialized = true
        }
    }

    suspend fun refreshUsageStats() = withContext(Dispatchers.IO) {
        initialize()
        collectMutex.withLock {
            val prefs = getPreferences()
            if (prefs.trackingPaused) return@withLock
            if (!UsageCollector.hasUsageAccess(appContext)) return@withLock

            val now = System.currentTimeMillis()
            val devId = resolveLocalDeviceId()
            val lastCollect = dao.getSyncState(STATE_LAST_COLLECT_UTC_MS)?.toLongOrNull()
            val sinceMs = if (lastCollect == null) {
                now - INITIAL_LOOKBACK_MS
            } else {
                (lastCollect - COLLECT_OVERLAP_MS).coerceAtLeast(now - MAX_INCREMENTAL_LOOKBACK_MS)
            }

            val startSeq = dao.maxSeqNo(devId)
            val rawSegments = UsageCollector.collectEvents(
                context = appContext,
                sinceUtcMs = sinceMs,
                untilUtcMs = now,
                deviceId = devId,
                bootId = bootId,
                startSeqNo = startSeq,
                appInfoCache = appInfoCache,
            )

            val privacyRules = dao.listPrivacyRules().map { it.toModel() }
            val overridesMap = dao.listAppOverrides().associateBy { it.appId }.toMutableMap()
            val processed = ArrayList<ActivitySegmentEntity>(rawSegments.size)

            for (raw in rawSegments) {
                val afterPrivacy = applyPrivacy(raw, privacyRules) ?: continue
                val resolvedCategory = if (afterPrivacy.privacyMode == "masked") {
                    DEFAULT_UNCATEGORIZED.categoryId
                } else {
                    overridesMap[afterPrivacy.appId]?.categoryId
                        ?.takeIf { it.isNotBlank() }
                        ?: afterPrivacy.category
                }
                processed.add(
                    if (resolvedCategory == afterPrivacy.category) afterPrivacy
                    else afterPrivacy.copy(category = resolvedCategory)
                )
            }

            var insertedCount = 0
            if (processed.isNotEmpty()) {
                val insertIds = dao.insertSegmentsIgnore(processed)
                val shouldQueueSync = prefs.syncServerUrl.isNotBlank()
                for (i in processed.indices) {
                    val seg = processed[i]
                    if (seg.privacyMode != "masked") {
                        registerObservedApp(
                            appId = seg.appId,
                            packageName = seg.packageName,
                            friendlyName = seg.appName,
                            suggestedCategory = seg.category,
                            nowUtcMs = now,
                            cache = overridesMap,
                        )
                    }
                    if (insertIds[i] != -1L) {
                        insertedCount++
                        if (shouldQueueSync) {
                            dao.enqueueOutbox(
                                SyncOutboxEntity(
                                    entityType = ENTITY_ACTIVITY_SEGMENT,
                                    entityId = seg.segmentId,
                                    payloadJson = serializeSegmentWire(seg),
                                    createdUtcMs = now,
                                )
                            )
                        }
                    }
                }
            }

            dao.setSyncState(SyncStateEntity(STATE_LAST_COLLECT_UTC_MS, now.toString()))
            touchLocalDeviceLastSeen(devId, now)
            updateOutboxCount()

            if (insertedCount > 0) {
                onWidgetsNeedRefresh?.invoke()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Stats Queries
    // -------------------------------------------------------------------------

    suspend fun getDayStats(
        dateIso: String,
        deviceIds: Set<String>?,
        groupBy: GroupBy,
    ): DayStats = withContext(Dispatchers.IO) {
        initialize()
        val zone = ZoneId.systemDefault()
        val date = LocalDate.parse(dateIso)
        val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val prev14StartMs = date.minusDays(14).atStartOfDay(zone).toInstant().toEpochMilli()

        val allDevices = dao.listDevices()
        val deviceMap = allDevices.associate { it.deviceId to it.toModel(it.deviceId == localDeviceId) }
        val allowedPredicate = buildDeviceFilter(deviceIds, allDevices)

        val rangeSegments = dao.querySegmentsInRange(prev14StartMs, dayEndMs).filter(allowedPredicate)
        val daySegments = rangeSegments.filter { it.endUtcMs > dayStartMs && it.startUtcMs < dayEndMs }

        val prev14Totals = (1..14).map { daysBack ->
            val d = date.minusDays(daysBack.toLong())
            val dStart = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val dEnd = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val clipped = clipRange(rangeSegments, dStart, dEnd)
            engine.computeSweepLine(clipped).uniqueActiveMs
        }

        val categories = loadCategoryMap()
        val overrides = dao.listAppOverrides().associate { it.appId to it.toModel() }

        engine.computeDayStats(
            dateIso = dateIso,
            segments = daySegments,
            prev14dDailyTotalsMs = prev14Totals,
            groupBy = groupBy,
            categories = categories,
            overrides = overrides,
            devices = deviceMap,
        )
    }

    suspend fun getWeekStats(
        weekStartIso: String,
        deviceIds: Set<String>?,
    ): WeekStats = withContext(Dispatchers.IO) {
        initialize()
        val zone = ZoneId.systemDefault()
        val startDate = LocalDate.parse(weekStartIso)
        val prevWeekStartMs = startDate.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
        val weekStartMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val weekEndMs = startDate.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()

        val allDevices = dao.listDevices()
        val allowedPredicate = buildDeviceFilter(deviceIds, allDevices)
        val allSegs = dao.querySegmentsInRange(prevWeekStartMs, weekEndMs).filter(allowedPredicate)

        var prevWeekTotal = 0L
        for (offset in 0..6) {
            val d = startDate.minusDays(7L - offset)
            val dStart = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val dEnd = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            prevWeekTotal += engine.computeSweepLine(clipRange(allSegs, dStart, dEnd)).uniqueActiveMs
        }

        val weekSegments = allSegs.filter { it.endUtcMs > weekStartMs && it.startUtcMs < weekEndMs }
        val categories = loadCategoryMap()
        val overrides = dao.listAppOverrides().associate { it.appId to it.toModel() }

        engine.computeWeekStats(
            weekStartIso = weekStartIso,
            segments = weekSegments,
            prevWeekTotalMs = prevWeekTotal.takeIf { it > 0L },
            categories = categories,
            overrides = overrides,
        )
    }

    suspend fun getMonthStats(
        year: Int,
        month: Int,
        deviceIds: Set<String>?,
    ): MonthStats = withContext(Dispatchers.IO) {
        initialize()
        val zone = ZoneId.systemDefault()
        val ym = YearMonth.of(year, month)
        val startMs = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val allDevices = dao.listDevices()
        val allowedPredicate = buildDeviceFilter(deviceIds, allDevices)
        val segs = dao.querySegmentsInRange(startMs, endMs).filter(allowedPredicate)

        val categories = loadCategoryMap()
        val overrides = dao.listAppOverrides().associate { it.appId to it.toModel() }

        engine.computeMonthStats(
            year = year,
            month = month,
            segments = segs,
            categories = categories,
            overrides = overrides,
        )
    }

    suspend fun getYearStats(
        year: Int,
        deviceIds: Set<String>?,
    ): YearStats = withContext(Dispatchers.IO) {
        initialize()
        val zone = ZoneId.systemDefault()
        val startMs = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()

        val allDevices = dao.listDevices()
        val allowedPredicate = buildDeviceFilter(deviceIds, allDevices)
        val segs = dao.querySegmentsInRange(startMs, endMs).filter(allowedPredicate)

        val categories = loadCategoryMap()
        val overrides = dao.listAppOverrides().associate { it.appId to it.toModel() }

        engine.computeYearStats(
            year = year,
            segments = segs,
            categories = categories,
            overrides = overrides,
        )
    }

    suspend fun getTodaySnapshotForWidgets(): Pair<DayStats, UiPreferencesModel> {
        initialize()
        val prefs = getPreferences()
        val todayIso = LocalDate.now().toString()
        val stats = getDayStats(
            dateIso = todayIso,
            deviceIds = null,
            groupBy = prefs.widgetDonutGroupBy,
        )
        return stats to prefs
    }

    // -------------------------------------------------------------------------
    // Preferences & Devices
    // -------------------------------------------------------------------------

    suspend fun getPreferences(): UiPreferencesModel = withContext(Dispatchers.IO) {
        dao.listPreferences().toPreferencesModel()
    }

    suspend fun updatePreferences(transform: (UiPreferencesModel) -> UiPreferencesModel) =
        withContext(Dispatchers.IO) {
            initialize()
            val existingRows = dao.listPreferences().associateBy { it.key }
            val current = existingRows.values.toList().toPreferencesModel()
            val updated = transform(current)
            val now = System.currentTimeMillis()
            val shouldQueueSync = updated.syncServerUrl.isNotBlank()

            val nextValues = mapOf(
                PREF_THEME to updated.theme.wire,
                PREF_LANGUAGE to updated.language.wire,
                PREF_DAY_GROUP_BY to updated.dayGroupBy.wire,
                PREF_WEEK_MODE to updated.weekMode.wire,
                PREF_WIDGET_DONUT_GROUP_BY to updated.widgetDonutGroupBy.wire,
                PREF_DEFAULT_FOCUS_DURATION_MIN to updated.defaultFocusDurationMin.coerceIn(5, 480).toString(),
                PREF_TRACKING_PAUSED to updated.trackingPaused.toString(),
                PREF_SYNC_SERVER_URL to updated.syncServerUrl.trim(),
                PREF_SYNC_BEARER_TOKEN to updated.syncBearerToken.trim(),
            )

            var widgetRelevantChanged = false
            for ((key, value) in nextValues) {
                val prev = existingRows[key]
                if (prev == null || prev.value != value) {
                    val entity = UiPreferenceEntity(
                        key = key,
                        value = value,
                        version = (prev?.version ?: 0L) + 1L,
                        updatedUtcMs = now,
                    )
                    dao.upsertPreference(entity)
                    if (key == PREF_THEME || key == PREF_LANGUAGE || key == PREF_WIDGET_DONUT_GROUP_BY) {
                        widgetRelevantChanged = true
                    }
                    if (shouldQueueSync && key !in LOCAL_ONLY_PREF_KEYS) {
                        dao.enqueueOutbox(
                            SyncOutboxEntity(
                                entityType = ENTITY_UI_PREFERENCE,
                                entityId = key,
                                payloadJson = serializePreferenceWire(entity),
                                createdUtcMs = now,
                            )
                        )
                    }
                }
            }

            updateOutboxCount()
            if (widgetRelevantChanged) {
                onWidgetsNeedRefresh?.invoke()
            }
        }

    suspend fun setDeviceVisibility(deviceId: String, visible: Boolean) = withContext(Dispatchers.IO) {
        initialize()
        dao.setDeviceVisibility(deviceId, visible)
        onWidgetsNeedRefresh?.invoke()
    }

    // -------------------------------------------------------------------------
    // Categories & App Overrides CRUD
    // -------------------------------------------------------------------------

    suspend fun upsertCategory(cat: CategoryModel): CategoryModel = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        val id = cat.categoryId.trim().ifEmpty { "cat_${UUID.randomUUID().toString().take(8)}" }
        val existing = dao.listCategories().firstOrNull { it.categoryId == id }
        val nextVersion = maxOf(cat.version, (existing?.version ?: 0L) + 1L)
        val entity = CategoryEntity(
            categoryId = id,
            name = cat.name.trim().ifEmpty { id },
            iconKey = cat.iconKey.ifBlank { "cat_$id" },
            colorDark = cat.colorDark.ifBlank { DEFAULT_UNCATEGORIZED.colorDark },
            colorLight = cat.colorLight.ifBlank { DEFAULT_UNCATEGORIZED.colorLight },
            sortOrder = cat.sortOrder,
            isSystem = cat.isSystem,
            version = nextVersion,
            deleted = cat.deleted,
            updatedUtcMs = now,
        )
        dao.upsertCategory(entity)
        enqueueIfSyncEnabled(ENTITY_CATEGORY, entity.categoryId, serializeCategoryWire(entity), now)
        onWidgetsNeedRefresh?.invoke()
        entity.toModel()
    }

    suspend fun deleteCategory(categoryId: String) = withContext(Dispatchers.IO) {
        initialize()
        if (categoryId == DEFAULT_UNCATEGORIZED.categoryId) return@withContext
        val existing = dao.listCategories().firstOrNull { it.categoryId == categoryId } ?: return@withContext
        val now = System.currentTimeMillis()
        val tombstone = existing.copy(
            deleted = true,
            version = existing.version + 1L,
            updatedUtcMs = now,
        )
        dao.upsertCategory(tombstone)
        dao.resetCategoryForOverrides(categoryId)
        enqueueIfSyncEnabled(ENTITY_CATEGORY, tombstone.categoryId, serializeCategoryWire(tombstone), now)
        onWidgetsNeedRefresh?.invoke()
    }

    suspend fun upsertAppOverride(ov: AppOverrideModel) = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        val existing = dao.getAppOverride(ov.appId)
        val resolvedPkg = ov.packageName?.takeIf { it.isNotBlank() }
            ?: existing?.packageName
            ?: appInfoCache.resolveInstalledPackageName(ov.appId)
        val resolvedName = ov.displayName?.takeIf { it.isNotBlank() }
            ?: existing?.displayName
            ?: appInfoCache.getLabelForApp(ov.appId, resolvedPkg)

        val entity = AppOverrideEntity(
            appId = ov.appId,
            packageName = resolvedPkg,
            categoryId = ov.categoryId.ifBlank { DEFAULT_UNCATEGORIZED.categoryId },
            customColor = ov.customColor?.takeIf { it.isNotBlank() },
            displayName = resolvedName,
            isManual = ov.isManual,
            version = maxOf(ov.version, (existing?.version ?: 0L) + 1L),
            updatedUtcMs = now,
        )
        dao.upsertAppOverride(entity)
        enqueueIfSyncEnabled(ENTITY_APP_OVERRIDE, entity.appId, serializeAppOverrideWire(entity), now)
        onWidgetsNeedRefresh?.invoke()
    }

    // -------------------------------------------------------------------------
    // Focus Rules, Privacy Rules & Focus Sessions
    // -------------------------------------------------------------------------

    suspend fun upsertFocusRule(rule: FocusRuleModel): FocusRuleModel = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        val id = rule.ruleId.trim().ifEmpty { "fr_${UUID.randomUUID().toString().take(8)}" }
        val existing = dao.listFocusRules().firstOrNull { it.ruleId == id }
        val nextVersion = maxOf(rule.version, (existing?.version ?: 0L) + 1L)
        val entity = FocusRuleEntity(
            ruleId = id,
            name = rule.name.trim().ifEmpty { "Focus Rule" },
            enforcement = rule.enforcement.wire,
            targetKind = rule.targetKind.wire,
            targetAppsJson = gson.toJson(rule.targetApps),
            conditionJson = serializeFocusCondition(rule.condition),
            nudgeDelaySec = rule.nudgeDelaySec.coerceIn(0, 120),
            snoozeMin = rule.snoozeMin.coerceIn(1, 180),
            enabled = rule.enabled,
            version = nextVersion,
            deleted = rule.deleted,
            updatedUtcMs = now,
        )
        dao.upsertFocusRule(entity)
        enqueueIfSyncEnabled(ENTITY_FOCUS_RULE, entity.ruleId, serializeFocusRuleWire(entity), now)
        entity.toModel()
    }

    suspend fun deleteFocusRule(ruleId: String) = withContext(Dispatchers.IO) {
        initialize()
        val existing = dao.listFocusRules().firstOrNull { it.ruleId == ruleId } ?: return@withContext
        val now = System.currentTimeMillis()
        val tombstone = existing.copy(
            deleted = true,
            enabled = false,
            version = existing.version + 1L,
            updatedUtcMs = now,
        )
        dao.upsertFocusRule(tombstone)
        enqueueIfSyncEnabled(ENTITY_FOCUS_RULE, tombstone.ruleId, serializeFocusRuleWire(tombstone), now)
    }

    suspend fun upsertPrivacyRule(rule: PrivacyRuleModel): PrivacyRuleModel = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        val id = rule.ruleId.trim().ifEmpty { "pr_${UUID.randomUUID().toString().take(8)}" }
        val existing = dao.listPrivacyRules().firstOrNull { it.ruleId == id }
        val nextVersion = maxOf(rule.version, (existing?.version ?: 0L) + 1L)
        val entity = PrivacyRuleEntity(
            ruleId = id,
            name = rule.name.trim().ifEmpty { "Privacy Rule" },
            mode = rule.mode.wire,
            matchAppGlob = rule.matchAppGlob?.trim()?.takeIf { it.isNotEmpty() },
            scheduleJson = rule.schedule?.let { serializeScheduleWindow(it) },
            enabled = rule.enabled,
            version = nextVersion,
            deleted = rule.deleted,
            updatedUtcMs = now,
        )
        dao.upsertPrivacyRule(entity)
        enqueueIfSyncEnabled(ENTITY_PRIVACY_RULE, entity.ruleId, serializePrivacyRuleWire(entity), now)
        entity.toModel()
    }

    suspend fun deletePrivacyRule(ruleId: String) = withContext(Dispatchers.IO) {
        initialize()
        val existing = dao.listPrivacyRules().firstOrNull { it.ruleId == ruleId } ?: return@withContext
        val now = System.currentTimeMillis()
        val tombstone = existing.copy(
            deleted = true,
            enabled = false,
            version = existing.version + 1L,
            updatedUtcMs = now,
        )
        dao.upsertPrivacyRule(tombstone)
        enqueueIfSyncEnabled(ENTITY_PRIVACY_RULE, tombstone.ruleId, serializePrivacyRuleWire(tombstone), now)
    }

    suspend fun startFocusSession(
        durationMin: Int? = null,
        profile: String = "deep_work",
    ): FocusSessionModel = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        dao.stopAllFocusSessions(now)
        val plannedEnd = durationMin?.let { now + it.coerceAtLeast(1).toLong() * 60_000L }
        val entity = FocusSessionEntity(
            sessionId = "fs_${UUID.randomUUID().toString().take(8)}",
            profile = profile.ifBlank { "deep_work" },
            startedUtcMs = now,
            plannedEndUtcMs = plannedEnd,
            endedUtcMs = null,
            active = true,
        )
        dao.upsertFocusSession(entity)
        val model = entity.toModel()
        onFocusStateChanged?.invoke(model)
        model
    }

    suspend fun stopFocusSession() = withContext(Dispatchers.IO) {
        initialize()
        dao.stopAllFocusSessions(System.currentTimeMillis())
        onFocusStateChanged?.invoke(null)
    }

    suspend fun getActiveFocusSession(): FocusSessionModel? = withContext(Dispatchers.IO) {
        initialize()
        val active = dao.getActiveFocusSession() ?: return@withContext null
        val now = System.currentTimeMillis()
        val plannedEnd = active.plannedEndUtcMs
        if (plannedEnd != null && now >= plannedEnd) {
            dao.stopAllFocusSessions(plannedEnd)
            onFocusStateChanged?.invoke(null)
            return@withContext null
        }
        active.toModel()
    }

    suspend fun getTodayUsageForAppMin(appId: String): Int = withContext(Dispatchers.IO) {
        initialize()
        val now = System.currentTimeMillis()
        val overrides = dao.listAppOverrides().associateBy { it.appId }
        val todaySegments = queryTodayVisibleSegmentsWithOngoing(now, overrides)
        val matching = todaySegments.filter { it.appId.equals(appId, ignoreCase = true) }
        val totalMs = engine.computeSweepLine(matching).uniqueActiveMs
        (totalMs / 60_000L).toInt()
    }

    suspend fun evaluateForegroundApp(packageName: String): RuleDecision = withContext(Dispatchers.IO) {
        initialize()
        if (isSystemNoisePackage(packageName)) return@withContext RuleDecision.Allow

        val now = System.currentTimeMillis()
        val appId = normalizeAndroidPackageToAppId(packageName)
        val overridesMap = dao.listAppOverrides().associateBy { it.appId }.toMutableMap()
        val existingOv = overridesMap[appId]
        val appName = existingOv?.displayName?.takeIf { it.isNotBlank() }
            ?: appInfoCache.getLabel(packageName)
        val categoryId = existingOv?.categoryId?.takeIf { it.isNotBlank() }
            ?: suggestCategory(appId, appName)

        registerObservedApp(
            appId = appId,
            packageName = packageName,
            friendlyName = appName,
            suggestedCategory = categoryId,
            nowUtcMs = now,
            cache = overridesMap,
        )

        val rules = dao.listFocusRules()
            .map { it.toModel() }
            .filter { it.enabled && !it.deleted }
        if (rules.isEmpty()) return@withContext RuleDecision.Allow

        val needsTodayUsage = rules.any { it.condition is FocusCondition.DailyLimit }
        var appUsageMs = 0L
        var categoryUsageMs = 0L

        if (needsTodayUsage) {
            val todaySegments = queryTodayVisibleSegmentsWithOngoing(now, overridesMap)
            val appSegs = todaySegments.filter { it.appId.equals(appId, ignoreCase = true) }
            appUsageMs = engine.computeSweepLine(appSegs).uniqueActiveMs

            val catSegs = todaySegments.filter { seg ->
                val segCat = overridesMap[seg.appId]?.categoryId?.takeIf { it.isNotBlank() }
                    ?: seg.category.takeIf { it.isNotBlank() }
                    ?: suggestCategory(seg.appId, seg.appName)
                segCat.equals(categoryId, ignoreCase = true)
            }
            categoryUsageMs = engine.computeSweepLine(catSegs).uniqueActiveMs
        }

        val activeSession = getActiveFocusSession()
        engine.evaluateFocusRules(
            rules = rules,
            appId = appId,
            appName = appName,
            categoryId = categoryId,
            nowUtcMs = now,
            appUsageTodayMs = appUsageMs,
            categoryUsageTodayMs = categoryUsageMs,
            activeSession = activeSession,
            snoozes = snoozes,
        )
    }

    // -------------------------------------------------------------------------
    // Sync Engine
    // -------------------------------------------------------------------------

    suspend fun syncNow(): Result<Unit> = withContext(Dispatchers.IO) {
        initialize()
        syncMutex.withLock {
            val prefs = getPreferences()
            val serverUrl = prefs.syncServerUrl.trim()
            val bearer = prefs.syncBearerToken.trim()
            if (serverUrl.isEmpty()) {
                _syncStatus.value = _syncStatus.value.copy(
                    connected = false,
                    outboxPending = dao.countOutbox(),
                    lastError = null,
                )
                return@withLock Result.success(Unit)
            }

            val devId = resolveLocalDeviceId()
            val now = System.currentTimeMillis()

            val result = runCatching {
                val timeSync = syncClient.fetchServerTime(serverUrl, bearer).getOrThrow()
                val localDevice = dao.listDevices().firstOrNull { it.deviceId == devId }
                val updatedDevice = DeviceEntity(
                    deviceId = devId,
                    name = localDevice?.name ?: buildFriendlyDeviceName(),
                    platform = Platform.ANDROID.wire,
                    osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    appVersion = resolveAppVersion(),
                    visibleInStats = localDevice?.visibleInStats ?: true,
                    lastSeenUtcMs = now,
                    clockOffsetMs = timeSync.clockOffsetMs,
                    clockUncertMs = timeSync.clockUncertMs,
                    createdUtcMs = localDevice?.createdUtcMs ?: now,
                )
                dao.upsertDevice(updatedDevice)

                syncClient.registerDevice(
                    serverUrl = serverUrl,
                    bearerToken = bearer,
                    device = DeviceRegisterPayload(
                        deviceId = updatedDevice.deviceId,
                        name = updatedDevice.name,
                        platform = updatedDevice.platform,
                        osVersion = updatedDevice.osVersion,
                        appVersion = updatedDevice.appVersion,
                        visibleInStats = updatedDevice.visibleInStats,
                        lastSeenUtc = updatedDevice.lastSeenUtcMs,
                        createdUtc = updatedDevice.createdUtcMs,
                        clockOffsetMs = updatedDevice.clockOffsetMs,
                        clockUncertMs = updatedDevice.clockUncertMs,
                    ),
                ).getOrThrow()

                // 0) First-time pairing backfill: enqueue existing local history (last 30d) + rules
                if (dao.getSyncState(STATE_BACKFILL_URL) != serverUrl) {
                    enqueueInitialBackfill(devId, updatedDevice, now)
                    dao.setSyncState(SyncStateEntity(STATE_SYNC_CURSOR, "0"))
                    dao.setSyncState(SyncStateEntity(STATE_BACKFILL_URL, serverUrl))
                }

                // 1) Push pending outbox batches
                while (true) {
                    val batch = dao.peekOutbox(OUTBOX_BATCH_SIZE)
                    if (batch.isEmpty()) break
                    val wireItems = batch.map {
                        SyncItemWire(
                            entityType = it.entityType,
                            entityId = it.entityId,
                            payloadJson = it.payloadJson,
                        )
                    }
                    syncClient.pushOutbox(serverUrl, bearer, devId, wireItems).getOrThrow()
                    dao.deleteOutbox(batch.map { it.id })
                }

                // 2) Pull remote changes from other devices
                var cursor = dao.getSyncState(STATE_SYNC_CURSOR)?.takeIf { it.isNotBlank() } ?: "0"
                var totalPulled = 0
                var pages = 0
                while (pages < MAX_PULL_PAGES) {
                    pages++
                    val pull = syncClient.pullChanges(
                        serverUrl = serverUrl,
                        bearerToken = bearer,
                        sinceCursor = cursor,
                        excludeDeviceId = devId,
                        limit = PULL_PAGE_LIMIT,
                    ).getOrThrow()

                    if (pull.items.isNotEmpty()) {
                        applyPulledItems(pull.items, now)
                        totalPulled += pull.items.size
                    }

                    val next = pull.nextCursor
                    if (!next.isNullOrBlank() && next != cursor) {
                        cursor = next
                        dao.setSyncState(SyncStateEntity(STATE_SYNC_CURSOR, cursor))
                    }
                    if (!pull.hasMore || pull.items.isEmpty()) break
                }

                dao.setSyncState(SyncStateEntity(STATE_LAST_SYNC_UTC_MS, now.toString()))
                _syncStatus.value = SyncStatusInfo(
                    connected = true,
                    lastSyncUtcMs = now,
                    clockOffsetMs = timeSync.clockOffsetMs,
                    clockUncertMs = timeSync.clockUncertMs,
                    outboxPending = dao.countOutbox(),
                    lastError = null,
                )

                if (totalPulled > 0) {
                    onWidgetsNeedRefresh?.invoke()
                }
            }

            result.onFailure { err ->
                _syncStatus.value = _syncStatus.value.copy(
                    connected = false,
                    outboxPending = dao.countOutbox(),
                    lastError = err.message ?: err.javaClass.simpleName,
                )
            }

            result
        }
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private suspend fun resolveLocalDeviceId(): String {
        val cached = localDeviceId
        if (cached.isNotEmpty()) return cached
        val stored = dao.getSyncState(STATE_LOCAL_DEVICE_ID)
        if (!stored.isNullOrBlank()) {
            localDeviceId = stored
            return stored
        }
        val created = "and-${UUID.randomUUID()}"
        dao.setSyncState(SyncStateEntity(STATE_LOCAL_DEVICE_ID, created))
        localDeviceId = created
        return created
    }

    private suspend fun seedInstalledAppsIfNeeded(nowUtcMs: Long) {
        val existingOverrides = dao.listAppOverrides()
        if (existingOverrides.isNotEmpty()) return

        val installed = appInfoCache.listLaunchableApps()
        if (installed.isEmpty()) return

        val seenIds = HashSet<String>(installed.size)
        for (app in installed) {
            if (!seenIds.add(app.appId)) continue
            dao.upsertAppOverride(
                AppOverrideEntity(
                    appId = app.appId,
                    packageName = app.packageName,
                    categoryId = suggestCategory(app.appId, app.label),
                    customColor = null,
                    displayName = app.label,
                    isManual = false,
                    version = 1L,
                    updatedUtcMs = nowUtcMs,
                )
            )
        }
    }

    private suspend fun registerObservedApp(
        appId: String,
        packageName: String?,
        friendlyName: String,
        suggestedCategory: String,
        nowUtcMs: Long,
        cache: MutableMap<String, AppOverrideEntity>,
    ) {
        if (appId.isBlank() || appId == "sqrn.private") return
        val existing = cache[appId]
        if (existing == null) {
            val resolvedPkg = packageName?.takeIf { it.isNotBlank() }
                ?: appInfoCache.resolveInstalledPackageName(appId)
            val resolvedName = friendlyName.trim().ifEmpty {
                appInfoCache.getLabelForApp(appId, resolvedPkg)
            }
            val entity = AppOverrideEntity(
                appId = appId,
                packageName = resolvedPkg,
                categoryId = suggestedCategory.ifBlank { suggestCategory(appId, resolvedName) },
                customColor = null,
                displayName = resolvedName,
                isManual = false,
                version = 1L,
                updatedUtcMs = nowUtcMs,
            )
            dao.upsertAppOverride(entity)
            cache[appId] = entity
        } else if (!existing.isManual) {
            val needPkg = existing.packageName.isNullOrBlank() && !packageName.isNullOrBlank()
            val needName = existing.displayName.isNullOrBlank() && friendlyName.isNotBlank()
            if (needPkg || needName) {
                val updated = existing.copy(
                    packageName = if (needPkg) packageName else existing.packageName,
                    displayName = if (needName) friendlyName else existing.displayName,
                    updatedUtcMs = nowUtcMs,
                )
                dao.upsertAppOverride(updated)
                cache[appId] = updated
            }
        }
    }

    private suspend fun queryTodayVisibleSegmentsWithOngoing(
        nowUtcMs: Long,
        overrides: Map<String, AppOverrideEntity>,
    ): List<ActivitySegmentEntity> {
        val zone = ZoneId.systemDefault()
        val todayStartMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val allDevices = dao.listDevices()
        val allowed = buildDeviceFilter(null, allDevices)

        val stored = clipRange(
            dao.querySegmentsInRange(todayStartMs, nowUtcMs).filter(allowed),
            todayStartMs,
            nowUtcMs,
        )

        val ongoing = UsageCollector.queryOngoingForegroundSession(appContext, nowUtcMs)
            ?: return stored
        val (pkg, rawStartMs) = ongoing
        val startMs = rawStartMs.coerceAtLeast(todayStartMs)
        if (nowUtcMs <= startMs) return stored

        val devId = resolveLocalDeviceId()
        val appId = normalizeAndroidPackageToAppId(pkg)
        val appName = overrides[appId]?.displayName?.takeIf { it.isNotBlank() }
            ?: appInfoCache.getLabel(pkg)
        val category = overrides[appId]?.categoryId?.takeIf { it.isNotBlank() }
            ?: suggestCategory(appId, appName)
        val tzOffsetMin = zone.rules.getOffset(Instant.ofEpochMilli(startMs)).totalSeconds / 60

        val synthetic = ActivitySegmentEntity(
            segmentId = "ongoing-$devId-$startMs",
            deviceId = devId,
            seqNo = 0L,
            bootId = bootId,
            rawStartUtcMs = startMs,
            rawEndUtcMs = nowUtcMs,
            startUtcMs = startMs,
            endUtcMs = nowUtcMs,
            durationMs = nowUtcMs - startMs,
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
            updatedUtcMs = nowUtcMs,
        )
        return stored + synthetic
    }

    private fun computeRuleUsageTodayMs(
        rule: FocusRuleModel,
        todaySegments: List<ActivitySegmentEntity>,
        overrides: Map<String, AppOverrideEntity>,
    ): Long {
        if (rule.targetApps.isEmpty() || todaySegments.isEmpty()) return 0L
        val matching = when (rule.targetKind) {
            FocusTargetKind.APP -> todaySegments.filter { seg ->
                rule.targetApps.any { target ->
                    target.equals(seg.appId, ignoreCase = true)
                }
            }
            FocusTargetKind.CATEGORY -> todaySegments.filter { seg ->
                val cat = overrides[seg.appId]?.categoryId?.takeIf { it.isNotBlank() }
                    ?: seg.category.takeIf { it.isNotBlank() }
                    ?: suggestCategory(seg.appId, seg.appName)
                rule.targetApps.any { target -> target.equals(cat, ignoreCase = true) }
            }
        }
        return engine.computeSweepLine(matching).uniqueActiveMs
    }

    private suspend fun loadCategoryMap(): Map<String, CategoryModel> {
        val map = dao.listCategories().associate { it.categoryId to it.toModel() }.toMutableMap()
        map.putIfAbsent(DEFAULT_UNCATEGORIZED.categoryId, DEFAULT_UNCATEGORIZED)
        return map
    }

    private fun buildDeviceFilter(
        explicitDeviceIds: Set<String>?,
        allDevices: List<DeviceEntity>,
    ): (ActivitySegmentEntity) -> Boolean {
        if (explicitDeviceIds != null) {
            return { seg -> seg.deviceId in explicitDeviceIds }
        }
        val hiddenIds = allDevices.filter { !it.visibleInStats }.map { it.deviceId }.toSet()
        return { seg -> seg.deviceId !in hiddenIds }
    }

    private fun clipRange(
        segments: List<ActivitySegmentEntity>,
        startMs: Long,
        endMs: Long,
    ): List<ActivitySegmentEntity> {
        if (segments.isEmpty()) return emptyList()
        val out = ArrayList<ActivitySegmentEntity>()
        for (seg in segments) {
            val s = maxOf(seg.startUtcMs, startMs)
            val e = minOf(seg.endUtcMs, endMs)
            if (e > s) {
                out.add(
                    if (s == seg.startUtcMs && e == seg.endUtcMs) seg
                    else seg.copy(startUtcMs = s, endUtcMs = e, durationMs = e - s)
                )
            }
        }
        return out
    }

    private suspend fun touchLocalDeviceLastSeen(devId: String, nowUtcMs: Long) {
        val existing = dao.listDevices().firstOrNull { it.deviceId == devId } ?: return
        dao.upsertDevice(existing.copy(lastSeenUtcMs = nowUtcMs))
    }

    private suspend fun enqueueIfSyncEnabled(
        entityType: String,
        entityId: String,
        payloadJson: String,
        nowUtcMs: Long,
    ) {
        val url = dao.getPreference(PREF_SYNC_SERVER_URL)?.value?.trim().orEmpty()
        if (url.isEmpty()) return
        dao.enqueueOutbox(
            SyncOutboxEntity(
                entityType = entityType,
                entityId = entityId,
                payloadJson = payloadJson,
                createdUtcMs = nowUtcMs,
            )
        )
        updateOutboxCount()
    }

    private suspend fun updateOutboxCount() {
        val count = dao.countOutbox()
        _syncStatus.value = _syncStatus.value.copy(outboxPending = count)
    }

    private suspend fun applyPulledItems(items: List<SyncItemWire>, nowUtcMs: Long) {
        val segmentsToInsert = ArrayList<ActivitySegmentEntity>()
        val overridesCache = dao.listAppOverrides().associateBy { it.appId }.toMutableMap()

        for (item in items) {
            val obj = runCatching { JsonParser.parseString(item.payloadJson).asJsonObject }
                .getOrNull() ?: continue

            when (item.entityType.lowercase()) {
                ENTITY_ACTIVITY_SEGMENT, "segment" -> {
                    parseSegmentWire(item.entityId, obj, nowUtcMs)?.let { seg ->
                        segmentsToInsert.add(seg)
                    }
                }

                ENTITY_DEVICE -> {
                    parseDeviceWire(item.entityId, obj, nowUtcMs)?.let { incoming ->
                        val existing = dao.listDevices().firstOrNull { it.deviceId == incoming.deviceId }
                        dao.upsertDevice(
                            incoming.copy(
                                visibleInStats = existing?.visibleInStats ?: incoming.visibleInStats,
                                createdUtcMs = existing?.createdUtcMs ?: incoming.createdUtcMs,
                            )
                        )
                    }
                }

                ENTITY_CATEGORY -> {
                    parseCategoryWire(item.entityId, obj, nowUtcMs)?.let { incoming ->
                        val existing = dao.listCategories().firstOrNull { it.categoryId == incoming.categoryId }
                        if (existing == null || incoming.version >= existing.version) {
                            dao.upsertCategory(incoming)
                        }
                    }
                }

                ENTITY_APP_OVERRIDE -> {
                    parseAppOverrideWire(item.entityId, obj, nowUtcMs)?.let { incoming ->
                        val existing = dao.getAppOverride(incoming.appId)
                        if (existing == null || incoming.version >= existing.version) {
                            val merged = incoming.copy(
                                packageName = incoming.packageName ?: existing?.packageName
                                    ?: appInfoCache.resolveInstalledPackageName(incoming.appId),
                            )
                            dao.upsertAppOverride(merged)
                            overridesCache[merged.appId] = merged
                        }
                    }
                }

                ENTITY_FOCUS_RULE -> {
                    parseFocusRuleWire(item.entityId, obj, nowUtcMs)?.let { incoming ->
                        val existing = dao.listFocusRules().firstOrNull { it.ruleId == incoming.ruleId }
                        if (existing == null || incoming.version >= existing.version) {
                            dao.upsertFocusRule(incoming)
                        }
                    }
                }

                ENTITY_PRIVACY_RULE -> {
                    parsePrivacyRuleWire(item.entityId, obj, nowUtcMs)?.let { incoming ->
                        val existing = dao.listPrivacyRules().firstOrNull { it.ruleId == incoming.ruleId }
                        if (existing == null || incoming.version >= existing.version) {
                            dao.upsertPrivacyRule(incoming)
                        }
                    }
                }

                ENTITY_UI_PREFERENCE -> {
                    val key = obj.str("key") ?: item.entityId
                    if (key in LOCAL_ONLY_PREF_KEYS) continue
                    val value = obj.str("value") ?: continue
                    val version = obj.lng("version") ?: 1L
                    val updated = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs
                    val existing = dao.getPreference(key)
                    if (existing == null || version >= existing.version) {
                        dao.upsertPreference(UiPreferenceEntity(key, value, version, updated))
                    }
                }
            }
        }

        if (segmentsToInsert.isNotEmpty()) {
            dao.insertSegmentsIgnore(segmentsToInsert)
            for (seg in segmentsToInsert) {
                if (seg.privacyMode != "masked") {
                    registerObservedApp(
                        appId = seg.appId,
                        packageName = seg.packageName,
                        friendlyName = seg.appName,
                        suggestedCategory = seg.category,
                        nowUtcMs = nowUtcMs,
                        cache = overridesCache,
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Entity <-> Model & JSON Wire Mappers
    // -------------------------------------------------------------------------

    private fun DeviceEntity.toModel(isThisDevice: Boolean): DeviceInfo = DeviceInfo(
        deviceId = deviceId,
        name = name,
        platform = Platform.fromWire(platform),
        osVersion = osVersion,
        appVersion = appVersion,
        visibleInStats = visibleInStats,
        lastSeenUtcMs = lastSeenUtcMs,
        clockOffsetMs = clockOffsetMs,
        clockUncertMs = clockUncertMs,
        isThisDevice = isThisDevice,
    )

    private fun CategoryEntity.toModel(): CategoryModel = CategoryModel(
        categoryId = categoryId,
        name = name,
        iconKey = iconKey,
        colorDark = colorDark,
        colorLight = colorLight,
        sortOrder = sortOrder,
        isSystem = isSystem,
        version = version,
        deleted = deleted,
        updatedUtcMs = updatedUtcMs,
    )

    private fun AppOverrideEntity.toModel(): AppOverrideModel = AppOverrideModel(
        appId = appId,
        packageName = packageName,
        categoryId = categoryId,
        customColor = customColor,
        displayName = displayName,
        isManual = isManual,
        version = version,
        updatedUtcMs = updatedUtcMs,
    )

    private fun FocusRuleEntity.toModel(): FocusRuleModel = FocusRuleModel(
        ruleId = ruleId,
        name = name,
        enforcement = EnforcementMode.fromWire(enforcement),
        targetKind = FocusTargetKind.fromWire(targetKind),
        targetApps = parseStringList(targetAppsJson),
        condition = parseFocusCondition(conditionJson),
        nudgeDelaySec = nudgeDelaySec,
        snoozeMin = snoozeMin,
        enabled = enabled,
        version = version,
        deleted = deleted,
        updatedUtcMs = updatedUtcMs,
    )

    private fun PrivacyRuleEntity.toModel(): PrivacyRuleModel = PrivacyRuleModel(
        ruleId = ruleId,
        name = name,
        mode = PrivacyAction.fromWire(mode),
        matchAppGlob = matchAppGlob,
        schedule = scheduleJson?.let { parseScheduleWindow(it) },
        enabled = enabled,
        version = version,
        deleted = deleted,
        updatedUtcMs = updatedUtcMs,
    )

    private fun FocusSessionEntity.toModel(): FocusSessionModel = FocusSessionModel(
        sessionId = sessionId,
        profile = profile,
        startedUtcMs = startedUtcMs,
        plannedEndUtcMs = plannedEndUtcMs,
        endedUtcMs = endedUtcMs,
        active = active,
    )

    private fun List<UiPreferenceEntity>.toPreferencesModel(): UiPreferencesModel {
        val m = associate { it.key to it.value }
        return UiPreferencesModel(
            theme = ThemePreference.fromWire(m[PREF_THEME]),
            language = Language.fromWire(m[PREF_LANGUAGE]),
            dayGroupBy = GroupBy.fromWire(m[PREF_DAY_GROUP_BY]),
            weekMode = WeekBarMode.fromWire(m[PREF_WEEK_MODE]),
            widgetDonutGroupBy = GroupBy.fromWire(m[PREF_WIDGET_DONUT_GROUP_BY]),
            defaultFocusDurationMin = m[PREF_DEFAULT_FOCUS_DURATION_MIN]?.toIntOrNull()?.coerceIn(5, 480) ?: 45,
            trackingPaused = m[PREF_TRACKING_PAUSED]?.toBooleanStrictOrNull() ?: false,
            syncServerUrl = m[PREF_SYNC_SERVER_URL].orEmpty(),
            syncBearerToken = m[PREF_SYNC_BEARER_TOKEN].orEmpty(),
        )
    }

    private fun serializeFocusCondition(condition: FocusCondition): String {
        val obj = JsonObject()
        when (condition) {
            is FocusCondition.DailyLimit -> {
                obj.addProperty("type", "daily_limit")
                obj.addProperty("max_minutes", condition.maxMinutes)
            }
            is FocusCondition.Schedule -> {
                obj.addProperty("type", "schedule")
                val arr = JsonArray()
                for (w in condition.windows) {
                    arr.add(scheduleWindowToJson(w))
                }
                obj.add("windows", arr)
            }
            is FocusCondition.FocusSessionOnly -> {
                obj.addProperty("type", "focus_session_only")
                if (!condition.profile.isNullOrBlank()) {
                    obj.addProperty("profile", condition.profile)
                }
            }
        }
        return gson.toJson(obj)
    }

    private fun parseFocusCondition(rawJson: String): FocusCondition {
        val obj = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return FocusCondition.DailyLimit(60)
        return when (obj.str("type")?.lowercase()) {
            "schedule" -> {
                val windows = ArrayList<DailyScheduleWindow>()
                val arr = obj.getAsJsonArray("windows")
                if (arr != null) {
                    for (el in arr) {
                        if (el.isJsonObject) {
                            windows.add(jsonToScheduleWindow(el.asJsonObject))
                        }
                    }
                }
                FocusCondition.Schedule(windows)
            }
            "focus_session_only" -> FocusCondition.FocusSessionOnly(
                profile = obj.str("profile")?.takeIf { it.isNotBlank() }
            )
            else -> FocusCondition.DailyLimit(
                maxMinutes = obj.int("max_minutes", "maxMinutes") ?: 60
            )
        }
    }

    private fun serializeScheduleWindow(w: DailyScheduleWindow): String =
        gson.toJson(scheduleWindowToJson(w))

    private fun scheduleWindowToJson(w: DailyScheduleWindow): JsonObject =
        JsonObject().apply {
            addProperty("start_min", w.startMin)
            addProperty("end_min", w.endMin)
            val arr = JsonArray()
            for (d in w.daysOfWeek) arr.add(d)
            add("days_of_week", arr)
        }

    private fun parseScheduleWindow(rawJson: String): DailyScheduleWindow? {
        val obj = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return null
        return jsonToScheduleWindow(obj)
    }

    private fun jsonToScheduleWindow(obj: JsonObject): DailyScheduleWindow {
        val start = obj.int("start_min", "startMin") ?: 0
        val end = obj.int("end_min", "endMin") ?: 0
        val daysArr = obj.getAsJsonArray("days_of_week") ?: obj.getAsJsonArray("daysOfWeek")
        val days = ArrayList<Int>()
        if (daysArr != null) {
            for (el in daysArr) {
                runCatching { el.asInt }.getOrNull()?.let { days.add(it) }
            }
        }
        return DailyScheduleWindow(startMin = start, endMin = end, daysOfWeek = days)
    }

    private fun parseStringList(rawJson: String): List<String> {
        val arr = runCatching { JsonParser.parseString(rawJson).asJsonArray }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>(arr.size())
        for (el in arr) {
            runCatching { el.asString }.getOrNull()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    private suspend fun enqueueInitialBackfill(
        localDeviceId: String,
        localDevice: DeviceEntity,
        nowUtcMs: Long,
    ) {
        dao.enqueueOutbox(
            SyncOutboxEntity(
                entityType = ENTITY_DEVICE,
                entityId = localDevice.deviceId,
                payloadJson = serializeDeviceWire(localDevice),
                createdUtcMs = nowUtcMs,
            )
        )
        for (cat in dao.listCategories()) {
            if (!cat.isSystem || cat.version > 1L) {
                dao.enqueueOutbox(
                    SyncOutboxEntity(
                        entityType = ENTITY_CATEGORY,
                        entityId = cat.categoryId,
                        payloadJson = serializeCategoryWire(cat),
                        createdUtcMs = nowUtcMs,
                    )
                )
            }
        }
        for (ov in dao.listAppOverrides()) {
            if (ov.isManual || ov.customColor != null) {
                dao.enqueueOutbox(
                    SyncOutboxEntity(
                        entityType = ENTITY_APP_OVERRIDE,
                        entityId = ov.appId,
                        payloadJson = serializeAppOverrideWire(ov),
                        createdUtcMs = nowUtcMs,
                    )
                )
            }
        }
        for (rule in dao.listFocusRules()) {
            dao.enqueueOutbox(
                SyncOutboxEntity(
                    entityType = ENTITY_FOCUS_RULE,
                    entityId = rule.ruleId,
                    payloadJson = serializeFocusRuleWire(rule),
                    createdUtcMs = nowUtcMs,
                )
            )
        }
        for (rule in dao.listPrivacyRules()) {
            dao.enqueueOutbox(
                SyncOutboxEntity(
                    entityType = ENTITY_PRIVACY_RULE,
                    entityId = rule.ruleId,
                    payloadJson = serializePrivacyRuleWire(rule),
                    createdUtcMs = nowUtcMs,
                )
            )
        }
        val lookbackStart = nowUtcMs - 30L * 86_400_000L
        val localSegments = dao.querySegmentsInRange(lookbackStart, nowUtcMs + 60_000L)
            .filter { it.deviceId == localDeviceId }
        for (seg in localSegments) {
            dao.enqueueOutbox(
                SyncOutboxEntity(
                    entityType = ENTITY_ACTIVITY_SEGMENT,
                    entityId = seg.segmentId,
                    payloadJson = serializeSegmentWire(seg),
                    createdUtcMs = nowUtcMs,
                )
            )
        }
        updateOutboxCount()
    }

    private fun serializeDeviceWire(device: DeviceEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("device_id", device.deviceId)
                addProperty("name", device.name)
                addProperty("platform", device.platform)
                addProperty("os_version", device.osVersion)
                addProperty("app_version", device.appVersion)
                addProperty("visible_in_stats", device.visibleInStats)
                addProperty("last_seen_utc", device.lastSeenUtcMs)
                addProperty("clock_offset_ms", device.clockOffsetMs)
                addProperty("clock_uncert_ms", device.clockUncertMs)
                addProperty("created_utc", device.createdUtcMs)
            }
        )

    private fun serializeSegmentWire(seg: ActivitySegmentEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("segment_id", seg.segmentId)
                addProperty("device_id", seg.deviceId)
                addProperty("seq_no", seg.seqNo)
                addProperty("boot_id", seg.bootId)
                addProperty("raw_start_utc_ms", seg.rawStartUtcMs)
                addProperty("raw_end_utc_ms", seg.rawEndUtcMs)
                addProperty("start_utc_ms", seg.startUtcMs)
                addProperty("end_utc_ms", seg.endUtcMs)
                addProperty("duration_ms", seg.durationMs)
                addProperty("iana_tz", seg.ianaTz)
                addProperty("tz_offset_min", seg.tzOffsetMin)
                addProperty("activity_state", seg.activityState)
                addProperty("app_id", seg.appId)
                seg.packageName?.let { addProperty("package_name", it) }
                addProperty("app_name", seg.appName)
                addProperty("category", seg.category)
                addProperty("privacy_mode", seg.privacyMode)
                addProperty("confidence_score", seg.confidenceScore.toDouble())
                addProperty("confidence_flags", 2)
                addProperty("source_kind", seg.sourceKind)
                addProperty("is_mirror_hint", false)
                addProperty("updated_utc_ms", seg.updatedUtcMs)
            }
        )

    private fun parseSegmentWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): ActivitySegmentEntity? {
        val segId = obj.str("segment_id", "segmentId") ?: fallbackId
        val devId = obj.str("device_id", "deviceId") ?: return null
        val startMs = obj.lng("start_utc_ms", "startUtcMs") ?: return null
        val endMs = obj.lng("end_utc_ms", "endUtcMs") ?: return null
        if (endMs <= startMs) return null
        val appId = obj.str("app_id", "appId") ?: return null
        val appName = obj.str("app_name", "appName") ?: appId
        return ActivitySegmentEntity(
            segmentId = segId,
            deviceId = devId,
            seqNo = obj.lng("seq_no", "seqNo") ?: 0L,
            bootId = obj.str("boot_id", "bootId") ?: "",
            rawStartUtcMs = obj.lng("raw_start_utc_ms", "rawStartUtcMs") ?: startMs,
            rawEndUtcMs = obj.lng("raw_end_utc_ms", "rawEndUtcMs") ?: endMs,
            startUtcMs = startMs,
            endUtcMs = endMs,
            durationMs = obj.lng("duration_ms", "durationMs") ?: (endMs - startMs),
            ianaTz = obj.str("iana_tz", "ianaTz") ?: ZoneId.systemDefault().id,
            tzOffsetMin = obj.int("tz_offset_min", "tzOffsetMin") ?: 0,
            activityState = obj.str("activity_state", "activityState") ?: "active",
            appId = appId,
            packageName = obj.str("package_name", "packageName"),
            appName = appName,
            category = obj.str("category") ?: suggestCategory(appId, appName),
            privacyMode = obj.str("privacy_mode", "privacyMode") ?: "visible",
            confidenceScore = obj.flt("confidence_score", "confidenceScore") ?: 1.0f,
            sourceKind = obj.str("source_kind", "sourceKind") ?: "win32_hook",
            updatedUtcMs = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs,
        )
    }

    private fun parseDeviceWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): DeviceEntity? {
        val id = obj.str("device_id", "deviceId") ?: fallbackId
        if (id.isBlank()) return null
        return DeviceEntity(
            deviceId = id,
            name = obj.str("name") ?: id,
            platform = obj.str("platform") ?: Platform.WINDOWS.wire,
            osVersion = obj.str("os_version", "osVersion").orEmpty(),
            appVersion = obj.str("app_version", "appVersion").orEmpty(),
            visibleInStats = obj.bool("visible_in_stats", "visibleInStats") ?: true,
            lastSeenUtcMs = obj.lng("last_seen_utc", "last_seen_utc_ms", "lastSeenUtcMs") ?: nowUtcMs,
            clockOffsetMs = obj.lng("clock_offset_ms", "clockOffsetMs") ?: 0L,
            clockUncertMs = obj.lng("clock_uncert_ms", "clockUncertMs") ?: 5_000L,
            createdUtcMs = obj.lng("created_utc", "created_utc_ms", "createdUtcMs") ?: nowUtcMs,
        )
    }

    private fun serializeCategoryWire(cat: CategoryEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("category_id", cat.categoryId)
                addProperty("name", cat.name)
                addProperty("icon_key", cat.iconKey)
                addProperty("color_dark", cat.colorDark)
                addProperty("color_light", cat.colorLight)
                addProperty("sort_order", cat.sortOrder)
                addProperty("is_system", cat.isSystem)
                addProperty("version", cat.version)
                addProperty("deleted", cat.deleted)
                addProperty("updated_utc_ms", cat.updatedUtcMs)
            }
        )

    private fun parseCategoryWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): CategoryEntity? {
        val id = obj.str("category_id", "categoryId") ?: fallbackId
        if (id.isBlank()) return null
        return CategoryEntity(
            categoryId = id,
            name = obj.str("name") ?: id,
            iconKey = obj.str("icon_key", "iconKey") ?: "cat_$id",
            colorDark = obj.str("color_dark", "colorDark") ?: DEFAULT_UNCATEGORIZED.colorDark,
            colorLight = obj.str("color_light", "colorLight") ?: DEFAULT_UNCATEGORIZED.colorLight,
            sortOrder = obj.int("sort_order", "sortOrder") ?: 50,
            isSystem = obj.bool("is_system", "isSystem") ?: false,
            version = obj.lng("version") ?: 1L,
            deleted = obj.bool("deleted") ?: false,
            updatedUtcMs = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs,
        )
    }

    private fun serializeAppOverrideWire(ov: AppOverrideEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("app_id", ov.appId)
                ov.packageName?.let { addProperty("package_name", it) }
                addProperty("category_id", ov.categoryId)
                ov.customColor?.let { addProperty("custom_color", it) }
                ov.displayName?.let { addProperty("display_name", it) }
                addProperty("is_manual", ov.isManual)
                addProperty("version", ov.version)
                addProperty("updated_utc_ms", ov.updatedUtcMs)
            }
        )

    private fun parseAppOverrideWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): AppOverrideEntity? {
        val appId = obj.str("app_id", "appId") ?: fallbackId
        if (appId.isBlank()) return null
        return AppOverrideEntity(
            appId = appId,
            packageName = obj.str("package_name", "packageName"),
            categoryId = obj.str("category_id", "categoryId") ?: DEFAULT_UNCATEGORIZED.categoryId,
            customColor = obj.str("custom_color", "customColor"),
            displayName = obj.str("display_name", "displayName"),
            isManual = obj.bool("is_manual", "isManual") ?: true,
            version = obj.lng("version") ?: 1L,
            updatedUtcMs = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs,
        )
    }

    private fun serializeFocusRuleWire(rule: FocusRuleEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("rule_id", rule.ruleId)
                addProperty("name", rule.name)
                addProperty("enforcement", rule.enforcement)
                addProperty("target_kind", rule.targetKind)
                val targetEl = runCatching { JsonParser.parseString(rule.targetAppsJson) }
                    .getOrNull()
                    ?.takeIf { it.isJsonArray }
                    ?: JsonParser.parseString("[]")
                val condEl = runCatching { JsonParser.parseString(rule.conditionJson) }
                    .getOrNull()
                    ?.takeIf { it.isJsonObject }
                    ?: JsonParser.parseString("""{"type":"daily_limit","max_minutes":60}""")
                add("target_apps", targetEl)
                add("condition", condEl)
                addProperty("nudge_delay_sec", rule.nudgeDelaySec)
                addProperty("snooze_min", rule.snoozeMin)
                addProperty("enabled", rule.enabled)
                addProperty("version", rule.version)
                addProperty("deleted", rule.deleted)
                addProperty("updated_utc_ms", rule.updatedUtcMs)
            }
        )

    private fun parseFocusRuleWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): FocusRuleEntity? {
        val ruleId = obj.str("rule_id", "ruleId") ?: fallbackId
        if (ruleId.isBlank()) return null
        val targetAppsJson = obj.str("target_apps_json", "targetAppsJson")
            ?: obj.get("target_apps")?.let { gson.toJson(it) }
            ?: "[]"
        val conditionJson = obj.str("condition_json", "conditionJson")
            ?: obj.get("condition")?.let { gson.toJson(it) }
            ?: """{"type":"daily_limit","max_minutes":60}"""
        return FocusRuleEntity(
            ruleId = ruleId,
            name = obj.str("name") ?: "Focus Rule",
            enforcement = obj.str("enforcement") ?: EnforcementMode.SOFT_NUDGE.wire,
            targetKind = obj.str("target_kind", "targetKind") ?: FocusTargetKind.APP.wire,
            targetAppsJson = targetAppsJson,
            conditionJson = conditionJson,
            nudgeDelaySec = obj.int("nudge_delay_sec", "nudgeDelaySec") ?: 10,
            snoozeMin = obj.int("snooze_min", "snoozeMin") ?: 10,
            enabled = obj.bool("enabled") ?: true,
            version = obj.lng("version") ?: 1L,
            deleted = obj.bool("deleted") ?: false,
            updatedUtcMs = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs,
        )
    }

    private fun serializePrivacyRuleWire(rule: PrivacyRuleEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("rule_id", rule.ruleId)
                addProperty("name", rule.name)
                addProperty("mode", rule.mode)
                rule.matchAppGlob?.let { addProperty("match_app_glob", it) }
                rule.scheduleJson?.let { raw ->
                    runCatching { JsonParser.parseString(raw) }
                        .getOrNull()
                        ?.takeIf { it.isJsonObject }
                        ?.let { add("schedule", it) }
                }
                addProperty("mask_title_only", false)
                addProperty("enabled", rule.enabled)
                addProperty("version", rule.version)
                addProperty("deleted", rule.deleted)
                addProperty("updated_utc_ms", rule.updatedUtcMs)
            }
        )

    private fun parsePrivacyRuleWire(
        fallbackId: String,
        obj: JsonObject,
        nowUtcMs: Long,
    ): PrivacyRuleEntity? {
        val ruleId = obj.str("rule_id", "ruleId") ?: fallbackId
        if (ruleId.isBlank()) return null
        val scheduleJson = obj.str("schedule_json", "scheduleJson")
            ?: obj.get("schedule")?.takeIf { !it.isJsonNull }?.let { gson.toJson(it) }
        return PrivacyRuleEntity(
            ruleId = ruleId,
            name = obj.str("name") ?: "Privacy Rule",
            mode = obj.str("mode") ?: PrivacyAction.MASK.wire,
            matchAppGlob = obj.str("match_app_glob", "matchAppGlob"),
            scheduleJson = scheduleJson,
            enabled = obj.bool("enabled") ?: true,
            version = obj.lng("version") ?: 1L,
            deleted = obj.bool("deleted") ?: false,
            updatedUtcMs = obj.lng("updated_utc_ms", "updatedUtcMs") ?: nowUtcMs,
        )
    }

    private fun serializePreferenceWire(pref: UiPreferenceEntity): String =
        gson.toJson(
            JsonObject().apply {
                addProperty("key", pref.key)
                addProperty("value", pref.value)
                addProperty("version", pref.version)
                addProperty("updated_utc_ms", pref.updatedUtcMs)
            }
        )

    private fun buildFriendlyDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isEmpty() -> "Android Device"
            manufacturer.isEmpty() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        }
    }

    private fun resolveAppVersion(): String = try {
        val pm = appContext.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(appContext.packageName, 0)
        }
        info.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
    } catch (_: Throwable) {
        "1.0.0"
    }

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull) {
                val s = runCatching { el.asString }.getOrNull()
                if (s != null) return s
            }
        }
        return null
    }

    private fun JsonObject.lng(vararg keys: String): Long? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull) {
                val v = runCatching { el.asLong }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun JsonObject.int(vararg keys: String): Int? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull) {
                val v = runCatching { el.asInt }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun JsonObject.flt(vararg keys: String): Float? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull) {
                val v = runCatching { el.asFloat }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    private fun JsonObject.bool(vararg keys: String): Boolean? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (!el.isJsonNull) {
                val v = runCatching { el.asBoolean }.getOrNull()
                if (v != null) return v
            }
        }
        return null
    }

    companion object {
        @Volatile
        private var INSTANCE: SqrnRepository? = null

        fun getInstance(context: Context): SqrnRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SqrnRepository(context.applicationContext).also { INSTANCE = it }
            }

        private const val INITIAL_LOOKBACK_MS = 7L * 86_400_000L
        private const val MAX_INCREMENTAL_LOOKBACK_MS = 24L * 3_600_000L
        private const val COLLECT_OVERLAP_MS = 10L * 60_000L
        private const val OUTBOX_BATCH_SIZE = 250
        private const val PULL_PAGE_LIMIT = 500
        private const val MAX_PULL_PAGES = 20

        private const val STATE_LOCAL_DEVICE_ID = "local_device_id"
        private const val STATE_LAST_COLLECT_UTC_MS = "last_collect_utc_ms"
        private const val STATE_LAST_SYNC_UTC_MS = "last_sync_utc_ms"
        private const val STATE_SYNC_CURSOR = "sync_cursor"
        private const val STATE_BACKFILL_URL = "initial_backfill_url"

        private const val PREF_THEME = "theme"
        private const val PREF_LANGUAGE = "language"
        private const val PREF_DAY_GROUP_BY = "day_group_by"
        private const val PREF_WEEK_MODE = "week_mode"
        private const val PREF_WIDGET_DONUT_GROUP_BY = "widget_donut_group_by"
        private const val PREF_DEFAULT_FOCUS_DURATION_MIN = "default_focus_duration_min"
        private const val PREF_TRACKING_PAUSED = "tracking_paused"
        private const val PREF_SYNC_SERVER_URL = "sync_server_url"
        private const val PREF_SYNC_BEARER_TOKEN = "sync_bearer_token"

        private val LOCAL_ONLY_PREF_KEYS = setOf(
            PREF_SYNC_SERVER_URL,
            PREF_SYNC_BEARER_TOKEN,
        )

        private const val ENTITY_DEVICE = "device"
        private const val ENTITY_ACTIVITY_SEGMENT = "activity_segment"
        private const val ENTITY_CATEGORY = "category"
        private const val ENTITY_APP_OVERRIDE = "app_override"
        private const val ENTITY_FOCUS_RULE = "focus_rule"
        private const val ENTITY_PRIVACY_RULE = "privacy_rule"
        private const val ENTITY_UI_PREFERENCE = "ui_preference"
    }
}
