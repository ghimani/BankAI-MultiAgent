package com.himani.bankai.domain.orchestration

import com.himani.bankai.domain.agent.document.DocumentCompletenessAgent
import com.himani.bankai.domain.agent.document.DocumentCompletenessInput
import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyAgent
import com.himani.bankai.domain.agent.identity.IdentityConsistencyInput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.recommendation.RecommendationAssessmentResult
import com.himani.bankai.domain.agent.recommendation.RecommendationFailure
import com.himani.bankai.domain.agent.recommendation.RecommendationFailureCode
import com.himani.bankai.domain.agent.recommendation.RecommendationInput
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.agent.risk.RiskAssessmentFailure
import com.himani.bankai.domain.agent.risk.RiskAssessmentFailureCode
import com.himani.bankai.domain.agent.risk.RiskIndicatorAgent
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.agent.risk.RiskIndicatorInput
import com.himani.bankai.domain.agent.risk.SyntheticRiskAttributes
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.RecommendationDecision
import com.himani.bankai.domain.model.RiskLevel
import com.himani.bankai.domain.model.WorkflowState
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingOrchestratorTest {

    @Test
    fun successfulExecution_runsAllFourAgentsAndCompletes() {
        val result = OnboardingOrchestrator().review(validInput())

        assertEquals(OnboardingWorkflowStatus.COMPLETED, result.workflowStatus)
        assertTrue(result.documentAgentResult != null)
        assertTrue(result.identityAgentResult != null)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Success)
        assertTrue(result.recommendationAgentResult is RecommendationAssessmentResult.Success)
        assertEquals(4, result.executionSummary.size)
        assertTrue(result.executionSummary.all { it.executionStatus.name == "SUCCEEDED" })
    }

    @Test
    fun agentsExecuteInRequiredOrder() {
        val order = mutableListOf<String>()
        val actualDocument = DocumentCompletenessAgent()
        val actualIdentity = IdentityConsistencyAgent()
        val actualRisk = RiskIndicatorAgent()
        val actual = OnboardingOrchestrator(
            documentAgent = AgentStep { input ->
                order += "document"
                actualDocument.assess(input)
            },
            identityAgent = AgentStep { input ->
                order += "identity"
                actualIdentity.assess(input)
            },
            riskAgent = AgentStep { input ->
                order += "risk"
                actualRisk.assess(input)
            },
            recommendationAgent = AgentStep { input ->
                order += "recommendation"
                com.himani.bankai.domain.agent.recommendation.RecommendationAgent().assess(input)
            },
        )

        actual.review(validInput())

        assertEquals(listOf("document", "identity", "risk", "recommendation"), order)
    }

    @Test
    fun sameCaseIdIsPassedToEveryAgent() {
        val caseIds = mutableListOf<String>()
        val document = DocumentCompletenessAgent()
        val identity = IdentityConsistencyAgent()
        val risk = RiskIndicatorAgent()
        val recommendation = com.himani.bankai.domain.agent.recommendation.RecommendationAgent()
        val orchestrator = OnboardingOrchestrator(
            documentAgent = AgentStep { input ->
                caseIds += input.caseId
                document.assess(input)
            },
            identityAgent = AgentStep { input ->
                caseIds += input.caseId
                identity.assess(input)
            },
            riskAgent = AgentStep { input ->
                caseIds += input.caseId
                risk.assess(input)
            },
            recommendationAgent = AgentStep { input ->
                caseIds += input.caseId
                recommendation.assess(input)
            },
        )

        orchestrator.review(validInput())

        assertEquals(listOf(CASE_ID, CASE_ID, CASE_ID, CASE_ID), caseIds)
    }

    @Test
    fun clearCaseProducesFinalApproveRecommendation() {
        val result = OnboardingOrchestrator().review(validInput())

        assertEquals(RecommendationDecision.APPROVE, result.finalRecommendation)
        assertTrue(result.allFindings.isEmpty())
    }

    @Test
    fun missingDocumentProducesRequestMoreInformation() {
        val result = OnboardingOrchestrator().review(validInput(missingDocumentType = DocumentType.ADDRESS_PROOF))

        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, result.finalRecommendation)
        assertTrue(result.allFindings.any { it.sourceAgent.name == "DOCUMENT_COMPLETENESS" })
    }

    @Test
    fun identityMismatchProducesManualReview() {
        val result = OnboardingOrchestrator().review(
            validInput(identityEvidenceName = "Different Synthetic Name"),
        )

        assertEquals(RecommendationDecision.MANUAL_REVIEW, result.finalRecommendation)
        assertEquals(OnboardingWorkflowStatus.NEEDS_HUMAN_REVIEW, result.workflowStatus)
    }

    @Test
    fun highRiskFlagProducesEscalation() {
        val result = OnboardingOrchestrator().review(
            validInput(riskAttributes = SyntheticRiskAttributes(previousSyntheticFraudAlert = true)),
        )

        assertEquals(RecommendationDecision.ESCALATE, result.finalRecommendation)
        assertEquals(OnboardingWorkflowStatus.NEEDS_HUMAN_REVIEW, result.workflowStatus)
    }

    @Test
    fun documentAgentExceptionIsReportedAndDownstreamResultsArePreserved() {
        val orchestrator = OnboardingOrchestrator(
            documentAgent = AgentStep { throw IllegalStateException("synthetic failure text") },
        )

        val result = orchestrator.review(validInput())

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertNull(result.documentAgentResult)
        assertTrue(result.identityAgentResult != null)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Success)
        assertTrue(result.recommendationAgentResult is RecommendationAssessmentResult.Failure)
        assertEquals("FAILED", result.executionSummary.first().executionStatus.name)
        assertEquals("SKIPPED", result.executionSummary.last().executionStatus.name)
        assertTrue(result.errorDetails.any { it.agentName == com.himani.bankai.domain.model.AgentType.DOCUMENT_COMPLETENESS })
        assertFalse(result.errorDetails.any { it.message.contains("synthetic failure text") })
    }

    @Test
    fun identityAgentExceptionPreservesDocumentAndRiskResults() {
        val result = OnboardingOrchestrator(
            identityAgent = AgentStep { throw IllegalArgumentException("unexpected test exception") },
        ).review(validInput())

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertTrue(result.documentAgentResult != null)
        assertNull(result.identityAgentResult)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Success)
        assertTrue(result.recommendationAgentResult is RecommendationAssessmentResult.Failure)
    }

    @Test
    fun riskAgentFailurePreventsRecommendationButPreservesPriorResults() {
        val result = OnboardingOrchestrator(
            riskAgent = AgentStep {
                RiskIndicatorAssessmentResult.Failure(
                    RiskAssessmentFailure(
                        caseId = it.caseId,
                        code = RiskAssessmentFailureCode.INVALID_EMPLOYMENT_DATA,
                        explanation = "Synthetic employment input is invalid.",
                        recommendedNextAction = "Correct synthetic employment input.",
                    ),
                )
            },
        ).review(validInput())

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertTrue(result.documentAgentResult != null)
        assertTrue(result.identityAgentResult != null)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Failure)
        assertTrue(result.recommendationAgentResult is RecommendationAssessmentResult.Failure)
    }

    @Test
    fun recommendationAgentFailureIsPreservedAsStructuredError() {
        val result = OnboardingOrchestrator(
            recommendationAgent = AgentStep {
                RecommendationAssessmentResult.Failure(
                    RecommendationFailure(
                        caseId = it.caseId,
                        code = RecommendationFailureCode.INVALID_AGENT_OUTPUT,
                        explanation = "Synthetic recommendation output was invalid.",
                        recommendedNextAction = "Retry recommendation after correcting output.",
                    ),
                )
            },
        ).review(validInput())

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertTrue(result.documentAgentResult != null)
        assertTrue(result.identityAgentResult != null)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Success)
        assertTrue(result.recommendationAgentResult is RecommendationAssessmentResult.Failure)
        assertTrue(result.errorDetails.any { it.agentName?.name == "RECOMMENDATION" })
    }

    @Test
    fun blankCaseIdSkipsAllAgentsAndReturnsStructuredError() {
        val result = OnboardingOrchestrator().review(validInput(caseId = " "))

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertEquals(OrchestrationErrorCode.CASE_ID_MISSING, result.errorDetails.single().code)
        assertTrue(result.executionSummary.all { it.executionStatus.name == "SKIPPED" })
        assertNull(result.finalRecommendation)
    }

    @Test
    fun inconsistentAgentCaseIdPreventsRecommendation() {
        val actualIdentity = IdentityConsistencyAgent()
        val result = OnboardingOrchestrator(
            identityAgent = AgentStep { input -> actualIdentity.assess(input).copy(caseId = "synthetic-other-case") },
        ).review(validInput())

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertEquals("synthetic-other-case", result.identityAgentResult?.caseId)
        assertNull(result.finalRecommendation)
        assertTrue(result.errorDetails.any { it.code == OrchestrationErrorCode.CASE_ID_MISMATCH })
    }

    @Test
    fun partialResultsAndFindingsSurviveDownstreamFailure() {
        val result = OnboardingOrchestrator(
            documentAgent = AgentStep { input ->
                DocumentCompletenessAgent().assess(input).copy(caseId = "synthetic-other-case")
            },
        ).review(validInput(missingDocumentType = DocumentType.ADDRESS_PROOF))

        assertEquals(OnboardingWorkflowStatus.FAILED, result.workflowStatus)
        assertTrue(result.documentAgentResult != null)
        assertTrue(result.documentAgentResult!!.findings.isNotEmpty())
        assertTrue(result.identityAgentResult != null)
        assertTrue(result.riskAgentResult is RiskIndicatorAssessmentResult.Success)
        assertTrue(result.allFindings.isNotEmpty())
        assertEquals(OrchestrationErrorCode.RECOMMENDATION_SKIPPED, result.errorDetails.last().code)
    }

    @Test
    fun repeatedWorkflowWithSameInputIsDeterministic() {
        val input = validInput(missingDocumentType = DocumentType.ADDRESS_PROOF)
        val first = OnboardingOrchestrator().review(input)
        val second = OnboardingOrchestrator().review(input)

        assertEquals(first, second)
    }

    private fun validInput(
        caseId: String = CASE_ID,
        missingDocumentType: DocumentType? = null,
        identityEvidenceName: String = CUSTOMER_NAME,
        riskAttributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
    ): OnboardingReviewInput {
        val profile = CustomerProfile(
            customerId = "synthetic-customer-6001",
            fullName = CUSTOMER_NAME,
            dateOfBirth = LocalDate.of(1990, 4, 13),
            emailAddress = "customer@example.test",
            phoneNumber = "+1 555 010 6001",
            residentialAddress = "10 Synthetic Avenue, Demo City",
            countryCode = "US",
        )
        val onboardingCase = OnboardingCase(
            caseId = caseId,
            customerProfile = profile,
            supportingDocuments = DocumentType.entries
                .filter { it in REQUIRED_DOCUMENT_TYPES && it != missingDocumentType }
                .mapIndexed { index, type ->
                    com.himani.bankai.domain.model.SupportingDocument(
                        documentId = "synthetic-document-${index + 1}",
                        documentType = type,
                        status = DocumentStatus.RECEIVED,
                        receivedAt = Instant.EPOCH,
                        syntheticReference = "synthetic://document/${index + 1}",
                    )
                },
            autonomyMode = AutonomyMode.HUMAN_APPROVAL_REQUIRED,
            workflowState = WorkflowState.RECEIVED,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
        return OnboardingReviewInput(
            onboardingCase = onboardingCase,
            identityEvidence = IdentityEvidence(
                documentId = "synthetic-identity-evidence-6001",
                fullName = identityEvidenceName,
                dateOfBirth = LocalDate.of(1990, 4, 13),
                residentialAddress = "10 Synthetic Avenue, Demo City",
                emailAddress = "customer@example.test",
                phoneNumber = "+1 555 010 6001",
                countryCode = "US",
            ),
            employmentInformation = EmploymentInformation(
                declaredOccupation = "Software Engineer",
                employerReportedOccupation = "Software Engineer",
                declaredAnnualIncome = BigDecimal("60000"),
                employerReportedAnnualIncome = BigDecimal("60000"),
            ),
            riskAttributes = riskAttributes,
        )
    }

    private companion object {
        const val CASE_ID = "synthetic-case-6001"
        const val CUSTOMER_NAME = "Synthetic Customer"
        val REQUIRED_DOCUMENT_TYPES = setOf(
            DocumentType.PAN_CARD,
            DocumentType.IDENTITY_PROOF,
            DocumentType.ADDRESS_PROOF,
            DocumentType.EMPLOYMENT_PROOF,
            DocumentType.PHOTOGRAPH,
        )
    }
}
