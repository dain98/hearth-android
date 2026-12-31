@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.dain98.hearth.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.dain98.hearth.core.ALL
import io.github.dain98.hearth.core.Bill
import io.github.dain98.hearth.core.Expense
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.core.ReceiptFacts
import io.github.dain98.hearth.core.Share
import io.github.dain98.hearth.core.Split
import io.github.dain98.hearth.core.Transfer
import io.github.dain98.hearth.core.apportion
import io.github.dain98.hearth.core.moneyInput
import io.github.dain98.hearth.core.parseDecimal
import io.github.dain98.hearth.core.parseMoney
import io.github.dain98.hearth.core.payOptions
import io.github.dain98.hearth.core.percentInput
import io.github.dain98.hearth.core.readReceiptText
import io.github.dain98.hearth.core.rebalance
import io.github.dain98.hearth.core.roomFor
import io.github.dain98.hearth.core.shareOut
import io.github.dain98.hearth.core.splitEqually
import io.github.dain98.hearth.data.ApiError
import io.github.dain98.hearth.data.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

private const val PAGE = 50

@Composable
fun MoneyPage(open: (String) -> Unit) {
    val house = LocalHouse.current
    val hearth = LocalHearth.current
    val older = rememberTask()
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    // The payment in the open sheet: from, to, amount and the ledger then. It's kept as it was when opened, because
    // the house refreshes underneath, and someone may already have sent this amount.
    var settling by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    val balance = house.balances.firstOrNull { it.memberId == house.me.id }?.amount ?: 0
    Title(
        when {
            balance > 0 -> "You're owed ${house.cash(balance)}"
            balance < 0 -> "You owe ${house.cash(-balance)}"
            house.transfers.isNotEmpty() -> "You're settled up"
            else -> "Everyone is settled up"
        }, style = Headline,
    )
    Column {
        house.transfers.sortedByDescending { it.from == house.me.id }.forEach { t ->
            val show = { settling = listOf(t.from.toLong(), t.to.toLong(), t.amount, house.ledger) }
            ListRow(onClick = show) {
                Column(Modifier.weight(1f)) {
                    Text(paying(house, t))
                    if (t.from == house.me.id) Text(house.cash(t.amount), style = Strong)
                }
                if (t.from == house.me.id) MainButton("Settle up", show, Modifier.semantics { contentDescription = "Settle up with ${house.member(t.to).name}" })
                else {
                    Text(house.cash(t.amount), style = Strong)
                    Drawing(Glyph.NEXT, Faded)
                }
            }
        }
        if (house.bills.isNotEmpty()) NavRow("Monthly bills", { open("bills") }) {
            val next = house.bills.minOf { it.nextOn }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Monthly bills")
                    Text("Next on ${dayMonth(next)}", style = Small)
                }
                Text(house.cash(house.bills.sumOf { it.amount }), style = Strong)
            }
        }
    }
    settling?.let { (from, to, amount, after) -> SettleSheet(Transfer(from.toInt(), to.toInt(), amount), after) { settling = null } }

    Column {
        Title("Spending")
        if (house.expenses.isEmpty()) Text("Nothing yet. Add the first thing someone paid for on everyone's behalf.", Modifier.padding(top = 6.dp))
        val expenses = if (house.version == null && house.expenses.size > shown) house.expenses.subList(0, shown) else house.expenses
        expenses.groupBy { it.date.take(7) }.forEach { (_, month) ->
            Text(monthYear(month[0].date), Modifier.padding(top = 10.dp), style = Small)
            month.forEach { e ->
                ListRow(onClick = { open("expense:${e.id}") }) {
                    Column(Modifier.weight(1f)) {
                        if (e.isPayment) Text("${house.nameOf(e.payerId)} paid ${e.shares[0].memberId.let { if (it == house.me.id) "you" else house.member(it).name }} back")
                        else {
                            Text(e.description)
                            Text(house.nameOf(e.payerId) + " paid, " + (e.shares.of(house.me.id)?.takeIf { it > 0 }?.let { if (it == e.amount) "all yours" else "your share ${house.cash(it)}" } ?: "none of it yours"), style = Small)
                        }
                        if (e.note.isNotEmpty()) OneLine(e.note, Small)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(house.cash(e.amount), style = Strong)
                        Text(dayMonth(e.date), style = Small)
                    }
                }
            }
        }
        if (house.moreExpenses || expenses.size < house.expenses.size) {
            TextAction("Show older spending", {
                if (house.moreExpenses) older.run { hearth.olderSpending() } else shown += PAGE
            }, Modifier.padding(top = 6.dp), enabled = !older.busy)
        }
        ErrorNote(older.error)
    }
}

private fun paying(house: House, t: Transfer) = "${house.nameOf(t.from)} ${if (t.from == house.me.id) "pay" else "pays"} ${if (t.to == house.me.id) "you" else house.member(t.to).name}"

/** Ways to pay, for whoever owes it, and marking it as paid. */
@Composable
private fun SettleSheet(t: Transfer, after: Long, onClose: () -> Unit) {
    val house = LocalHouse.current
    val context = LocalContext.current
    val task = rememberTask()
    val key = rememberOperationKey()
    var zelle by rememberSaveable { mutableStateOf(false) }
    val payee = house.member(t.to)
    val current = t in house.transfers
    Sheet("${paying(house, t)} ${house.cash(t.amount)}", onClose) {
        if (!current) StatusNote("This has changed since you opened it. Only mark it as paid if ${house.cash(t.amount)} was already sent.")
        else if (t.from == house.me.id) {
            Actions {
                payOptions(payee.paypal, payee.venmo, payee.zelle, t.amount, house.currency, "Settling up on Hearth").forEach { o ->
                    MainButton(o.service, {
                        if (o.url == null) zelle = !zelle
                        else try { context.startActivity(Intent(Intent.ACTION_VIEW, o.url.toUri())) } catch (_: ActivityNotFoundException) { task.error = "This phone has no app that can open ${o.service}." }
                    }, Modifier.semantics { contentDescription = "Pay ${payee.name} with ${o.service}, ${house.cash(t.amount)}" })
                }
            }
            if (zelle && payee.zelle != null) {
                Text("Zelle only works inside your bank's app, so it can't be opened from here. Send ${house.cash(t.amount)} there to:")
                SelectionContainer { Text(payee.zelle, style = Strong) }
            }
            if (payee.paypal == null && payee.venmo == null && payee.zelle == null) Text("${payee.name} hasn't added PayPal, Venmo or Zelle yet.", style = Small)
        }
        QuietButton("Mark as paid", { task.run { act("POST", "/payments", payment(t.from, t.to, t.amount, after), key = key); onClose() } }, enabled = !task.busy)
        ErrorNote(task.error)
    }
}

/** Everything that can be added under Money. */
@Composable
fun AddMoneySheet(open: (String) -> Unit, scan: (Uri) -> Unit, onClose: () -> Unit) = Sheet("Add", onClose) {
    val house = LocalHouse.current
    // The sheet stays open behind the camera, because closing it would lose the photo.
    val photo = rememberPhotoSource { onClose(); scan(it) }
    fun go(what: String) { onClose(); open(what) }
    Column {
        NavRow("Expense", { go("expense:new") }, seam = Seam)
        NavRow("Photo of a receipt", photo.camera, seam = Seam)
        NavRow("Receipt from your photos", photo.gallery, seam = Seam)
        NavRow("Monthly bill", { go("bill:new") }, seam = if (house.transfers.isEmpty()) Fold else Seam)
        if (house.transfers.isNotEmpty()) NavRow("Payment between housemates", { go("pay") })
    }
}

@Composable
fun BillsPage(open: (String) -> Unit, onClose: () -> Unit) = Editor("Monthly bills", onClose) {
    val house = LocalHouse.current
    if (house.bills.isEmpty()) Text("Rent, broadband, energy: add each once and Hearth splits it every month.")
    else Column {
        house.bills.forEach { b ->
            ListRow(onClick = { open("bill:${b.id}") }) {
                Column(Modifier.weight(1f)) {
                    Text(b.description)
                    Text("${house.nameOf(b.payerId)} ${if (b.payerId == house.me.id) "pay" else "pays"}, next on ${dayMonth(b.nextOn)}", style = Small)
                    if (b.note.isNotEmpty()) Text(b.note, style = Small.copy(color = Linen))
                }
                Text(house.cash(b.amount), style = Strong)
            }
        }
    }
    QuietButton("Add monthly bill", { open("bill:new") })
}

private fun payment(from: Int, to: Int, amount: Long, after: Long) = buildJsonObject { put("from", from); put("to", to); put("amount", amount); put("after", after) }

/** For part payments, and for money already sent when the suggested payments have since changed. */
@Composable
fun PaymentEditor(onClose: () -> Unit) = Editor("Record payment", onClose) {
    val house = LocalHouse.current
    val task = rememberTask()
    val key = rememberOperationKey()
    // What was on screen when this opened. The house refreshes underneath, which mustn't hide a duplicate.
    val after by rememberSaveable { mutableLongStateOf(house.ledger) }
    // Both people come from the same suggestion, so that the money goes the right way.
    val suggested = remember { house.transfers.run { firstOrNull { it.from == house.me.id } ?: firstOrNull { it.to == house.me.id } ?: firstOrNull() } }
    var from by rememberSaveable { mutableIntStateOf(suggested?.from ?: house.me.id) }
    var to by rememberSaveable { mutableIntStateOf(suggested?.to ?: house.active.firstOrNull { it.id != house.me.id }?.id ?: house.me.id) }
    var amount by rememberSaveable { mutableStateOf("") }
    val owing = house.balances.filter { it.amount != 0L }.map { it.memberId }
    MemberChoice("Who paid?", from, { from = it }, include = owing)
    MemberChoice("Who did they pay?", to, { to = it }, include = owing)
    MoneyField("Amount", amount, { amount = it })
    ErrorNote(task.error)
    MainButton("Record payment", {
        task.run {
            act("POST", "/payments", payment(from, to, readMoney(amount, house.currency), after), key = key)
            onClose()
        }
    }, enabled = !task.busy)
}

private enum class Kind { EQUAL, PERCENT, EXACT }

/** The "How is it split?" part of a form, next to [payer] and starting from the shares it already has. Returns what reads it back. */
@Composable
private fun splitFields(members: List<Int>, amount: String, shares: List<Share>?, start: Kind, include: Collection<Int> = emptyList(), percentages: List<Share>? = null, payer: @Composable (Modifier) -> Unit): (() -> Split)? {
    val house = LocalHouse.current
    val currency = house.currency
    val changed = remember(house.members, members) {
        val active = house.active
        active.size != members.size || active.any { it.id !in members }
    }
    val people = people(include)
    var kind by rememberSaveable { mutableStateOf(start) }
    var equally by rememberSaveable { mutableStateOf(shares?.map { it.memberId } ?: members) }
    var exactly by rememberSaveable { mutableStateOf(shares.orEmpty().associate { it.memberId to moneyInput(it.amount, currency) }) }
    var percents by rememberSaveable { mutableStateOf(people.associate { m -> m.id to (percentages?.of(m.id) ?: 0L) }) }
    var choosing by rememberSaveable { mutableStateOf(equally.toSet() != members.toSet()) }
    if (changed) {
        ErrorNote("Someone joined or left the house. Close and reopen this form to check who pays and how the cost is split.")
        return null
    }
    val each = people.map { Share(it.id, percents[it.id] ?: 0) }
    val total = parseMoney(amount, currency)
    SideBySide(payer) { Choice("How is it split?", kind, listOfNotNull(Kind.EQUAL to "Equally", if (percentages != null) Kind.PERCENT to "Percentage" else null, Kind.EXACT to "Amounts"), { kind = it }, it) }
    when (kind) {
        Kind.EQUAL -> if (!choosing) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Between everyone", Modifier.weight(1f))
            TextAction("Change", { choosing = true }, Modifier.semantics { contentDescription = "Change who shares this" })
        } else Column {
            Text("Between")
            people.forEach { m -> CheckRow(m.id in equally, { on -> equally = if (on) equally + m.id else equally - m.id }) { Person(m) } }
        }
        Kind.PERCENT -> PercentSliders(each, { next -> percents = next.associate { it.memberId to it.amount } }, total)
        Kind.EXACT -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { m ->
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Person(m, Modifier.weight(1f))
                        MoneyField(m.name, exactly[m.id].orEmpty(), { exactly = exactly + (m.id to it) }, Modifier.width(150.dp), titled = false)
                    }
                }
            }
            val entered = people.mapNotNull { m -> exactly[m.id]?.takeIf { it.isNotBlank() } }.map { parseMoney(it, currency) }
            if (total != null && null !in entered) {
                val left = total - entered.sumOf { it!! }
                if (left != 0L) StatusNote(if (left > 0) "${house.cash(left)} still to share out." else "The shares are ${house.cash(-left)} over the total.")
            }
        }
    }
    return {
        when (kind) {
            Kind.EQUAL -> Split(equally = equally.ifEmpty { throw Problem("Pick at least one housemate.") })
            Kind.PERCENT -> Split(percentages = each)
            Kind.EXACT -> Split(exactly = people.filter { !exactly[it.id].isNullOrBlank() }.map { Share(it.id, readMoney(exactly.getValue(it.id), currency)) }.ifEmpty { throw Problem("Enter at least one person's share.") })
        }
    }
}

/** One slider each, always adding up to 100%: moving one moves the rest. */
@Composable
private fun PercentSliders(value: List<Share>, onChange: (List<Share>) -> Unit, total: Long?) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val house = LocalHouse.current
    var locked by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    // Where everyone was before this person's slider moved, so sliding to 100% and back restores the others.
    var start by remember { mutableStateOf<Pair<Int, List<Share>>?>(null) }
    var draft by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val each = if (total != null && total > 0) shareOut(Split(percentages = value), total, 0) else emptyList()
    fun move(id: Int, percent: Long) {
        val from = start?.takeIf { it.first == id }?.second ?: value.also { start = id to it }
        onChange(rebalance(from, id, percent, locked))
    }
    value.forEach { (id, amount) ->
        val m = house.member(id)
        val isLocked = id in locked
        val stuck = isLocked || value.all { it.memberId == id || it.memberId in locked }
        Column {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, style = Strong)
                    each.of(id)?.let { Text(house.cash(it), style = Small) }
                }
                Field("${m.name}, percent", draft?.takeIf { it.first == id }?.second ?: percentInput(amount), { text ->
                    val percent = parseDecimal(text, 2)
                    // Too much is cut down to what the locks leave, so show that instead of what was typed.
                    draft = if (percent != null && percent > roomFor(value, id, locked)) null else id to text
                    if (percent != null) move(id, percent)
                }, Modifier.width(112.dp), keyboard = KeyboardType.Decimal, max = 6, enabled = !stuck, titled = false, suffix = "%")
                IconAction(
                    if (isLocked) Glyph.LOCKED else Glyph.UNLOCKED, "Lock ${m.name}", { locked = if (isLocked) locked - id else locked + id; start = null },
                    Modifier.semantics { stateDescription = if (isLocked) "On" else "Off" }, color = if (isLocked) Linen else Faded,
                )
            }
            val colors = SliderDefaults.colors(thumbColor = thread(m.color), activeTrackColor = thread(m.color), inactiveTrackColor = Seam, disabledThumbColor = thread(m.color).copy(alpha = .6f), disabledActiveTrackColor = thread(m.color).copy(alpha = .6f), disabledInactiveTrackColor = Seam.copy(alpha = .6f))
            Slider(
                amount / 100f, { draft = null; move(id, it.roundToLong() * 100) }, Modifier.fillMaxWidth().semantics { contentDescription = "${m.name}, slider"; stateDescription = "${percentInput(amount)}%" }, !stuck, valueRange = 0f..100f,
                colors = colors,
            )
        }
    }
}

@Composable
fun ExpenseEditor(expense: Expense?, photo: Uri?, onClose: () -> Unit) {
    val revision by rememberSaveable { mutableStateOf(expense?.revision) }
    if (expense?.isPayment == true) return Editor("Payment", onClose) {
        val house = LocalHouse.current
        Text("${house.member(expense.payerId).name} paid ${house.member(expense.shares[0].memberId).name} ${house.cash(expense.amount)} on ${dayMonth(expense.date)}.")
        Remove("Delete payment", "Delete this payment? The debt it settled comes back.", "/expenses/${expense.id}", onClose, revision)
    }
    Editor(if (expense != null) "Edit expense" else "Add expense", onClose) {
        val house = LocalHouse.current
        val hearth = LocalHearth.current
        val context = LocalContext.current
        val currency by rememberSaveable { mutableStateOf(house.currency) }
        if (currency != house.currency) {
            ErrorNote("The house currency changed from $currency to ${house.currency}. Reopen the expense and check the amount.")
            return@Editor
        }
        val key = if (expense == null) rememberOperationKey() else null
        val members = rememberMembers()
        val sharers = expense?.shares?.map { it.memberId } ?: members
        val isEqual = expense == null || splitEqually(expense.amount, sharers, expense.payerId).toSet() == expense.shares.toSet()
        // A new scan replaces the last scan, never a saved value or an edit (even an empty one).
        var manualShop by rememberSaveable { mutableStateOf(expense?.description) }
        var manualAmount by rememberSaveable { mutableStateOf(expense?.let { moneyInput(it.amount, currency) }) }
        var manualDate by rememberSaveable { mutableStateOf(expense?.date) }
        var scannedShop by rememberSaveable { mutableStateOf("") }
        var scannedAmount by rememberSaveable { mutableStateOf("") }
        var scannedDate by rememberSaveable { mutableStateOf(house.today) }
        val description = manualShop ?: scannedShop
        val amount = manualAmount ?: scannedAmount
        val date = manualDate ?: scannedDate
        var note by rememberSaveable { mutableStateOf(expense?.note.orEmpty()) }
        var payerId by rememberSaveable { mutableIntStateOf(expense?.payerId ?: house.me.id) }
        var found by rememberSaveable { mutableStateOf("") }
        var pending by rememberSaveable { mutableStateOf(photo) }
        var provider by rememberSaveable { mutableStateOf(house.vision?.url) }
        var receiptUri by rememberSaveable { mutableStateOf<Uri?>(null) }
        var receipt by remember { mutableStateOf<Photo?>(null) }
        var removed by rememberSaveable { mutableStateOf(false) }
        var full by rememberSaveable { mutableStateOf(false) }
        val task = rememberTask()
        val scan = rememberTask()

        // Only versioned servers enforce the provider on the request carrying the photo.
        // A saved snapshot can predate a server rollback, so check the live server too.
        fun House.canReadAt(url: String) = version != null && vision?.url == url
        fun scanPhoto(uri: Uri, attach: Boolean, destination: String? = null) = scan.run {
            found = ""
            val taken = try {
                openPhoto(context, uri)
            } catch (e: Problem) {
                // A blocked stream may fail after the old activity has been destroyed.
                // That failure must not clear the selection now held by the new activity.
                currentCoroutineContext().ensureActive()
                pending = null
                throw e
            }
            var problem = ""
            val byModel = if (destination == null) null else {
                val api = hearth.api ?: throw Problem("Sign in again to continue.")
                fun askAgain(latest: House): Nothing {
                    // Keep the choice open even if the host disabled remote reading.
                    provider = latest.vision?.url ?: destination
                    throw Problem("Receipt scanning settings changed. Check the service and choose how to read the photo again.")
                }
                val live = hearth.liveHouse()
                if (!live.canReadAt(destination) || currency != live.currency || hearth.api !== api) askAgain(live)
                val body = buildJsonObject {
                    put("image", taken.base64)
                    put("provider", destination)
                    put("currency", currency)
                }
                try {
                    withContext(Dispatchers.IO) { api.call<ReceiptFacts>("POST", "/receipts/read", body, patient = true) }
                } catch (e: ApiError) {
                    // The service can change between the live check and the upload.
                    if (e.status == 409) askAgain(hearth.liveHouse())
                    problem = "${e.message} The phone's own reader was used instead. "
                    null
                }
            }
            val facts = byModel ?: readReceiptText(readText(taken.bitmap, currency == "KRW"), currency, house.today)
            // Commit the selection and the results together. Cancellation leaves the URI
            // pending so recreation can resume local OCR or ask again before any upload.
            receipt = if (attach) taken else null
            receiptUri = if (attach) uri else null
            pending = null
            scannedShop = facts.shop.orEmpty()
            scannedDate = facts.date ?: house.today
            scannedAmount = facts.amount?.let { moneyInput(it, currency) }.orEmpty()
            found = problem + if (facts.amount != null) "Found a total of ${house.cash(facts.amount)}. Check it against the receipt before saving." else "Couldn't make out the total. Type the amount in instead."
        }

        val selected = pending
        val destination = provider
        LaunchedEffect(selected) {
            if (selected != null && destination == null) scanPhoto(selected, attach = true)
            else if (selected == null && receipt == null) {
                receiptUri?.let { uri -> scan.run { receipt = openPhoto(context, uri) } }
            }
        }

        val attached by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, expense?.id) {
            if (expense?.hasReceipt == true) value = try { withContext(Dispatchers.IO) { decode(hearth.api!!.run { bytes(receiptUrl(expense.id)) })?.asImageBitmap() } } catch (_: ApiError) { null }
        }
        val image = receipt?.let { remember(it) { it.bitmap.asImageBitmap() } } ?: attached.takeIf { !removed && receiptUri == null }
        if (image != null) Image(image, "Receipt. Tap to change its size.", Modifier.fillMaxWidth().heightIn(max = if (full) 4000.dp else 220.dp).clickable(role = Role.Button) { full = !full }, contentScale = ContentScale.Fit)
        if (selected != null && destination != null) {
            val canSend = house.canReadAt(destination)
            if (canSend) Column {
                Text("Hearth can send this receipt for reading to:")
                Text(destination.toUri().run { "$scheme://${encodedAuthority?.substringAfterLast('@')}" }, style = Strong)
                Text("Or read it on this device without uploading or attaching the photo.")
            } else {
                Text("Hearth can't confirm the reading service. Read on this device without uploading or attaching the photo.")
            }
            Actions {
                MainButton(if (scan.busy) "Reading receipt…" else "Read on this device only", { scanPhoto(selected, attach = false) }, enabled = !scan.busy)
                if (canSend) QuietButton("Send for reading", { scanPhoto(selected, attach = true, destination = destination) }, enabled = !scan.busy)
                TextAction("Cancel", { pending = null; scan.error = "" }, enabled = !scan.busy)
            }
        } else Actions {
            PhotoButtons(if (scan.busy) "Reading receipt…" else if (image != null) "Scan another" else "Scan receipt", !scan.busy && !task.busy) {
                scan.error = ""
                found = ""
                provider = house.vision?.url
                pending = it
            }
            if ((receiptUri != null || (expense?.hasReceipt == true && !removed)) && !scan.busy) {
                TextAction("Remove photo", { receipt = null; receiptUri = null; removed = true; found = "" })
            }
        }
        if (receipt != null) {
            val history = if (house.version != null) " It stays in History even if you delete the expense." else ""
            Text("Saving shares this photo with your housemates.$history", style = Small)
        }
        if (found.isNotEmpty()) StatusNote(found)
        ErrorNote(scan.error)
        Field("What was it for?", description, { manualShop = it }, placeholder = "Weekly shop", max = 80)
        SideBySide({ MoneyField("Amount", amount, { manualAmount = it }, it) }) { DateField("Date", date, { manualDate = it }, it) }
        val involved = expense?.let { listOf(it.payerId) + sharers }.orEmpty()
        val split = splitFields(members, amount, expense?.shares, if (isEqual) Kind.EQUAL else Kind.EXACT, involved) { MemberChoice("Who paid?", payerId, { payerId = it }, it, involved) }
        OptionalNote(note) { note = it }
        ErrorNote(task.error)
        MainButton(if (expense != null) "Save expense" else "Add expense", {
            if (split == null) return@MainButton
            task.run {
                val body = buildJsonObject {
                    put("description", need(description, "The description")); put("note", note); put("amount", readMoney(amount, currency)); put("date", date); put("payerId", payerId)
                    put("currency", currency)
                    put("members", json.encodeToJsonElement(members))
                    put("split", json.encodeToJsonElement(split()))
                    val photo = receipt
                    if (photo != null) put("receipt", photo.base64) else if (removed) put("receipt", JsonNull)
                }
                if (expense != null) act("PUT", "/expenses/${expense.id}", body, revision) else act("POST", "/expenses", body, key = key)
                onClose()
            }
        }, enabled = !task.busy && !scan.busy && pending == null && split != null && (receiptUri == null || receipt != null))
        if (expense != null) Remove("Delete expense", "Delete ${expense.description}? Everyone's balance changes to match.", "/expenses/${expense.id}", onClose, revision)
    }
}

@Composable
fun BillEditor(bill: Bill?, onClose: () -> Unit) = Editor(if (bill != null) "Edit monthly bill" else "Add monthly bill", onClose) {
    val house = LocalHouse.current
    val task = rememberTask()
    val revision by rememberSaveable { mutableStateOf(bill?.revision) }
    val key = if (bill == null) rememberOperationKey() else null
    val members = rememberMembers()
    var description by rememberSaveable { mutableStateOf(bill?.description.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(bill?.note.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(bill?.let { moneyInput(it.amount, house.currency) }.orEmpty()) }
    var day by rememberSaveable { mutableIntStateOf(bill?.day ?: 1) }
    var payerId by rememberSaveable { mutableIntStateOf(bill?.payerId ?: house.me.id) }
    val start = bill?.split
    val percentages = start?.percentages ?: start?.exactly?.let { apportion(ALL, it) } ?: splitEqually(ALL, start?.equally ?: members, payerId)
    Field("Bill", description, { description = it }, placeholder = "Broadband", max = 80)
    SideBySide({ MoneyField("Amount", amount, { amount = it }, it) }) { Choice("Due on day", day, (1..31).map { d -> d to "$d" }, { d -> day = d }, it, hint = if (day > 28) "In shorter months it's added on the last day." else "") }
    val split = splitFields(members, amount, bill?.let { shareOut(it.split, it.amount, it.payerId) }, when { start?.percentages != null -> Kind.PERCENT; start?.exactly != null -> Kind.EXACT; else -> Kind.EQUAL }, percentages = percentages) { MemberChoice("Who pays it?", payerId, { payerId = it }, it) }
    OptionalNote(note) { note = it }
    ErrorNote(task.error)
    MainButton(if (bill != null) "Save bill" else "Add bill", {
        if (split == null) return@MainButton
        task.run {
            val body = buildJsonObject {
                put("description", need(description, "The description")); put("note", note); put("amount", readMoney(amount, house.currency)); put("day", day); put("payerId", payerId)
                put("members", json.encodeToJsonElement(members))
                put("split", json.encodeToJsonElement(split()))
            }
            if (bill != null) act("PUT", "/bills/${bill.id}", body, revision) else act("POST", "/bills", body, key = key)
            onClose()
        }
    }, enabled = !task.busy && split != null)
    if (bill != null) Remove("Delete bill", "Stop adding ${bill.description} each month? Past ones stay in Spending.", "/bills/${bill.id}", onClose, revision)
}
