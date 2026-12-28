package com.himani.bankai.domain.workflow.autonomy

import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.agent.risk.SyntheticRiskAttributes
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.RecommendationDecision as DomainRecommendationDecision
import com.himani.bankai.domain.model.WorkflowState
import com.himani.bankai.domain.orchestration.AgentStep
import com.himani.bankai.domain.orchestration.OnboardingOrchestrator
import com.himani.bankai.domain.orchestration.OnboardingReviewInput
import com.himani.bankai.domain.orchestration.OnboardingReviewResult
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutonomyWorkflowServiceTest {

    @Test
    fun humanApprovalModeAlwaysWaitsForHumanDecision() {
        val result = service().execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)

        assertEquals(AutonomyWorkflowStatus.PENDING_HUMAN_APPROVAL, result.workflowStatus)
        assertTrue(result.auditRecord.humanApprovalRequired)
        assertEquals(DomainRecommendationDecision.APPROVE, result.approvalRequest?.currentRecommendation)
        assertEquals(ApprovalStatus.PENDING, result.approvalRequest?.approvalStatus)
    }

    @Test
    fun humanCanApproveCaseAndAuditIsUpdated() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
        val submittedAt = Instant.parse("2026-02-03T10:15:30Z")

        val result = assertApprovalSuccess(
            service.submitHumanDecision(
                pending,
                response(HumanApprovalDecision.APPROVE, submittedAt),
            ),
        )

        assertEquals(AutonomyWorkflowStatus.APPROVED_BY_HUMAN, result.workflowStatus)
        assertEquals(HumanApprovalDecision.APPROVE, result.auditRecord.reviewerDecision)
        assertEquals(submittedAt, result.auditRecord.decisionTimestamp)
        assertEquals(ApprovalStatus.APPROVED, result.approvalRequest?.approvalStatus)
    }

    @Test
    fun humanCanRequestMoreInformation() {
        val service = service()
        val pending = service.execute(
            input(AutonomyMode.HUMAN_APPROVAL_MODE, missingDocument = true),
            AutonomyMode.HUMAN_APPROVAL_MODE,
        )

        val result = assertApprovalSuccess(
            service.submitHumanDecision(pending, response(HumanApprovalDecision.REQUEST_MORE_INFORMATION)),
        )

        assertEquals(AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION, result.workflowStatus)
        assertEquals(ApprovalStatus.MORE_INFORMATION_REQUESTED, result.approvalRequest?.approvalStatus)
    }

    @Test
    fun humanCanEscalateCase() {
        val service = service()
        val pending = service.execute(
            input(
                AutonomyMode.HUMAN_APPROVAL_MODE,
                riskAttributes = SyntheticRiskAttributes(previousSyntheticFraudAlert = true),
            ),
            AutonomyMode.HUMAN_APPROVAL_MODE,
        )

        val result = assertApprovalSuccess(
            service.submitHumanDecision(pending, response(HumanApprovalDecision.ESCALATE)),
        )

        assertEquals(AutonomyWorkflowStatus.ESCALATED, result.workflowStatus)
        assertEquals(HumanApprovalDecision.ESCALATE, result.auditRecord.reviewerDecision)
    }

    @Test
    fun exceptionOnlyWithApproveIsReadyForNextStep() {
        val result = service().execute(input(AutonomyMode.EXCEPTION_ONLY_MODE), AutonomyMode.EXCEPTION_ONLY_MODE)

        assertEquals(AutonomyWorkflowStatus.READY_FOR_NEXT_STEP, result.workflowStatus)
        assertEquals(DomainRecommendationDecision.APPROVE, result.auditRecord.originalRecommendation)
        assertTrue(!result.auditRecord.humanApprovalRequired)
        assertNull(result.approvalRequest)
    }

    @Test
    fun exceptionOnlyWithRequestMoreInformationNeedsAttention() {
        val result = service().execute(
            input(AutonomyMode.EXCEPTION_ONLY_MODE, missingDocument = true),
            AutonomyMode.EXCEPTION_ONLY_MODE,
        )

        assertEquals(AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION, result.workflowStatus)
        assertEquals(DomainRecommendationDecision.REQUEST_MORE_INFORMATION, result.auditRecord.originalRecommendation)
    }

    @Test
    fun exceptionOnlyWithManualReviewNeedsHumanReview() {
        val result = service().execute(
            input(AutonomyMode.EXCEPTION_ONLY_MODE, identityName = "Other Synthetic Name"),
            AutonomyMode.EXCEPTION_ONLY_MODE,
        )

        assertEquals(AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
        assertEquals(DomainRecommendationDecision.MANUAL_REVIEW, result.auditRecord.originalRecommendation)
    }

    @Test
    fun exceptionOnlyWithEscalateAlwaysRequiresHumanReview() {
        val result = service().execute(
            input(
                AutonomyMode.EXCEPTION_ONLY_MODE,
                riskAttributes = SyntheticRiskAttributes(highRiskJurisdictionFlag = true),
            ),
            AutonomyMode.EXCEPTION_ONLY_MODE,
        )

        assertEquals(AutonomyWorkflowStatus.ESCALATED, result.workflowStatus)
        assertEquals(DomainRecommendationDecision.ESCALATE, result.auditRecord.originalRecommendation)
    }

    @Test
    fun failedOrchestratorInExceptionOnlyModeRequiresHumanAttention() {
        val failingService = service(
            orchestrator = AgentStep { OnboardingOrchestrator().review(it).copy(workflowStatus =
                com.himani.bankai.domain.orchestration.OnboardingWorkflowStatus.FAILED
            ) },
        )

        val result = failingService.execute(input(AutonomyMode.EXCEPTION_ONLY_MODE), AutonomyMode.EXCEPTION_ONLY_MODE)

        assertEquals(AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
        assertEquals(AutonomyWorkflowErrorCode.ORCHESTRATOR_FAILED, result.error?.code)
    }

    @Test
    fun blankReviewerIdIsRejected() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)

        val result = service.submitHumanDecision(
            pending,
            response(HumanApprovalDecision.APPROVE).copy(reviewerId = "  "),
        )

        assertApprovalFailure(result, AutonomyWorkflowErrorCode.REVIEWER_ID_MISSING)
    }

    @Test
    fun mismatchedCaseIdIsRejected() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)

        val result = service.submitHumanDecision(
            pending,
            response(HumanApprovalDecision.APPROVE).copy(caseId = "synthetic-other-case"),
        )

        assertApprovalFailure(result, AutonomyWorkflowErrorCode.CASE_ID_MISMATCH)
    }

    @Test
    fun duplicateApprovalSubmissionIsRejected() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
        val response = response(HumanApprovalDecision.APPROVE)
        val first = assertApprovalSuccess(service.submitHumanDecision(pending, response))

        val second = service.submitHumanDecision(first, response)

        assertApprovalFailure(second, AutonomyWorkflowErrorCode.DUPLICATE_APPROVAL_SUBMISSION)
    }

    @Test
    fun missingRecommendationIsReportedAndCannotBeApproved() {
        val orchestratorWithoutRecommendation = AgentStep<OnboardingReviewInput, OnboardingReviewResult> { input ->
            OnboardingOrchestrator().review(input).copy(finalRecommendation = null)
        }
        val service = service(orchestratorWithoutRecommendation)

        val result = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)

        assertEquals(AutonomyWorkflowStatus.FAILED, result.workflowStatus)
        assertEquals(AutonomyWorkflowErrorCode.MISSING_RECOMMENDATION, result.error?.code)
        assertApprovalFailure(
            service.submitHumanDecision(result, response(HumanApprovalDecision.APPROVE)),
            AutonomyWorkflowErrorCode.MISSING_RECOMMENDATION,
        )
    }

    @Test
    fun invalidModeConfigurationIsRejectedWithoutRunningOrchestrator() {
        var orchestratorCalled = false
        val service = service(
            AgentStep {
                orchestratorCalled = true
                OnboardingOrchestrator().review(it)
            },
        )

        val result = service.execute(input(AutonomyMode.EXCEPTION_ONLY_MODE), null)

        assertEquals(AutonomyWorkflowStatus.FAILED, result.workflowStatus)
        assertEquals(AutonomyWorkflowErrorCode.INVALID_MODE_CONFIGURATION, result.error?.code)
        assertEquals(null, result.selectedMode)
        assertTrue(!orchestratorCalled)

        val mismatchedMode = service().execute(
            input(AutonomyMode.EXCEPTION_ONLY_MODE),
            AutonomyMode.HUMAN_APPROVAL_MODE,
        )
        assertEquals(AutonomyWorkflowErrorCode.INVALID_MODE_CONFIGURATION, mismatchedMode.error?.code)
        assertEquals(AutonomyWorkflowStatus.FAILED, mismatchedMode.workflowStatus)
    }

    @Test
    fun auditRecordCapturesModeRecommendationAndReviewerDecision() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
        val timestamp = Instant.parse("2026-02-03T10:15:30Z")

        val result = assertApprovalSuccess(
            service.submitHumanDecision(
                pending,
                response(HumanApprovalDecision.APPROVE, timestamp).copy(reviewerComments = "Synthetic review complete."),
            ),
        )

        assertEquals(AutonomyMode.HUMAN_APPROVAL_MODE, result.auditRecord.selectedMode)
        assertEquals(DomainRecommendationDecision.APPROVE, result.auditRecord.originalRecommendation)
        assertTrue(result.auditRecord.humanApprovalRequired)
        assertEquals(HumanApprovalDecision.APPROVE, result.auditRecord.reviewerDecision)
        assertEquals("Synthetic review complete.", result.auditRecord.reviewerComments)
        assertEquals(timestamp, result.auditRecord.decisionTimestamp)
        assertEquals(EXECUTION_TIME, result.auditRecord.executionTimestamp)
        assertEquals(AutonomyWorkflowStatus.APPROVED_BY_HUMAN, result.auditRecord.finalWorkflowStatus)
    }

    @Test
    fun sameInputAndModeProduceDeterministicExceptionOnlyResult() {
        val input = input(AutonomyMode.EXCEPTION_ONLY_MODE, missingDocument = true)
        val first = service().execute(input, AutonomyMode.EXCEPTION_ONLY_MODE)
        val second = service().execute(input, AutonomyMode.EXCEPTION_ONLY_MODE)

        assertEquals(first, second)
    }

    @Test
    fun missingApprovalRequestIsReported() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
            .copy(approvalRequest = null)

        assertApprovalFailure(
            service.submitHumanDecision(pending, response(HumanApprovalDecision.APPROVE)),
            AutonomyWorkflowErrorCode.APPROVAL_REQUEST_MISSING,
        )
    }

    @Test
    fun missingResponseAndInvalidDecisionAreReported() {
        val service = service()
        val pending = service.execute(input(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)

        assertApprovalFailure(
            service.submitHumanDecision(pending, null),
            AutonomyWorkflowErrorCode.APPROVAL_RESPONSE_MISSING,
        )
        assertApprovalFailure(
            service.submitHumanDecision(pending, response(decision = null)),
            AutonomyWorkflowErrorCode.INVALID_REVIEWER_DECISION,
        )
    }

    private fun assertApprovalSuccess(result: HumanApprovalSubmissionResult): AutonomyWorkflowResult {
        assertTrue("Expected approval success, got $result", result is HumanApprovalSubmissionResult.Success)
        return (result as HumanApprovalSubmissionResult.Success).workflowResult
    }

    private fun assertApprovalFailure(
        result: HumanApprovalSubmissionResult,
        expectedCode: AutonomyWorkflowErrorCode,
    ) {
        assertTrue("Expected approval failure, got $result", result is HumanApprovalSubmissionResult.Failure)
        assertEquals(expectedCode, (result as HumanApprovalSubmissionResult.Failure).error.code)
    }

    private fun service(
        orchestrator: AgentStep<OnboardingReviewInput, OnboardingReviewResult> =
            AgentStep { OnboardingOrchestrator().review(it) },
    ) = AutonomyWorkflowService(
        orchestrator = orchestrator,
        clock = Clock.fixed(EXECUTION_TIME, ZoneOffset.UTC),
    )

    private fun input(
        mode: AutonomyMode,
        missingDocument: Boolean = false,
        identityName: String = "Synthetic Reviewer",
        riskAttributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
    ): OnboardingReviewInput {
        val profile = CustomerProfile(
            customerId = "synthetic-customer-7001",
            fullName = "Synthetic Reviewer",
            dateOfBirth = LocalDate.of(1991, 7, 14),
            emailAddress = "reviewer@example.test",
            phoneNumber = "+1 555 010 7001",
            residentialAddress = "70 Demo Lane, Sample City",
            countryCode = "US",
        )
        val requiredTypes = setOf(
            DocumentType.PAN_CARD,
            DocumentType.IDENTITY_PROOF,
            DocumentType.ADDRESS_PROOF,
            DocumentType.EMPLOYMENT_PROOF,
            DocumentType.PHOTOGRAPH,
        )
        val onboardingCase = OnboardingCase(
            caseId = CASE_ID,
            customerProfile = profile,
            supportingDocuments = requiredTypes
                .filterNot { missingDocument && it == DocumentType.ADDRESS_PROOF }
                .mapIndexed { index, type ->
                    com.himani.bankai.domain.model.SupportingDocument(
                        documentId = "synthetic-document-${index + 1}",
                        documentType = type,
                        status = DocumentStatus.RECEIVED,
                        receivedAt = Instant.EPOCH,
                        syntheticReference = "synthetic://approval/document/${index + 1}",
                    )
                },
            autonomyMode = mode,
            workflowState = WorkflowState.RECEIVED,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
        return OnboardingReviewInput(
            onboardingCase = onboardingCase,
            identityEvidence = IdentityEvidence(
                documentId = "synthetic-identity-document-7001",
                fullName = identityName,
                dateOfBirth = LocalDate.of(1991, 7, 14),
                residentialAddress = "70 Demo Lane, Sample City",
                emailAddress = "reviewer@example.test",
                phoneNumber = "+1 555 010 7001",
                countryCode = "US",
            ),
            employmentInformation = EmploymentInformation(
                declaredOccupation = "Synthetic Analyst",
                employerReportedOccupation = "Synthetic Analyst",
                declaredAnnualIncome = BigDecimal("50000"),
                employerReportedAnnualIncome = BigDecimal("50000"),
            ),
            riskAttributes = riskAttributes,
        )
    }

    private fun response(
        decision: HumanApprovalDecision?,
        timestamp: Instant = Instant.parse("2026-02-03T10:15:30Z"),
    ) = HumanApprovalResponse(
        caseId = CASE_ID,
        decision = decision,
        reviewerId = "synthetic-reviewer-01",
        reviewerComments = "Synthetic reviewer note.",
        decisionTimestamp = timestamp,
    )

    private companion object {
        const val CASE_ID = "synthetic-case-7001"
        val EXECUTION_TIME: Instant = Instant.parse("2026-02-03T10:00:00Z")
    }
}
