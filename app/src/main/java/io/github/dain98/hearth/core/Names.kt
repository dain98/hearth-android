package io.github.dain98.hearth.core

/** The first letter of a name, or up to three where others in the house start the same way. */
fun initials(name: String, others: List<String>): String {
    fun start(text: String, n: Int) = text.substring(0, text.offsetByCodePoints(0, minOf(n, text.codePointCount(0, text.length))))
    val length = (1..3).firstOrNull { n -> others.none { start(it, n).equals(start(name, n), ignoreCase = true) } } ?: 2
    return start(name, length)
}

fun House.initialsOf(member: Member) = initials(member.name, active.filter { it.id != member.id }.map { it.name })
