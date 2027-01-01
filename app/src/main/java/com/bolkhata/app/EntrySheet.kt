package com.bolkhata.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bolkhata.feature.ledger.BanglaAmountParser
import com.bolkhata.feature.ledger.EntryType
import com.bolkhata.feature.ledger.MAX_AMOUNT_PAISA
import com.bolkhata.feature.ledger.Person
import kotlinx.coroutines.launch

/** Manual entry. The amount may be typed as digits or words: ৫০০, দেড় হাজার. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(viewModel: LedgerViewModel, initialPerson: String, close: () -> Unit) {
    var type by rememberSaveable { mutableStateOf(EntryType.CREDIT_GIVEN) }
    var person by rememberSaveable { mutableStateOf(initialPerson) }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var similar by remember { mutableStateOf(emptyList<Person>()) }
    val scope = rememberCoroutineScope()

    val paisa = remember(amount) { BanglaAmountParser.parse(amount).singleOrNull()?.takeIf { it <= MAX_AMOUNT_PAISA } }
    val personMissing = type.needsPerson && person.isBlank()

    fun save(name: String) {
        viewModel.add(type, name.takeIf { type.needsPerson }, paisa ?: return, note)
        close()
    }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryType.entries.forEach { FilterChip(type == it, { type = it }, { Text(stringResource(it.label)) }) }
            }
            OutlinedTextField(
                amount, { amount = it },
                Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.headlineMedium,
                label = { Text(stringResource(R.string.amount)) },
                supportingText = {
                    if (paisa != null) Text(formatTaka(paisa))
                    else if (showErrors) Text(stringResource(R.string.amount_error))
                },
                isError = showErrors && paisa == null,
                singleLine = true,
            )
            if (type.needsPerson) {
                OutlinedTextField(
                    person, { person = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.person)) },
                    supportingText = { if (showErrors && personMissing) Text(stringResource(R.string.person_error)) },
                    isError = showErrors && personMissing,
                    singleLine = true,
                )
            }
            OutlinedTextField(
                note, { note = it },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.note)) },
            )
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                TextButton(close, Modifier.weight(1f)) { Text(stringResource(R.string.cancel)) }
                Button(
                    {
                        showErrors = true
                        if (paisa != null && !personMissing) scope.launch {
                            similar = if (type.needsPerson) viewModel.similarPeople(person) else emptyList()
                            if (similar.isEmpty()) save(person)
                        }
                    },
                    Modifier.weight(1f),
                ) { Text(stringResource(R.string.ok)) }
            }
        }
    }

    if (similar.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { similar = emptyList() },
            title = { Text(stringResource(R.string.which_person)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    similar.forEach { TextButton({ save(it.name) }, Modifier.fillMaxWidth()) { Text(it.name) } }
                }
            },
            confirmButton = { TextButton({ save(person) }) { Text(stringResource(R.string.new_person, person.trim())) } },
            dismissButton = { TextButton({ similar = emptyList() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
