package com.himani.bankai.domain.agent.recommendation

import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.model.AgentFinding
import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.Recommendation
import com.himani.bankai.domain.model.RecommendationDecision
import java.time.Instant

data class RecommendationInput(
    val caseId: String,
    val documentAssessment: DocumentCompletenessOutput?,
    val identityAssessment: IdentityConsistencyOutput?,
    val riskAssessment: RiskIndicatorAssessmentResult?,
)

enum class RecommendationOverallStatus {
    READY_FOR_NEXT_STEP,
    AWAITING_INFORMATION,
    PENDING_MANUAL_REVIEW,
    ESCALATED,
}

/** Reuses the shared AgentFinding while retaining its source and recommended action. */
data class RecommendationSupportingFinding(
    val sourceAgent: AgentType,
    val finding: AgentFinding,
    val evidenceSummary: String? = null,
    val recommendedNextAction: String,
)

data class RecommendationOutput(
    val caseId: String,
    val recommendationType: RecommendationDecision,
    val overallStatus: RecommendationOverallStatus,
    val explanation: String,
    val supportingFindings: List<RecommendationSupportingFinding>,
    val requiredNextActions: List<String>,
    val reasonForRecommendation: String,
) {
    /** Creates the persisted Phase 1 model when the caller has an appropriate timestamp. */
    fun toDomainModel(generatedAt: Instant): Recommendation = Recommendation(
        decision = recommendationType,
        rationale = reasonForRecommendation,
        supportingFindingIds = supportingFindings.map { it.finding.findingId },
        generatedAt = generatedAt,
    )
}

enum class RecommendationFailureCode {
    CASE_ID_MISSING,
    AGENT_RESULTS_MISSING,
    UPSTREAM_CASE_ID_MISMATCH,
    UPSTREAM_AGENT_FAILED,
    INVALID_AGENT_OUTPUT,
}

data class RecommendationFailure(
    val caseId: String,
    val code: RecommendationFailureCode,
    val explanation: String,
    val recommendedNextAction: String,
    val missingAgents: List<AgentType> = emptyList(),
)

sealed interface RecommendationAssessmentResult {
    data class Success(val output: RecommendationOutput) : RecommendationAssessmentResult
    data class Failure(val failure: RecommendationFailure) : RecommendationAssessmentResult
}
