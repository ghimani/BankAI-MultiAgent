package com.himani.bankai.domain.agent.identity

import com.himani.bankai.domain.model.CustomerProfile
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityConsistencyAgentTest {

    private val agent = IdentityConsistencyAgent()

    @Test
    fun allIdentityFieldsMatch_returnsConsistent() {
        val output = agent.assess(input(evidence = matchingEvidence()))

        assertEquals(IdentityConsistencyStatus.CONSISTENT, output.status)
        assertTrue(output.findings.isEmpty())
    }

    @Test
    fun customerNameMismatch_returnsNameFinding() {
        val output = agent.assess(input(evidence = matchingEvidence(fullName = "Asha R. Mehta")))

        assertMismatch(output, IdentityField.FULL_NAME, "Synthetic Customer", "Asha R. Mehta")
    }

    @Test
    fun dateOfBirthMismatch_returnsDateFinding() {
        val output = agent.assess(input(evidence = matchingEvidence(dateOfBirth = LocalDate.of(1991, 4, 13))))

        assertMismatch(output, IdentityField.DATE_OF_BIRTH, "1990-04-13", "1991-04-13")
    }

    @Test
    fun addressMismatch_returnsAddressFinding() {
        val output = agent.assess(input(evidence = matchingEvidence(residentialAddress = "12 Sample Road")))

        assertMismatch(output, IdentityField.RESIDENTIAL_ADDRESS, "42 Example Street, Sample City", "12 Sample Road")
    }

    @Test
    fun multipleMismatches_returnsFindingForEachConflictingField() {
        val output = agent.assess(
            input(
                evidence = matchingEvidence(
                    fullName = "Different Synthetic Name",
                    dateOfBirth = LocalDate.of(1989, 4, 13),
                    phoneNumber = "+1 555 010 9000",
                ),
            ),
        )

        assertEquals(IdentityConsistencyStatus.INCONSISTENT, output.status)
        assertEquals(
            setOf(IdentityField.FULL_NAME, IdentityField.DATE_OF_BIRTH, IdentityField.PHONE_NUMBER),
            output.findings.map { it.field }.toSet(),
        )
        assertTrue(output.findings.all { it.code == IdentityFindingCode.FIELD_MISMATCH })
    }

    @Test
    fun missingIdentityEvidence_returnsInsufficientData() {
        val output = agent.assess(input(evidence = null))

        assertEquals(IdentityConsistencyStatus.INSUFFICIENT_DATA, output.status)
        assertEquals(IdentityFindingCode.IDENTITY_EVIDENCE_MISSING, output.findings.single().code)
    }

    @Test
    fun blankCaseId_returnsInsufficientDataFinding() {
        val output = agent.assess(input(caseId = "   ", evidence = matchingEvidence()))

        assertEquals(IdentityConsistencyStatus.INSUFFICIENT_DATA, output.status)
        assertEquals(IdentityFindingCode.CASE_ID_MISSING, output.findings.single().code)
    }

    @Test
    fun emptyOrInvalidIdentityInput_returnsInsufficientDataWithoutThrowing() {
        val output = agent.assess(
            input(
                evidence = IdentityEvidence(
                    documentId = " ",
                    fullName = "  ",
                    dateOfBirth = null,
                    residentialAddress = "",
                    emailAddress = null,
                    phoneNumber = null,
                    countryCode = null,
                ),
            ),
        )

        assertEquals(IdentityConsistencyStatus.INSUFFICIENT_DATA, output.status)
        assertTrue(output.findings.any { it.code == IdentityFindingCode.DOCUMENT_ID_MISSING })
        assertTrue(output.findings.any { it.code == IdentityFindingCode.DOCUMENT_FIELD_EMPTY })
        assertTrue(output.findings.any { it.code == IdentityFindingCode.DOCUMENT_FIELD_MISSING })
        assertTrue(output.findings.all { it.recommendedNextAction.isNotBlank() })
    }

    @Test
    fun nameComparisonIgnoresCaseAndRepeatedWhitespaceOnly() {
        val output = agent.assess(
            input(evidence = matchingEvidence(fullName = "  synthetic   CUSTOMER   ")),
        )

        assertEquals(IdentityConsistencyStatus.CONSISTENT, output.status)
    }

    private fun assertMismatch(
        output: IdentityConsistencyOutput,
        field: IdentityField,
        expectedProfileValue: String,
        expectedDocumentValue: String,
    ) {
        assertEquals(IdentityConsistencyStatus.INCONSISTENT, output.status)
        val finding = output.findings.single()
        assertEquals(IdentityFindingCode.FIELD_MISMATCH, finding.code)
        assertEquals(field, finding.field)
        assertEquals(expectedProfileValue, finding.profileValue)
        assertEquals(expectedDocumentValue, finding.documentValue)
        assertTrue(finding.explanation.isNotBlank())
        assertTrue(finding.recommendedNextAction.isNotBlank())
    }

    private fun input(
        caseId: String = "synthetic-case-002",
        profile: CustomerProfile? = matchingProfile(),
        evidence: IdentityEvidence?,
    ) = IdentityConsistencyInput(
        caseId = caseId,
        customerProfile = profile,
        identityEvidence = evidence,
    )

    private fun matchingProfile() = CustomerProfile(
        customerId = "synthetic-customer-002",
        fullName = "Synthetic Customer",
        dateOfBirth = LocalDate.of(1990, 4, 13),
        emailAddress = "customer@example.test",
        phoneNumber = "+1 555 010 2000",
        residentialAddress = "42 Example Street, Sample City",
        countryCode = "US",
    )

    private fun matchingEvidence(
        fullName: String = "Synthetic Customer",
        dateOfBirth: LocalDate = LocalDate.of(1990, 4, 13),
        residentialAddress: String = "42 Example Street, Sample City",
        emailAddress: String? = "customer@example.test",
        phoneNumber: String? = "+1 555 010 2000",
        countryCode: String? = "US",
    ) = IdentityEvidence(
        documentId = "synthetic-identity-document-002",
        fullName = fullName,
        dateOfBirth = dateOfBirth,
        residentialAddress = residentialAddress,
        emailAddress = emailAddress,
        phoneNumber = phoneNumber,
        countryCode = countryCode,
    )
}
