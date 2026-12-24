package ua.wristhub.core.backup

import ua.wristhub.core.HubApps

/** Restore rules: what gets switched on, in which order parts apply, what counts as «nothing here yet». */
object RestorePlan {
    /**
     * With the hub part chosen, apps are switched on/off as in the copy; otherwise every app whose data came back is
     * switched on — restored data in a switched-off app would be invisible.
     */
    fun enable(selected: Set<String>, hubOn: Map<String, Boolean>?): Map<String, Boolean> =
        if ("hub" in selected && hubOn != null) hubOn
        else HubApps.ALL.filter { it in selected }.associateWith { true }

    /** No user records in the apps that hold them; settings do not count. */
    fun localEmpty(remontyObjects: Int, kolesaVehicles: Int, boxesMonths: Int, tarifyMeters: Int, oseliHomes: Int, koshelOps: Int): Boolean =
        remontyObjects == 0 && kolesaVehicles == 0 && boxesMonths == 0 && tarifyMeters == 0 && oseliHomes == 0 && koshelOps == 0

    /** Known parts in the backup's order, the hub last so its switches have the final word. */
    fun order(selected: Set<String>): List<String> = FullBackup.PARTS.filter { it in selected && it != "hub" } + listOfNotNull("hub".takeIf { it in selected })

    /** What a failed restore puts back: only what it may have touched — the chosen parts and the hub switches. */
    fun rollback(selected: Set<String>): Set<String> = selected.filter { it in FullBackup.PARTS }.toSet() + "hub"
}
