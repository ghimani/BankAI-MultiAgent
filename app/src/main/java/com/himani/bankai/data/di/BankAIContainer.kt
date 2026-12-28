package com.himani.bankai.data.di

import android.content.Context
import com.himani.bankai.data.local.BankAIDatabase
import com.himani.bankai.data.repository.RoomAgentExecutionAuditRepository
import com.himani.bankai.data.repository.RoomAutonomyModeHistoryRepository
import com.himani.bankai.data.repository.RoomAutonomyWorkflowPersistence
import com.himani.bankai.data.repository.RoomHumanApprovalAuditRepository
import com.himani.bankai.data.repository.RoomOnboardingCaseRepository
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowService

/** Small application composition root; this project does not currently use a DI framework. */
class BankAIContainer(context: Context) {
    val database: BankAIDatabase = BankAIDatabase.create(context)
    val onboardingCases = RoomOnboardingCaseRepository(database.onboardingCaseDao())
    val agentExecutionAudits = RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao())
    val humanApprovalAudits = RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao())
    val autonomyModeHistory = RoomAutonomyModeHistoryRepository(database.autonomyModeAuditDao())
    val workflowService = AutonomyWorkflowService(
        persistence = RoomAutonomyWorkflowPersistence(database),
    )
}
