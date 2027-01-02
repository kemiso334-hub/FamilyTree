package com.family.tree.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.family.tree.domain.*
import dagger.*
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.*
import javax.inject.*

@Dao
interface FamilyDao {
    @Query("SELECT * FROM Person ORDER BY first, last") fun people(): Flow<List<Person>>
    @Query("SELECT * FROM `Union`") fun unions(): Flow<List<Union>>
    @Query("SELECT * FROM ParentChild") fun links(): Flow<List<ParentChild>>
    @Insert suspend fun insert(p: Person): Long
    @Query("DELETE FROM Person") suspend fun clear()
    @Update suspend fun update(p: Person)
    @Delete suspend fun delete(p: Person)
    @Insert suspend fun insert(u: Union)
    @Delete suspend fun delete(u: Union)
    @Insert suspend fun insert(l: ParentChild)
    @Delete suspend fun delete(l: ParentChild)
}

@Database(entities = [Person::class, Union::class, ParentChild::class], version = 2, exportSchema = false)
abstract class Db : RoomDatabase() { abstract fun dao(): FamilyDao }

@Module @InstallIn(SingletonComponent::class)
object DbModule {
    @Provides @Singleton fun db(@ApplicationContext c: Context): Db = Room.databaseBuilder(c, Db::class.java, "family.db").addMigrations(object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE Person ADD COLUMN photo TEXT NOT NULL DEFAULT ''")
    }).build()
}

@Singleton
class Repository @Inject constructor(private val db: Db) {
    private val dao = db.dao()
    val family = combine(dao.people(), dao.unions(), dao.links(), ::Family)
    private suspend fun now() = family.first()
    private fun check(r: Rule?) { if (r != null) throw RuleException(r) }

    /** rel: father, mother, spouse or child; [other] is that relative of [of]. */
    private suspend fun relate(of: Long, other: Long, rel: String, adopted: Boolean) {
        val f = now()
        val me = f.byId.getValue(of)
        val them = f.byId.getValue(other)
        if (rel == "spouse") {
            val u = if (me.male) Union(of, other) else Union(other, of)
            check(Rules.union(f, u)); dao.insert(u)
        } else {
            if (rel == "father" && !them.male || rel == "mother" && them.male) check(Rule.GENDER)
            val l = if (rel == "child") ParentChild(of, other, adopted) else ParentChild(other, of, adopted)
            check(Rules.link(f, l)); dao.insert(l)
        }
    }
    suspend fun link(of: Long, other: Long, rel: String, adopted: Boolean) = db.withTransaction<Unit> { relate(of, other, rel, adopted) }

    suspend fun save(p: Person, of: Long, rel: String, adopted: Boolean) = db.withTransaction<Unit> {
        check(Rules.person(p))
        val f = now()
        // changing gender would break existing links
        if (p.id != 0L && f.byId[p.id]?.male != p.male &&
            (f.links.any { it.parentId == p.id } || f.unions.any { it.husbandId == p.id || it.wifeId == p.id })) check(Rule.GENDER)
        if (p.id != 0L && f.byId[p.id]?.birth != p.birth && Rules.birthConflict(f, p)) check(Rule.BIRTH_ORDER)
        if (p.id != 0L) dao.update(p) else {
            val id = dao.insert(p)
            if (of != 0L) relate(of, id, rel, adopted)
        }
    }
    /** Replaces all data; any broken rule rolls the whole import back. */
    suspend fun replace(new: Family) = db.withTransaction<Unit> {
        dao.clear()
        var f = Family(new.people)
        new.people.forEach { check(Rules.person(it)); dao.insert(it) }
        new.unions.forEach { check(Rules.union(f, it)); dao.insert(it); f = f.copy(unions = f.unions + it) }
        new.links.forEach { check(Rules.link(f, it)); dao.insert(it); f = f.copy(links = f.links + it) }
    }
    suspend fun delete(p: Person) = dao.delete(p)
    suspend fun update(old: Union, status: Status, date: String) = db.withTransaction<Unit> {
        check(Rules.union(Family(now().people), old.copy(date = date)))
        dao.delete(old); dao.insert(old.copy(status = status, date = date))
    }
    suspend fun remove(u: Union) = dao.delete(u)
    suspend fun remove(l: ParentChild) = dao.delete(l)
}
