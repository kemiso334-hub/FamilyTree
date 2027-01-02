package com.family.tree.domain

/** GEDCOM 5.5.1 (UTF-8), pure Kotlin. */
object Gedcom {
    private val months = "JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC".split(" ")

    private fun toGed(d: String): String {
        val parts = d.split('-')
        return if (parts.size == 3) "${parts[2].toInt()} ${months[parts[1].toInt() - 1]} ${parts[0]}" else d
    }
    private fun fromGed(d: String): String {
        val p = d.trim().uppercase().split(Regex("\\s+"))
        val year = p.lastOrNull { it.matches(Regex("\\d{3,4}")) } ?: return ""
        val day = p[0].toIntOrNull()
        val month = p.getOrNull(1)?.let { months.indexOf(it) + 1 } ?: 0
        if (p.size == 3 && day != null && month > 0) {
            val candidate = "%s-%02d-%02d".format(java.util.Locale.US, year, month, day)
            return try { java.time.LocalDate.parse("%s-%02d-%02d".format(java.util.Locale.US, year.padStart(4, '0'), month, day)); candidate } catch (_: java.time.DateTimeException) { "" }
        }
        return year
    }

    fun write(f: Family): String {
        class Fam { var union: Union? = null; val children = mutableListOf<Pair<Long, Boolean>>() }
        val fams = LinkedHashMap<Pair<Long?, Long?>, Fam>()
        f.unions.forEach { fams.getOrPut(it.husbandId to it.wifeId) { Fam() }.union = it }
        f.links.groupBy { it.childId to it.adopted }.forEach { (key, links) ->
            val (dads, mums) = links.map { it.parentId }.partition { f.byId[it]?.male == true }
            for (i in 0 until maxOf(dads.size, mums.size))
                fams.getOrPut(dads.getOrNull(i) to mums.getOrNull(i)) { Fam() }.children.add(key)
        }
        val list = fams.entries.toList()
        return buildString {
            fun line(s: String) { appendLine(s) }
            fun event(tag: String, date: String, place: String = "") {
                if (date.isEmpty() && place.isEmpty()) return
                line("1 $tag")
                if (date.isNotEmpty()) line("2 DATE ${toGed(date)}")
                if (place.isNotEmpty()) line("2 PLAC $place")
            }
            line("0 HEAD\n1 GEDC\n2 VERS 5.5.1\n2 FORM LINEAGE-LINKED\n1 CHAR UTF-8\n1 SOUR FamilyTree")
            f.people.forEach { p ->
                line("0 @I${p.id}@ INDI\n1 NAME ${p.first} /${p.last}/")
                if (p.nick.isNotEmpty()) line("2 NICK ${p.nick}")
                line("1 SEX ${if (p.male) "M" else "F"}")
                event("BIRT", p.birth, p.birthPlace)
                event("DEAT", p.death)
                if (p.notes.isNotEmpty()) p.notes.lines().forEachIndexed { i, s -> line(if (i == 0) "1 NOTE $s" else "2 CONT $s") }
                list.forEachIndexed { i, (key, fam) ->
                    if (p.id == key.first || p.id == key.second) line("1 FAMS @F$i@")
                    fam.children.filter { it.first == p.id }.forEach { line("1 FAMC @F$i@\n2 PEDI ${if (it.second) "adopted" else "birth"}") }
                }
            }
            list.forEachIndexed { i, (key, fam) ->
                line("0 @F$i@ FAM")
                key.first?.let { line("1 HUSB @I$it@") }
                key.second?.let { line("1 WIFE @I$it@") }
                fam.children.forEach { line("1 CHIL @I${it.first}@") }
                val u = fam.union
                if (u == null) line("1 _UNMARRIED Y") else {
                    line("1 MARR")
                    if (u.date.isNotEmpty()) line("2 DATE ${toGed(u.date)}")
                    if (u.status == Status.DIVORCED) line("1 DIV Y")
                    if (u.status == Status.WIDOWED) line("1 _WIDOWED Y")
                }
            }
            line("0 TRLR")
        }
    }

    private class Line(val level: Int, val tag: String, val value: String)
    private class Record(val id: String, val type: String, val lines: MutableList<Line> = mutableListOf()) {
        fun values(tag: String) = lines.filter { it.level == 1 && it.tag == tag }.map { it.value }
        fun has(tag: String) = lines.any { it.level == 1 && it.tag == tag }
        /** Value of [child] under the first level-1 [parent]. */
        fun under(parent: String, child: String): String {
            val i = lines.indexOfFirst { it.level == 1 && it.tag == parent }
            return if (i < 0) "" else lines.drop(i + 1).takeWhile { it.level > 1 }.firstOrNull { it.tag == child }?.value.orEmpty()
        }
    }

    fun read(text: String): Family {
        val records = mutableListOf<Record>()
        text.removePrefix("\uFEFF").lines().forEach { raw ->
            val parts = raw.trimStart().split(" ", limit = 3)
            val level = parts[0].toIntOrNull() ?: return@forEach
            val second = parts.getOrNull(1)?.trim().orEmpty()
            val rest = parts.getOrNull(2).orEmpty()
            if (level == 0) records.add(if (second.startsWith("@")) Record(second, rest.trim()) else Record("", second))
            else records.lastOrNull()?.lines?.add(Line(level, second, rest))
        }
        val indi = records.filter { it.type == "INDI" }
        val fams = records.filter { it.type == "FAM" }
        val ids = indi.withIndex().associate { it.value.id to it.index + 1L }
        val wives = fams.flatMap { it.values("WIFE") }.map { it.trim() }.toSet()
        val people = indi.map { r ->
            val name = r.values("NAME").firstOrNull().orEmpty()
            val sex = r.values("SEX").firstOrNull()?.trim()
            val note = StringBuilder()
            var inNote = false
            r.lines.forEach {
                if (it.level == 1) { inNote = it.tag == "NOTE"; if (inNote) { if (note.isNotEmpty()) note.append('\n'); note.append(it.value) } }
                else if (inNote && it.tag == "CONT") note.append('\n').append(it.value)
                else if (inNote && it.tag == "CONC") note.append(it.value)
            }
            Person(ids.getValue(r.id), name.substringBefore('/').trim().ifEmpty { "?" },
                name.substringAfter('/', "").substringBefore('/').trim(), r.under("NAME", "NICK"),
                if (sex == "M") true else if (sex == "F") false else r.id !in wives,
                fromGed(r.under("BIRT", "DATE")), fromGed(r.under("DEAT", "DATE")), r.under("BIRT", "PLAC"), note.toString())
        }
        val adopted = mutableSetOf<Pair<String, String>>()
        indi.forEach { r ->
            var family = ""
            r.lines.forEach {
                if (it.level == 1) family = if (it.tag == "FAMC") it.value.trim() else ""
                else if (family.isNotEmpty() && it.tag == "PEDI" && it.value.trim().lowercase() in listOf("adopted", "foster")) adopted.add(r.id to family)
            }
        }
        val unions = mutableListOf<Union>()
        val links = mutableListOf<ParentChild>()
        fams.forEach { fam ->
            fun refs(tag: String) = fam.values(tag).mapNotNull { ids[it.trim()] }
            val h = refs("HUSB").firstOrNull()
            val w = refs("WIFE").firstOrNull()
            if (h != null && w != null && !fam.has("_UNMARRIED")) {
                val status = if (fam.has("DIV")) Status.DIVORCED else if (fam.has("_WIDOWED")) Status.WIDOWED else Status.MARRIED
                unions.add(Union(h, w, fromGed(fam.under("MARR", "DATE")), status))
            }
            fam.values("CHIL").map { it.trim() }.forEach childLoop@ { c ->
                val child = ids[c] ?: return@childLoop
                listOfNotNull(h, w).forEach { links.add(ParentChild(it, child, (c to fam.id) in adopted)) }
            }
        }
        return Family(people, unions.distinctBy { it.husbandId to it.wifeId }, links.distinctBy { it.parentId to it.childId })
    }
}
