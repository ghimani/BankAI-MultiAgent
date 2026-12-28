package com.himani.bankai

import android.app.Application
import com.himani.bankai.data.di.BankAIContainer

class BankAIApplication : Application() {
    val container: BankAIContainer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BankAIContainer(this)
    }
}
