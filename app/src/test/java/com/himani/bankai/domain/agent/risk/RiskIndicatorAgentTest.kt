package com.himani.bankai.domain.agent.risk

import com.himani.bankai.domain.agent.document.DocumentCompletenessFinding
import com.himani.bankai.domain.agent.document.DocumentCompletenessFindingCode
import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyFinding
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.identity.IdentityField
import com.himani.bankai.domain.agent.identity.IdentityFindingCode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.RiskLevel
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskIndicatorAgentTest {

    private val agent = RiskIndicatorAgent()

    @Test
    fun noRiskIndicators_returnsLowRiskAndZeroScore() {
        val result = agent.assess(input())

        val output = assertSuccess(result)
        assertEquals(RiskLevel.LOW, output.overallRiskLevel)
        assertEquals(0, output.riskScore)
        assertTrue(output.findings.isEmpty())
    }

    @Test
    fun employmentInconsistency_returnsMediumRisk() {
        val result = agent.assess(
            input(
                employment = EmploymentInformation(
                    declaredOccupation = "Software Engineer",
                    employerReportedOccupation = "Accountant",
                    declaredAnnualIncome = BigDecimal("60000"),
                    employerReportedAnnualIncome = BigDecimal("60000"),
                ),
            ),
        )

        val output = assertSuccess(result)
        val finding = output.findings.single()
        assertEquals(RiskLevel.MEDIUM, output.overallRiskLevel)
        assertEquals(20, output.riskScore)
        assertEquals(RiskCategory.EMPLOYMENT_INCONSISTENCY, finding.category)
        assertEquals("EMPLOYMENT_INFORMATION_INCONSISTENT", finding.code)
        assertTrue(finding.evidence.any { it.field == RiskEvidenceField.DECLARED_OCCUPATION })
    }

    @Test
    fun highRiskSyntheticFraudAlert_returnsHighRisk() {
        val output = assertSuccess(
            agent.assess(input(attributes = SyntheticRiskAttributes(previousSyntheticFraudAlert = true))),
        )

        assertEquals(RiskLevel.HIGH, output.overallRiskLevel)
        assertEquals(70, output.riskScore)
        assertEquals(RiskCategory.SYNTHETIC_FRAUD_ALERT, output.findings.single().category)
        assertTrue(output.recommendedNextAction.contains("do not automatically reject"))
    }

    @Test
    fun highRiskJurisdictionFlag_returnsHighRisk() {
        val output = assertSuccess(
            agent.assess(input(attributes = SyntheticRiskAttributes(highRiskJurisdictionFlag = true))),
        )

        assertEquals(RiskLevel.HIGH, output.overallRiskLevel)
        assertEquals(45, output.riskScore)
        assertEquals(RiskCategory.HIGH_RISK_JURISDICTION, output.findings.single().category)
    }

    @Test
    fun missingCriticalProfileInformation_isFlaggedWithoutCallingItFraud() {
        val output = assertSuccess(agent.assess(input(profile = profile(emailAddress = " "))))

        assertEquals(RiskLevel.LOW, output.overallRiskLevel)
        assertEquals(10, output.riskScore)
        val finding = output.findings.single()
        assertEquals(RiskCategory.MISSING_INFORMATION, finding.category)
        assertTrue(finding.description.contains("blank"))
        assertTrue(finding.evidence.any { it.value == "emailAddress" })
    }

    @Test
    fun multipleRiskIndicators_areEvaluatedTogether() {
        val output = assertSuccess(
            agent.assess(
                input(
                    profile = profile(emailAddress = ""),
                    employment = EmploymentInformation(
                        declaredOccupation = "Designer",
                        employerReportedOccupation = "Analyst",
                        declaredAnnualIncome = BigDecimal("180000"),
                        employerReportedAnnualIncome = BigDecimal("50000"),
                    ),
                ),
            ),
        )

        assertEquals(RiskLevel.HIGH, output.overallRiskLevel)
        assertEquals(55, output.riskScore)
        assertEquals(3, output.findings.size)
        assertTrue(output.findings.map { it.category }.containsAll(setOf(
            RiskCategory.EMPLOYMENT_INCONSISTENCY,
            RiskCategory.INCOME_OUTLIER,
            RiskCategory.MISSING_INFORMATION,
        )))
    }

    @Test
    fun blankCaseId_returnsStructuredFailure() {
        val result = agent.assess(input(caseId = "  "))

        assertTrue(result is RiskIndicatorAssessmentResult.Failure)
        val failure = (result as RiskIndicatorAssessmentResult.Failure).failure
        assertEquals(RiskAssessmentFailureCode.CASE_ID_MISSING, failure.code)
        assertTrue(failure.recommendedNextAction.isNotBlank())
    }

    @Test
    fun missingEmploymentInformation_returnsLowRiskDataGapFinding() {
        val output = assertSuccess(agent.assess(input(employment = null)))

        assertEquals(RiskLevel.LOW, output.overallRiskLevel)
        assertEquals(10, output.riskScore)
        assertEquals("EMPLOYMENT_INFORMATION_MISSING", output.findings.single().code)
        assertTrue(output.findings.single().explanation.contains("not treated as evidence of fraud"))
    }

    @Test
    fun sameInputAlwaysReturnsSameRiskScoreAndOutput() {
        val sameInput = input(
            attributes = SyntheticRiskAttributes(highRiskJurisdictionFlag = true),
            employment = EmploymentInformation(
                declaredOccupation = "Designer",
                employerReportedOccupation = "Analyst",
                declaredAnnualIncome = BigDecimal("100000"),
                employerReportedAnnualIncome = BigDecimal("50000"),
            ),
        )

        val first = assertSuccess(agent.assess(sameInput))
        val second = assertSuccess(agent.assess(sameInput))

        assertEquals(first.riskScore, second.riskScore)
        assertEquals(first, second)
        assertEquals(65, first.riskScore)
    }

    @Test
    fun combinedDocumentAndIdentityFindings_areIncludedAsOneRiskSignal() {
        val documentAssessment = DocumentCompletenessOutput(
            caseId = "synthetic-case-risk-001",
            status = DocumentCompletenessStatus.INCOMPLETE,
            findings = listOf(
                documentFinding(DocumentCompletenessFindingCode.ADDRESS_PROOF_MISSING),
                documentFinding(DocumentCompletenessFindingCode.PHOTOGRAPH_MISSING),
            ),
        )
        val identityAssessment = IdentityConsistencyOutput(
            caseId = "synthetic-case-risk-001",
            status = IdentityConsistencyStatus.INCONSISTENT,
            findings = listOf(
                IdentityConsistencyFinding(
                    code = IdentityFindingCode.FIELD_MISMATCH,
                    severity = FindingSeverity.HIGH,
                    field = IdentityField.FULL_NAME,
                    profileValue = "Synthetic Customer",
                    documentValue = "Synthetic Customer Two",
                    explanation = "Synthetic names differ.",
                    recommendedNextAction = "Review the synthetic values.",
                    relatedDocumentId = "synthetic-identity-001",
                ),
            ),
        )

        val output = assertSuccess(
            agent.assess(
                input(
                    documentAssessment = documentAssessment,
                    identityAssessment = identityAssessment,
                ),
            ),
        )

        assertEquals(RiskLevel.MEDIUM, output.overallRiskLevel)
        assertEquals(15, output.riskScore)
        val finding = output.findings.single()
        assertEquals(RiskCategory.UPSTREAM_AGENT_FINDINGS, finding.category)
        assertEquals("ADDRESS_PROOF_MISSING,PHOTOGRAPH_MISSING", finding.evidence
            .single { it.field == RiskEvidenceField.DOCUMENT_FINDING_CODES }.value)
        assertEquals("FIELD_MISMATCH", finding.evidence
            .single { it.field == RiskEvidenceField.IDENTITY_FINDING_CODES }.value)
    }

    @Test
    fun mismatchedUpstreamCaseId_returnsStructuredFailure() {
        val output = DocumentCompletenessOutput(
            caseId = "synthetic-case-other",
            status = DocumentCompletenessStatus.COMPLETE,
            findings = emptyList(),
        )

        val result = agent.assess(input(documentAssessment = output))

        assertTrue(result is RiskIndicatorAssessmentResult.Failure)
        assertEquals(
            RiskAssessmentFailureCode.UPSTREAM_CASE_ID_MISMATCH,
            (result as RiskIndicatorAssessmentResult.Failure).failure.code,
        )
    }

    private fun assertSuccess(result: RiskIndicatorAssessmentResult): RiskIndicatorOutput {
        assertTrue("Expected a successful risk assessment, got $result", result is RiskIndicatorAssessmentResult.Success)
        return (result as RiskIndicatorAssessmentResult.Success).output
    }

    private fun input(
        caseId: String = "synthetic-case-risk-001",
        profile: CustomerProfile? = profile(),
        employment: EmploymentInformation? = matchingEmployment(),
        attributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
        documentAssessment: DocumentCompletenessOutput? = null,
        identityAssessment: IdentityConsistencyOutput? = null,
    ) = RiskIndicatorInput(
        caseId = caseId,
        customerProfile = profile,
        employmentInformation = employment,
        riskAttributes = attributes,
        documentAssessment = documentAssessment,
        identityAssessment = identityAssessment,
    )

    private fun profile(emailAddress: String = "customer@example.test") = CustomerProfile(
        customerId = "synthetic-customer-risk-001",
        fullName = "Synthetic Customer",
        dateOfBirth = LocalDate.of(1990, 6, 15),
        emailAddress = emailAddress,
        phoneNumber = "+1 555 010 1000",
        residentialAddress = "1 Sample Avenue, Demo City",
        countryCode = "US",
    )

    private fun matchingEmployment() = EmploymentInformation(
        declaredOccupation = "Software Engineer",
        employerReportedOccupation = " software   engineer ",
        declaredAnnualIncome = BigDecimal("60000"),
        employerReportedAnnualIncome = BigDecimal("60000"),
    )

    private fun documentFinding(code: DocumentCompletenessFindingCode) = DocumentCompletenessFinding(
        code = code,
        severity = FindingSeverity.HIGH,
        description = "Synthetic required document is missing.",
        relatedDocumentType = null,
        recommendedNextAction = "Request synthetic evidence.",
    )
}
