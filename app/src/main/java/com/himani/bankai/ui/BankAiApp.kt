package com.himani.bankai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.himani.bankai.data.local.OnboardingCaseEntity
import com.himani.bankai.domain.agent.document.DocumentCompletenessStatus
import com.himani.bankai.domain.agent.identity.IdentityConsistencyStatus
import com.himani.bankai.domain.agent.recommendation.RecommendationAssessmentResult
import com.himani.bankai.domain.agent.risk.RiskIndicatorAssessmentResult
import com.himani.bankai.domain.model.AutonomyMode
import com.himani.bankai.domain.model.RiskLevel
import com.himani.bankai.domain.workflow.autonomy.AutonomyWorkflowResult
import com.himani.bankai.domain.workflow.autonomy.HumanApprovalDecision

object BankAiRoutes {
    const val DASHBOARD = "dashboard"
    const val CREATE_CASE = "create-case"
    const val CASE_DETAILS = "case/{caseId}"
    const val DOCUMENTS = "case/{caseId}/documents"
    const val IDENTITY = "case/{caseId}/identity"
    const val RISK = "case/{caseId}/risk"
    const val RECOMMENDATION = "case/{caseId}/recommendation"
    const val APPROVAL = "case/{caseId}/approval"
    const val AUDIT_LIST = "audits"
    const val AUDIT_DETAILS = "audits/{caseId}"
    const val SETTINGS = "settings"

    fun caseDetails(caseId: String) = "case/${encode(caseId)}"
    fun documents(caseId: String) = "case/${encode(caseId)}/documents"
    fun identity(caseId: String) = "case/${encode(caseId)}/identity"
    fun risk(caseId: String) = "case/${encode(caseId)}/risk"
    fun recommendation(caseId: String) = "case/${encode(caseId)}/recommendation"
    fun approval(caseId: String) = "case/${encode(caseId)}/approval"
    fun auditDetails(caseId: String) = "audits/${encode(caseId)}"
    private fun encode(value: String) = java.net.URLEncoder.encode(value, Charsets.UTF_8.name())
}

private data class BottomItem(val route: String, val label: String, val glyph: String)
private val bottomItems = listOf(
    BottomItem(BankAiRoutes.DASHBOARD, "Overview", "⌂"),
    BottomItem(BankAiRoutes.AUDIT_LIST, "Audit", "▤"),
    BottomItem(BankAiRoutes.SETTINGS, "Settings", "⚙"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAiApp(viewModel: BankAIViewModel) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: BankAiRoutes.DASHBOARD
    val snackbar = remember { SnackbarHostState() }
    val message by viewModel.message.collectAsState()
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message!!)
            viewModel.clearMessage()
        }
    }
    val isMainRoute = currentRoute in setOf(BankAiRoutes.DASHBOARD, BankAiRoutes.AUDIT_LIST, BankAiRoutes.SETTINGS)
    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandMark(Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("BankAI", fontWeight = FontWeight.Bold)
                            Text("Onboarding case reviewer", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            if (isMainRoute) {
                NavigationBar {
                    bottomItems.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = { nav.navigate(item.route) { launchSingleTop = true; popUpTo(BankAiRoutes.DASHBOARD) } },
                            icon = { Text(item.glyph, style = MaterialTheme.typography.titleMedium) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (currentRoute == BankAiRoutes.DASHBOARD) {
                FloatingActionButton(onClick = { nav.navigate(BankAiRoutes.CREATE_CASE) }) {
                    Text("+", style = MaterialTheme.typography.headlineSmall)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        NavHost(
            navController = nav,
            startDestination = BankAiRoutes.DASHBOARD,
            modifier = Modifier.padding(insets),
        ) {
            composable(BankAiRoutes.DASHBOARD) {
                DashboardScreen(
                    viewModel = viewModel,
                    onCreate = { nav.navigate(BankAiRoutes.CREATE_CASE) },
                    onCase = { caseId ->
                        val active = viewModel.currentWorkflow.value?.caseId == caseId
                        nav.navigate(if (active) BankAiRoutes.caseDetails(caseId) else BankAiRoutes.auditDetails(caseId))
                    },
                    onAudit = { nav.navigate(BankAiRoutes.AUDIT_LIST) },
                )
            }
            composable(BankAiRoutes.CREATE_CASE) {
                CreateCaseScreen(viewModel) { caseId -> nav.navigate(BankAiRoutes.caseDetails(caseId)) }
            }
            composable(BankAiRoutes.CASE_DETAILS, arguments = listOf(navArgument("caseId") { type = NavType.StringType })) { entry ->
                CaseDetailsScreen(
                    viewModel,
                    caseId = entry.arguments?.getString("caseId").orEmpty(),
                    onOpen = { route -> nav.navigate(route) },
                )
            }
            composable(BankAiRoutes.DOCUMENTS) { entry ->
                AgentResultsScreen(viewModel.currentWorkflow.collectAsState().value, "Document completeness", entry.arguments?.getString("caseId").orEmpty(), AgentResultKind.DOCUMENT)
            }
            composable(BankAiRoutes.IDENTITY) { entry ->
                AgentResultsScreen(viewModel.currentWorkflow.collectAsState().value, "Identity consistency", entry.arguments?.getString("caseId").orEmpty(), AgentResultKind.IDENTITY)
            }
            composable(BankAiRoutes.RISK) { entry ->
                AgentResultsScreen(viewModel.currentWorkflow.collectAsState().value, "Risk assessment", entry.arguments?.getString("caseId").orEmpty(), AgentResultKind.RISK)
            }
            composable(BankAiRoutes.RECOMMENDATION) { entry ->
                AgentResultsScreen(viewModel.currentWorkflow.collectAsState().value, "Final recommendation", entry.arguments?.getString("caseId").orEmpty(), AgentResultKind.RECOMMENDATION)
            }
            composable(BankAiRoutes.APPROVAL) { entry ->
                HumanApprovalScreen(viewModel, entry.arguments?.getString("caseId").orEmpty())
            }
            composable(BankAiRoutes.AUDIT_LIST) {
                AuditCaseListScreen(viewModel) { caseId ->
                    viewModel.loadAuditHistory(caseId)
                    nav.navigate(BankAiRoutes.auditDetails(caseId))
                }
            }
            composable(BankAiRoutes.AUDIT_DETAILS, arguments = listOf(navArgument("caseId") { type = NavType.StringType })) { entry ->
                val id = entry.arguments?.getString("caseId").orEmpty()
                LaunchedEffect(id) { viewModel.loadAuditHistory(id) }
                AuditDetailsScreen(viewModel)
            }
            composable(BankAiRoutes.SETTINGS) { SettingsScreen(viewModel) }
        }
    }
}

@Composable
private fun BrandMark(modifier: Modifier = Modifier) {
    Box(
        modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) { Text("B", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
}

@Composable
private fun DashboardScreen(
    viewModel: BankAIViewModel,
    onCreate: () -> Unit,
    onCase: (String) -> Unit,
    onAudit: () -> Unit,
) {
    val cases by viewModel.onboardingCases.collectAsState()
    val mode by viewModel.selectedMode.collectAsState()
    val inProgress = cases.count { it.workflowStatus == "IN_PROGRESS" || it.workflowStatus == "RECEIVED" }
    val approved = cases.count { it.workflowStatus in setOf("READY_FOR_NEXT_STEP", "APPROVED_BY_HUMAN") }
    val human = cases.count { it.workflowStatus in setOf("PENDING_HUMAN_APPROVAL", "MANUAL_REVIEW_REQUIRED", "NEEDS_MORE_INFORMATION") }
    val escalated = cases.count { it.workflowStatus == "ESCALATED" }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column {
                Text("Good day, reviewer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Synthetic onboarding workspace", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(22.dp)) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Current autonomy mode", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(4.dp))
                        Text(mode.name.replace('_', ' '), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Mode is applied explicitly to each new case.", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("◈", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Total cases", cases.size.toString(), "All local records", Modifier.weight(1f))
                MetricCard("In progress", inProgress.toString(), "Intake / running", Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Approved", approved.toString(), "Recommendations", Modifier.weight(1f))
                MetricCard("Needs review", human.toString(), "Human attention", Modifier.weight(1f))
            }
        }
        item { MetricCard("Escalated", escalated.toString(), "Requires reviewer action", Modifier.fillMaxWidth()) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onCreate, modifier = Modifier.weight(1f)) { Text("Create new case") }
                OutlinedButton(onClick = onAudit, modifier = Modifier.weight(1f)) { Text("View audit history") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Recent cases", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Local", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (cases.isEmpty()) {
            item { EmptyState("No onboarding cases yet", "Create a synthetic case to run the four-agent review.", onCreate) }
        } else {
            items(cases.take(12), key = { it.caseId }) { item -> CaseRow(item, onClick = { onCase(item.caseId) }) }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, hint: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CaseRow(item: OnboardingCaseEntity, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Text(item.caseId.take(1).uppercase(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.caseId, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("${item.autonomyMode.replace('_', ' ')}  ·  ${formatTime(item.updatedAtEpochMillis)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(item.workflowStatus)
        }
    }
}

@Composable
private fun StatusPill(status: String) {
    val color = when {
        status.contains("ESCALAT") || status == "FAILED" -> MaterialTheme.colorScheme.error
        status.contains("APPROV") || status == "READY_FOR_NEXT_STEP" -> MaterialTheme.colorScheme.primary
        status.contains("REVIEW") || status.contains("PENDING") || status.contains("INFORMATION") -> Color(0xFFB7791F)
        else -> MaterialTheme.colorScheme.secondary
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(20.dp)) {
        Text(status.replace('_', ' '), Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CreateCaseScreen(viewModel: BankAIViewModel, onCreated: (String) -> Unit) {
    val form by viewModel.caseCreationForm.collectAsState()
    val validation by viewModel.validation.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val newlyCreatedCaseId by viewModel.newlyCreatedCaseId.collectAsState()
    val mode by viewModel.selectedMode.collectAsState()
    LaunchedEffect(newlyCreatedCaseId) {
        if (!newlyCreatedCaseId.isNullOrBlank()) onCreated(newlyCreatedCaseId!!)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PageHeading("Create onboarding case", "Use synthetic demo details only. No document numbers, passwords, or credentials are collected.")
        Text("Customer profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FormField("Case ID", form.caseId, { value -> viewModel.updateCaseCreationForm { it.copy(caseId = value) } }, validation.errors["caseId"], "e.g. DEMO-2401")
        FormField("Customer name", form.customerName, { value -> viewModel.updateCaseCreationForm { it.copy(customerName = value) } }, validation.errors["customerName"])
        FormField("Date of birth", form.dateOfBirth, { value -> viewModel.updateCaseCreationForm { it.copy(dateOfBirth = value) } }, validation.errors["dateOfBirth"], "YYYY-MM-DD")
        FormField("Residential address", form.address, { value -> viewModel.updateCaseCreationForm { it.copy(address = value) } }, validation.errors["address"], singleLine = false)
        Text("Employment information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        FormField("Employment type", form.employmentType, { value -> viewModel.updateCaseCreationForm { it.copy(employmentType = value) } }, validation.errors["employmentType"], "Salaried or Self-employed")
        FormField("Declared occupation", form.declaredOccupation, { value -> viewModel.updateCaseCreationForm { it.copy(declaredOccupation = value) } }, validation.errors["declaredOccupation"])
        FormField("Monthly income (synthetic)", form.monthlyIncome, { value -> viewModel.updateCaseCreationForm { it.copy(monthlyIncome = value) } }, validation.errors["monthlyIncome"], keyboardType = KeyboardType.Decimal)
        Text("Synthetic risk attributes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        SwitchRow("High-risk demo jurisdiction flag", form.highRiskJurisdiction) { checked -> viewModel.updateCaseCreationForm { it.copy(highRiskJurisdiction = checked) } }
        SwitchRow("Previous synthetic fraud alert", form.syntheticFraudAlert) { checked -> viewModel.updateCaseCreationForm { it.copy(syntheticFraudAlert = checked) } }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("Mode: ${mode.name.replace('_', ' ')}", fontWeight = FontWeight.SemiBold)
                Text("Change the selected mode in Settings before submitting if needed.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = viewModel::createCase, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Run onboarding review")
        }
        Text("This demo runs deterministic rules and does not approve, reject, or transact on a real application.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        isError = error != null,
        supportingText = { if (error != null) Text(error) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun CaseDetailsScreen(viewModel: BankAIViewModel, caseId: String, onOpen: (String) -> Unit) {
    val current by viewModel.currentWorkflow.collectAsState()
    val cases by viewModel.onboardingCases.collectAsState()
    val item = cases.firstOrNull { it.caseId == caseId }
    val result = current?.takeIf { it.caseId == caseId }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        PageHeading("Case review", caseId)
        if (item != null) StatusPill(item.workflowStatus)
        if (result == null) {
            EmptyState("Review detail unavailable", "This case is stored locally. Open its audit history to inspect persistent agent execution records.") { onOpen(BankAiRoutes.auditDetails(caseId)) }
        } else {
            result.auditRecord.originalRecommendation?.let { RecommendationHero(it.name, result.workflowStatus.name) }
            result.error?.let { FindingCard("Workflow attention", it.explanation, it.recommendedNextAction, "HIGH") }
            SectionNavCard("Document completeness", "Required evidence and missing items", "01") { onOpen(BankAiRoutes.documents(caseId)) }
            SectionNavCard("Identity consistency", "Profile and identity evidence comparison", "02") { onOpen(BankAiRoutes.identity(caseId)) }
            SectionNavCard("Risk assessment", "Deterministic demo risk score and findings", "03") { onOpen(BankAiRoutes.risk(caseId)) }
            SectionNavCard("Final recommendation", "Combined result from all four agents", "04") { onOpen(BankAiRoutes.recommendation(caseId)) }
            if (result.approvalRequest != null) SectionNavCard("Human approval", "Reviewer decision is required", "05") { onOpen(BankAiRoutes.approval(caseId)) }
            Button(onClick = { onOpen(BankAiRoutes.auditDetails(caseId)) }, modifier = Modifier.fillMaxWidth()) { Text("Open persistent audit history") }
        }
    }
}

private enum class AgentResultKind { DOCUMENT, IDENTITY, RISK, RECOMMENDATION }

@Composable
private fun AgentResultsScreen(result: AutonomyWorkflowResult?, title: String, caseId: String, kind: AgentResultKind) {
    val review = result?.takeIf { it.caseId == caseId }?.orchestrationResult
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading(title, caseId)
        when (kind) {
            AgentResultKind.DOCUMENT -> {
                val output = review?.documentAgentResult
                if (output == null) EmptyState("Document result unavailable", "Open the active case review for full synthetic agent results.")
                else {
                    StatusPill(output.status.name)
                    Text("Required evidence", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val requiredDocuments = listOf(
                        "PAN card" to "PAN_CARD_MISSING",
                        "Identity proof" to "IDENTITY_PROOF_MISSING",
                        "Address proof" to "ADDRESS_PROOF_MISSING",
                        "Employment proof" to "EMPLOYMENT_PROOF_MISSING",
                        "Photograph" to "PHOTOGRAPH_MISSING",
                    )
                    requiredDocuments.forEach { (label, missingCode) ->
                        val missing = output.findings.any { it.code.name == missingCode }
                        FieldStatus(label, if (missing) "Missing" else "Present", !missing)
                    }
                    if (output.findings.isEmpty()) InformationalCard("All required document metadata is present.")
                    output.findings.forEach { FindingCard(it.code.name.replace('_', ' '), it.description, it.recommendedNextAction, it.severity.name) }
                }
            }
            AgentResultKind.IDENTITY -> {
                val output = review?.identityAgentResult
                if (output == null) EmptyState("Identity result unavailable", "No active result is held for this case.")
                else {
                    StatusPill(output.status.name)
                    listOf("Name", "Date of birth", "Residential address").forEachIndexed { index, label ->
                        val matching = output.findings.none { it.field.name == listOf("FULL_NAME", "DATE_OF_BIRTH", "RESIDENTIAL_ADDRESS")[index] }
                        FieldStatus(label, if (matching) "Consistent" else "Needs attention", matching)
                    }
                    output.findings.forEach { FindingCard(it.field.name.replace('_', ' '), it.explanation, it.recommendedNextAction, it.severity.name) }
                }
            }
            AgentResultKind.RISK -> {
                when (val assessment = review?.riskAgentResult) {
                    is RiskIndicatorAssessmentResult.Success -> {
                        val risk = assessment.output
                        RiskHero(risk.overallRiskLevel, risk.riskScore)
                        Text(risk.explanation)
                        risk.findings.forEach { FindingCard(it.code.replace('_', ' '), it.description, it.recommendedNextAction, it.severity.name) }
                        Text("Risk score is deterministic demo guidance only; it cannot reject a case.", style = MaterialTheme.typography.bodySmall)
                    }
                    is RiskIndicatorAssessmentResult.Failure -> FindingCard("Risk assessment failed", assessment.failure.explanation, assessment.failure.recommendedNextAction, "HIGH")
                    null -> EmptyState("Risk result unavailable", "No active result is held for this case.")
                }
            }
            AgentResultKind.RECOMMENDATION -> {
                when (val assessment = review?.recommendationAgentResult) {
                    is RecommendationAssessmentResult.Success -> {
                        RecommendationHero(assessment.output.recommendationType.name, assessment.output.overallStatus.name)
                        Text(assessment.output.explanation)
                        Text("Reason", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(assessment.output.reasonForRecommendation)
                        Text("Supporting findings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (assessment.output.supportingFindings.isEmpty()) InformationalCard("No supporting findings were returned.")
                        assessment.output.supportingFindings.forEach { FindingCard(it.finding.title, it.finding.description, it.recommendedNextAction, it.finding.severity.name) }
                        Text("Required next actions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        assessment.output.requiredNextActions.forEach { Text("•  $it") }
                        Text("Agent execution summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        review?.executionSummary?.forEach { step ->
                            FieldStatus(step.agentName.name.replace('_', ' '), step.executionStatus.name, step.executionStatus == com.himani.bankai.domain.model.AgentStatus.SUCCEEDED)
                        }
                    }
                    is RecommendationAssessmentResult.Failure -> FindingCard("Recommendation unavailable", assessment.failure.explanation, assessment.failure.recommendedNextAction, "HIGH")
                    null -> EmptyState("Recommendation unavailable", "No active result is held for this case.")
                }
            }
        }
    }
}

@Composable
private fun HumanApprovalScreen(viewModel: BankAIViewModel, caseId: String) {
    val result by viewModel.currentWorkflow.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    var reviewer by rememberSaveable { mutableStateOf("") }
    var comments by rememberSaveable { mutableStateOf("") }
    val workflow = result?.takeIf { it.caseId == caseId }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading("Human approval", "Synthetic reviewer workflow · $caseId")
        if (workflow?.approvalRequest == null) {
            EmptyState("No pending request", "Only a successful HUMAN_APPROVAL_MODE case with a pending request can be reviewed.")
        } else if (workflow.approvalRequest.approvalStatus != com.himani.bankai.domain.workflow.autonomy.ApprovalStatus.PENDING) {
            StatusPill(workflow.workflowStatus.name)
            InformationalCard("A reviewer decision has already been recorded for this request.")
        } else {
            val request = workflow.approvalRequest
            RecommendationHero(request.currentRecommendation.name, workflow.workflowStatus.name)
            Text(request.explanation)
            Text("Required next actions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            request.requiredNextActions.forEach { Text("•  $it") }
            Text("Findings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            request.findings.forEach { FindingCard(it.finding.title, it.explanation, it.recommendedNextAction, it.finding.severity.name) }
            FormField("Reviewer ID (synthetic)", reviewer, { reviewer = it }, if (reviewer.isBlank()) null else null, "reviewer-demo-01")
            FormField("Reviewer comments", comments, { comments = it }, null, "Optional notes", singleLine = false)
            Text("Decision", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            listOf(
                HumanApprovalDecision.APPROVE to "Approve for next workflow step",
                HumanApprovalDecision.REQUEST_MORE_INFORMATION to "Request more information",
                HumanApprovalDecision.ESCALATE to "Escalate for review",
            ).forEach { (decision, label) ->
                Button(
                    onClick = { viewModel.submitHumanDecision(reviewer, comments, decision) },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(label) }
            }
            Text("This records a synthetic reviewer decision only. It does not execute a banking transaction.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AuditCaseListScreen(viewModel: BankAIViewModel, onOpen: (String) -> Unit) {
    val cases by viewModel.onboardingCases.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        PageHeading("Audit history", "Persistent local workflow and reviewer records")
        Spacer(Modifier.height(12.dp))
        if (cases.isEmpty()) EmptyState("No audit history", "Case audit records appear here after a synthetic review.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            items(cases, key = { it.caseId }) { CaseRow(it) { onOpen(it.caseId) } }
        }
    }
}

@Composable
private fun AuditDetailsScreen(viewModel: BankAIViewModel) {
    val state by viewModel.auditState.collectAsState()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageHeading("Audit details", state.case?.caseId ?: "Loading case record") }
        if (state.isLoading) item { CircularProgressIndicator() }
        state.error?.let { error -> item { FindingCard("Unable to load history", error, "Retry by reopening this case audit.", "HIGH") } }
        state.case?.let { item { AuditEntry("Workflow", "${it.workflowStatus} · ${it.recommendation ?: "No recommendation"}", it.explanation.orEmpty(), it.updatedAtEpochMillis) } }
        item { Text("Agent executions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (state.agentExecutions.isEmpty()) item { InformationalCard("No agent execution rows were stored.") }
        items(state.agentExecutions, key = { "agent-${it.recordId}" }) {
            AuditEntry(it.agentName, it.executionStatus, "${it.outputSummary ?: it.errorMessage ?: it.inputSummary} · ${it.findingsCount} findings", it.createdAtEpochMillis)
        }
        item { Text("Autonomy mode history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(state.autonomyHistory, key = { "mode-${it.recordId}" }) {
            AuditEntry(it.eventType, "${it.autonomyMode} · ${it.workflowStatus}", it.explanation, it.createdAtEpochMillis)
        }
        item { Text("Human decisions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (state.humanApprovals.isEmpty()) item { InformationalCard("No reviewer decisions have been recorded.") }
        items(state.humanApprovals, key = { "approval-${it.recordId}" }) {
            AuditEntry(it.reviewerId, "${it.reviewerDecision} · ${it.workflowStatus}", listOfNotNull(it.reviewerComments, it.explanation).joinToString(" · "), it.createdAtEpochMillis)
        }
    }
}

@Composable
private fun AuditEntry(title: String, subtitle: String, detail: String, timestamp: Long) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall)
            Text(formatTime(timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsScreen(viewModel: BankAIViewModel) {
    val mode by viewModel.selectedMode.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading("Autonomy settings", "Choose the mode applied to the next synthetic case.")
        ModeOption(
            title = "Human approval mode",
            description = "Every completed workflow waits for a synthetic reviewer decision before the next step.",
            selected = mode == AutonomyMode.HUMAN_APPROVAL_MODE,
            onClick = { viewModel.selectAutonomyMode(AutonomyMode.HUMAN_APPROVAL_MODE) },
        )
        ModeOption(
            title = "Exception-only mode",
            description = "A clear APPROVE recommendation can be marked ready. Missing information, review, escalation, and workflow failures stay with a human.",
            selected = mode == AutonomyMode.EXCEPTION_ONLY_MODE,
            onClick = { viewModel.selectAutonomyMode(AutonomyMode.EXCEPTION_ONLY_MODE) },
        )
        InformationalCard("Mode changes apply only to future cases. Each workflow persists its explicit selected mode in the audit history.")
        Text("Appearance follows the device light or dark setting.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ModeOption(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            RadioButton(selected, onClick = onClick)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PageHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionNavCard(title: String, subtitle: String, index: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(index, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun RecommendationHero(recommendation: String, status: String) {
    val color = when (recommendation) {
        "APPROVE" -> MaterialTheme.colorScheme.primary
        "ESCALATE" -> MaterialTheme.colorScheme.error
        "MANUAL_REVIEW" -> Color(0xFFB7791F)
        else -> MaterialTheme.colorScheme.tertiary
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("RECOMMENDATION", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
            Text(recommendation.replace('_', ' '), style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.Bold)
            Text(status.replace('_', ' '), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun RiskHero(level: RiskLevel, score: Int) {
    val color = when (level) {
        RiskLevel.LOW -> MaterialTheme.colorScheme.primary
        RiskLevel.MEDIUM -> Color(0xFFB7791F)
        RiskLevel.HIGH, RiskLevel.CRITICAL -> MaterialTheme.colorScheme.error
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f)), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("OVERALL RISK", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
                Text(level.name, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.Bold)
            }
            Text("$score / 100", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FindingCard(title: String, description: String, action: String, severity: String) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                StatusPill(severity)
            }
            Text(description, style = MaterialTheme.typography.bodySmall)
            Text("Next: $action", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun FieldStatus(label: String, value: String, consistent: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        StatusPill(if (consistent) value.uppercase() else "REVIEW")
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun InformationalCard(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp)) {
        Text(text, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun EmptyState(title: String, description: String, action: (() -> Unit)? = null) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("◇", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineLarge)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            action?.let { OutlinedButton(onClick = it) { Text("Get started") } }
        }
    }
}

private fun formatTime(epochMillis: Long): String =
    java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm")
        .withZone(java.time.ZoneId.systemDefault())
        .format(java.time.Instant.ofEpochMilli(epochMillis))
