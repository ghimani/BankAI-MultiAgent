package com.himani.bankai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.himani.bankai.data.local.AgentExecutionAuditEntity
import com.himani.bankai.data.local.AutonomyModeAuditEntity
import com.himani.bankai.data.local.HumanApprovalAuditEntity
import com.himani.bankai.data.local.OnboardingCaseEntity
import com.himani.bankai.data.repository.AgentExecutionAuditRepository
import com.himani.bankai.data.repository.AutonomyModeHistoryRepository
import com.himani.bankai.data.repository.HumanApprovalAuditRepository
import com.himani.bankai.data.repository.OnboardingCaseRepository
import com.himani.bankai.domain.agent.identity.IdentityEvidence
import com.himani.bankai.domain.agent.risk.EmploymentInformation
import com.himani.bankai.domain.agent.risk.SyntheticRiskAttributes
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.CustomerProfile
import com.himani.bankai.domain.model.DocumentStatus
import com.himani.bankai.domain.model.DocumentType
import com.himani.bankai.domain.model.OnboardingCase
import com.himani.bankai.domain.model.SupportingDocument
import com.himani.bankai.domain.model.WorkflowState
import com.himani.bankai.domain.orchestration.OnboardingReviewInput
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowResult
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowService
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalDecision
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalResponse
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalSubmissionResult
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CaseCreationForm(
    val caseId: String = "",
    val customerName: String = "",
    val dateOfBirth: String = "",
    val address: String = "",
    val employmentType: String = "Salaried",
    val monthlyIncome: String = "",
    val declaredOccupation: String = "",
    val highRiskJurisdiction: Boolean = false,
    val syntheticFraudAlert: Boolean = false,
)

data class FormValidation(val errors: Map<String, String>) {
    val isValid: Boolean get() = errors.isEmpty()
}

data class AuditHistoryState(
    val case: OnboardingCaseEntity? = null,
    val agentExecutions: List<AgentExecutionAuditEntity> = emptyList(),
    val humanApprovals: List<HumanApprovalAuditEntity> = emptyList(),
    val autonomyHistory: List<AutonomyModeAuditEntity> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

/** Presentation state and user actions. All review decisions remain in domain services. */
class BankAIViewModel(
    private val cases: OnboardingCaseRepository,
    private val agentAudits: AgentExecutionAuditRepository,
    private val approvalAudits: HumanApprovalAuditRepository,
    private val autonomyHistory: AutonomyModeHistoryRepository,
    private val workflowService: AutonomyWorkflowService,
    private val clock: Clock = Clock.systemUTC(),
    private val workflowDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val onboardingCases: StateFlow<List<OnboardingCaseEntity>> = cases.observeAllCases()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedMode = MutableStateFlow(AutonomyMode.HUMAN_APPROVAL_MODE)
    val selectedMode = _selectedMode.asStateFlow()

    private val _currentWorkflow = MutableStateFlow<AutonomyWorkflowResult?>(null)
    val currentWorkflow = _currentWorkflow.asStateFlow()

    private val _newlyCreatedCaseId = MutableStateFlow<String?>(null)
    val newlyCreatedCaseId = _newlyCreatedCaseId.asStateFlow()

    private val _auditState = MutableStateFlow(AuditHistoryState())
    val auditState = _auditState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _validation = MutableStateFlow(FormValidation(emptyMap()))
    val validation = _validation.asStateFlow()

    private val _caseCreationForm = MutableStateFlow(CaseCreationForm())
    val caseCreationForm = _caseCreationForm.asStateFlow()

    fun updateCaseCreationForm(update: (CaseCreationForm) -> CaseCreationForm) {
        _caseCreationForm.value = update(_caseCreationForm.value)
    }

    fun selectAutonomyMode(mode: AutonomyMode) {
        if (mode == AutonomyMode.HUMAN_APPROVAL_MODE || mode == AutonomyMode.EXCEPTION_ONLY_MODE) {
            _selectedMode.value = mode
            _message.value = "Selected ${mode.name} for the next synthetic case."
        } else {
            _message.value = "Choose one of the two supported autonomy modes."
        }
    }

    fun createCase() {
        val form = _caseCreationForm.value
        val checked = validate(form)
        _validation.value = checked
        if (!checked.isValid) return
        _newlyCreatedCaseId.value = null
        val mode = _selectedMode.value
        viewModelScope.launch {
            _isLoading.value = true
            _message.value = null
            try {
                val id = form.caseId.trim()
                val now = clock.instant()
                val dateOfBirth = LocalDate.parse(form.dateOfBirth.trim())
                val monthlyIncome = BigDecimal(form.monthlyIncome.trim())
                val profile = CustomerProfile(
                    customerId = "synthetic-customer-$id",
                    fullName = form.customerName.trim(),
                    dateOfBirth = dateOfBirth,
                    emailAddress = "demo@$id.bankai.test",
                    phoneNumber = "+1 555 010 0100",
                    residentialAddress = form.address.trim(),
                    countryCode = "US",
                )
                val documents = DocumentType.entries.filter {
                    it in REQUIRED_DOCUMENTS
                }.mapIndexed { index, type ->
                    SupportingDocument(
                        documentId = "synthetic-$id-document-${index + 1}",
                        documentType = type,
                        status = DocumentStatus.RECEIVED,
                        receivedAt = now,
                        syntheticReference = "synthetic://$id/document/${index + 1}",
                    )
                }
                val onboardingCase = OnboardingCase(
                    caseId = id,
                    customerProfile = profile,
                    supportingDocuments = documents,
                    autonomyMode = mode,
                    workflowState = WorkflowState.RECEIVED,
                    createdAt = now,
                    updatedAt = now,
                )
                val intakeSaved = cases.insertIfAbsent(
                    OnboardingCaseEntity(
                        caseId = id,
                        workflowStatus = "RECEIVED",
                        recommendation = null,
                        autonomyMode = mode.name,
                        createdAtEpochMillis = now.toEpochMilli(),
                        updatedAtEpochMillis = now.toEpochMilli(),
                        explanation = "Synthetic onboarding intake created.",
                    ),
                )
                if (!intakeSaved) {
                    _message.value = "Case ID already exists. Choose a new synthetic case ID."
                    return@launch
                }
                val input = OnboardingReviewInput(
                    onboardingCase = onboardingCase,
                    identityEvidence = IdentityEvidence(
                        documentId = "synthetic-$id-identity-evidence",
                        fullName = profile.fullName,
                        dateOfBirth = profile.dateOfBirth,
                        residentialAddress = profile.residentialAddress,
                        emailAddress = profile.emailAddress,
                        phoneNumber = profile.phoneNumber,
                        countryCode = profile.countryCode,
                    ),
                    employmentInformation = EmploymentInformation(
                        declaredOccupation = form.declaredOccupation.trim(),
                        employerReportedOccupation = if (form.employmentType == "Self-employed") null else form.declaredOccupation.trim(),
                        declaredAnnualIncome = monthlyIncome.multiply(BigDecimal(12)),
                        employerReportedAnnualIncome = if (form.employmentType == "Self-employed") null
                        else monthlyIncome.multiply(BigDecimal(12)),
                    ),
                    riskAttributes = SyntheticRiskAttributes(
                        highRiskJurisdictionFlag = form.highRiskJurisdiction,
                        previousSyntheticFraudAlert = form.syntheticFraudAlert,
                    ),
                )
                val result = withContext(workflowDispatcher) {
                    workflowService.executePersisted(input, mode)
                }
                _currentWorkflow.value = result
                if (result.error?.code != com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowErrorCode.DUPLICATE_CASE_SUBMISSION) {
                    _newlyCreatedCaseId.value = id
                }
                _message.value = result.error?.explanation ?: "Review completed: ${result.auditRecord.finalWorkflowStatus.name}."
            } catch (exception: Exception) {
                _message.value = "Unable to complete the synthetic case: ${exception.message ?: "unexpected error"}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun submitHumanDecision(
        reviewerId: String,
        comments: String,
        decision: HumanApprovalDecision,
    ) {
        val current = _currentWorkflow.value
        if (current == null) {
            _message.value = "There is no pending approval request to submit."
            return
        }
        if (reviewerId.isBlank()) {
            _message.value = "Enter a synthetic reviewer ID."
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val response = HumanApprovalResponse(
                    caseId = current.caseId,
                    decision = decision,
                    reviewerId = reviewerId.trim(),
                    reviewerComments = comments.trim().ifEmpty { null },
                    decisionTimestamp = clock.instant(),
                )
                when (val result = withContext(workflowDispatcher) {
                    workflowService.submitHumanDecisionPersisted(current, response)
                }) {
                    is HumanApprovalSubmissionResult.Success -> {
                        _currentWorkflow.value = result.workflowResult
                        loadAuditHistory(result.workflowResult.caseId)
                        _message.value = "Reviewer decision saved: ${decision.name}."
                    }
                    is HumanApprovalSubmissionResult.Failure -> _message.value = result.error.explanation
                }
            } catch (exception: Exception) {
                _message.value = "Unable to save reviewer decision: ${exception.message ?: "storage error"}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun loadAuditHistory(caseId: String) {
        viewModelScope.launch {
            _auditState.value = _auditState.value.copy(isLoading = true, error = null)
            try {
                _auditState.value = AuditHistoryState(
                    case = cases.getCaseById(caseId),
                    agentExecutions = agentAudits.getByCaseId(caseId),
                    humanApprovals = approvalAudits.getByCaseId(caseId),
                    autonomyHistory = autonomyHistory.getByCaseId(caseId),
                )
            } catch (exception: Exception) {
                _auditState.value = AuditHistoryState(error = exception.message ?: "Audit history could not be loaded.")
            }
        }
    }

    fun clearMessage() { _message.value = null }

    fun validate(form: CaseCreationForm): FormValidation {
        val errors = mutableMapOf<String, String>()
        if (form.caseId.isBlank()) errors["caseId"] = "Enter a synthetic case ID."
        else if (!CASE_ID_PATTERN.matches(form.caseId.trim())) errors["caseId"] = "Use letters, numbers, hyphens, or underscores."
        if (form.customerName.isBlank()) errors["customerName"] = "Enter a synthetic customer name."
        if (runCatching { LocalDate.parse(form.dateOfBirth.trim()) }.isFailure) errors["dateOfBirth"] = "Use a valid date in YYYY-MM-DD format."
        if (form.address.isBlank()) errors["address"] = "Enter a synthetic residential address."
        if (form.employmentType !in setOf("Salaried", "Self-employed")) errors["employmentType"] = "Choose Salaried or Self-employed."
        if (form.declaredOccupation.isBlank()) errors["declaredOccupation"] = "Enter a declared occupation."
        val income = form.monthlyIncome.trim().toBigDecimalOrNull()
        if (income == null || income <= BigDecimal.ZERO) errors["monthlyIncome"] = "Enter a monthly income greater than zero."
        return FormValidation(errors)
    }

    private companion object {
        val CASE_ID_PATTERN = Regex("[A-Za-z0-9_-]{3,48}")
        val REQUIRED_DOCUMENTS = setOf(
            DocumentType.PAN_CARD,
            DocumentType.IDENTITY_PROOF,
            DocumentType.ADDRESS_PROOF,
            DocumentType.EMPLOYMENT_PROOF,
            DocumentType.PHOTOGRAPH,
        )
    }
}
