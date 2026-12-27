package com.focustrace

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.studyroom.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Random
import java.util.concurrent.atomic.AtomicInteger

class RoomRtcTest {
    /** Default is real local WebRTC without reliance on third-party DNS or STUN; opt into production STUN separately. */
    @Test fun manuallyExchangedSignalsCarryRoomBytesBothWays() = runBlocking {
        val externalStun = InstrumentationRegistry.getArguments().getString("rtcExternalStun") == "true"
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull("RTC device test requires connected IPv4 Wi-Fi; connect the emulator to AndroidWifi before running", RoomLan(context).wifi())
        val loop = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ServerSocket(0, 1, loop).use { server ->
            server.soTimeout = 10000
            val invite = RoomInvite(loop.hostAddress!!, server.localPort, "test", "pin")
            val client = CompletableDeferred<Socket>()
            val failure = CompletableDeferred<String>()
            val hostFailures = AtomicInteger()
            val guestFailures = AtomicInteger()
            val host = withContext(Dispatchers.Main) {
                RoomRtc(context, invite, null, {}, { hostFailures.incrementAndGet(); failure.complete("host") }, externalStun)
            }
            var guest: RoomRtc? = null
            val diagnostics = { "host=${host.lastStage}, guest=${guest?.lastStage}, stun=$externalStun" }
            val gatheringTimeout = if (externalStun) 45000L else 15000L
            try {
                val offer = awaitPhase("offer", gatheringTimeout, failure, diagnostics) {
                    JSONObject(host.signal.first { it.isNotEmpty() }).getString("sdp")
                }
                assertTrue("Offer missing data channel", offer.contains("m=application"))
                assertTrue("Offer has no candidate: ${diagnostics()}", offer.lineSequence().any { it.startsWith("a=candidate:") })
                val peer = withContext(Dispatchers.Main) {
                    RoomRtc(context, invite, offer, { client.complete(it) }, { guestFailures.incrementAndGet(); failure.complete("guest") }, externalStun)
                }
                guest = peer
                val answer = awaitPhase("answer", gatheringTimeout, failure, diagnostics) {
                    JSONObject(peer.signal.first { it.isNotEmpty() }).getString("sdp")
                }
                assertTrue("Answer has no candidate: ${diagnostics()}", answer.lineSequence().any { it.startsWith("a=candidate:") })
                withContext(Dispatchers.Main) { host.answer(answer) }
                val socket = awaitPhase("ICE/DTLS/data channel", 20000, failure, diagnostics) { client.await() }
                socket.use {
                    val remote = awaitPhase("host socket bridge", 15000, failure, diagnostics) {
                        withContext(Dispatchers.IO) { server.accept() }
                    }
                    remote.use {
                        socket.soTimeout = 5000
                        remote.soTimeout = 5000
                        awaitPhase("guest to host", 7000, failure, diagnostics) {
                            withContext(Dispatchers.IO) { verifyPayload(socket, remote, 24576, 20261227L) }
                        }
                        awaitPhase("host to guest", 7000, failure, diagnostics) {
                            withContext(Dispatchers.IO) { verifyPayload(remote, socket, 24613, 20261228L) }
                        }
                        // Closing the local TLS-side socket must unblock both bridge directions and report failure.
                        socket.close()
                        val failedSide = withTimeout(5_000) { failure.await() }
                        assertTrue(failedSide == "host" || failedSide == "guest")
                        withContext(Dispatchers.Main) { peer.close(); host.close() }
                        assertTrue(hostFailures.get() <= 1 && guestFailures.get() <= 1)
                    }
                }
            } finally { withContext(NonCancellable + Dispatchers.Main) { guest?.close(); host.close() } }
        }
    }

    private suspend fun <T> awaitPhase(name: String, millis: Long, failure: Deferred<String>, diagnostics: () -> String,
        action: suspend () -> T): T = try {
        withTimeout(millis) {
            coroutineScope {
                val operation = async { action() }
                try {
                    select<T> {
                        operation.onAwait { it }
                        failure.onAwait { throw AssertionError("$name failed in $it: ${diagnostics()}") }
                    }
                } finally { operation.cancel() }
            }
        }
    } catch (e: TimeoutCancellationException) { throw AssertionError("$name timed out: ${diagnostics()}", e) }

    private fun verifyPayload(sender: Socket, receiver: Socket, size: Int, seed: Long) {
        val expected = ByteArray(size)
        Random(seed).nextBytes(expected)
        sender.getOutputStream().apply { write(expected); flush() }
        val actual = ByteArray(size)
        DataInputStream(receiver.getInputStream()).readFully(actual)
        assertArrayEquals(expected, actual)
    }
}