package com.family.tree

import com.family.tree.domain.*
import org.junit.Assert.*
import org.junit.Test

class RegressionTest {
    private fun p(id: Long, male: Boolean = true, birth: String = "") = Person(id, "p$id", male = male, birth = birth)
    private fun gens(f: Family) = layout(f).associate { it.id to it.generation }

    @Test fun inLawParentsSitOneGenerationBelowTheirChild() {
        // 1>2>3>4, 4 married to 5; 5's father 6 and brother 7; 6's father 8
        val f = Family((1L..8L).map { p(it, it != 5L) }, listOf(Union(4, 5)),
            listOf(ParentChild(1, 2), ParentChild(2, 3), ParentChild(3, 4), ParentChild(6, 5), ParentChild(6, 7), ParentChild(8, 6)))
        val g = gens(f)
        assertEquals(g[4], g[5])
        assertEquals(g.getValue(5) - 1, g[6])
        assertEquals(g[5], g[7])
        assertEquals(g.getValue(6) - 1, g[8])
    }

    @Test fun marriedAncestorAndDescendantDoesNotHang() {
        val f = Family(listOf(p(1), p(2, false)), listOf(Union(1, 2)), listOf(ParentChild(1, 2)))
        assertEquals(1, gens(f)[2])
    }

    @Test fun marriageCannotBecomeSiblings() {
        val f = Family(listOf(p(1), p(2, false), p(3)), listOf(Union(1, 2)), listOf(ParentChild(3, 1)))
        assertEquals(Rule.INCEST, Rules.link(f, ParentChild(3, 2)))
    }

    @Test fun marriageCannotBecomeGrandchild() {
        val f = Family(listOf(p(1), p(2), p(3, false)), listOf(Union(1, 3)), listOf(ParentChild(1, 2)))
        assertEquals(Rule.INCEST, Rules.link(f, ParentChild(2, 3)))
    }

    @Test fun parentMustBeBornFirst() {
        val f = Family(listOf(p(1, birth = "2000"), p(2, birth = "1900")))
        assertEquals(Rule.BIRTH_ORDER, Rules.link(f, ParentChild(1, 2)))
        assertNull(Rules.link(f, ParentChild(1, 2, adopted = true)))
        assertTrue(Rules.birthConflict(f.copy(links = listOf(ParentChild(2, 1))), p(2, birth = "2001")))
    }

    @Test fun yearOnlyDeathInTheBirthYear() =
        assertNull(Rules.person(Person(first = "a", birth = "1990-05-01", death = "1990")))

    @Test fun threeDigitDatesSurviveGedcom() {
        val f = Family(listOf(p(1, birth = "950"), p(2, birth = "950-03-05")))
        assertEquals(listOf("950", "950-03-05"), Gedcom.read(Gedcom.write(f)).people.map { it.birth })
    }

    // Used to loop forever because of float rounding when placing siblings
    @Test(timeout = 5000) fun manyChildrenDoNotHangTheLayout() {
        for (n in 1..60) {
            val kids = (3L..n + 2L).toList()
            val f = Family((1L..n + 2L).map { p(it, it != 2L) }, listOf(Union(1, 2)),
                kids.flatMap { listOf(ParentChild(1, it), ParentChild(2, it)) })
            assertEquals(n + 2, layout(f).size)
        }
    }
}
