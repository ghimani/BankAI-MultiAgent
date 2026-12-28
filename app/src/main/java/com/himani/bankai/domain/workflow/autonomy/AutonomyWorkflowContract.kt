package com.himani.bankai.domain.workflow.autonomy

import com.himani.bankai.domain.orchestration.ConsolidatedFinding
import com.himani.bankai.domain.orchestration.OnboardingReviewResult
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.RecommendationDecision
import java.time.Instant

enum class AutonomyWorkflowStatus {
    PENDING_HUMAN_APPROVAL,
    READY_FOR_NEXT_STEP,
    NEEDS_MORE_INFORMATION,
    MANUAL_REVIEW_REQUIRED,
    ESCALATED,
    APPROVED_BY_HUMAN,
    FAILED,
}

enum class ApprovalStatus {
    PENDING,
    APPROVED,
    MORE_INFORMATION_REQUESTED,
    ESCALATED,
}

enum class HumanApprovalDecision {
    APPROVE,
    REQUEST_MORE_INFORMATION,
    ESCALATE,
}

data class HumanApprovalRequest(
    val requestId: String,
    val caseId: String,
    val currentRecommendation: RecommendationDecision,
    val findings: List<ConsolidatedFinding>,
    val explanation: String,
    val requiredNextActions: List<String>,
    val approvalStatus: ApprovalStatus,
)

data class HumanApprovalResponse(
    val caseId: String,
    val decision: HumanApprovalDecision?,
    val reviewerId: String,
    val reviewerComments: String? = null,
    val decisionTimestamp: Instant,
)

data class AutonomyAuditRecord(
    val caseId: String,
    val selectedMode: AutonomyMode?,
    val originalRecommendation: RecommendationDecision?,
    val humanApprovalRequired: Boolean,
    val reviewerDecision: HumanApprovalDecision? = null,
    val reviewerId: String? = null,
    val reviewerComments: String? = null,
    val executionTimestamp: Instant,
    val decisionTimestamp: Instant? = null,
    val finalWorkflowStatus: AutonomyWorkflowStatus,
)

enum class AutonomyWorkflowErrorCode {
    INVALID_MODE_CONFIGURATION,
    ORCHESTRATOR_EXCEPTION,
    ORCHESTRATOR_FAILED,
    MISSING_RECOMMENDATION,
    INVALID_RECOMMENDATION,
    APPROVAL_REQUEST_MISSING,
    APPROVAL_RESPONSE_MISSING,
    REVIEWER_ID_MISSING,
    INVALID_REVIEWER_DECISION,
    CASE_ID_MISMATCH,
    APPROVAL_NOT_ALLOWED,
    DUPLICATE_APPROVAL_SUBMISSION,
    DUPLICATE_CASE_SUBMISSION,
    PERSISTENCE_UNAVAILABLE,
    PERSISTENCE_FAILURE,
}

data class AutonomyWorkflowError(
    val code: AutonomyWorkflowErrorCode,
    val caseId: String,
    val explanation: String,
    val recommendedNextAction: String,
)

data class AutonomyWorkflowResult(
    val caseId: String,
    val selectedMode: AutonomyMode?,
    val workflowStatus: AutonomyWorkflowStatus,
    val orchestrationResult: OnboardingReviewResult?,
    val approvalRequest: HumanApprovalRequest?,
    val auditRecord: AutonomyAuditRecord,
    val error: AutonomyWorkflowError? = null,
)

sealed interface HumanApprovalSubmissionResult {
    data class Success(val workflowResult: AutonomyWorkflowResult) : HumanApprovalSubmissionResult
    data class Failure(val error: AutonomyWorkflowError) : HumanApprovalSubmissionResult
}
