package com.family.tree.domain

/**
 * [column] is the horizontal position (0 = trunk). The drawn height is [generation] + [lift]:
 * branches are stacked upward, so one generation may sit at several heights.
 */
data class Node(val id: Long, val column: Float, val generation: Int, val lift: Float = 0f)

private const val SPOUSE = 1f     // distance between spouses, in columns
private const val GAP = 1.04f     // closest two cards of the same height may stand
private const val CLEAR = 0.38f   // closest two cards of the same column may stand, in rows
private const val TRUNK = 0.6f    // free space each side of the stem
private const val RISE = 0.66f    // first branch above its parents
private const val BETWEEN = 0.46f // between stacked branches

/** A person together with the spouses of the same generation. */
private class Unit_(val members: List<Long>, val generation: Int) {
    val children = mutableListOf<Unit_>()
    var parent: Unit_? = null
    var size = 1
}

private class Box(val left: Float, val right: Float, val bottom: Float, val top: Float)

/** [h] is the drawn height in rows; it only has to rise from parent to child. */
private class Spot(var x: Float, var h: Float, val generation: Int)

private fun collides(placed: Collection<Spot>, moved: List<Spot>, shift: Float) = moved.any { m ->
    placed.any { p -> kotlin.math.abs(p.h - m.h) < CLEAR && kotlin.math.abs(p.x - (m.x + shift)) < GAP - 0.01f }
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

    // a real tree: every branch takes the lowest free place left, right or above the stem
    fun place(unit: Unit_, half: Float): Map<Long, Spot> {
        val result = linkedMapOf<Long, Spot>()
        unit.members.forEachIndexed { i, id ->
            result[id] = Spot((i - (unit.members.size - 1) / 2f) * SPOUSE, 0f, unit.generation)
        }
        val boxes = mutableListOf<Box>()
        unit.children.sortedByDescending { it.size }.forEach { child ->
            val sub = place(child, half)
            val left = sub.values.minOf { it.x }
            val width = sub.values.maxOf { it.x } - left
            val height = sub.values.maxOf { it.h }
            val above = boxes.maxOfOrNull { it.top + BETWEEN } ?: RISE
            val only = unit.children.size == 1
            val starts = if (only) listOf(-width / 2) else listOf(TRUNK, -TRUNK - width, -width / 2) +
                boxes.flatMap { listOf(it.right + GAP, it.left - GAP - width) }
            val spots = starts.mapNotNull { x ->
                val onStem = !(x >= TRUNK - 0.001f || x + width <= -TRUNK + 0.001f)
                if (onStem && kotlin.math.abs(x + width / 2) > 0.01f) return@mapNotNull null
                var y = if (onStem) above else RISE
                boxes.sortedBy { it.bottom }.forEach { b ->
                    if (x < b.right + GAP - 0.01f && x + width > b.left - GAP + 0.01f &&
                        y < b.top + BETWEEN && y + height > b.bottom - BETWEEN) y = b.top + BETWEEN
                }
                x to y
            }
            // inside the allowed width first, then as low and as close to the stem as possible
            val (x, y) = spots.minWith(compareBy<Pair<Float, Float>> { maxOf(-it.first, it.first + width) > half }
                .thenBy { it.second }.thenBy { maxOf(-it.first, it.first + width) })
            sub.values.forEach { it.x += x - left; it.h += y }
            boxes.add(Box(x, x + width, y, y + height))
            result.putAll(sub)
        }
        return result
    }

    // of several allowed widths keep the one giving a slightly tall, tree-like shape
    fun shaped(unit: Unit_): Map<Long, Spot> = listOf(1f, 2f, 3f, 5f, 7f, 9f, 11f, 13f, 16f, 20f, 24f, 30f)
        .map { place(unit, it) }
        .minBy { tree ->
            val wide = (tree.values.maxOf { it.x } - tree.values.minOf { it.x } + 1f) * 270f
            val tall = (tree.values.maxOf { it.h } + 1f) * 500f
            kotlin.math.abs(kotlin.math.ln(wide / tall / 0.9f))
        }

    val roots = units.filter { it.parent == null }.sortedByDescending { it.size }
    val all = linkedMapOf<Long, Spot>()
    all.putAll(shaped(roots.first())) // the largest family is the trunk, at column 0
    var leftNext = true
    roots.drop(1).forEach { root ->
        val sub = shaped(root)
        val spots = sub.values.toList()
        // stand close to the relative this family married into, on that side of the trunk
        val linked = accepted.firstOrNull { it.parentId in sub && it.childId in all }
        val wanted = linked?.let { all.getValue(it.childId).x } ?: 0f
        linked?.let { l ->
            val base = maxOf(0f, all.getValue(l.childId).h - RISE - sub.getValue(l.parentId).h)
            spots.forEach { it.h += base }
        }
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
