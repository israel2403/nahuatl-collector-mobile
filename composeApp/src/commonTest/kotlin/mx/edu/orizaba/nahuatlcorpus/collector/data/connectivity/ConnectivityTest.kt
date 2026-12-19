package mx.edu.orizaba.nahuatlcorpus.collector.data.connectivity

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.ApiRequest
import mx.edu.orizaba.nahuatlcorpus.collector.data.remote.JsonApiHttp

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectivityTest {
    @Test
    fun followsTheNetworkAndFlagsTheServerAfterTwoFailedCalls() = runTest {
        val network = MutableStateFlow(true)
        val server = ServerReachability()
        val monitor = ConnectivityMonitor(network, server, backgroundScope)
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value)

        server.failed()
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value, "one failure is not enough")
        server.failed()
        runCurrent()
        assertEquals(Connectivity.SERVER_UNREACHABLE, monitor.state.value)
        server.succeeded()
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value)

        network.value = false
        runCurrent()
        assertEquals(Connectivity.OFFLINE, monitor.state.value)
    }

    @Test
    fun failuresWhileOfflineDoNotCountOnceTheNetworkReturns() = runTest {
        val network = MutableStateFlow(false)
        val server = ServerReachability()
        val monitor = ConnectivityMonitor(network, server, backgroundScope)
        repeat(5) { server.failed() }
        runCurrent()
        assertEquals(Connectivity.OFFLINE, monitor.state.value)

        network.value = true
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value)
    }

    @Test
    fun probesTheServerOnlyWhileItLooksUnreachable() = runTest {
        val server = ServerReachability()
        var probes = 0
        var answers = false
        val monitor = ConnectivityMonitor(MutableStateFlow(true), server, backgroundScope, probe = {
            probes++
            if (answers) server.succeeded() else server.failed()
        }, probeEvery = 30.seconds)
        runCurrent()
        advanceTimeBy(90.seconds)
        assertEquals(0, probes, "no probing while online")

        server.failed()
        server.failed()
        runCurrent()
        advanceTimeBy(61.seconds)
        assertEquals(2, probes)
        assertEquals(Connectivity.SERVER_UNREACHABLE, monitor.state.value)

        answers = true
        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value)
        advanceTimeBy(120.seconds)
        assertEquals(3, probes)
    }

    @Test
    fun httpReportsNetworkAndGatewayFailuresButAnyOtherAnswerAsReachable() = runTest {
        val server = ServerReachability()
        val monitor = ConnectivityMonitor(MutableStateFlow(true), server, backgroundScope)
        var reply: () -> HttpStatusCode = { HttpStatusCode.BadGateway }
        val http = JsonApiHttp(HttpClient(MockEngine {
            val status = reply()
            if (status == HttpStatusCode.ServiceUnavailable) throw kotlinx.io.IOException("offline")
            respond("", status)
        }), "https://api.test", server)
        val request = ApiRequest(HttpMethod.Get, "/api/v1/catalog/variants")

        http.send(request)
        reply = { HttpStatusCode.ServiceUnavailable } // thrown as a network error by the engine above
        http.send(request)
        runCurrent()
        assertEquals(Connectivity.SERVER_UNREACHABLE, monitor.state.value)

        reply = { HttpStatusCode.Unauthorized }
        http.send(request)
        runCurrent()
        assertEquals(Connectivity.ONLINE, monitor.state.value)
    }
}
