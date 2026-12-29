package io.github.dain98.hearth.core

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

private const val CLOTH = "#171f42"

/** Smallest OKLab distance at which two threads still read as different people. */
private const val MIN_DISTANCE = 0.08

private fun channels(hex: String) = listOf(1, 3, 5).map { i ->
    val c = hex.substring(i, i + 2).toInt(16) / 255.0
    if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

private fun oklab(hex: String): List<Double> {
    val (r, g, b) = channels(hex)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return listOf(
        0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
    )
}

private fun luminance(hex: String): Double {
    val (r, g, b) = channels(hex)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

fun tooAlike(a: String, b: String) = sqrt(oklab(a).zip(oklab(b)) { x, y -> (x - y) * (x - y) }.sum()) < MIN_DISTANCE

/** Whether a thread would be hard to see on the dark cloth. */
fun tooDark(hex: String) = (luminance(hex) + 0.05) / (luminance(CLOTH) + 0.05) < 3

/** Every pair here is further apart than MIN_DISTANCE, so one choice never blocks another. */
val PALETTE = listOf(
    "Red" to "#f3776f", "Raspberry" to "#e14074", "Rust" to "#c46b39", "Orange" to "#f0954f", "Mustard" to "#edbd45", "Khaki" to "#aa9e7b",
    "Olive" to "#968800", "Lime" to "#7fca23", "Sage" to "#c2e5a7", "Mint" to "#7af87c", "Green" to "#64c08f", "Emerald" to "#04a322",
    "Aqua" to "#55f2ed", "Sky" to "#7dbbf2", "Slate" to "#688ca0", "Blue" to "#457cfd", "Violet" to "#9c72fe", "Lilac" to "#b9a3f3",
    "Lavender" to "#f1c5fe", "Orchid" to "#ed7ef8", "Magenta" to "#c54ebe", "Pink" to "#f19cc3", "Mauve" to "#b16f8a", "Linen" to "#eef0f8",
)
