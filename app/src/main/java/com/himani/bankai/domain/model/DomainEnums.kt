package com.himani.bankai.domain.model

/** The amount of human oversight applied to a case review. */
enum class AutonomyMode {
    HUMAN_APPROVAL_MODE,
    EXCEPTION_ONLY_MODE,
    HUMAN_APPROVAL_REQUIRED,
    HUMAN_REVIEW_ONLY_ON_EXCEPTION,
}

/** Overall lifecycle of an onboarding case. */
enum class WorkflowState {
    RECEIVED,
    ANALYZING,
    PENDING_HUMAN_REVIEW,
    APPROVED,
    REJECTED,
    COMPLETED,
    FAILED,
}

/** Execution state of an individual agent. */
enum class AgentStatus {
    NOT_STARTED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    SKIPPED,
}

enum class AgentType {
    DOCUMENT_COMPLETENESS,
    IDENTITY_CONSISTENCY,
    RISK_INDICATOR,
    RECOMMENDATION,
}

enum class FindingSeverity {
    INFO,
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

enum class DocumentType {
    PAN_CARD,
    IDENTITY_PROOF,
    ADDRESS_PROOF,
    EMPLOYMENT_PROOF,
    PHOTOGRAPH,
    IDENTITY_DOCUMENT,
    PROOF_OF_ADDRESS,
    PROOF_OF_INCOME,
    TAX_DOCUMENT,
    OTHER,
}

enum class DocumentStatus {
    EXPECTED,
    RECEIVED,
    VERIFIED,
    REJECTED,
}

enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

enum class RecommendationDecision {
    APPROVE,
    REQUEST_MORE_INFORMATION,
    MANUAL_REVIEW,
    ESCALATE,
    ESCALATE_FOR_REVIEW,
    DECLINE,
}
