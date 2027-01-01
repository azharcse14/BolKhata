package com.bolkhata.feature.ledger

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

enum class EntryType(val needsPerson: Boolean) {
    CREDIT_GIVEN(true),
    PAYMENT_RECEIVED(true),
    EXPENSE(false),
    INCOME(false),
}

@Entity(indices = [Index("normalizedName", unique = true)])
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val normalizedName: String,
    val createdAt: Long,
)

@Entity(
    foreignKeys = [ForeignKey(Person::class, parentColumns = ["id"], childColumns = ["personId"])],
    indices = [Index("personId"), Index("createdAt")],
)
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: EntryType,
    val personId: Long?,
    val amountPaisa: Long,
    val note: String,
    val transcript: String,
    val createdAt: Long,
    val deletedAt: Long? = null,
)

data class EntryRow(@Embedded val entry: Entry, val personName: String?)

data class PersonBalance(val id: Long, val name: String, val balancePaisa: Long)

data class TypeTotal(val type: EntryType, val totalPaisa: Long)

/** 10,000 crore taka: far above any real entry, far below where sums overflow. */
const val MAX_AMOUNT_PAISA = 10_000_000_000_000L

private const val BALANCE = """
    SELECT p.id, p.name, COALESCE(SUM(CASE e.type
        WHEN 'CREDIT_GIVEN' THEN e.amountPaisa WHEN 'PAYMENT_RECEIVED' THEN -e.amountPaisa ELSE 0 END), 0) AS balancePaisa
    FROM Person p LEFT JOIN Entry e ON e.personId = p.id AND e.deletedAt IS NULL"""

private const val ROWS = """
    SELECT e.*, p.name AS personName FROM Entry e LEFT JOIN Person p ON p.id = e.personId WHERE e.deletedAt IS NULL"""

@Dao
interface LedgerDao {
    @Query("$BALANCE GROUP BY p.id ORDER BY balancePaisa DESC, p.name")
    fun balances(): Flow<List<PersonBalance>>

    @Query("$ROWS AND e.personId = :personId ORDER BY e.createdAt DESC, e.id DESC")
    fun history(personId: Long): Flow<List<EntryRow>>

    @Query("$ROWS ORDER BY e.createdAt DESC, e.id DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<EntryRow>>

    /** Oldest first. */
    @Query("$ROWS ORDER BY e.createdAt, e.id")
    suspend fun all(): List<EntryRow>

    @Query("SELECT type, SUM(amountPaisa) AS totalPaisa FROM Entry WHERE deletedAt IS NULL AND createdAt >= :since GROUP BY type")
    fun totalsSince(since: Long): Flow<List<TypeTotal>>

    @Query("SELECT * FROM Person")
    suspend fun people(): List<Person>

    @Query("SELECT * FROM Person WHERE normalizedName = :normalizedName")
    suspend fun findPerson(normalizedName: String): Person?

    @Query("UPDATE Entry SET deletedAt = :now WHERE id = :id AND deletedAt IS NULL")
    suspend fun delete(id: Long, now: Long)

    @Query("UPDATE Entry SET deletedAt = NULL WHERE id = :id")
    suspend fun undoDelete(id: Long)

    /** Use [add], which checks the entry. */
    @Insert
    suspend fun insert(entry: Entry): Long

    @Insert
    suspend fun insert(person: Person): Long

    /** All or none. */
    @Transaction
    suspend fun addAll(adds: List<suspend () -> Unit>) = adds.forEach { it() }

    @Query("DELETE FROM Entry")
    suspend fun deleteEntries()

    @Query("DELETE FROM Person")
    suspend fun deletePeople()

    /** For good, unlike [delete]. */
    @Transaction
    suspend fun deleteAll() {
        deleteEntries()
        deletePeople()
    }

    /** Saves an entry, creating the person if nobody has exactly this name. */
    @Transaction
    suspend fun add(
        type: EntryType,
        personName: String?,
        amountPaisa: Long,
        note: String,
        now: Long,
        transcript: String = "",
    ): Long {
        require(amountPaisa in 1..MAX_AMOUNT_PAISA) { "amount out of range" }
        val name = normalizeName(personName.orEmpty())
        require(name.isNotEmpty() || !type.needsPerson) { "$type needs a person" }
        val personId = if (name.isEmpty()) null else findPerson(name)?.id
            ?: insert(Person(name = name, normalizedName = name, createdAt = now))
        return insert(
            Entry(
                type = type, personId = personId, amountPaisa = amountPaisa,
                note = note.trim(), transcript = transcript, createdAt = now,
            ),
        )
    }
}

@Database(entities = [Person::class, Entry::class], version = 1)
internal abstract class LedgerDb : RoomDatabase() {
    abstract fun dao(): LedgerDao
}

/** Call once per process. */
fun openLedger(context: Context): LedgerDao =
    Room.databaseBuilder(context, LedgerDb::class.java, "ledger.db").build().dao()
