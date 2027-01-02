package io.github.dain98.hearth

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.data.Hearth
import io.github.dain98.hearth.data.Screen
import io.github.dain98.hearth.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A photo shared from another app, waiting for the house to be open. */
    private var shared by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) take(intent)
        val hearth = (application as HearthApp).hearth
        lifecycleScope.launch {
            hearth.start()
            repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { hearth.refresh(); delay(60_000) } }
        }
        setContent { HearthTheme { CompositionLocalProvider(LocalHearth provides hearth) { Main(hearth, shared) { shared = null } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) shared = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
    }
}

@Composable
private fun Main(hearth: Hearth, shared: Uri?, onTaken: () -> Unit) {
    val screen by hearth.screen.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Cloth)) {
        when (val s = screen) {
            Screen.Starting -> {}
            Screen.Connect -> Connect()
            is Screen.Enter -> if (s.session.needsSetup) Setup(s) else Login(s)
            is Screen.Join -> { BackHandler { }; Join(s) }
            is Screen.Home -> key(s.house.me.id) {
                CompositionLocalProvider(LocalHouse provides s.house) { Home(s.house, s.offline, hearth, shared, onTaken) }
            }
        }
    }
}

private val TABS = listOf("Rota", "Money", "Supplies", "Notes", "House")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(house: House, offline: String?, hearth: Hearth, shared: Uri?, onTaken: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // What's open over the pages, as text so that it survives Android closing the app.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var opened by rememberSaveable { mutableIntStateOf(0) }
    // The list of bills stays underneath a bill opened from it.
    var under by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val open = { what: String -> photo = null; opened++; under = editing.takeIf { it == "bills" }; editing = what }
    val scan = { uri: Uri -> open("expense:new"); photo = uri }
    LaunchedEffect(shared) { if (shared != null) { tab = 1; scan(shared); onTaken() } }

    BackHandler(tab != 0) { tab = 0 }
    val pages = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().then(if (editing != null) Modifier.clearAndSetSemantics {} else Modifier).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().height(7.dp).clearAndSetSemantics {}) { house.active.forEach { Box(Modifier.weight(1f).height(7.dp).background(thread(it.color))) } }
        if (offline != null) Box(Modifier.fillMaxWidth().background(Fold).padding(18.dp, 10.dp)) { StatusNote("$offline You're seeing the last version that loaded.") }
        // Empty pages have their own button in the middle of the page instead.
        val add = when (tab) {
            0 -> if (house.chores.isEmpty()) null else "Add chore" to { open("chore:new") }
            1 -> "Add" to { adding = true }
            2 -> if (house.supplies.isEmpty()) null else "Add item" to { open("supply:new") }
            3 -> if (house.notes.isEmpty()) null else "Add note" to { open("note:new") }
            else -> null
        }
        PullToRefreshBox(pulling, { scope.launch { pulling = true; hearth.refresh(); pulling = false } }, Modifier.weight(1f).fillMaxWidth()) {
            pages.SaveableStateProvider(tab) {
                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(18.dp, 24.dp, 18.dp, if (add == null) 32.dp else 96.dp), Arrangement.spacedBy(24.dp)) {
                        when (tab) {
                            0 -> RotaPage(open)
                            1 -> MoneyPage(open)
                            2 -> SuppliesPage(open)
                            3 -> NotesPage(open)
                            else -> HousePage(open)
                        }
                    }
                }
            }
            if (add != null) Box(
                Modifier.align(Alignment.BottomEnd).padding(18.dp).size(56.dp).background(Linen, Corner).clickable(role = Role.Button, onClick = add.second).semantics { contentDescription = add.first }, Alignment.Center,
            ) { Drawing(Glyph.PLUS, Cloth) }
        }
        val owing = house.transfers.any { it.from == house.me.id }
        val buying = house.supplies.any { it.needed }
        Row(Modifier.fillMaxWidth().background(Fold).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).selectableGroup()) {
            TABS.forEachIndexed { i, name ->
                val waiting = when (i) { 1 -> if (owing) "You owe money" else null; 2 -> if (buying) "Something to buy" else null; else -> null }
                Column(Modifier.weight(1f).selectable(i == tab, role = Role.Tab) { tab = i }.semantics { if (waiting != null) stateDescription = waiting }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (i == tab) Linen else Fold))
                    Box(Modifier.fillMaxWidth().height(53.dp), Alignment.Center) {
                        Text(name, color = if (i == tab) Linen else Faded, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, style = Small)
                        if (waiting != null) Box(Modifier.align(Alignment.TopCenter).padding(top = 7.dp).size(6.dp).background(Linen, CircleShape))
                    }
                }
            }
        }
    }
    if (adding) AddMoneySheet(open, scan) { adding = false }
    editing?.let { what -> key(opened) { Editing(what, house, photo, open) { editing = under; under = null; photo = null } } }
}

/** Opens what was asked for. If someone deleted it meanwhile, what was showing stays, and saving explains. */
@Composable
private fun Editing(what: String, house: House, photo: Uri?, open: (String) -> Unit, close: () -> Unit) {
    val parts = what.split(":")
    val id = parts.getOrNull(1)?.toIntOrNull()
    @Composable
    fun <T : Any> Existing(now: T?, show: @Composable (T?) -> Unit) {
        val original = remember { now }
        if (id != null && original == null) LaunchedEffect(Unit) { close() } else show(original)
    }
    when (parts[0]) {
        "chore" -> Existing(house.chores.find { it.id == id }) { ChoreEditor(it, close) }
        "turn" -> {
            val chore = house.chores.find { it.id == id }
            val turn = chore?.turns?.find { it.due == parts[2] }
            if (chore != null && turn != null) TurnEditor(chore, turn, close) else LaunchedEffect(Unit) { close() }
        }
        "expense" -> Existing(house.expenses.find { it.id == id }) { ExpenseEditor(it, photo, close) }
        "bill" -> Existing(house.bills.find { it.id == id }) { BillEditor(it, close) }
        "bills" -> BillsPage(open, close)
        "pay" -> PaymentEditor(close)
        "supply" -> Existing(house.supplies.find { it.id == id }) { SupplyEditor(it, close) }
        "bought" -> Existing(house.supplies.find { it.id == id }) { s -> if (s != null) BoughtEditor(s, close) }
        "note" -> Existing(house.notes.find { it.id == id }) { NoteEditor(it, close) }
        "me" -> MeEditor(close)
        "notifications" -> NotificationEditor(close)
        "house" -> HouseEditor(close)
        "vision" -> VisionEditor(close)
    }
}
