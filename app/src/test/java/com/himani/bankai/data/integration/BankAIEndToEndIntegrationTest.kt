package com.himani.bankai.data.integration

import android.content.Context
import androidx.room.Room
import com.himani.bankai.data.local.BankAIDatabase
import com.himani.bankai.data.repository.RoomAgentExecutionAuditRepository
import com.himani.bankai.data.repository.RoomAutonomyWorkflowPersistence
import com.himani.bankai.data.repository.RoomHumanApprovalAuditRepository
import com.himani.bankai.data.repository.RoomOnboardingCaseRepository
import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.agent.risk.SyntheticRiskAttributes
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.RecommendationDecision
import com.himani.bankai.domain.model.SupportingDocument
import com.himani.bankai.domain.model.WorkflowState
import com.himani.bankai.domain.orchestration.AgentStep
import com.himani.bankai.domain.orchestration.OnboardingOrchestrator
import com.himani.bankai.domain.orchestration.OnboardingReviewInput
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowService
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowStatus
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalDecision
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalResponse
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalSubmissionResult
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Cross-layer integration checks using synthetic input and the real Room-backed workflow adapter. */
@RunWith(RobolectricTestRunner::class)
class BankAIEndToEndIntegrationTest {
    private lateinit var context: Context
    private lateinit var database: BankAIDatabase
    private lateinit var persistence: RoomAutonomyWorkflowPersistence
    private lateinit var service: AutonomyWorkflowService

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, BankAIDatabase::class.java)
            .allowMainThreadQueries().build()
        persistence = RoomAutonomyWorkflowPersistence(database)
        service = AutonomyWorkflowService(persistence = persistence)
    }

    @After
    fun tearDown() { database.close() }

    @Test
    fun completeClearCaseRunsAllAgentsAndPersistsRecommendationAndAudits() = runBlocking {
        val result = service.executePersisted(input("SYN-E2E-CLEAR"), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(AutonomyWorkflowStatus.READY_FOR_NEXT_STEP, result.workflowStatus)
        assertEquals(RecommendationDecision.APPROVE, result.auditRecord.originalRecommendation)
        assertEquals(listOf("DOCUMENT_COMPLETENESS", "IDENTITY_CONSISTENCY", "RISK_INDICATOR", "RECOMMENDATION"),
            result.orchestrationResult?.executionSummary?.map { it.agentName.name })
        assertEquals(4, RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao()).getByCaseId(result.caseId).size)
        assertEquals("READY_FOR_NEXT_STEP", RoomOnboardingCaseRepository(database.onboardingCaseDao()).getCaseById(result.caseId)?.workflowStatus)
    }

    @Test
    fun missingDocumentProducesRequestInformationAndKeepsFindings() = runBlocking {
        val result = service.executePersisted(input("SYN-E2E-DOC", missingAddressProof = true), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, result.auditRecord.originalRecommendation)
        assertEquals(AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION, result.workflowStatus)
        assertTrue(result.orchestrationResult?.allFindings?.any { it.sourceAgent.name == "DOCUMENT_COMPLETENESS" } == true)
    }

    @Test
    fun identityMismatchRoutesToManualReview() = runBlocking {
        val result = service.executePersisted(input("SYN-E2E-IDENTITY", evidenceName = "Synthetic Different Person"), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(RecommendationDecision.MANUAL_REVIEW, result.auditRecord.originalRecommendation)
        assertEquals(AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
        assertTrue(result.orchestrationResult?.identityAgentResult?.findings?.isNotEmpty() == true)
    }

    @Test
    fun mediumEmploymentRiskRoutesToManualReview() = runBlocking {
        val result = service.executePersisted(input("SYN-E2E-MEDIUM", occupationMismatch = true), AutonomyMode.EXCEPTION_ONLY_MODE)
        val risk = result.orchestrationResult?.riskAgentResult as com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult.Success
        assertEquals(com.himani.bankai.domain.model.RiskLevel.MEDIUM, risk.output.overallRiskLevel)
        assertEquals(RecommendationDecision.MANUAL_REVIEW, result.auditRecord.originalRecommendation)
        assertEquals(AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
    }

    @Test
    fun highSyntheticFraudAlertEscalatesWithoutRejecting() = runBlocking {
        val result = service.executePersisted(
            input("SYN-E2E-HIGH", riskAttributes = SyntheticRiskAttributes(previousSyntheticFraudAlert = true)),
            AutonomyMode.EXCEPTION_ONLY_MODE,
        )
        assertEquals(RecommendationDecision.ESCALATE, result.auditRecord.originalRecommendation)
        assertEquals(AutonomyWorkflowStatus.ESCALATED, result.workflowStatus)
    }

    @Test
    fun humanApprovalModeRecordsReviewerDecisionTimestampAndRejectsDuplicate() = runBlocking {
        val pending = service.executePersisted(input("SYN-E2E-HUMAN", mode = AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
        assertEquals(AutonomyWorkflowStatus.PENDING_HUMAN_APPROVAL, pending.workflowStatus)
        val timestamp = Instant.parse("2026-04-05T12:30:00Z")
        val response = HumanApprovalResponse(pending.caseId, HumanApprovalDecision.APPROVE, "synthetic-reviewer-e2e", "Synthetic review complete", timestamp)
        val saved = service.submitHumanDecisionPersisted(pending, response)
        assertTrue(saved is HumanApprovalSubmissionResult.Success)
        val savedResult = (saved as HumanApprovalSubmissionResult.Success).workflowResult
        assertEquals(AutonomyWorkflowStatus.APPROVED_BY_HUMAN, savedResult.workflowStatus)
        assertEquals(timestamp, savedResult.auditRecord.decisionTimestamp)
        val stored = RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao()).getByCaseId(pending.caseId).single()
        assertEquals("synthetic-reviewer-e2e", stored.reviewerId)
        assertEquals(timestamp.toEpochMilli(), stored.createdAtEpochMillis)
        val duplicate = service.submitHumanDecisionPersisted(pending, response)
        assertTrue(duplicate is HumanApprovalSubmissionResult.Failure)
        assertEquals(1, RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao()).getByCaseId(pending.caseId).size)
    }

    @Test
    fun exceptionOnlyRoutesMissingIdentityInformationToHumanAttention() = runBlocking {
        val input = input("SYN-E2E-MISSING-IDENTITY").copy(identityEvidence = null)
        val result = service.executePersisted(input, AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, result.auditRecord.originalRecommendation)
        assertEquals(AutonomyWorkflowStatus.NEEDS_MORE_INFORMATION, result.workflowStatus)
    }

    @Test
    fun failedAgentExecutionPreservesPartialResultsAndAuditRecords() = runBlocking {
        val failingOrchestrator = OnboardingOrchestrator(documentAgent = AgentStep { throw IllegalStateException("Synthetic integration failure") })
        val failingService = AutonomyWorkflowService(
            orchestrator = AgentStep { failingOrchestrator.review(it) },
            persistence = persistence,
        )
        val result = failingService.executePersisted(input("SYN-E2E-FAILED"), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
        assertTrue(result.orchestrationResult?.identityAgentResult != null)
        assertEquals(4, RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao()).getByCaseId(result.caseId).size)
        assertFalse(RoomOnboardingCaseRepository(database.onboardingCaseDao()).getCaseById(result.caseId)?.lastError.isNullOrBlank())
    }

    @Test
    fun exceptionOnlyEscalationAndAutonomyHistoryArePersistent() = runBlocking {
        val result = service.executePersisted(
            input("SYN-E2E-ESCALATE", riskAttributes = SyntheticRiskAttributes(highRiskJurisdictionFlag = true)),
            AutonomyMode.EXCEPTION_ONLY_MODE,
        )
        val history = database.autonomyModeAuditDao().getByCaseId(result.caseId)
        assertEquals(AutonomyWorkflowStatus.ESCALATED, result.workflowStatus)
        assertEquals(listOf("MODE_SELECTED", "WORKFLOW_FINISHED"), history.map { it.eventType })
        assertTrue(history.all { it.autonomyMode == AutonomyMode.EXCEPTION_ONLY_MODE.name })
    }

    @Test
    fun duplicateWorkflowCaseIsRejectedByRoomPersistence() = runBlocking {
        val first = service.executePersisted(input("SYN-E2E-DUPLICATE"), AutonomyMode.EXCEPTION_ONLY_MODE)
        val second = service.executePersisted(input("SYN-E2E-DUPLICATE"), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(AutonomyWorkflowStatus.READY_FOR_NEXT_STEP, first.workflowStatus)
        assertEquals(com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowErrorCode.DUPLICATE_CASE_SUBMISSION, second.error?.code)
        assertEquals(4, RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao()).getByCaseId(first.caseId).size)
    }

    private fun input(
        caseId: String,
        mode: AutonomyMode = AutonomyMode.EXCEPTION_ONLY_MODE,
        missingAddressProof: Boolean = false,
        evidenceName: String = "Synthetic E2E Customer",
        occupationMismatch: Boolean = false,
        riskAttributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
    ): OnboardingReviewInput {
        val createdAt = Instant.parse("2026-04-05T10:00:00Z")
        val profile = CustomerProfile(
            customerId = "synthetic-customer-$caseId",
            fullName = "Synthetic E2E Customer",
            dateOfBirth = LocalDate.of(1992, 4, 18),
            emailAddress = "demo@$caseId.bankai.test",
            phoneNumber = "+1 555 010 0192",
            residentialAddress = "18 Example Way, Sample City",
            countryCode = "US",
        )
        val types = listOf(
            DocumentType.PAN_CARD,
            DocumentType.IDENTITY_PROOF,
            DocumentType.ADDRESS_PROOF,
            DocumentType.EMPLOYMENT_PROOF,
            DocumentType.PHOTOGRAPH,
        ).filterNot { missingAddressProof && it == DocumentType.ADDRESS_PROOF }
        val documents = types.mapIndexed { index, type ->
            SupportingDocument("synthetic-$caseId-doc-$index", type, DocumentStatus.RECEIVED, createdAt, "synthetic://$caseId/document/$index")
        }
        val onboardingCase = OnboardingCase(
            caseId = caseId,
            customerProfile = profile,
            supportingDocuments = documents,
            autonomyMode = mode,
            workflowState = WorkflowState.RECEIVED,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        return OnboardingReviewInput(
            onboardingCase = onboardingCase,
            identityEvidence = IdentityEvidence(
                documentId = "synthetic-$caseId-identity",
                fullName = evidenceName,
                dateOfBirth = profile.dateOfBirth,
                residentialAddress = profile.residentialAddress,
                emailAddress = profile.emailAddress,
                phoneNumber = profile.phoneNumber,
                countryCode = profile.countryCode,
            ),
            employmentInformation = EmploymentInformation(
                declaredOccupation = "Synthetic analyst",
                employerReportedOccupation = if (occupationMismatch) "Synthetic coordinator" else "Synthetic analyst",
                declaredAnnualIncome = BigDecimal("50000"),
                employerReportedAnnualIncome = BigDecimal("50000"),
            ),
            riskAttributes = riskAttributes,
        )
    }
}
