package com.family.tree.domain

/**
 * [column] is the horizontal position (0 = trunk). The drawn height is [generation] + [lift]:
 * every generation has its own level, with small steps inside it to save width.
 */
data class Node(val id: Long, val column: Float, val generation: Int, val lift: Float = 0f)

private const val SPOUSE = 1f    // distance between spouses, in columns
private const val GAP = 1.08f    // between neighbouring branches of one generation
private const val TWIG = 0.3f    // childless siblings alternate this far left and right of their twig
private const val PER_TWIG = 6   // most of them on one twig
private const val STEP = 0.3f    // height between two leaves of a twig, in rows
private const val ABOVE = 0.95f  // clear space between two generations

/** A person together with the spouses of the same generation. */
private class Unit_(val members: List<Long>, val generation: Int) {
    val children = mutableListOf<Unit_>()
    var parent: Unit_? = null
    var size = 1
    val isSingleLeaf get() = members.size == 1 && children.isEmpty()
}

/** [step] is the place of a childless person on its twig, counted from the bottom. */
private class Spot(var x: Float, val generation: Int, val step: Int = 0)

private fun collides(placed: Collection<Spot>, moved: List<Spot>, shift: Float) = moved.any { m ->
    placed.any { p -> p.generation == m.generation && kotlin.math.abs(p.x - (m.x + shift)) < GAP - 0.01f }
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

    // every son keeps his own branch, and each generation stays on its own level
    fun place(unit: Unit_): Map<Long, Spot> {
        val result = linkedMapOf<Long, Spot>()
        // Arabic reading order: the eldest stands on the right (unknown dates keep the order of entry)
        val ordered = unit.children.sortedBy { c -> born[c.members.first()].orEmpty().ifEmpty { "9999" } }.asReversed()
        // childless brothers and sisters who stand next to each other share one upright twig
        val runs = mutableListOf<MutableList<Unit_>>()
        ordered.forEach { child ->
            val last = runs.lastOrNull()
            if (child.isSingleLeaf && last != null && last.first().isSingleLeaf && last.size < PER_TWIG) last.add(child)
            else runs.add(mutableListOf(child))
        }
        val centres = mutableListOf<Float>()
        runs.forEach { run ->
            val sub: Map<Long, Spot> = if (run.size == 1) place(run.first()) else run.asReversed()
                .mapIndexed { i, leaf -> leaf.members.first() to Spot(if (i % 2 == 0) TWIG else -TWIG, leaf.generation, i) }
                .toMap()
            // never cross an earlier branch on any level
            var shift = centres.lastOrNull() ?: 0f
            sub.values.forEach { m ->
                result.values.filter { it.generation == m.generation }.forEach { o -> shift = maxOf(shift, o.x + GAP - m.x) }
            }
            sub.values.forEach { it.x += shift }
            result.putAll(sub)
            centres.add(shift)
        }
        val mid = if (centres.isEmpty()) 0f else (centres.first() + centres.last()) / 2f
        result.values.forEach { it.x -= mid }
        unit.members.forEachIndexed { i, id ->
            result[id] = Spot((i - (unit.members.size - 1) / 2f) * SPOUSE, unit.generation)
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
    // each level is as tall as its longest twig
    val tallest = IntArray(all.values.maxOf { it.generation } + 1)
    all.values.forEach { tallest[it.generation] = maxOf(tallest[it.generation], it.step) }
    val level = FloatArray(tallest.size)
    for (g in 1 until level.size) level[g] = level[g - 1] + ABOVE + tallest[g - 1] * STEP
    return all.map { (id, s) -> Node(id, s.x, s.generation, level[s.generation] + s.step * STEP - s.generation) }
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
