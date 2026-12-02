package dev.sqrn.android.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SqrnDao {
    // Devices
    @Query("SELECT * FROM devices ORDER BY createdUtcMs ASC")
    fun observeDevices(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices ORDER BY createdUtcMs ASC")
    suspend fun listDevices(): List<DeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("UPDATE devices SET visibleInStats = :visible WHERE deviceId = :deviceId")
    suspend fun setDeviceVisibility(deviceId: String, visible: Boolean)

    // Segments
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSegmentsIgnore(segments: List<ActivitySegmentEntity>): List<Long>

    @Query("SELECT * FROM activity_segments WHERE endUtcMs > :fromUtcMs AND startUtcMs < :toUtcMs ORDER BY startUtcMs ASC")
    suspend fun querySegmentsInRange(fromUtcMs: Long, toUtcMs: Long): List<ActivitySegmentEntity>

    @Query("SELECT COALESCE(MAX(seqNo), 0) FROM activity_segments WHERE deviceId = :deviceId")
    suspend fun maxSeqNo(deviceId: String): Long

    // Categories
    @Query("SELECT * FROM categories WHERE deleted = 0 ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE deleted = 0 ORDER BY sortOrder ASC, name ASC")
    suspend fun listCategories(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(cat: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoriesIgnore(cats: List<CategoryEntity>)

    // App Overrides
    @Query("SELECT * FROM app_overrides ORDER BY LOWER(COALESCE(displayName, appId)) ASC")
    fun observeAppOverrides(): Flow<List<AppOverrideEntity>>

    @Query("SELECT * FROM app_overrides ORDER BY LOWER(COALESCE(displayName, appId)) ASC")
    suspend fun listAppOverrides(): List<AppOverrideEntity>

    @Query("SELECT * FROM app_overrides WHERE appId = :appId LIMIT 1")
    suspend fun getAppOverride(appId: String): AppOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppOverride(override: AppOverrideEntity)

    @Query("UPDATE app_overrides SET categoryId = 'uncategorized' WHERE categoryId = :deletedCatId")
    suspend fun resetCategoryForOverrides(deletedCatId: String)

    // UI Preferences
    @Query("SELECT * FROM ui_preferences")
    fun observePreferences(): Flow<List<UiPreferenceEntity>>

    @Query("SELECT * FROM ui_preferences")
    suspend fun listPreferences(): List<UiPreferenceEntity>

    @Query("SELECT * FROM ui_preferences WHERE `key` = :key LIMIT 1")
    suspend fun getPreference(key: String): UiPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreference(pref: UiPreferenceEntity)

    // Privacy Rules
    @Query("SELECT * FROM privacy_rules WHERE deleted = 0 ORDER BY updatedUtcMs DESC")
    fun observePrivacyRules(): Flow<List<PrivacyRuleEntity>>

    @Query("SELECT * FROM privacy_rules WHERE deleted = 0 ORDER BY updatedUtcMs DESC")
    suspend fun listPrivacyRules(): List<PrivacyRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrivacyRule(rule: PrivacyRuleEntity)

    // Focus Rules
    @Query("SELECT * FROM focus_rules WHERE deleted = 0 ORDER BY updatedUtcMs DESC")
    fun observeFocusRules(): Flow<List<FocusRuleEntity>>

    @Query("SELECT * FROM focus_rules WHERE deleted = 0 ORDER BY updatedUtcMs DESC")
    suspend fun listFocusRules(): List<FocusRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFocusRule(rule: FocusRuleEntity)

    // Focus Sessions
    @Query("SELECT * FROM focus_sessions WHERE active = 1 ORDER BY startedUtcMs DESC LIMIT 1")
    fun observeActiveFocusSession(): Flow<FocusSessionEntity?>

    @Query("SELECT * FROM focus_sessions WHERE active = 1 ORDER BY startedUtcMs DESC LIMIT 1")
    suspend fun getActiveFocusSession(): FocusSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFocusSession(session: FocusSessionEntity)

    @Query("UPDATE focus_sessions SET active = 0, endedUtcMs = :endedUtcMs WHERE active = 1")
    suspend fun stopAllFocusSessions(endedUtcMs: Long)

    // Sync Outbox & State
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(item: SyncOutboxEntity)

    @Query("SELECT * FROM sync_outbox ORDER BY id ASC LIMIT :limit")
    suspend fun peekOutbox(limit: Int = 250): List<SyncOutboxEntity>

    @Query("DELETE FROM sync_outbox WHERE id IN (:ids)")
    suspend fun deleteOutbox(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM sync_outbox")
    suspend fun countOutbox(): Int

    @Query("SELECT value FROM sync_state WHERE `key` = :key LIMIT 1")
    suspend fun getSyncState(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setSyncState(state: SyncStateEntity)
}
