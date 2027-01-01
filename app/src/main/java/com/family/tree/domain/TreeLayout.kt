package com.family.tree.domain

import kotlin.math.max

data class Node(val id: Long, val column: Float, val generation: Int)

/**
 * Stable, defensive graph layout. Parent-child edges determine generations; spouses are
 * kept on the same generation. Invalid references and cycle-forming edges are ignored
 * for drawing only (the repository/import validator is responsible for rejecting them).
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
        // Adding parent -> child is unsafe if child already reaches parent.
        if (!reaches(edge.childId, edge.parentId)) {
            accepted += edge
            adjacency.getValue(edge.parentId).add(edge.childId)
        }
    }

    val generation = ids.associateWith { 0 }.toMutableMap()
    val unions = f.unions.filter { it.husbandId in ids && it.wifeId in ids }
    // Relax parent-child and spouse constraints together so a spouse raised to a later
    // generation also raises that person's descendants. The cap protects malformed graphs.
    for (pass in 0 until (ids.size * 2).coerceAtLeast(1)) {
        var changed = false
        accepted.forEach { edge ->
            val wanted = generation.getValue(edge.parentId) + 1
            if (generation.getValue(edge.childId) < wanted) {
                generation[edge.childId] = wanted
                changed = true
            }
        }
        unions.forEach { union ->
            val wanted = max(generation.getValue(union.husbandId), generation.getValue(union.wifeId))
            if (generation.getValue(union.husbandId) != wanted) { generation[union.husbandId] = wanted; changed = true }
            if (generation.getValue(union.wifeId) != wanted) { generation[union.wifeId] = wanted; changed = true }
        }
        if (!changed) break
    }

    val columns = mutableMapOf<Long, Float>()
    val parents = accepted.groupBy({ it.childId }, { it.parentId })
    val result = mutableListOf<Node>()
    generation.keys.groupBy { generation.getValue(it) }.toSortedMap().forEach { (g, rowIds) ->
        val sorted = rowIds.sortedWith(compareBy<Long> { id ->
            parents[id]?.mapNotNull(columns::get)?.average() ?: Double.MAX_VALUE
        }.thenBy { id -> f.byId[id]?.name.orEmpty().lowercase() }.thenBy { it })
        val row = linkedSetOf<Long>()
        sorted.forEach { id ->
            row.add(id)
            unions.forEach { u ->
                if (u.husbandId == id && u.wifeId in rowIds) row.add(u.wifeId)
                if (u.wifeId == id && u.husbandId in rowIds) row.add(u.husbandId)
            }
        }
        // Center every generation around the trunk instead of growing from column 0
        // toward the right. A single founder therefore sits exactly in the middle,
        // while descendants spread evenly to both sides of that central axis.
        val orderedRow = row.filter { it !in columns }
        val midpoint = (orderedRow.size - 1) / 2f
        orderedRow.forEachIndexed { index, id ->
            val column = index - midpoint
            columns[id] = column
            result += Node(id, column, g)
        }
    }
    return result
}
