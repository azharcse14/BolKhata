package com.bolkhata.app

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.util.Locale

private val bangla: Locale = Locale.forLanguageTag("bn-BD")
private val dateFormat = DateTimeFormatter.ofPattern("d MMM, h:mm a", bangla).withDecimalStyle(DecimalStyle.of(bangla))

/** ৳১,২৩,৪৫৬ or ৳৫০০.৫০, with Bengali digits in every language. */
fun formatTaka(paisa: Long): String {
    val format = NumberFormat.getNumberInstance(bangla)
    format.minimumFractionDigits = if (paisa % 100 == 0L) 0 else 2
    return (if (paisa < 0) "-৳" else "৳") + format.format(BigDecimal.valueOf(paisa, 2).abs())
}

fun formatTime(millis: Long): String = dateFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
