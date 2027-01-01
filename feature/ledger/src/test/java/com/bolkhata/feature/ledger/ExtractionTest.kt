package com.bolkhata.feature.ledger

import com.bolkhata.feature.ledger.EntryType.CREDIT_GIVEN
import com.bolkhata.feature.ledger.EntryType.EXPENSE
import com.bolkhata.feature.ledger.EntryType.INCOME
import com.bolkhata.feature.ledger.EntryType.PAYMENT_RECEIVED
import com.bolkhata.feature.ledger.Extraction.Add
import com.bolkhata.feature.ledger.Extraction.QueryBalance
import com.bolkhata.feature.ledger.Extraction.Unknown
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtractionTest {
    private fun rules(text: String, expected: Extraction) = assertEquals(text, expected, extractByRules(text))

    @Test fun rulesOnTheSpecSentences() {
        for ((sentence, expected) in SPEC_SENTENCES) rules(sentence, expected)
    }

    @Test fun rulesOnSpeechRecognitionSpellings() {
        rules("করিম ভাই পাঁচশ টাকা বাকি নীল", Add(CREDIT_GIVEN, "করিম ভাই", 50_000))
        rules("রহিম আড়াইশো টাকা শোধ করল।", Add(PAYMENT_RECEIVED, "রহিম", 25_000))
        rules("আজ দেড় হাজার টাকা আর বিক্রি", Add(INCOME, null, 150_000))
        rules("করিম ভাইজের বাকি কত", QueryBalance("করিম ভাই"))
    }

    @Test fun rulesOnOtherWordOrders() {
        rules("৫০০ টাকা করিম ভাই বাকি নিল", Add(CREDIT_GIVEN, "করিম ভাই", 50_000))
        rules("করিমের কাছ থেকে ৩০০ টাকা জমা পেলাম", Add(PAYMENT_RECEIVED, "করিম", 30_000))
        rules("করিমকে ৩০০ টাকা বাকি দিলাম", Add(CREDIT_GIVEN, "করিম", 30_000))
        rules("তাহের ২০০ টাকা বাকি নিল", Add(CREDIT_GIVEN, "তাহের", 20_000))
        rules("রহিম বাকি শোধ করল ৪০০ টাকা", Add(PAYMENT_RECEIVED, "রহিম", 40_000))
        rules("বাকি নিল ৪০০ টাকা", Add(CREDIT_GIVEN, null, 40_000))
        rules("ভাই পাঁচশ টাকা বাকি নীল", Add(CREDIT_GIVEN, null, 50_000))
        rules("ভাইয়ের বাকি কত", QueryBalance(null))
        rules("করিম ভাই বাকি নিল", Add(CREDIT_GIVEN, "করিম ভাই", null))
    }

    @Test fun rulesOnOtherWords() {
        rules("করিমের কাছ থেকে ৩০০ টাকা পেলাম", Add(PAYMENT_RECEIVED, "করিম", 30_000))
        rules("করিম ২০০ টাকা ফেরত দিয়েছে", Add(PAYMENT_RECEIVED, "করিম", 20_000))
        rules("মিনা আপা আগের বাকি থেকে চারশো টাকা দিল", Add(PAYMENT_RECEIVED, "মিনা আপা", 40_000))
        rules("করিমকে এক হাজার টাকা ধার দিলাম", Add(CREDIT_GIVEN, "করিম", 100_000))
        rules("করিমের কাছ থেকে এক হাজার টাকা ধার নিলাম", Unknown)
        rules("বিদ্যুৎ বিল দিলাম আটশো টাকা", Add(EXPENSE, null, 80_000))
        rules("রহিমের কাছে কত টাকা পাব", QueryBalance("রহিম"))
    }

    private val said = "করিম ভাই ৫০০ টাকার চাল বাকি নিল, ২০০ টাকা জমা দিল"

    private fun answer(person: String = "\"করিম ভাই\"", amount: String = "500", note: String = "\"চাল\"") =
        """{"intent":"add","type":"CREDIT_GIVEN","person":$person,"amount":$amount,"note":$note}"""

    @Test fun acceptsASupportedAnswer() {
        val expected = Add(CREDIT_GIVEN, "করিম ভাই", 50_000, "চাল")
        assertEquals(expected, parseAnswer(answer(), said))
        assertEquals(expected, parseAnswer("```json\n${answer(amount = "500.0")}\n``` }", said))
        assertEquals(expected, parseAnswer(answer(amount = "\"500\""), said))
    }

    @Test fun leavesOutWhatWasNotSaid() {
        assertEquals(Add(CREDIT_GIVEN, null, 50_000), parseAnswer(answer(person = "\"রহিম\"", note = "\"ডাল\""), said))
        assertEquals(Add(CREDIT_GIVEN, "করিম ভাই", null, "চাল"), parseAnswer(answer(amount = "700"), said))
        assertEquals(Add(CREDIT_GIVEN, "করিম ভাই", null, "চাল"), parseAnswer(answer(amount = "null"), said))
        val expense = """{"intent":"add","type":"EXPENSE","person":"রিকশা","amount":60,"note":null}"""
        assertEquals(Add(null, "রিকশা", 6_000), parseAnswer(expense, "রিকশা ভাড়া ৬০ টাকা খরচ"))
        assertEquals(Add(CREDIT_GIVEN, "করিম ভাই", 50_000), parseAnswer(answer(note = "\"টাকা\""), "করিম ভাই ৫০০ টাকা বাকি নিল"))
        val type = """{"intent":"add","type":"LOAN","person":null,"amount":60}"""
        assertEquals(Add(null, null, 6_000), parseAnswer(type, "৬০ টাকা"))
    }

    @Test fun rejectsBrokenAnswers() {
        for (bad in listOf("", "আমি জানি না", "{\"intent\":\"add\"", "{intent}", "{\"intent\":\"delete\"}", "{}")) {
            assertNull(bad, parseAnswer(bad, said))
        }
    }

    @Test fun findsTheFirstObject() {
        assertEquals("""{"a":"}","b":{"c":"\"}"}}""", firstJsonObject("""ok {"a":"}","b":{"c":"\"}"}} {"d":1}"""))
    }

    @Test fun asksTheModelOnlyWhenTheRulesFail() = runBlocking {
        for ((sentence, expected) in SPEC_SENTENCES) {
            if (expected != Unknown) assertEquals(expected, extract(sentence) { error("not needed") })
        }
        val sentence = "জামাল পরে দেবে বলে ৪০০ টাকার তেল নিল"
        val found = extract(sentence) { question ->
            assertEquals(normalizeName("$sentence [400]"), question)
            """{"intent":"add","type":"CREDIT_GIVEN","person":"জামাল","amount":400,"note":"তেল"}"""
        }
        assertEquals(Add(CREDIT_GIVEN, "জামাল", 40_000, "তেল"), found)
    }

    @Test fun retriesOnceThenUsesRules() = runBlocking {
        val sentence = "বাকি নিল ৪০০ টাকা"
        val byRules = Add(CREDIT_GIVEN, null, 40_000)
        var calls = 0
        assertEquals(byRules, extract(sentence) { calls++; "nonsense" })
        assertEquals(2, calls)
        assertEquals(byRules, extract(sentence) { null })
    }

    @Test fun acceptsTheTypeAsTheIntent() {
        val answer = """{"intent":"EXPENSE","person":null,"amount":100,"note":null}"""
        assertEquals(Add(EXPENSE, null, 10_000), parseAnswer(answer, "মোবাইল রিচার্জ করলাম ১০০ টাকা"))
    }

    @Test fun cutsExtraWordsFromTheName() {
        val answer = """{"intent":"add","type":"PAYMENT_RECEIVED","person":"রহিম আড়াই","amount":250,"note":null}"""
        assertEquals(Add(PAYMENT_RECEIVED, "রহিম", 25_000), parseAnswer(answer, "রহিম আড়াই শো টাকা শোধ করল"))
    }
}
