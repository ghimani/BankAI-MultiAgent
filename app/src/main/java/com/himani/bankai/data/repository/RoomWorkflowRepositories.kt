package com.himani.bankai.data.repository

import com.himani.bankai.data.local.AgentExecutionAuditDao
import com.himani.bankai.data.local.AgentExecutionAuditEntity
import com.himani.bankai.data.local.AutonomyModeAuditDao
import com.himani.bankai.data.local.AutonomyModeAuditEntity
import com.himani.bankai.data.local.HumanApprovalAuditDao
import com.himani.bankai.data.local.HumanApprovalAuditEntity
import com.himani.bankai.data.local.OnboardingCaseDao
import com.himani.bankai.data.local.OnboardingCaseEntity
import kotlinx.coroutines.flow.Flow

class RoomOnboardingCaseRepository(private val dao: OnboardingCaseDao) : OnboardingCaseRepository {
    override suspend fun insertIfAbsent(case: OnboardingCaseEntity): Boolean = dao.insertIfAbsent(case) != -1L
    override suspend fun update(case: OnboardingCaseEntity): Boolean = dao.update(case) > 0
    override suspend fun getCaseById(caseId: String): OnboardingCaseEntity? = dao.getById(caseId)
    override fun observeCaseById(caseId: String): Flow<OnboardingCaseEntity?> = dao.observeById(caseId)
    override fun observeAllCases(): Flow<List<OnboardingCaseEntity>> = dao.observeAll()
    override suspend fun deleteDemoCase(caseId: String): Boolean = dao.deleteDemoCase(caseId) > 0
}

class RoomAgentExecutionAuditRepository(private val dao: AgentExecutionAuditDao) : AgentExecutionAuditRepository {
    override suspend fun insert(audit: AgentExecutionAuditEntity): Long = dao.insert(audit)
    override suspend fun insertAll(audits: List<AgentExecutionAuditEntity>): List<Long> = dao.insertAll(audits)
    override suspend fun getByCaseId(caseId: String): List<AgentExecutionAuditEntity> = dao.getByCaseId(caseId)
    override fun observeByCaseId(caseId: String): Flow<List<AgentExecutionAuditEntity>> = dao.observeByCaseId(caseId)
}

class RoomHumanApprovalAuditRepository(private val dao: HumanApprovalAuditDao) : HumanApprovalAuditRepository {
    override suspend fun insertIfAbsent(audit: HumanApprovalAuditEntity): Boolean =
        dao.insertIfAbsent(audit) != -1L

    override suspend fun hasRequest(requestId: String): Boolean = dao.hasRequest(requestId)
    override suspend fun getByCaseId(caseId: String): List<HumanApprovalAuditEntity> = dao.getByCaseId(caseId)
    override fun observeByCaseId(caseId: String): Flow<List<HumanApprovalAuditEntity>> = dao.observeByCaseId(caseId)
}

class RoomAutonomyModeHistoryRepository(private val dao: AutonomyModeAuditDao) : AutonomyModeHistoryRepository {
    override suspend fun insert(audit: AutonomyModeAuditEntity): Long = dao.insert(audit)
    override suspend fun getByCaseId(caseId: String): List<AutonomyModeAuditEntity> = dao.getByCaseId(caseId)
    override fun observeByCaseId(caseId: String): Flow<List<AutonomyModeAuditEntity>> = dao.observeByCaseId(caseId)
}
