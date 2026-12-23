package ua.wristhub.core.backup

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.IsoFields

/**
 * Which daily copies stay: the 7 newest days, the newest of each of the 4 newest ISO weeks and of the 6 newest months
 * that have copies. The newest copy always stays.
 */
object Rotation {
    const val DAYS = 7
    const val WEEKS = 4
    const val MONTHS = 6

    fun keep(dates: Collection<LocalDate>): Set<LocalDate> {
        val all = dates.toSortedSet().reversed() // newest first
        val keep = all.take(DAYS).toMutableSet()
        all.groupBy { it.get(IsoFields.WEEK_BASED_YEAR) * 100 + it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
            .values.take(WEEKS).forEach { keep += it.first() }
        all.groupBy { YearMonth.from(it) }.values.take(MONTHS).forEach { keep += it.first() }
        return keep
    }

    fun drop(dates: Collection<LocalDate>): Set<LocalDate> = dates.toSet() - keep(dates)
}

/** What the last successful upload was: the content hash, where it went. */
data class LastUpload(val hash: String, val account: String, val folderId: String, val fileId: String)

object Skip {
    /** The same content already sits in the same account's folder, and its file is still there. */
    fun unchanged(hash: String, last: LastUpload?, account: String, folderId: String, fileIds: Set<String>): Boolean =
        last != null && last.hash == hash && last.account == account && last.folderId == folderId && last.fileId in fileIds
}

/** One quiet notification when no copy was made for 3 days; again not sooner than 7 days later. */
object Nag {
    private const val DAY = 86_400_000L

    /** [since] — when backups were switched on (the clock starts there when there was never a copy). */
    fun due(lastSuccess: Long?, lastNag: Long?, now: Long, since: Long): Boolean {
        if (now - (lastSuccess ?: since) < 3 * DAY) return false
        return lastNag == null || now - lastNag >= 7 * DAY
    }
}
