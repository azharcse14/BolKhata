package com.bolkhata.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bolkhata.feature.ledger.export
import com.bolkhata.feature.ledger.import
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DataResult {
    data object Exported : DataResult
    data object ExportFailed : DataResult
    data class Imported(val count: Int) : DataResult
    data object ImportFailed : DataResult
}

/** Export, import and deletion of everything. */
class DataViewModel(private val app: Application) : AndroidViewModel(app) {
    private val ledger = (app as BolKhataApp).ledger
    private val models = (app as BolKhataApp).models
    private val assistant = (app as BolKhataApp).assistant

    private val _result = MutableStateFlow<DataResult?>(null)
    val result = _result.asStateFlow()

    fun export(uri: Uri) = run(DataResult.ExportFailed) {
        val text = ledger.export()
        // "wt": without t, a longer old file would keep its end.
        (app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no stream"))
            .use { it.write(text.toByteArray()) }
        DataResult.Exported
    }

    fun import(uri: Uri) = run(DataResult.ImportFailed) {
        val bytes = (app.contentResolver.openInputStream(uri) ?: throw IOException("no stream")).use(::readLimited)
        DataResult.Imported(ledger.import(bytes.decodeToString()))
    }

    fun deleteEverything() {
        viewModelScope.launch {
            assistant.close()
            ledger.deleteAll()
            models.catalog.forEach { models.delete(it.id) }
            _result.value = null
        }
    }

    private fun run(failure: DataResult, block: suspend () -> DataResult) {
        viewModelScope.launch {
            _result.value = null
            _result.value = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { // whatever a storage app throws, or a wrong file
                failure
            }
        }
    }

    /** The user can pick any file, even a model of several GB. */
    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > MAX_IMPORT_BYTES) throw IOException("too large")
        }
    }

    private companion object {
        /** Far above 100,000 entries. */
        const val MAX_IMPORT_BYTES = 50_000_000
    }
}
