package com.family.tree.domain

import androidx.room.*

@Entity
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val first: String = "", val last: String = "", val nick: String = "",
    val male: Boolean = true, val birth: String = "", val death: String = "",
    val birthPlace: String = "", val notes: String = "",
    @ColumnInfo(defaultValue = "") val photo: String = ""
) { val name get() = "$first $last".trim() }

enum class Status { MARRIED, DIVORCED, WIDOWED }

@Entity(primaryKeys = ["husbandId", "wifeId"], indices = [Index("wifeId")], foreignKeys = [
    ForeignKey(Person::class, ["id"], ["husbandId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(Person::class, ["id"], ["wifeId"], onDelete = ForeignKey.CASCADE)])
data class Union(val husbandId: Long, val wifeId: Long, val date: String = "", val status: Status = Status.MARRIED)

@Entity(primaryKeys = ["parentId", "childId"], indices = [Index("childId")], foreignKeys = [
    ForeignKey(Person::class, ["id"], ["parentId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(Person::class, ["id"], ["childId"], onDelete = ForeignKey.CASCADE)])
data class ParentChild(val parentId: Long, val childId: Long, val adopted: Boolean = false)

data class Family(val people: List<Person> = emptyList(), val unions: List<Union> = emptyList(), val links: List<ParentChild> = emptyList()) {
    val byId = people.associateBy { it.id }
    fun parents(id: Long) = links.filter { it.childId == id }.mapNotNull { byId[it.parentId] }
    fun children(id: Long) = links.filter { it.parentId == id }.mapNotNull { byId[it.childId] }
}
