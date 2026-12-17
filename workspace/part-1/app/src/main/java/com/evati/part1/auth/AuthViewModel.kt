package com.evati.part1.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

class AuthViewModel(
    private val authRepository: AuthRepository,
) : ViewModel() {

    val isFirebaseConfigured: Boolean = authRepository.isFirebaseConfigured

    val session: StateFlow<AuthSession?> = authRepository.observeSession()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun signIn(email: String, password: String) {
        val validationError = AuthValidator.validateEmail(email) ?: AuthValidator.validatePassword(password)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.signIn(email, password)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isLoading = false)
                } else {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage ?: "Sign-in failed.",
                    )
                }
            }
        }
    }

    fun register(fullName: String, email: String, phoneNumber: String, password: String) {
        val validationError = AuthValidator.validateFullName(fullName)
            ?: AuthValidator.validateEmail(email)
            ?: AuthValidator.validatePhone(phoneNumber)
            ?: AuthValidator.validatePassword(password)

        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.registerDriver(fullName, email, phoneNumber, password)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isLoading = false)
                } else {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage ?: "Registration failed.",
                    )
                }
            }
        }
    }

    fun sendPasswordReset(email: String) {
        val emailError = AuthValidator.validateEmail(email)
        if (emailError != null) {
            _uiState.update { it.copy(errorMessage = emailError, infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.sendPasswordReset(email)
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isLoading = false, infoMessage = "Password reset link sent to $email.")
                } else {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage ?: "Could not send reset email.",
                    )
                }
            }
        }
    }

    fun enterPreviewDemoMode() {
        clearMessages()
        authRepository.enterPreviewDemoSession()
    }

    fun signOut() {
        authRepository.signOut()
    }

    class Factory(private val authRepository: AuthRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AuthViewModel(authRepository) as T
    }
}
