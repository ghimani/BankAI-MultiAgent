package com.himani.bankai.domain.orchestration

import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.recommendation.RecommendationAssessmentResult
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.agent.risk.SyntheticRiskAttributes
import com.himani.bankai.domain.model.AgentFinding
import com.himani.bankai.domain.model.AgentStatus
import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.RecommendationDecision

/** Synthetic-only attributes not represented by the Phase 1 aggregate. */
data class OnboardingReviewInput(
    val onboardingCase: OnboardingCase,
    val identityEvidence: IdentityEvidence?,
    val employmentInformation: EmploymentInformation?,
    val riskAttributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
)

enum class OnboardingWorkflowStatus {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    NEEDS_HUMAN_REVIEW,
}

data class AgentExecutionRecord(
    val agentName: AgentType,
    val executionStatus: AgentStatus,
    val inputSummary: String,
    val outputSummary: String? = null,
    val findingsCount: Int = 0,
    val errorMessage: String? = null,
)

enum class OrchestrationErrorCode {
    CASE_ID_MISSING,
    INVALID_ONBOARDING_INPUT,
    AGENT_EXECUTION_FAILED,
    AGENT_OUTPUT_MISSING,
    INVALID_AGENT_OUTPUT,
    CASE_ID_MISMATCH,
    RECOMMENDATION_SKIPPED,
}

data class OrchestrationError(
    val code: OrchestrationErrorCode,
    val agentName: AgentType?,
    val message: String,
    val recommendedNextAction: String,
)

/** Consolidated projection of each source finding, retaining its source and next action. */
data class ConsolidatedFinding(
    val sourceAgent: AgentType,
    val finding: AgentFinding,
    val evidenceSummary: String? = null,
    val explanation: String,
    val recommendedNextAction: String,
)

data class OnboardingReviewResult(
    val caseId: String,
    val workflowStatus: OnboardingWorkflowStatus,
    val documentAgentResult: DocumentCompletenessOutput? = null,
    val identityAgentResult: IdentityConsistencyOutput? = null,
    val riskAgentResult: RiskIndicatorAssessmentResult? = null,
    val recommendationAgentResult: RecommendationAssessmentResult? = null,
    val allFindings: List<ConsolidatedFinding> = emptyList(),
    val finalRecommendation: RecommendationDecision? = null,
    val executionSummary: List<AgentExecutionRecord>,
    val errorDetails: List<OrchestrationError> = emptyList(),
)

/** Small synchronous seam for constructor injection and deterministic failure tests. */
fun interface AgentStep<Input, Output> {
    fun execute(input: Input): Output
}
