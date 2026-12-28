package com.himani.bankai.data.repository

import androidx.room.withTransaction
import com.himani.bankai.data.local.AgentExecutionAuditEntity
import com.himani.bankai.data.local.AutonomyModeAuditEntity
import com.himani.bankai.data.local.BankAIDatabase
import com.himani.bankai.data.local.HumanApprovalAuditEntity
import com.himani.bankai.data.local.OnboardingCaseEntity
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowPersistence
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowResult
import com.himani.bankai.domain.model.AutonomyMode
import java.time.Instant

/** Adapts domain workflow events to Room entities without persisting customer or document data. */
class RoomAutonomyWorkflowPersistence(
    private val database: BankAIDatabase,
) : AutonomyWorkflowPersistence {
    private val cases = RoomOnboardingCaseRepository(database.onboardingCaseDao())
    private val agentAudits = RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao())
    private val approvals = RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao())
    private val modeHistory = RoomAutonomyModeHistoryRepository(database.autonomyModeAuditDao())

    override suspend fun beginWorkflow(caseId: String, mode: AutonomyMode, startedAt: Instant): Boolean =
        database.withTransaction {
            val now = startedAt.toEpochMilli()
            val inserted = cases.insertIfAbsent(
                OnboardingCaseEntity(
                    caseId = caseId,
                    workflowStatus = "IN_PROGRESS",
                    recommendation = null,
                    autonomyMode = mode.name,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    explanation = "Synthetic onboarding review started.",
                ),
            )
            val preparedCase = if (inserted) {
                true
            } else {
                val intake = cases.getCaseById(caseId)
                if (intake?.workflowStatus == "RECEIVED" && intake.autonomyMode == mode.name) {
                    cases.update(
                        intake.copy(
                            workflowStatus = "IN_PROGRESS",
                            updatedAtEpochMillis = now,
                            explanation = "Synthetic onboarding review started.",
                        ),
                    )
                } else {
                    false
                }
            }
            if (preparedCase) {
                modeHistory.insert(
                    AutonomyModeAuditEntity(
                        caseId = caseId,
                        autonomyMode = mode.name,
                        eventType = "MODE_SELECTED",
                        workflowStatus = "IN_PROGRESS",
                        recommendation = null,
                        humanApprovalRequired = mode == AutonomyMode.HUMAN_APPROVAL_MODE,
                        explanation = "Explicit autonomy mode selected for this synthetic workflow.",
                        createdAtEpochMillis = now,
                    ),
                )
            }
            preparedCase
        }

    override suspend fun persistWorkflowResult(result: AutonomyWorkflowResult) {
        database.withTransaction {
            val existing = cases.getCaseById(result.caseId)
                ?: error("Workflow case was not present when its result was persisted.")
            val timestamp = result.auditRecord.executionTimestamp.toEpochMilli()
            val summary = result.error?.explanation
                ?: result.orchestrationResult?.finalRecommendation?.name
                ?: "Workflow finished without a final recommendation."
            cases.update(
                existing.copy(
                    workflowStatus = result.workflowStatus.name,
                    recommendation = result.auditRecord.originalRecommendation?.name,
                    autonomyMode = result.selectedMode?.name ?: existing.autonomyMode,
                    updatedAtEpochMillis = timestamp,
                    explanation = summary,
                    lastError = result.error?.explanation,
                ),
            )
            result.orchestrationResult?.executionSummary?.let { records ->
                agentAudits.insertAll(records.map { record ->
                    AgentExecutionAuditEntity(
                        caseId = result.caseId,
                        agentName = record.agentName.name,
                        executionStatus = record.executionStatus.name,
                        inputSummary = record.inputSummary,
                        outputSummary = record.outputSummary,
                        findingsCount = record.findingsCount,
                        errorMessage = record.errorMessage,
                        createdAtEpochMillis = timestamp,
                    )
                })
            }
            result.auditRecord.selectedMode?.let { mode ->
                modeHistory.insert(
                    AutonomyModeAuditEntity(
                        caseId = result.caseId,
                        autonomyMode = mode.name,
                        eventType = "WORKFLOW_FINISHED",
                        workflowStatus = result.workflowStatus.name,
                        recommendation = result.auditRecord.originalRecommendation?.name,
                        humanApprovalRequired = result.auditRecord.humanApprovalRequired,
                        explanation = summary,
                        createdAtEpochMillis = timestamp,
                    ),
                )
            }
        }
    }

    override suspend fun hasApprovalRequestBeenProcessed(requestId: String): Boolean = approvals.hasRequest(requestId)

    override suspend fun persistHumanApproval(result: AutonomyWorkflowResult): Boolean = database.withTransaction {
        val request = result.approvalRequest ?: return@withTransaction false
        val decision = result.auditRecord.reviewerDecision ?: return@withTransaction false
        val mode = result.auditRecord.selectedMode ?: return@withTransaction false
        val timestamp = result.auditRecord.decisionTimestamp?.toEpochMilli()
            ?: result.auditRecord.executionTimestamp.toEpochMilli()
        val inserted = approvals.insertIfAbsent(
            HumanApprovalAuditEntity(
                requestId = request.requestId,
                caseId = result.caseId,
                reviewerId = result.auditRecord.reviewerId ?: "synthetic-reviewer-unavailable",
                reviewerDecision = decision.name,
                reviewerComments = result.auditRecord.reviewerComments,
                originalRecommendation = result.auditRecord.originalRecommendation?.name ?: request.currentRecommendation.name,
                approvalStatus = request.approvalStatus.name,
                workflowStatus = result.workflowStatus.name,
                explanation = "Synthetic reviewer decision recorded.",
                createdAtEpochMillis = timestamp,
            ),
        )
        if (!inserted) return@withTransaction false
        val existing = cases.getCaseById(result.caseId)
            ?: error("Workflow case was not present when approval was persisted.")
        cases.update(
            existing.copy(
                workflowStatus = result.workflowStatus.name,
                updatedAtEpochMillis = timestamp,
                explanation = "Human decision ${decision.name} recorded.",
            ),
        )
        modeHistory.insert(
            AutonomyModeAuditEntity(
                caseId = result.caseId,
                autonomyMode = mode.name,
                eventType = "HUMAN_DECISION",
                workflowStatus = result.workflowStatus.name,
                recommendation = result.auditRecord.originalRecommendation?.name,
                humanApprovalRequired = true,
                explanation = "Synthetic reviewer decision ${decision.name} recorded.",
                createdAtEpochMillis = timestamp,
            ),
        )
        true
    }
}
