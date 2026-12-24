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
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            generateSequence { z.nextEntry }.forEach { e -> if (!e.isDirectory) files[e.name] = z.readBytes() }
        }
        val shared = files["xl/sharedStrings.xml"]?.let { sharedStrings(it) } ?: emptyList()
        val sheet = files["xl/worksheets/sheet1.xml"] ?: files.entries.filter { it.key.startsWith("xl/worksheets/") }.minByOrNull { it.key }?.value
            ?: return emptyList()
        return cells(sheet, shared)
    }

    private fun doc(b: ByteArray) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }.newDocumentBuilder().parse(ByteArrayInputStream(b))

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
