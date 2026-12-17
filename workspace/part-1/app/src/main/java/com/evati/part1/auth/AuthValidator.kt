package com.evati.part1.auth

/**
 * Pure Kotlin validation rules for driver authentication and profile forms.
 */
object AuthValidator {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val PHONE_DIGITS_REGEX = Regex("^[0-9]{10,15}$")

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "Email address is required."
            !EMAIL_REGEX.matches(trimmed) -> "Enter a valid email address."
            else -> null
        }
    }

    fun validatePassword(password: String): String? = when {
        password.isEmpty() -> "Password is required."
        password.length < 6 -> "Password must be at least 6 characters."
        else -> null
    }

    fun validateFullName(name: String): String? = when {
        name.trim().length < 2 -> "Full name must be at least 2 characters."
        else -> null
    }

    fun validatePhone(phone: String): String? {
        val normalized = phone.replace(Regex("[\\s+()-]"), "")
        return when {
            normalized.isEmpty() -> "Mobile number is required for emergency alerts."
            !PHONE_DIGITS_REGEX.matches(normalized) -> "Enter a valid 10–15 digit phone number."
            else -> null
        }
    }
}
