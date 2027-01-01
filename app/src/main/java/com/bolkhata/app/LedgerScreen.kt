package com.bolkhata.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bolkhata.core.session.SessionState
import com.bolkhata.feature.ledger.EntryRow
import com.bolkhata.feature.ledger.EntryType
import com.bolkhata.feature.ledger.Extraction
import com.bolkhata.feature.ledger.PersonBalance
import kotlinx.coroutines.launch

val EntryType.label: Int
    get() = when (this) {
        EntryType.CREDIT_GIVEN -> R.string.credit_given
        EntryType.PAYMENT_RECEIVED -> R.string.payment_received
        EntryType.EXPENSE -> R.string.expense
        EntryType.INCOME -> R.string.income
    }

private val listPadding = PaddingValues(bottom = 96.dp) // room for the button

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(viewModel: LedgerViewModel, voice: VoiceViewModel, openModels: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var personId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val balances by viewModel.balances.collectAsStateWithLifecycle()
    val person = balances.find { it.id == personId }

    val deleted = stringResource(R.string.deleted)
    val undo = stringResource(R.string.undo)
    val delete: (Long) -> Unit = { id ->
        viewModel.delete(id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(deleted, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                viewModel.undoDelete(id)
            }
        }
    }

    BackHandler(enabled = personId != null || tab != 0) { if (personId != null) personId = null else tab = 0 }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(person?.name ?: stringResource(R.string.app_name)) },
                actions = {
                    if (person != null) TextButton({ personId = null }) { Text(stringResource(R.string.back)) }
                    else TextButton(openModels) { Text(stringResource(R.string.settings)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton({ adding = true }) { Text(stringResource(R.string.write_by_hand)) }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (person != null) {
                History(viewModel, person, delete)
            } else {
                PrimaryTabRow(tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.home)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.khata)) })
                }
                if (tab == 0) Home(viewModel, voice, openModels, delete) else Khata(balances) { personId = it }
            }
        }
    }

    if (adding) {
        EntrySheet(
            viewModel,
            Extraction.Add(EntryType.CREDIT_GIVEN, person?.name, null),
            heard = null,
            save = {
                viewModel.add(it.type!!, it.person, it.amountPaisa!!, it.note.orEmpty())
                adding = false
            },
            close = { adding = false },
        )
    }

    val confirming = voice.state.collectAsStateWithLifecycle().value as? SessionState.Confirming
    val entry = confirming?.draft as? Understood.NewEntry
    if (entry != null) {
        EntrySheet(viewModel, entry.draft, confirming.text, save = voice::confirm, close = voice::cancel)
    }
}

@Composable
private fun Home(viewModel: LedgerViewModel, voice: VoiceViewModel, openModels: () -> Unit, delete: (Long) -> Unit) {
    val today by viewModel.today.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = listPadding) {
        item { MicPanel(voice, openModels) }
        item {
            Card(Modifier.padding(16.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.today), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    EntryType.entries.forEach { type ->
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
                            Text(stringResource(type.label))
                            Text(formatTaka(today[type] ?: 0))
                        }
                    }
                }
            }
        }
        if (recent.isEmpty()) item { Text(stringResource(R.string.no_entries), Modifier.padding(16.dp)) }
        items(recent, { it.entry.id }) { EntryItem(it, showPerson = true, delete) }
    }
}

@Composable
private fun Khata(balances: List<PersonBalance>, open: (Long) -> Unit) {
    LazyColumn(contentPadding = listPadding) {
        if (balances.isEmpty()) item { Text(stringResource(R.string.no_people), Modifier.padding(16.dp)) }
        items(balances, { it.id }) { person ->
            ListItem(
                trailingContent = {
                    Text(formatTaka(person.balancePaisa), style = MaterialTheme.typography.titleMedium)
                },
                modifier = Modifier.clickable { open(person.id) },
            ) { Text(person.name) }
            HorizontalDivider()
        }
    }
}

@Composable
private fun History(viewModel: LedgerViewModel, person: PersonBalance, delete: (Long) -> Unit) {
    val rows by remember(person.id) { viewModel.history(person.id) }.collectAsStateWithLifecycle(emptyList())
    LazyColumn(contentPadding = listPadding) {
        item {
            Text(
                stringResource(R.string.total_due, formatTaka(person.balancePaisa)),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        items(rows, { it.entry.id }) { EntryItem(it, showPerson = false, delete) }
    }
}

@Composable
private fun EntryItem(row: EntryRow, showPerson: Boolean, delete: (Long) -> Unit) {
    val entry = row.entry
    val type = stringResource(entry.type.label)
    val amount = formatTaka(entry.amountPaisa)
    val deleteLabel = stringResource(R.string.delete_entry, type, amount)
    ListItem(
        overlineContent = { Text(listOfNotNull(row.personName.takeIf { showPerson }, type).joinToString(" · ")) },
        supportingContent = {
            Text(listOf(entry.note, formatTime(entry.createdAt)).filter { it.isNotEmpty() }.joinToString(" · "))
        },
        trailingContent = {
            TextButton({ delete(entry.id) }, Modifier.semantics { contentDescription = deleteLabel }) {
                Text(stringResource(R.string.delete))
            }
        },
    ) { Text(amount, style = MaterialTheme.typography.titleMedium) }
    HorizontalDivider()
}
