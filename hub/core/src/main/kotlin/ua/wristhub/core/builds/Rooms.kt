package ua.wristhub.core.builds

/** How many stages and expenses name a room. */
data class RoomUse(val stages: Int, val expenses: Int)

/** An object's rooms as a list of their own: each keeps its id through renames and moves, so stages and expenses follow it. */
object Rooms {
    fun usage(r: Builds, roomId: String) = RoomUse(r.stages.count { roomId in it.roomIds }, r.expenses.count { roomId in it.roomIds })

    /** [objId]'s rooms become [rooms]; the ones dropped leave every stage and expense (an expense left with none — all rooms of its stage). */
    fun set(r: Builds, objId: String, rooms: List<Room>): Builds {
        val o = r.objects.firstOrNull { it.id == objId } ?: return r
        val gone = o.rooms.map { it.id }.toSet() - rooms.map { it.id }.toSet()
        return r.copy(
            objects = r.objects.map { if (it.id == objId) it.copy(rooms = rooms) else it },
            stages = if (gone.isEmpty()) r.stages else r.stages.map { s -> if (s.roomIds.any { it in gone }) s.copy(roomIds = s.roomIds - gone) else s },
            expenses = if (gone.isEmpty()) r.expenses else r.expenses.map { e -> if (e.roomIds.any { it in gone }) e.copy(roomIds = e.roomIds - gone) else e },
        )
    }
}
