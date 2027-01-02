package com.family.tree.domain

import java.time.LocalDate
import java.time.DateTimeException
enum class Rule { NAME, DATE, SELF, CYCLE, PARENT, DUPLICATE, GENDER, INCEST, BIRTH_ORDER }
class RuleException(val rule: Rule) : Exception(rule.name)
enum class Sibling { FULL, PATERNAL, MATERNAL, OTHER }

object Rules {
    private val date = Regex("""\d{3,4}(-\d{2}-\d{2})?""")

    private fun normalizeDate(value: String): String {
        val yearPart = value.takeWhile { it.isDigit() }
        val padded = yearPart.padStart(4, '0')
        return padded + value.drop(yearPart.length)
    }

    private fun validDate(value: String): Boolean {
        if (!date.matches(value)) return false
        val yearPart = value.takeWhile { it.isDigit() }
        val year = yearPart.toIntOrNull() ?: return false
        if (year !in 1..9999) return false
        if (value.length == yearPart.length) return true
        return try { LocalDate.parse(normalizeDate(value)); true } catch (_: DateTimeException) { false }
    }

    private fun dateOrder(first: String, second: String): Boolean {
        if (first.isEmpty() || second.isEmpty()) return true
        val a = normalizeDate(first)
        val b = normalizeDate(second)
        // when either side is only a year, compare years
        return if (a.length == 4 || b.length == 4) a.take(4) <= b.take(4) else a <= b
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
        breaksMarriage(f, l) -> Rule.INCEST
        !l.adopted && f.links.any { !it.adopted && it.childId == l.childId && f.byId[it.parentId]?.male == f.byId[l.parentId]?.male } -> Rule.PARENT
        !l.adopted && !bornBefore(f.byId[l.parentId]?.birth, f.byId[l.childId]?.birth) -> Rule.BIRTH_ORDER
        else -> null
    }

    private fun bornBefore(parent: String?, child: String?): Boolean {
        val p = parent?.substringBefore('-')?.toIntOrNull() ?: return true
        val c = child?.substringBefore('-')?.toIntOrNull() ?: return true
        return p < c
    }

    /** True when editing [p] would make a biological parent no older than the child. */
    fun birthConflict(f: Family, p: Person): Boolean = f.links.any {
        !it.adopted && (it.childId == p.id && !bornBefore(f.byId[it.parentId]?.birth, p.birth) ||
            it.parentId == p.id && !bornBefore(p.birth, f.byId[it.childId]?.birth))
    }

    private fun closeKin(f: Family, a: Long, b: Long) =
        isAncestor(f, a, b) || isAncestor(f, b, a) || sharesParent(f, a, b)

    /** True when adding [l] would turn an existing married couple into close relatives. */
    private fun breaksMarriage(f: Family, l: ParentChild): Boolean {
        val next = f.copy(links = f.links + l)
        return f.unions.any { !closeKin(f, it.husbandId, it.wifeId) && closeKin(next, it.husbandId, it.wifeId) }
    }

    private fun sharesParent(f: Family, a: Long, b: Long): Boolean {
        val pa = f.links.filter { it.childId == a }.map { it.parentId }.toSet()
        val pb = f.links.filter { it.childId == b }.map { it.parentId }.toSet()
        return pa.intersect(pb).isNotEmpty()
    }

    fun union(f: Family, u: Union): Rule? = when {
        u.husbandId == u.wifeId -> Rule.SELF
        f.byId[u.husbandId]?.male != true || f.byId[u.wifeId]?.male != false -> Rule.GENDER
        f.unions.any { it.husbandId == u.husbandId && it.wifeId == u.wifeId } -> Rule.DUPLICATE
        closeKin(f, u.husbandId, u.wifeId) -> Rule.INCEST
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
