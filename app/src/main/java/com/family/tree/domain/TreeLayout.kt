package com.family.tree.domain

data class Node(val id: Long, val column: Float, val generation: Int)

/**
 * Bottom-up subtree layout for family trees:
 * - Generations increase upward (0 = oldest ancestor at bottom, maxGen = youngest at top).
 * - Each parent/union acts as a local anchor so children cluster cleanly above their
 *   own parents instead of spreading into one giant flat ribbon.
 * - Subtrees are shifted horizontally so sibling branches never overlap.
 */
fun layout(f: Family): List<Node> {
    if (f.people.isEmpty()) return emptyList()
    val ids = f.people.mapTo(linkedSetOf()) { it.id }
    val validLinks = f.links.filter { it.parentId in ids && it.childId in ids && it.parentId != it.childId }
    val accepted = mutableListOf<ParentChild>()
    val adjacency = ids.associateWith { mutableListOf<Long>() }

    fun reaches(from: Long, target: Long): Boolean {
        val seen = mutableSetOf<Long>()
        val queue = ArrayDeque<Long>()
        queue.add(from)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current == target) return true
            if (seen.add(current)) adjacency[current].orEmpty().forEach(queue::add)
        }
        return false
    }
    validLinks.forEach { edge ->
        if (!reaches(edge.childId, edge.parentId)) {
            accepted += edge
            adjacency.getValue(edge.parentId).add(edge.childId)
        }
    }

    val unions = f.unions.filter { it.husbandId in ids && it.wifeId in ids }
    val generation = generations(ids, accepted, unions)

    val childrenMap = accepted.groupBy({ it.parentId }, { it.childId })
    val parentsMap = accepted.groupBy({ it.childId }, { it.parentId })
    val spouseMap = mutableMapOf<Long, MutableList<Long>>()
    unions.forEach { u ->
        spouseMap.getOrPut(u.husbandId) { mutableListOf() }.add(u.wifeId)
        spouseMap.getOrPut(u.wifeId) { mutableListOf() }.add(u.husbandId)
    }

    // Choose roots: people with no accepted parents, preferring lowest generation
    val roots = ids.filter { parentsMap[it].isNullOrEmpty() }
        .sortedWith(compareBy<Long> { generation.getValue(it) }.thenBy { f.byId[it]?.name.orEmpty().lowercase() }.thenBy { it })
        .ifEmpty { ids.sortedBy { generation.getValue(it) } }

    val placed = mutableMapOf<Long, Node>()
    val occupiedByGen = mutableMapOf<Int, MutableList<Float>>()
    val minSpacing = 1.35f

    fun reserve(col: Float, gen: Int): Float {
        val list = occupiedByGen.getOrPut(gen) { mutableListOf() }
        var candidate = col
        var moved = true
        while (moved) {
            moved = false
            for (existing in list) {
                // Tolerance is required: (existing + minSpacing) - existing can round to slightly
                // less than minSpacing, which would repeat the same step forever.
                if (kotlin.math.abs(existing - candidate) < minSpacing - 0.01f) {
                    candidate = existing + minSpacing
                    moved = true
                }
            }
        }
        list.add(candidate)
        return candidate
    }

    val visited = mutableSetOf<Long>()

    fun placeSubtree(id: Long, desiredCol: Float) {
        if (id in placed) return
        visited.add(id)
        val gen = generation.getValue(id)
        val spouses = spouseMap[id].orEmpty().filter { it !in placed && generation.getValue(it) == gen }

        val groupCount = 1 + spouses.size
        val startCol = desiredCol - (groupCount - 1) * 0.5f
        val mainCol = reserve(startCol, gen)
        placed[id] = Node(id, mainCol, gen)
        spouses.forEachIndexed { idx, sp ->
            val spCol = reserve(mainCol + (idx + 1) * 1.15f, gen)
            placed[sp] = Node(sp, spCol, gen)
            visited.add(sp)
        }

        val kids = (childrenMap[id].orEmpty() + spouses.flatMap { childrenMap[it].orEmpty() })
            .distinct()
            .filter { it !in placed }
            .sortedWith(compareBy<Long> { f.byId[it]?.name.orEmpty().lowercase() }.thenBy { it })

        if (kids.isNotEmpty()) {
            val center = placed.values.filter { it.id == id || it.id in spouses }.map { it.column }.average().toFloat()
            val span = (kids.size - 1) * 1.35f
            kids.forEachIndexed { i, childId ->
                val childDesired = center - span / 2f + i * 1.35f
                placeSubtree(childId, childDesired)
            }
        }
    }

    var rootCursor = 0f
    roots.forEach { rootId ->
        if (rootId !in placed) {
            placeSubtree(rootId, rootCursor)
            val maxColInGen = occupiedByGen.values.flatten().maxOrNull() ?: rootCursor
            rootCursor = maxColInGen + 2.6f
        }
    }

    // Any disconnected/cyclic leftovers
    ids.filter { it !in placed }.forEach { id ->
        val gen = generation.getValue(id)
        val col = reserve(rootCursor, gen)
        placed[id] = Node(id, col, gen)
    }

    // Center the whole tree around column 0
    val allCols = placed.values.map { it.column }
    val mid = ((allCols.minOrNull() ?: 0f) + (allCols.maxOrNull() ?: 0f)) / 2f
    return placed.values.map { it.copy(column = it.column - mid) }
        .sortedWith(compareBy<Node> { it.generation }.thenBy { it.column })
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
