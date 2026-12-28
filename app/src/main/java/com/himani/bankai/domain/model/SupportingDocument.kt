package com.himani.bankai.domain.model

import java.time.Instant

/** A document record attached to a synthetic onboarding case. */
data class SupportingDocument(
    val documentId: String,
    val documentType: DocumentType,
    val status: DocumentStatus,
    val receivedAt: Instant? = null,
    /** Opaque synthetic reference; this model does not contain document image bytes. */
    val syntheticReference: String? = null,
)
