package com.family.tree.domain

import java.time.LocalDate
import java.time.DateTimeException
enum class Rule { NAME, DATE, SELF, CYCLE, PARENT, DUPLICATE, GENDER }
class RuleException(val rule: Rule) : Exception(rule.name)
enum class Sibling { FULL, PATERNAL, MATERNAL, OTHER }

object Rules {
    private val date = Regex("""\d{4}(-\d{2}-\d{2})?""")

    private fun validDate(value: String): Boolean {
        if (!date.matches(value)) return false
        if (value.length == 4) return value.toIntOrNull() in 1..9999
        return try { LocalDate.parse(value); true } catch (_: DateTimeException) { false }
    }

    private fun dateOrder(first: String, second: String): Boolean {
        if (first.isEmpty() || second.isEmpty()) return true
        return if (first.length == 4 && second.length == 4) first <= second
        else if (first.length == 4) first.toInt() <= second.take(4).toInt()
        else if (second.length == 4) first.take(4).toInt() <= second.toInt()
        else first <= second
    }

    fun person(p: Person): Rule? = when {
        p.first.isBlank() -> Rule.NAME
        listOf(p.birth, p.death).any { it.isNotEmpty() && !validDate(it) } -> Rule.DATE
        !dateOrder(p.birth, p.death) -> Rule.DATE
        else -> null
    }

    fun link(f: Family, l: ParentChild): Rule? = when {
        l.parentId == l.childId -> Rule.SELF
        f.links.any { it.parentId == l.parentId && it.childId == l.childId } -> Rule.DUPLICATE
        isAncestor(f, l.childId, l.parentId) -> Rule.CYCLE
        !l.adopted && f.links.any { !it.adopted && it.childId == l.childId && f.byId[it.parentId]?.male == f.byId[l.parentId]?.male } -> Rule.PARENT
        else -> null
    }

    fun union(f: Family, u: Union): Rule? = when {
        u.husbandId == u.wifeId -> Rule.SELF
        f.byId[u.husbandId]?.male != true || f.byId[u.wifeId]?.male != false -> Rule.GENDER
        f.unions.any { it.husbandId == u.husbandId && it.wifeId == u.wifeId } -> Rule.DUPLICATE
        u.date.isNotEmpty() && !validDate(u.date) -> Rule.DATE
        else -> null
    }

    fun isAncestor(f: Family, ancestor: Long, of: Long): Boolean {
        val seen = HashSet<Long>()
        val todo = ArrayDeque<Long>()
        todo.add(of)
        while (todo.isNotEmpty()) {
            val current = todo.removeFirst()
            for (l in f.links) if (l.childId == current && seen.add(l.parentId)) todo.add(l.parentId)
        }
        return ancestor in seen
    }

    fun siblings(f: Family, id: Long): Map<Person, Sibling> {
        fun bio(child: Long, male: Boolean) = f.links.firstOrNull { it.childId == child && !it.adopted && f.byId[it.parentId]?.male == male }?.parentId
        val mine = f.parents(id).map { it.id }.toSet()
        return f.people.filter { p -> p.id != id && f.parents(p.id).any { it.id in mine } }.associateWith { p ->
            val dad = bio(id, true)?.let { it == bio(p.id, true) } == true
            val mum = bio(id, false)?.let { it == bio(p.id, false) } == true
            when { dad && mum -> Sibling.FULL; dad -> Sibling.PATERNAL; mum -> Sibling.MATERNAL; else -> Sibling.OTHER }
        }
    }
}
