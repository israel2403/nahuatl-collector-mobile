package mx.edu.orizaba.nahuatlcorpus.collector.feature.profile

import androidx.lifecycle.ViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.platform.PushRegistrar
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.time.Clock
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AccountProfile
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.profile
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemoryAutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRead
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository

internal data class AppVersion(val name: String? = null)

internal data class ProfileState(
    val name: String,
    val email: String,
    val version: String?,
    val showRelease: Boolean = false,
    val loadingCode: Boolean = false,
    val releaseCode: String? = null,
    val unsent: Int = 0,
    val pendingSubmissions: Int = 0,
    val accounts: List<Session> = emptyList(),
    val currentAccountId: String? = null,
    val showAccounts: Boolean = false,
    val switching: Boolean = false,
    val switchFailed: Boolean = false,
    val confirmSignOut: Boolean = false,
    val signingOut: Boolean = false,
    val logoutFailed: Boolean = false,
    val autoSend: Boolean = false,
    val changingAutoSend: Boolean = false,
    val settingFailed: Boolean = false,
    val specialist: Boolean = false,
    /** null while unknown or when the notification service is not there; the switch hides then. */
    val reminders: Boolean? = null,
    val changingReminders: Boolean = false,
    val remindersFailed: Boolean = false,
) {
    override fun toString() = "ProfileState[redacted]"
}

internal sealed interface ProfileIntent {
    data object OpenRelease : ProfileIntent
    data object CloseRelease : ProfileIntent
    data object OpenAccounts : ProfileIntent
    data object CloseAccounts : ProfileIntent
    data object AddAccount : ProfileIntent
    data class SwitchAccount(val accountId: String) : ProfileIntent
    data object SignOut : ProfileIntent
    data object Cancel : ProfileIntent
    data object Confirm : ProfileIntent
    data class SetAutoSend(val enabled: Boolean) : ProfileIntent
    data class SetReminders(val enabled: Boolean) : ProfileIntent
}

internal class ProfileViewModel(
    private val session: Session,
    private val auth: AuthRepository,
    queue: SubmissionQueue,
    version: AppVersion,
    private val settings: AutoSendSettings = MemoryAutoSendSettings(),
    private val notifications: NotificationRepository,
    private val push: PushRegistrar = PushRegistrar.Disabled,
) : ViewModel() {
    private var releaseJob: Job? = null
    private val specialist = session.profile == AccountProfile.SPECIALIST
    private val mutableState = MutableStateFlow(ProfileState(session.fullname, session.email, version.name,
        currentAccountId = session.accountId, autoSend = !specialist && settings.enabled(session.accountId), specialist = specialist))
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            auth.accounts.collect { accounts -> mutableState.update { it.copy(accounts = accounts) } }
        }
        if (!specialist) viewModelScope.launch {
            queue.submissions(session.accountId).collect { items ->
                val pending = items.count {
                    it.state == SubmissionState.SAVED || it.state == SubmissionState.QUEUED
                }
                val unsent = items.count { it.state != SubmissionState.SUBMITTED }
                mutableState.update { it.copy(pendingSubmissions = pending, unsent = unsent) }
            }
        }
        viewModelScope.launch {
            when (val result = notifications.reminders()) {
                is NotificationRead.Loaded -> mutableState.update { it.copy(reminders = result.value) }
                NotificationRead.Unavailable -> mutableState.update { it.copy(reminders = null) }
            }
        }
    }

    fun onIntent(intent: ProfileIntent) {
        if (state.value.signingOut || state.value.switching) return
        when (intent) {
            ProfileIntent.OpenRelease -> {
                releaseJob?.cancel()
                mutableState.update { it.copy(showRelease = true, loadingCode = true, releaseCode = null) }
                releaseJob = viewModelScope.launch {
                    while (true) {
                        val hour = Clock.System.now().epochSeconds.floorDiv(3600L)
                        val code = try {
                            auth.currentReleaseCode(session.accountId)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (_: Exception) {
                            null
                        }
                        mutableState.update { it.copy(loadingCode = false, releaseCode = code) }
                        if (code == null) break
                        val nextHour = (hour + 1) * 3_600_000L
                        delay(nextHour - Clock.System.now().toEpochMilliseconds())
                    }
                }
            }
            ProfileIntent.CloseRelease -> {
                releaseJob?.cancel()
                mutableState.update { it.copy(showRelease = false, loadingCode = false, releaseCode = null) }
            }
            ProfileIntent.OpenAccounts -> mutableState.update { it.copy(showAccounts = true, switchFailed = false) }
            ProfileIntent.CloseAccounts, ProfileIntent.AddAccount -> mutableState.update { it.copy(showAccounts = false) }
            is ProfileIntent.SwitchAccount -> switchAccount(intent.accountId)
            is ProfileIntent.SetAutoSend -> if (!specialist && !state.value.changingAutoSend) {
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
            is ProfileIntent.SetReminders -> setReminders(intent.enabled)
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

    private fun setReminders(enabled: Boolean) {
        val current = state.value.reminders ?: return
        if (state.value.changingReminders || enabled == current) return
        mutableState.update { it.copy(reminders = enabled, changingReminders = true, remindersFailed = false) }
        viewModelScope.launch {
            when (val result = notifications.setReminders(enabled)) {
                is Outcome.Success -> {
                    mutableState.update { it.copy(reminders = result.value) }
                    if (result.value && !specialist) push.requestPermission()
                }
                is Outcome.Failure -> mutableState.update { it.copy(reminders = current, remindersFailed = true) }
            }
            mutableState.update { it.copy(changingReminders = false) }
        }
    }

    private fun switchAccount(id: String) {
        if (!state.value.showAccounts || state.value.accounts.none { it.accountId == id }) return
        mutableState.update { it.copy(switching = true, switchFailed = false) }
        viewModelScope.launch {
            val switched = try {
                auth.switchAccount(id)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                false
            }
            mutableState.update { it.copy(switching = false, showAccounts = !switched, switchFailed = !switched) }
        }
    }
}
