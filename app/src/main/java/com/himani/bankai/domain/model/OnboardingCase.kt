package com.himani.bankai.domain.model

import java.time.Instant

/** Aggregate root for one synthetic customer onboarding review. */
data class OnboardingCase(
    val caseId: String,
    val customerProfile: CustomerProfile,
    val supportingDocuments: List<SupportingDocument>,
    val riskIndicators: List<RiskIndicator> = emptyList(),
    val agentResults: List<AgentResult> = emptyList(),
    val recommendation: Recommendation? = null,
    val autonomyMode: AutonomyMode,
    val workflowState: WorkflowState,
    val createdAt: Instant,
    val updatedAt: Instant,
)
