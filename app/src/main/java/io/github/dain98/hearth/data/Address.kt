package io.github.dain98.hearth.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where a Hearth might be, best guess first, and the invite it came with if a link was pasted. */
data class Address(val candidates: List<HttpUrl>, val invite: String?)

private fun HttpUrl.origin() = newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build()

/** Reads whatever someone types or pastes: a hostname, an address, or an invite link. Null if it's none of them. */
fun readAddress(text: String): Address? {
    val typed = text.trim()
    if (typed.isEmpty() || typed.any(Char::isWhitespace)) return null
    val urls = if (typed.contains("://")) listOfNotNull(typed.toHttpUrlOrNull())
    // HTTPS first, so that nobody ends up unencrypted without needing to be.
    else listOfNotNull("https://$typed".toHttpUrlOrNull(), "http://$typed".toHttpUrlOrNull())
    if (urls.isEmpty()) return null
    val path = urls[0].pathSegments
    val invite = if (path.size == 2 && path[0] == "join") path[1].ifEmpty { null } else null
    return Address(urls.map { it.origin() }, invite)
}

fun HttpUrl.asBase() = origin()
