package com.family.tree

import com.family.tree.domain.*
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private val people = (1L..6L).map { Person(it, "p$it", male = it % 2 == 1L) }
    private val f = Family(people, listOf(Union(1, 2), Union(1, 4)),
        listOf(ParentChild(1, 3), ParentChild(2, 3), ParentChild(1, 5), ParentChild(4, 5)))

    @Test fun self() = assertEquals(Rule.SELF, Rules.link(f, ParentChild(1, 1)))
    @Test fun cycle() = assertEquals(Rule.CYCLE, Rules.link(f, ParentChild(3, 1)))
    @Test fun oneBiologicalFather() = assertEquals(Rule.PARENT, Rules.link(Family(people, links = f.links), ParentChild(5, 3)))
    @Test fun adoptedAllowed() = assertNull(Rules.link(f, ParentChild(6, 3, true)))
    @Test fun polygamy() = assertNull(Rules.union(f, Union(1, 6)))
    @Test fun paternalSibling() = assertEquals(Sibling.PATERNAL, Rules.siblings(f, 3)[people[4]])
    @Test fun maternalSibling() {
        val g = Family(people, links = listOf(ParentChild(2, 3), ParentChild(2, 5)))
        assertEquals(Sibling.MATERNAL, Rules.siblings(g, 3)[people[4]])
    }
    @Test fun partialDate() = assertNull(Rules.person(Person(first = "a", birth = "1950")))
    @Test fun badDate() = assertEquals(Rule.DATE, Rules.person(Person(first = "a", birth = "50")))
    @Test fun layoutNoOverlap() {
        val n = layout(f)
        assertEquals(n.size, n.map { it.column to it.generation + it.lift }.toSet().size)
    }
}
