package ua.wristhub.core.koshel

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The first sheet of a binary Excel workbook (.xls, BIFF8 in an OLE2 compound file) as rows of cells: a String, a
 * Double or null. Enough for bank statements (PrivatBank business statements come only so): shared strings, numbers,
 * RK numbers, inline labels; formatting is ignored.
 */
object Xls {
    private const val END = -2
    private const val FREE = -1

    fun rows(bytes: ByteArray): List<List<Any?>> {
        val wb = workbook(bytes)
        val cells = sheet(wb)
        val maxRow = cells.keys.maxOfOrNull { it.first } ?: return emptyList()
        return (0..maxRow).map { r ->
            val maxCol = cells.keys.filter { it.first == r }.maxOfOrNull { it.second } ?: -1
            (0..maxCol).map { c -> cells[r to c] }
        }
    }

    // --- OLE2 compound file ---

    private fun workbook(b: ByteArray): ByteArray {
        require(b.size >= 512) { "не файл Excel (.xls)" }
        val h = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        require(h.getLong(0) == -0x1ee54e5e1fee3030L) { "не файл Excel (.xls)" }
        val sectorSize = 1 shl h.getShort(30).toInt()
        require(sectorSize == 512 || sectorSize == 4096) { "пошкоджений файл Excel" }
        val sectors = b.size / sectorSize
        val miniSize = 1 shl h.getShort(32).toInt()
        val firstDir = h.getInt(48); val cutoff = h.getInt(56)
        val firstMiniFat = h.getInt(60); var difatNext = h.getInt(68); val difatCount = h.getInt(72)
        fun offset(s: Int) = (s + 1) * sectorSize
        val fatSectors = ArrayList<Int>()
        for (i in 0 until 109) h.getInt(76 + i * 4).takeIf { it >= 0 }?.let { fatSectors += it }
        repeat(minOf(difatCount, sectors)) {
            if (difatNext < 0) return@repeat
            val o = offset(difatNext)
            for (i in 0 until sectorSize / 4 - 1) h.getInt(o + i * 4).takeIf { it >= 0 }?.let { fatSectors += it }
            difatNext = h.getInt(o + sectorSize - 4)
        }
        require(fatSectors.size <= sectors && fatSectors.all { (it + 1) * sectorSize < b.size }) { "пошкоджений файл Excel" }
        val fat = IntArray(fatSectors.size * sectorSize / 4)
        fatSectors.forEachIndexed { i, s -> for (j in 0 until sectorSize / 4) fat[i * sectorSize / 4 + j] = h.getInt(offset(s) + j * 4) }
        fun chain(start: Int): List<Int> {
            val out = ArrayList<Int>(); var s = start
            while (s >= 0 && s < fat.size && out.size <= fat.size) { out += s; s = fat[s] }
            return out
        }
        fun read(start: Int): ByteArray {
            val ch = chain(start); val out = ByteArray(ch.size * sectorSize)
            ch.forEachIndexed { i, s -> System.arraycopy(b, offset(s), out, i * sectorSize, minOf(sectorSize, b.size - offset(s))) }
            return out
        }
        val dir = ByteBuffer.wrap(read(firstDir)).order(ByteOrder.LITTLE_ENDIAN)
        data class Entry(val name: String, val type: Int, val start: Int, val size: Int)
        val entries = (0 until dir.capacity() / 128).map { i ->
            val o = i * 128
            val len = (dir.getShort(o + 64).toInt() / 2 - 1).coerceIn(0, 31)
            val name = String(CharArray(len) { dir.getChar(o + it * 2) })
            Entry(name, dir.get(o + 66).toInt(), dir.getInt(o + 116), dir.getInt(o + 120))
        }
        val book = entries.firstOrNull { it.type == 2 && (it.name == "Workbook" || it.name == "Book") } ?: error("у файлі немає аркуша")
        if (book.size >= cutoff) return read(book.start).copyOf(book.size)
        // A small workbook lives in the mini stream: 64-byte sectors inside the root entry's stream.
        val root = read(entries[0].start)
        val miniFat = if (firstMiniFat < 0) IntArray(0) else ByteBuffer.wrap(read(firstMiniFat)).order(ByteOrder.LITTLE_ENDIAN).let { bb -> IntArray(bb.capacity() / 4) { bb.getInt(it * 4) } }
        val out = ByteArray(book.size); var s = book.start; var pos = 0
        while (s >= 0 && pos < book.size) {
            val n = minOf(miniSize, book.size - pos)
            System.arraycopy(root, s * miniSize, out, pos, n); pos += n
            s = if (s < miniFat.size) miniFat[s] else END
        }
        return out
    }

    // --- BIFF8 records ---

    private class Rec(val type: Int, val data: ByteArray)

    private fun records(wb: ByteArray): List<Rec> {
        val bb = ByteBuffer.wrap(wb).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<Rec>(); var p = 0
        while (p + 4 <= wb.size) {
            val type = bb.getShort(p).toInt() and 0xFFFF; val len = bb.getShort(p + 2).toInt() and 0xFFFF
            if (p + 4 + len > wb.size) break
            out += Rec(type, wb.copyOfRange(p + 4, p + 4 + len)); p += 4 + len
        }
        return out
    }

    /** Reads strings across a record and its CONTINUE parts: a part boundary inside the characters brings a new flags byte. */
    private class Parts(private val parts: List<ByteArray>) {
        var i = 0; var p = 0
        private fun cur() = parts[i]
        private fun fit() { while (i < parts.size && p >= cur().size) { i++; p = 0 } }
        fun u8(): Int { fit(); return cur()[p++].toInt() and 0xFF }
        fun u16(): Int = u8() or (u8() shl 8)
        fun i32(): Int = u16() or (u16() shl 16)
        fun skip(n: Int) { var left = n; while (left > 0) { fit(); val k = minOf(left, cur().size - p); p += k; left -= k } }
        fun string(): String {
            val cch = u16(); var flags = u8()
            val runs = if (flags and 8 != 0) u16() else 0
            val ext = if (flags and 4 != 0) i32() else 0
            val sb = StringBuilder(cch)
            while (sb.length < cch) {
                if (p >= cur().size) { i++; p = 0; flags = u8() } // a new part: its own «high byte» flag
                val wide = flags and 1 != 0
                while (sb.length < cch && p < cur().size) {
                    sb.append(if (wide) (u8() or (u8() shl 8)).toChar() else u8().toChar())
                }
            }
            skip(runs * 4 + ext)
            return sb.toString()
        }
    }

    private fun sst(recs: List<Rec>): List<String> {
        val at = recs.indexOfFirst { it.type == 0x00FC }
        if (at < 0) return emptyList()
        val parts = mutableListOf(recs[at].data)
        var j = at + 1
        while (j < recs.size && recs[j].type == 0x003C) { parts += recs[j].data; j++ }
        val r = Parts(parts)
        r.i32(); val unique = r.i32()
        require(unique in 0..(parts.sumOf { it.size } / 3)) { "пошкоджений файл Excel" }
        return List(unique) { r.string() }
    }

    private fun rk(v: Int): Double {
        val n = if (v and 2 != 0) (v shr 2).toDouble() else java.lang.Double.longBitsToDouble((v.toLong() and 0xFFFFFFFCL) shl 32)
        return if (v and 1 != 0) n / 100 else n
    }

    private fun sheet(wb: ByteArray): Map<Pair<Int, Int>, Any> {
        val recs = records(wb)
        val strings = sst(recs)
        // The first sheet: after the globals' EOF, from the next BOF to its EOF.
        val globalsEnd = recs.indexOfFirst { it.type == 0x000A }
        val cells = HashMap<Pair<Int, Int>, Any>()
        var started = false
        for (k in (globalsEnd + 1) until recs.size) {
            val rec = recs[k]; val d = ByteBuffer.wrap(rec.data).order(ByteOrder.LITTLE_ENDIAN)
            fun u16(o: Int) = d.getShort(o).toInt() and 0xFFFF
            when (rec.type) {
                0x0809 -> started = true
                0x000A -> if (started) break
                0x00FD -> strings.getOrNull(d.getInt(6))?.let { cells[u16(0) to u16(2)] = it }
                0x0203 -> cells[u16(0) to u16(2)] = d.getDouble(6)
                0x027E -> cells[u16(0) to u16(2)] = rk(d.getInt(6))
                0x00BD -> { val row = u16(0); val first = u16(2); val n = (rec.data.size - 6) / 6
                    for (c in 0 until n) cells[row to (first + c)] = rk(d.getInt(4 + c * 6 + 2)) }
                0x0204 -> cells[u16(0) to u16(2)] = Parts(listOf(rec.data.copyOfRange(6, rec.data.size))).string()
            }
        }
        return cells
    }
}
