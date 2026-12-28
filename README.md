# BankAI — Multi-Agent Onboarding Case Reviewer

BankAI is an Android demonstration app for reviewing synthetic onboarding cases with deterministic rule-based agents. The app illustrates how agent findings can be combined, routed through explicit autonomy modes, and recorded in a local Room audit trail.

> **Demo scope:** This project does not use LLM services, OCR, identity providers, government databases, real banking data, or transaction APIs. Its agents are deterministic examples. Recommendations are not banking decisions.

## Problem statement

Onboarding reviews need a clear record of document completeness, identity consistency, risk signals, and the reasons behind a suggested next step. BankAI demonstrates a typed multi-agent workflow and human oversight policy using synthetic examples.

## Features

- Material 3 Compose dashboard and case intake form.
- Four deterministic agents coordinated by a central orchestrator.
- Explicit Human Approval and Exception-Only autonomy modes.
- Human reviewer decision entry for synthetic demo cases.
- Local Room persistence for case workflow metadata and audit history.
- Structured workflow errors and preserved partial agent execution records.
- Light and dark appearance based on Android system settings.

## Technology stack

- Android application, Kotlin, Jetpack Compose, Material 3.
- MVVM presentation state with `ViewModel`, `StateFlow`, and Kotlin Coroutines.
- Clean Architecture boundaries between domain workflow contracts and Room data implementations.
- Room database with DAOs, repositories, Flow queries, and an explicit migration.
- Compose Navigation for dashboard, intake, review, approval, settings, and audit destinations.
- JUnit and Robolectric for JVM unit and local Room integration tests.

## Architecture overview

```mermaid
flowchart TD
    UI[Compose screens] --> VM[BankAIViewModel]
    VM --> Repo[Repositories]
    VM --> Service[AutonomyWorkflowService]
    Service --> Orch[OnboardingOrchestrator]
    Orch --> Doc[Document Completeness Agent]
    Orch --> Identity[Identity Consistency Agent]
    Orch --> Risk[Risk Indicator Agent]
    Orch --> Recommendation[Recommendation Agent]
    Service --> Port[AutonomyWorkflowPersistence]
    Port --> RoomAdapter[RoomAutonomyWorkflowPersistence]
    Repo --> Room[BankAIDatabase / DAOs]
    RoomAdapter --> Room
```

Compose renders state and forwards user actions. The ViewModel validates intake, creates synthetic domain input, and calls the workflow service. The orchestrator and agents remain independent of Android UI and Room. A domain persistence port separates workflow policy from the Room implementation.

## Multi-agent workflow

1. The user enters synthetic case details and explicitly selects an autonomy mode.
2. The app validates the fields and stores a minimal `RECEIVED` case metadata row.
3. The workflow service claims that row and records the selected mode.
4. `OnboardingOrchestrator` runs the agents in order: document completeness, identity consistency, risk indicator, then recommendation.
5. Findings and summaries pass through typed contracts. Agent results are checked for case ID consistency and invalid output.
6. The autonomy service determines the workflow status and whether a reviewer is required.
7. Room records the final status, recommendation, agent execution summaries, and autonomy history. Human decisions are stored with reviewer ID and timestamp.

### Agent responsibilities

| Agent | Demo responsibility |
| --- | --- |
| Document Completeness | Checks for PAN Card, Identity Proof, Address Proof, Employment Proof, and Photograph metadata; reports missing or invalid metadata. No OCR is performed. |
| Identity Consistency | Compares synthetic profile values with supplied identity evidence, including name, birth date, address, email, phone, and country code. It does not verify official documents. |
| Risk Indicator | Applies documented deterministic rules to synthetic employment, income, jurisdiction, fraud-alert, and upstream findings. Its 0–100 score is not a real banking risk score. |
| Recommendation | Combines all required agent outputs into APPROVE, REQUEST_MORE_INFORMATION, MANUAL_REVIEW, or ESCALATE with supporting reasons and actions. |

## Autonomy modes

- **HUMAN_APPROVAL_MODE:** Every successful recommendation remains pending until a synthetic reviewer submits APPROVE, REQUEST_MORE_INFORMATION, or ESCALATE. Duplicate reviewer submissions are blocked.
- **EXCEPTION_ONLY_MODE:** A normal APPROVE recommendation can become `READY_FOR_NEXT_STEP`. Missing information, manual review, escalation, and failed or invalid workflows remain routed for human attention.

Neither mode rejects a customer or performs a real transaction. A READY status is a demo workflow state only.

## Database and audit design

`BankAIDatabase` contains four entities:

- `OnboardingCaseEntity`: case ID, workflow status, recommendation, selected mode, timestamps, explanation, and last error summary.
- `AgentExecutionAuditEntity`: agent name/status, safe input and output summaries, findings count, error summary, and timestamp.
- `HumanApprovalAuditEntity`: unique request ID, case ID, synthetic reviewer ID, decision, comments, status, and timestamp.
- `AutonomyModeAuditEntity`: mode selection and workflow or reviewer events with status and timestamp.

Child audit rows reference the case row and are indexed by case and timestamp. Approval request IDs are unique. Version 1 to 2 adds the nullable `lastError` column; production configuration uses this explicit migration and does not enable destructive migration.

Only workflow metadata and summaries are persisted. Customer profiles, identity values, documents, passwords, PAN, Aadhaar, and document contents are not persisted by this demo schema.

## Build and run

1. Open this project in Android Studio with a compatible JDK and Android SDK platform 37 installed.
2. Allow Gradle sync to complete.
3. Run the `app` configuration on an emulator or Android device.
4. On the dashboard, choose **Create new case**, enter synthetic values, select a mode under **Settings**, and run the review.
5. Open the result sections and audit history. In Human Approval mode, use the approval screen to record a synthetic decision.

Gradle commands from the project root:

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lint
.\gradlew.bat build
```

## Tests

The JVM unit suite covers agent rules, orchestration order and failures, autonomy routing, Room repositories and migration, ViewModel state, and cross-layer end-to-end flows. Room tests use in-memory databases except restart/recreation cases, which use a temporary file-backed database.

The instrumented `ExampleInstrumentedTest` exists, but it requires an Android emulator or device. Do not treat it as executed unless it is run with an available device target.

## Synthetic demo data

All examples use fabricated names, case IDs, dates, addresses, contacts, document references, employment values, and risk flags. The risk and identity logic is illustrative and deterministic. It must not be used to assess real customers.

## Current limitations

- No LLM, OCR, document image upload, or external identity/fraud verification is implemented.
- Agent details are available in the active in-memory review. Persistent history stores safe execution summaries and decision metadata, not full customer profiles or document evidence.
- Mode selection is a local UI setting for the next case; each executed case records its explicit mode.
- Reviewer IDs and comments are synthetic demo inputs, not an authenticated reviewer system.
- No real approval, rejection, account opening, or banking transaction occurs.

## Screenshots

Screenshots are not included in this repository. Add genuine captures from a running emulator or device here when available:

- Dashboard: `<!-- screenshot placeholder -->`
- Create onboarding case: `<!-- screenshot placeholder -->`
- Agent review and recommendation: `<!-- screenshot placeholder -->`
- Human approval and audit history: `<!-- screenshot placeholder -->`

## GitHub submission checklist

- [ ] Confirm `local.properties`, signing files, and machine-specific IDE configuration are not committed.
- [ ] Confirm there are no API keys, credentials, or real customer records in source, test fixtures, or screenshots.
- [ ] Run unit tests, lint, and the full Gradle build and retain the actual results.
- [ ] Capture screenshots from a running emulator/device if screenshots are included.
- [ ] State clearly that all agent outputs and data are synthetic demo behavior.
