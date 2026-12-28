package com.himani.bankai.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OnboardingCaseDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(case: OnboardingCaseEntity): Long

    @Update
    suspend fun update(case: OnboardingCaseEntity): Int

    @Query("SELECT * FROM onboarding_cases WHERE caseId = :caseId LIMIT 1")
    suspend fun getById(caseId: String): OnboardingCaseEntity?

    @Query("SELECT * FROM onboarding_cases WHERE caseId = :caseId LIMIT 1")
    fun observeById(caseId: String): Flow<OnboardingCaseEntity?>

    @Query("SELECT * FROM onboarding_cases ORDER BY updatedAtEpochMillis DESC")
    fun observeAll(): Flow<List<OnboardingCaseEntity>>

    @Query("DELETE FROM onboarding_cases WHERE caseId = :caseId")
    suspend fun deleteDemoCase(caseId: String): Int
}

@Dao
interface AgentExecutionAuditDao {
    @Insert
    suspend fun insert(audit: AgentExecutionAuditEntity): Long

    @Insert
    suspend fun insertAll(audits: List<AgentExecutionAuditEntity>): List<Long>

    @Query("SELECT * FROM agent_execution_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    fun observeByCaseId(caseId: String): Flow<List<AgentExecutionAuditEntity>>

    @Query("SELECT * FROM agent_execution_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    suspend fun getByCaseId(caseId: String): List<AgentExecutionAuditEntity>
}

@Dao
interface HumanApprovalAuditDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(audit: HumanApprovalAuditEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM human_approval_audits WHERE requestId = :requestId)")
    suspend fun hasRequest(requestId: String): Boolean

    @Query("SELECT * FROM human_approval_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    fun observeByCaseId(caseId: String): Flow<List<HumanApprovalAuditEntity>>

    @Query("SELECT * FROM human_approval_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    suspend fun getByCaseId(caseId: String): List<HumanApprovalAuditEntity>
}

@Dao
interface AutonomyModeAuditDao {
    @Insert
    suspend fun insert(audit: AutonomyModeAuditEntity): Long

    @Query("SELECT * FROM autonomy_mode_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    fun observeByCaseId(caseId: String): Flow<List<AutonomyModeAuditEntity>>

    @Query("SELECT * FROM autonomy_mode_audits WHERE caseId = :caseId ORDER BY createdAtEpochMillis, recordId")
    suspend fun getByCaseId(caseId: String): List<AutonomyModeAuditEntity>
}
