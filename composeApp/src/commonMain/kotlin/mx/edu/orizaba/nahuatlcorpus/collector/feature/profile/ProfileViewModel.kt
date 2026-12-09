package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState

internal data class AppVersion(val name: String? = null)

internal data class ProfileState(
    val name: String,
    val email: String,
    val version: String?,
    val hasPendingSubmissions: Boolean = false,
    val confirmSignOut: Boolean = false,
    val signingOut: Boolean = false,
    val logoutFailed: Boolean = false,
)

internal sealed interface ProfileIntent {
    data object SignOut : ProfileIntent
    data object Cancel : ProfileIntent
    data object Confirm : ProfileIntent
}

internal class ProfileViewModel(
    session: Session,
    private val auth: AuthRepository,
    queue: SubmissionQueue,
    version: AppVersion,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ProfileState(session.fullname, session.email, version.name))
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            queue.submissions(session.accountId).collect { items ->
                mutableState.update { it.copy(hasPendingSubmissions = items.any { item -> item.state != SubmissionState.SUBMITTED }) }
            }
        }
    }

    fun onIntent(intent: ProfileIntent) {
        if (state.value.signingOut) return
        when (intent) {
            ProfileIntent.SignOut -> mutableState.update { it.copy(confirmSignOut = true, logoutFailed = false) }
            ProfileIntent.Cancel -> mutableState.update { it.copy(confirmSignOut = false) }
            ProfileIntent.Confirm -> if (state.value.confirmSignOut) {
                mutableState.update { it.copy(signingOut = true) }
                viewModelScope.launch {
                    try {
                        auth.logout()
                        mutableState.update { it.copy(confirmSignOut = false) }
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (_: Exception) {
                        mutableState.update { it.copy(confirmSignOut = false, logoutFailed = true) }
                    } finally {
                        mutableState.update { it.copy(signingOut = false) }
                    }
                }
            }
        }
    }
}
