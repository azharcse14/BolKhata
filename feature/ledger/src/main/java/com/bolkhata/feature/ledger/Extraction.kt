package com.bolkhata.feature.ledger

import java.math.BigDecimal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What a spoken sentence means. Nothing is saved until the user confirms it. */
sealed interface Extraction {
    /** An entry to confirm. Null is for the user to fill in: it was not said, or could not be trusted. */
    data class Add(
        val type: EntryType?,
        val person: String?,
        val amountPaisa: Long?,
        val note: String? = null,
    ) : Extraction

    data class QueryBalance(val person: String?) : Extraction
    data object Unknown : Extraction
}

const val EXTRACTION_PROMPT = """You extract one ledger entry from a Bangla sentence spoken by a shopkeeper.
Return only one JSON object, no other text:
{"intent":"add"|"query_balance"|"unknown","type":"CREDIT_GIVEN"|"PAYMENT_RECEIVED"|"EXPENSE"|"INCOME"|null,"person":string|null,"amount":number|null,"note":string|null}
CREDIT_GIVEN: a person took goods or money and will pay later (বাকি নিল).
PAYMENT_RECEIVED: a person paid back their due (বাকি শোধ করল, জমা দিল).
EXPENSE: the user spent money. INCOME: the user earned money or made a cash sale.
Copy the person's name exactly as spoken. Never guess; use null.
The amounts in the sentence are given in brackets. Use one of them.

সালাম চাচা তিনশো টাকার চাল বাকি নিল [300]
{"intent":"add","type":"CREDIT_GIVEN","person":"সালাম চাচা","amount":300,"note":"চাল"}
জব্বার দুই হাজার টাকা জমা দিল [2000]
{"intent":"add","type":"PAYMENT_RECEIVED","person":"জব্বার","amount":2000,"note":null}
দোকানের বিদ্যুৎ বিল আটশো টাকা খরচ [800]
{"intent":"add","type":"EXPENSE","person":null,"amount":800,"note":"বিদ্যুৎ বিল"}
আজ পাঁচ হাজার টাকার বিক্রি হলো [5000]
{"intent":"add","type":"INCOME","person":null,"amount":5000,"note":null}
সালাম চাচার বাকি কত []
{"intent":"query_balance","type":null,"person":"সালাম চাচা","amount":null,"note":null}
দোকান কখন খুলবে []
{"intent":"unknown","type":null,"person":null,"amount":null,"note":null}"""

/**
 * Turns a transcript into an [Extraction]. The keyword rules come first: where they find everything, they were right
 * more often than the small models (see DECISIONS.md), and they are instant. [ask] sends a prompt to the language
 * model, with [EXTRACTION_PROMPT] as the system prompt, and returns its answer, or null if there is none.
 */
suspend fun extract(transcript: String, ask: suspend (String) -> String?): Extraction {
    val byRules = extractByRules(transcript)
    val complete = when (byRules) {
        is Extraction.Add ->
            byRules.type != null && byRules.amountPaisa != null && (byRules.person != null || !byRules.type.needsPerson)
        is Extraction.QueryBalance -> byRules.person != null
        Extraction.Unknown -> false
    }
    return if (complete) byRules else extractWithModel(transcript, ask) ?: byRules
}

/** Null if the model gave no usable answer, twice. */
suspend fun extractWithModel(transcript: String, ask: suspend (String) -> String?): Extraction? {
    repeat(2) {
        val answer = ask(extractionQuestion(transcript)) ?: return null
        parseAnswer(answer, transcript)?.let { return it }
    }
    return null
}

/** The model chooses among amounts that were already worked out; it never calculates. */
internal fun extractionQuestion(transcript: String): String {
    val amounts = BanglaAmountParser.parse(transcript)
        .joinToString(", ") { BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() }
    return "${normalizeName(transcript)} [$amounts]"
}

/** The first complete JSON object in [text], or null. */
fun firstJsonObject(text: String): String? {
    val start = text.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var quoted = false
    var i = start
    while (i < text.length) {
        when (text[i]) {
            '\\' -> if (quoted) i++
            '"' -> quoted = !quoted
            '{' -> if (!quoted) depth++
            '}' -> if (!quoted && --depth == 0) return text.substring(start, i + 1)
        }
        i++
    }
    return null
}

/** Null if [answer] is not usable JSON. Anything in it that the transcript does not support is left out. */
internal fun parseAnswer(answer: String, transcript: String): Extraction? {
    val json = try {
        Json.parseToJsonElement(firstJsonObject(answer) ?: return null) as JsonObject
    } catch (_: IllegalArgumentException) {
        return null
    }
    fun text(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null }
    val said = normalizeName(transcript)
    fun spoken(key: String) = text(key)?.let(::normalizeName)?.takeIf { it in said }

    // A small model sometimes takes the next word too: রহিম আড়াই.
    val person = spoken("person")?.split(' ')?.takeWhile { !isNotName(it) }?.joinToString(" ")?.ifEmpty { null }
        ?.let { cleanPerson(it, said) }
    val intent = text("intent")
    // Gemma often writes the type as the intent.
    return when (if (EntryType.entries.any { it.name == intent }) "add" else intent) {
        "add" -> {
            // Small models call credit an expense, yet still name the person. Then the user must choose the type.
            val type = EntryType.entries.find { it.name == (text("type") ?: intent) }
                ?.takeIf { it.needsPerson || person == null }
            val amount = text("amount")?.toBigDecimalOrNull()?.movePointRight(2)
            Extraction.Add(
                type = type,
                person = person,
                amountPaisa = BanglaAmountParser.parse(transcript).find { amount?.compareTo(BigDecimal(it)) == 0 },
                note = spoken("note")?.takeUnless { note -> note.split(' ').all(BanglaAmountParser::isAmountWord) },
            )
        }
        "query_balance" -> Extraction.QueryBalance(person)
        "unknown" -> Extraction.Unknown
        else -> null
    }
}

/** Keyword rules. */
internal fun extractByRules(transcript: String): Extraction {
    val said = normalizeName(transcript.replace(Regex("[।,?!.](?=\\s|$)"), " "))
    val words = said.split(' ')
    fun has(vararg stems: String) = words.any { it.startsWithAny(*stems) }
    fun hasWord(vararg exact: String) = exact.any { normalizeName(it) in words }

    val query = "কত" in words && has("বাকি", "পাওনা", "হিসাব", "পাব", "পাই")
    val type = when {
        has("শোধ", "পরিশোধ", "জমা", "ফেরত") -> EntryType.PAYMENT_RECEIVED // before বাকি: "বাকি শোধ করল"
        "থেকে" in words && hasWord("পেলাম", "দিল", "দিলো", "দিয়েছে") -> EntryType.PAYMENT_RECEIVED
        hasWord("ধার") && hasWord("নিলাম") -> null // the shopkeeper borrowed: there is no such entry
        has("বাকি") || hasWord("ধার", "ধারে") -> EntryType.CREDIT_GIVEN
        has("খরচ", "কিনলাম", "কিনেছি", "বেতন") || hasWord("বিল", "ভাড়া") -> EntryType.EXPENSE
        has("বিক্রি", "বেচাকেনা", "বেচলাম", "বেচেছি") || hasWord("সেল") -> EntryType.INCOME
        else -> null
    }
    if (type == null && !query) return Extraction.Unknown

    // The name is the first run of words that are not part of the amount, the time or the action.
    val person = words.dropWhile(::isNotName).takeWhile { !isNotName(it) }.joinToString(" ")
        .ifEmpty { null }?.let { cleanPerson(it, said) }
    if (query) return Extraction.QueryBalance(person)
    val amount = BanglaAmountParser.parse(transcript).singleOrNull()
    return Extraction.Add(type, person.takeIf { type!!.needsPerson }, amount)
}

private val notNames = listOf(
    "আজ", "আজকে", "আজকের", "আগের", "গতকাল", "কাল", "এখন", "কাছ", "কাছে", "থেকে", "নামে", "কত", "মোট", "আমার", "আমি", "দোকানে",
    "নিল", "নিলো", "নীল", "দিল", "দিলো", "দিলাম", "নিলাম", "পেলাম", "করল", "করলো", "করেছে", "নিয়েছে", "দিয়েছে",
).map(::normalizeName).toSet()

private fun isNotName(word: String) = word in notNames || BanglaAmountParser.isAmountWord(word) ||
    word.startsWithAny("বাকি", "ধার", "শোধ", "পরিশোধ", "জমা", "ফেরত", "খরচ", "বিক্রি", "পাওনা", "হিসাব")

private fun String.startsWithAny(vararg stems: String) = stems.any { startsWith(normalizeName(it)) }

/** Removes the case ending from a name: করিম ভাইয়ের becomes করিম ভাই. Null if it is only ভাই. */
private fun cleanPerson(person: String, said: String): String? {
    // The name before it was not heard.
    if (person.split(' ').all { word -> honorifics.any { word.startsWith(it) } }) return null
    val last = person.substringAfterLast(' ')
    // Also ভাইজের, as speech recognition sometimes writes it.
    honorifics.find { last != it && last.startsWith(it) }?.let { return person.dropLast(last.length - it.length) }
    if (last.length > 4 && last.endsWith("কে")) return person.dropLast(2)
    // Names such as তাহের end like this too, so the next word must call for a genitive.
    val next = said.substringAfter(person, "").trim().substringBefore(' ')
    val genitive = next in setOf("কাছ", "কাছে", "নামে", "খাতায়", "হিসাব") || (next == "বাকি" && "কত" in said.split(' '))
    return if (genitive && last.length > 4 && last.endsWith("ের")) person.dropLast(2) else person
}
