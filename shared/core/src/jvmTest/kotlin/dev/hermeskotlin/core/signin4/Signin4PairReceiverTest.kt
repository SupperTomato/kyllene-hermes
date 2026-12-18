package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The desktop's listener and the phone's sender over real loopback sockets (runBlocking: real time). */
class Signin4PairReceiverTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = createHttpClient()
    private val signIn = Signin4PairSignIn(url = "https://gw.fixture.example/", sessionToken = "made-up-token")

    @AfterTest
    fun tearDown() {
        client.close()
        scope.cancel()
    }

    private fun receiver() = Signin4PairReceiver(
        scope, name = "Desk", bind = InetAddress.getLoopbackAddress(),
        addresses = { port -> listOf("127.0.0.1:$port") },
    )

    @Test
    fun bothConfirmThenTheComputerSignsIn(): Unit = runBlocking {
        receiver().use { desk ->
            val offer = assertNotNull(Signin4PairOffer.parse(desk.offer.toUri()))
            val sender = Signin4PairSender(client)
            val started = assertNotNull(sender.hello(offer))
            val compare = withTimeout(5_000) { desk.state.first { it is Signin4PairState.Compare } } as Signin4PairState.Compare
            assertEquals(started.code, compare.code)
            // The phone's user confirms first: the box waits for the computer's.
            assertEquals(Signin4PairOutcome.Sent, sender.send(started, signIn))
            assertEquals(Signin4PairState.Compare(compare.code, confirmed = false, received = true), desk.state.value)
            desk.confirm(true)
            val done = withTimeout(5_000) { desk.state.first { it is Signin4PairState.Done } }
            assertEquals(signIn, (done as Signin4PairState.Done).signIn)
        }
    }

    @Test
    fun onlyTheFirstPhoneIsHeard(): Unit = runBlocking {
        receiver().use { desk ->
            val sender = Signin4PairSender(client)
            val first = assertNotNull(sender.hello(desk.offer))
            // A second phone (or someone who saw the QR code) gets turned away, and can't send either.
            val second = sender.hello(desk.offer)
            assertEquals(null, second)
            desk.confirm(true)
            assertEquals(Signin4PairOutcome.Sent, sender.send(first, signIn))
            assertIs<Signin4PairState.Done>(withTimeout(5_000) { desk.state.first { it is Signin4PairState.Done } })
        }
    }

    @Test
    fun aMismatchEndsItAndNothingIsTaken(): Unit = runBlocking {
        receiver().use { desk ->
            val sender = Signin4PairSender(client)
            val started = assertNotNull(sender.hello(desk.offer))
            desk.confirm(false)
            assertEquals(Signin4PairState.Cancelled, desk.state.value)
            assertEquals(Signin4PairOutcome.Unreachable, sender.send(started, signIn))
        }
    }

    @Test
    fun junkIsTurnedDown(): Unit = runBlocking {
        receiver().use { desk ->
            val address = desk.offer.addresses.first()
            val status = client.post("http://$address$SIGNIN4_PAIR_PATH/box") { setBody("{\"session\":\"x\",\"phone_key\":\"y\",\"box\":\"z\"}") }.status.value
            assertTrue(status in 400..499, "$status")
            assertEquals(Signin4PairState.Waiting, desk.state.value)
        }
    }
}
