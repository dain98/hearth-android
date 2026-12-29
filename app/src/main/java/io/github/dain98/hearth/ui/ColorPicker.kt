package io.github.dain98.hearth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.dain98.hearth.core.PALETTE
import io.github.dain98.hearth.core.tooAlike
import io.github.dain98.hearth.core.tooDark

private val HEX = Regex("#[0-9a-f]{6}")

@Composable
fun ColorPicker(value: String, taken: List<String>, onChange: (String) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    var typed by rememberSaveable { mutableStateOf(if (PALETTE.any { it.second == value }) "" else value) }
    Text("Your colour")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PALETTE.forEach { (name, hex) ->
            val gone = taken.any { tooAlike(hex, it) }
            Box(
                Modifier.size(48.dp).selectable(hex == value, !gone, Role.RadioButton) { typed = ""; onChange(hex) }.semantics { contentDescription = if (gone) "$name, taken" else name }
                    .then(if (hex == value) Modifier.border(3.dp, Linen) else Modifier).padding(6.dp).background(thread(hex).copy(alpha = if (gone) .35f else 1f))
                    .drawBehind { if (gone) drawLine(Linen, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx()) },
            )
        }
    }
    Field("Or your own, as a code", typed, {
        typed = it.trim().lowercase()
        val hex = if (typed.startsWith("#")) typed else "#$typed"
        if (HEX.matches(hex)) onChange(hex)
    }, placeholder = "#edbd45", max = 7, caps = KeyboardCapitalization.None)
    when {
        HEX.matches(value) && tooDark(value) -> StatusNote("That colour is too dark to see. Pick a lighter one.")
        taken.any { tooAlike(value, it) } -> StatusNote("That's too close to a housemate's colour. Pick another.")
        taken.isNotEmpty() -> Text("Crossed-out colours are too close to a housemate's.", style = Small)
    }
}
