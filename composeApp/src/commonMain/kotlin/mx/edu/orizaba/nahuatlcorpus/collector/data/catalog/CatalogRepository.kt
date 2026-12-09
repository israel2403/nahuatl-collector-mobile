package mx.edu.orizaba.nahuatlcorpus.collector.data.catalog

import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.ApiFailure
import mx.edu.orizaba.nahuatlcorpus.shared.jsonapi.Outcome

/** A selectable category or variant (code is what is sent; label is shown). */
data class CatalogItem(val code: String, val label: String)

/** Categories and variants for the metadata form; cached so the form works offline. */
interface CatalogRepository {
    suspend fun categories(): Outcome<List<CatalogItem>, ApiFailure>

    suspend fun variants(): Outcome<List<CatalogItem>, ApiFailure>
}
