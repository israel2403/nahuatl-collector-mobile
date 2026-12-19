package mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the app knows about reaching the platform. */
enum class Connectivity {
    ONLINE,

    /** The phone has no validated network. */
    OFFLINE,

    /** The phone is online, but the last calls to the platform failed. */
    SERVER_UNREACHABLE,
}

/**
 * Results of calls to the platform, reported by the HTTP layer. Any HTTP answer proves the server is
 * reachable; network errors and gateway errors (502–504) count as failures.
 */
class ServerReachability(private val failuresToFlag: Int = 2) {
    private val failures = MutableStateFlow(0)

    val unreachable: Flow<Boolean> = failures.map { it >= failuresToFlag }.distinctUntilChanged()

    fun succeeded() {
        failures.value = 0
    }

    fun failed() {
        failures.update { it + 1 }
    }

    /** Called when the network comes back: failures from the offline period don't count. */
    fun reset() = succeeded()

    companion object {
        /** Statuses that mean the gateway is up but the platform behind it is not. */
        fun isGatewayFailure(status: Int): Boolean = status in 502..504
    }
}

/**
 * Combines the platform's view of the network with [ServerReachability]. While the server looks
 * unreachable, [probe] (one cheap request through the HTTP layer) runs every [probeEvery], so the
 * state recovers without waiting for the user to do something online.
 */
class ConnectivityMonitor(
    network: Flow<Boolean>,
    private val server: ServerReachability,
    scope: CoroutineScope,
    private val probe: suspend () -> Unit = {},
    private val probeEvery: Duration = 30.seconds,
) {
    val state: StateFlow<Connectivity> = combine(
        network.distinctUntilChanged().onEach { available -> if (available) server.reset() },
        server.unreachable,
    ) { available, unreachable ->
        when {
            !available -> Connectivity.OFFLINE
            unreachable -> Connectivity.SERVER_UNREACHABLE
            else -> Connectivity.ONLINE
        }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, Connectivity.ONLINE)

    init {
        scope.launch {
            state.collectLatest { current ->
                while (current == Connectivity.SERVER_UNREACHABLE) {
                    delay(probeEvery)
                    probe()
                }
            }
        }
    }
}
