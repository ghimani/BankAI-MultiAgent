package com.himani.bankai.domain.model

import java.time.LocalDate

/** Customer details supplied as part of a synthetic onboarding case. */
data class CustomerProfile(
    val customerId: String,
    val fullName: String,
    val dateOfBirth: LocalDate,
    val emailAddress: String,
    val phoneNumber: String,
    val residentialAddress: String,
    val countryCode: String,
)
