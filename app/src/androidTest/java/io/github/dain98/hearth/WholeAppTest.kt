package io.github.dain98.hearth

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertTextEquals
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.dain98.hearth.core.House
import io.github.dain98.hearth.data.Screen
import io.github.dain98.hearth.data.json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the whole app against a real, empty Hearth server. Run it with test/app.sh, which starts one.
 */
@RunWith(AndroidJUnit4::class)
class WholeAppTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun see(text: String) = try {
        rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (_: ComposeTimeoutException) {
        val shown = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.Text] }
        throw AssertionError("\"$text\" never appeared. On screen: ${shown.joinToString(" | ")}")
    }
    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasContentDescription(label))
    private fun type(label: String, text: String) { field(label).performScrollTo().performTextReplacement(text) }
    /** Presses without a touch, which can miss a button that's still moving as the keyboard slides away. */
    private fun press(text: String) { see(text); rule.onNode(hasText(text) and hasClickAction()).performScrollTo().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick) }
    private fun pressLabel(label: String) { rule.onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun tab(name: String) { rule.onNode(hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick() }
    private fun addMoney(what: String) { rule.onNodeWithContentDescription("Add").performClick(); press(what) }
    /** Sheets close when something outside them is pressed. */
    private fun closeSheet() { rule.onNode(hasContentDescription("Close sheet")).performClick(); rule.waitForIdle() }
    private fun choose(label: String, option: String) { pressLabel(label); see(option); rule.onNodeWithText(option).performClick() }

    /** A tilted photo of a receipt, shared the way another app would. */
    private fun sharedReceipt(context: Context): Intent {
        val photo = createBitmap(1200, 1200)
        Canvas(photo).apply {
            drawColor(Color.WHITE)
            rotate(3f)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 38f; typeface = Typeface.MONOSPACE }
            listOf("CORNER MARKET" to "", "Milk" to "4.49", "SUBTOTAL" to "14.73", "TOTAL" to "$15.76", "CASH" to "20.00", "CHANGE" to "4.24").forEachIndexed { i, (what, price) ->
                drawText(what, 150f, 150f + i * 90, ink)
                drawText(price, 900f, 150f + i * 90, ink)
            }
        }
        val file = File(context.cacheDir, "photos/test.jpg").apply { parentFile!!.mkdirs() }
        file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return Intent(Intent.ACTION_SEND).setClass(context, MainActivity::class.java).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.photos", file))
    }

    @Test fun setsUpAHouseAndUsesEveryPage() {
        val server = InstrumentationRegistry.getArguments().getString("server")
        assumeNotNull(server)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            see("Find your Hearth")
            type("Address or invite link", "http://10.0.2.2:1")
            press("Continue")
            see("Nothing answered at that address")
            type("Address or invite link", server!!)
            press("Continue")

            see("Set up your house")
            type("What do you call the house?", "Test House")
            choose("Currency", "USD, US Dollar")
            type("Your name", "Dain")
            type("Password", "short")
            press("Set up house")
            see("at least 8 characters.")
            type("Password", "password-1")
            press("Set up house")

            see("Who does what around here?")
            press("Add chore")
            type("Chore", "Bathroom")
            choose("How often", "Every day")
            press("Add chore")
            see("One chore for you this week")
            see("Due today")
            pressLabel("Mark as done: Bathroom")
            see("Due tomorrow")

            tab("Money")
            addMoney("Expense")
            type("What was it for?", "Weekly shop")
            type("Amount (USD)", "12.345")
            press("Add expense")
            see("Enter the amount like")
            type("Amount (USD)", "12.34")
            press("Add a note")
            type("Note", "Includes the cake")
            // Turning the phone mustn't lose what's been typed.
            scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            rule.waitForIdle()
            scenario.recreate()
            see("Weekly shop")
            field("What was it for?").assertTextEquals("Weekly shop")
            scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            press("Add expense")
            see("You paid, all yours")
            see("Includes the cake")

            scenario.onActivity { it.startActivity(sharedReceipt(it)) }
            see("Found a total of $15.76.")
            field("What was it for?").assertTextEquals("CORNER MARKET")
            press("Add expense")
            see("CORNER MARKET")
            see("$15.76")
            // Exercise Share with a configured provider without ever contacting a real service.
            val hearth = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HearthApp).hearth
            val api = hearth.api!!
            runBlocking {
                hearth.act("PUT", "/house/vision", json.parseToJsonElement("""{"url":"https://reader.invalid/v1","model":"reader"}"""))
            }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val shared = sharedReceipt(context)
            val file = File(context.cacheDir, "photos/test.jpg")
            val jpeg = file.readBytes()
            // Hold the first open in progress until the activity has been recreated.
            // The same URI then points at the real photo for the user's second choice.
            check(file.delete())
            Os.mkfifo(file.path, 384)
            scenario.onActivity { it.startActivity(shared) }
            val versioned = (hearth.screen.value as Screen.Home).house.version != null
            if (versioned) {
                see("https://reader.invalid")
                press("Send for reading")
            } else {
                see("can't confirm the reading service")
                rule.onNodeWithText("Send for reading").assertDoesNotExist()
                press("Read on this device only")
            }
            var writer: java.io.FileDescriptor? = null
            rule.waitUntil(5_000) {
                try {
                    writer = Os.open(file.path, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK, 0)
                    true
                } catch (e: ErrnoException) {
                    if (e.errno != OsConstants.ENXIO) throw e
                    false
                }
            }
            try {
                check(file.delete())
                file.writeBytes(jpeg)
                scenario.recreate()
                see("Read on this device only")
                if (versioned) rule.onNodeWithText("Send for reading").assertIsEnabled()
                else rule.onNodeWithText("Send for reading").assertDoesNotExist()
            } finally {
                Os.close(writer!!)
            }
            // The host now changes providers without updating this phone's prompt.
            runBlocking {
                api.send("PUT", "/house/vision", json.parseToJsonElement("""{"url":"https://other.invalid/v1","model":"reader"}"""))
            }
            if (versioned) {
                press("Send for reading")
                see("Receipt scanning settings changed")
                see("https://other.invalid")
                rule.onNodeWithText("https://reader.invalid").assertDoesNotExist()
                rule.onNodeWithText("Send for reading").assertIsEnabled()
            } else rule.onNodeWithText("Send for reading").assertDoesNotExist()
            press("Read on this device only")
            see("Found a total of $15.76.")
            type("What was it for?", "Local scan")
            press("Add expense")
            see("You paid, all yours")
            see("Local scan")
            runBlocking {
                val saved = api.call<House>("GET", "/house").expenses.single { it.description == "Local scan" }
                assertFalse(saved.hasReceipt)
                hearth.act("DELETE", "/house/vision")
            }

            addMoney("Monthly bill")
            type("Bill", "Rent")
            type("Amount (USD)", "1000")
            choose("How is it split?", "Percentage")
            see("$1,000.00")
            rule.onNodeWithContentDescription("Dain, percent").assertIsNotEnabled()
            press("Add bill")
            press("Monthly bills")
            see("You pay, next on")
            rule.onNode(hasText("Rent") and hasClickAction()).performScrollTo().performClick()
            see("Edit monthly bill")
            press("Delete bill")
            see("Stop adding Rent each month?")
            press("Delete bill")
            // Back to the list the bill was opened from.
            see("Rent, broadband, energy")
            pressLabel("Close")

            tab("Supplies")
            press("Add item")
            type("Item", "Dish soap")
            press("Add item")
            see("About 30 days left")
            press("Dish soap")
            press("It's run out")
            see("Buy dish soap")
            pressLabel("Bought Dish soap")
            type("What did you pay? (USD)", "3")
            press("Restock")
            see("Nothing to buy right now")

            tab("Notes")
            press("Add note")
            type("Title", "Wi-Fi")
            type("Note", "Password: hunter2")
            press("Add note")
            see("Edited by you")

            tab("House")
            press("Invite housemate")
            see("/join/")
            closeSheet()
            press("You and how you get paid")
            type("Your name", "Dainy")
            press("Save your settings")
            see("Invite housemate")
            press("Sign out")
            see("Sign in to Hearth")
            type("Your name", "Dainy")
            type("Password", "wrong-password")
            press("Sign in")
            see("don't match")
            type("Password", "password-1")
            press("Sign in")
            see("Bathroom")

            // Older spending must open like the first page, without silently rebasing an open edit.
            tab("Money")
            val signedIn = hearth.api!!
            fun purchase(description: String) = json.parseToJsonElement(
                """{"description":"$description","amount":125,"payerId":1,"date":"2020-01-01","split":{"equally":[1]}}""",
            )
            val oldest = runBlocking {
                val first = signedIn.call<House>("POST", "/expenses", purchase("Old tea"), key = "old-tea").expenses.single { it.description == "Old tea" }
                repeat(50) { signedIn.send("POST", "/expenses", purchase("Other shop $it"), key = "other-shop-$it") }
                hearth.refresh()
                first
            }
            press("Show older spending")
            press("Old tea")
            see("Edit expense")
            if ((hearth.screen.value as Screen.Home).house.version != null) {
                runBlocking {
                    signedIn.send("PUT", "/expenses/${oldest.id}", purchase("Changed elsewhere"), revision = oldest.revision)
                    hearth.refresh()
                }
                type("What was it for?", "Stale edit")
                press("Save expense")
                see("This changed while you had it open.")
                pressLabel("Close")
                press("Show older spending")
                press("Changed elsewhere")
            }
            type("What was it for?", "Tea and cake")
            press("Save expense")
            see("You paid, all yours")
            if (rule.onAllNodesWithText("Show older spending").fetchSemanticsNodes().isNotEmpty()) press("Show older spending")
            see("Tea and cake")
        }
        // A new start shows the house again without signing in.
        ActivityScenario.launch(MainActivity::class.java).use { see("Bathroom") }
    }
}
