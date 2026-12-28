package com.himani.bankai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.himani.bankai.ui.BankAIViewModel
import com.himani.bankai.ui.BankAiApp
import com.himani.bankai.ui.theme.BankAiTheme

class MainActivity : ComponentActivity() {
    private val bankAiViewModel: BankAIViewModel by lazy {
        val container = (application as BankAIApplication).container
        ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    BankAIViewModel(
                        cases = container.onboardingCases,
                        agentAudits = container.agentExecutionAudits,
                        approvalAudits = container.humanApprovalAudits,
                        autonomyHistory = container.autonomyModeHistory,
                        workflowService = container.workflowService,
                    ) as T
            },
        )[BankAIViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BankAiTheme(dynamicColor = false) {
                BankAiApp(bankAiViewModel)
            }
        }
    }
}
