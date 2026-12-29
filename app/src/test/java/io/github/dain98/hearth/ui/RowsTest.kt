package io.github.dain98.hearth.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RowsTest {
    @Test fun `prices stay with their own line however the photo is tilted`() {
        val rows = listOf("CORNER MARKET" to null, "Milk" to "4.49", "TOTAL" to "15.76", "CASH" to "20.00", "CHANGE" to "4.24")
        for (degrees in listOf(0, 3, -3, 8, -8)) {
            val a = Math.toRadians(degrees.toDouble())
            fun line(text: String, x: Double, y: Double): Line {
                fun turned(px: Double) = (px * cos(a) - y * sin(a)).toFloat() to (px * sin(a) + y * cos(a)).toFloat()
                val (left, right) = turned(x) to turned(x + text.length * 20)
                return Line(text, left.first, left.second, right.first, right.second, 34f)
            }
            // Words first, then the column of prices, the way the reader returns them.
            val lines = rows.mapIndexed { i, r -> line(r.first, 70.0, i * 60.0) } + rows.mapIndexedNotNull { i, r -> r.second?.let { line(it, 730.0, i * 60.0) } }
            assertEquals("$degrees degrees", "CORNER MARKET\nMilk 4.49\nTOTAL 15.76\nCASH 20.00\nCHANGE 4.24", joinRows(lines))
        }
        assertEquals("", joinRows(emptyList()))
    }
}
