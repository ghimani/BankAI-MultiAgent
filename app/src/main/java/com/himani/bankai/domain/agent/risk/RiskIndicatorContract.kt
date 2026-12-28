package com.himani.bankai.domain.agent.risk

import com.himani.bankai.domain.agent.document.DocumentCompletenessOutput
import com.himani.bankai.domain.agent.identity.IdentityConsistencyOutput
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.RiskIndicator
import com.himani.bankai.domain.model.RiskLevel
import java.math.BigDecimal

data class EmploymentInformation(
    val declaredOccupation: String?,
    val employerReportedOccupation: String?,
    val declaredAnnualIncome: BigDecimal?,
    val employerReportedAnnualIncome: BigDecimal?,
)

/** Demo-only flags supplied as synthetic case attributes, never fetched externally. */
data class SyntheticRiskAttributes(
    val highRiskJurisdictionFlag: Boolean = false,
    val previousSyntheticFraudAlert: Boolean = false,
)

data class RiskIndicatorInput(
    val caseId: String,
    val customerProfile: CustomerProfile?,
    val employmentInformation: EmploymentInformation?,
    val riskAttributes: SyntheticRiskAttributes = SyntheticRiskAttributes(),
    val documentAssessment: DocumentCompletenessOutput? = null,
    val identityAssessment: IdentityConsistencyOutput? = null,
)

enum class RiskCategory {
    EMPLOYMENT_INCONSISTENCY,
    INCOME_OUTLIER,
    HIGH_RISK_JURISDICTION,
    MISSING_INFORMATION,
    SYNTHETIC_FRAUD_ALERT,
    UPSTREAM_AGENT_FINDINGS,
}

enum class RiskEvidenceField {
    PROFILE_FIELD,
    PROFILE_VALUE,
    DECLARED_OCCUPATION,
    EMPLOYER_REPORTED_OCCUPATION,
    DECLARED_ANNUAL_INCOME,
    EMPLOYER_REPORTED_ANNUAL_INCOME,
    HIGH_RISK_JURISDICTION_FLAG,
    PREVIOUS_SYNTHETIC_FRAUD_ALERT,
    DOCUMENT_FINDING_CODES,
    IDENTITY_FINDING_CODES,
    UPSTREAM_FINDING_CODES,
}

data class RiskEvidence(
    val field: RiskEvidenceField,
    val value: String,
)

/** Enriches the shared domain RiskIndicator with category-specific evidence and action. */
data class RiskFinding(
    val indicator: RiskIndicator,
    val category: RiskCategory,
    val scoreContribution: Int,
    val evidence: List<RiskEvidence>,
    val explanation: String,
    val recommendedNextAction: String,
) {
    val code: String get() = indicator.code
    val severity: RiskLevel get() = indicator.riskLevel
    val description: String get() = indicator.description
}

data class RiskIndicatorOutput(
    val caseId: String,
    val overallRiskLevel: RiskLevel,
    val findings: List<RiskFinding>,
    val riskScore: Int,
    val explanation: String,
    val recommendedNextAction: String,
)

enum class RiskAssessmentFailureCode {
    CASE_ID_MISSING,
    CUSTOMER_PROFILE_MISSING,
    INVALID_EMPLOYMENT_DATA,
    UPSTREAM_CASE_ID_MISMATCH,
}

data class RiskAssessmentFailure(
    val caseId: String,
    val code: RiskAssessmentFailureCode,
    val explanation: String,
    val recommendedNextAction: String,
)

sealed interface RiskIndicatorAssessmentResult {
    data class Success(val output: RiskIndicatorOutput) : RiskIndicatorAssessmentResult
    data class Failure(val failure: RiskAssessmentFailure) : RiskIndicatorAssessmentResult
}
