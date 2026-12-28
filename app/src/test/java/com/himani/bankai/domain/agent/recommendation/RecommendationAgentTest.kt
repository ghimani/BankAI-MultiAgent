package com.himani.bankai.domain.agent.recommendation

import com.himani.bankai.domain.agent.document.DocumentCompletenessFinding
import com.himani.bankai.domain.agent.document.DocumentCompletenessFindingCode
import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyFinding
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.identity.IdentityField
import com.himani.bankai.domain.agent.identity.IdentityFindingCode
import com.himani.bankai.domain.agent.risk.RiskCategory
import com.himani.bankai.domain.agent.risk.RiskEvidence
import com.himani.bankai.domain.agent.risk.RiskEvidenceField
import com.himani.bankai.domain.agent.risk.RiskFinding
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.agent.risk.RiskIndicatorOutput
import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.RecommendationDecision
import com.himani.bankai.domain.model.RiskIndicator
import com.himani.bankai.domain.model.RiskLevel
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationAgentTest {

    private val agent = RecommendationAgent()

    @Test
    fun allAgentsClear_recommendsApprove() {
        val output = assertSuccess(agent.assess(clearInput()))

        assertEquals(RecommendationDecision.APPROVE, output.recommendationType)
        assertEquals(RecommendationOverallStatus.READY_FOR_NEXT_STEP, output.overallStatus)
        assertTrue(output.supportingFindings.isEmpty())
        assertTrue(output.requiredNextActions.isNotEmpty())
    }

    @Test
    fun missingDocuments_recommendsRequestMoreInformation() {
        val output = assertSuccess(
            agent.assess(clearInput(documentAssessment = incompleteDocuments())),
        )

        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, output.recommendationType)
        assertEquals(AgentType.DOCUMENT_COMPLETENESS, output.supportingFindings.single().sourceAgent)
        assertTrue(output.reasonForRecommendation.contains("missing"))
    }

    @Test
    fun identityInconsistency_recommendsManualReview() {
        val output = assertSuccess(
            agent.assess(clearInput(identityAssessment = inconsistentIdentity())),
        )

        assertEquals(RecommendationDecision.MANUAL_REVIEW, output.recommendationType)
        assertEquals(AgentType.IDENTITY_CONSISTENCY, output.supportingFindings.single().sourceAgent)
    }

    @Test
    fun mediumRisk_recommendsManualReview() {
        val output = assertSuccess(
            agent.assess(clearInput(riskAssessment = riskAssessment(RiskLevel.MEDIUM))),
        )

        assertEquals(RecommendationDecision.MANUAL_REVIEW, output.recommendationType)
        assertEquals(RecommendationOverallStatus.PENDING_MANUAL_REVIEW, output.overallStatus)
    }

    @Test
    fun highRisk_recommendsEscalateWithoutRejecting() {
        val output = assertSuccess(
            agent.assess(clearInput(riskAssessment = riskAssessment(RiskLevel.HIGH))),
        )

        assertEquals(RecommendationDecision.ESCALATE, output.recommendationType)
        assertEquals(RecommendationOverallStatus.ESCALATED, output.overallStatus)
        assertTrue(output.requiredNextActions.any { it.contains("never automatically reject") })
    }

    @Test
    fun multipleConditions_chooseSafestRecommendationAndPreserveFindings() {
        val output = assertSuccess(
            agent.assess(
                clearInput(
                    documentAssessment = incompleteDocuments(),
                    identityAssessment = inconsistentIdentity(),
                    riskAssessment = riskAssessment(RiskLevel.HIGH),
                ),
            ),
        )

        assertEquals(RecommendationDecision.ESCALATE, output.recommendationType)
        assertEquals(3, output.supportingFindings.size)
        assertEquals(
            setOf(AgentType.DOCUMENT_COMPLETENESS, AgentType.IDENTITY_CONSISTENCY, AgentType.RISK_INDICATOR),
            output.supportingFindings.map { it.sourceAgent }.toSet(),
        )
        assertTrue(output.requiredNextActions.size >= 4)
    }

    @Test
    fun missingCriticalInformation_recommendsRequestMoreInformation() {
        val output = assertSuccess(
            agent.assess(clearInput(riskAssessment = riskAssessment(RiskLevel.LOW, missingInformation = true))),
        )

        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, output.recommendationType)
        assertTrue(output.supportingFindings.single().finding.description.contains("missing"))
    }

    @Test
    fun blankCaseId_returnsStructuredFailure() {
        val result = agent.assess(clearInput(caseId = "  "))

        assertTrue(result is RecommendationAssessmentResult.Failure)
        assertEquals(
            RecommendationFailureCode.CASE_ID_MISSING,
            (result as RecommendationAssessmentResult.Failure).failure.code,
        )
    }

    @Test
    fun missingAgentResult_returnsStructuredFailureListingMissingAgent() {
        val input = clearInput().copy(identityAssessment = null)

        val result = agent.assess(input)

        assertTrue(result is RecommendationAssessmentResult.Failure)
        val failure = (result as RecommendationAssessmentResult.Failure).failure
        assertEquals(RecommendationFailureCode.AGENT_RESULTS_MISSING, failure.code)
        assertEquals(listOf(AgentType.IDENTITY_CONSISTENCY), failure.missingAgents)
    }

    @Test
    fun identicalInputs_produceIdenticalRecommendation() {
        val sameInput = clearInput(
            documentAssessment = incompleteDocuments(),
            identityAssessment = inconsistentIdentity(),
            riskAssessment = riskAssessment(RiskLevel.MEDIUM),
        )

        val first = assertSuccess(agent.assess(sameInput))
        val second = assertSuccess(agent.assess(sameInput))

        assertEquals(first, second)
    }

    @Test
    fun unexpectedAgentOutput_returnsStructuredFailure() {
        val invalidDocuments = DocumentCompletenessOutput(
            caseId = CASE_ID,
            status = DocumentCompletenessStatus.COMPLETE,
            findings = listOf(documentFinding()),
        )

        val result = agent.assess(clearInput(documentAssessment = invalidDocuments))

        assertTrue(result is RecommendationAssessmentResult.Failure)
        assertEquals(
            RecommendationFailureCode.INVALID_AGENT_OUTPUT,
            (result as RecommendationAssessmentResult.Failure).failure.code,
        )
    }

    @Test
    fun outputCanBeMappedToExistingRecommendationModel() {
        val output = assertSuccess(agent.assess(clearInput(documentAssessment = incompleteDocuments())))
        val model = output.toDomainModel(Instant.parse("2026-01-01T00:00:00Z"))

        assertEquals(RecommendationDecision.REQUEST_MORE_INFORMATION, model.decision)
        assertEquals(output.reasonForRecommendation, model.rationale)
        assertEquals(output.supportingFindings.map { it.finding.findingId }, model.supportingFindingIds)
    }

    private fun assertSuccess(result: RecommendationAssessmentResult): RecommendationOutput {
        assertTrue("Expected recommendation success, got $result", result is RecommendationAssessmentResult.Success)
        return (result as RecommendationAssessmentResult.Success).output
    }

    private fun clearInput(
        caseId: String = CASE_ID,
        documentAssessment: DocumentCompletenessOutput = completeDocuments(),
        identityAssessment: IdentityConsistencyOutput = consistentIdentity(),
        riskAssessment: RiskIndicatorAssessmentResult = riskAssessment(RiskLevel.LOW),
    ) = RecommendationInput(
        caseId = caseId,
        documentAssessment = documentAssessment,
        identityAssessment = identityAssessment,
        riskAssessment = riskAssessment,
    )

    private fun completeDocuments() = DocumentCompletenessOutput(
        caseId = CASE_ID,
        status = DocumentCompletenessStatus.COMPLETE,
        findings = emptyList(),
    )

    private fun incompleteDocuments() = DocumentCompletenessOutput(
        caseId = CASE_ID,
        status = DocumentCompletenessStatus.INCOMPLETE,
        findings = listOf(documentFinding()),
    )

    private fun documentFinding() = DocumentCompletenessFinding(
        code = DocumentCompletenessFindingCode.ADDRESS_PROOF_MISSING,
        severity = FindingSeverity.HIGH,
        description = "Synthetic address proof is missing.",
        relatedDocumentType = DocumentType.ADDRESS_PROOF,
        recommendedNextAction = "Request synthetic address proof.",
    )

    private fun consistentIdentity() = IdentityConsistencyOutput(
        caseId = CASE_ID,
        status = IdentityConsistencyStatus.CONSISTENT,
        findings = emptyList(),
    )

    private fun inconsistentIdentity() = IdentityConsistencyOutput(
        caseId = CASE_ID,
        status = IdentityConsistencyStatus.INCONSISTENT,
        findings = listOf(
            IdentityConsistencyFinding(
                code = IdentityFindingCode.FIELD_MISMATCH,
                severity = FindingSeverity.HIGH,
                field = IdentityField.FULL_NAME,
                profileValue = "Synthetic Customer",
                documentValue = "Synthetic Customer Two",
                explanation = "Synthetic identity names differ.",
                recommendedNextAction = "Have a reviewer compare the synthetic name values.",
                relatedDocumentId = "synthetic-identity-document-001",
            ),
        ),
    )

    private fun riskAssessment(level: RiskLevel, missingInformation: Boolean = false) =
        RiskIndicatorAssessmentResult.Success(
            RiskIndicatorOutput(
                caseId = CASE_ID,
                overallRiskLevel = level,
                findings = if (level == RiskLevel.LOW && !missingInformation) {
                    emptyList()
                } else {
                    listOf(riskFinding(level, missingInformation))
                },
                riskScore = when (level) {
                    RiskLevel.LOW -> if (missingInformation) 10 else 0
                    RiskLevel.MEDIUM -> 25
                    RiskLevel.HIGH, RiskLevel.CRITICAL -> 70
                },
                explanation = "Synthetic risk result: ${level.name}.",
                recommendedNextAction = "Review synthetic risk findings.",
            ),
        )

    private fun riskFinding(level: RiskLevel, missingInformation: Boolean) = RiskFinding(
        indicator = RiskIndicator(
            indicatorId = "synthetic-risk-${level.name.lowercase()}",
            code = if (missingInformation) "CUSTOMER_INFORMATION_MISSING" else "SYNTHETIC_RISK_SIGNAL",
            description = if (missingInformation) "Critical customer information is missing." else "Synthetic risk signal.",
            riskLevel = level,
            sourceAgent = AgentType.RISK_INDICATOR,
        ),
        category = if (missingInformation) RiskCategory.MISSING_INFORMATION else RiskCategory.INCOME_OUTLIER,
        scoreContribution = if (missingInformation) 10 else 25,
        evidence = listOf(RiskEvidence(RiskEvidenceField.PROFILE_FIELD, "syntheticField")),
        explanation = "Synthetic test evidence.",
        recommendedNextAction = "Review or request synthetic information.",
    )

    private companion object {
        const val CASE_ID = "synthetic-case-recommendation-001"
    }
}
