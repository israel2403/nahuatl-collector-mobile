package mx.edu.orizaba.nahuatlcorpus.collector.feature.record.domain

internal data class LoudnessHint(
    private val lastChunkEndMs: Long = 0,
    private val loudSinceMs: Long? = null,
    private val shownForRun: Boolean = false,
    private val visibleUntilMs: Long = 0,
) {
    val visible: Boolean get() = lastChunkEndMs < visibleUntilMs

    /** Each level represents the audio chunk ending at [elapsedMs]. */
    fun accept(dbfs: Double, elapsedMs: Long): LoudnessHint {
        if (elapsedMs <= lastChunkEndMs) return this
        val start = if (dbfs >= LOUD_DBFS) loudSinceMs ?: lastChunkEndMs else null
        val trigger = start != null && !shownForRun && elapsedMs >= visibleUntilMs && elapsedMs - start >= LOUD_MS
        return LoudnessHint(
            lastChunkEndMs = elapsedMs,
            loudSinceMs = start,
            shownForRun = start != null && (shownForRun || trigger),
            visibleUntilMs = if (trigger) elapsedMs + HINT_MS else visibleUntilMs,
        )
    }

    private companion object {
        const val LOUD_DBFS = -1.0
        const val LOUD_MS = 300L
        const val HINT_MS = 2_000L
    }
}
