package io.github.dain98.hearth.core

// Brackets only belong to a link in pairs, and punctuation only when more of the link follows.
private const val PAIR = """\([^\s<>"()]*\)|\[[^\s<>"\[\]]*\]"""
private val LINK = Regex("""https?://(?:[^\s<>"()\[\]]|$PAIR)*(?:[^\s<>"()\[\].,;:!?']|$PAIR)""", RegexOption.IGNORE_CASE)

fun linksIn(text: String): List<IntRange> = LINK.findAll(text).map { it.range }.toList()
