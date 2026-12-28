package com.himani.bankai.domain.agent.risk

import com.himani.bankai.domain.model.AgentType
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.RiskIndicator
import com.himani.bankai.domain.model.RiskLevel
import java.math.BigDecimal
import java.util.Locale

/**
 * Evaluates synthetic demo attributes using fixed, explainable rules only.
 * It does not access real banking systems, verify fraud, or make customer decisions.
 */
class RiskIndicatorAgent {

    fun assess(input: RiskIndicatorInput): RiskIndicatorAssessmentResult {
        val caseId = input.caseId.trim()
        if (caseId.isEmpty()) {
            return failure(
                caseId = input.caseId,
                code = RiskAssessmentFailureCode.CASE_ID_MISSING,
                explanation = "The onboarding case identifier is blank.",
                action = "Provide a non-empty synthetic case identifier and retry the assessment.",
            )
        }

        val profile = input.customerProfile ?: return failure(
            caseId = caseId,
            code = RiskAssessmentFailureCode.CUSTOMER_PROFILE_MISSING,
            explanation = "The customer profile is missing, so risk rules cannot inspect required profile fields.",
            action = "Provide the synthetic customer profile and retry the assessment.",
        )

        input.documentAssessment?.let { assessment ->
            if (!assessment.caseId.trim().equals(caseId, ignoreCase = false)) {
                return upstreamCaseMismatch(caseId, assessment.caseId, "document completeness")
            }
        }
        input.identityAssessment?.let { assessment ->
            if (!assessment.caseId.trim().equals(caseId, ignoreCase = false)) {
                return upstreamCaseMismatch(caseId, assessment.caseId, "identity consistency")
            }
        }

        val employment = input.employmentInformation
        if (employment?.declaredAnnualIncome?.signum() == -1 ||
            employment?.employerReportedAnnualIncome?.signum() == -1
        ) {
            return failure(
                caseId = caseId,
                code = RiskAssessmentFailureCode.INVALID_EMPLOYMENT_DATA,
                explanation = "Synthetic annual income values cannot be negative.",
                action = "Correct the synthetic employment income values and retry the assessment.",
            )
        }

        val findings = mutableListOf<RiskFinding>()
        if (employment == null || employment.hasNoValues()) {
            findings += finding(
                code = EMPLOYMENT_INFORMATION_MISSING,
                category = RiskCategory.MISSING_INFORMATION,
                severity = RiskLevel.LOW,
                points = MISSING_INFORMATION_POINTS,
                description = "Synthetic employment information is missing.",
                explanation = "Employment information was not supplied; missing data is not treated as evidence of fraud.",
                action = "Request the synthetic employment information or route the case for human review.",
                evidence = listOf(RiskEvidence(RiskEvidenceField.PROFILE_FIELD, "employmentInformation")),
            )
        } else {
            addEmploymentInconsistency(employment, findings)
            addIncomeOutlier(employment, findings)
        }

        addMissingProfileInformation(profile, findings)

        if (input.riskAttributes.highRiskJurisdictionFlag) {
            findings += finding(
                code = HIGH_RISK_JURISDICTION_FLAGGED,
                category = RiskCategory.HIGH_RISK_JURISDICTION,
                severity = RiskLevel.HIGH,
                points = HIGH_RISK_JURISDICTION_POINTS,
                description = "A predefined synthetic high-risk jurisdiction flag is present.",
                explanation = "The case includes a demo-only jurisdiction flag; no external jurisdiction lookup was performed.",
                action = "Route the synthetic flag and its source context to a qualified human reviewer.",
                evidence = listOf(
                    RiskEvidence(RiskEvidenceField.HIGH_RISK_JURISDICTION_FLAG, "true"),
                ),
            )
        }

        if (input.riskAttributes.previousSyntheticFraudAlert) {
            findings += finding(
                code = PREVIOUS_SYNTHETIC_FRAUD_ALERT,
                category = RiskCategory.SYNTHETIC_FRAUD_ALERT,
                severity = RiskLevel.HIGH,
                points = SYNTHETIC_FRAUD_ALERT_POINTS,
                description = "A previous synthetic fraud alert indicator is present.",
                explanation = "This is a supplied demo flag only; the agent does not verify fraud or consult external records.",
                action = "Escalate the synthetic alert for human review; do not make an automatic customer decision.",
                evidence = listOf(
                    RiskEvidence(RiskEvidenceField.PREVIOUS_SYNTHETIC_FRAUD_ALERT, "true"),
                ),
            )
        }

        addUpstreamFindings(input, findings)

        val score = findings.sumOf { it.scoreContribution }.coerceAtMost(MAX_RISK_SCORE)
        val overallRiskLevel = when {
            findings.any { it.severity == RiskLevel.HIGH } || score >= HIGH_RISK_SCORE_THRESHOLD -> RiskLevel.HIGH
            findings.any { it.severity == RiskLevel.MEDIUM } || score >= MEDIUM_RISK_SCORE_THRESHOLD -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }

        return RiskIndicatorAssessmentResult.Success(
            RiskIndicatorOutput(
                caseId = caseId,
                overallRiskLevel = overallRiskLevel,
                findings = findings,
                riskScore = score,
                explanation = explanationFor(overallRiskLevel, findings, score),
                recommendedNextAction = actionFor(overallRiskLevel, findings),
            ),
        )
    }

    private fun addEmploymentInconsistency(
        employment: EmploymentInformation,
        findings: MutableList<RiskFinding>,
    ) {
        val declared = employment.declaredOccupation?.normalizeOrNull()
        val reported = employment.employerReportedOccupation?.normalizeOrNull()
        if (declared != null && reported != null && declared != reported) {
            findings += finding(
                code = EMPLOYMENT_INFORMATION_INCONSISTENT,
                category = RiskCategory.EMPLOYMENT_INCONSISTENCY,
                severity = RiskLevel.MEDIUM,
                points = EMPLOYMENT_INCONSISTENCY_POINTS,
                description = "Declared occupation differs from synthetic employer-reported occupation.",
                explanation = "Normalized occupation labels do not match; this is an inconsistency, not a fraud determination.",
                action = "Ask a reviewer to clarify the occupation values against the supplied synthetic records.",
                evidence = listOf(
                    RiskEvidence(
                        RiskEvidenceField.DECLARED_OCCUPATION,
                        employment.declaredOccupation.orEmpty(),
                    ),
                    RiskEvidence(
                        RiskEvidenceField.EMPLOYER_REPORTED_OCCUPATION,
                        employment.employerReportedOccupation.orEmpty(),
                    ),
                ),
            )
        }
    }

    private fun addIncomeOutlier(
        employment: EmploymentInformation,
        findings: MutableList<RiskFinding>,
    ) {
        val declared = employment.declaredAnnualIncome ?: return
        val reported = employment.employerReportedAnnualIncome ?: return
        if (reported.signum() <= 0 || declared <= reported.multiply(INCOME_OUTLIER_MULTIPLIER)) return

        findings += finding(
            code = DECLARED_INCOME_UNUSUALLY_HIGH,
            category = RiskCategory.INCOME_OUTLIER,
            severity = RiskLevel.MEDIUM,
            points = INCOME_OUTLIER_POINTS,
            description = "Declared synthetic annual income exceeds three times employer-reported income.",
            explanation = "The deterministic demo threshold is declared income greater than 3x employer-reported income.",
            action = "Request clarification and have a reviewer compare the synthetic income values.",
            evidence = listOf(
                RiskEvidence(RiskEvidenceField.DECLARED_ANNUAL_INCOME, declared.toPlainString()),
                RiskEvidence(RiskEvidenceField.EMPLOYER_REPORTED_ANNUAL_INCOME, reported.toPlainString()),
            ),
        )
    }

    private fun addMissingProfileInformation(
        profile: CustomerProfile,
        findings: MutableList<RiskFinding>,
    ) {
        val missingFields = buildList {
            if (profile.customerId.isBlank()) add("customerId")
            if (profile.fullName.isBlank()) add("fullName")
            if (profile.emailAddress.isBlank()) add("emailAddress")
            if (profile.phoneNumber.isBlank()) add("phoneNumber")
            if (profile.residentialAddress.isBlank()) add("residentialAddress")
            if (profile.countryCode.isBlank()) add("countryCode")
        }
        if (missingFields.isNotEmpty()) {
            findings += finding(
                code = CUSTOMER_INFORMATION_MISSING,
                category = RiskCategory.MISSING_INFORMATION,
                severity = RiskLevel.LOW,
                points = MISSING_INFORMATION_POINTS,
                description = "One or more critical synthetic customer profile fields are blank.",
                explanation = "Missing profile fields were recorded as data gaps and were not treated as fraud indicators.",
                action = "Request the missing synthetic profile fields before completing review.",
                evidence = missingFields.map { field ->
                    RiskEvidence(RiskEvidenceField.PROFILE_FIELD, field)
                },
            )
        }
    }

    private fun addUpstreamFindings(
        input: RiskIndicatorInput,
        findings: MutableList<RiskFinding>,
    ) {
        val documentFindings = input.documentAssessment?.findings.orEmpty()
        val identityFindings = input.identityAssessment?.findings.orEmpty()
        val total = documentFindings.size + identityFindings.size
        if (total < MULTIPLE_UPSTREAM_FINDINGS_THRESHOLD) return

        val points = if (total >= HIGH_UPSTREAM_FINDINGS_THRESHOLD) {
            HIGH_UPSTREAM_FINDINGS_POINTS
        } else {
            MULTIPLE_UPSTREAM_FINDINGS_POINTS
        }
        val severity = if (total >= HIGH_UPSTREAM_FINDINGS_THRESHOLD) RiskLevel.HIGH else RiskLevel.MEDIUM
        val documentIds = documentFindings.mapNotNull { it.relatedDocumentId }.distinct()
        val upstreamCodes = buildList {
            addAll(documentFindings.map { it.code.name })
            addAll(identityFindings.map { it.code.name })
        }
        findings += finding(
            code = MULTIPLE_UPSTREAM_FINDINGS,
            category = RiskCategory.UPSTREAM_AGENT_FINDINGS,
            severity = severity,
            points = points,
            description = "$total findings were reported by the document and identity agents.",
            explanation = "Multiple upstream findings are grouped as a review signal; their underlying details remain available in their source results.",
            action = "Review the source document and identity findings together before reaching a decision.",
            evidence = listOf(
                RiskEvidence(
                    RiskEvidenceField.DOCUMENT_FINDING_CODES,
                    documentFindings.joinToString(",") { it.code.name }.ifEmpty { "none" },
                ),
                RiskEvidence(
                    RiskEvidenceField.IDENTITY_FINDING_CODES,
                    identityFindings.joinToString(",") { it.code.name }.ifEmpty { "none" },
                ),
                RiskEvidence(RiskEvidenceField.UPSTREAM_FINDING_CODES, upstreamCodes.joinToString(",")),
            ),
            relatedDocumentIds = documentIds,
        )
    }

    private fun finding(
        code: String,
        category: RiskCategory,
        severity: RiskLevel,
        points: Int,
        description: String,
        explanation: String,
        action: String,
        evidence: List<RiskEvidence>,
        relatedDocumentIds: List<String> = emptyList(),
    ): RiskFinding = RiskFinding(
        indicator = RiskIndicator(
            indicatorId = "risk-${code.lowercase(Locale.ROOT)}",
            code = code,
            description = description,
            riskLevel = severity,
            sourceAgent = AgentType.RISK_INDICATOR,
            relatedDocumentIds = relatedDocumentIds,
        ),
        category = category,
        scoreContribution = points,
        evidence = evidence,
        explanation = explanation,
        recommendedNextAction = action,
    )

    private fun failure(
        caseId: String,
        code: RiskAssessmentFailureCode,
        explanation: String,
        action: String,
    ) = RiskIndicatorAssessmentResult.Failure(
        RiskAssessmentFailure(
            caseId = caseId,
            code = code,
            explanation = explanation,
            recommendedNextAction = action,
        ),
    )

    private fun upstreamCaseMismatch(caseId: String, upstreamCaseId: String, agentName: String) = failure(
        caseId = caseId,
        code = RiskAssessmentFailureCode.UPSTREAM_CASE_ID_MISMATCH,
        explanation = "The $agentName result belongs to case '$upstreamCaseId', not '$caseId'.",
        action = "Provide upstream agent results for the same synthetic case and retry the assessment.",
    )

    private fun explanationFor(level: RiskLevel, findings: List<RiskFinding>, score: Int): String = when {
        findings.isEmpty() -> "No configured synthetic risk indicators were triggered. Deterministic score: $score/100."
        else -> "${findings.size} synthetic risk indicator(s) were triggered. Overall level: ${level.name}; deterministic score: $score/100."
    }

    private fun actionFor(level: RiskLevel, findings: List<RiskFinding>): String = when {
        findings.isEmpty() -> "Continue the normal review workflow; this score alone does not approve the case."
        level == RiskLevel.HIGH -> "Route the findings to a qualified human reviewer; do not automatically reject the customer."
        else -> "Review the listed synthetic signals and request clarification where needed; do not make an automatic customer decision."
    }

    private fun String.normalizeOrNull(): String? = trim().split(whitespaceRegex)
        .filter(String::isNotEmpty)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
        .takeIf(String::isNotEmpty)

    private fun EmploymentInformation.hasNoValues(): Boolean =
        declaredOccupation.isNullOrBlank() &&
            employerReportedOccupation.isNullOrBlank() &&
            declaredAnnualIncome == null &&
            employerReportedAnnualIncome == null

    private companion object {
        const val EMPLOYMENT_INFORMATION_INCONSISTENT = "EMPLOYMENT_INFORMATION_INCONSISTENT"
        const val DECLARED_INCOME_UNUSUALLY_HIGH = "DECLARED_INCOME_UNUSUALLY_HIGH"
        const val HIGH_RISK_JURISDICTION_FLAGGED = "HIGH_RISK_JURISDICTION_FLAGGED"
        const val CUSTOMER_INFORMATION_MISSING = "CUSTOMER_INFORMATION_MISSING"
        const val EMPLOYMENT_INFORMATION_MISSING = "EMPLOYMENT_INFORMATION_MISSING"
        const val PREVIOUS_SYNTHETIC_FRAUD_ALERT = "PREVIOUS_SYNTHETIC_FRAUD_ALERT"
        const val MULTIPLE_UPSTREAM_FINDINGS = "MULTIPLE_UPSTREAM_FINDINGS"

        const val EMPLOYMENT_INCONSISTENCY_POINTS = 20
        const val INCOME_OUTLIER_POINTS = 25
        const val HIGH_RISK_JURISDICTION_POINTS = 45
        const val MISSING_INFORMATION_POINTS = 10
        const val SYNTHETIC_FRAUD_ALERT_POINTS = 70
        const val MULTIPLE_UPSTREAM_FINDINGS_THRESHOLD = 2
        const val HIGH_UPSTREAM_FINDINGS_THRESHOLD = 4
        const val MULTIPLE_UPSTREAM_FINDINGS_POINTS = 15
        const val HIGH_UPSTREAM_FINDINGS_POINTS = 30
        const val MEDIUM_RISK_SCORE_THRESHOLD = 20
        const val HIGH_RISK_SCORE_THRESHOLD = 50
        const val MAX_RISK_SCORE = 100
        val INCOME_OUTLIER_MULTIPLIER = BigDecimal("3")
        val whitespaceRegex = Regex("\\s+")
    }
}
