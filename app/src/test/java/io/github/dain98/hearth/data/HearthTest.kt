package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.Split
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class HearthTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var store: Store

    @Before fun up() { server.start(); store = Store(folder.root) }
    @After fun down() = server.close()

    private val base get() = server.url("/").toString()
    private fun house(name: String) = """{"me":{"id":1,"ntfyTopic":null},"name":"$name","currency":"USD","timezone":"UTC","reminderHour":18,"today":"2026-12-29","week":2973,"ntfyServer":"https://ntfy.sh","ledger":0,"vision":null,
        "members":[{"id":1,"name":"Dain","color":"#edbd45","avatar":null,"isHost":true,"active":true,"paypal":null,"venmo":null,"zelle":null}],"chores":[],"expenses":[],"balances":[{"memberId":1,"amount":0}],"transfers":[],"bills":[],"supplies":[],"somethingNew":[1]}"""
    private fun answer(body: String, code: Int = 200, cookie: String? = null) = server.enqueue(MockResponse.Builder().code(code).body(body).apply { cookie?.let { addHeader("Set-Cookie", it) } }.build())
    private val yes = """{"needsSetup":false,"needsCode":false,"signedIn":true}"""
    private val no = """{"needsSetup":false,"needsCode":false,"signedIn":false}"""
    private suspend fun error(block: suspend () -> Unit): ApiError = try { block(); throw AssertionError("No error") } catch (e: ApiError) { e }
    private suspend fun Hearth.shows(name: String) { withTimeout(3000) { screen.first { it is Screen.Home && it.house.name == name } } }
    private suspend fun home(): Hearth {
        store.connection = Connection(base, listOf(SavedCookie("hearth-http", "abc")))
        answer(yes); answer(house("Ping Pong"))
        return Hearth(store).also { it.start() }
    }

    @Test fun `signing in keeps the cookie for next time, and signing out forgets everything`() = runBlocking {
        val hearth = Hearth(store)
        hearth.start()
        assertEquals(Screen.Connect, hearth.screen.value)
        answer(no); answer(no)
        hearth.connect(base)
        answer("{}", cookie = "hearth-http=secret; Path=/; HttpOnly; SameSite=Strict; Max-Age=1000"); answer(yes); answer(house("Ping Pong"))
        hearth.enter("/login", buildJsonObject {})
        assertEquals(listOf(SavedCookie("hearth-http", "secret")), store.connection!!.cookies)
        repeat(4) { server.takeRequest() }
        assertEquals("hearth-http=secret", server.takeRequest().headers["Cookie"])
        answer("no", 500)
        hearth.signOut()
        assertEquals(emptyList<SavedCookie>(), store.connection!!.cookies)
        assertNull(store.snapshot)
        assertTrue(hearth.screen.value is Screen.Enter)
    }

    @Test fun `the last house still shows when the server is gone`() = runBlocking {
        home()
        server.close()
        val screen = Hearth(store).also { it.start() }.screen.value as Screen.Home
        assertEquals("Ping Pong", screen.house.name)
        assertTrue(screen.offline!!.startsWith("Can't reach Hearth"))
    }

    @Test fun `a session that ended goes back to signing in and hides the house`() = runBlocking {
        val hearth = home()
        answer("""{"error":"Sign in again to continue."}""", 401)
        assertEquals(401, error { hearth.act("POST", "/chores") }.status)
        assertTrue(hearth.screen.value is Screen.Enter)
        assertNull(store.snapshot)
    }

    @Test fun `a conflict passes on the server's reason and shows the newer house`() = runBlocking {
        val hearth = home()
        answer("""{"error":"Allen changed this note."}""", 409); answer(yes); answer(house("Newer"))
        assertEquals("Allen changed this note.", error { hearth.act("PUT", "/notes/1") }.message)
        hearth.shows("Newer")
    }

    @Test fun `a change is never sent twice when the connection drops, and says it's unsure`() = runBlocking {
        val hearth = home()
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
        answer(yes); answer(house("After"))
        val e = error { hearth.act("POST", "/expenses", buildJsonObject {}) }
        assertTrue(e.message, e.unsure)
        hearth.shows("After")
        assertEquals(1, List(server.requestCount) { server.takeRequest() }.count { it.method == "POST" })
    }

    @Test fun `a change doesn't wait for a refresh that's stuck, and isn't undone by it`() = runBlocking {
        val hearth = home()
        server.enqueue(MockResponse.Builder().body(yes).headersDelay(10, TimeUnit.SECONDS).build())
        val refresh = launch { hearth.refresh() }
        repeat(3) { withContext(Dispatchers.IO) { server.takeRequest() } }
        answer(house("After"))
        withTimeout(3000) { hearth.act("POST", "/chores", buildJsonObject {}); refresh.join() }
        assertEquals("After", (hearth.screen.value as Screen.Home).house.name)
        assertNull((hearth.screen.value as Screen.Home).offline)
    }

    @Test fun `something that isn't Hearth is refused, and nothing is remembered`() = runBlocking {
        val hearth = Hearth(store).also { it.start() }
        answer("<html>Router login</html>")
        assertTrue(error { hearth.connect(base) }.message!!.contains("isn't Hearth"))
        assertNull(store.connection)
    }

    @Test fun `the sign-in never follows a redirect to another address`() = runBlocking {
        val other = MockWebServer().also { it.start() }
        other.enqueue(MockResponse(body = yes))
        val api = Api(server.url("/"), listOf(SavedCookie("hearth-http", "abc")))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", other.url("/api/session")).build())
        api.send("GET", "/session")
        assertNull(other.takeRequest().headers["Cookie"])
        other.close()
    }

    @Test fun `addresses and invite links are understood however they're typed`() {
        fun urls(text: String) = readAddress(text)?.candidates?.map { it.toString() }
        assertEquals(listOf("https://elara.ts.net:8445/", "http://elara.ts.net:8445/"), urls(" elara.ts.net:8445 "))
        assertEquals(listOf("http://192.168.1.5:4870/"), urls("http://192.168.1.5:4870/money?x=1"))
        assertEquals("AbC-1", readAddress("https://home.test/join/AbC-1")!!.invite)
        assertNull(readAddress("https://home.test/money")!!.invite)
        listOf("", "my house", "ftp://x.test", "https://").forEach { assertNull(it, readAddress(it)) }
    }

    @Test fun `a split is sent with only the kind that was chosen`() =
        assertEquals("""{"equally":[1,2]}""", json.encodeToString(Split(equally = listOf(1, 2))))

    @Test fun `half a file is treated as no file`() {
        folder.newFile("connection.json").writeText("""{"base":"http""")
        assertNull(store.connection)
    }
}
