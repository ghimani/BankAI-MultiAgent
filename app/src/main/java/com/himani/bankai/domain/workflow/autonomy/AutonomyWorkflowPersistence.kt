package com.himani.bankai.domain.workflow.autonomy

import com.himani.bankai.domain.model.AutonomyMode
import java.time.Instant

/** Domain port for durable workflow state and audit records. */
interface AutonomyWorkflowPersistence {
    suspend fun beginWorkflow(caseId: String, mode: AutonomyMode, startedAt: Instant): Boolean
    suspend fun persistWorkflowResult(result: AutonomyWorkflowResult)
    suspend fun hasApprovalRequestBeenProcessed(requestId: String): Boolean
    suspend fun persistHumanApproval(result: AutonomyWorkflowResult): Boolean
}
