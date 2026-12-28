package com.himani.bankai.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Stores only synthetic case workflow metadata; no customer profile or document contents. */
@Entity(
    tableName = "onboarding_cases",
    indices = [Index(value = ["workflowStatus"])],
)
data class OnboardingCaseEntity(
    @PrimaryKey val caseId: String,
    val workflowStatus: String,
    val recommendation: String?,
    val autonomyMode: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val explanation: String?,
    /** Added in schema version 2 for recoverable failure summaries. */
    val lastError: String? = null,
)

@Entity(
    tableName = "agent_execution_audits",
    foreignKeys = [
        ForeignKey(
            entity = OnboardingCaseEntity::class,
            parentColumns = ["caseId"],
            childColumns = ["caseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["caseId"]), Index(value = ["caseId", "createdAtEpochMillis"])],
)
data class AgentExecutionAuditEntity(
    @PrimaryKey(autoGenerate = true) val recordId: Long = 0,
    val caseId: String,
    val agentName: String,
    val executionStatus: String,
    val inputSummary: String,
    val outputSummary: String?,
    val findingsCount: Int,
    val errorMessage: String?,
    val createdAtEpochMillis: Long,
)

@Entity(
    tableName = "human_approval_audits",
    foreignKeys = [
        ForeignKey(
            entity = OnboardingCaseEntity::class,
            parentColumns = ["caseId"],
            childColumns = ["caseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["caseId", "createdAtEpochMillis"]),
        Index(value = ["requestId"], unique = true),
    ],
)
data class HumanApprovalAuditEntity(
    @PrimaryKey(autoGenerate = true) val recordId: Long = 0,
    val requestId: String,
    val caseId: String,
    val reviewerId: String,
    val reviewerDecision: String,
    val reviewerComments: String?,
    val originalRecommendation: String,
    val approvalStatus: String,
    val workflowStatus: String,
    val explanation: String,
    val createdAtEpochMillis: Long,
)

@Entity(
    tableName = "autonomy_mode_audits",
    foreignKeys = [
        ForeignKey(
            entity = OnboardingCaseEntity::class,
            parentColumns = ["caseId"],
            childColumns = ["caseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["caseId", "createdAtEpochMillis"])],
)
data class AutonomyModeAuditEntity(
    @PrimaryKey(autoGenerate = true) val recordId: Long = 0,
    val caseId: String,
    val autonomyMode: String,
    val eventType: String,
    val workflowStatus: String,
    val recommendation: String?,
    val humanApprovalRequired: Boolean,
    val explanation: String,
    val createdAtEpochMillis: Long,
)
