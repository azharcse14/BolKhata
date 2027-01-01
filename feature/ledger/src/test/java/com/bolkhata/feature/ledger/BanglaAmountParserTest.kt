package com.bolkhata.feature.ledger

import org.junit.Assert.assertEquals
import org.junit.Test

class BanglaAmountParserTest {
    private fun check(text: String, vararg taka: Number) =
        assertEquals(text, taka.map { (it.toDouble() * 100).toLong() }, BanglaAmountParser.parse(text))

    @Test fun digits() {
        check("৫০০", 500)
        check("500 টাকা", 500)
        check("১,৫০০ টাকা", 1500)
        check("১,২৩,৪৫৬", 123456)
        check("৳৫০০.৫০", 500.5)
        check("৫০০টাকা", 500)
        check("৫ হাজার", 5000)
        check("৫হাজার", 5000)
        check("০")
    }

    @Test fun words() {
        check("পাঁচ শো", 500)
        check("পাঁচশো", 500)
        check("পাচশ টাকা", 500)
        check("একশত", 100)
        check("একশ'", 100)
        check("হাজার টাকা", 1000)
        check("নিরানব্বই", 99)
        check("ঊনপঞ্চাশ", 49)
        check("এক লাখ বিশ হাজার পাঁচ শো পঞ্চাশ টাকা", 120550)
        check("পাঁচ শো পঞ্চাশ কোটি", 5_500_000_000)
        check("দুই কোটি তিন লাখ", 20_300_000)
    }

    @Test fun fractions() {
        check("দেড় হাজার", 1500)
        check("আড়াই শো", 250)
        check("আড়াইশো", 250)
        check("সাড়ে তিন শো", 350)
        check("সাড়ে তিনশো", 350)
        check("পৌনে দুই শো", 175)
        check("সোয়া লাখ", 125000)
        check("এক হাজার সাড়ে তিন শো", 1350)
        check("সাড়ে পাঁচ টাকা", 5.5)
    }

    @Test fun composedAndDecomposedSpellings() {
        check("দে\u09DC হাজার", 1500)
        check("দে\u09A1\u09BC হাজার", 1500)
    }

    @Test fun severalAmounts() {
        check("৫০০ টাকা বাকি, ২০০ টাকা জমা", 500, 200)
        check("একশো, পঞ্চাশ", 100, 50)
        check("দুই হাজার তিন লাখ", 2000, 300000)
        check("একশো পাঁচশো", 100, 500)
    }

    @Test fun onlyMoneyWhenMarked() {
        check("২ কেজি চাল ১২০ টাকা", 120)
        check("২ কেজি চাল ১২০", 2, 120)
    }

    @Test fun notAmounts() {
        check("আজকে অনেক গরম")
        check("০১৭১২৩৪৫৬৭৮")
        check("৯৯৯৯৯৯৯৯৯ লাখ কোটি")
        check("")
    }

    @Test fun specSentences() {
        check("করিম ভাই ৫০০ টাকা বাকি নিল", 500)
        check("রহিম আড়াই শো টাকা শোধ করল", 250)
        check("রিকশা ভাড়া ৬০ টাকা খরচ", 60)
        check("আজ দেড় হাজার টাকার বিক্রি", 1500)
        check("করিম ভাইয়ের বাকি কত")
    }

    @Test fun numberWordsAreInTheRightPlace() {
        // The word list is positional: one missing word would shift everything after it.
        val names = "এক দশ উনিশ একুশ উনত্রিশ চল্লিশ উনপঞ্চাশ ষাট উনসত্তর আশি নব্বই".split(' ')
        val values = listOf(1, 10, 19, 21, 29, 40, 49, 60, 69, 80, 90)
        names.zip(values).forEach { (name, value) -> check("$name হাজার", value * 1000) }
    }
}
