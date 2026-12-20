package mx.edu.orizaba.nahuatlcorpus.collector.data.catalog

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.FakeBackend
import mx.edu.orizaba.nahuatlcorpus.collector.data.MemoryTokenStore
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.FakeSigner
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.RemoteAuthRepository
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheDao
import mx.edu.orizaba.nahuatlcorpus.collector.data.local.CatalogCacheEntity
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.AuthorizedApi
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.getOrNull

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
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
    fun offlineSeedAndStaleCopyNeverWaitForRefresh() = runTest {
        val auth = RemoteAuthRepository(backend.http(), MemoryTokenStore(), StandardTestDispatcher(testScheduler), FakeSigner(), { 0 }) { backend.now }
        auth.login("ana@example.org", "correcta")
        backend.requests.clear()
        var online = false
        val warnings = mutableListOf<String>()
        val catalog = RemoteCatalogRepository(
            AuthorizedApi(backend.http(), { auth.accountId }, auth::tokensFor), cache, { nowMs },
            this, { online }, { warnings += it },
        )
        catalog.categories().getOrNull()?.first() shouldBe CatalogItem("naturaleza", "Naturaleza")
        catalog.variants().getOrNull()?.first() shouldBe CatalogItem("zongolica-ver", "Zongolica")
        coroutineContext.job.children.toList().joinAll()
        backend.requests shouldBe emptyList()

        online = true
        catalog.prefetch()
        coroutineContext.job.children.toList().joinAll()
        cache.rows.keys shouldBe setOf("variants", "categories")
        catalog.variants().getOrNull() shouldBe listOf(CatalogItem("otra", "Otra"))
        coroutineContext.job.children.toList().joinAll()
        backend.requests.clear()
        nowMs += 10 * 60_000
        backend.failures["GET /api/v1/catalog/categories"] = ArrayDeque(listOf(503))
        catalog.categories() shouldBe Outcome.Success(expected)
        backend.requests shouldBe emptyList()
        coroutineContext.job.children.toList().joinAll()
        warnings shouldBe listOf("categories")
        online = false
        catalog.categories() shouldBe Outcome.Success(expected)
    }
}
