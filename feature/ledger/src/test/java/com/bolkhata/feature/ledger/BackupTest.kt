package com.bolkhata.feature.ledger

import androidx.room.Room
import com.bolkhata.feature.ledger.EntryType.CREDIT_GIVEN
import com.bolkhata.feature.ledger.EntryType.EXPENSE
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
class BackupTest {
    private val dbs = List(2) {
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LedgerDb::class.java).build()
    }
    private val old = dbs[0].dao()
    private val new = dbs[1].dao()

    @After fun close() = dbs.forEach { it.close() }

    private fun fill() = runBlocking {
        old.add(CREDIT_GIVEN, "করিম ভাই", 50_050, " চাল \"মোটা\"\n", 1, "করিম ভাই বাকি নিল")
        old.add(PAYMENT_RECEIVED, "করিম ভাই", 20_000, "", 2)
        old.add(EXPENSE, null, 7_000, "", 3)
        old.delete(old.add(CREDIT_GIVEN, "রহিম", 90_000, "", 4), 5)
    }

    @Test fun movesToAnotherPhone() = runBlocking {
        fill()
        new.add(CREDIT_GIVEN, "করিম ভাই", 1_000, "", 9)
        val file = old.export()
        assertEquals(3, new.import(file))
        assertEquals(listOf("করিম ভাই" to 31_050L), new.balances().first().map { it.name to it.balancePaisa })
        assertEquals("চাল \"মোটা\"" to "করিম ভাই বাকি নিল", new.all().first().entry.let { it.note to it.transcript })
        assertEquals(0, new.import(file)) // a second time adds nothing
        assertEquals(4, new.all().size)
    }

    @Test fun aWrongFileChangesNothing() {
        runBlocking { fill() }
        val good = runBlocking { old.export() }
        val bad = listOf(
            "", "hello", "{}", "[]",
            good.dropLast(5),
            good.replace("BolKhata", "Other"),
            good.replace("\"version\": 1", "\"version\": 2"),
            good.replace("EXPENSE", "LOAN"),
            good.replace("7000", "-7000"), // the last entry: those before it must be rolled back
            good.replace("7000", "70.5"),
            good.replace("7000", "99999999999999999"),
            good.replace("\"করিম ভাই\"", "\" \""),
        )
        for (text in bad) {
            assertThrows(text, IllegalArgumentException::class.java) { runBlocking { new.import(text) } }
            assertEquals(text, 0, runBlocking { new.all().size + new.people().size })
        }
    }

    @Test fun deletesEverything() = runBlocking {
        fill()
        old.deleteAll()
        assertEquals(0, old.all().size + old.people().size)
    }
}
