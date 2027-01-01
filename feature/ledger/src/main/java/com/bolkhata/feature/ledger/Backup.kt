package com.bolkhata.feature.ledger

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private class Backup(val app: String, val version: Int, val entries: List<BackupEntry>)

@Serializable
private data class BackupEntry(
    val type: EntryType,
    val person: String? = null,
    val amountPaisa: Long,
    val note: String = "",
    val transcript: String = "",
    val createdAt: Long,
)

private const val APP = "BolKhata"
private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

private fun EntryRow.toBackup() =
    BackupEntry(entry.type, personName, entry.amountPaisa, entry.note, entry.transcript, entry.createdAt)

/** Every entry that is not deleted, as JSON. */
suspend fun LedgerDao.export(): String = json.encodeToString(Backup(APP, 1, all().map { it.toBackup() }))

/**
 * Adds the entries of an [export] that are not here yet, and returns how many. Nothing here is changed or removed, so
 * the same file can be imported twice. Adds nothing and throws [IllegalArgumentException] if anything in it is wrong.
 */
suspend fun LedgerDao.import(text: String): Int {
    val backup = json.decodeFromString<Backup>(text) // SerializationException is an IllegalArgumentException
    require(backup.app == APP && backup.version == 1) { "not a BolKhata file of version 1" }
    val here = all().map { it.toBackup() }.toSet()
    val new = backup.entries.map {
        it.copy(person = it.person?.let(::normalizeName)?.ifEmpty { null }, note = it.note.trim())
    }.filter { it !in here }
    require(new.all { it.createdAt >= 0 }) { "wrong time" }
    addAll(new.map { entry -> { add(entry.type, entry.person, entry.amountPaisa, entry.note, entry.createdAt, entry.transcript) } })
    return new.size
}
