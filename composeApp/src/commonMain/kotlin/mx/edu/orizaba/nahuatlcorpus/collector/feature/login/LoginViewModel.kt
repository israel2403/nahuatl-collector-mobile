package mx.edu.orizaba.nahuatlcorpus.collector.feature.login

import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.LoginFailure
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.normalizeReleaseCode
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.CROCKFORD
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.GrantStatus
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.profile
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import kotlin.time.Duration

data class LoginState(
    val email: String = "",
    val password: String = "",
    val showPassword: Boolean = false,
    val otherDevice: LoginFailure.DeviceInUse? = null,
    val releaseCode: String = "",
    val busy: Boolean = false,
    val problem: LoginProblem? = null,
    val showHelp: Boolean = false,
    val accounts: List<Session> = emptyList(),
    /** Records on this phone whose account is no longer signed in. */
    val unsentWithoutSession: Int = 0,
    val grant: GrantStatus = GrantStatus(),
) {
    override fun toString() = "LoginState[redacted]"
}

sealed interface LoginProblem {
    data class DeviceInUse(val device: LoginFailure.DeviceInUse) : LoginProblem
    data object InvalidCode : LoginProblem
    data object MissingFields : LoginProblem
    data object InvalidCredentials : LoginProblem
    data object Disabled : LoginProblem
    data object ContributorOnly : LoginProblem
    data object Offline : LoginProblem
    data object Unexpected : LoginProblem
    data class RateLimited(val minutes: Long?) : LoginProblem
}

sealed interface LoginIntent {
    data class Email(val value: String) : LoginIntent {
        override fun toString() = "Email[redacted]"
    }
    data class Password(val value: String) : LoginIntent {
        override fun toString() = "Password[redacted]"
    }
    data class Code(val value: String) : LoginIntent {
        override fun toString() = "Code[redacted]"
    }
    data object CancelTransfer : LoginIntent
    data object TogglePassword : LoginIntent
    data class ContinueAs(val accountId: String) : LoginIntent
    data object Submit : LoginIntent
    data object Help : LoginIntent
    data object CloseHelp : LoginIntent
}

sealed interface LoginEffect {
    data object HideKeyboard : LoginEffect
    data object SignedIn : LoginEffect
}

class LoginViewModel(private val auth: AuthRepository, private val queue: SubmissionQueue? = null) : ViewModel() {
    private val mutableState = MutableStateFlow(LoginState())
    val state = mutableState.asStateFlow()
    private val messages = Channel<LoginEffect>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            auth.accounts.collect { accounts ->
                mutableState.update { it.copy(accounts = accounts.filter { account -> account.profile != null }) }
            }
        }
        queue?.let { records ->
            viewModelScope.launch {
                records.grantStatus().collect { grant -> mutableState.update { it.copy(grant = grant) } }
            }
            viewModelScope.launch {
                combine(records.unsentOwners(), auth.accounts) { owners, accounts ->
                    val signedIn = accounts.map { it.accountId }.toSet()
                    owners.count { it !in signedIn }
                }.collect { count -> mutableState.update { it.copy(unsentWithoutSession = count) } }
            }
        }
    }

    fun onIntent(intent: LoginIntent) {
        when (intent) {
            LoginIntent.CancelTransfer -> mutableState.update {
                if (it.busy) it else it.copy(email = "", password = "", showPassword = false,
                    otherDevice = null, releaseCode = "", problem = null)
            }
            is LoginIntent.Code -> mutableState.update {
                if (it.busy || it.otherDevice == null) it else it.copy(
                    releaseCode = normalizeReleaseCode(intent.value), problem = null)
            }
            LoginIntent.Help -> mutableState.update { it.copy(showHelp = true) }
            LoginIntent.CloseHelp -> mutableState.update { it.copy(showHelp = false) }
            LoginIntent.TogglePassword -> mutableState.update { it.copy(showPassword = !it.showPassword) }
            is LoginIntent.Email -> mutableState.update {
                if (it.busy) it else it.copy(email = intent.value, problem = null)
            }
            is LoginIntent.Password -> mutableState.update {
                if (it.busy) it else it.copy(password = intent.value, problem = null)
            }
            is LoginIntent.ContinueAs -> authenticate {
                if (auth.switchAccount(intent.accountId)) null else LoginProblem.InvalidCredentials
            }
            LoginIntent.Submit -> submit()
        }
    }

    private fun submit() {
        val form = state.value
        if (form.busy) return
        if (form.email.isBlank() || form.password.isEmpty()) {
            mutableState.update { it.copy(problem = LoginProblem.MissingFields) }
            return
        }
        val code = form.releaseCode.takeIf { form.otherDevice != null }
        if (code != null && (code.length != 8 || code.any { it !in CROCKFORD })) {
            mutableState.update { it.copy(problem = LoginProblem.InvalidCode) }
            return
        }
        authenticate {
            when (val result = auth.deviceLogin(form.email.trim(), form.password, code)) {
                is Outcome.Success -> if (result.value.profile != null) null else {
                    auth.logout()
                    LoginProblem.ContributorOnly
                }
                is Outcome.Failure -> when (val error = result.error) {
                    is LoginFailure.DeviceInUse -> LoginProblem.DeviceInUse(error)
                    is LoginFailure.Other -> error.error.asLoginProblem()
                }
            }
        }
    }

    private fun authenticate(action: suspend () -> LoginProblem?) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, problem = null) }
        messages.trySend(LoginEffect.HideKeyboard)
        viewModelScope.launch {
            val problem = try {
                action()
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                LoginProblem.Unexpected
            }
            mutableState.update {
                when (problem) {
                    null -> it.copy(busy = false, problem = null, email = "", password = "",
                        showPassword = false, otherDevice = null, releaseCode = "")
                    is LoginProblem.DeviceInUse -> it.copy(busy = false, otherDevice = problem.device,
                        showPassword = false, releaseCode = "")
                    else -> it.copy(busy = false, problem = problem)
                }
            }
            if (problem == null) messages.trySend(LoginEffect.SignedIn)
        }
    }

    private fun ApiFailure.asLoginProblem(): LoginProblem = when (this) {
        is ApiFailure.Validation -> if (state.value.otherDevice != null &&
            errors.any { it.source?.pointer == "/data/attributes/releaseCode" }
        ) LoginProblem.InvalidCode else LoginProblem.Unexpected
        is ApiFailure.RateLimited -> LoginProblem.RateLimited(retryAfter?.minutesRoundedUp())
        is ApiFailure.Transient -> LoginProblem.Offline
        ApiFailure.Unauthenticated -> LoginProblem.InvalidCredentials
        is ApiFailure.Forbidden -> code.asLoginProblem()
        is ApiFailure.Unexpected -> code.asLoginProblem()
        else -> LoginProblem.Unexpected
    }

    private fun ErrorCode?.asLoginProblem(): LoginProblem = when (this) {
        ErrorCode.ACCOUNT_DISABLED -> LoginProblem.Disabled
        ErrorCode.INVALID_CREDENTIALS, ErrorCode.AUTHENTICATION_REQUIRED -> LoginProblem.InvalidCredentials
        ErrorCode.INSUFFICIENT_ROLE -> LoginProblem.ContributorOnly
        ErrorCode.TOO_MANY_LOGIN_ATTEMPTS, ErrorCode.TOO_MANY_REQUESTS -> LoginProblem.RateLimited(null)
        ErrorCode.SERVICE_UNAVAILABLE -> LoginProblem.Offline
        else -> LoginProblem.Unexpected
    }

    private fun Duration.minutesRoundedUp(): Long =
        if (!isFinite()) 1 else (inWholeSeconds.coerceAtLeast(1) - 1) / 60 + 1
}
