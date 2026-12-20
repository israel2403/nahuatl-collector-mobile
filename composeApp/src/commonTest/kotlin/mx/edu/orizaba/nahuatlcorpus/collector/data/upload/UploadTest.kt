package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import mx.edu.orizaba.nahuatlcorpus.collector.data.FakeBackend
import mx.edu.orizaba.nahuatlcorpus.collector.data.MemoryTokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.FakeSigner
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.SubmissionEntity
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftMetadata
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.DraftTake
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.FlowStep
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeAnalysis
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.TakeState
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionKind
import mx.edu.orizaba.nahuatlcorpus.shared.domain.Sha256
import mx.edu.orizaba.nahuatlcorpus.shared.dsp.RecordingQuality
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

class UploadTest {
    private val backend = FakeBackend()
    private val files = mutableListOf<Path>()
    private val contributionId = "5d1c3f0e-2a6b-4c8d-9e0f-1a2b3c4d5e6f"

    @AfterTest
    fun cleanUp() = files.forEach { SystemFileSystem.delete(it, mustExist = false) }

    private fun TestScope.signedIn(): Pair<RemoteAuthRepository, ContributionUploader> {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val auth = RemoteAuthRepository(backend.http(), MemoryTokenStore(), dispatcher, FakeSigner(), { 0 }) { backend.now }
        val uploader = ContributionUploader(AuthorizedApi(backend.http(), { auth.accountId }, auth::tokensFor), dispatcher, "Android 17; Test")
        return auth to uploader
    }

    /** A complete draft whose three takes are distinct files on disk. */
    private fun draft(text: String = "tlazohcamati"): RecordingDraft {
        val takes = (1..3).associateWith { number ->
            val bytes = Random(number).nextBytes(20_000)
            val path = Path(SystemTemporaryDirectory, "upload-${Random.nextLong().toULong()}.wav").also { files += it }
            SystemFileSystem.sink(path).buffered().use { it.write(bytes) }
            val sha = Sha256.compute(Buffer().apply { write(bytes) }).getOrNull()?.toHex().orEmpty()
            DraftTake(number, path.toString(), TakeState.CONFIRMED, 500, TakeAnalysis(sha, 1500, -6.0, false, RecordingQuality.OPTIMAL))
        }
        return RecordingDraft(
            contributionId = contributionId,
            step = FlowStep.Complete,
            kind = ContributionKind.WORD,
            metadata = DraftMetadata(nahuatlText = text, spanishText = "gracias", categoryCode = "saludos", variantCode = "zongolica-ver"),
            takes = takes,
        )
    }

    private fun bytesOf(take: DraftTake) = SystemFileSystem.source(Path(take.filePath)).buffered().use { it.readByteArray() }

    @Test
    fun uploadsTheContributionItsThreeTakesAndSubmitsIt() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val draft = draft()

        uploader.upload(draft, "2026-12-08T12:00:00Z") shouldBe UploadResult.Submitted("REG-000001")

        val stored = backend.contributions.getValue(contributionId)
        stored.status shouldBe "SUBMITTED"
        for (take in draft.confirmedTakes) stored.audio.getValue(take.number).contentEquals(bytesOf(take)) shouldBe true
        backend.requests.filter { !it.contains("sessions") } shouldContainExactly listOf(
            "POST /api/v1/contributions",
            "PUT /api/v1/contributions/$contributionId/takes/1/audio",
            "PUT /api/v1/contributions/$contributionId/takes/2/audio",
            "PUT /api/v1/contributions/$contributionId/takes/3/audio",
            "GET /api/v1/contributions/$contributionId",
            "PATCH /api/v1/contributions/$contributionId",
        )
    }

    @Test
    fun anInterruptedUploadResumesWithoutSendingTakesAgain() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val draft = draft()
        backend.failures["PUT /api/v1/contributions/$contributionId/takes/2/audio"] = ArrayDeque(listOf(503))

        uploader.upload(draft, null) shouldBe UploadResult.RetryLater
        backend.requests.clear()
        uploader.upload(draft, null) shouldBe UploadResult.Submitted("REG-000001")

        backend.requests shouldContainExactly listOf(
            "POST /api/v1/contributions", // answered "already exists, same content"
            "GET /api/v1/contributions/$contributionId",
            "PUT /api/v1/contributions/$contributionId/takes/2/audio",
            "PUT /api/v1/contributions/$contributionId/takes/3/audio",
            "GET /api/v1/contributions/$contributionId",
            "PATCH /api/v1/contributions/$contributionId",
        )
    }

    @Test
    fun anAlreadySubmittedContributionIsReportedAsDone() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val draft = draft()
        uploader.upload(draft, null)
        backend.requests.clear()

        uploader.upload(draft, null) shouldBe UploadResult.Submitted("REG-000001")

        backend.requests shouldContainExactly listOf("POST /api/v1/contributions", "GET /api/v1/contributions/$contributionId")
    }

    @Test
    fun aContentRefusalIsNotRetried() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")

        uploader.upload(draft(text = "repetido"), null) shouldBe UploadResult.Rejected(ErrorCode.DUPLICATE_EXPRESSION)
    }

    @Test
    fun withoutASessionItWaitsForLogin() = runTest {
        val (_, uploader) = signedIn()

        uploader.upload(draft(), null) shouldBe UploadResult.SignedOut
        backend.requests shouldBe emptyList()
    }

    @Test
    fun theQueueUploadsOnlyWithItsOwnersSession() = runTest {
        val (auth, uploader) = signedIn()
        val dao = MemorySubmissionDao()
        var syncs = 0
        val released = mutableListOf<String>()
        val scheduled = mutableListOf<String>()
        val queue = PersistentSubmissionQueue(
            dao = dao,
            files = object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) { released += contributionId }
            },
            scheduler = object : UploadScheduler {
                override fun schedule(contributionId: String) { scheduled += contributionId }
            },
            uploaderFor = { uploader },
            hasSession = auth::hasSession,
            signedInAccount = { auth.accountId },
            nowMs = { 0 },
            autoSend = { true },
            onSubmitted = { syncs++ },
        )
        queue.enqueue(backend.userId, draft())
        queue.enqueue(backend.userId, draft()) // a second tap on "Guardar registro" is ignored
        scheduled shouldContainExactly listOf(contributionId)
        dao.rows.value.size shouldBe 1

        // Signed out: the attempt ends without touching the network and the row stays queued.
        queue.process(contributionId) shouldBe ProcessResult.DONE
        backend.requests shouldBe emptyList()

        auth.login("ana@example.org", "correcta")
        queue.process(contributionId) shouldBe ProcessResult.DONE

        val submissions = queue.submissions(backend.userId).first()
        submissions.single().state shouldBe SubmissionState.SUBMITTED
        submissions.single().publicCode shouldBe "REG-000001"
        submissions.single().kind shouldBe ContributionKind.WORD // read back from the stored snapshot
        syncs shouldBe 1
        released shouldContainExactly listOf(contributionId)
    }

    @Test
    fun recordsSurviveASignInThatExpiresOfflineAndAreSentAfterSigningInAgain() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tokens = MemoryTokenStore()
        var auth = RemoteAuthRepository(backend.http(), tokens, dispatcher, FakeSigner(), { 0 }) { backend.now }
        auth.login("ana@example.org", "correcta")
        val dao = MemorySubmissionDao()
        val scheduled = mutableListOf<String>()
        fun queue(current: RemoteAuthRepository) = PersistentSubmissionQueue(
            dao = dao,
            files = object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            scheduler = object : UploadScheduler { override fun schedule(contributionId: String) { scheduled += contributionId } },
            uploaderFor = { ContributionUploader(AuthorizedApi(backend.http(), { current.accountId }, current::tokensFor), dispatcher, "Test") },
            hasSession = current::hasSession,
            signedInAccount = { current.accountId },
            nowMs = { 0 },
            autoSend = { true },
            canStartUploads = current::canUpload,
        )
        queue(auth).enqueue(backend.userId, draft())

        // 31 days without a connection, then the app is opened again: the sign-in has expired.
        backend.now += 31.days
        auth = RemoteAuthRepository(backend.http(), tokens, dispatcher, FakeSigner(), { 0 }) { backend.now }
        auth.session.value shouldBe null
        val reopened = queue(auth)
        reopened.unsentOwners().first() shouldContainExactly listOf(backend.userId)
        val before = backend.requests.size
        reopened.process(contributionId) shouldBe ProcessResult.DONE
        backend.requests.size shouldBe before // nothing is attempted without a sign-in
        dao.rows.value.single().state shouldBe SubmissionState.QUEUED.name

        // Signing in again with the same account sends what was waiting.
        auth.login("ana@example.org", "correcta")
        scheduled.clear()
        reopened.resume(backend.userId)
        scheduled shouldContainExactly listOf(contributionId)
        reopened.process(contributionId) shouldBe ProcessResult.DONE
        reopened.submissions(backend.userId).first().single().state shouldBe SubmissionState.SUBMITTED
        reopened.unsentOwners().first() shouldBe emptyList()
    }

    @Test
    fun backgroundJobsUseOnlyTheRowOwnersTokens() = runTest {
        val (auth, _) = signedIn()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = MemorySubmissionDao()
        val queue = PersistentSubmissionQueue(
            dao,
            object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            object : UploadScheduler { override fun schedule(contributionId: String) = Unit },
            { id -> ContributionUploader(AuthorizedApi(backend.http(), auth.tokensFor(id)), dispatcher, "Test") },
            { auth.accountId }, { 0 }, auth::hasSession,
        )
        auth.login("ana@example.org", "correcta")
        queue.enqueue(backend.userId, draft())
        auth.login("luis@example.org", "correcta")

        queue.announce(contributionId) shouldBe ProcessResult.DONE
        dao.find(contributionId)?.announced shouldBe true
        backend.recordingAccounts shouldBe listOf(backend.userId)

        dao.update(contributionId, SubmissionState.QUEUED.name, null, null)
        queue.process(contributionId) shouldBe ProcessResult.DONE
        dao.find(contributionId)?.state shouldBe SubmissionState.SUBMITTED.name
        backend.recordingAccounts.toSet() shouldBe setOf(backend.userId)
        auth.accountId shouldBe backend.secondUserId

        auth.switchAccount(backend.userId)
        auth.logout()
        val waiting = draft().copy(contributionId = "5d1c3f0e-2a6b-4c8d-9e0f-1a2b3c4d5e70")
        queue.enqueue(backend.userId, waiting)
        val count = backend.requests.size
        queue.announce(waiting.contributionId) shouldBe ProcessResult.DONE
        dao.update(waiting.contributionId, SubmissionState.QUEUED.name, null, null)
        queue.process(waiting.contributionId) shouldBe ProcessResult.DONE
        dao.find(waiting.contributionId)?.state shouldBe SubmissionState.QUEUED.name
        backend.requests.size shouldBe count
    }

    @Test
    fun theQueueRetriesTransientFailuresAndFlagsRefusals() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val dao = MemorySubmissionDao()
        val queue = PersistentSubmissionQueue(
            dao,
            object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            object : UploadScheduler { override fun schedule(contributionId: String) = Unit },
            { uploader }, { auth.accountId }, { 0 }, auth::hasSession, autoSend = { true },
        )
        queue.enqueue(backend.userId, draft(text = "repetido"))
        backend.failures["POST /api/v1/contributions"] = ArrayDeque(listOf(503))

        queue.process(contributionId) shouldBe ProcessResult.RETRY
        dao.rows.value.single().state shouldBe "QUEUED"

        queue.process(contributionId) shouldBe ProcessResult.DONE
        dao.rows.value.single().state shouldBe "NEEDS_ATTENTION"
        dao.rows.value.single().problem shouldBe "DUPLICATE_EXPRESSION"
        queue.submissions(backend.userId).first().single().problem shouldBe "DUPLICATE_EXPRESSION"
    }
    @Test
    fun manualRetrySchedulesOnlyEligibleItemsForTheSignedInAccount() = runTest {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val dao = MemorySubmissionDao()
        val scheduled = mutableListOf<String>()
        val queue = PersistentSubmissionQueue(
            dao,
            object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            object : UploadScheduler {
                override fun schedule(contributionId: String) = Unit
                override suspend fun scheduleNow(contributionId: String) { scheduled += contributionId }
            },
            { uploader }, { auth.accountId }, { 0 }, auth::hasSession, autoSend = { true },
        )
        queue.enqueue(backend.userId, draft())
        val row = dao.rows.value.single()
        dao.insert(row.copy(contributionId = "busy", state = "UPLOADING"))
        dao.insert(row.copy(contributionId = "submitted", state = "SUBMITTED"))
        dao.insert(row.copy(contributionId = "try-again", state = "NEEDS_ATTENTION", problem = "SERVICE_UNAVAILABLE"))
        dao.insert(row.copy(contributionId = "duplicate", state = "NEEDS_ATTENTION", problem = "DUPLICATE_EXPRESSION"))
        dao.insert(row.copy(contributionId = "other-account", accountId = "other"))
        queue.retryNow("other")
        scheduled shouldBe emptyList()

        queue.retryNow(backend.userId)
        scheduled shouldContainExactly listOf(contributionId, "try-again")
        dao.find("try-again")?.state shouldBe "QUEUED"
        dao.find("duplicate")?.problem shouldBe "DUPLICATE_EXPRESSION"
        backend.requests.none { it.startsWith("POST /api/v1/contributions") } shouldBe true
    }

    @Test
    fun savedMetadataIsAnnouncedWithoutUploadingAndOnlyTheOwnerCanSend() = runTest {
        val (auth, uploader) = signedIn()
        val dao = MemorySubmissionDao()
        val uploads = mutableListOf<String>()
        val announcements = mutableListOf<String>()
        val queue = PersistentSubmissionQueue(
            dao,
            object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            object : UploadScheduler {
                override fun schedule(contributionId: String) { uploads += contributionId }
                override fun scheduleAnnounce(contributionId: String) { announcements += contributionId }
            },
            { uploader }, { auth.accountId }, { 0 }, auth::hasSession,
        )
        queue.enqueue(backend.userId, draft())
        dao.find(contributionId)?.state shouldBe "SAVED"
        announcements shouldContainExactly listOf(contributionId)
        uploads shouldBe emptyList()
        queue.process(contributionId) shouldBe ProcessResult.DONE
        queue.announce(contributionId) shouldBe ProcessResult.DONE
        backend.requests shouldBe emptyList()

        auth.login("ana@example.org", "correcta")
        backend.requests.clear()
        backend.failures["POST /api/v1/contributions"] = ArrayDeque(listOf(503))
        queue.announce(contributionId) shouldBe ProcessResult.RETRY
        dao.find(contributionId)?.announced shouldBe false
        queue.announce(contributionId) shouldBe ProcessResult.DONE
        dao.find(contributionId)?.announced shouldBe true
        dao.find(contributionId)?.state shouldBe "SAVED"
        backend.requests shouldContainExactly List(2) { "POST /api/v1/contributions" }
        val own = requireNotNull(dao.find(contributionId))
        dao.insert(own.copy(contributionId = "other", accountId = "other"))
        dao.insert(own.copy(contributionId = "second"))
        // A crash after POST but before the local flag is saved gets a same-content 409.
        dao.rows.value = dao.rows.value.map { if (it.contributionId == contributionId) it.copy(announced = false) else it }
        queue.announce(contributionId) shouldBe ProcessResult.DONE
        dao.find(contributionId)?.announced shouldBe true

        queue.send(backend.userId, listOf(contributionId, "other"))
        uploads shouldContainExactly listOf(contributionId)
        dao.find("other")?.state shouldBe "SAVED"
        dao.find("second")?.state shouldBe "SAVED"
        queue.process(contributionId) shouldBe ProcessResult.DONE
        dao.find(contributionId)?.state shouldBe "SUBMITTED"
        queue.sendAll(backend.userId)
        uploads shouldContainExactly listOf(contributionId, "second")
        dao.find("second")?.state shouldBe "QUEUED"
        dao.find("other")?.state shouldBe "SAVED"
    }

    @Test
    fun announceRetriesTransportTimeoutRateLimitAndServerFailures() = runTest {
        val queue = newAnnouncementQueue()
        backend.disconnected += ANNOUNCE
        queue.checkAnnouncement(ProcessResult.RETRY)
        backend.disconnected -= ANNOUNCE
        for (status in listOf(408, 429, 500, 503)) {
            backend.failures[ANNOUNCE] = ArrayDeque(listOf(status))
            queue.checkAnnouncement(ProcessResult.RETRY)
            backend.requests shouldContainExactly listOf(ANNOUNCE)
        }
    }

    @Test
    fun announceRefusalsMoveTheSavedRowToNeedsAttentionWithTheServerReason() = runTest {
        val refusals = listOf(
            FakeBackend.Refusal(400, "INVALID_VALUE"),
            FakeBackend.Refusal(422, "REQUIRED_FIELD"),
            FakeBackend.Refusal(422, "UNKNOWN_VARIANT"),
            FakeBackend.Refusal(409, "RESOURCE_ALREADY_EXISTS", """{"sameContent":false}"""),
            FakeBackend.Refusal(409, "DUPLICATE_EXPRESSION"),
            FakeBackend.Refusal(403, "INSUFFICIENT_ROLE"),
        )
        for (refusal in refusals) {
            val (queue, dao) = newAnnouncementQueue()
            backend.refusals[ANNOUNCE] = ArrayDeque(listOf(refusal))
            backend.requests.clear()
            queue.announce(contributionId) shouldBe ProcessResult.DONE
            backend.requests shouldContainExactly listOf(ANNOUNCE)
            val row = requireNotNull(dao.find(contributionId))
            row.state shouldBe "NEEDS_ATTENTION"
            row.problem shouldBe refusal.code
            row.announced shouldBe false
        }
    }

    @Test
    fun announceStopsWhenStillUnauthorizedAfterOneRenewal() = runTest {
        val queue = newAnnouncementQueue()
        backend.failures[ANNOUNCE] = ArrayDeque(listOf(401, 401))
        queue.checkAnnouncement(ProcessResult.DONE)
        backend.requests shouldContainExactly listOf(ANNOUNCE, "POST /api/v1/sessions/refresh", ANNOUNCE)
        backend.refreshCalls shouldBe 1
    }

    @Test
    fun announceSkipsMissingKindAndMalformedIdWithoutCallingTheServer() = runTest {
        val draft = draft()
        newAnnouncementQueue(draft.copy(kind = null)).checkAnnouncement(ProcessResult.DONE)
        backend.requests shouldBe emptyList()
        val invalid = "invalid-id"
        newAnnouncementQueue(draft.copy(contributionId = invalid)).checkAnnouncement(ProcessResult.DONE, invalid)
        backend.requests shouldBe emptyList()
    }

    @Test
    fun retiredVariantCanBeReplacedWithoutLosingTakes() = runTest {
        val original = draft()
        val (queue, _) = newAnnouncementQueue(original)
        val account = backend.userId
        suspend fun current() = queue.submissions(account).first().single()
        backend.refusals[ANNOUNCE] = ArrayDeque(listOf(FakeBackend.Refusal(422, "UNKNOWN_VARIANT")))
        queue.sendAll(account)
        queue.process(contributionId)
        current().state shouldBe SubmissionState.NEEDS_ATTENTION
        current().problem shouldBe ErrorCode.UNKNOWN_VARIANT.name
        queue.replaceVariant("other", contributionId, "otra")
        current().state shouldBe SubmissionState.NEEDS_ATTENTION
        queue.replaceVariant(account, contributionId, "otra")
        current().state shouldBe SubmissionState.SAVED
        current().metadata shouldBe original.metadata.copy(variantCode = "otra")
        current().takes shouldBe original.confirmedTakes.sortedBy { it.number }
        queue.sendAll(account)
        queue.process(contributionId)
        current().state shouldBe SubmissionState.SUBMITTED
    }

    private suspend fun TestScope.newAnnouncementQueue(record: RecordingDraft = draft()): Pair<PersistentSubmissionQueue, MemorySubmissionDao> {
        val (auth, uploader) = signedIn()
        auth.login("ana@example.org", "correcta")
        val dao = MemorySubmissionDao()
        val queue = PersistentSubmissionQueue(
            dao,
            object : SubmissionFiles {
                override suspend fun archive(accountId: String, draft: RecordingDraft) = draft
                override suspend fun release(accountId: String, contributionId: String) = Unit
            },
            object : UploadScheduler { override fun schedule(contributionId: String) = Unit },
            { uploader }, { auth.accountId }, { 0 }, auth::hasSession,
        )
        queue.enqueue(backend.userId, record)
        return queue to dao
    }

    private suspend fun Pair<PersistentSubmissionQueue, MemorySubmissionDao>.checkAnnouncement(
        expected: ProcessResult, id: String = contributionId,
    ) {
        backend.requests.clear()
        first.announce(id) shouldBe expected
        val row = requireNotNull(second.find(id))
        row.announced shouldBe false
        row.state shouldBe "SAVED"
        row.problem shouldBe null
    }

    private companion object { const val ANNOUNCE = "POST /api/v1/contributions" }

}

class MemorySubmissionDao : SubmissionDao {
    val rows = MutableStateFlow<List<SubmissionEntity>>(emptyList())

    override suspend fun insert(entity: SubmissionEntity): Long {
        if (rows.value.any { it.contributionId == entity.contributionId }) return -1
        rows.value += entity
        return rows.value.size.toLong()
    }

    override suspend fun find(contributionId: String) = rows.value.firstOrNull { it.contributionId == contributionId }

    override fun observe(accountId: String) = rows.map { all -> all.filter { it.accountId == accountId } }

    override fun unsentOwners() = rows.map { all -> all.filter { it.state != SubmissionState.SUBMITTED.name }.map { it.accountId } }

    override suspend fun pending(accountId: String) =
        rows.value.filter { it.accountId == accountId && it.state in setOf("QUEUED", "UPLOADING") }.map { it.contributionId }

    override suspend fun replace(entity: SubmissionEntity) {
        rows.value = rows.value.map { if (it.contributionId == entity.contributionId) entity else it }
    }

    override suspend fun markAnnounced(contributionId: String) {
        rows.value = rows.value.map { if (it.contributionId == contributionId) it.copy(announced = true) else it }
    }

    override suspend fun update(contributionId: String, state: String, publicCode: String?, problem: String?) {
        rows.value = rows.value.map {
            if (it.contributionId == contributionId) it.copy(state = state, publicCode = publicCode, problem = problem) else it
        }
    }
}
