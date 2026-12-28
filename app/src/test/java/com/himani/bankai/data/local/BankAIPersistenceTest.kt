package com.himani.bankai.data.local

import android.content.Context
import androidx.room.Room
import com.himani.bankai.data.repository.RoomAgentExecutionAuditRepository
import com.himani.bankai.data.repository.RoomAutonomyModeHistoryRepository
import com.himani.bankai.data.repository.RoomAutonomyWorkflowPersistence
import com.himani.bankai.data.repository.RoomHumanApprovalAuditRepository
import com.himani.bankai.data.repository.RoomOnboardingCaseRepository
import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.SupportingDocument
import com.himani.bankai.domain.model.WorkflowState
import com.himani.bankai.domain.orchestration.OnboardingReviewInput
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowErrorCode
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowService
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalDecision
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalResponse
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BankAIPersistenceTest {
    private lateinit var context: Context
    private lateinit var database: BankAIDatabase

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, BankAIDatabase::class.java)
            .allowMainThreadQueries()
            .addMigrations(BankAIDatabase.MIGRATION_1_2)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun insertAndRetrieveOnboardingCase() = runBlocking {
        val repository = caseRepository()
        assertTrue(repository.insertIfAbsent(caseEntity()))
        assertEquals("synthetic-case-store", repository.getCaseById(CASE_ID)?.caseId)
        assertEquals(CASE_ID, repository.observeCaseById(CASE_ID).first()?.caseId)
    }

    @Test
    fun updateOnboardingCase() = runBlocking {
        val repository = caseRepository()
        repository.insertIfAbsent(caseEntity())
        assertTrue(repository.update(caseEntity().copy(workflowStatus = "COMPLETED", recommendation = "APPROVE")))
        assertEquals("APPROVE", repository.getCaseById(CASE_ID)?.recommendation)
    }

    @Test
    fun insertAndRetrieveAgentAuditByCaseId() = runBlocking {
        caseRepository().insertIfAbsent(caseEntity())
        val repository = agentRepository()
        repository.insert(agentAudit("DOCUMENT_COMPLETENESS"))
        assertEquals("DOCUMENT_COMPLETENESS", repository.getByCaseId(CASE_ID).single().agentName)
    }

    @Test
    fun insertAndRetrieveHumanApprovalHistory() = runBlocking {
        caseRepository().insertIfAbsent(caseEntity())
        val repository = approvalRepository()
        repository.insertIfAbsent(approvalAudit())
        assertEquals("synthetic-reviewer-01", repository.getByCaseId(CASE_ID).single().reviewerId)
        assertTrue(repository.hasRequest("approval:$CASE_ID"))
    }

    @Test
    fun insertAndRetrieveAutonomyModeHistory() = runBlocking {
        caseRepository().insertIfAbsent(caseEntity())
        val repository = modeRepository()
        repository.insert(modeAudit("MODE_SELECTED"))
        assertEquals("EXCEPTION_ONLY_MODE", repository.getByCaseId(CASE_ID).single().autonomyMode)
        assertEquals(1, repository.observeByCaseId(CASE_ID).first().size)
    }

    @Test
    fun duplicateCaseSubmissionIsPreventedByPersistentPrimaryKey() = runBlocking {
        val persistence = RoomAutonomyWorkflowPersistence(database)
        assertTrue(persistence.beginWorkflow(CASE_ID, AutonomyMode.EXCEPTION_ONLY_MODE, NOW))
        assertFalse(persistence.beginWorkflow(CASE_ID, AutonomyMode.EXCEPTION_ONLY_MODE, NOW))
    }

    @Test
    fun caseAndAuditRowsSurviveDatabaseRecreation() = runBlocking {
        val fileName = "persistence-reopen-test.db"
        context.deleteDatabase(fileName)
        val first = Room.databaseBuilder(context, BankAIDatabase::class.java, fileName).build()
        first.onboardingCaseDao().insertIfAbsent(caseEntity())
        first.agentExecutionAuditDao().insert(agentAudit("RISK_INDICATOR"))
        first.humanApprovalAuditDao().insertIfAbsent(approvalAudit())
        first.autonomyModeAuditDao().insert(modeAudit("MODE_SELECTED"))
        first.close()
        val reopened = Room.databaseBuilder(context, BankAIDatabase::class.java, fileName).build()
        try {
            assertNotNull(reopened.onboardingCaseDao().getById(CASE_ID))
            assertEquals(1, reopened.agentExecutionAuditDao().getByCaseId(CASE_ID).size)
            assertEquals(1, reopened.humanApprovalAuditDao().getByCaseId(CASE_ID).size)
            assertEquals(1, reopened.autonomyModeAuditDao().getByCaseId(CASE_ID).size)
        } finally {
            reopened.close()
            context.deleteDatabase(fileName)
        }
    }

    @Test
    fun repositoryObservablesReflectInsertedRecords() = runBlocking {
        val repository = caseRepository()
        repository.insertIfAbsent(caseEntity())
        assertEquals(1, repository.observeAllCases().first().size)
        assertTrue(repository.deleteDemoCase(CASE_ID))
        assertTrue(repository.observeAllCases().first().isEmpty())
    }

    @Test
    fun failedWorkflowPreservesAgentAuditsAndFailureStatus() = runBlocking {
        val failedOrchestrator = com.himani.bankai.domain.orchestration.AgentStep<OnboardingReviewInput, com.himani.bankai.domain.orchestration.OnboardingReviewResult> { input ->
            val partial = com.himani.bankai.domain.orchestration.OnboardingOrchestrator().review(input)
            partial.copy(
                workflowStatus = com.himani.bankai.domain.orchestration.OnboardingWorkflowStatus.FAILED,
                errorDetails = partial.errorDetails + com.himani.bankai.domain.orchestration.OrchestrationError(
                    code = com.himani.bankai.domain.orchestration.OrchestrationErrorCode.AGENT_EXECUTION_FAILED,
                    agentName = com.himani.bankai.domain.model.AgentType.RISK_INDICATOR,
                    message = "Synthetic test failure after earlier agent records.",
                    recommendedNextAction = "Inspect the synthetic test failure.",
                ),
            )
        }
        val service = AutonomyWorkflowService(
            orchestrator = failedOrchestrator,
            persistence = RoomAutonomyWorkflowPersistence(database),
        )
        val result = service.executePersisted(reviewInput(), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals("synthetic-case-store", result.caseId)
        assertEquals(com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowStatus.MANUAL_REVIEW_REQUIRED, result.workflowStatus)
        val stored = caseRepository().getCaseById(CASE_ID)
        assertNotNull(stored)
        assertEquals(result.workflowStatus.name, stored?.workflowStatus)
        assertTrue(agentRepository().getByCaseId(CASE_ID).isNotEmpty())
    }

    @Test
    fun workflowSubmissionAfterRecreationIsStillDuplicate() = runBlocking {
        val fileName = "workflow-recreation-test.db"
        context.deleteDatabase(fileName)
        database.close()
        database = Room.databaseBuilder(context, BankAIDatabase::class.java, fileName).build()
        val persistence = RoomAutonomyWorkflowPersistence(database)
        assertTrue(persistence.beginWorkflow(CASE_ID, AutonomyMode.EXCEPTION_ONLY_MODE, NOW))
        database.close()
        database = Room.databaseBuilder(context, BankAIDatabase::class.java, fileName).build()
        val service = AutonomyWorkflowService(persistence = RoomAutonomyWorkflowPersistence(database))
        val result = service.executePersisted(reviewInput(), AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(AutonomyWorkflowErrorCode.DUPLICATE_CASE_SUBMISSION, result.error?.code)
        database.close()
        context.deleteDatabase(fileName)
        database = Room.inMemoryDatabaseBuilder(context, BankAIDatabase::class.java).allowMainThreadQueries().build()
    }

    @Test
    fun multipleAgentAuditRecordsCanBelongToOneCase() = runBlocking {
        caseRepository().insertIfAbsent(caseEntity())
        agentRepository().insertAll(listOf(agentAudit("DOCUMENT"), agentAudit("IDENTITY"), agentAudit("RISK")))
        assertEquals(3, agentRepository().getByCaseId(CASE_ID).size)
    }

    @Test
    fun migrationOneToTwoAddsFailureColumnWithoutDroppingCase() = runBlocking {
        val fileName = "migration-test.db"
        context.deleteDatabase(fileName)
        val old = context.openOrCreateDatabase(fileName, Context.MODE_PRIVATE, null)
        old.execSQL("CREATE TABLE onboarding_cases (caseId TEXT NOT NULL PRIMARY KEY, workflowStatus TEXT NOT NULL, recommendation TEXT, autonomyMode TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, explanation TEXT)")
        old.execSQL("CREATE INDEX index_onboarding_cases_workflowStatus ON onboarding_cases(workflowStatus)")
        old.execSQL("INSERT INTO onboarding_cases VALUES ('$CASE_ID', 'COMPLETED', 'APPROVE', 'EXCEPTION_ONLY_MODE', 1, 1, 'Synthetic case')")
        createV1AuditTables(old)
        old.version = 1
        old.close()
        val migrated = Room.databaseBuilder(context, BankAIDatabase::class.java, fileName)
            .addMigrations(BankAIDatabase.MIGRATION_1_2).build()
        try {
            val row = migrated.onboardingCaseDao().getById(CASE_ID)
            assertEquals("APPROVE", row?.recommendation)
            assertEquals(null, row?.lastError)
        } finally {
            migrated.close()
            context.deleteDatabase(fileName)
        }
    }

    @Test
    fun persistedReviewerDecisionIsAuditedAndDuplicateSubmissionRejected() = runBlocking {
        val service = AutonomyWorkflowService(persistence = RoomAutonomyWorkflowPersistence(database))
        val pending = service.executePersisted(reviewInput(AutonomyMode.HUMAN_APPROVAL_MODE), AutonomyMode.HUMAN_APPROVAL_MODE)
        val response = HumanApprovalResponse(CASE_ID, HumanApprovalDecision.APPROVE, "synthetic-reviewer-01", "Synthetic note", NOW)
        val result = service.submitHumanDecisionPersisted(pending, response)
        assertTrue(result is com.himani.bankai.domain.workflow.autonomy.HumanApprovalSubmissionResult.Success)
        assertEquals(1, approvalRepository().getByCaseId(CASE_ID).size)
        assertEquals("synthetic-reviewer-01", approvalRepository().getByCaseId(CASE_ID).single().reviewerId)
        assertEquals(AutonomyWorkflowErrorCode.DUPLICATE_APPROVAL_SUBMISSION,
            (service.submitHumanDecisionPersisted(pending, response) as com.himani.bankai.domain.workflow.autonomy.HumanApprovalSubmissionResult.Failure).error.code)
    }

    private fun createV1AuditTables(db: android.database.sqlite.SQLiteDatabase) {
        db.execSQL("CREATE TABLE agent_execution_audits (recordId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, caseId TEXT NOT NULL, agentName TEXT NOT NULL, executionStatus TEXT NOT NULL, inputSummary TEXT NOT NULL, outputSummary TEXT, findingsCount INTEGER NOT NULL, errorMessage TEXT, createdAtEpochMillis INTEGER NOT NULL, FOREIGN KEY(caseId) REFERENCES onboarding_cases(caseId) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX index_agent_execution_audits_caseId ON agent_execution_audits(caseId)")
        db.execSQL("CREATE INDEX index_agent_execution_audits_caseId_createdAtEpochMillis ON agent_execution_audits(caseId, createdAtEpochMillis)")
        db.execSQL("CREATE TABLE human_approval_audits (recordId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, requestId TEXT NOT NULL, caseId TEXT NOT NULL, reviewerId TEXT NOT NULL, reviewerDecision TEXT NOT NULL, reviewerComments TEXT, originalRecommendation TEXT NOT NULL, approvalStatus TEXT NOT NULL, workflowStatus TEXT NOT NULL, explanation TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, FOREIGN KEY(caseId) REFERENCES onboarding_cases(caseId) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE UNIQUE INDEX index_human_approval_audits_requestId ON human_approval_audits(requestId)")
        db.execSQL("CREATE INDEX index_human_approval_audits_caseId_createdAtEpochMillis ON human_approval_audits(caseId, createdAtEpochMillis)")
        db.execSQL("CREATE TABLE autonomy_mode_audits (recordId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, caseId TEXT NOT NULL, autonomyMode TEXT NOT NULL, eventType TEXT NOT NULL, workflowStatus TEXT NOT NULL, recommendation TEXT, humanApprovalRequired INTEGER NOT NULL, explanation TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, FOREIGN KEY(caseId) REFERENCES onboarding_cases(caseId) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX index_autonomy_mode_audits_caseId_createdAtEpochMillis ON autonomy_mode_audits(caseId, createdAtEpochMillis)")
    }

    private fun caseRepository() = RoomOnboardingCaseRepository(database.onboardingCaseDao())
    private fun agentRepository() = RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao())
    private fun approvalRepository() = RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao())
    private fun modeRepository() = RoomAutonomyModeHistoryRepository(database.autonomyModeAuditDao())

    private fun caseEntity() = OnboardingCaseEntity(CASE_ID, "IN_PROGRESS", null, "EXCEPTION_ONLY_MODE", 1, 1, "Synthetic")
    private fun agentAudit(agent: String) = AgentExecutionAuditEntity(caseId = CASE_ID, agentName = agent, executionStatus = "SUCCEEDED", inputSummary = "synthetic input count only", outputSummary = "COMPLETE", findingsCount = 0, errorMessage = null, createdAtEpochMillis = 1)
    private fun approvalAudit() = HumanApprovalAuditEntity(requestId = "approval:$CASE_ID", caseId = CASE_ID, reviewerId = "synthetic-reviewer-01", reviewerDecision = "APPROVE", reviewerComments = "Synthetic note", originalRecommendation = "APPROVE", approvalStatus = "APPROVED", workflowStatus = "APPROVED_BY_HUMAN", explanation = "Synthetic decision", createdAtEpochMillis = 2)
    private fun modeAudit(event: String) = AutonomyModeAuditEntity(caseId = CASE_ID, autonomyMode = "EXCEPTION_ONLY_MODE", eventType = event, workflowStatus = "IN_PROGRESS", recommendation = null, humanApprovalRequired = false, explanation = "Synthetic mode record", createdAtEpochMillis = 1)

    private fun reviewInput(mode: AutonomyMode = AutonomyMode.EXCEPTION_ONLY_MODE): OnboardingReviewInput {
        val profile = CustomerProfile("synthetic-customer-store", "Synthetic Customer", LocalDate.of(1990, 1, 1), "customer@example.test", "+1 555 010 0001", "1 Demo Road", "US")
        val docs = DocumentType.entries.mapIndexed { index, type -> SupportingDocument("synthetic-doc-$index", type, DocumentStatus.RECEIVED, NOW, "synthetic://document/$index") }
        val case = OnboardingCase(
            caseId = CASE_ID,
            customerProfile = profile,
            supportingDocuments = docs,
            autonomyMode = mode,
            workflowState = WorkflowState.RECEIVED,
            createdAt = NOW,
            updatedAt = NOW,
        )
        return OnboardingReviewInput(
            case,
            IdentityEvidence("synthetic-identity", profile.fullName, profile.dateOfBirth, profile.residentialAddress, profile.emailAddress, profile.phoneNumber, profile.countryCode),
            EmploymentInformation("Synthetic analyst", "Synthetic analyst", BigDecimal("40000"), BigDecimal("40000")),
        )
    }

    private companion object {
        const val CASE_ID = "synthetic-case-store"
        val NOW = Instant.parse("2026-02-03T10:15:30Z")
    }
}
