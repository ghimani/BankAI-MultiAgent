package com.himani.bankai.domain.agent.document

import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.FindingSeverity
import com.himani.bankai.domain.model.SupportingDocument

/** Raw document metadata supplied to the completeness assessment. */
data class DocumentCompletenessInput(
    val caseId: String,
    val documents: List<DocumentCompletenessDocument>,
)

/** Allows incomplete intake metadata to be represented and reported as a finding. */
data class DocumentCompletenessDocument(
    val documentId: String,
    val documentType: DocumentType?,
    val fileReference: String?,
) {
    companion object {
        fun from(document: SupportingDocument): DocumentCompletenessDocument =
            DocumentCompletenessDocument(
                documentId = document.documentId,
                documentType = document.documentType,
                fileReference = document.syntheticReference,
            )
    }
}

enum class DocumentCompletenessStatus {
    COMPLETE,
    INCOMPLETE,
    INVALID,
}

enum class DocumentCompletenessFindingCode {
    CASE_ID_MISSING,
    DOCUMENT_ID_MISSING,
    DOCUMENT_TYPE_MISSING,
    FILE_REFERENCE_EMPTY,
    PAN_CARD_MISSING,
    IDENTITY_PROOF_MISSING,
    ADDRESS_PROOF_MISSING,
    EMPLOYMENT_PROOF_MISSING,
    PHOTOGRAPH_MISSING,
}

/** One deterministic, reviewable outcome from a completeness rule. */
data class DocumentCompletenessFinding(
    val code: DocumentCompletenessFindingCode,
    val severity: FindingSeverity,
    val description: String,
    val relatedDocumentId: String? = null,
    val relatedDocumentType: DocumentType? = null,
    val recommendedNextAction: String,
)

data class DocumentCompletenessOutput(
    val caseId: String,
    val status: DocumentCompletenessStatus,
    val findings: List<DocumentCompletenessFinding>,
)
