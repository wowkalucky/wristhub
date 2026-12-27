package ua.wristhub.core.builds

import kotlin.test.Test
import kotlin.test.assertEquals

/** Rooms keep their ids: renamed and reordered they keep their links; removed, they leave stages and expenses. */
class RoomsTest {
    private val k = Room("k", "Кухня", 12.0); private val b = Room("b", "Санвузол", 4.0); private val h = Room("h", "Коридор")
    private val other = Room("x", "Ніша")
    private val r = Builds(
        objects = listOf(Obj("a", "Квартира", rooms = listOf(k, b, h)), Obj("c", "Комора", rooms = listOf(other))),
        categories = Defaults.categories(),
        stages = listOf(Stage("s1", "a", "Плитка", roomIds = listOf("k", "b")), Stage("s2", "c", "Фарба", roomIds = listOf("x"))),
        expenses = listOf(
            Expense("e1", "2026-12-01", 100, catId = "c", objId = "a", stageId = "s1", roomIds = listOf("b")),
            Expense("e2", "2026-12-02", 200, catId = "c", objId = "a", stageId = "s1", roomIds = listOf("k", "b")),
            Expense("e3", "2026-12-03", 300, catId = "c", objId = "c", roomIds = listOf("x")),
        ),
    )

    @Test fun renameAndReorderKeepLinks() {
        val x = Rooms.set(r, "a", listOf(h, b.copy(name = "Ванна"), k))
        assertEquals(listOf("h", "b", "k"), x.objects[0].rooms.map { it.id })
        assertEquals("Ванна", x.objects[0].rooms[1].name)
        assertEquals(r.stages, x.stages); assertEquals(r.expenses, x.expenses)
    }

    @Test fun addingInTheMiddleMovesNothing() {
        val x = Rooms.set(r, "a", listOf(k, Room("n", "Балкон", 3.5), b, h))
        assertEquals(listOf("k", "n", "b", "h"), x.objects[0].rooms.map { it.id })
        assertEquals(r.stages, x.stages); assertEquals(r.expenses, x.expenses)
    }

    @Test fun removedRoomLeavesStagesAndExpensesOnly() {
        val x = Rooms.set(r, "a", listOf(k, h))
        assertEquals(listOf("k"), x.stages.single { it.id == "s1" }.roomIds)
        assertEquals(emptyList(), x.expenses.single { it.id == "e1" }.roomIds, "empty = all rooms of the stage")
        assertEquals(listOf("k"), x.expenses.single { it.id == "e2" }.roomIds)
        assertEquals(listOf("x"), x.stages.single { it.id == "s2" }.roomIds, "another object's rooms untouched")
        assertEquals(listOf("x"), x.expenses.single { it.id == "e3" }.roomIds)
        assertEquals(listOf(other), x.objects[1].rooms)
    }

    @Test fun usageCountsStagesAndExpensesNamingTheRoom() {
        assertEquals(RoomUse(1, 2), Rooms.usage(r, "b"))
        assertEquals(RoomUse(0, 0), Rooms.usage(r, "h"))
    }

    @Test fun unknownObjectChangesNothing() = assertEquals(r, Rooms.set(r, "zz", emptyList()))
}
