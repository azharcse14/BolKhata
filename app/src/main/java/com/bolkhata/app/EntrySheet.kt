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
import com.bolkhata.feature.ledger.Extraction
import com.bolkhata.feature.ledger.MAX_AMOUNT_PAISA
import com.bolkhata.feature.ledger.Person
import kotlinx.coroutines.launch

/**
 * Writes an entry by hand, or confirms what was [heard]. What is missing from [draft] is marked at once if it was heard.
 * The amount may be typed as digits or words: ৫০০, দেড় হাজার.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntrySheet(
    viewModel: LedgerViewModel,
    draft: Extraction.Add,
    heard: String?,
    save: (Extraction.Add) -> Unit,
    close: () -> Unit,
) {
    var type by rememberSaveable { mutableStateOf(draft.type) }
    var person by rememberSaveable { mutableStateOf(draft.person.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(draft.amountPaisa?.let(::formatAmount).orEmpty()) }
    var note by rememberSaveable { mutableStateOf(draft.note.orEmpty()) }
    var showErrors by rememberSaveable { mutableStateOf(heard != null) }
    var similar by remember { mutableStateOf(emptyList<Person>()) }
    val scope = rememberCoroutineScope()

    val paisa = remember(amount) { BanglaAmountParser.parse(amount).singleOrNull()?.takeIf { it <= MAX_AMOUNT_PAISA } }
    val needsPerson = type?.needsPerson != false
    val personMissing = needsPerson && person.isBlank()

    fun finish(name: String) {
        similar = emptyList()
        save(Extraction.Add(type ?: return, name.takeIf { needsPerson }, paisa ?: return, note))
    }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            if (heard != null) Text("“$heard”", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryType.entries.forEach { FilterChip(type == it, { type = it }, { Text(stringResource(it.label)) }) }
            }
            if (showErrors && type == null) {
                Text(stringResource(R.string.type_error), color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(
                amount, { amount = it },
                Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.displaySmall,
                label = { Text(stringResource(R.string.amount)) },
                supportingText = {
                    if (paisa != null) Text(formatTaka(paisa))
                    else if (showErrors) Text(stringResource(R.string.amount_error))
                },
                isError = showErrors && paisa == null,
                singleLine = true,
            )
            if (needsPerson) {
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
                        if (type != null && paisa != null && !personMissing) scope.launch {
                            similar = if (needsPerson) viewModel.similarPeople(person) else emptyList()
                            if (similar.isEmpty()) finish(person)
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
                    similar.forEach { TextButton({ finish(it.name) }, Modifier.fillMaxWidth()) { Text(it.name) } }
                }
            },
            confirmButton = { TextButton({ finish(person) }) { Text(stringResource(R.string.new_person, person.trim())) } },
            dismissButton = { TextButton({ similar = emptyList() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
