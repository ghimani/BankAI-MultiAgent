package com.himani.bankai.domain.orchestration

import com.himani.bankai.domain.agent.document.DocumentCompletenessAgent
import com.himani.bankai.domain.agent.document.DocumentCompletenessDocument
import com.himani.bankai.domain.agent.document.DocumentCompletenessInput
import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyAgent
import com.himani.bankai.domain.agent.identity.IdentityConsistencyInput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.recommendation.RecommendationAgent
import com.himani.bankai.domain.agent.recommendation.RecommendationAssessmentResult
import com.himani.bankai.domain.agent.recommendation.RecommendationFailure
import com.himani.bankai.domain.agent.recommendation.RecommendationFailureCode
import com.himani.bankai.domain.agent.recommendation.RecommendationInput
import com.himani.bankai.domain.agent.risk.RiskFinding
import com.himani.bankai.domain.agent.risk.RiskIndicatorAgent
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.agent.risk.RiskIndicatorInput
import com.himani.bankai.domain.model.AgentFinding
import com.himani.bankai.domain.model.AgentStatus
import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.RecommendationDecision
import com.himani.bankai.domain.model.RiskLevel

/** Executes the four domain agents in order and returns a partial-safe consolidated result. */
class OnboardingOrchestrator(
    private val documentAgent: AgentStep<DocumentCompletenessInput, DocumentCompletenessOutput> =
        AgentStep { DocumentCompletenessAgent().assess(it) },
    private val identityAgent: AgentStep<IdentityConsistencyInput, IdentityConsistencyOutput> =
        AgentStep { IdentityConsistencyAgent().assess(it) },
    private val riskAgent: AgentStep<RiskIndicatorInput, RiskIndicatorAssessmentResult> =
        AgentStep { RiskIndicatorAgent().assess(it) },
    private val recommendationAgent: AgentStep<RecommendationInput, RecommendationAssessmentResult> =
        AgentStep { RecommendationAgent().assess(it) },
) {

    fun review(input: OnboardingReviewInput): OnboardingReviewResult {
        val caseId = input.onboardingCase.caseId.trim()
        val errors = mutableListOf<OrchestrationError>()
        val records = AgentType.entries.associateWith { agentType ->
            AgentExecutionRecord(
                agentName = agentType,
                executionStatus = AgentStatus.NOT_STARTED,
                inputSummary = "Awaiting workflow input.",
            )
        }.toMutableMap()

        if (caseId.isEmpty()) {
            errors += OrchestrationError(
                code = OrchestrationErrorCode.CASE_ID_MISSING,
                agentName = null,
                message = "The onboarding case identifier is blank.",
                recommendedNextAction = "Provide a non-empty synthetic case identifier and retry the workflow.",
            )
            AgentType.entries.forEach { type ->
                records[type] = records.getValue(type).copy(
                    executionStatus = AgentStatus.SKIPPED,
                    inputSummary = "No agent input was sent because the case identifier is invalid.",
                    errorMessage = "Workflow stopped before agent execution.",
                )
            }
            return result(input, OnboardingWorkflowStatus.FAILED, records, errors)
        }

        val case = input.onboardingCase
        val submittedDocuments = case.supportingDocuments
            .filter { it.status == DocumentStatus.RECEIVED || it.status == DocumentStatus.VERIFIED }
            .map(DocumentCompletenessDocument::from)
        val documentInput = DocumentCompletenessInput(caseId, submittedDocuments)
        records[AgentType.DOCUMENT_COMPLETENESS] = runningRecord(
            AgentType.DOCUMENT_COMPLETENESS,
            "submittedDocumentCount=${submittedDocuments.size}",
        )
        val documentResult = executeAgent(
            agentType = AgentType.DOCUMENT_COMPLETENESS,
            records = records,
            errors = errors,
            inputSummary = "submittedDocumentCount=${submittedDocuments.size}",
        ) { documentAgent.execute(documentInput) }
        val documentsValid = documentResult?.let { output ->
            when {
                output.caseId.trim() != caseId -> {
                    failOutput(
                        AgentType.DOCUMENT_COMPLETENESS,
                        "Document agent returned a different case identifier.",
                        records,
                        errors,
                        OrchestrationErrorCode.CASE_ID_MISMATCH,
                    )
                    false
                }
                output.status == DocumentCompletenessStatus.COMPLETE && output.findings.isNotEmpty() -> {
                    failOutput(
                        AgentType.DOCUMENT_COMPLETENESS,
                        "Document agent marked output complete while returning findings.",
                        records,
                        errors,
                        OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                    )
                    false
                }
                output.status != DocumentCompletenessStatus.COMPLETE && output.findings.isEmpty() -> {
                    failOutput(
                        AgentType.DOCUMENT_COMPLETENESS,
                        "Document agent returned an incomplete or invalid status without findings.",
                        records,
                        errors,
                        OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                    )
                    false
                }
                else -> true
            }
        } ?: false
        if (documentResult != null && documentsValid) {
            records[AgentType.DOCUMENT_COMPLETENESS] = successRecord(
                AgentType.DOCUMENT_COMPLETENESS,
                "status=${documentResult.status}",
                documentResult.findings.size,
                "submittedDocumentCount=${submittedDocuments.size}",
            )
        }

        val identityInput = IdentityConsistencyInput(
            caseId = caseId,
            customerProfile = case.customerProfile,
            identityEvidence = input.identityEvidence,
        )
        val identityInputSummary = "customerProfileProvided=true;identityEvidenceProvided=${input.identityEvidence != null}"
        records[AgentType.IDENTITY_CONSISTENCY] = runningRecord(
            AgentType.IDENTITY_CONSISTENCY,
            identityInputSummary,
        )
        val identityResult = executeAgent(
            agentType = AgentType.IDENTITY_CONSISTENCY,
            records = records,
            errors = errors,
            inputSummary = identityInputSummary,
        ) { identityAgent.execute(identityInput) }
        val identityValid = identityResult?.let { output ->
            when {
                output.caseId.trim() != caseId -> {
                    failOutput(
                        AgentType.IDENTITY_CONSISTENCY,
                        "Identity agent returned a different case identifier.",
                        records,
                        errors,
                        OrchestrationErrorCode.CASE_ID_MISMATCH,
                    )
                    false
                }
                output.status == IdentityConsistencyStatus.CONSISTENT && output.findings.isNotEmpty() -> {
                    failOutput(
                        AgentType.IDENTITY_CONSISTENCY,
                        "Identity agent marked output consistent while returning findings.",
                        records,
                        errors,
                        OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                    )
                    false
                }
                output.status != IdentityConsistencyStatus.CONSISTENT && output.findings.isEmpty() -> {
                    failOutput(
                        AgentType.IDENTITY_CONSISTENCY,
                        "Identity agent returned a non-consistent status without findings.",
                        records,
                        errors,
                        OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                    )
                    false
                }
                else -> true
            }
        } ?: false
        if (identityResult != null && identityValid) {
            records[AgentType.IDENTITY_CONSISTENCY] = successRecord(
                AgentType.IDENTITY_CONSISTENCY,
                "status=${identityResult.status}",
                identityResult.findings.size,
                identityInputSummary,
            )
        }

        val riskInput = RiskIndicatorInput(
            caseId = caseId,
            customerProfile = case.customerProfile,
            employmentInformation = input.employmentInformation,
            riskAttributes = input.riskAttributes,
            documentAssessment = documentResult.takeIf { documentsValid },
            identityAssessment = identityResult.takeIf { identityValid },
        )
        val riskInputSummary = "employmentInformationProvided=${input.employmentInformation != null};" +
            "documentFindingsAvailable=$documentsValid;identityFindingsAvailable=$identityValid"
        records[AgentType.RISK_INDICATOR] = runningRecord(AgentType.RISK_INDICATOR, riskInputSummary)
        val riskResult = executeAgent(
            agentType = AgentType.RISK_INDICATOR,
            records = records,
            errors = errors,
            inputSummary = riskInputSummary,
        ) { riskAgent.execute(riskInput) }
        val riskValid = when (riskResult) {
            is RiskIndicatorAssessmentResult.Success -> {
                val output = riskResult.output
                when {
                    output.caseId.trim() != caseId -> {
                        failOutput(
                            AgentType.RISK_INDICATOR,
                            "Risk agent returned a different case identifier.",
                            records,
                            errors,
                            OrchestrationErrorCode.CASE_ID_MISMATCH,
                        )
                        false
                    }
                    output.riskScore !in 0..100 -> {
                        failOutput(
                            AgentType.RISK_INDICATOR,
                            "Risk agent returned a score outside 0–100.",
                            records,
                            errors,
                            OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                        )
                        false
                    }
                    output.overallRiskLevel != RiskLevel.LOW && output.findings.isEmpty() -> {
                        failOutput(
                            AgentType.RISK_INDICATOR,
                            "Risk agent returned elevated risk without findings.",
                            records,
                            errors,
                            OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                        )
                        false
                    }
                    else -> {
                        records[AgentType.RISK_INDICATOR] = successRecord(
                            AgentType.RISK_INDICATOR,
                            "riskLevel=${output.overallRiskLevel};score=${output.riskScore}",
                            output.findings.size,
                            riskInputSummary,
                        )
                        true
                    }
                }
            }
            is RiskIndicatorAssessmentResult.Failure -> {
                failOutput(
                    AgentType.RISK_INDICATOR,
                    riskResult.failure.explanation,
                    records,
                    errors,
                    OrchestrationErrorCode.AGENT_EXECUTION_FAILED,
                )
                false
            }
            null -> false
        }

        var recommendationResult: RecommendationAssessmentResult? = null
        if (documentResult != null && documentsValid && identityResult != null && identityValid &&
            riskResult != null && riskValid
        ) {
            val recommendationInput = RecommendationInput(
                caseId = caseId,
                documentAssessment = documentResult,
                identityAssessment = identityResult,
                riskAssessment = riskResult,
            )
            records[AgentType.RECOMMENDATION] = runningRecord(
                AgentType.RECOMMENDATION,
                "documentResultAvailable=true;identityResultAvailable=true;riskResultAvailable=true",
            )
            recommendationResult = executeAgent(
                agentType = AgentType.RECOMMENDATION,
                records = records,
                errors = errors,
                inputSummary = "documentResultAvailable=true;identityResultAvailable=true;riskResultAvailable=true",
            ) { recommendationAgent.execute(recommendationInput) }
            when (val result = recommendationResult) {
                is RecommendationAssessmentResult.Success -> {
                    if (result.output.caseId.trim() != caseId) {
                        recommendationResult = recommendationFailure(
                            caseId,
                            RecommendationFailureCode.UPSTREAM_CASE_ID_MISMATCH,
                            "Recommendation agent returned a different case identifier.",
                        )
                        failOutput(
                            AgentType.RECOMMENDATION,
                            "Recommendation agent returned a different case identifier.",
                            records,
                            errors,
                            OrchestrationErrorCode.CASE_ID_MISMATCH,
                        )
                    } else if (result.output.explanation.isBlank() || result.output.reasonForRecommendation.isBlank() ||
                        result.output.requiredNextActions.isEmpty() ||
                        result.output.requiredNextActions.any(String::isBlank)
                    ) {
                        recommendationResult = recommendationFailure(
                            caseId,
                            RecommendationFailureCode.UPSTREAM_AGENT_FAILED,
                            "Recommendation agent returned an incomplete output.",
                        )
                        failOutput(
                            AgentType.RECOMMENDATION,
                            "Recommendation agent returned an incomplete output.",
                            records,
                            errors,
                            OrchestrationErrorCode.INVALID_AGENT_OUTPUT,
                        )
                    } else {
                        records[AgentType.RECOMMENDATION] = successRecord(
                            AgentType.RECOMMENDATION,
                            "recommendation=${result.output.recommendationType};status=${result.output.overallStatus}",
                            result.output.supportingFindings.size,
                            "documentResultAvailable=true;identityResultAvailable=true;riskResultAvailable=true",
                        )
                    }
                }
                is RecommendationAssessmentResult.Failure -> {
                    failOutput(
                        AgentType.RECOMMENDATION,
                        result.failure.explanation,
                        records,
                        errors,
                        OrchestrationErrorCode.AGENT_EXECUTION_FAILED,
                    )
                }
                null -> {
                    recommendationResult = recommendationFailure(
                        caseId,
                        RecommendationFailureCode.UPSTREAM_AGENT_FAILED,
                        "Recommendation agent did not return an output.",
                    )
                }
            }
        } else {
            val missing = buildList {
                if (documentResult == null || !documentsValid) add(AgentType.DOCUMENT_COMPLETENESS)
                if (identityResult == null || !identityValid) add(AgentType.IDENTITY_CONSISTENCY)
                if (riskResult == null || !riskValid) add(AgentType.RISK_INDICATOR)
            }
            val message = "Recommendation was not run because required agent outputs are missing or invalid: ${missing.joinToString()}."
            recommendationResult = recommendationFailure(
                caseId,
                RecommendationFailureCode.AGENT_RESULTS_MISSING,
                message,
            )
            records[AgentType.RECOMMENDATION] = AgentExecutionRecord(
                agentName = AgentType.RECOMMENDATION,
                executionStatus = AgentStatus.SKIPPED,
                inputSummary = "Required prior agent outputs were not all available.",
                errorMessage = message,
            )
            errors += OrchestrationError(
                code = OrchestrationErrorCode.RECOMMENDATION_SKIPPED,
                agentName = AgentType.RECOMMENDATION,
                message = message,
                recommendedNextAction = "Resolve failed or invalid agents and rerun the workflow before generating a recommendation.",
            )
        }

        val recommendationOutput = (recommendationResult as? RecommendationAssessmentResult.Success)?.output
        val finalRecommendation = recommendationOutput?.recommendationType
        val workflowStatus = when {
            errors.isNotEmpty() -> OnboardingWorkflowStatus.FAILED
            finalRecommendation == RecommendationDecision.MANUAL_REVIEW ||
                finalRecommendation == RecommendationDecision.ESCALATE -> OnboardingWorkflowStatus.NEEDS_HUMAN_REVIEW
            recommendationOutput != null -> OnboardingWorkflowStatus.COMPLETED
            else -> OnboardingWorkflowStatus.FAILED
        }

        return OnboardingReviewResult(
            caseId = caseId,
            workflowStatus = workflowStatus,
            documentAgentResult = documentResult,
            identityAgentResult = identityResult,
            riskAgentResult = riskResult,
            recommendationAgentResult = recommendationResult,
            allFindings = buildConsolidatedFindings(documentResult, identityResult, riskResult),
            finalRecommendation = finalRecommendation,
            executionSummary = AgentType.entries.map(records::getValue),
            errorDetails = errors,
        )
    }

    private inline fun <Output> executeAgent(
        agentType: AgentType,
        records: MutableMap<AgentType, AgentExecutionRecord>,
        errors: MutableList<OrchestrationError>,
        inputSummary: String,
        action: () -> Output,
    ): Output? = try {
        action()
    } catch (exception: Exception) {
        val safeMessage = "Unexpected ${exception::class.simpleName ?: "agent"} exception."
        records[agentType] = AgentExecutionRecord(
            agentName = agentType,
            executionStatus = AgentStatus.FAILED,
            inputSummary = inputSummary,
            errorMessage = safeMessage,
        )
        errors += OrchestrationError(
            code = OrchestrationErrorCode.AGENT_EXECUTION_FAILED,
            agentName = agentType,
            message = safeMessage,
            recommendedNextAction = "Inspect the agent implementation and retry the synthetic case workflow.",
        )
        null
    }

    private fun failOutput(
        agentType: AgentType,
        message: String,
        records: MutableMap<AgentType, AgentExecutionRecord>,
        errors: MutableList<OrchestrationError>,
        code: OrchestrationErrorCode,
    ) {
        records[agentType] = records.getValue(agentType).copy(
            executionStatus = AgentStatus.FAILED,
            errorMessage = message,
        )
        errors += OrchestrationError(
            code = code,
            agentName = agentType,
            message = message,
            recommendedNextAction = "Correct the agent output and retry the synthetic case workflow.",
        )
    }

    private fun buildConsolidatedFindings(
        documents: DocumentCompletenessOutput?,
        identity: IdentityConsistencyOutput?,
        risk: RiskIndicatorAssessmentResult?,
    ): List<ConsolidatedFinding> = buildList {
        documents?.findings?.forEachIndexed { index, item ->
            add(
                ConsolidatedFinding(
                    sourceAgent = AgentType.DOCUMENT_COMPLETENESS,
                    finding = AgentFinding(
                        findingId = "document:$index:${item.code.name}",
                        code = item.code.name,
                        title = item.code.name.toReadableTitle(),
                        description = item.description,
                        severity = item.severity,
                        relatedDocumentIds = listOfNotNull(item.relatedDocumentId),
                    ),
                    evidenceSummary = item.relatedDocumentType?.name,
                    explanation = item.description,
                    recommendedNextAction = item.recommendedNextAction,
                ),
            )
        }
        identity?.findings?.forEachIndexed { index, item ->
            add(
                ConsolidatedFinding(
                    sourceAgent = AgentType.IDENTITY_CONSISTENCY,
                    finding = AgentFinding(
                        findingId = "identity:$index:${item.code.name}:${item.field.name}",
                        code = item.code.name,
                        title = "${item.field.name.toReadableTitle()}: ${item.code.name.toReadableTitle()}",
                        description = item.explanation,
                        severity = item.severity,
                        relatedDocumentIds = listOfNotNull(item.relatedDocumentId),
                    ),
                    evidenceSummary = "field=${item.field.name};profileValuePresent=${item.profileValue != null};" +
                        "documentValuePresent=${item.documentValue != null}",
                    explanation = item.explanation,
                    recommendedNextAction = item.recommendedNextAction,
                ),
            )
        }
        (risk as? RiskIndicatorAssessmentResult.Success)?.output?.findings?.forEachIndexed { index, item ->
            add(item.toConsolidatedFinding(index))
        }
    }

    private fun RiskFinding.toConsolidatedFinding(index: Int) = ConsolidatedFinding(
        sourceAgent = AgentType.RISK_INDICATOR,
        finding = AgentFinding(
            findingId = "risk:$index:${indicator.indicatorId}",
            code = code,
            title = code.toReadableTitle(),
            description = description,
            severity = severity.toFindingSeverity(),
            relatedDocumentIds = indicator.relatedDocumentIds,
        ),
        evidenceSummary = "fields=${evidence.joinToString(",") { it.field.name }}",
        explanation = explanation,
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

    private fun runningRecord(agentType: AgentType, summary: String) = AgentExecutionRecord(
        agentName = agentType,
        executionStatus = AgentStatus.RUNNING,
        inputSummary = summary,
    )

    private fun successRecord(agentType: AgentType, summary: String, findingCount: Int, inputSummary: String) = AgentExecutionRecord(
        agentName = agentType,
        executionStatus = AgentStatus.SUCCEEDED,
        inputSummary = inputSummary,
        outputSummary = summary,
        findingsCount = findingCount,
    )

    private fun result(
        input: OnboardingReviewInput,
        status: OnboardingWorkflowStatus,
        records: Map<AgentType, AgentExecutionRecord>,
        errors: List<OrchestrationError>,
    ) = OnboardingReviewResult(
        caseId = input.onboardingCase.caseId,
        workflowStatus = status,
        executionSummary = AgentType.entries.map(records::getValue),
        errorDetails = errors,
    )

    private fun recommendationFailure(
        caseId: String,
        code: RecommendationFailureCode,
        message: String,
    ) = RecommendationAssessmentResult.Failure(
        RecommendationFailure(
            caseId = caseId,
            code = code,
            explanation = message,
            recommendedNextAction = "Resolve the listed workflow issue and retry the recommendation step.",
        ),
    )
}
