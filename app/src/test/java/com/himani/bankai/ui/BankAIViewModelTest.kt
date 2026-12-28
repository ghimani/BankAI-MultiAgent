package com.himani.bankai.ui

import android.content.Context
import androidx.room.Room
import com.himani.bankai.data.local.BankAIDatabase
import com.himani.bankai.data.local.OnboardingCaseEntity
import com.himani.bankai.data.repository.RoomAgentExecutionAuditRepository
import com.himani.bankai.data.repository.RoomAutonomyModeHistoryRepository
import com.himani.bankai.data.repository.RoomAutonomyWorkflowPersistence
import com.himani.bankai.data.repository.RoomHumanApprovalAuditRepository
import com.himani.bankai.data.repository.RoomOnboardingCaseRepository
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowStatus
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalDecision
import java.time.Instant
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
import org.robolectric.Shadows.shadowOf
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
class BankAIViewModelTest {
    private lateinit var context: Context
    private lateinit var database: BankAIDatabase
    private lateinit var viewModel: BankAIViewModel
    private lateinit var cases: RoomOnboardingCaseRepository
    private lateinit var agentAudits: RoomAgentExecutionAuditRepository
    private lateinit var approvalAudits: RoomHumanApprovalAuditRepository
    private lateinit var autonomyHistory: RoomAutonomyModeHistoryRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        database = Room.inMemoryDatabaseBuilder(context, BankAIDatabase::class.java)
            .allowMainThreadQueries().build()
        cases = RoomOnboardingCaseRepository(database.onboardingCaseDao())
        agentAudits = RoomAgentExecutionAuditRepository(database.agentExecutionAuditDao())
        approvalAudits = RoomHumanApprovalAuditRepository(database.humanApprovalAuditDao())
        autonomyHistory = RoomAutonomyModeHistoryRepository(database.autonomyModeAuditDao())
        viewModel = BankAIViewModel(
            cases,
            agentAudits,
            approvalAudits,
            autonomyHistory,
            com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowService(
                persistence = RoomAutonomyWorkflowPersistence(database),
            ),
        )
    }

    @After
    fun tearDown() { database.close() }

    @Test
    fun caseCreationFormStartsWithExpectedDefaults() {
        assertEquals(CaseCreationForm(), viewModel.caseCreationForm.value)
    }

    @Test
    fun caseCreationFormFieldUpdatesArePublished() {
        viewModel.updateCaseCreationForm { it.copy(caseId = "DEMO-STATE", customerName = "Synthetic Person") }
        assertEquals("DEMO-STATE", viewModel.caseCreationForm.value.caseId)
        assertEquals("Synthetic Person", viewModel.caseCreationForm.value.customerName)
    }

    @Test
    fun caseCreationFormStateSurvivesScreenRecreationWithSameViewModel() {
        val saved = validForm("DEMO-RESTORE").copy(address = "77 Synthetic Way")
        viewModel.updateCaseCreationForm { saved }
        // The Compose destination can leave and return; the activity-scoped ViewModel retains the form.
        assertEquals(saved, viewModel.caseCreationForm.value)
    }

    @Test
    fun dashboardViewModelLoadsCasesFromRoom() {
        kotlinx.coroutines.runBlocking { cases.insertIfAbsent(caseEntity("DEMO-DASH")) }
        await { viewModel.onboardingCases.value.any { it.caseId == "DEMO-DASH" } }
        assertEquals(1, viewModel.onboardingCases.value.size)
    }

    @Test
    fun newCaseValidationReportsRequiredAndInvalidFields() {
        val result = viewModel.validate(CaseCreationForm(caseId = "!", monthlyIncome = "-5"))
        assertFalse(result.isValid)
        assertTrue(result.errors.containsKey("caseId"))
        assertTrue(result.errors.containsKey("customerName"))
        assertTrue(result.errors.containsKey("dateOfBirth"))
        assertTrue(result.errors.containsKey("monthlyIncome"))
    }

    @Test
    fun caseCreationStoresIntakeAndRunsWorkflow() {
        submit(validForm("DEMO-CREATE"))
        await { viewModel.currentWorkflow.value?.caseId == "DEMO-CREATE" && !viewModel.isLoading.value }
        assertNotNull(viewModel.currentWorkflow.value?.orchestrationResult)
        assertEquals("DEMO-CREATE", kotlinx.coroutines.runBlocking { cases.getCaseById("DEMO-CREATE") }?.caseId)
    }

    @Test
    fun navigationRoutesCarrySelectedCaseId() {
        assertEquals("case/DEMO-1", BankAiRoutes.caseDetails("DEMO-1"))
        assertEquals("case/DEMO-1/documents", BankAiRoutes.documents("DEMO-1"))
        assertEquals("case/DEMO-1/approval", BankAiRoutes.approval("DEMO-1"))
        assertEquals("audits/DEMO-1", BankAiRoutes.auditDetails("DEMO-1"))
    }

    @Test
    fun agentResultsAreAvailableInPresentationState() {
        submit(validForm("DEMO-AGENTS"))
        await { viewModel.currentWorkflow.value?.caseId == "DEMO-AGENTS" && !viewModel.isLoading.value }
        val result = viewModel.currentWorkflow.value?.orchestrationResult
        assertNotNull(result?.documentAgentResult)
        assertNotNull(result?.identityAgentResult)
        assertNotNull(result?.riskAgentResult)
        assertNotNull(result?.recommendationAgentResult)
    }

    @Test
    fun recommendationDisplayStateIncludesFinalDecision() {
        submit(validForm("DEMO-RECOMMEND"))
        await { viewModel.currentWorkflow.value?.caseId == "DEMO-RECOMMEND" && !viewModel.isLoading.value }
        assertNotNull(viewModel.currentWorkflow.value?.auditRecord?.originalRecommendation)
        assertNotNull(viewModel.currentWorkflow.value?.orchestrationResult?.finalRecommendation)
    }

    @Test
    fun humanApprovalSubmissionPersistsReviewerDecision() {
        viewModel.selectAutonomyMode(AutonomyMode.HUMAN_APPROVAL_MODE)
        submit(validForm("DEMO-APPROVAL"))
        await { viewModel.currentWorkflow.value?.caseId == "DEMO-APPROVAL" && !viewModel.isLoading.value }
        viewModel.submitHumanDecision("reviewer-demo-01", "Synthetic review complete", HumanApprovalDecision.APPROVE)
        await { viewModel.currentWorkflow.value?.workflowStatus == AutonomyWorkflowStatus.APPROVED_BY_HUMAN && !viewModel.isLoading.value }
        assertEquals(1, kotlinx.coroutines.runBlocking { approvalAudits.getByCaseId("DEMO-APPROVAL").size })
    }

    @Test
    fun autonomyModeSelectionIsExplicit() {
        viewModel.selectAutonomyMode(AutonomyMode.EXCEPTION_ONLY_MODE)
        assertEquals(AutonomyMode.EXCEPTION_ONLY_MODE, viewModel.selectedMode.value)
        viewModel.selectAutonomyMode(AutonomyMode.HUMAN_APPROVAL_MODE)
        assertEquals(AutonomyMode.HUMAN_APPROVAL_MODE, viewModel.selectedMode.value)
    }

    @Test
    fun auditHistoryLoadsPersistentAgentAndModeRecords() {
        kotlinx.coroutines.runBlocking {
            cases.insertIfAbsent(caseEntity("DEMO-AUDIT"))
            agentAudits.insert(com.himani.bankai.data.local.AgentExecutionAuditEntity(caseId = "DEMO-AUDIT", agentName = "DOCUMENT_COMPLETENESS", executionStatus = "SUCCEEDED", inputSummary = "synthetic", outputSummary = "COMPLETE", findingsCount = 0, errorMessage = null, createdAtEpochMillis = 1))
            autonomyHistory.insert(com.himani.bankai.data.local.AutonomyModeAuditEntity(caseId = "DEMO-AUDIT", autonomyMode = AutonomyMode.EXCEPTION_ONLY_MODE.name, eventType = "MODE_SELECTED", workflowStatus = "IN_PROGRESS", recommendation = null, humanApprovalRequired = false, explanation = "Synthetic", createdAtEpochMillis = 1))
        }
        viewModel.loadAuditHistory("DEMO-AUDIT")
        await { !viewModel.auditState.value.isLoading && viewModel.auditState.value.case != null }
        assertEquals(1, viewModel.auditState.value.agentExecutions.size)
        assertEquals(1, viewModel.auditState.value.autonomyHistory.size)
    }

    @Test
    fun loadingAndDuplicateCaseErrorsArePresentedWithoutCrash() {
        val invalid = validForm("bad id!")
        viewModel.updateCaseCreationForm { invalid }
        viewModel.createCase()
        assertTrue(viewModel.validation.value.errors.containsKey("caseId"))
        submit(validForm("DEMO-DUP"))
        await { viewModel.currentWorkflow.value?.caseId == "DEMO-DUP" && !viewModel.isLoading.value }
        submit(validForm("DEMO-DUP"))
        await { viewModel.message.value?.contains("already exists") == true && !viewModel.isLoading.value }
        assertEquals("DEMO-DUP", viewModel.currentWorkflow.value?.caseId)
    }

    private fun validForm(caseId: String) = CaseCreationForm(
        caseId = caseId,
        customerName = "Synthetic Demo Customer",
        dateOfBirth = "1992-04-18",
        address = "18 Example Way, Sample City",
        employmentType = "Salaried",
        monthlyIncome = "4200",
        declaredOccupation = "Synthetic analyst",
    )

    private fun submit(form: CaseCreationForm) {
        viewModel.updateCaseCreationForm { form }
        viewModel.createCase()
    }

    private fun caseEntity(caseId: String) = OnboardingCaseEntity(
        caseId, "RECEIVED", null, AutonomyMode.EXCEPTION_ONLY_MODE.name,
        1, 1, "Synthetic test case",
    )

    private fun await(predicate: () -> Boolean) {
        val started = System.currentTimeMillis()
        while (!predicate() && System.currentTimeMillis() - started < 8_000) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue("Timed out while waiting for ViewModel state", predicate())
    }
}
