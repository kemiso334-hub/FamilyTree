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

    // Pure vertical ancestor check (parent edges only)
    fun isPureAncestor(start: Long, target: Long): Boolean {
        val seen = mutableSetOf<Long>()
        val q = ArrayDeque<Long>()
        q.add(start)
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            for (l in family.links) {
                if (l.childId == cur) {
                    if (l.parentId == target) return true
                    if (seen.add(l.parentId)) q.add(l.parentId)
                }
            }
        }
        return false
    }
    // Pure vertical descendant check (child edges only)
    fun isPureDescendant(start: Long, target: Long): Boolean {
        val seen = mutableSetOf<Long>()
        val q = ArrayDeque<Long>()
        q.add(start)
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            for (l in family.links) {
                if (l.parentId == cur) {
                    if (l.childId == target) return true
                    if (seen.add(l.childId)) q.add(l.childId)
                }
            }
        }
        return false
    }
    if (isPureAncestor(fromId, toId) || isPureDescendant(fromId, toId)) return "ancestor_or_descendant"

    // Undirected BFS for collateral/extended relatives (uncles, cousins, in-laws)
    val seen = mutableSetOf(fromId)
    val queue = ArrayDeque<Long>()
    queue.add(fromId)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        val neighbors = buildList {
            family.links.filter { it.childId == cur }.forEach { add(it.parentId) }
            family.links.filter { it.parentId == cur }.forEach { add(it.childId) }
            family.unions.filter { it.husbandId == cur || it.wifeId == cur }.forEach { add(if (it.husbandId == cur) it.wifeId else it.husbandId) }
        }
        for (next in neighbors) {
            if (next == toId) return "relative"
            if (seen.add(next)) queue.add(next)
        }
    }
    return "unrelated"
}
