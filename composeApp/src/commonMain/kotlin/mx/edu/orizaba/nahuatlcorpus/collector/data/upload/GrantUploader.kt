package mx.edu.orizaba.nahuatlcorpus.collector.data.upload

import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.GrantResult
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AccessTokens
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp
import mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain.RecordingDraft
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ErrorCode
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** Only ContributionUploader receives this bearer. Renew by replaying its idempotent steps
 * so that a changed cutoff is checked before any request with the new grant. */
class GrantUploader(
    private val auth: RemoteAuthRepository,
    private val http: JsonApiHttp,
    private val io: CoroutineDispatcher,
    private val deviceInfo: String,
) {
    internal suspend fun upload(
        owner: String,
        draft: RecordingDraft,
        recordedAt: Instant,
        sending: (Instant) -> Unit,
    ): UploadResult {
        var rejected: GrantResult.Granted? = null
        repeat(2) {
            when (val grant = auth.uploadGrant(owner, rejected)) {
                GrantResult.Ended -> return UploadResult.PeriodEnded
                GrantResult.NeedSession -> return UploadResult.SignedOut
                GrantResult.Retry, is GrantResult.Pause -> return UploadResult.RetryLater
                is GrantResult.Granted -> {
                    if (recordedAt >= grant.before) return UploadResult.SignedOut
                    sending(grant.until)
                    val tokens = object : AccessTokens {
                        override val accountId = owner
                        override suspend fun current() = Outcome.Success(grant.token)
                        override suspend fun renew(rejected: String) = Outcome.Failure(ApiFailure.Unauthenticated)
                    }
                    val uploader = ContributionUploader(AuthorizedApi(http, tokens), io, deviceInfo)
                    when (val result = uploader.upload(draft, recordedAt.toString())) {
                        UploadResult.SignedOut -> rejected = grant
                        is UploadResult.Rejected -> return if (result.code == ErrorCode.INSUFFICIENT_ROLE)
                            UploadResult.SignedOut else result
                        else -> return result
                    }
                }
            }
        }
        return UploadResult.RetryLater
    }
}
