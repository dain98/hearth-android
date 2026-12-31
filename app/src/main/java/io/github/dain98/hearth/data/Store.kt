package io.github.dain98.hearth.data

import io.github.dain98.hearth.core.House
import kotlinx.serialization.Serializable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable data class SavedCookie(val name: String, val value: String)

/** Which house this phone belongs to, and its sign-in. */
@Serializable data class Connection(val base: String, val cookies: List<SavedCookie> = emptyList())
@Serializable data class Reminders(val on: Boolean = false, val sentOn: String? = null)
@Serializable data class Snapshot(val base: String, val house: House)

/** Small files in private storage that's never backed up or copied to another phone. */
class Store(private val dir: File) {
    private inline fun <reified T> read(name: String): T? = File(dir, name).takeIf(File::exists)?.let { f ->
        // Anything unreadable, such as after a downgrade, counts as not there.
        runCatching { json.decodeFromString<T>(f.readText()) }.getOrNull()
    }

    /** Moved into place, so being killed halfway never leaves half a file. */
    @Synchronized
    private fun write(name: String, text: String?) {
        val file = File(dir, name)
        if (text == null) { file.delete(); return }
        val next = File(dir, "$name.new")
        next.writeText(text)
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    var connection: Connection?
        get() = read("connection.json")
        set(v) = write("connection.json", v?.let { json.encodeToString(it) })
    // A phone can outlive a debt. Don't keep payment handles or reminder destinations on disk.
    var snapshot: Snapshot?
        get() {
            val saved = read<Snapshot>("house.json") ?: return null
            // Older installs wrote the full response. Replace it even on an offline first launch.
            val h = saved.house
            if (h.ntfyServer.isEmpty() && h.me.ntfyTopic == null && h.members.none { it.paypal != null || it.venmo != null || it.zelle != null }) return saved
            return saved.redacted().also { write("house.json", json.encodeToString(it)) }
        }
        set(v) = write("house.json", v?.let { json.encodeToString(it.redacted()) })

    private fun Snapshot.redacted() = copy(house = house.copy(
        ntfyServer = "", me = house.me.copy(ntfyTopic = null),
        members = house.members.map { it.copy(paypal = null, venmo = null, zelle = null) },
    ))
    var reminders: Reminders
        get() = read("reminders.json") ?: Reminders()
        set(v) = write("reminders.json", json.encodeToString(v))
}
