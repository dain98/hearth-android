package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.Invite
import io.github.dain98.hearth.core.Session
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

sealed interface Screen {
    data object Starting : Screen
    data object Connect : Screen
    data class Enter(val base: String, val session: Session) : Screen
    data class Join(val base: String, val token: String, val invite: Invite) : Screen
    /** `offline` says why this might be out of date, or is null when it's current. */
    data class Home(val house: House, val offline: String?) : Screen
}

/** The one place that holds the house. The server answers every change with the whole house, so that's all there is to keep. */
class Hearth(private val store: Store, private val io: CoroutineDispatcher = Dispatchers.IO) {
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
    suspend fun start() = withContext(io) {
        turn.withLock {
            if (state.value !is Screen.Starting) return@withLock
            val c = store.connection
            if (c == null) { state.value = Screen.Connect; return@withLock }
            use(c.base, c.cookies)
            store.snapshot?.takeIf { it.base == c.base && c.cookies.isNotEmpty() }?.let { state.value = Screen.Home(it.house, null) }
        }
        refresh()
    }

    private fun show(house: House) {
        state.value = Screen.Home(house, null)
        store.snapshot = Snapshot(api!!.base.toString(), house)
    }

    private fun signedOut() {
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
            store.snapshot = null
            state.value = Screen.Enter(api.base.toString(), session)
        }
    }

    suspend fun refresh(): Unit = withContext(io) { launch { turn.withLock { catchUp() } }.also { refreshing = it }.join() }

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

    /** Sends a change and shows the house as it is afterwards. Finishes even if the screen that asked has gone. */
    suspend fun act(method: String, path: String, body: JsonElement? = null) = withContext(io + NonCancellable) {
        val again = now {
            try {
                show(api!!.call(method, path, body))
                null
            } catch (e: ApiError) {
                if (e.status == 401) signedOut()
                e
            }
        } ?: return@withContext
        // Someone else changed this first, or nobody knows whether it was saved. Show what it looks like now.
        // Not waited for: the message matters more, and the server may be slow or gone.
        if (again.status == 409 || again.unsure) later.launch { refresh() }
        throw again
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
            store.connection = null
            store.snapshot = null
            state.value = Screen.Connect
        }
    }
}
