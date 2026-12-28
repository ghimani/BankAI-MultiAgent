package com.himani.bankai.domain.agent.identity

import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.FindingSeverity
import java.time.LocalDate
import java.util.Locale

/** Compares synthetic identity evidence values with the supplied customer profile. */
class IdentityConsistencyAgent {

    fun assess(input: IdentityConsistencyInput): IdentityConsistencyOutput {
        val caseId = input.caseId.trim()
        val findings = mutableListOf<IdentityConsistencyFinding>()

        if (caseId.isEmpty()) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.CASE_ID_MISSING,
                severity = FindingSeverity.CRITICAL,
                field = IdentityField.CASE_ID,
                explanation = "The onboarding case identifier is blank.",
                recommendedNextAction = "Provide a non-empty synthetic case identifier and retry the assessment.",
            )
            return output(input.caseId, findings)
        }

        val profile = input.customerProfile
        if (profile == null) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.CUSTOMER_PROFILE_MISSING,
                severity = FindingSeverity.HIGH,
                field = IdentityField.CUSTOMER_PROFILE,
                explanation = "Customer profile data was not supplied for comparison.",
                recommendedNextAction = "Provide the synthetic customer profile before assessing identity consistency.",
            )
            return output(caseId, findings)
        }

        val evidence = input.identityEvidence
        if (evidence == null) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.IDENTITY_EVIDENCE_MISSING,
                severity = FindingSeverity.HIGH,
                field = IdentityField.IDENTITY_DOCUMENT,
                explanation = "No synthetic identity evidence fields were supplied.",
                recommendedNextAction = "Request identity evidence and provide its extracted synthetic fields for comparison.",
            )
            return output(caseId, findings)
        }

        val documentId = evidence.documentId.trim().takeIf(String::isNotEmpty)
        if (documentId == null) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.DOCUMENT_ID_MISSING,
                severity = FindingSeverity.CRITICAL,
                field = IdentityField.IDENTITY_DOCUMENT,
                explanation = "Identity evidence has no document identifier.",
                recommendedNextAction = "Assign a synthetic document identifier to the identity evidence record.",
            )
        }

        compareText(
            field = IdentityField.FULL_NAME,
            profileValue = profile.fullName,
            documentValue = evidence.fullName,
            documentId = documentId,
            findings = findings,
        ) { normalizeName(it) }
        compareDate(
            field = IdentityField.DATE_OF_BIRTH,
            profileValue = profile.dateOfBirth,
            documentValue = evidence.dateOfBirth,
            documentId = documentId,
            findings = findings,
        )
        compareText(
            field = IdentityField.RESIDENTIAL_ADDRESS,
            profileValue = profile.residentialAddress,
            documentValue = evidence.residentialAddress,
            documentId = documentId,
            findings = findings,
        ) { normalizeText(it) }
        compareText(
            field = IdentityField.EMAIL_ADDRESS,
            profileValue = profile.emailAddress,
            documentValue = evidence.emailAddress,
            documentId = documentId,
            findings = findings,
        ) { normalizeText(it) }
        compareText(
            field = IdentityField.PHONE_NUMBER,
            profileValue = profile.phoneNumber,
            documentValue = evidence.phoneNumber,
            documentId = documentId,
            findings = findings,
        ) { normalizeText(it) }
        compareText(
            field = IdentityField.COUNTRY_CODE,
            profileValue = profile.countryCode,
            documentValue = evidence.countryCode,
            documentId = documentId,
            findings = findings,
        ) { normalizeText(it) }

        return output(caseId, findings)
    }

    private fun compareText(
        field: IdentityField,
        profileValue: String,
        documentValue: String?,
        documentId: String?,
        findings: MutableList<IdentityConsistencyFinding>,
        normalize: (String) -> String,
    ) {
        if (profileValue.isBlank()) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.PROFILE_FIELD_EMPTY,
                severity = FindingSeverity.HIGH,
                field = field,
                profileValue = profileValue,
                documentValue = documentValue,
                explanation = "The customer profile value for ${field.label} is blank, so it cannot be compared.",
                recommendedNextAction = "Complete the synthetic customer profile field and rerun the comparison.",
                relatedDocumentId = documentId,
            )
            return
        }
        if (documentValue == null) {
            findings += missingDocumentField(field, profileValue, documentId)
            return
        }
        if (documentValue.isBlank()) {
            findings += IdentityConsistencyFinding(
                code = IdentityFindingCode.DOCUMENT_FIELD_EMPTY,
                severity = FindingSeverity.HIGH,
                field = field,
                profileValue = profileValue,
                documentValue = documentValue,
                explanation = "The identity evidence value for ${field.label} is blank.",
                recommendedNextAction = "Provide the ${field.label} value from the synthetic identity evidence record.",
                relatedDocumentId = documentId,
            )
            return
        }
        if (normalize(profileValue) != normalize(documentValue)) {
            findings += mismatch(field, profileValue, documentValue, documentId)
        }
    }

    private fun compareDate(
        field: IdentityField,
        profileValue: LocalDate,
        documentValue: LocalDate?,
        documentId: String?,
        findings: MutableList<IdentityConsistencyFinding>,
    ) {
        if (documentValue == null) {
            findings += missingDocumentField(field, profileValue.toString(), documentId)
        } else if (profileValue != documentValue) {
            findings += mismatch(field, profileValue.toString(), documentValue.toString(), documentId)
        }
    }

    private fun missingDocumentField(
        field: IdentityField,
        profileValue: String,
        documentId: String?,
    ) = IdentityConsistencyFinding(
        code = IdentityFindingCode.DOCUMENT_FIELD_MISSING,
        severity = FindingSeverity.HIGH,
        field = field,
        profileValue = profileValue,
        explanation = "The identity evidence value for ${field.label} is missing.",
        recommendedNextAction = "Request or provide the ${field.label} value from the synthetic identity evidence record.",
        relatedDocumentId = documentId,
    )

    private fun mismatch(
        field: IdentityField,
        profileValue: String,
        documentValue: String,
        documentId: String?,
    ) = IdentityConsistencyFinding(
        code = IdentityFindingCode.FIELD_MISMATCH,
        severity = FindingSeverity.HIGH,
        field = field,
        profileValue = profileValue,
        documentValue = documentValue,
        explanation = "The normalized ${field.label} values differ between the profile and identity evidence.",
        recommendedNextAction = "Route the ${field.label} discrepancy for human review and confirm the source values.",
        relatedDocumentId = documentId,
    )

    private fun output(caseId: String, findings: List<IdentityConsistencyFinding>) =
        IdentityConsistencyOutput(
            caseId = caseId,
            status = when {
                findings.any { it.code == IdentityFindingCode.FIELD_MISMATCH } ->
                    IdentityConsistencyStatus.INCONSISTENT
                findings.isNotEmpty() -> IdentityConsistencyStatus.INSUFFICIENT_DATA
                else -> IdentityConsistencyStatus.CONSISTENT
            },
            findings = findings,
        )

    private fun normalizeName(value: String): String = normalizeText(value)

    private fun normalizeText(value: String): String = value
        .trim()
        .split(whitespaceRegex)
        .filter(String::isNotEmpty)
        .joinToString(" ")
        .lowercase(Locale.ROOT)

    private val IdentityField.label: String
        get() = name.lowercase(Locale.ROOT).replace('_', ' ')

    private companion object {
        val whitespaceRegex = Regex("\\s+")
    }
}
