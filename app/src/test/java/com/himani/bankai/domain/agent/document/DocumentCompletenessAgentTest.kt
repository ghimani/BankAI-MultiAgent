package com.himani.bankai.domain.agent.document

import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.FindingSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentCompletenessAgentTest {

    private val agent = DocumentCompletenessAgent()
    private val allRequiredTypes = listOf(
        DocumentType.PAN_CARD,
        DocumentType.IDENTITY_PROOF,
        DocumentType.ADDRESS_PROOF,
        DocumentType.EMPLOYMENT_PROOF,
        DocumentType.PHOTOGRAPH,
    )

    @Test
    fun allDocumentsAvailable_returnsCompleteWithoutFindings() {
        val output = agent.assess(inputWith(allRequiredTypes.mapIndexed(::validDocument)))

        assertEquals(DocumentCompletenessStatus.COMPLETE, output.status)
        assertTrue(output.findings.isEmpty())
    }

    @Test
    fun missingAddressProof_returnsIncompleteAndNamesAddressProof() {
        val submitted = allRequiredTypes.filterNot { it == DocumentType.ADDRESS_PROOF }
            .mapIndexed(::validDocument)

        val output = agent.assess(inputWith(submitted))

        assertEquals(DocumentCompletenessStatus.INCOMPLETE, output.status)
        assertEquals(
            listOf(DocumentCompletenessFindingCode.ADDRESS_PROOF_MISSING),
            output.findings.map { it.code },
        )
        assertEquals(DocumentType.ADDRESS_PROOF, output.findings.single().relatedDocumentType)
        assertTrue(output.findings.single().recommendedNextAction.isNotBlank())
    }

    @Test
    fun multipleMissingDocuments_returnsFindingForEachRequiredType() {
        val submitted = listOf(DocumentType.PAN_CARD, DocumentType.PHOTOGRAPH).mapIndexed(::validDocument)

        val output = agent.assess(inputWith(submitted))

        assertEquals(DocumentCompletenessStatus.INCOMPLETE, output.status)
        assertEquals(
            setOf(
                DocumentCompletenessFindingCode.IDENTITY_PROOF_MISSING,
                DocumentCompletenessFindingCode.ADDRESS_PROOF_MISSING,
                DocumentCompletenessFindingCode.EMPLOYMENT_PROOF_MISSING,
            ),
            output.findings.map { it.code }.toSet(),
        )
    }

    @Test
    fun invalidDocumentMetadata_returnsInvalidWithSpecificFindings() {
        val output = agent.assess(
            inputWith(
                listOf(
                    DocumentCompletenessDocument(
                        documentId = "synthetic-doc-missing-type",
                        documentType = null,
                        fileReference = "synthetic://doc/1",
                    ),
                    DocumentCompletenessDocument(
                        documentId = "synthetic-doc-empty-reference",
                        documentType = DocumentType.ADDRESS_PROOF,
                        fileReference = "   ",
                    ),
                ),
            ),
        )

        assertEquals(DocumentCompletenessStatus.INVALID, output.status)
        assertTrue(output.findings.any { it.code == DocumentCompletenessFindingCode.DOCUMENT_TYPE_MISSING })
        assertTrue(output.findings.any { it.code == DocumentCompletenessFindingCode.FILE_REFERENCE_EMPTY })
        assertTrue(output.findings.all { it.severity == FindingSeverity.CRITICAL || it.severity == FindingSeverity.HIGH })
        assertTrue(output.findings.all { it.recommendedNextAction.isNotBlank() })
    }

    @Test
    fun emptyDocumentList_returnsIncompleteWithAllRequiredDocumentsMissing() {
        val output = agent.assess(inputWith(emptyList()))

        assertEquals(DocumentCompletenessStatus.INCOMPLETE, output.status)
        assertEquals(5, output.findings.size)
        assertTrue(output.findings.all { it.relatedDocumentId == null })
    }

    @Test
    fun blankCaseId_returnsInvalidFailureFinding() {
        val output = agent.assess(DocumentCompletenessInput(caseId = " ", documents = emptyList()))

        assertEquals(DocumentCompletenessStatus.INVALID, output.status)
        assertEquals(DocumentCompletenessFindingCode.CASE_ID_MISSING, output.findings.single().code)
    }

    private fun inputWith(documents: List<DocumentCompletenessDocument>) =
        DocumentCompletenessInput(caseId = "synthetic-case-001", documents = documents)

    private fun validDocument(index: Int, type: DocumentType) = DocumentCompletenessDocument(
        documentId = "synthetic-doc-${index + 1}",
        documentType = type,
        fileReference = "synthetic://case-001/document-${index + 1}",
    )
}
