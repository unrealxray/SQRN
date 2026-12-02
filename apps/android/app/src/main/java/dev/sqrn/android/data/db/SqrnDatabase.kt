package dev.sqrn.android.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DeviceEntity::class,
        ActivitySegmentEntity::class,
        CategoryEntity::class,
        AppOverrideEntity::class,
        UiPreferenceEntity::class,
        PrivacyRuleEntity::class,
        FocusRuleEntity::class,
        FocusSessionEntity::class,
        SyncOutboxEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class SqrnDatabase : RoomDatabase() {
    abstract fun dao(): SqrnDao

    companion object {
        @Volatile
        private var INSTANCE: SqrnDatabase? = null

        fun getInstance(context: Context): SqrnDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SqrnDatabase::class.java,
                    "sqrn_android.db",
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
