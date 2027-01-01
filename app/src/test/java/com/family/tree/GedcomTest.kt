package com.family.tree

import com.family.tree.domain.*
import org.junit.Assert.*
import org.junit.Test

class GedcomTest {
    @Test fun roundTrip() {
        val f = Family(
            listOf(Person(1, "أحمد", "علي", birth = "1950-03-05", notes = "أ\nب"), Person(2, "منى", male = false), Person(3, "سعد")),
            listOf(Union(1, 2, "1970", Status.DIVORCED)),
            listOf(ParentChild(1, 3), ParentChild(2, 3, true)))
        val r = Gedcom.read(Gedcom.write(f))
        assertEquals(f.people, r.people)
        assertEquals(f.unions, r.unions)
        assertEquals(f.links.toSet(), r.links.toSet())
    }
}
