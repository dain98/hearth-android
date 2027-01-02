package io.github.dain98.hearth.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.dain98.hearth.core.LinkPath
import io.github.dain98.hearth.core.Notice
import io.github.dain98.hearth.core.ReceiptFacts
import io.github.dain98.hearth.data.Screen
import io.github.dain98.hearth.data.notificationChanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.util.Currency

@Composable
fun CurrencyChoice(value: String, onChange: (String) -> Unit, hint: String = "") {
    val all = remember { Currency.getAvailableCurrencies().sortedBy { it.currencyCode }.map { it.currencyCode to "${it.currencyCode}, ${it.displayName}" } }
    Choice("Currency", value, all, onChange, hint = hint)
}

@Composable
fun HousePage(open: (String) -> Unit) {
    val house = LocalHouse.current
    val hearth = LocalHearth.current
    val context = LocalContext.current
    val task = rememberTask()
    var link by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    fun makeLink(path: String, about: String) = task.run {
        val api = hearth.api!!
        val made = withContext(Dispatchers.IO) { api.call<LinkPath>("POST", path, buildJsonObject {}) }
        link = api.base.toString().trimEnd('/') + made.path to about
    }
    Title(house.name, style = Headline)
    link?.let { (url, about) ->
        Sheet("Your link", { link = null }) {
            StatusNote("$about It works once, within 7 days.")
            SelectionContainer { Text(url, style = Strong) }
            MainButton("Share link", { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) })
        }
    }
    Column {
        house.active.forEach { m ->
            key(m.id) {
                val manage = house.myself.isHost && m.id != house.me.id
                ListRow(onClick = if (manage) ({ picked = m.id }) else null) {
                    Person(m, Modifier.weight(1f))
                    if (m.isHost) Text("Host", style = Small)
                    if (manage) Drawing(Glyph.NEXT, Faded)
                }
            }
        }
        if (house.myself.isHost) TextAction("Invite housemate", { makeLink("/invites", "Send this to your new housemate.") }, Modifier.padding(top = 4.dp), !task.busy)
        ErrorNote(task.error)
    }
    house.active.find { it.id == picked }?.let { m ->
        val close = { picked = null }
        Sheet(m.name, close) {
            QuietButton("Reset password", { close(); makeLink("/members/${m.id}/reset", "Send this to ${m.name} to choose a new password.") }, enabled = !task.busy)
            Remove("Remove from the house", "Remove ${m.name} from the house? Their turns and share of the bills pass to everyone else, and past spending stays.", "/members/${m.id}", close)
        }
    }
    Column {
        Title("Settings")
        NavRow("You and how you get paid", { open("me") })
        if (house.me.notifications != null) NavRow("Notifications", { open("notifications") })
        if (house.myself.isHost) NavRow("House settings", { open("house") })
        if (house.myself.isHost) NavRow("Receipt scanning", { open("vision") })
        PhoneReminders()
    }
    Column {
        val leaving = rememberTask()
        TextAction("Sign out", { leaving.run { hearth.signOut() } }, enabled = !leaving.busy)
        Text("Connected to ${hearth.api?.base.toString().trimEnd('/')}", style = Small)
    }
}

@Composable
private fun PhoneReminders() {
    val house = LocalHouse.current
    val app = LocalContext.current
    val hearth = LocalHearth.current
    val phone by hearth.reminders.collectAsStateWithLifecycle()
    val task = rememberTask()
    var refused by rememberSaveable { mutableStateOf(false) }
    fun turn(to: Boolean) = task.run { hearth.remind(to) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { yes -> refused = !yes; if (yes) turn(true) }
    Column {
        SwitchRow("Remind me on this phone", phone.on, enabled = !task.busy) { to ->
            val allowed = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (to && !allowed) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else { refused = false; turn(to) }
        }
        if (phone.on) {
            val daily = Notice.entries.any { it.daily && house.me.wants(it) }
            Text(buildString {
                if (daily) append("Daily reminders after ${"%02d:00".format(house.reminderHour)} house time. ")
                if (phone.activity) append("This phone checks for activity about every 15 minutes. ")
                if (daily || phone.activity) {
                    append("Android decides the exact timing.")
                    if (house.me.ntfyTopic != null) append(" You also get notifications through ntfy.")
                } else append("All topics are off. Choose some under Notifications.")
            }, style = Small)
        }
        if (refused) ErrorNote("Android is blocking notifications from Hearth. Allow them in the phone's settings, then try again.")
        ErrorNote(task.error)
    }
}

@Composable
fun NotificationEditor(onClose: () -> Unit) = Editor("Notifications", onClose) {
    val house = LocalHouse.current
    val me = house.me
    val screen by LocalHearth.current.screen.collectAsStateWithLifecycle()
    if ((screen as? Screen.Home)?.fromCache == true || me.notifications == null) {
        StatusNote("Connect to an up-to-date Hearth server to change your notifications.")
        return@Editor
    }
    val task = rememberTask()
    var edits by rememberSaveable { mutableStateOf(emptyMap<Notice, Boolean>()) }
    val changes = remember(edits, me.notifications) { notificationChanges(me, edits) }
    @Composable
    fun Option(notice: Notice, label: String) {
        SwitchRow(label, edits[notice] ?: me.wants(notice), enabled = !task.busy) { value ->
            edits = if (value == me.wants(notice)) edits - notice else edits + (notice to value)
        }
    }
    Text("Your choices apply to all your devices and ntfy. They don’t turn on delivery. Use “Remind me on this phone” under House for that.", style = Small)
    Column {
        Title("Daily reminder")
        Text("One summary after ${"%02d:00".format(house.reminderHour)} house time, only when there’s something to do.", style = Small)
        Option(Notice.DUE_TODAY, "My chores due today")
        Option(Notice.OVERDUE, "My unfinished chores from yesterday")
        Option(Notice.LOW_SUPPLIES, "Supplies running low")
    }
    Column {
        Title("Money")
        Text("Only spending that involves you. You won’t get alerts for your own actions.", style = Small)
        Option(Notice.EXPENSES, "New expenses")
        Option(Notice.BILLS, "Monthly bills added to spending")
        Option(Notice.PAYMENTS, "Payments recorded")
        Option(Notice.CHANGES, "Expenses or payments edited, deleted or undone")
    }
    Column {
        Title("Around the house")
        Text("When a housemate makes a change.", style = Small)
        Option(Notice.HANDOVERS, "My turns handed over or swapped")
        Option(Notice.COMPLETIONS, "Chores completed or reopened")
        Option(Notice.SUPPLIES, "Supplies marked out or restocked")
        Option(Notice.NOTES, "House notes added, edited or deleted")
    }
    Text("Activity alerts leave out names, amounts and note text. Android checks about every 15 minutes and may take longer.", style = Small)
    ErrorNote(task.error)
    MainButton("Save notifications", {
        task.run { act("PUT", "/me/notifications", changes); onClose() }
    }, enabled = !task.busy && changes.isNotEmpty())
}

@Composable
fun HouseEditor(onClose: () -> Unit) = Editor("House settings", onClose) {
    val house = LocalHouse.current
    val task = rememberTask()
    var name by rememberSaveable { mutableStateOf(house.name) }
    var currency by rememberSaveable { mutableStateOf(house.currency) }
    var timezone by rememberSaveable { mutableStateOf(house.timezone) }
    var hour by rememberSaveable { mutableIntStateOf(house.reminderHour) }
    val zones = remember { (listOf(house.timezone, "UTC") + ZoneId.getAvailableZoneIds().filter { "/" in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted()).distinct().map { it to it } }
    Field("House name", name, { name = it }, hint = "A nickname is best. Anyone you send an invite link to can see it.", max = 40)
    CurrencyChoice(currency, { currency = it }, if (currency == house.currency) "" else "Amounts keep their numbers. Only the currency changes.")
    Choice("Timezone", timezone, zones, { timezone = it })
    Choice("Send reminders at", hour, (0..23).map { it to "%02d:00".format(it) }, { hour = it })
    ErrorNote(task.error)
    MainButton("Save house settings", {
        task.run { act("PUT", "/house", buildJsonObject { put("name", need(name, "The house name")); put("currency", currency); put("timezone", timezone); put("reminderHour", hour) }); onClose() }
    }, enabled = !task.busy)
}

@Composable
fun MeEditor(onClose: () -> Unit) = Editor("You", onClose) {
    val screen by LocalHearth.current.screen.collectAsStateWithLifecycle()
    if ((screen as? Screen.Home)?.fromCache == true) {
        StatusNote("Connect to Hearth to see and change your settings.")
        return@Editor
    }
    val house = LocalHouse.current
    val me = house.myself
    val context = LocalContext.current
    val task = rememberTask()
    val photo = rememberTask()
    // Only sent once edited, or saving something else on an old screen would undo a newer name.
    var newName by rememberSaveable { mutableStateOf<String?>(null) }
    val name = newName ?: me.name
    var color by rememberSaveable { mutableStateOf(me.color) }
    var avatar by rememberSaveable { mutableStateOf(me.avatar) }
    var paypal by remember { mutableStateOf<String?>(null) }
    var venmo by remember { mutableStateOf<String?>(null) }
    var zelle by remember { mutableStateOf<String?>(null) }
    var topic by remember { mutableStateOf<String?>(null) }
    // Not saved when the app is put away, because that would write a password to storage.
    var newPassword by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    val none = KeyboardCapitalization.None
    Field("Your name", name, { newName = it }, hint = "You sign in with this too.", max = 24, caps = KeyboardCapitalization.Words)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name.trim().ifEmpty { me.name }, color, avatar, size = 72)
        Text("Your photo shows beside your name, so housemates can tell turns apart.", Modifier.weight(1f), style = Small)
    }
    Actions {
        PhotoButtons(if (avatar != null) "Change photo" else "Add photo", !photo.busy) { uri -> photo.run { avatar = square(openPhoto(context, uri, 512).bitmap, 128).jpeg(85) } }
        if (avatar != null) TextAction("Remove photo", { avatar = null })
    }
    ErrorNote(photo.error)
    ColorPicker(color, house.active.filter { it.id != me.id }.map { it.color }) { color = it }
    Title("How you get paid")
    Text("Housemates who owe you see these under Money." + if (house.currency != "USD") " Venmo and Zelle only show when the house uses US dollars." else "", style = Small)
    Field("PayPal.Me name", paypal ?: me.paypal.orEmpty(), { paypal = it }, hint = "The part after paypal.me/", max = 100, caps = none)
    Field("Venmo username", venmo ?: me.venmo.orEmpty(), { venmo = it }, max = 100, caps = none)
    Field("Zelle email or US phone", zelle ?: me.zelle.orEmpty(), { zelle = it }, max = 100, caps = none)
    Title("Reminders by ntfy")
    Field("Topic", topic ?: house.me.ntfyTopic.orEmpty(), { topic = it }, hint = "The topic you follow on ${house.ntfyServer.substringAfter("://")} in the ntfy app. Leave it empty if you use this app's own reminders.", max = 64, caps = none)
    Title("Password")
    Field("New password", newPassword, { newPassword = it }, hint = "Leave empty to keep yours.", keyboard = KeyboardType.Password, content = ContentType.NewPassword)
    if (newPassword.isNotEmpty()) Field("Current password", currentPassword, { currentPassword = it }, keyboard = KeyboardType.Password, content = ContentType.Password)
    ErrorNote(task.error)
    MainButton("Save your settings", {
        task.run {
            act("PUT", "/me", buildJsonObject {
                if (newName != null) put("name", need(name, "Your name"))
                // Older servers require these even on a name-only edit.
                val full = house.version == null
                if (full || color != me.color) put("color", color)
                if (full || topic != null) put("ntfyTopic", topic ?: house.me.ntfyTopic.orEmpty())
                if (full || paypal != null) put("paypal", paypal ?: me.paypal.orEmpty())
                if (full || venmo != null) put("venmo", venmo ?: me.venmo.orEmpty())
                if (full || zelle != null) put("zelle", zelle ?: me.zelle.orEmpty())
                if (avatar != me.avatar) put("avatar", avatar)
                if (newPassword.isNotEmpty()) { put("newPassword", newPassword); put("currentPassword", currentPassword) }
            })
            onClose()
        }
    }, enabled = !task.busy)
}

private val SERVICES = listOf(
    "https://api.openai.com/v1" to "OpenAI", "https://api.anthropic.com/v1" to "Anthropic", "https://generativelanguage.googleapis.com/v1beta/openai" to "Google Gemini",
    "https://openrouter.ai/api/v1" to "OpenRouter", "http://localhost:11434/v1" to "Ollama, on your own machine",
)
private const val OFF = "off"
private const val OTHER = "other"

@Serializable private data class Model(val id: String, val name: String)
@Serializable private data class Models(val sure: Boolean, val models: List<Model>)

/** A made-up receipt, so a test shows that the model really can see. */
private fun sampleReceipt(): String {
    val picture = createBitmap(420, 420, Bitmap.Config.ARGB_8888)
    Canvas(picture).apply {
        drawColor(android.graphics.Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; typeface = Typeface.MONOSPACE; color = android.graphics.Color.BLACK }
        listOf("CORNER MARKET", "", "Coffee      748", "Bread       325", "", "TOTAL      1073").forEachIndexed { i, line -> drawText(line, 40f, 70f + i * 52, ink) }
    }
    return picture.jpeg(90)
}

@Composable
fun VisionEditor(onClose: () -> Unit) = Editor("Receipt scanning", onClose) {
    val house = LocalHouse.current
    val hearth = LocalHearth.current
    val saved = house.vision
    var service by rememberSaveable { mutableStateOf(if (saved == null) OFF else if (SERVICES.any { it.first == saved.url }) saved.url else OTHER) }
    var url by rememberSaveable { mutableStateOf(saved?.url.orEmpty()) }
    var model by rememberSaveable { mutableStateOf(saved?.model.orEmpty()) }
    var apiKey by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<Models?>(null) }
    var result by rememberSaveable { mutableStateOf("") }
    val task = rememberTask()
    val search = rememberTask()
    val local = service == SERVICES.last().first
    val keepsKey = saved?.hasKey == true && saved.url == url.trim().trimEnd('/')
    fun access() = buildJsonObject { put("url", url.trim()); if (apiKey.isNotEmpty() || !keepsKey) put("key", apiKey.trim()) }

    Choice(
        "Read receipts with", service, listOf(OFF to "The reader on each phone") + SERVICES + (OTHER to "Another OpenAI-compatible service"),
        { service = it; url = if (it == OFF || it == OTHER) "" else it; model = ""; apiKey = ""; models = null; result = "" },
        hint = if (service == OFF) "Free and private. Struggles with crumpled or faded receipts." else if (local) "Photos stay on your own machine." else "Receipt photos are sent to this service, which may charge for each one.",
    )
    if (service != OFF) {
        if (service == OTHER || local) Field("Address", url, { url = it; models = null }, hint = if (local) "As the Hearth server sees it. If it runs in Docker, use host.docker.internal instead of localhost." else "Usually ends in /v1.", max = 300, keyboard = KeyboardType.Uri)
        Field("API key", apiKey, { apiKey = it; models = null }, hint = if (keepsKey) "One is saved. Leave this empty to keep it." else if (local) "Usually not needed." else "It's kept on the server and never shown again.", max = 400, keyboard = KeyboardType.Password)
        models?.let { found ->
            if (found.models.isEmpty()) Text("None of this service's models can read images.")
            else Choice("Model", model, (if (found.models.any { it.id == model } || model.isEmpty()) emptyList() else listOf(model to model)) + found.models.map { it.id to it.name }, { model = it }, hint = if (found.sure) "Only models that can read images are listed." else "This service doesn't say which models can read images. The test will tell you.")
        } ?: Field("Model", model, { model = it }, hint = "Find the ones you can use, or type an exact name. It has to accept images.", max = 120, caps = KeyboardCapitalization.None)
        QuietButton(if (search.busy) "Finding models…" else "Find models", { search.run { models = withContext(Dispatchers.IO) { hearth.api!!.call("POST", "/house/vision/models", access(), patient = true) } } }, enabled = !search.busy)
        ErrorNote(search.error)
    }
    ErrorNote(task.error)
    if (result.isNotEmpty()) StatusNote(result)
    MainButton(if (task.busy) "Testing…" else if (service == OFF) "Save" else "Save and test", {
        task.run {
            result = ""
            if (service == OFF) {
                act("DELETE", "/house/vision")
                result = "Saved. Receipts are read on each person's own phone or browser."
                return@run
            }
            val body = kotlinx.serialization.json.JsonObject(access() + ("model" to kotlinx.serialization.json.JsonPrimitive(need(model, "The model's name"))))
            val provider = act("PUT", "/house/vision", body).vision?.url ?: throw Problem("Check the saved service and try again.")
            apiKey = ""
            val facts = withContext(Dispatchers.IO) {
                hearth.api!!.call<ReceiptFacts>("POST", "/receipts/read", buildJsonObject {
                    put("image", sampleReceipt()); put("sample", true); put("provider", provider)
                }, patient = true)
            }
            if (facts.amount != 1073L) throw Problem("Saved, but the model misread a simple test receipt. Try one that's made for images.")
            result = "Saved. It read a test receipt correctly."
        }
    }, enabled = !task.busy)
}
