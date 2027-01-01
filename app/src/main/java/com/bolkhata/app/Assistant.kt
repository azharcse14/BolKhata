package com.bolkhata.app

import com.bolkhata.core.models.ModelManager
import com.bolkhata.core.models.ModelState
import com.bolkhata.core.reply.ReplyConfig
import com.bolkhata.core.reply.ReplyEngine
import com.bolkhata.feature.ledger.EXTRACTION_PROMPT
import com.bolkhata.feature.ledger.firstJsonObject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withTimeoutOrNull

private val config = ReplyConfig(EXTRACTION_PROMPT, temperature = 0.1, topK = 40, topP = 0.95)

/** The installed language model, if there is one. */
class Assistant(private val models: ModelManager, private val engine: ReplyEngine) {
    /** True if there are models but none of them starts. */
    val failed = MutableStateFlow(false)

    /** Loads the largest installed model that starts, and returns its title: the larger, the more accurate. */
    suspend fun load(): String? {
        val installed = models.catalog.filter { it.type == "llm" }.sortedByDescending { it.sizeBytes }.mapNotNull { spec ->
            (models.state(spec.id).first() as? ModelState.Installed)?.let { spec.title to it.path }
        }
        val title = installed.firstNotNullOfOrNull { (title, path) -> orNull { engine.load(path); title } }
        failed.value = installed.isNotEmpty() && title == null
        return title
    }

    /** The model's answer up to the end of its JSON; null without a model, or if it fails or takes too long. */
    suspend fun ask(question: String): String? = orNull {
        withTimeoutOrNull(45.seconds) {
            if (load() == null) return@withTimeoutOrNull null
            var answer = ""
            engine.generate(question, config).runningFold("", String::plus)
                .firstOrNull { answer = it; firstJsonObject(it) != null } ?: answer
        }
    }

    fun close() = engine.close()

    private suspend fun <T> orNull(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
