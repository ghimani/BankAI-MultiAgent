package com.himani.bankai.domain.agent.document

import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.FindingSeverity

/**
 * Checks only whether required synthetic document categories have usable metadata.
 * It does not inspect file contents or claim OCR, identity, or authenticity verification.
 */
class DocumentCompletenessAgent {

    fun assess(input: DocumentCompletenessInput): DocumentCompletenessOutput {
        val findings = mutableListOf<DocumentCompletenessFinding>()
        val caseId = input.caseId.trim()

        if (caseId.isEmpty()) {
            findings += DocumentCompletenessFinding(
                code = DocumentCompletenessFindingCode.CASE_ID_MISSING,
                severity = FindingSeverity.CRITICAL,
                description = "The onboarding case identifier is missing.",
                recommendedNextAction = "Provide a non-empty synthetic case identifier and retry the assessment.",
            )
            return DocumentCompletenessOutput(
                caseId = input.caseId,
                status = DocumentCompletenessStatus.INVALID,
                findings = findings,
            )
        }

        val usableDocumentTypes = mutableSetOf<DocumentType>()
        input.documents.forEach { document ->
            var metadataIsValid = true

            if (document.documentId.isBlank()) {
                metadataIsValid = false
                findings += DocumentCompletenessFinding(
                    code = DocumentCompletenessFindingCode.DOCUMENT_ID_MISSING,
                    severity = FindingSeverity.CRITICAL,
                    description = "A submitted document has no document identifier.",
                    relatedDocumentType = document.documentType,
                    recommendedNextAction = "Assign a unique synthetic document identifier and resubmit its metadata.",
                )
            }

            if (document.documentType == null) {
                metadataIsValid = false
                findings += DocumentCompletenessFinding(
                    code = DocumentCompletenessFindingCode.DOCUMENT_TYPE_MISSING,
                    severity = FindingSeverity.CRITICAL,
                    description = "The submitted document type is missing.",
                    relatedDocumentId = document.documentId.takeIf(String::isNotBlank),
                    recommendedNextAction = "Select the document category that matches this synthetic submission.",
                )
            }

            if (document.fileReference.isNullOrBlank()) {
                metadataIsValid = false
                findings += DocumentCompletenessFinding(
                    code = DocumentCompletenessFindingCode.FILE_REFERENCE_EMPTY,
                    severity = FindingSeverity.CRITICAL,
                    description = "The submitted document has an empty file reference.",
                    relatedDocumentId = document.documentId.takeIf(String::isNotBlank),
                    relatedDocumentType = document.documentType,
                    recommendedNextAction = "Attach a non-empty synthetic file reference and resubmit the document metadata.",
                )
            }

            if (metadataIsValid) {
                usableDocumentTypes += checkNotNull(document.documentType)
            }
        }

        requiredDocuments.forEach { (documentType, missingCode) ->
            if (documentType !in usableDocumentTypes) {
                findings += DocumentCompletenessFinding(
                    code = missingCode,
                    severity = FindingSeverity.HIGH,
                    description = "Required document ${documentType.displayName} is missing or has unusable metadata.",
                    relatedDocumentType = documentType,
                    recommendedNextAction = "Request a valid ${documentType.displayName} submission with a file reference.",
                )
            }
        }

        val status = when {
            findings.any { it.severity == FindingSeverity.CRITICAL } -> DocumentCompletenessStatus.INVALID
            findings.isNotEmpty() -> DocumentCompletenessStatus.INCOMPLETE
            else -> DocumentCompletenessStatus.COMPLETE
        }

        return DocumentCompletenessOutput(
            caseId = caseId,
            status = status,
            findings = findings,
        )
    }

    private companion object {
        val requiredDocuments = listOf(
            DocumentType.PAN_CARD to DocumentCompletenessFindingCode.PAN_CARD_MISSING,
            DocumentType.IDENTITY_PROOF to DocumentCompletenessFindingCode.IDENTITY_PROOF_MISSING,
            DocumentType.ADDRESS_PROOF to DocumentCompletenessFindingCode.ADDRESS_PROOF_MISSING,
            DocumentType.EMPLOYMENT_PROOF to DocumentCompletenessFindingCode.EMPLOYMENT_PROOF_MISSING,
            DocumentType.PHOTOGRAPH to DocumentCompletenessFindingCode.PHOTOGRAPH_MISSING,
        )

        val DocumentType.displayName: String
            get() = name.lowercase().replace('_', ' ')
    }
}
