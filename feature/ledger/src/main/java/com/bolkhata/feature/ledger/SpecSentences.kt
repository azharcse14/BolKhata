package com.bolkhata.feature.ledger

import com.bolkhata.feature.ledger.Extraction.Add
import com.bolkhata.feature.ledger.Extraction.QueryBalance
import com.bolkhata.feature.ledger.Extraction.Unknown

/** The acceptance sentences of SPEC.md, for the unit tests and for the debug screen that tries them on a real model. */
val SPEC_SENTENCES: List<Pair<String, Extraction>> = listOf(
    "করিম ভাই ৫০০ টাকা বাকি নিল" to Add(EntryType.CREDIT_GIVEN, "করিম ভাই", 50_000),
    "রহিম আড়াই শো টাকা শোধ করল" to Add(EntryType.PAYMENT_RECEIVED, "রহিম", 25_000),
    "রিকশা ভাড়া ৬০ টাকা খরচ" to Add(EntryType.EXPENSE, null, 6_000),
    "আজ দেড় হাজার টাকার বিক্রি" to Add(EntryType.INCOME, null, 150_000),
    "করিম ভাইয়ের বাকি কত" to QueryBalance("করিম ভাই"),
    "আজকে অনেক গরম" to Unknown,
)
