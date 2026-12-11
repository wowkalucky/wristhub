package ua.wristhub.core

/** Reads CHANGELOG.md: sections start with "## <version>" (anything after the version is ignored). */
object Changelog {
    fun sections(md: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var version: String? = null
        val body = StringBuilder()
        fun flush() { version?.let { out += it to body.toString().trim() }; body.clear() }
        for (line in md.lines()) {
            if (line.startsWith("## ")) {
                flush()
                version = line.removePrefix("## ").trim().split(' ').first()
            } else if (version != null) body.appendLine(line)
        }
        flush()
        return out
    }

    fun section(md: String, version: String): String? = sections(md).firstOrNull { it.first == version }?.second

    /** Sections newer than [lastSeen] and not newer than [current], newest first. */
    fun between(md: String, lastSeen: String, current: String): List<Pair<String, String>> =
        sections(md).filter { (v, _) -> UpdateCheck.isNewer(v, lastSeen) && !UpdateCheck.isNewer(v, current) }
}
