package com.family.tree.domain

/**
 * [column] is the horizontal position (0 = trunk). The drawn height is [generation] + [lift]:
 * branches leave the trunk sideways, so a generation is told by its colour rather than its height.
 */
data class Node(val id: Long, val column: Float, val generation: Int, val lift: Float = 0f)

private const val SPOUSE = 1f  // distance between spouses, in columns
private const val START = 1.3f // from the trunk to the first card of a bough
private const val REACH = 1.2f // from one generation to the next along a bough
private const val ROWH = 0.34f // between two cards above each other, in rows
private const val BOUGHS = 0.4f // between two boughs, and above their father
private const val TRUNK = 0.6f // least distance between two ancestors on the trunk

/** A person together with the spouses of the same generation. */
private class Unit_(val members: List<Long>, val generation: Int) {
    val children = mutableListOf<Unit_>()
    var parent: Unit_? = null
    var size = 1
}

private class Spot(var x: Float, var h: Float, val generation: Int)

/** A branch drawn from height 0: [mid] is where its first card stands, [top] its highest card. */
private class Bough(val spots: Map<Long, Spot>, val mid: Float, val top: Float)

private fun collides(placed: Collection<Spot>, moved: List<Spot>, shift: Float) = moved.any { m ->
    placed.any { p -> kotlin.math.abs(p.h - m.h) < ROWH - 0.01f && kotlin.math.abs(p.x - (m.x + shift)) < 0.99f }
}

fun layout(f: Family): List<Node> {
    if (f.people.isEmpty()) return emptyList()
    val ids = f.people.mapTo(linkedSetOf()) { it.id }
    // ignore broken or circular links instead of failing
    val accepted = mutableListOf<ParentChild>()
    val below = mutableMapOf<Long, MutableList<Long>>()
    fun reaches(from: Long, target: Long): Boolean {
        val seen = mutableSetOf<Long>()
        val todo = ArrayDeque<Long>()
        todo.add(from)
        while (todo.isNotEmpty()) {
            val current = todo.removeFirst()
            if (current == target) return true
            if (seen.add(current)) below[current]?.let(todo::addAll)
        }
        return false
    }
    f.links.forEach {
        if (it.parentId in ids && it.childId in ids && it.parentId != it.childId && !reaches(it.childId, it.parentId)) {
            accepted += it
            below.getOrPut(it.parentId) { mutableListOf() }.add(it.childId)
        }
    }
    val unions = f.unions.filter { it.husbandId in ids && it.wifeId in ids }
    val generation = generations(ids, accepted, unions)

    // couples of the same generation share a unit
    val key = ids.associateWith { it }.toMutableMap()
    unions.forEach { u ->
        val a = key.getValue(u.husbandId)
        val b = key.getValue(u.wifeId)
        if (a != b && generation.getValue(u.husbandId) == generation.getValue(u.wifeId))
            ids.forEach { if (key[it] == b) key[it] = a }
    }
    val units = ids.groupBy { key.getValue(it) }.values.map { members ->
        // the person with most spouses stands in the middle, spouses alternate around
        val hub = members.maxByOrNull { id -> unions.count { it.husbandId == id || it.wifeId == id } }!!
        Unit_(aroundCentre(listOf(hub) + (members - hub)), generation.getValue(hub))
    }
    val unitOf = units.flatMap { u -> u.members.map { it to u } }.toMap()

    // one primary parent unit each: the side with the deeper known ancestry
    val parents = accepted.groupBy({ it.childId }, { it.parentId })
    val depth = mutableMapOf<Long, Int>()
    ids.sortedBy { generation.getValue(it) }.forEach { id ->
        depth[id] = parents[id].orEmpty().maxOfOrNull { (depth[it] ?: 0) + 1 } ?: 0
    }
    units.forEach { unit ->
        val blood = unit.members.filter { !parents[it].isNullOrEmpty() }.maxByOrNull { depth.getValue(it) } ?: return@forEach
        val parent = parents.getValue(blood).map { unitOf.getValue(it) }.firstOrNull { it.generation < unit.generation }
        if (parent != null) { unit.parent = parent; parent.children.add(unit) }
    }
    units.sortedByDescending { it.generation }.forEach { u -> u.size = u.members.size + u.children.sumOf { it.size } }

    val born = f.people.associate { it.id to it.birth }

    fun ordered(unit: Unit_) = unit.children.sortedBy { c -> born[c.members.first()].orEmpty().ifEmpty { "9999" } }

    // a bough grows sideways, one column per generation, and its descendants are stacked upward
    fun bough(unit: Unit_, side: Int): Bough {
        val spots = linkedMapOf<Long, Spot>()
        val mids = mutableListOf<Float>()
        var next = 0f
        ordered(unit).forEach { child ->
            val b = bough(child, side)
            b.spots.values.forEach { it.x += side * REACH; it.h += next }
            spots.putAll(b.spots)
            mids.add(b.mid + next)
            next += b.top + ROWH
        }
        val half = (unit.members.size - 1) * ROWH / 2
        var mid = if (mids.isEmpty()) half else (mids.first() + mids.last()) / 2
        var top = maxOf(next - ROWH, mid + half)
        val sunk = half - mid
        if (sunk > 0) { spots.values.forEach { it.h += sunk }; mid += sunk; top += sunk }
        unit.members.forEachIndexed { i, id -> spots[id] = Spot(0f, mid - half + i * ROWH, unit.generation) }
        return Bough(spots, mid, top)
    }

    // the trunk follows the son who holds most of the descendants; everyone else branches off it
    fun place(root: Unit_): Map<Long, Spot> {
        val result = linkedMapOf<Long, Spot>()
        val free = floatArrayOf(0f, 0.15f) // lowest free height on the left and right
        var unit: Unit_? = root
        var h = 0f
        while (unit != null) {
            val current: Unit_ = unit
            val half = (current.members.size - 1) * SPOUSE / 2
            current.members.forEachIndexed { i, id -> result[id] = Spot(i * SPOUSE - half, h, current.generation) }
            val heavy = current.children.maxByOrNull { it.size }
                ?.takeIf { it.size * 2 > current.size - current.members.size }
            for (s in 0..1) free[s] = maxOf(free[s], h + BOUGHS)
            ordered(current).filter { it !== heavy }.forEach { child ->
                val s = if (free[0] <= free[1]) 0 else 1
                val side = if (s == 0) -1 else 1
                val b = bough(child, side)
                b.spots.values.forEach { it.x += side * (half + START); it.h += free[s] }
                result.putAll(b.spots)
                free[s] += b.top + BOUGHS
            }
            h = maxOf(h + TRUNK, free[0], free[1])
            unit = heavy
        }
        return result
    }

    val roots = units.filter { it.parent == null }.sortedByDescending { it.size }
    val all = linkedMapOf<Long, Spot>()
    all.putAll(place(roots.first())) // the largest family is the trunk, at column 0
    var leftNext = true
    roots.drop(1).forEach { root ->
        val sub = place(root)
        val spots = sub.values.toList()
        // stand close to the relative this family married into, on that side of the trunk
        val linked = accepted.firstOrNull { it.parentId in sub && it.childId in all }
        val wanted = linked?.let { all.getValue(it.childId).x } ?: 0f
        val left = if (linked != null && wanted != 0f) wanted < 0f else leftNext.also { leftNext = !leftNext }
        val step = if (left) -0.1f else 0.1f
        var shift = wanted
        while (collides(all.values, spots, shift)) shift += step
        spots.forEach { it.x += shift }
        all.putAll(sub)
    }
    return all.map { (id, s) -> Node(id, s.x, s.generation, s.h - s.generation) }
        .sortedWith(compareBy<Node> { it.generation }.thenBy { it.column })
}

/** Puts the first item in the middle and the rest alternately to its right and left. */
private fun <T> aroundCentre(items: List<T>): List<T> {
    val result = ArrayDeque<T>()
    items.forEachIndexed { i, item -> if (i % 2 == 0) result.addFirst(item) else result.addLast(item) }
    return result.toList()
}

private fun generations(ids: Set<Long>, links: List<ParentChild>, unions: List<Union>): Map<Long, Int> {
    // Spouses share one unit, unless merging them would make a unit its own ancestor.
    val unit = ids.associateWith { it }.toMutableMap()
    fun edges() = links.map { unit.getValue(it.parentId) to unit.getValue(it.childId) }
    fun reaches(from: Long, to: Long): Boolean {
        val next = edges().groupBy({ it.first }, { it.second })
        val seen = mutableSetOf<Long>()
        val todo = ArrayDeque(next[from].orEmpty())
        while (todo.isNotEmpty()) {
            val current = todo.removeFirst()
            if (current == to) return true
            if (seen.add(current)) todo.addAll(next[current].orEmpty())
        }
        return false
    }
    unions.forEach { u ->
        val a = unit.getValue(u.husbandId)
        val b = unit.getValue(u.wifeId)
        if (a != b && !reaches(a, b) && !reaches(b, a)) ids.forEach { if (unit[it] == b) unit[it] = a }
    }

    val between = edges().distinct()
    val units = unit.values.toSet()
    val rank = units.associateWith { 0 }.toMutableMap()
    var changed = true
    while (changed) {
        changed = false
        between.forEach { (p, c) ->
            if (rank.getValue(c) <= rank.getValue(p)) { rank[c] = rank.getValue(p) + 1; changed = true }
        }
    }

    // Tight-tree pass: close the gaps left by longest-path ranking, one connected family at a time.
    fun slack(e: Pair<Long, Long>) = rank.getValue(e.second) - rank.getValue(e.first) - 1
    val done = mutableSetOf<Long>()
    units.forEach { start ->
        if (start in done) return@forEach
        val tree = mutableSetOf(start)
        while (true) {
            var grew = true
            while (grew) {
                grew = false
                between.forEach { e ->
                    if (slack(e) == 0 && (e.first in tree) != (e.second in tree)) { tree.add(e.first); tree.add(e.second); grew = true }
                }
            }
            val edge = between.filter { (it.first in tree) != (it.second in tree) }.minByOrNull(::slack) ?: break
            val shift = if (edge.first in tree) slack(edge) else -slack(edge)
            tree.forEach { rank[it] = rank.getValue(it) + shift }
        }
        val lowest = tree.minOf { rank.getValue(it) }
        tree.forEach { rank[it] = rank.getValue(it) - lowest }
        done.addAll(tree)
    }
    return ids.associateWith { rank.getValue(unit.getValue(it)) }
}
