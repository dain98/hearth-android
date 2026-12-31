package io.github.dain98.hearth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.dain98.hearth.core.Supply
import io.github.dain98.hearth.core.listOfNames
import io.github.dain98.hearth.data.json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

private fun status(s: Supply) = when {
    s.out -> "Run out"
    s.daysLeft <= 0 -> "Probably run out"
    s.daysLeft == 1 -> "About a day left"
    else -> "About ${s.daysLeft} days left"
}

@Composable
fun SuppliesPage(open: (String) -> Unit) {
    val house = LocalHouse.current
    val needed = house.supplies.filter { it.needed }
    val none = house.supplies.isEmpty()
    Title(if (none) "What do you keep running out of?" else if (needed.isNotEmpty()) "Buy ${listOfNames(needed.map { it.name.lowercase() })}" else "Nothing to buy right now", style = Headline)
    if (none) Text("Add things the house shares, like toilet roll. Hearth estimates when each will run out.")
    if (none) MainButton("Add item", { open("supply:new") })
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    Column {
        house.supplies.sortedByDescending { it.needed }.forEach { s ->
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { picked = s.id }.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = Strong)
                        Text(status(s), style = Small)
                    }
                    if (s.needed) MainButton("Bought it", { open("bought:${s.id}") }, Modifier.semantics { contentDescription = "Bought ${s.name}" })
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(Fold)) { Box(Modifier.fillMaxWidth((s.daysLeft.toFloat() / s.lastsDays).coerceIn(0f, 1f)).height(6.dp).background(Faded)) }
            }
        }
    }
    house.supplies.find { it.id == picked }?.let { s ->
        val task = rememberTask()
        val revision by rememberSaveable(s.id) { mutableStateOf(s.revision) }
        val close = { picked = null }
        Sheet(s.name, close) {
            Text("${status(s)}. It usually lasts ${s.lastsDays} days.")
            Actions {
                MainButton("Bought it", { close(); open("bought:${s.id}") })
                if (!s.out) QuietButton("It's run out", { task.run { act("POST", "/supplies/${s.id}/out", revision = revision); close() } }, enabled = !task.busy)
            }
            ErrorNote(task.error)
            TextAction("Edit item", { close(); open("supply:${s.id}") })
        }
    }
}

@Composable
fun BoughtEditor(supply: Supply, onClose: () -> Unit) = Editor("Bought ${supply.name.lowercase()}", onClose) {
    val house = LocalHouse.current
    var amount by rememberSaveable { mutableStateOf("") }
    val task = rememberTask()
    val revision by rememberSaveable { mutableStateOf(supply.revision) }
    val key = rememberOperationKey()
    val currency = rememberSaveable { house.currency }
    val members = rememberMembers()
    val count = members.size
    val membersChanged = remember(house.members) { house.active.map { it.id } != members }
    val paid = amount.isNotBlank()
    val problem = when {
        !paid -> null
        currency != house.currency -> "The currency has changed. Open this again to check the amount."
        membersChanged -> "The housemates have changed. Open this again to check the split."
        else -> null
    }
    MoneyField("What did you pay?", amount, { amount = it }, hint = (if (count > 1) "Split equally between all $count of you. " else "") + "Leave it empty to only restock.")
    ErrorNote(problem ?: task.error)
    MainButton("Restock", {
        task.run {
            val body = buildJsonObject {
                if (paid) {
                    put("amount", readMoney(amount, currency))
                    put("members", json.encodeToJsonElement(members))
                } else put("amount", JsonNull)
            }
            act("POST", "/supplies/${supply.id}/bought", body, revision, key = key)
            onClose()
        }
    }, enabled = !task.busy && problem == null)
}

@Composable
fun SupplyEditor(supply: Supply?, onClose: () -> Unit) = Editor(supply?.let { "Edit ${it.name}" } ?: "Add item", onClose) {
    val revision by rememberSaveable { mutableStateOf(supply?.revision) }
    var name by rememberSaveable { mutableStateOf(supply?.name.orEmpty()) }
    var days by rememberSaveable { mutableStateOf("${supply?.lastsDays ?: 30}") }
    val task = rememberTask()
    Field("Item", name, { name = it }, placeholder = "Dishwasher tablets", max = 40)
    Field("How many days does it usually last?", days, { days = it }, hint = (if (supply == null) "Counting starts today. " else "") + "A guess is fine: it adjusts each time you say it's run out.", keyboard = androidx.compose.ui.text.input.KeyboardType.Number, max = 3)
    ErrorNote(task.error)
    MainButton(if (supply != null) "Save item" else "Add item", {
        task.run {
            val body = buildJsonObject { put("name", need(name, "The item's name")); put("lastsDays", days.trim().toIntOrNull() ?: throw Problem("Enter a number of days.")) }
            if (supply != null) act("PUT", "/supplies/${supply.id}", body, revision) else act("POST", "/supplies", body)
            onClose()
        }
    }, enabled = !task.busy)
    if (supply != null) Remove("Delete item", "Stop tracking ${supply.name}?", "/supplies/${supply.id}", onClose, revision)
}
