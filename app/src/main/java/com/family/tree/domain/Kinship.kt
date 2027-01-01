package com.family.tree.domain

/** Returns a stable relation key for the shortest known family path between two people. */
fun kinshipKey(family: Family, fromId: Long, toId: Long): String {
    if (fromId == toId) return "self"
    if (fromId !in family.byId) return "unknown"
    val to = family.byId[toId] ?: return "unknown"
    val parents = family.links.filter { it.childId == fromId }.map { it.parentId }.toSet()
    val children = family.links.filter { it.parentId == fromId }.map { it.childId }.toSet()
    if (toId in parents) return if (to.male) "father" else "mother"
    if (toId in children) return if (to.male) "son" else "daughter"
    if (family.unions.any { (it.husbandId == fromId && it.wifeId == toId) || (it.wifeId == fromId && it.husbandId == toId) }) return "spouse"
    val siblings = Rules.siblings(family, fromId)
    siblings[to]?.let { return when (it) { Sibling.FULL -> "sibling_full"; Sibling.PATERNAL -> "sibling_paternal"; Sibling.MATERNAL -> "sibling_maternal"; Sibling.OTHER -> "sibling" } }

    // Breadth-first search through parent, child and spouse edges; handles cousin marriages
    // and multiple paths without looping forever.
    data class Step(val id: Long, val depth: Int, val first: Long)
    val queue = ArrayDeque<Step>()
    val seen = mutableSetOf(fromId)
    fun neighbors(id: Long): List<Long> = buildList {
        family.links.filter { it.childId == id }.forEach { add(it.parentId) }
        family.links.filter { it.parentId == id }.forEach { add(it.childId) }
        family.unions.filter { it.husbandId == id || it.wifeId == id }.forEach { add(if (it.husbandId == id) it.wifeId else it.husbandId) }
    }.distinct()
    neighbors(fromId).forEach { queue.add(Step(it, 1, it)); seen.add(it) }
    while (queue.isNotEmpty()) {
        val step = queue.removeFirst()
        if (step.id == toId) {
            val first = family.byId[step.first]
            return when {
                first != null && first.id in parents -> "ancestor_or_descendant"
                first != null && first.id in children -> "ancestor_or_descendant"
                else -> "relative"
            }
        }
        if (step.depth < family.people.size) neighbors(step.id).forEach { next ->
            if (seen.add(next)) queue.add(Step(next, step.depth + 1, step.first))
        }
    }
    return "unrelated"
}
