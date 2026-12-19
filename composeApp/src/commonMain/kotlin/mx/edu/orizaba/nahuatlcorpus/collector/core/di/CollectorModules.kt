package mx.edu.orizaba.nahuatlcorpus.collector.core.di

import kotlinx.coroutines.CoroutineScope
import mx.edu.orizaba.nahuatlcorpus.collector.platform.PushRegistrar
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.*
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.DemoReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data.ReviewAudio
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import org.koin.core.parameter.parametersOf
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoAudioPlayer
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoAudioRecorder
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoCatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoScope
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoSubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.core.demo.DemoTakeAnalyzer
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.AuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.Session
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogItem
import mx.edu.orizaba.nahuatlcorpus.collector.data.catalog.CatalogRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.DraftStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.draft.RoomDraftStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CollectorDatabase
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SubmissionQueue
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.AutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemoryAutoSendSettings
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.MemorySentLog
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.SentLog
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ConnectivityMonitor
import mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity.ServerReachability
import kotlinx.coroutines.flow.flowOf
import mx.edu.orizaba.nahuatlcorpus.collector.feature.home.HomeViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.NotificationsViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.DemoNotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.feature.notifications.data.NotificationRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.RecordAudio
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.RecordsViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.records.RecordDetailViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.sync.SyncViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.ProfileViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.profile.AppVersion
import mx.edu.orizaba.nahuatlcorpus.collector.feature.login.LoginViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.RecordViewModel
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioPlayer
import mx.edu.orizaba.nahuatlcorpus.collector.platform.AudioRecorder
import mx.edu.orizaba.nahuatlcorpus.collector.platform.TakeAnalyzer
import org.koin.dsl.onClose
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
internal val appModule = module {
    single<DraftStore> { RoomDraftStore(get<CollectorDatabase>().draftDao()) }
    single { DraftRepository(get(), get(), { Uuid.random().toString() }, { Clock.System.now().toEpochMilliseconds() }) }
    viewModel { LoginViewModel(get(), get()) }
    viewModel { (account: String) -> ContributorsViewModel(get { parametersOf(account) }, get()) }
    viewModel { (account: String, id: String, name: String) ->
        ContributorRecordsViewModel(id, name.takeIf(String::isNotBlank), get { parametersOf(account) }, get())
    }
    viewModel { (account: String, id: String) ->
        ReviewDetailViewModel(account, id, get { parametersOf(account) }, get(), get(), get())
    }
    viewModel { (account: String, mode: ReviewListMode) -> ReviewListViewModel(get { parametersOf(account) }, mode) }
    viewModel { (session: Session) -> SpecialistHomeViewModel(session.fullname, get { parametersOf(session.accountId) }) }
    viewModel { (session: Session) -> HomeViewModel(session, get(), storage = getOrNull()) }
    viewModel { (accountId: String) -> RecordsViewModel(accountId, get(), get(), get(), get()) }
    viewModel { (accountId: String, id: String) -> RecordDetailViewModel(accountId, id, get(), get(), get(), get()) }
    viewModel { (accountId: String) -> SyncViewModel(accountId, get(), get(), get(), getOrNull()) }
    viewModel { (session: Session) ->
        ProfileViewModel(session, get(), get(), get(), get(), get { parametersOf(session.accountId) }, get())
    }
    viewModel { (accountId: String) -> NotificationsViewModel(get { parametersOf(accountId) }) }
    viewModel { (session: Session) ->
        RecordViewModel(session, get(), get(), get(), get(), get(), get(), get(), get())
    }
}

internal fun demoModule(name: String, categories: List<CatalogItem>, variants: List<CatalogItem>) = module {
    single { AppVersion() }
    single<PushRegistrar> { PushRegistrar.Disabled }
    single<CoroutineScope> { DemoScope() } onClose { (it as? DemoScope)?.close() }
    single<AuthRepository> { DemoAuthRepository(name) }
    single<ReviewRepository> { DemoReviewRepository() }
    single<NotificationRepository> { DemoNotificationRepository() }
    single<ReviewAudio> { ReviewAudio { _, _, _ -> Outcome.Failure(ApiFailure.NotFound) } }
    single<CatalogRepository> { DemoCatalogRepository(categories, variants) }
    single<AudioRecorder> { DemoAudioRecorder(get(), get()) }
    single<TakeAnalyzer> { DemoTakeAnalyzer(get()) }
    single<AudioPlayer> { DemoAudioPlayer(get(), get(), get()) }
    single<AutoSendSettings> { MemoryAutoSendSettings() }
    single<SentLog> { MemorySentLog() }
    // The demo never talks to a server, so it is always "online".
    single { ConnectivityMonitor(flowOf(true), ServerReachability(), get()) }
    single<SubmissionQueue> { DemoSubmissionQueue(get(), get(), get()) }
    single<RecordAudio> { RecordAudio { _, item, number -> item.takeFiles.getOrNull(number - 1) } }
}
