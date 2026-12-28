package com.himani.bankai.domain.model

/** A transparent, explainable risk signal produced from synthetic case data. */
data class RiskIndicator(
    val indicatorId: String,
    val code: String,
    val description: String,
    val riskLevel: RiskLevel,
    val sourceAgent: AgentType,
    val relatedDocumentIds: List<String> = emptyList(),
)
