package com.himani.bankai.domain.workflow.autonomy

import com.himani.bankai.domain.orchestration.AgentStep
import com.himani.bankai.domain.orchestration.OnboardingOrchestrator
import com.himani.bankai.domain.orchestration.OnboardingReviewInput
import com.himani.bankai.domain.orchestration.OnboardingReviewResult
import com.himani.bankai.domain.orchestration.OnboardingWorkflowStatus
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.RecommendationDecision
import java.time.Clock
import kotlinx.coroutines.CancellationException

/** Applies explicit autonomy policy to a completed or failed orchestration result. */
class AutonomyWorkflowService(
    private val orchestrator: AgentStep<OnboardingReviewInput, OnboardingReviewResult> =
        AgentStep { OnboardingOrchestrator().review(it) },
    private val clock: Clock = Clock.systemUTC(),
    private val persistence: AutonomyWorkflowPersistence? = null,
) {
    private val submittedApprovalRequests = mutableSetOf<String>()

    /** Persistent application entry point; duplicate case IDs are rejected across process restarts. */
    suspend fun executePersisted(
        input: OnboardingReviewInput,
        selectedMode: AutonomyMode?,
    ): AutonomyWorkflowResult {
        val caseId = input.onboardingCase.caseId.trim()
        val store = persistence ?: return failedResult(
            caseId, selectedMode, AutonomyWorkflowErrorCode.PERSISTENCE_UNAVAILABLE,
            "Persistent workflow storage is not configured.", "Configure the Room-backed workflow persistence adapter.",
        )
        if (selectedMode == null || selectedMode !in SUPPORTED_MODES || input.onboardingCase.autonomyMode != selectedMode) {
            return execute(input, selectedMode)
        }
        if (caseId.isEmpty()) return execute(input, selectedMode)
        try {
            if (!store.beginWorkflow(caseId, selectedMode, clock.instant())) {
                return failedResult(
                    caseId, selectedMode, AutonomyWorkflowErrorCode.DUPLICATE_CASE_SUBMISSION,
                    "A workflow record already exists for this synthetic case identifier.",
                    "Use a new demo case identifier or explicitly delete the existing demo case.",
                )
            }
            val result = execute(input, selectedMode)
            store.persistWorkflowResult(result)
            return result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (exception: Exception) {
            return failedResult(
                caseId, selectedMode, AutonomyWorkflowErrorCode.PERSISTENCE_FAILURE,
                "Persistent workflow storage failed (${exception::class.simpleName ?: "storage error"}).",
                "Inspect local storage availability; the case start record and any committed audit data are preserved.",
            )
        }
    }

    /** Persists a validated reviewer decision and uses the database unique request key for cross-process deduplication. */
    suspend fun submitHumanDecisionPersisted(
        workflowResult: AutonomyWorkflowResult?,
        response: HumanApprovalResponse?,
    ): HumanApprovalSubmissionResult {
        val store = persistence ?: return submissionFailure(
            caseId = workflowResult?.caseId ?: response?.caseId.orEmpty(),
            code = AutonomyWorkflowErrorCode.PERSISTENCE_UNAVAILABLE,
            explanation = "Persistent workflow storage is not configured.",
            action = "Configure the Room-backed workflow persistence adapter before recording approval.",
        )
        val request = workflowResult?.approvalRequest
        if (request != null) {
            try {
                if (store.hasApprovalRequestBeenProcessed(request.requestId)) {
                    return submissionFailure(
                        workflowResult.caseId, AutonomyWorkflowErrorCode.DUPLICATE_APPROVAL_SUBMISSION,
                        "A reviewer decision has already been recorded for this approval request.",
                        "Do not submit another decision for the completed approval request.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                return persistenceSubmissionFailure(workflowResult.caseId, exception)
            }
        }
        val submission = submitHumanDecision(workflowResult, response)
        if (submission !is HumanApprovalSubmissionResult.Success) return submission
        try {
            if (!store.persistHumanApproval(submission.workflowResult)) {
                submittedApprovalRequests.remove(request?.requestId)
                return submissionFailure(
                    workflowResult?.caseId.orEmpty(), AutonomyWorkflowErrorCode.DUPLICATE_APPROVAL_SUBMISSION,
                    "A reviewer decision has already been recorded for this approval request.",
                    "Do not submit another decision for the completed approval request.",
                )
            }
            return submission
        } catch (cancelled: CancellationException) {
            submittedApprovalRequests.remove(request?.requestId)
            throw cancelled
        } catch (exception: Exception) {
            submittedApprovalRequests.remove(request?.requestId)
            return persistenceSubmissionFailure(workflowResult?.caseId.orEmpty(), exception)
        }
    }

    fun execute(input: OnboardingReviewInput, selectedMode: AutonomyMode?): AutonomyWorkflowResult {
        val caseId = input.onboardingCase.caseId.trim()
        if (selectedMode == null || selectedMode !in SUPPORTED_MODES) {
            return failedResult(
                caseId = caseId,
                selectedMode = selectedMode,
                code = AutonomyWorkflowErrorCode.INVALID_MODE_CONFIGURATION,
                explanation = "An explicit supported autonomy mode is required; legacy or missing modes are not inferred.",
                action = "Select HUMAN_APPROVAL_MODE or EXCEPTION_ONLY_MODE and rerun the workflow.",
            )
        }
        if (input.onboardingCase.autonomyMode != selectedMode) {
            return failedResult(
                caseId = caseId,
                selectedMode = selectedMode,
                code = AutonomyWorkflowErrorCode.INVALID_MODE_CONFIGURATION,
                explanation = "The selected mode does not match the mode configured on the onboarding case.",
                action = "Update the case configuration explicitly and rerun; the service will not switch modes silently.",
            )
        }

        val humanApprovalMode = selectedMode == AutonomyMode.HUMAN_APPROVAL_MODE
        val orchestrationResult = try {
            orchestrator.execute(input)
        } catch (exception: Exception) {
            val safeMessage = "Orchestrator raised ${exception::class.simpleName ?: "an unexpected exception"}."
            return failedResult(
                caseId = caseId,
                selectedMode = selectedMode,
                code = AutonomyWorkflowErrorCode.ORCHESTRATOR_EXCEPTION,
                explanation = safeMessage,
                action = "Inspect the synthetic workflow error and retry after correcting the orchestrator issue.",
                humanApprovalRequired = humanApprovalMode,
            )
        }

        if (orchestrationResult.caseId.trim() != caseId) {
            return failedResult(
                caseId = caseId,
                selectedMode = selectedMode,
                code = AutonomyWorkflowErrorCode.CASE_ID_MISMATCH,
                explanation = "Orchestrator output belongs to a different case identifier.",
                action = "Provide an orchestrator result for this case and retry.",
                orchestrationResult = orchestrationResult,
                humanApprovalRequired = humanApprovalMode,
            )
        }

        if (orchestrationResult.workflowStatus == OnboardingWorkflowStatus.FAILED ||
            orchestrationResult.errorDetails.isNotEmpty()
        ) {
            val status = if (humanApprovalMode) {
                AutonomyWorkflowStatus.FAILED
            } else {
                AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED
            }
            val error = AutonomyWorkflowError(
                code = AutonomyWorkflowErrorCode.ORCHESTRATOR_FAILED,
                caseId = caseId,
                explanation = "The orchestrator reported a failed or partial workflow; no recommendation is treated as final.",
                recommendedNextAction = "Route the available partial results and errors to a human reviewer before retrying.",
            )
            return result(
                caseId = caseId,
                mode = selectedMode,
                status = status,
                orchestration = orchestrationResult,
                approvalRequest = null,
                humanApprovalRequired = humanApprovalMode,
                error = error,
            )
        }

        val recommendation = orchestrationResult.finalRecommendation
        if (recommendation == null) {
            val status = if (humanApprovalMode) AutonomyWorkflowStatus.FAILED
            else AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED
            return result(
                caseId = caseId,
                mode = selectedMode,
                status = status,
                orchestration = orchestrationResult,
                approvalRequest = null,
                humanApprovalRequired = humanApprovalMode,
                error = AutonomyWorkflowError(
                    code = AutonomyWorkflowErrorCode.MISSING_RECOMMENDATION,
                    caseId = caseId,
                    explanation = "The orchestrator completed without a final recommendation.",
                    recommendedNextAction = "Do not advance the case; inspect the agent results and rerun the workflow.",
                ),
            )
        }
        if (recommendation !in SUPPORTED_RECOMMENDATIONS) {
            return result(
                caseId = caseId,
                mode = selectedMode,
                status = if (humanApprovalMode) AutonomyWorkflowStatus.FAILED
                else AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED,
                orchestration = orchestrationResult,
                approvalRequest = null,
                humanApprovalRequired = humanApprovalMode,
                error = AutonomyWorkflowError(
                    code = AutonomyWorkflowErrorCode.INVALID_RECOMMENDATION,
                    caseId = caseId,
                    explanation = "The recommendation type is not supported by the Phase 7 workflow.",
                    recommendedNextAction = "Route the case to a human reviewer; no automatic decision was applied.",
                ),
            )
        }

        if (humanApprovalMode) {
            val recommendationOutput = (orchestrationResult.recommendationAgentResult as?
                com.himani.bankai.domain.agent.recommendation.RecommendationAssessmentResult.Success)?.output
            val request = recommendationOutput?.let {
                HumanApprovalRequest(
                    requestId = "approval:$caseId",
                    caseId = caseId,
                    currentRecommendation = recommendation,
                    findings = orchestrationResult.allFindings,
                    explanation = it.explanation,
                    requiredNextActions = it.requiredNextActions,
                    approvalStatus = ApprovalStatus.PENDING,
                )
            }
            if (request == null) {
                return result(
                    caseId = caseId,
                    mode = selectedMode,
                    status = AutonomyWorkflowStatus.FAILED,
                    orchestration = orchestrationResult,
                    approvalRequest = null,
                    humanApprovalRequired = true,
                    error = AutonomyWorkflowError(
                        code = AutonomyWorkflowErrorCode.MISSING_RECOMMENDATION,
                        caseId = caseId,
                        explanation = "A final recommendation output is required to create the approval request.",
                        recommendedNextAction = "Rerun the recommendation agent before requesting human approval.",
                    ),
                )
            }
            return result(
                caseId = caseId,
                mode = selectedMode,
                status = AutonomyWorkflowStatus.PENDING_HUMAN_APPROVAL,
                orchestration = orchestrationResult,
                approvalRequest = request,
                humanApprovalRequired = true,
            )
        }

        val status = when (recommendation) {
            RecommendationDecision.APPROVE -> AutonomyWorkflowStatus.READY_FOR_NEXT_STEP
            RecommendationDecision.REQUEST_MORE_INFORMATION -> AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION
            RecommendationDecision.MANUAL_REVIEW -> AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED
            RecommendationDecision.ESCALATE, RecommendationDecision.ESCALATE_FOR_REVIEW ->
                AutonomyWorkflowStatus.ESCALATED
            RecommendationDecision.DECLINE -> AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED
        }
        return result(
            caseId = caseId,
            mode = selectedMode,
            status = status,
            orchestration = orchestrationResult,
            approvalRequest = null,
            humanApprovalRequired = false,
            error = if (recommendation == RecommendationDecision.DECLINE) {
                AutonomyWorkflowError(
                    code = AutonomyWorkflowErrorCode.INVALID_RECOMMENDATION,
                    caseId = caseId,
                    explanation = "Automatic decline is not supported; the case is routed for human review.",
                    recommendedNextAction = "Have an authorized reviewer assess the case; no rejection was applied.",
                )
            } else null,
        )
    }

    @Synchronized
    fun submitHumanDecision(
        workflowResult: AutonomyWorkflowResult?,
        response: HumanApprovalResponse?,
    ): HumanApprovalSubmissionResult {
        if (workflowResult == null) {
            return submissionFailure(
                caseId = response?.caseId.orEmpty(),
                code = AutonomyWorkflowErrorCode.APPROVAL_REQUEST_MISSING,
                explanation = "The workflow result containing an approval request is missing.",
                action = "Provide a pending HUMAN_APPROVAL_MODE workflow result.",
            )
        }
        val caseId = workflowResult.caseId
        if (workflowResult.selectedMode != AutonomyMode.HUMAN_APPROVAL_MODE) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.APPROVAL_NOT_ALLOWED,
                explanation = "Human approval submission is available only in HUMAN_APPROVAL_MODE.",
                action = "Use the explicitly selected autonomy mode for this workflow.",
            )
        }
        if (workflowResult.error?.code == AutonomyWorkflowErrorCode.ORCHESTRATOR_FAILED ||
            workflowResult.orchestrationResult?.workflowStatus == OnboardingWorkflowStatus.FAILED
        ) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.ORCHESTRATOR_FAILED,
                explanation = "A failed orchestrator result cannot be approved.",
                action = "Resolve the agent errors and rerun the workflow before requesting approval.",
            )
        }
        if (workflowResult.orchestrationResult?.finalRecommendation == null) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.MISSING_RECOMMENDATION,
                explanation = "A recommendation is required before human approval can be submitted.",
                action = "Run the recommendation agent and create a new approval request.",
            )
        }
        val request = workflowResult.approvalRequest ?: return submissionFailure(
            caseId = caseId,
            code = AutonomyWorkflowErrorCode.APPROVAL_REQUEST_MISSING,
            explanation = "This workflow result does not contain a pending human approval request.",
            action = "Run a successful HUMAN_APPROVAL_MODE workflow before submitting a reviewer decision.",
        )
        if (submittedApprovalRequests.contains(request.requestId)) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.DUPLICATE_APPROVAL_SUBMISSION,
                explanation = "A reviewer decision has already been recorded for this approval request.",
                action = "Do not submit another decision for the completed approval request.",
            )
        }
        if (request.caseId != caseId || (response != null && response.caseId.trim() != caseId)) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.CASE_ID_MISMATCH,
                explanation = "Approval request, workflow, and reviewer response must refer to the same case.",
                action = "Submit a reviewer response with the approval request's exact synthetic case identifier.",
            )
        }
        if (request.approvalStatus != ApprovalStatus.PENDING ||
            workflowResult.workflowStatus != AutonomyWorkflowStatus.PENDING_HUMAN_APPROVAL
        ) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.APPROVAL_NOT_ALLOWED,
                explanation = "The approval request is no longer pending.",
                action = "Create a new workflow run if another reviewer decision is required.",
            )
        }
        if (response == null) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.APPROVAL_RESPONSE_MISSING,
                explanation = "The human reviewer response is missing.",
                action = "Provide the reviewer's typed decision and synthetic reviewer identifier.",
            )
        }
        val reviewerId = response.reviewerId.trim()
        if (reviewerId.isEmpty()) {
            return submissionFailure(
                caseId = caseId,
                code = AutonomyWorkflowErrorCode.REVIEWER_ID_MISSING,
                explanation = "The synthetic reviewer identifier is blank.",
                action = "Provide a non-empty synthetic reviewer identifier.",
            )
        }
        val decision = response.decision ?: return submissionFailure(
            caseId = caseId,
            code = AutonomyWorkflowErrorCode.INVALID_REVIEWER_DECISION,
            explanation = "The reviewer decision is missing or invalid.",
            action = "Choose APPROVE, REQUEST_MORE_INFORMATION, or ESCALATE.",
        )

        val status = when (decision) {
            HumanApprovalDecision.APPROVE -> AutonomyWorkflowStatus.APPROVED_BY_HUMAN
            HumanApprovalDecision.REQUEST_MORE_INFORMATION -> AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION
            HumanApprovalDecision.ESCALATE -> AutonomyWorkflowStatus.ESCALATED
        }
        val approvalStatus = when (decision) {
            HumanApprovalDecision.APPROVE -> ApprovalStatus.APPROVED
            HumanApprovalDecision.REQUEST_MORE_INFORMATION -> ApprovalStatus.MORE_INFORMATION_REQUESTED
            HumanApprovalDecision.ESCALATE -> ApprovalStatus.ESCALATED
        }
        submittedApprovalRequests += request.requestId
        val updatedRequest = request.copy(approvalStatus = approvalStatus)
        val updatedResult = workflowResult.copy(
            workflowStatus = status,
            approvalRequest = updatedRequest,
            auditRecord = workflowResult.auditRecord.copy(
                humanApprovalRequired = true,
                reviewerDecision = decision,
                reviewerId = reviewerId,
                reviewerComments = response.reviewerComments?.trim()?.takeIf(String::isNotEmpty),
                decisionTimestamp = response.decisionTimestamp,
                finalWorkflowStatus = status,
            ),
        )
        return HumanApprovalSubmissionResult.Success(updatedResult)
    }

    private fun result(
        caseId: String,
        mode: AutonomyMode,
        status: AutonomyWorkflowStatus,
        orchestration: OnboardingReviewResult,
        approvalRequest: HumanApprovalRequest?,
        humanApprovalRequired: Boolean,
        error: AutonomyWorkflowError? = null,
    ) = AutonomyWorkflowResult(
        caseId = caseId,
        selectedMode = mode,
        workflowStatus = status,
        orchestrationResult = orchestration,
        approvalRequest = approvalRequest,
        auditRecord = AutonomyAuditRecord(
            caseId = caseId,
            selectedMode = mode,
            originalRecommendation = orchestration.finalRecommendation,
            humanApprovalRequired = humanApprovalRequired,
            executionTimestamp = clock.instant(),
            finalWorkflowStatus = status,
        ),
        error = error,
    )

    private fun failedResult(
        caseId: String,
        selectedMode: AutonomyMode?,
        code: AutonomyWorkflowErrorCode,
        explanation: String,
        action: String,
        orchestrationResult: OnboardingReviewResult? = null,
        humanApprovalRequired: Boolean = false,
    ) = AutonomyWorkflowResult(
        caseId = caseId,
        selectedMode = selectedMode,
        workflowStatus = AutonomyWorkflowStatus.FAILED,
        orchestrationResult = orchestrationResult,
        approvalRequest = null,
        auditRecord = AutonomyAuditRecord(
            caseId = caseId,
            selectedMode = selectedMode,
            originalRecommendation = orchestrationResult?.finalRecommendation,
            humanApprovalRequired = humanApprovalRequired,
            executionTimestamp = clock.instant(),
            finalWorkflowStatus = AutonomyWorkflowStatus.FAILED,
        ),
        error = AutonomyWorkflowError(code, caseId, explanation, action),
    )

    private fun submissionFailure(
        caseId: String,
        code: AutonomyWorkflowErrorCode,
        explanation: String,
        action: String,
    ) = HumanApprovalSubmissionResult.Failure(
        AutonomyWorkflowError(code, caseId, explanation, action),
    )

    private fun persistenceSubmissionFailure(caseId: String, exception: Exception) = submissionFailure(
        caseId,
        AutonomyWorkflowErrorCode.PERSISTENCE_FAILURE,
        "Persistent approval storage failed (${exception::class.simpleName ?: "storage error"}).",
        "Check local storage availability and retry the reviewer submission.",
    )

    private companion object {
        val SUPPORTED_MODES = setOf(AutonomyMode.HUMAN_APPROVAL_MODE, AutonomyMode.EXCEPTION_ONLY_MODE)
        val SUPPORTED_RECOMMENDATIONS = setOf(
            RecommendationDecision.APPROVE,
            RecommendationDecision.REQUEST_MORE_INFORMATION,
            RecommendationDecision.MANUAL_REVIEW,
            RecommendationDecision.ESCALATE,
        )
    }
}
