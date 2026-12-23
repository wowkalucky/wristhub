package ua.wristhub.core.oseli

/** Export / import by home: a home travels with its types, charges and events; import replaces the chosen homes whole. */
object OTransfer {
    fun pick(o: Oseli, homeIds: Set<String>): Oseli {
        val types = o.types.filter { it.homeId in homeIds }
        val ids = types.map { it.id }.toSet()
        return o.copy(homes = o.homes.filter { it.id in homeIds }, types = types, charges = o.charges.filter { it.typeId in ids },
            events = o.events.filter { it.homeId in homeIds })
    }

    fun merge(local: Oseli, file: Oseli, chosen: Set<String>): Oseli {
        var r = local
        chosen.forEach { r = OOps.removeHome(r, it) }
        val add = pick(file, chosen)
        return r.copy(homes = r.homes + add.homes, types = r.types + add.types, charges = r.charges + add.charges, events = r.events + add.events)
    }

    fun summary(o: Oseli, homeId: String): String {
        val ts = o.types.filter { it.homeId == homeId }
        val ids = ts.map { it.id }.toSet()
        return "${ts.size} тип(и), ${o.charges.count { it.typeId in ids }} нарахувань"
    }
}
