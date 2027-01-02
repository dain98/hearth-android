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
import java.time.Instant
import java.util.concurrent.TimeUnit

class HearthTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var store: Store

    @Before fun up() { server.start(); store = Store(folder.root) }
    @After fun down() = server.close()

    private val base get() = server.url("/").toString()
    private fun house(name: String, me: String = """{"id":1,"ntfyTopic":null}""") = """{"me":$me,"name":"$name","currency":"USD","timezone":"UTC","reminderHour":18,"today":"2026-12-29","week":2973,"ntfyServer":"https://ntfy.sh","ledger":0,"vision":null,
        "members":[{"id":1,"name":"Dain","color":"#edbd45","avatar":null,"isHost":true,"active":true,"paypal":null,"venmo":null,"zelle":null}],"chores":[],"expenses":[],"balances":[{"memberId":1,"amount":0}],"transfers":[],"bills":[],"supplies":[],"somethingNew":[1]}"""
    private fun answer(body: String, code: Int = 200, cookie: String? = null) = server.enqueue(MockResponse.Builder().code(code).body(body).apply { cookie?.let { addHeader("Set-Cookie", it) } }.build())
    private val yes = """{"needsSetup":false,"needsCode":false,"signedIn":true}"""
    private val no = """{"needsSetup":false,"needsCode":false,"signedIn":false}"""
    private suspend fun error(block: suspend () -> Unit): ApiError = try { block(); throw AssertionError("No error") } catch (e: ApiError) { e }
    private suspend fun Hearth.shows(name: String) { withTimeout(3000) { screen.first { it is Screen.Home && it.house.name == name } } }
    private suspend fun home(response: String = house("Ping Pong")): Hearth {
        store.connection = Connection(base, listOf(SavedCookie("hearth-http", "abc")))
        answer(yes); answer(response)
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

    private fun feed(id: Long, member: Int = 1) = house("Ping Pong",
        """{"id":$member,"notifications":{"notes":true},"alerts":[{"id":$id,"kind":"notes","message":"A house note changed."}]}""")
    private val morning = Instant.parse("2026-12-29T08:00:00Z")

    @Test fun `phone enable starts at the live feed and neither restarts nor re-enabling replay it`() = runBlocking {
        val hearth = home(feed(1))
        answer(feed(2))
        hearth.remind(true)
        assertNull(store.snapshot!!.house.me.alerts)
        val restarted = Hearth(Store(folder.root))
        val received = mutableListOf<String?>()
        suspend fun poll(id: Long) {
            answer(yes); answer(feed(id))
            restarted.checkReminders(morning) { _, activity -> received.add(activity) }
        }
        poll(2)
        assertTrue(received.isEmpty())
        poll(3)
        poll(3)
        assertEquals(listOf("A house note changed."), received)
        restarted.remind(false)
        answer(feed(4))
        restarted.remind(true)
        poll(4)
        assertEquals(listOf("A house note changed."), received)
        answer("{}")
        restarted.signOut()
        assertEquals(Reminders(), store.reminders)
    }

    @Test fun `starting from an empty feed receives the first alert after opting in elsewhere`() = runBlocking {
        val quiet = house("Ping Pong", """{"id":1,"notifications":{},"alerts":[]}""")
        val hearth = home(quiet)
        answer(quiet)
        hearth.remind(true)
        assertTrue(!store.reminders.activity)
        answer(yes); answer(feed(1))
        var received: String? = null
        hearth.checkReminders(morning) { _, activity -> received = activity }
        assertEquals("A house note changed.", received)
        assertTrue(store.reminders.activity)
        answer(yes); answer(quiet)
        hearth.refresh()
        assertTrue(store.reminders.on && !store.reminders.activity)
        assertEquals(1L, store.reminders.lastAlert)
    }

    @Test fun `disconnecting just before enabling reminders opts in without replaying old alerts`() = runBlocking {
        val hearth = home(feed(1))
        // Drop midway through the body, after OkHttp's automatic GET retry window.
        server.enqueue(MockResponse.Builder().body("{}").setHeader("Content-Length", "20").setHeader("Connection", "close").build())
        hearth.remind(true)
        assertTrue(store.reminders.on)
        assertNull(store.reminders.lastAlert)
        answer(yes); answer(feed(2))
        hearth.checkReminders(morning) { _, _ -> throw AssertionError("Replayed the first live feed") }
        answer(yes); answer(feed(3))
        val received = mutableListOf<String?>()
        hearth.checkReminders(morning) { _, activity -> received.add(activity) }
        assertEquals(listOf("A house note changed."), received)
    }

    @Test fun `an expired session cannot opt into notifications`() = runBlocking {
        val hearth = home(feed(1))
        answer("{}", 401)
        assertEquals(401, error { hearth.remind(true) }.status)
        assertTrue(!store.reminders.on)
        assertTrue(hearth.screen.value is Screen.Enter)
    }

    @Test fun `a failed worker refresh never delivers activity from a previous screen`() = runBlocking {
        val hearth = home(feed(1))
        answer(feed(1))
        hearth.remind(true)
        answer(yes); answer(feed(2))
        hearth.refresh()
        answer("{}", 503)
        hearth.checkReminders(morning) { _, _ -> throw AssertionError("Delivered stale activity") }
        answer(yes); answer(feed(2))
        var received: String? = null
        hearth.checkReminders(morning) { _, activity -> received = activity }
        assertEquals("A house note changed.", received)
    }

    @Test fun `old reminder settings keep their daily stamp but baseline on upgrade and stop on a member change`() = runBlocking {
        home()
        folder.root.resolve("reminders.json").writeText("""{"on":true,"sentOn":"2026-12-29"}""")
        val hearth = Hearth(store)
        answer(yes); answer(feed(5))
        hearth.checkReminders(morning) { _, _ -> throw AssertionError("Replayed the old feed") }
        assertEquals("2026-12-29", store.reminders.sentOn)
        assertTrue(store.reminders.activity)
        answer(yes); answer(feed(6, member = 2))
        hearth.checkReminders(morning) { _, _ -> throw AssertionError("Delivered to another member") }
        assertEquals(Reminders(), store.reminders)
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

    @Test fun `restock retry keeps the operation and the original revision after a lost reply`() = runBlocking {
        fun stock(revision: Long) = house("Stock $revision").replace("\"supplies\":[]",
            """"supplies":[{"id":7,"name":"Tea","lastsDays":30,"stockedOn":"2026-12-29","daysLeft":30,"needed":false,"out":false,"revision":$revision}]""")
        val hearth = home(stock(9))
        val item = (hearth.screen.value as Screen.Home).house.supplies.single()
        suspend fun restock() = hearth.act("POST", "/supplies/7/bought", json.parseToJsonElement("""{"amount":500,"members":[1]}"""), item.revision, "tea-1")
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
        answer(yes); answer(stock(10))
        assertTrue(error { restock() }.unsure)
        hearth.shows("Stock 10")
        answer(stock(10))
        restock()
        val writes = List(server.requestCount) { server.takeRequest() }.filter { it.method == "POST" }
        assertEquals(2, writes.size)
        for (write in writes) {
            assertEquals("\"9\"", write.headers["If-Match"])
            assertEquals("tea-1", write.headers["Idempotency-Key"])
            assertEquals("1", write.headers["X-Hearth-Member"])
        }
    }

    private fun expense(id: Int) = """{"id":$id,"description":"Tea","amount":300,"payerId":1,"date":"2026-12-29","isPayment":false,"hasReceipt":false,"shares":[{"memberId":1,"amount":300}],"revision":$id}"""
    private fun page(version: Int) = house("Page $version").replace("\"expenses\":[]", """"version":$version,"moreExpenses":true,"expenses":[${expense(8)}]""")

    @Test fun `same-day spending pages stay through unchanged refreshes but never outlive a change`() = runBlocking {
        val hearth = home(page(12))
        fun shown() = (hearth.screen.value as Screen.Home).house
        answer("""{"expenses":[${expense(7)}],"moreExpenses":false}""")
        hearth.olderSpending()
        repeat(2) { server.takeRequest() }
        val request = server.takeRequest()
        assertEquals("/api/expenses?beforeDate=2026-12-29&beforeId=8&version=12", request.url.encodedPath + "?" + request.url.encodedQuery)
        assertEquals("1", request.headers["X-Hearth-Member"])
        assertEquals(7L, shown().expenses.last().revision)
        answer(yes); answer(page(12))
        hearth.refresh()
        assertEquals(listOf(8, 7), shown().expenses.map { it.id })
        assertTrue(!shown().moreExpenses)
        assertEquals(listOf(8), store.snapshot!!.house.expenses.map { it.id })
        answer(yes); answer(page(13))
        hearth.refresh()
        assertEquals(listOf(8), shown().expenses.map { it.id })
        answer("""{"error":"Spending changed"}""", 409); answer(yes); answer(page(14))
        assertEquals(409, error { hearth.olderSpending() }.status)
        hearth.shows("Page 14")
        assertEquals(listOf(8), shown().expenses.map { it.id })
    }

    @Test fun `payment and reminder details are live only even after an offline upgrade`() = runBlocking {
        val live = house("Private").replace("\"paypal\":null", """"paypal":"PrivatePay"""")
            .replace("\"ntfyTopic\":null", """"ntfyTopic":"PrivateTopic"""")
        val hearth = home(live)
        assertEquals("PrivatePay", (hearth.screen.value as Screen.Home).house.myself.paypal)
        val file = folder.root.resolve("house.json")
        assertTrue(!file.readText().contains("PrivatePay"))
        file.writeText("""{"base":"$base","house":$live}""")
        server.close()
        val cached = Hearth(store).also { it.start() }.screen.value as Screen.Home
        assertTrue(cached.fromCache)
        assertNull(cached.house.myself.paypal)
        assertNull(cached.house.me.ntfyTopic)
        assertTrue(!file.readText().contains("PrivateTopic"))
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
