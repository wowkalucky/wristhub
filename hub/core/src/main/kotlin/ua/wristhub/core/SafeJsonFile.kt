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

    private val key = file.absolutePath
    /** The file's version: last change and size. */
    private fun stamp() = file.lastModified() to file.length()
    /** [valid] runs once per file version: our own writes and an unchanged file are not checked again. */
    private fun checked(t: String): Boolean {
        val st = stamp()
        if (synchronized(locks) { okStamps[key] } == st) return true
        return valid(t).also { ok -> if (ok) synchronized(locks) { okStamps[key] = st } }
    }

    fun read(): String? = synchronized(lock) {
        if (!file.exists()) return null
        val t = file.readText()
        if (checked(t)) { broken = false; return t }
        if (!broken) {
            broken = true
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            File(file.parentFile, file.nameWithoutExtension + "-unreadable-$stamp.json").writeText(t)
        }
        null
    }

    /** false when refused (the file on disk is unreadable and kept as it is). */
    fun write(text: String): Boolean = synchronized(lock) {
        if (file.exists() && !checked(file.readText())) { broken = true; return false }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        broken = false
        synchronized(locks) { okStamps[key] = stamp(); decodedCache.remove(key) }
        true
    }

    /**
     * The file decoded by [decode], kept while the file is unchanged (one decoder per file); null when missing,
     * unreadable or not decodable. The result is shared: keep it immutable.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> decoded(decode: (String) -> T?): T? = synchronized(lock) {
        if (!file.exists()) return null
        val st = stamp()
        synchronized(locks) { decodedCache[key] }?.let { (s0, v) -> if (s0 == st) return v as T? }
        val v = read()?.let(decode)
        if (v != null) synchronized(locks) { decodedCache[key] = st to v }
        v
    }

    /** Read-modify-write under the same lock. */
    fun update(change: (String?) -> String?): Boolean = synchronized(lock) {
        val cur = read()
        if (broken) return false
        val next = change(cur) ?: return false
        write(next)
    }

    companion object {
        private val locks = HashMap<String, Any>()
        private val okStamps = HashMap<String, Pair<Long, Long>>()
        private val decodedCache = HashMap<String, Pair<Pair<Long, Long>, Any>>()
    }
}
