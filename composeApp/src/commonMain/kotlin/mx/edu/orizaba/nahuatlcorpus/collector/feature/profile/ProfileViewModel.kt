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
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemoryAutoSendSettings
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
    val autoSend: Boolean = false,
    val changingAutoSend: Boolean = false,
    val settingFailed: Boolean = false,
)

internal sealed interface ProfileIntent {
    data object SignOut : ProfileIntent
    data object Cancel : ProfileIntent
    data object Confirm : ProfileIntent
    data class SetAutoSend(val enabled: Boolean) : ProfileIntent
}

internal class ProfileViewModel(
    private val session: Session,
    private val auth: AuthRepository,
    queue: SubmissionQueue,
    version: AppVersion,
    private val settings: AutoSendSettings = MemoryAutoSendSettings(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(ProfileState(session.fullname, session.email, version.name, autoSend = settings.enabled(session.accountId)))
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
            is ProfileIntent.SetAutoSend -> if (!state.value.changingAutoSend) {
                mutableState.update { it.copy(changingAutoSend = true, settingFailed = false) }
                viewModelScope.launch {
                    try {
                        settings.set(session.accountId, intent.enabled)
                        mutableState.update { it.copy(autoSend = intent.enabled) }
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (_: Exception) {
                        mutableState.update { it.copy(settingFailed = true) }
                    } finally {
                        mutableState.update { it.copy(changingAutoSend = false) }
                    }
                }
            }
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
