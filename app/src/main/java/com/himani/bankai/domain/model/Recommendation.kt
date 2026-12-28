package com.himani.bankai.domain.model

import java.time.Instant

/** Proposed case outcome. A recommendation is not itself a human approval. */
data class Recommendation(
    val decision: RecommendationDecision,
    val rationale: String,
    val supportingFindingIds: List<String> = emptyList(),
    val generatedAt: Instant,
)
