package com.himani.bankai.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        OnboardingCaseEntity::class,
        AgentExecutionAuditEntity::class,
        HumanApprovalAuditEntity::class,
        AutonomyModeAuditEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class BankAIDatabase : RoomDatabase() {
    abstract fun onboardingCaseDao(): OnboardingCaseDao
    abstract fun agentExecutionAuditDao(): AgentExecutionAuditDao
    abstract fun humanApprovalAuditDao(): HumanApprovalAuditDao
    abstract fun autonomyModeAuditDao(): AutonomyModeAuditDao

    companion object {
        const val DATABASE_NAME = "bankai-local.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE onboarding_cases ADD COLUMN lastError TEXT")
            }
        }

        fun create(context: Context): BankAIDatabase =
            Room.databaseBuilder(context.applicationContext, BankAIDatabase::class.java, DATABASE_NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
