package ua.wristhub.core.koshel

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** The first sheet of an .xlsx as rows of text cells — a ZIP of XML, read without any spreadsheet library. */
object Xlsx {
    fun rows(bytes: ByteArray): List<List<String>> {
        val files = mutableMapOf<String, ByteArray>()
        // Through the archive's central directory first: some exports (PrivatBank's big ones among them) are written so
        // that a streaming reader sees no entries at all. The stream is the fallback.
        try { files += central(bytes) ?: return emptyList() } catch (e: Exception) {}
        if (files.isEmpty()) try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                generateSequence { z.nextEntry }.forEach { e -> if (!e.isDirectory && e.name.startsWith("xl/")) files[e.name] = capped(z) ?: return emptyList() }
            }
        } catch (e: Exception) { return emptyList() }
        // A spreadsheet never declares a DOCTYPE: one in an untrusted file is an entity attack — refuse it.
        if (files.values.any { String(it, 0, minOf(it.size, 4096)).contains("<!DOCTYPE", ignoreCase = true) }) return emptyList()
        val shared = files["xl/sharedStrings.xml"]?.let { sharedStrings(it) } ?: emptyList()
        val sheet = files["xl/worksheets/sheet1.xml"] ?: files.entries.filter { it.key.startsWith("xl/worksheets/") }.minByOrNull { it.key }?.value
            ?: return emptyList()
        return cells(sheet, shared)
    }

    private const val MAX = 20 * 1024 * 1024 // a statement is kilobytes; anything bigger is not one

    /** null when a part is too big; entries under xl/ only. */
    private fun central(bytes: ByteArray): Map<String, ByteArray>? {
        val tmp = java.io.File.createTempFile("xlsx", ".zip")
        try {
            tmp.writeBytes(bytes)
            java.util.zip.ZipFile(tmp).use { zf ->
                val out = mutableMapOf<String, ByteArray>()
                for (e in zf.entries()) {
                    if (e.isDirectory || !e.name.startsWith("xl/")) continue
                    if (e.size > MAX) return null
                    out[e.name] = zf.getInputStream(e).use { ins -> capped(ins) } ?: return null
                }
                return out
            }
        } finally { tmp.delete() }
    }

    private fun capped(z: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (true) { val n = z.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > MAX) return null }
        return out.toByteArray()
    }

    private fun doc(b: ByteArray) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false; isExpandEntityReferences = false
        try { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (e: Exception) {}
    }.newDocumentBuilder().parse(ByteArrayInputStream(b))

    private fun sharedStrings(b: ByteArray): List<String> {
        val si = doc(b).getElementsByTagName("si")
        return (0 until si.length).map { i -> (si.item(i) as Element).getElementsByTagName("t").let { ts -> (0 until ts.length).joinToString("") { ts.item(it).textContent } } }
    }

    private fun col(ref: String): Int = ref.takeWhile { it.isLetter() }.fold(0) { acc, c -> acc * 26 + (c.uppercaseChar() - 'A' + 1) } - 1

    private fun cells(b: ByteArray, shared: List<String>): List<List<String>> {
        val rows = doc(b).getElementsByTagName("row")
        return (0 until rows.length).map { r ->
            val cs = (rows.item(r) as Element).getElementsByTagName("c")
            val out = mutableListOf<String>()
            for (i in 0 until cs.length) {
                val c = cs.item(i) as Element
                val at = c.getAttribute("r").takeIf { it.isNotEmpty() }?.let { col(it) } ?: out.size
                while (out.size < at) out += ""
                val v = c.getElementsByTagName("v").item(0)?.textContent
                out += when (c.getAttribute("t")) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                    "inlineStr" -> c.getElementsByTagName("t").let { ts -> (0 until ts.length).joinToString("") { ts.item(it).textContent } }
                    else -> v ?: ""
                }
            }
            out.toList()
        }
    }

    /** An Excel serial day number (1900 system) as yyyy-MM-dd. */
    fun excelDate(serial: Double): String = LocalDate.of(1899, 12, 30).plusDays(serial.toLong()).toString()
}
