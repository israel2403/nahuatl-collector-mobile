package mx.edu.orizaba.nahuatlcorpus.collector.platform

/** Asks for recording permission when needed and reports the result. */
fun interface MicrophonePermission {
    suspend fun request(): Boolean
}
