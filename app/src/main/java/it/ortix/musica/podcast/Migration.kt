// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import de.danoeh.antennapod.storage.database.PodDBAdapter
import java.io.File
import java.io.InputStream

/** Migrazione dal file che AntennaPod esporta: è il suo database, che il suo codice sa aggiornare. */
object Migration {
    class NotAntennaPod : Exception()
    class TooNew : Exception()

    /** Controlla il file senza toccare i podcast. Restituisce il file pronto e quante iscrizioni ha. */
    fun check(input: InputStream): Pair<File, Int> {
        val temp = File(Podcasts.context.getDatabasePath(PodDBAdapter.DATABASE_NAME).parentFile, "Antennapod.db.import")
        temp.parentFile?.mkdirs()
        temp.outputStream().use { input.copyTo(it) }
        return try {
            SQLiteDatabase.openDatabase(temp.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                if (db.version > PodDBAdapter.VERSION) throw TooNew()
                val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }
                if (db.version == 0 || !tables.containsAll(listOf("Feeds", "FeedItems", "FeedMedia", "Queue"))) {
                    throw NotAntennaPod()
                }
                // L'audio di AntennaPod non è nel file: gli episodi risultano da scaricare.
                db.execSQL("UPDATE FeedMedia SET file_url=NULL, downloaded=0")
                val feeds = db.rawQuery("SELECT COUNT(*) FROM Feeds", null).use { it.moveToFirst(); it.getInt(0) }
                temp to feeds
            }
        } catch (e: SQLiteException) {
            temp.delete()
            throw NotAntennaPod()
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    /**
     * Sostituisce il database dei podcast. Il collegamento aperto non vale più: subito dopo
     * l'app va riavviata. La libreria musicale è un altro database e non si tocca.
     */
    fun replace(checked: File) {
        val current = Podcasts.context.getDatabasePath(PodDBAdapter.DATABASE_NAME)
        listOf("", "-wal", "-shm", "-journal").forEach { File(current.path + it).delete() }
        check(checked.renameTo(current))
        Sync.forgetBase()
    }
}
