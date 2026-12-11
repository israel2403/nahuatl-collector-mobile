package mx.edu.orizaba.nahuatlcorpus.collector.core.demo

import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.Submission
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionState
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Role
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

internal class DemoScope : CoroutineScope {
    override val coroutineContext = SupervisorJob() + Dispatchers.Default
    fun close() { cancel() }
}

internal class DemoAuthRepository(private val contributorName: String) : AuthRepository {
    private val current = MutableStateFlow<Session?>(null)
    override val session = current.asStateFlow()
    private val saved = MutableStateFlow<List<Session>>(emptyList())
    override val accounts = saved.asStateFlow()

    override suspend fun switchAccount(accountId: String): Boolean {
        val account = saved.value.firstOrNull { it.accountId == accountId } ?: return false
        current.value = account
        return true
    }

    override suspend fun login(email: String, password: String): Outcome<Session, ApiFailure> {
        delay(250)
        if (email.equals("bloqueado@demo", ignoreCase = true)) {
            return Outcome.Failure(ApiFailure.Forbidden(ErrorCode.ACCOUNT_DISABLED))
        }
        if (password.isEmpty()) return Outcome.Failure(ApiFailure.Unauthenticated)
        val contributor = Session(email.lowercase(), contributorName, email, setOf(if (email.equals("especialista@demo.mx", ignoreCase = true)) Role.SPECIALIST else Role.CONTRIBUTOR))
        saved.update { accounts -> accounts.filterNot { it.accountId == contributor.accountId } + contributor }
        current.value = contributor
        return Outcome.Success(contributor)
    }

    override suspend fun logout() {
        val id = current.value?.accountId
        saved.update { accounts -> accounts.filterNot { it.accountId == id } }
        current.value = saved.value.firstOrNull()
    }
}

internal class DemoCatalogRepository(
    private val categoryItems: List<CatalogItem>,
    private val variantItems: List<CatalogItem>,
) : CatalogRepository {
    override suspend fun categories() = Outcome.Success(categoryItems)
    override suspend fun variants() = Outcome.Success(variantItems)
}

internal class DemoSubmissionQueue(
    private val files: DemoAudioFiles,
    private val scope: CoroutineScope,
    private val settings: AutoSendSettings,
) : SubmissionQueue {
    private val mutex = Mutex()
    private val records = MutableStateFlow<Map<String, List<Submission>>>(emptyMap())
    private val retries = MutableStateFlow<List<String>>(emptyList())
    val retryCalls = retries.asStateFlow()

    override suspend fun retryNow(accountId: String, ids: Set<String>?) {
        retries.update { it + accountId }
    }

    override suspend fun enqueue(accountId: String, draft: RecordingDraft) = mutex.withLock {
        if (records.value[accountId].orEmpty().any { it.contributionId == draft.contributionId }) return@withLock
        files.archive(accountId, draft)
        val takes = draft.confirmedTakes.sortedBy { it.number }
        val item = Submission(draft.contributionId, draft.metadata.nahuatlText, if (settings.enabled(accountId)) SubmissionState.QUEUED else SubmissionState.SAVED,
            createdAt = Clock.System.now().toEpochMilliseconds(), kind = draft.kind,
            spanishText = draft.metadata.spanishText.takeIf(String::isNotBlank), metadata = draft.metadata,
            takeCount = takes.size, takeFiles = takes.map { it.filePath }, takes = takes)
        records.update { it + (accountId to (it[accountId].orEmpty() + item)) }
        if (item.state == SubmissionState.QUEUED) upload(accountId, item.contributionId)
    }

    override suspend fun send(accountId: String, ids: Collection<String>) = queueSaved(accountId, ids.toSet())

    override suspend fun sendAll(accountId: String) = queueSaved(accountId, ids = null)

    private suspend fun queueSaved(accountId: String, ids: Set<String>?) = mutex.withLock {
        for (item in records.value[accountId].orEmpty()) {
            if (item.state != SubmissionState.SAVED || (ids != null && item.contributionId !in ids)) continue
            setState(accountId, item.contributionId, SubmissionState.QUEUED)
            upload(accountId, item.contributionId)
        }
    }

    private fun upload(accountId: String, id: String) {
        scope.launch {
            delay(850)
            setState(accountId, id, SubmissionState.UPLOADING)
            delay(1800)
            setState(accountId, id, SubmissionState.SUBMITTED)
        }
    }

    override fun submissions(accountId: String) = records.map { it[accountId].orEmpty() }

    private fun setState(account: String, contribution: String, state: SubmissionState) {
        records.update { all ->
            all + (account to all[account].orEmpty().map {
                if (it.contributionId == contribution) it.copy(state = state) else it
            })
        }
    }
}
