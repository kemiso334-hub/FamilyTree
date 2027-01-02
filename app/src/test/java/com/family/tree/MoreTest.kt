package com.family.tree

import com.family.tree.domain.*
import org.junit.Assert.*
import org.junit.Test

class MoreTest {
    private val two = Family(listOf(Person(1, "a"), Person(2, "b", male = false)))
    @Test fun name() = assertEquals(Rule.NAME, Rules.person(Person()))
    @Test fun deathBeforeBirth() = assertEquals(Rule.DATE, Rules.person(Person(first = "a", birth = "1990", death = "1980")))
    @Test fun impossibleCalendarDate() = assertEquals(Rule.DATE, Rules.person(Person(first = "a", birth = "2001-02-29")))
    @Test fun validLeapDate() = assertNull(Rules.person(Person(first = "a", birth = "2000-02-29")))
    @Test fun impossibleMonthDay() = assertEquals(Rule.DATE, Rules.person(Person(first = "a", birth = "2024-04-31")))
    @Test fun gender() = assertEquals(Rule.GENDER, Rules.union(two, Union(2, 1)))
    @Test fun duplicate() = assertEquals(Rule.DUPLICATE, Rules.union(two.copy(unions = listOf(Union(1, 2))), Union(1, 2)))
    @Test fun kinshipDirectAndSibling() {
        val family = Family(
            listOf(Person(1, "father"), Person(2, "mother", male = false), Person(3, "child", male = false), Person(4, "sibling")),
            unions = listOf(Union(1, 2)),
            links = listOf(ParentChild(1, 3), ParentChild(2, 3), ParentChild(1, 4), ParentChild(2, 4))
        )
        assertEquals("father", kinshipKey(family, 3, 1))
        assertEquals("daughter", kinshipKey(family, 1, 3))
        assertEquals("sibling_full", kinshipKey(family, 3, 4))
        assertEquals("spouse", kinshipKey(family, 1, 2))
    }
    @Test fun layoutIgnoresCorruptCycleAndMissingReferences() {
        val family = Family(listOf(Person(1, "a"), Person(2, "b")), links = listOf(
            ParentChild(1, 2), ParentChild(2, 1), ParentChild(99, 1)
        ))
        assertEquals(setOf(1L, 2L), layout(family).map { it.id }.toSet())
    }
    @Test fun descendantsSpreadToBothSidesOfCenteredFounder() {
        val family = Family(
            listOf(Person(1, "grandfather")) + (2L..5L).map { Person(it, "child$it") },
            links = (2L..5L).map { ParentChild(1, it) }
        )
        val nodes = layout(family).associateBy { it.id }
        assertEquals(0f, nodes.getValue(1).column, 0.001f)
        val childColumns = (2L..5L).map { nodes.getValue(it).column }
        assertTrue("children must extend left of the trunk", childColumns.any { it < 0f })
        assertTrue("children must extend right of the trunk", childColumns.any { it > 0f })
        assertEquals(0f, childColumns.average().toFloat(), 0.001f)
    }
    @Test fun large() {
        // 4 generations, 200 people
        val f = Family((1L..200L).map { Person(it, "p$it") },
            links = (51L..200L).map { ParentChild(it - 50, it) })
        val n = layout(f)
        assertEquals(200, n.map { it.column to it.generation + it.lift }.toSet().size)
        assertEquals(3, n.maxOf { it.generation })
    }
    @Test fun bottomUpOrderHasParentsBelowChildren() {
        val family = Family(
            listOf(Person(1, "root"), Person(2, "child"), Person(3, "grandchild")),
            links = listOf(ParentChild(1, 2), ParentChild(2, 3))
        )
        val nodes = layout(family).associateBy { it.id }
        val maxGen = nodes.values.maxOf { it.generation }
        val rootY = maxGen - nodes.getValue(1).generation
        val childY = maxGen - nodes.getValue(2).generation
        val grandY = maxGen - nodes.getValue(3).generation
        assertTrue("root must be lower (larger Y) than child", rootY > childY)
        assertTrue("child must be lower (larger Y) than grandchild", childY > grandY)
    }
}