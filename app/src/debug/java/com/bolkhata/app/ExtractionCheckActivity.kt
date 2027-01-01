package com.bolkhata.app

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.bolkhata.feature.ledger.Extraction
import com.bolkhata.feature.ledger.SPEC_SENTENCES
import com.bolkhata.feature.ledger.extract
import com.bolkhata.feature.ledger.extractWithModel
import kotlin.time.measureTimedValue
import kotlinx.coroutines.launch

/** Runs the sentences of SPEC.md through the installed language model and reports accuracy and time. */
class ExtractionCheckActivity : ComponentActivity() {
    private val lines = mutableStateListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LazyColumn(Modifier.safeDrawingPadding()) { items(lines) { Text(it) } } }
        lifecycleScope.launch { check() }
    }

    private suspend fun check() {
        val assistant = (application as BolKhataApp).assistant
        val (model, loading) = measureTimedValue { assistant.load() }
        if (model == null) return report("No language model is installed, or none starts.")
        report("$model, loaded in $loading")
        fun right(found: Extraction?, expected: Extraction) =
            (if (found is Extraction.Add) found.copy(note = null) else found) == expected
        var byModel = 0
        var byApp = 0
        for ((sentence, expected) in SPEC_SENTENCES) {
            var raw: String? = null
            val (found, time) = measureTimedValue {
                extractWithModel(sentence) { question -> assistant.ask(question).also { raw = it } }
            }
            val ok = right(found, expected)
            if (ok) byModel++
            if (right(extract(sentence, assistant::ask), expected)) byApp++
            report("${if (ok) "OK" else "WRONG"} $time\n$sentence\n$found\nmodel: $raw")
        }
        report("Model alone: $byModel of ${SPEC_SENTENCES.size}. App (rules first): $byApp of ${SPEC_SENTENCES.size}.")
    }

    private fun report(line: String) {
        lines += line
        Log.i("ExtractionCheck", line)
    }
}
