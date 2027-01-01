package com.bolkhata.feature.ledger

import java.text.Normalizer

/**
 * Finds the money amounts in a Bangla sentence, in paisa. Understands Bengali and Latin digits, number words,
 * শো/হাজার/লাখ/কোটি and the fractions দেড়, আড়াই, সাড়ে, পৌনে and সোয়া.
 */
object BanglaAmountParser {
    private const val CRORE = 10_000_000L

    private val numbers: Map<String, Long> = """
        শূন্য|এক|দুই|তিন|চার|পাঁচ|ছয়|সাত|আট|নয়|
        দশ|এগারো,এগার|বারো|তেরো,তের|চৌদ্দ,চোদ্দ|পনেরো,পনের|ষোল,ষোলো|সতেরো,সতের|আঠারো,আঠার|উনিশ|
        বিশ,কুড়ি|একুশ|বাইশ|তেইশ|চব্বিশ|পঁচিশ|ছাব্বিশ|সাতাশ|আটাশ,আঠাশ|উনত্রিশ|
        ত্রিশ,তিরিশ|একত্রিশ|বত্রিশ|তেত্রিশ|চৌত্রিশ|পঁয়ত্রিশ|ছত্রিশ|সাঁইত্রিশ|আটত্রিশ|উনচল্লিশ|
        চল্লিশ|একচল্লিশ|বিয়াল্লিশ|তেতাল্লিশ|চুয়াল্লিশ|পঁয়তাল্লিশ|ছেচল্লিশ|সাতচল্লিশ|আটচল্লিশ|উনপঞ্চাশ|
        পঞ্চাশ|একান্ন|বায়ান্ন,বাহান্ন|তিপ্পান্ন|চুয়ান্ন|পঞ্চান্ন|ছাপ্পান্ন|সাতান্ন|আটান্ন|উনষাট|
        ষাট|একষট্টি|বাষট্টি|তেষট্টি|চৌষট্টি|পঁয়ষট্টি|ছেষট্টি|সাতষট্টি|আটষট্টি|উনসত্তর|
        সত্তর|একাত্তর|বাহাত্তর|তিয়াত্তর|চুয়াত্তর|পঁচাত্তর|ছিয়াত্তর|সাতাত্তর|আটাত্তর|উনআশি|
        আশি|একাশি|বিরাশি|তিরাশি|চুরাশি|পঁচাশি|ছিয়াশি|সাতাশি|আটাশি,অষ্টাশি|উননব্বই|
        নব্বই|একানব্বই|বিরানব্বই|তিরানব্বই|চুরানব্বই|পঁচানব্বই|ছিয়ানব্বই|সাতানব্বই|আটানব্বই|নিরানব্বই
    """.split('|').flatMapIndexed { n, names -> names.split(',').map { clean(it.trim()) to n * 100L } }.toMap() +
        mapOf(clean("দেড়") to 150L, clean("আড়াই") to 250L)

    /** Added to the number that follows: সাড়ে তিন is 3.5. */
    private val modifiers = mapOf(clean("সাড়ে") to 50L, clean("পৌনে") to -25L, clean("সোয়া") to 25L)

    private val scales = mapOf(
        "শ" to 100L, "শো" to 100L, "শত" to 100L, "হাজার" to 1_000L, "লাখ" to 100_000L, "লক্ষ" to 100_000L, "কোটি" to CRORE,
    )

    // A grouped or plain number, a word, a currency mark, or punctuation that ends an amount.
    private val token = Regex("""\d{1,3}(?:,\d{2,3})*,\d{3}(?!\d)(?:\.\d{1,2}(?!\d))?|\d+(?:\.\d{1,2}(?!\d))?|[\p{L}\p{M}]+|[^\s\d]""")

    /**
     * All amounts, in order. If any is marked as money (টাকা, ৳), only the marked ones are returned, so that the 2 in
     * "২ কেজি চাল ১২০ টাকা" is not taken for an amount.
     */
    // ponytail: পয়সা is not understood ("৫ টাকা ৫০ পয়সা" gives 5); write 5.50 instead.
    fun parse(text: String): List<Long> = try {
        val found = Scan().run(tokens(text))
        found.filter { it.money }.ifEmpty { found }.map { it.paisa }.filter { it > 0 }
    } catch (_: ArithmeticException) {
        emptyList() // larger than a Long
    }

    /** Whether [word] is part of an amount: a number, a scale, or the currency. */
    internal fun isAmountWord(word: String): Boolean = tokens(word).let { parts ->
        parts.isNotEmpty() && parts.all {
            it in numbers || it in scales || it in modifiers || it[0].isDigit() || it == "৳" || it.startsWith("টাকা")
        }
    }

    private fun tokens(text: String): List<String> =
        token.findAll(clean(text).replace("টাকা", " টাকা").replace(Regex("['’‘]"), ""))
            .flatMap { split(it.value) }.toList()

    /** Separates joined words: পাঁচশো is পাঁচ + শো. */
    private fun split(word: String): List<String> {
        if (word in numbers || word in scales) return listOf(word)
        for (scale in scales.keys) {
            val head = word.removeSuffix(scale)
            if (head != word && (head in numbers || head in modifiers)) return listOf(head, scale)
        }
        return listOf(word)
    }

    /** Latin digits, NFC, and without the spelling differences (ঁ, ঊ) that speech recognition is unsure about. */
    private fun clean(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
        .map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")
        .replace("ঁ", "").replace('ঊ', 'উ')

    private class Amount(val paisa: Long, val money: Boolean)

    private class Scan {
        private val found = mutableListOf<Amount>()
        private var total: Long? = null // finished part: এক হাজার
        private var lastScale = Long.MAX_VALUE
        private var number: Long? = null // still waiting for its scale: পাঁচ
        private var modifier: Long? = null
        private var takaSign = false

        fun run(tokens: List<String>): List<Amount> {
            for (t in tokens) {
                val value = numbers[t] ?: digits(t)
                val scale = scales[t]
                when {
                    value != null -> number(value)
                    t in modifiers -> { if (number != null) end(); modifier = modifiers[t] }
                    scale != null -> scale(scale)
                    t.startsWith("টাকা") -> end(money = true)
                    t == "৳" -> { end(); takaSign = true }
                    else -> end()
                }
            }
            end()
            return found
        }

        private fun number(value: Long) {
            val pending = modifier
            if (number != null || (total != null && value >= lastScale * 100)) end()
            number = value + (pending ?: 0)
            modifier = null
        }

        private fun scale(scale: Long) {
            val multiplier = number ?: modifier?.let { 100 + it }
            when {
                multiplier == null && total == null -> total = scale * 100
                scale < lastScale -> total = Math.addExact(total ?: 0, Math.multiplyExact(multiplier ?: 100, scale))
                // পাঁচ শো পঞ্চাশ কোটি: the larger scale applies to everything before it.
                scale > lastScale && (multiplier == null || lastScale == 100L) ->
                    total = Math.multiplyExact(Math.addExact(total ?: 0, multiplier ?: 0), scale)
                // দুই হাজার তিন লাখ, এক শো পাঁচ শো: two amounts.
                else -> {
                    number = null
                    end()
                    total = Math.multiplyExact(multiplier ?: 100, scale)
                }
            }
            lastScale = scale
            number = null
            modifier = null
        }

        private fun end(money: Boolean = false) {
            if (total != null || number != null) {
                found += Amount(Math.addExact(total ?: 0, number ?: 0), money || takaSign)
                takaSign = false
            }
            total = null
            number = null
            modifier = null
            lastScale = Long.MAX_VALUE
        }

        /** Paisa. Ten digits or more is a phone number, not an amount. */
        private fun digits(t: String): Long? {
            if (!t[0].isDigit()) return null
            val (whole, fraction) = (t.replace(",", "") + ".").split('.')
            if (whole.length > 9) return null
            return whole.toLong() * 100 + fraction.padEnd(2, '0').toLong()
        }
    }
}
