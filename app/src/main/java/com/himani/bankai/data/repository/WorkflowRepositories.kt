package com.himani.bankai.data.repository

import com.himani.bankai.data.local.AgentExecutionAuditEntity
import com.himani.bankai.data.local.AutonomyModeAuditEntity
import com.himani.bankai.data.local.HumanApprovalAuditEntity
import com.himani.bankai.data.local.OnboardingCaseEntity
import kotlinx.coroutines.flow.Flow

interface OnboardingCaseRepository {
    suspend fun insertIfAbsent(case: OnboardingCaseEntity): Boolean
    suspend fun update(case: OnboardingCaseEntity): Boolean
    suspend fun getCaseById(caseId: String): OnboardingCaseEntity?
    fun observeCaseById(caseId: String): Flow<OnboardingCaseEntity?>
    fun observeAllCases(): Flow<List<OnboardingCaseEntity>>
    suspend fun deleteDemoCase(caseId: String): Boolean
}

interface AgentExecutionAuditRepository {
    suspend fun insert(audit: AgentExecutionAuditEntity): Long
    suspend fun insertAll(audits: List<AgentExecutionAuditEntity>): List<Long>
    suspend fun getByCaseId(caseId: String): List<AgentExecutionAuditEntity>
    fun observeByCaseId(caseId: String): Flow<List<AgentExecutionAuditEntity>>
}

interface HumanApprovalAuditRepository {
    suspend fun insertIfAbsent(audit: HumanApprovalAuditEntity): Boolean
    suspend fun hasRequest(requestId: String): Boolean
    suspend fun getByCaseId(caseId: String): List<HumanApprovalAuditEntity>
    fun observeByCaseId(caseId: String): Flow<List<HumanApprovalAuditEntity>>
}

interface AutonomyModeHistoryRepository {
    suspend fun insert(audit: AutonomyModeAuditEntity): Long
    suspend fun getByCaseId(caseId: String): List<AutonomyModeAuditEntity>
    fun observeByCaseId(caseId: String): Flow<List<AutonomyModeAuditEntity>>
}
