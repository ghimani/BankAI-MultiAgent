package com.himani.bankai.domain.agent.identity

import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.FindingSeverity
import java.time.LocalDate

/** Synthetic identity attributes provided for comparison with a customer profile. */
data class IdentityEvidence(
    val documentId: String,
    val fullName: String?,
    val dateOfBirth: LocalDate?,
    val residentialAddress: String?,
    val emailAddress: String? = null,
    val phoneNumber: String? = null,
    val countryCode: String? = null,
)

/** Typed input; nullable members represent absent intake data and are reported by the agent. */
data class IdentityConsistencyInput(
    val caseId: String,
    val customerProfile: CustomerProfile?,
    val identityEvidence: IdentityEvidence?,
)

enum class IdentityConsistencyStatus {
    CONSISTENT,
    INCONSISTENT,
    INSUFFICIENT_DATA,
}

enum class IdentityField {
    CASE_ID,
    CUSTOMER_PROFILE,
    IDENTITY_DOCUMENT,
    FULL_NAME,
    DATE_OF_BIRTH,
    RESIDENTIAL_ADDRESS,
    EMAIL_ADDRESS,
    PHONE_NUMBER,
    COUNTRY_CODE,
}

enum class IdentityFindingCode {
    CASE_ID_MISSING,
    CUSTOMER_PROFILE_MISSING,
    IDENTITY_EVIDENCE_MISSING,
    DOCUMENT_ID_MISSING,
    PROFILE_FIELD_EMPTY,
    DOCUMENT_FIELD_MISSING,
    DOCUMENT_FIELD_EMPTY,
    FIELD_MISMATCH,
}

data class IdentityConsistencyFinding(
    val code: IdentityFindingCode,
    val severity: FindingSeverity,
    val field: IdentityField,
    val profileValue: String? = null,
    val documentValue: String? = null,
    val explanation: String,
    val recommendedNextAction: String,
    val relatedDocumentId: String? = null,
)

data class IdentityConsistencyOutput(
    val caseId: String,
    val status: IdentityConsistencyStatus,
    val findings: List<IdentityConsistencyFinding>,
)
