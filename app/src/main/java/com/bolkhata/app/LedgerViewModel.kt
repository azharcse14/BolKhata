package com.bolkhata.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bolkhata.feature.ledger.EntryRow
import com.bolkhata.feature.ledger.EntryType
import com.bolkhata.feature.ledger.Person
import com.bolkhata.feature.ledger.closeMatches
import com.bolkhata.feature.ledger.normalizeName
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LedgerViewModel(app: Application) : AndroidViewModel(app) {
    private val ledger = (app as BolKhataApp).ledger

    val recent = ledger.recent(50).state(emptyList())
    val balances = ledger.balances().state(emptyList())

    // ponytail: midnight is read when the screen starts; a screen left on overnight shows both days until reopened.
    val today = flow {
        val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        emitAll(ledger.totalsSince(midnight))
    }.map { totals -> totals.associate { it.type to it.totalPaisa } }.state(emptyMap())

    fun history(personId: Long): Flow<List<EntryRow>> = ledger.history(personId)

    /** People the user may have meant; empty if the name is known exactly or is clearly new. */
    suspend fun similarPeople(name: String): List<Person> =
        if (ledger.findPerson(normalizeName(name)) != null) emptyList() else closeMatches(name, ledger.people())

    fun add(type: EntryType, person: String?, amountPaisa: Long, note: String) {
        viewModelScope.launch { ledger.add(type, person, amountPaisa, note, System.currentTimeMillis()) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { ledger.delete(id, System.currentTimeMillis()) }
    }

    fun undoDelete(id: Long) {
        viewModelScope.launch { ledger.undoDelete(id) }
    }

    private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(), initial)
}
