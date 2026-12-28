package com.himani.bankai.domain.model

/** An auditable observation emitted during an agent run. */
data class AgentFinding(
    val findingId: String,
    val code: String,
    val title: String,
    val description: String,
    val severity: FindingSeverity,
    val relatedDocumentIds: List<String> = emptyList(),
)
