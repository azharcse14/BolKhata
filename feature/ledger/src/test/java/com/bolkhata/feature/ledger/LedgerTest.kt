package com.bolkhata.feature.ledger

import androidx.room.Room
import com.bolkhata.feature.ledger.EntryType.CREDIT_GIVEN
import com.bolkhata.feature.ledger.EntryType.EXPENSE
import com.bolkhata.feature.ledger.EntryType.INCOME
import com.bolkhata.feature.ledger.EntryType.PAYMENT_RECEIVED
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LedgerTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LedgerDb::class.java).build()
    private val dao = db.dao()

    @After fun close() = db.close()

    private fun add(type: EntryType, person: String?, paisa: Long, now: Long = 1) =
        runBlocking { dao.add(type, person, paisa, "", now) }

    private fun balances() = runBlocking { dao.balances().first().associate { it.name to it.balancePaisa } }

    @Test fun balanceIsCreditMinusPayments() {
        add(CREDIT_GIVEN, "করিম ভাই", 50_050)
        add(CREDIT_GIVEN, " করিম  ভাই ", 10_000)
        add(PAYMENT_RECEIVED, "করিম ভাই", 20_000)
        add(CREDIT_GIVEN, "রহিম", 90_000)
        add(EXPENSE, null, 7_000)
        add(INCOME, "রহিম", 5_000)
        assertEquals(listOf("রহিম" to 90_000L, "করিম ভাই" to 40_050L), balances().toList())
    }

    @Test fun overpaymentIsNegative() {
        add(PAYMENT_RECEIVED, "রহিম", 300)
        assertEquals(mapOf("রহিম" to -300L), balances())
    }

    @Test fun deleteAndUndo() = runBlocking {
        add(CREDIT_GIVEN, "রহিম", 100)
        val id = add(CREDIT_GIVEN, "রহিম", 250)
        dao.delete(id, now = 2)
        assertEquals(mapOf("রহিম" to 100L), balances())
        assertEquals(1, dao.recent(10).first().size)
        dao.undoDelete(id)
        assertEquals(mapOf("রহিম" to 350L), balances())
    }

    @Test fun totalsStartAtTheGivenTime() = runBlocking {
        add(EXPENSE, null, 100, now = 9)
        add(EXPENSE, null, 200, now = 10)
        add(EXPENSE, null, 300, now = 11)
        assertEquals(listOf(TypeTotal(EXPENSE, 500)), dao.totalsSince(10).first())
    }

    @Test fun rejectsBadEntries() {
        assertThrows(IllegalArgumentException::class.java) { add(CREDIT_GIVEN, "  ", 100) }
        assertThrows(IllegalArgumentException::class.java) { add(PAYMENT_RECEIVED, null, 100) }
        assertThrows(IllegalArgumentException::class.java) { add(EXPENSE, null, 0) }
        assertThrows(IllegalArgumentException::class.java) { add(EXPENSE, null, MAX_AMOUNT_PAISA + 1) }
        assertEquals(emptyMap<String, Long>(), balances())
    }

    @Test fun similarNamesAreOfferedNotMerged() = runBlocking {
        listOf("করিম ভাই", "করিম চাচা", "রহিম", "জব্বার").forEach { add(CREDIT_GIVEN, it, 100) }
        assertEquals(4, balances().size)
        fun matches(name: String) = runBlocking { closeMatches(name, dao.people()).map { it.name } }
        assertEquals(listOf("করিম ভাই", "করিম চাচা"), matches("করিম"))
        assertEquals(listOf("করিম ভাই", "করিম চাচা"), matches("করীম"))
        assertEquals(listOf("রহিম"), matches("রহিম সাহেব"))
        assertEquals(emptyList<String>(), matches("সালমা"))
        assertEquals(emptyList<String>(), matches("ভাই"))
    }
}
