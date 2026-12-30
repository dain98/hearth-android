package io.github.dain98.hearth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.dain98.hearth.core.PALETTE
import io.github.dain98.hearth.core.tooAlike
import io.github.dain98.hearth.data.Screen
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

private const val SKY = "#7dbbf2"
fun firstFree(taken: List<String>) = PALETTE.map { it.second }.firstOrNull { c -> taken.none { tooAlike(c, it) } } ?: SKY

/** A hanging tea towel above the form, woven in the colour being picked. */
@Composable
private fun Towel(color: String, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Cloth).imePadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        val weave = thread(color).copy(alpha = .55f)
        Box(Modifier.fillMaxWidth().height(150.dp).background(Fold).drawBehind {
            val w = 22.dp.toPx()
            var x = 0f
            while (x < size.width) { drawRect(weave, Offset(x, 0f), Size(w, size.height)); x += 2 * w }
            var y = 0f
            while (y < size.height) { drawRect(weave, Offset(0f, y), Size(size.width, minOf(w, size.height - y))); y += 2 * w }
        })
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(18.dp, 28.dp, 18.dp, 40.dp), Arrangement.spacedBy(18.dp), content = content)
    }

@Composable
fun Connect() = Towel(SKY) {
    val hearth = LocalHearth.current
    var address by rememberSaveable { mutableStateOf("") }
    val task = rememberTask()
    val go = { task.run { hearth.connect(address) } }
    Title("Find your Hearth", style = Headline)
    Text("Enter the address you open Hearth at, or paste the invite link someone sent you.")
    Field("Address or invite link", address, { address = it }, placeholder = "hearth.example.com", keyboard = KeyboardType.Uri, max = 500, onGo = go)
    ErrorNote(task.error)
    MainButton(if (task.busy) "Looking…" else "Continue", go, enabled = !task.busy)
}

@Composable
private fun ColumnScope.Where(base: String) {
    val hearth = LocalHearth.current
    val task = rememberTask()
    if (base.startsWith("http:")) Text("This address isn't encrypted, so anyone on the same network could read your password. Use an https:// address if your Hearth has one.", style = Small)
    Text("Connected to ${base.trimEnd('/')}", style = Small)
    TextAction("Use another address", { task.run { hearth.changeAddress() } })
}

@Composable
private fun NewPassword(value: String, onChange: (String) -> Unit) =
    Field("Password", value, onChange, hint = "At least 8 characters.", keyboard = KeyboardType.Password, content = ContentType.NewPassword)

private fun checkPassword(value: String) = if (value.length < 8) throw Problem("Use a password of at least 8 characters.") else value

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) =
    Field("Your name", value, onChange, hint = "You'll sign in with this.", max = 24, caps = KeyboardCapitalization.Words, content = ContentType.NewUsername)

@Composable
fun Login(screen: Screen.Enter) = Towel(SKY) {
    val hearth = LocalHearth.current
    var name by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val task = rememberTask()
    val go = { task.run { hearth.enter("/login", buildJsonObject { put("name", need(name, "Your name")); put("password", password) }) } }
    Title("Sign in to Hearth", style = Headline)
    Field("Your name", name, { name = it }, caps = KeyboardCapitalization.Words, content = ContentType.Username)
    Field("Password", password, { password = it }, hint = "Forgotten it? Ask the host for a reset link, then paste it as the address.", keyboard = KeyboardType.Password, content = ContentType.Password, onGo = go)
    ErrorNote(task.error)
    MainButton("Sign in", go, enabled = !task.busy)
    Where(screen.base)
}

@Composable
fun Setup(screen: Screen.Enter) {
    val hearth = LocalHearth.current
    var code by rememberSaveable { mutableStateOf("") }
    var houseName by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(firstFree(emptyList())) }
    var currency by rememberSaveable { mutableStateOf(runCatching { Currency.getInstance(Locale.getDefault())?.currencyCode }.getOrNull() ?: "USD") }
    val task = rememberTask()
    Towel(color) {
        Title("Set up your house", style = Headline)
        Text("You'll be the host: you can invite housemates and reset their passwords.")
        if (screen.session.needsCode) Field("Setup code", code, { code = it }, hint = "It's in the server's log. It proves this house is yours to set up.", caps = KeyboardCapitalization.None)
        Field("What do you call the house?", houseName, { houseName = it }, hint = "A nickname is best. Anyone you send an invite link to can see it.", placeholder = "The Ping Pong House", max = 40, caps = KeyboardCapitalization.Words)
        CurrencyChoice(currency, { currency = it })
        NameField(name) { name = it }
        NewPassword(password) { password = it }
        ColorPicker(color, emptyList()) { color = it }
        ErrorNote(task.error)
        MainButton("Set up house", {
            task.run {
                hearth.enter("/setup", buildJsonObject {
                    put("code", code); put("houseName", need(houseName, "The house name")); put("name", need(name, "Your name")); put("password", checkPassword(password))
                    put("color", color); put("currency", currency); put("timezone", ZoneId.systemDefault().id)
                })
            }
        }, enabled = !task.busy)
        Where(screen.base)
    }
}

@Composable
fun Join(screen: Screen.Join) {
    val hearth = LocalHearth.current
    val invite = screen.invite
    var name by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(firstFree(invite.takenColors)) }
    val task = rememberTask()
    Towel(color) {
        Title(if (invite.resetFor != null) "Choose a new password, ${invite.resetFor}" else "Join ${invite.houseName}", style = Headline)
        if (invite.resetFor == null) NameField(name) { name = it }
        NewPassword(password) { password = it }
        if (invite.resetFor == null) ColorPicker(color, invite.takenColors) { color = it }
        ErrorNote(task.error)
        MainButton(if (invite.resetFor != null) "Save password" else "Join house", {
            task.run {
                hearth.enter("/invites/${screen.token}", buildJsonObject {
                    if (invite.resetFor == null) { put("name", need(name, "Your name")); put("color", color) }
                    put("password", checkPassword(password))
                })
            }
        }, enabled = !task.busy)
        Where(screen.base)
    }
}
