package io.github.dain98.hearth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.dain98.hearth.core.Supply
import io.github.dain98.hearth.core.listOfNames
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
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
    val task = rememberTask()
    val needed = house.supplies.filter { it.needed }
    val none = house.supplies.isEmpty()
    Title(if (none) "What do you keep running out of?" else if (needed.isNotEmpty()) "Buy ${listOfNames(needed.map { it.name.lowercase() })}" else "Nothing to buy right now", style = Headline)
    if (none) Text("Add things the house shares, like toilet roll. Hearth estimates when each will run out.")
    if (none) MainButton("Add item", { open("supply:new") }) else QuietButton("Add item", { open("supply:new") })
    ErrorNote(task.error)
    house.supplies.forEach { s ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Edit ${s.name}", role = Role.Button) { open("supply:${s.id}") }, Alignment.CenterStart) { Text(s.name, style = Strong) }
            Box(Modifier.fillMaxWidth().height(18.dp).background(Fold)) { Box(Modifier.fillMaxWidth((s.daysLeft.toFloat() / s.lastsDays).coerceIn(0f, 1f)).height(18.dp).background(Faded)) }
            Text(status(s))
            Actions {
                if (!s.out) QuietButton("It's run out", { task.run { act("POST", "/supplies/${s.id}/out") } }, enabled = !task.busy)
                if (s.needed) MainButton("Bought it", { open("bought:${s.id}") }) else QuietButton("Bought it", { open("bought:${s.id}") })
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Fold))
        }
    }
}

@Composable
fun BoughtEditor(supply: Supply, onClose: () -> Unit) = Editor("Bought ${supply.name.lowercase()}", onClose) {
    val house = LocalHouse.current
    var amount by rememberSaveable { mutableStateOf("") }
    val task = rememberTask()
    val count = house.active.size
    MoneyField("What did you pay?", amount, { amount = it }, hint = (if (count > 1) "Split equally between all $count of you. " else "") + "Leave it empty to only restock.")
    ErrorNote(task.error)
    MainButton("Restock", {
        task.run {
            act("POST", "/supplies/${supply.id}/bought", buildJsonObject { if (amount.isBlank()) put("amount", JsonNull) else put("amount", readMoney(amount, house.currency)) })
            onClose()
        }
    }, enabled = !task.busy)
}

@Composable
fun SupplyEditor(supply: Supply?, onClose: () -> Unit) = Editor(supply?.let { "Edit ${it.name}" } ?: "Add item", onClose) {
    var name by rememberSaveable { mutableStateOf(supply?.name.orEmpty()) }
    var days by rememberSaveable { mutableStateOf("${supply?.lastsDays ?: 30}") }
    val task = rememberTask()
    Field("Item", name, { name = it }, placeholder = "Dishwasher tablets", max = 40)
    Field("How many days does it usually last?", days, { days = it }, hint = (if (supply == null) "Counting starts today. " else "") + "A guess is fine: it adjusts each time you say it's run out.", keyboard = androidx.compose.ui.text.input.KeyboardType.Number, max = 3)
    ErrorNote(task.error)
    MainButton(if (supply != null) "Save item" else "Add item", {
        task.run {
            val body = buildJsonObject { put("name", need(name, "The item's name")); put("lastsDays", days.trim().toIntOrNull() ?: throw Problem("Enter a number of days.")) }
            if (supply != null) act("PUT", "/supplies/${supply.id}", body) else act("POST", "/supplies", body)
            onClose()
        }
    }, enabled = !task.busy)
    if (supply != null) Remove("Delete item", "Stop tracking ${supply.name}?", "/supplies/${supply.id}", onClose)
}
