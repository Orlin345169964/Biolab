package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Entity(tableName = "trigger_rules")
data class TriggerRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val metricName: String,
    val operatorName: String,
    val threshold: Float,
    val cooldownSeconds: Int,
    val actionsCsv: String,
    val enabled: Boolean = true,
    val speakPhrase: String = ""
) {
    val metric: TriggerMetric
        get() = runCatching { TriggerMetric.valueOf(metricName) }.getOrDefault(TriggerMetric.SOUND_DB)

    val operator: TriggerOperator
        get() = runCatching { TriggerOperator.valueOf(operatorName) }.getOrDefault(TriggerOperator.GREATER_THAN)

    val actions: Set<TriggerAction>
        get() = actionsCsv.split(",")
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null else runCatching { TriggerAction.valueOf(trimmed) }.getOrNull()
            }
            .toSet()
}

@Entity(tableName = "trigger_events")
data class TriggerEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ruleId: Long,
    val ruleName: String,
    val metricLabel: String,
    val measuredValueText: String,
    val actionsExecuted: String,
    val aiNote: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "compact_traces")
data class CompactTraceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val durationSec: Int,
    val avgHrBpm: Int?,
    val avgBreathRpm: Int?,
    val pauseCount: Int,
    val stillnessPercent: Int,
    val tracePointsCsv: String, // 1 Hz simplified 0..100 integer envelope (no raw audio/video!)
    val timestampMs: Long = System.currentTimeMillis()
) {
    val pointsNormalized: List<Float>
        get() = tracePointsCsv.split(",")
            .mapNotNull { it.trim().toFloatOrNull()?.div(100f) }
}

@Dao
interface BioSenseDao {
    @Query("SELECT * FROM trigger_rules ORDER BY id ASC")
    fun observeRules(): Flow<List<TriggerRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: TriggerRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRules(rules: List<TriggerRuleEntity>)

    @Update
    suspend fun updateRule(rule: TriggerRuleEntity)

    @Delete
    suspend fun deleteRule(rule: TriggerRuleEntity)

    @Query("SELECT * FROM trigger_events ORDER BY timestampMs DESC LIMIT 60")
    fun observeRecentEvents(): Flow<List<TriggerEventEntity>>

    @Insert
    suspend fun insertEvent(event: TriggerEventEntity): Long

    @Query("UPDATE trigger_events SET aiNote = :note WHERE id = :eventId")
    suspend fun updateEventAiNote(eventId: Long, note: String)

    @Query("DELETE FROM trigger_events")
    suspend fun clearEvents()

    @Query("SELECT * FROM compact_traces ORDER BY timestampMs DESC LIMIT 20")
    fun observeCompactTraces(): Flow<List<CompactTraceEntity>>

    @Insert
    suspend fun insertCompactTrace(trace: CompactTraceEntity): Long

    @Delete
    suspend fun deleteCompactTrace(trace: CompactTraceEntity)
}

@Database(
    entities = [TriggerRuleEntity::class, TriggerEventEntity::class, CompactTraceEntity::class],
    version = 2,
    exportSchema = false
)
abstract class BioSenseDatabase : RoomDatabase() {
    abstract fun dao(): BioSenseDao

    companion object {
        @Volatile
        private var instance: BioSenseDatabase? = null

        fun defaultRules(): List<TriggerRuleEntity> = listOf(
            TriggerRuleEntity(
                name = "Proximity Alert",
                metricName = TriggerMetric.PROXIMITY_NEAR.name,
                operatorName = TriggerOperator.EQUALS_NEAR.name,
                threshold = 1f,
                cooldownSeconds = 5,
                actionsCsv = listOf(
                    TriggerAction.HAPTIC.name,
                    TriggerAction.FLASH_UI.name,
                    TriggerAction.SPEAK.name
                ).joinToString(","),
                enabled = true,
                speakPhrase = "Proximity sensor triggered"
            ),
            TriggerRuleEntity(
                name = "Loud Sound Spike",
                metricName = TriggerMetric.SOUND_DB.name,
                operatorName = TriggerOperator.GREATER_THAN.name,
                threshold = -18f,
                cooldownSeconds = 6,
                actionsCsv = listOf(
                    TriggerAction.HAPTIC.name,
                    TriggerAction.TONE.name,
                    TriggerAction.FLASH_UI.name
                ).joinToString(","),
                enabled = true,
                speakPhrase = "High sound level detected"
            ),
            TriggerRuleEntity(
                name = "Elevated Heart Rate",
                metricName = TriggerMetric.HEART_RATE.name,
                operatorName = TriggerOperator.GREATER_THAN.name,
                threshold = 105f,
                cooldownSeconds = 15,
                actionsCsv = listOf(
                    TriggerAction.HAPTIC.name,
                    TriggerAction.AI_ANALYZE.name
                ).joinToString(","),
                enabled = true,
                speakPhrase = "Heart rate is above threshold"
            ),
            TriggerRuleEntity(
                name = "Slow Breath Watch",
                metricName = TriggerMetric.BREATH_RATE.name,
                operatorName = TriggerOperator.LESS_THAN.name,
                threshold = 8f,
                cooldownSeconds = 18,
                actionsCsv = listOf(
                    TriggerAction.TONE.name,
                    TriggerAction.SPEAK.name
                ).joinToString(","),
                enabled = false,
                speakPhrase = "Low breathing rate detected"
            )
        )

        fun getInstance(context: Context): BioSenseDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BioSenseDatabase::class.java,
                    "biosense_lab.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            CoroutineScope(Dispatchers.IO).launch {
                                getInstance(context).dao().insertRules(defaultRules())
                            }
                        }
                    }).build().also { instance = it }
            }
        }
    }
}
