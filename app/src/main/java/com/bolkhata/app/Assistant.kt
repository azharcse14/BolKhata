package com.bolkhata.app

import com.bolkhata.core.models.ModelManager
import com.bolkhata.core.models.ModelState
import com.bolkhata.core.reply.ReplyConfig
import com.bolkhata.core.reply.ReplyEngine
import com.bolkhata.feature.ledger.EXTRACTION_PROMPT
import com.bolkhata.feature.ledger.firstJsonObject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withTimeoutOrNull

private val config = ReplyConfig(EXTRACTION_PROMPT, temperature = 0.1, topK = 40, topP = 0.95)

/** The installed language model, if there is one. */
class Assistant(private val models: ModelManager, private val engine: ReplyEngine) {
    /** The largest installed one: the larger, the more accurate. Null if there is none. */
    suspend fun model(): Pair<String, String>? = models.catalog.filter { it.type == "llm" }
        .sortedByDescending { it.sizeBytes }
        .firstNotNullOfOrNull { spec ->
            (models.state(spec.id).first() as? ModelState.Installed)?.let { spec.title to it.path }
        }

    /** Loads the model ahead of [ask]. */
    suspend fun warmUp() {
        orNull { model()?.let { engine.load(it.second) } }
    }

    /** The model's answer up to the end of its JSON; null without a model, or if it fails or takes too long. */
    suspend fun ask(question: String): String? = orNull {
        val path = model()?.second ?: return@orNull null
        withTimeoutOrNull(45.seconds) {
            engine.load(path)
            var answer = ""
            engine.generate(question, config).runningFold("", String::plus)
                .firstOrNull { answer = it; firstJsonObject(it) != null } ?: answer
        }
    }

    private suspend fun <T> orNull(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
