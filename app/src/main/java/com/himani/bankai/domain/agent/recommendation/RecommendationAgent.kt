package com.himani.bankai.domain.agent.recommendation

import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.risk.RiskFinding
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.agent.risk.RiskIndicatorOutput
import com.himani.bankai.domain.model.AgentFinding
import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.RecommendationDecision
import com.himani.bankai.domain.model.RiskLevel

/** Selects a safe next-step recommendation from the three synthetic agent outputs. */
class RecommendationAgent {

    fun assess(input: RecommendationInput): RecommendationAssessmentResult {
        val caseId = input.caseId.trim()
        if (caseId.isEmpty()) {
            return failure(
                caseId = input.caseId,
                code = RecommendationFailureCode.CASE_ID_MISSING,
                explanation = "The onboarding case identifier is blank.",
                action = "Provide a non-empty synthetic case identifier and retry the recommendation assessment.",
            )
        }

        val missingAgents = buildList {
            if (input.documentAssessment == null) add(AgentType.DOCUMENT_COMPLETENESS)
            if (input.identityAssessment == null) add(AgentType.IDENTITY_CONSISTENCY)
            if (input.riskAssessment == null) add(AgentType.RISK_INDICATOR)
        }
        if (missingAgents.isNotEmpty()) {
            return failure(
                caseId = caseId,
                code = RecommendationFailureCode.AGENT_RESULTS_MISSING,
                explanation = "Required agent outputs are missing: ${missingAgents.joinToString()}.",
                action = "Run the missing synthetic case agents and provide their outputs before recommending a next step.",
                missingAgents = missingAgents,
            )
        }

        val documents = checkNotNull(input.documentAssessment)
        val identity = checkNotNull(input.identityAssessment)
        if (documents.caseId.trim() != caseId) {
            return caseMismatch(caseId, documents.caseId, AgentType.DOCUMENT_COMPLETENESS)
        }
        if (identity.caseId.trim() != caseId) {
            return caseMismatch(caseId, identity.caseId, AgentType.IDENTITY_CONSISTENCY)
        }

        val riskResult = checkNotNull(input.riskAssessment)
        if (riskResult is RiskIndicatorAssessmentResult.Failure) {
            return failure(
                caseId = caseId,
                code = RecommendationFailureCode.UPSTREAM_AGENT_FAILED,
                explanation = "Risk assessment failed: ${riskResult.failure.explanation}",
                action = riskResult.failure.recommendedNextAction,
                missingAgents = listOf(AgentType.RISK_INDICATOR),
            )
        }
        val risk = (riskResult as RiskIndicatorAssessmentResult.Success).output
        if (risk.caseId.trim() != caseId) {
            return caseMismatch(caseId, risk.caseId, AgentType.RISK_INDICATOR)
        }

        validateOutput(documents, identity, risk)?.let { invalidOutputFailure ->
            return invalidOutputFailure
        }

        val supportingFindings = buildList {
            addAll(documents.toSupportingFindings())
            addAll(identity.toSupportingFindings())
            addAll(risk.toSupportingFindings())
        }
        val missingCriticalInformation = risk.findings.any { it.category == com.himani.bankai.domain.agent.risk.RiskCategory.MISSING_INFORMATION }
        val (decision, status, reason) = when {
            risk.overallRiskLevel == RiskLevel.HIGH || risk.overallRiskLevel == RiskLevel.CRITICAL -> Triple(
                RecommendationDecision.ESCALATE,
                RecommendationOverallStatus.ESCALATED,
                "The risk agent returned HIGH risk; human escalation is required and no automatic rejection is permitted.",
            )
            identity.status == IdentityConsistencyStatus.INCONSISTENT ||
                risk.overallRiskLevel == RiskLevel.MEDIUM -> Triple(
                RecommendationDecision.MANUAL_REVIEW,
                RecommendationOverallStatus.PENDING_MANUAL_REVIEW,
                "Identity inconsistencies or MEDIUM risk findings require a human reviewer to assess the evidence.",
            )
            documents.status != DocumentCompletenessStatus.COMPLETE ||
                identity.status == IdentityConsistencyStatus.INSUFFICIENT_DATA ||
                missingCriticalInformation -> Triple(
                RecommendationDecision.REQUEST_MORE_INFORMATION,
                RecommendationOverallStatus.AWAITING_INFORMATION,
                "Required documents or critical customer information are missing; request the missing items and rerun affected agents.",
            )
            else -> Triple(
                RecommendationDecision.APPROVE,
                RecommendationOverallStatus.READY_FOR_NEXT_STEP,
                "Documents are complete, identity is consistent, and the risk agent returned LOW risk with no missing critical information.",
            )
        }

        val nextActions = buildList {
            addAll(supportingFindings.map { it.recommendedNextAction })
            add(decisionAction(decision))
        }.distinct()

        return RecommendationAssessmentResult.Success(
            RecommendationOutput(
                caseId = caseId,
                recommendationType = decision,
                overallStatus = status,
                explanation = "Recommendation: ${decision.name}. ${supportingFindings.size} supporting finding(s) were considered.",
                supportingFindings = supportingFindings,
                requiredNextActions = nextActions,
                reasonForRecommendation = reason,
            ),
        )
    }

    private fun validateOutput(
        documents: DocumentCompletenessOutput,
        identity: IdentityConsistencyOutput,
        risk: RiskIndicatorOutput,
    ): RecommendationAssessmentResult.Failure? {
        val invalidReason = when {
            documents.status == DocumentCompletenessStatus.COMPLETE && documents.findings.isNotEmpty() ->
                "Document agent marked the case complete while returning findings."
            documents.status != DocumentCompletenessStatus.COMPLETE && documents.findings.isEmpty() ->
                "Document agent returned a non-complete status without supporting findings."
            identity.status == IdentityConsistencyStatus.CONSISTENT && identity.findings.isNotEmpty() ->
                "Identity agent marked the case consistent while returning findings."
            identity.status != IdentityConsistencyStatus.CONSISTENT && identity.findings.isEmpty() ->
                "Identity agent returned a non-consistent status without supporting findings."
            risk.riskScore !in 0..100 -> "Risk agent returned a score outside the supported range 0–100."
            risk.overallRiskLevel != RiskLevel.LOW && risk.findings.isEmpty() ->
                "Risk agent returned elevated risk without supporting findings."
            risk.findings.any { it.recommendedNextAction.isBlank() } ->
                "Risk agent returned a finding without a recommended next action."
            else -> null
        }
        return invalidReason?.let { reason ->
            failure(
                caseId = risk.caseId,
                code = RecommendationFailureCode.INVALID_AGENT_OUTPUT,
                explanation = reason,
                action = "Correct or rerun the inconsistent synthetic agent output before generating a recommendation.",
            )
        }
    }

    private fun DocumentCompletenessOutput.toSupportingFindings() = findings.mapIndexed { index, item ->
        RecommendationSupportingFinding(
            sourceAgent = AgentType.DOCUMENT_COMPLETENESS,
            finding = AgentFinding(
                findingId = "document:${index}:${item.code.name}",
                code = item.code.name,
                title = item.code.name.toReadableTitle(),
                description = item.description,
                severity = item.severity,
                relatedDocumentIds = listOfNotNull(item.relatedDocumentId),
            ),
            evidenceSummary = item.relatedDocumentType?.name,
            recommendedNextAction = item.recommendedNextAction,
        )
    }

    private fun IdentityConsistencyOutput.toSupportingFindings() = findings.mapIndexed { index, item ->
        RecommendationSupportingFinding(
            sourceAgent = AgentType.IDENTITY_CONSISTENCY,
            finding = AgentFinding(
                findingId = "identity:${index}:${item.code.name}:${item.field.name}",
                code = item.code.name,
                title = "${item.field.name.toReadableTitle()}: ${item.code.name.toReadableTitle()}",
                description = item.explanation,
                severity = item.severity,
                relatedDocumentIds = listOfNotNull(item.relatedDocumentId),
            ),
            evidenceSummary = listOfNotNull(
                item.profileValue?.let { "profile=$it" },
                item.documentValue?.let { "document=$it" },
            ).joinToString("; ").ifEmpty { null },
            recommendedNextAction = item.recommendedNextAction,
        )
    }

    private fun RiskIndicatorOutput.toSupportingFindings() = findings.mapIndexed { index, item ->
        item.toSupportingFinding(index)
    }

    private fun RiskFinding.toSupportingFinding(index: Int) = RecommendationSupportingFinding(
        sourceAgent = AgentType.RISK_INDICATOR,
        finding = AgentFinding(
            findingId = "risk:$index:${indicator.indicatorId}",
            code = code,
            title = code.toReadableTitle(),
            description = description,
            severity = severity.toFindingSeverity(),
            relatedDocumentIds = indicator.relatedDocumentIds,
        ),
        evidenceSummary = evidence.joinToString("; ") { "${it.field.name}=${it.value}" },
        recommendedNextAction = recommendedNextAction,
    )

    private fun RiskLevel.toFindingSeverity(): FindingSeverity = when (this) {
        RiskLevel.LOW -> FindingSeverity.LOW
        RiskLevel.MEDIUM -> FindingSeverity.MEDIUM
        RiskLevel.HIGH -> FindingSeverity.HIGH
        RiskLevel.CRITICAL -> FindingSeverity.CRITICAL
    }

    private fun String.toReadableTitle(): String = lowercase().split('_').joinToString(" ") { word ->
        word.replaceFirstChar { it.uppercase() }
    }

    private fun decisionAction(decision: RecommendationDecision): String = when (decision) {
        RecommendationDecision.APPROVE ->
            "Continue to the authorized next step; this recommendation does not execute approval or a banking transaction."
        RecommendationDecision.REQUEST_MORE_INFORMATION ->
            "Request the missing documents or customer information, then rerun the affected agents."
        RecommendationDecision.MANUAL_REVIEW, RecommendationDecision.ESCALATE_FOR_REVIEW ->
            "Route the case and supporting findings to an authorized human reviewer."
        RecommendationDecision.ESCALATE ->
            "Escalate to an authorized human reviewer; never automatically reject the customer."
        RecommendationDecision.DECLINE ->
            "A decline is not issued by this recommendation agent; route the case for authorized human handling."
    }

    private fun caseMismatch(caseId: String, outputCaseId: String, source: AgentType) = failure(
        caseId = caseId,
        code = RecommendationFailureCode.UPSTREAM_CASE_ID_MISMATCH,
        explanation = "${source.name} output belongs to case '$outputCaseId', not '$caseId'.",
        action = "Provide agent outputs for the same synthetic case and retry.",
    )

    private fun failure(
        caseId: String,
        code: RecommendationFailureCode,
        explanation: String,
        action: String,
        missingAgents: List<AgentType> = emptyList(),
    ) = RecommendationAssessmentResult.Failure(
        RecommendationFailure(
            caseId = caseId,
            code = code,
            explanation = explanation,
            recommendedNextAction = action,
            missingAgents = missingAgents,
        ),
    )
}
