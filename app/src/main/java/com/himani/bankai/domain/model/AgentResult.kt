package com.himani.bankai.domain.model

import java.time.Instant

/** Result and findings from one agent's execution for a case. */
data class AgentResult(
    val agentType: AgentType,
    val status: AgentStatus,
    val summary: String,
    val findings: List<AgentFinding> = emptyList(),
    val startedAt: Instant? = null,
    val completedAt: Instant? = null,
)
