package dev.sqrn.android.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val name: String,
    val platform: String,
    val osVersion: String,
    val appVersion: String,
    val visibleInStats: Boolean,
    val lastSeenUtcMs: Long,
    val clockOffsetMs: Long,
    val clockUncertMs: Long,
    val createdUtcMs: Long,
)

@Entity(
    tableName = "activity_segments",
    indices = [
        Index(value = ["startUtcMs", "endUtcMs"]),
        Index(value = ["deviceId", "startUtcMs"]),
        Index(value = ["appId"]),
    ]
)
data class ActivitySegmentEntity(
    @PrimaryKey val segmentId: String,
    val deviceId: String,
    val seqNo: Long,
    val bootId: String,
    val rawStartUtcMs: Long,
    val rawEndUtcMs: Long,
    val startUtcMs: Long,
    val endUtcMs: Long,
    val durationMs: Long,
    val ianaTz: String,
    val tzOffsetMin: Int,
    val activityState: String, // "active" | "passive_media"
    val appId: String,
    val packageName: String?,
    val appName: String,
    val category: String,
    val privacyMode: String, // "visible" | "masked"
    val confidenceScore: Float,
    val sourceKind: String, // "android_usage_events" | "win32_hook"
    val updatedUtcMs: Long,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val categoryId: String,
    val name: String,
    val iconKey: String,
    val colorDark: String,
    val colorLight: String,
    val sortOrder: Int,
    val isSystem: Boolean,
    val version: Long,
    val deleted: Boolean,
    val updatedUtcMs: Long,
)

@Entity(tableName = "app_overrides")
data class AppOverrideEntity(
    @PrimaryKey val appId: String,
    val packageName: String?,
    val categoryId: String,
    val customColor: String?,
    val displayName: String?,
    val isManual: Boolean,
    val version: Long,
    val updatedUtcMs: Long,
)

@Entity(tableName = "ui_preferences")
data class UiPreferenceEntity(
    @PrimaryKey val key: String,
    val value: String,
    val version: Long,
    val updatedUtcMs: Long,
)

@Entity(tableName = "privacy_rules")
data class PrivacyRuleEntity(
    @PrimaryKey val ruleId: String,
    val name: String,
    val mode: String, // "drop" | "mask"
    val matchAppGlob: String?,
    val scheduleJson: String?,
    val enabled: Boolean,
    val version: Long,
    val deleted: Boolean,
    val updatedUtcMs: Long,
)

@Entity(tableName = "focus_rules")
data class FocusRuleEntity(
    @PrimaryKey val ruleId: String,
    val name: String,
    val enforcement: String, // "soft_nudge" | "hard_block"
    val targetKind: String,  // "app" | "category"
    val targetAppsJson: String,
    val conditionJson: String,
    val nudgeDelaySec: Int,
    val snoozeMin: Int,
    val enabled: Boolean,
    val version: Long,
    val deleted: Boolean,
    val updatedUtcMs: Long,
)

@Entity(tableName = "focus_sessions")
data class FocusSessionEntity(
    @PrimaryKey val sessionId: String,
    val profile: String,
    val startedUtcMs: Long,
    val plannedEndUtcMs: Long?,
    val endedUtcMs: Long?,
    val active: Boolean,
)

@Entity(
    tableName = "sync_outbox",
    indices = [Index(value = ["createdUtcMs"])]
)
data class SyncOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityType: String,
    val entityId: String,
    val payloadJson: String,
    val createdUtcMs: Long,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val key: String,
    val value: String,
)
