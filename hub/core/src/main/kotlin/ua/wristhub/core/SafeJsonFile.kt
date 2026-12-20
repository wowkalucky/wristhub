package ua.wristhub.core

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A data file that is never silently lost: one process-wide lock per path; an existing file that does not pass [valid]
 * is copied aside once (`<name>-unreadable-<time>.json`) and every later write is refused, so nothing overwrites it.
 */
class SafeJsonFile(private val file: File, private val valid: (String) -> Boolean = { t ->
    try { kotlinx.serialization.json.Json.parseToJsonElement(t); true } catch (e: Exception) { false } }) {

    var broken = false
        private set

    private val lock: Any get() = synchronized(locks) { locks.getOrPut(file.absolutePath) { Any() } }

    fun read(): String? = synchronized(lock) {
        if (!file.exists()) return null
        val t = file.readText()
        if (valid(t)) { broken = false; return t }
        if (!broken) {
            broken = true
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            File(file.parentFile, file.nameWithoutExtension + "-unreadable-$stamp.json").writeText(t)
        }
        null
    }

    /** false when refused (the file on disk is unreadable and kept as it is). */
    fun write(text: String): Boolean = synchronized(lock) {
        if (file.exists() && !valid(file.readText())) { broken = true; return false }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        broken = false
        true
    }

    /** Read-modify-write under the same lock. */
    fun update(change: (String?) -> String?): Boolean = synchronized(lock) {
        val cur = read()
        if (broken) return false
        val next = change(cur) ?: return false
        write(next)
    }

    companion object { private val locks = HashMap<String, Any>() }
}
