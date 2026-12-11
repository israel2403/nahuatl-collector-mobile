package mx.edu.orizaba.nahuatlcorpus.collector.feature.review.data

import mx.edu.orizaba.nahuatlcorpus.collector.data.upload.CachedTakeDownloader
import mx.edu.orizaba.nahuatlcorpus.shared.domain.ContributionId
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

internal fun interface ReviewAudio {
    suspend fun take(accountId: String, id: String, number: Int): Outcome<String, ApiFailure>
}

internal class RemoteReviewAudio(private val downloader: CachedTakeDownloader) : ReviewAudio {
    override suspend fun take(accountId: String, id: String, number: Int): Outcome<String, ApiFailure> {
        val contribution = ContributionId.parse(id).getOrNull() ?: return Outcome.Failure(ApiFailure.NotFound)
        return downloader.take(accountId, contribution.value, number)
    }
}
