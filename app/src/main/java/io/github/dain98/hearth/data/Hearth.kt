package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Invite
import io.github.dain98.hearth.core.Session
import io.github.dain98.hearth.core.Spending
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import java.time.Instant

sealed interface Screen {
    data object Starting : Screen
    data object Connect : Screen
    data class Enter(val base: String, val session: Session) : Screen
    data class Join(val base: String, val token: String, val invite: Invite) : Screen
    /** `offline` says why this might be out of date, or is null when it's current. */
    data class Home(val house: House, val offline: String?, val fromCache: Boolean = false) : Screen
}

/** The current snapshot, plus any older spending loaded for that version of the house. */
class Hearth(
    private val store: Store, private val io: CoroutineDispatcher = Dispatchers.IO,
    private val schedule: (Reminders) -> Unit = {},
) {
    private val phone by lazy { MutableStateFlow(store.reminders) }
    val reminders: StateFlow<Reminders> get() = phone
    private val state = MutableStateFlow<Screen>(Screen.Starting)
    val screen: StateFlow<Screen> = state
    @Volatile var api: Api? = null
        private set

    private val later = CoroutineScope(SupervisorJob() + io)

    /** One request at a time, so that a slow refresh can't put back what a change just replaced. */
    private val turn = Mutex()

    /** The refresh that's running, if any. Anything someone asks for cancels it rather than waiting behind it. */
    @Volatile private var refreshing: Job? = null
    private suspend fun <T> now(work: suspend () -> T): T {
        refreshing?.cancel()
        return turn.withLock { work() }
    }

    private fun use(base: String, cookies: List<SavedCookie> = emptyList()) = Api(base.asUrl(), cookies, { store.connection = Connection(base, it) }).also { api = it }

    /** Shows the last house this phone saw, then catches up. */
    suspend fun start() = sync(startingOnly = true)

    private fun restore() {
        val c = store.connection
        if (c == null) {
            savePhone(Reminders())
            state.value = Screen.Connect
            return
        }
        use(c.base, c.cookies)
        val saved = store.snapshot?.takeIf { it.base == c.base && c.cookies.isNotEmpty() }
        if (saved != null) {
            api!!.memberId = saved.house.me.id
            // Bind pre-upgrade phone settings to the last signed-in housemate, not the next one.
            savePhone(phone.value.forHouse(c.base, saved.house.me))
            state.value = Screen.Home(saved.house, "Connecting to Hearth.", fromCache = true)
        } else if (phone.value.base != c.base || c.cookies.isEmpty()) {
            savePhone(Reminders())
        }
    }

    private fun show(house: House) {
        val api = api!!
        api.memberId = house.me.id
        savePhone(phone.value.forHouse(api.base.toString(), house.me))
        val previous = (state.value as? Screen.Home)?.house
        // Leave older pages in memory on an unchanged refresh, never in the offline copy.
        val same = house.version != null && previous != null && previous.version == house.version && previous.me.id == house.me.id
        val visible = if (same && previous.expenses.size > house.expenses.size) {
            house.copy(expenses = previous.expenses, moreExpenses = previous.moreExpenses)
        } else house
        state.value = Screen.Home(visible, null)
        store.snapshot = Snapshot(api.base.toString(), house)
    }

    private fun signedOut() {
        savePhone(Reminders())
        store.snapshot = null
        val base = api!!.base.toString()
        use(base)
        store.connection = Connection(base)
        state.value = Screen.Enter(base, Session(needsSetup = false, signedIn = false))
    }

    private suspend fun load(api: Api) {
        val session = api.call<Session>("GET", "/session")
        if (session.signedIn) show(api.call("GET", "/house"))
        else {
            savePhone(Reminders())
            store.snapshot = null
            api.memberId = null
            state.value = Screen.Enter(api.base.toString(), session)
        }
    }

    suspend fun refresh() = sync()

    private suspend fun sync(startingOnly: Boolean = false, after: () -> Unit = {}) = withContext(io) {
        launch {
            turn.withLock {
                if (state.value is Screen.Starting) restore() else if (startingOnly) return@withLock
                catchUp()
                after()
            }
        }.also { refreshing = it }.join()
    }

    private fun savePhone(next: Reminders) {
        val old = phone.value
        if (next == old) return
        store.reminders = next
        phone.value = next
        if (next.on != old.on || next.activity != old.activity) schedule(next)
    }

    suspend fun remind(on: Boolean) = withContext(io + NonCancellable) {
        authenticated { api, home ->
            if (on == phone.value.on) return@authenticated
            if (!on) {
                savePhone(phone.value.copy(on = false, activity = false, lastAlert = null))
                return@authenticated
            }
            // Never baseline from an old screen. Offline, wait for the first live feed.
            val live = if (home.offline != null) null else try {
                api.call<House>("GET", "/house").also(::show)
            } catch (e: ApiError) {
                if (e.status != 0) throw e
                state.value = home.copy(offline = e.message)
                null
            }
            val me = live?.me ?: home.house.me.copy(alerts = null)
            if (me.id != home.house.me.id) throw ApiError(-1, "The housemate signed in has changed.")
            savePhone(phone.value.copy(on = true).forHouse(api.base.toString(), me))
        }
    }

    /** Keep the fetch, delivery and cursor update in the same turn as sign-out and settings changes. */
    suspend fun checkReminders(now: Instant, notify: (daily: String?, activity: String?) -> Unit) {
        if (!phone.value.on) return
        sync {
            val home = state.value as? Screen.Home ?: return@sync
            savePhone(phone.value.deliver(home, now, notify))
        }
    }

    private suspend fun catchUp() {
        val api = api ?: return
        if (state.value is Screen.Join) return
        try {
            load(api)
        } catch (e: ApiError) {
            if (e.status == 401) return signedOut()
            state.value = when (val now = state.value) {
                is Screen.Home -> now.copy(offline = e.message)
                is Screen.Enter -> now
                else -> Screen.Connect
            }
        }
    }

    private suspend fun <T> authenticated(work: suspend (Api, Screen.Home) -> T): T {
        val origin = api
        return now {
            val home = state.value as? Screen.Home
            if (origin == null || origin !== api || home == null) throw ApiError(401, "Sign in again to continue.")
            try {
                work(origin, home)
            } catch (e: ApiError) {
                if (e.status == 401) signedOut()
                // Show what was actually saved without making the error wait for another request.
                if (e.status == 409 || e.unsure) later.launch { refresh() }
                throw e
            }
        }
    }

    /** Finish a submitted change even if the screen that asked has gone. */
    suspend fun act(method: String, path: String, body: JsonElement? = null, revision: Long? = null, key: String? = null): House =
        withContext(io + NonCancellable) {
            authenticated { api, _ -> api.call<House>(method, path, body, revision = revision, key = key).also(::show) }
        }

    /** Require a live response for consent checks. A failed refresh mustn't fall back to cached settings. */
    suspend fun liveHouse(): House = withContext(io) {
        authenticated { api, _ -> api.call<House>("GET", "/house").also(::show) }
    }

    suspend fun olderSpending() = withContext(io) {
        authenticated { api, home ->
            val house = home.house
            if (!house.moreExpenses || house.version == null) return@authenticated
            val last = house.expenses.last()
            val page = api.call<Spending>("GET", "/expenses?beforeDate=${last.date}&beforeId=${last.id}&version=${house.version}")
            state.value = home.copy(house = house.copy(expenses = house.expenses + page.expenses, moreExpenses = page.moreExpenses))
        }
    }

    suspend fun connect(text: String) = withContext(io) {
        val address = readAddress(text) ?: throw ApiError(-1, "That isn't an address. It looks like hearth.example.com, or paste an invite link.")
        val base = Api.find(address.candidates).toString()
        now {
            val before = api
            val next = use(base)
            try {
                if (address.invite != null) state.value = Screen.Join(base, address.invite, next.call("GET", "/invites/${address.invite}"))
                else load(next)
            } catch (e: ApiError) {
                api = before
                throw e
            }
            store.connection = Connection(base)
        }
    }

    /** Signs in, sets up or joins, then checks that the server really does know this phone. */
    suspend fun enter(path: String, body: JsonElement) = withContext(io + NonCancellable) {
        now {
            val api = api!!
            api.send("POST", path, body)
            if (!api.call<Session>("GET", "/session").signedIn) throw ApiError(-1, "Hearth accepted that but didn't keep you signed in. If it's behind a proxy, check that it passes cookies on.")
            show(api.call("GET", "/house"))
        }
    }

    suspend fun signOut() = withContext(io) {
        now {
            // Forgotten here even if the server can't be reached: someone handing over a phone expects that.
            try { api!!.send("POST", "/logout", buildJsonObject {}) } catch (_: ApiError) {}
            signedOut()
        }
    }

    suspend fun changeAddress() = withContext(io) {
        now {
            api = null
            savePhone(Reminders())
            store.connection = null
            store.snapshot = null
            state.value = Screen.Connect
        }
    }
}
