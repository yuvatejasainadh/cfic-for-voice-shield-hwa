package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.entities.AnalysisEntity
import com.example.data.local.entities.CallChunkEntity
import com.example.data.local.entities.CallSessionEntity

@Database(
    entities = [AnalysisEntity::class, CallSessionEntity::class, CallChunkEntity::class],
    version = 7,
    exportSchema = false
)
abstract class VoiceShieldDatabase : RoomDatabase() {
    abstract fun callAnalysisDao(): CallAnalysisDao
    abstract fun callSessionDao(): CallSessionDao
    abstract fun callChunkDao(): CallChunkDao

    companion object {
        @Volatile
        private var INSTANCE: VoiceShieldDatabase? = null

        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                // Ensure all latest columns exist in analysis_history
                val analysisColumns = getColumnNames(db, "analysis_history")
                val analysisUpdates = mapOf(
                    "status" to "TEXT NOT NULL DEFAULT 'COMPLETED'",
                    "classification" to "TEXT NOT NULL DEFAULT ''",
                    "confidence" to "REAL NOT NULL DEFAULT 0.0",
                    "aiProbability" to "REAL",
                    "segmentsAnalyzed" to "INTEGER NOT NULL DEFAULT 1",
                    "processingTimeMs" to "INTEGER NOT NULL DEFAULT 0",
                    "detectorVersion" to "TEXT NOT NULL DEFAULT ''",
                    "reasonsJson" to "TEXT NOT NULL DEFAULT '[]'",
                    "createdAt" to "TEXT NOT NULL DEFAULT ''",
                    "endedAt" to "INTEGER",
                    "lastUpdatedAt" to "INTEGER NOT NULL DEFAULT 0"
                )
                for ((column, type) in analysisUpdates) {
                    if (!analysisColumns.contains(column)) {
                        db.execSQL("ALTER TABLE analysis_history ADD COLUMN $column $type")
                    }
                }

                // Ensure all latest columns exist in call_sessions
                val sessionColumns = getColumnNames(db, "call_sessions")
                if (!sessionColumns.contains("lastSequenceNumber")) {
                    db.execSQL("ALTER TABLE call_sessions ADD COLUMN lastSequenceNumber INTEGER NOT NULL DEFAULT -1")
                }
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                // Add new columns to call_sessions
                // Use a safe approach for ALTER TABLE as SQLite doesn't support IF NOT EXISTS for columns
                
                val callSessionsColumns = getColumnNames(db, "call_sessions")
                if (!callSessionsColumns.contains("recordingFormat")) {
                    db.execSQL("ALTER TABLE call_sessions ADD COLUMN recordingFormat TEXT")
                }
                if (!callSessionsColumns.contains("lastProcessedFileSize")) {
                    db.execSQL("ALTER TABLE call_sessions ADD COLUMN lastProcessedFileSize INTEGER NOT NULL DEFAULT 0")
                }
                if (!callSessionsColumns.contains("lastProcessedTimeUs")) {
                    db.execSQL("ALTER TABLE call_sessions ADD COLUMN lastProcessedTimeUs INTEGER NOT NULL DEFAULT 0")
                }
                if (!callSessionsColumns.contains("lastUploadedSequence")) {
                    db.execSQL("ALTER TABLE call_sessions ADD COLUMN lastUploadedSequence INTEGER NOT NULL DEFAULT -1")
                }

                // Add missing columns to analysis_history
                val analysisColumns = getColumnNames(db, "analysis_history")
                val columnsToAdd = mapOf(
                    "detectedLanguage" to "TEXT",
                    "detectedLanguageCode" to "TEXT",
                    "languageProbability" to "REAL",
                    "fullTranscript" to "TEXT",
                    "speakerCount" to "INTEGER NOT NULL DEFAULT 0",
                    "speakerListJson" to "TEXT NOT NULL DEFAULT '[]'",
                    "speakerTimelineJson" to "TEXT NOT NULL DEFAULT '[]'",
                    "providerUsed" to "TEXT",
                    "providerModel" to "TEXT",
                    "providerFallbackUsed" to "INTEGER NOT NULL DEFAULT 0",
                    "transcriptionQualityStatus" to "TEXT",
                    "transcriptionQualityReasonsJson" to "TEXT NOT NULL DEFAULT '[]'"
                )

                for ((column, type) in columnsToAdd) {
                    if (!analysisColumns.contains(column)) {
                        db.execSQL("ALTER TABLE analysis_history ADD COLUMN $column $type")
                    }
                }
                
                // Ensure call_chunks table exists
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `call_chunks` (
                        `idempotencyKey` TEXT NOT NULL, 
                        `sessionId` TEXT NOT NULL, 
                        `sequenceNumber` INTEGER NOT NULL, 
                        `startMs` INTEGER NOT NULL, 
                        `endMs` INTEGER NOT NULL, 
                        `uploadStatus` TEXT NOT NULL, 
                        `riskState` TEXT, 
                        `score` INTEGER NOT NULL, 
                        `createdAt` INTEGER NOT NULL, 
                        PRIMARY KEY(`idempotencyKey`), 
                        FOREIGN KEY(`sessionId`) REFERENCES `call_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE 
                    )
                """)
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_chunks_sessionId` ON `call_chunks` (`sessionId`)")
            }
        }

        fun getDatabase(context: Context): VoiceShieldDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    VoiceShieldDatabase::class.java,
                    "voiceshield_database"
                )
                    .addMigrations(MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun getInstance(context: Context): VoiceShieldDatabase = getDatabase(context)

        private fun getColumnNames(db: androidx.sqlite.db.SupportSQLiteDatabase, tableName: String): Set<String> {
            val columns = mutableSetOf<String>()
            val cursor = db.query("PRAGMA table_info($tableName)")
            while (cursor.moveToNext()) {
                val nameIndex = cursor.getColumnIndex("name")
                if (nameIndex != -1) {
                    columns.add(cursor.getString(nameIndex))
                }
            }
            cursor.close()
            return columns
        }
    }
}
