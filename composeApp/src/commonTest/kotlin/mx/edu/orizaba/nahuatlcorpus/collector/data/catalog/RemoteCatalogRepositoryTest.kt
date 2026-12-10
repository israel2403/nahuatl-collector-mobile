package mx.edu.orizaba.nahuatlcorpus.collector.data.catalog

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.test.Test
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.FakeBackend
import mx.edu.orizaba.nahuatlcorpus.collector.data.MemoryTokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheEntity
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

class RemoteCatalogRepositoryTest {
    private val backend = FakeBackend()
    private val cache = object : CatalogCacheDao {
        val rows = mutableMapOf<String, CatalogCacheEntity>()
        override suspend fun find(kind: String) = rows[kind]
        override suspend fun upsert(entity: CatalogCacheEntity) { rows[entity.kind] = entity }
    }
    private var nowMs = 0L

    private val expected = listOf(CatalogItem("naturaleza", "Naturaleza"), CatalogItem("familia", "Familia"))

    @Test
    fun listsActiveItemsInOrderAndServesTheCopyOffline() = runTest {
        val auth = RemoteAuthRepository(backend.http(), MemoryTokenStore(), StandardTestDispatcher(testScheduler)) { backend.now }
        auth.login("ana@example.org", "correcta")
        val catalog = RemoteCatalogRepository(AuthorizedApi(backend.http(), { auth.accountId }, auth::tokensFor), cache, { nowMs })

        catalog.categories() shouldBe Outcome.Success(expected)

        // Fresh copy: no request at all.
        backend.requests.clear()
        catalog.categories() shouldBe Outcome.Success(expected)
        backend.requests shouldBe emptyList()

        // Stale copy and the server is down: the copy still fills the form.
        nowMs += 10 * 60_000
        backend.failures["GET /api/v1/catalog/categories"] = ArrayDeque(listOf(503))
        catalog.categories() shouldBe Outcome.Success(expected)
    }

    @Test
    fun withoutACopyAnOfflineFailureIsReported() = runTest {
        val auth = RemoteAuthRepository(backend.http(), MemoryTokenStore(), StandardTestDispatcher(testScheduler)) { backend.now }
        auth.login("ana@example.org", "correcta")
        val catalog = RemoteCatalogRepository(AuthorizedApi(backend.http(), { auth.accountId }, auth::tokensFor), cache, { nowMs })
        backend.failures["GET /api/v1/catalog/categories"] = ArrayDeque(listOf(503))

        catalog.categories().shouldBeInstanceOf<Outcome.Failure<ApiFailure>>()
    }
}
