// Da Ortix File (ArchivioConferme). GPL-3.0-or-later.
package it.ortix.musica.sync

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.ConcurrentHashMap

/**
 * Le conferme sul telefono: percorsi e nomi dei dispositivi, mai la chiave. Si leggono una volta e poi stanno in memoria.
 * Perderle è innocuo: tornano al controllo seguente. Per questo il file è fuori dal backup di Android.
 */
class Archive(context: Context) : SQLiteOpenHelper(context, "ortix_conferme.db", null, 1), Confirmations {
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        "CREATE TABLE conferme (file TEXT NOT NULL, dispositivo TEXT NOT NULL, nome TEXT NOT NULL, versione TEXT NOT NULL, quando INTEGER NOT NULL, PRIMARY KEY (file, dispositivo)) WITHOUT ROWID"
    )
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { db.execSQL("DROP TABLE IF EXISTS conferme"); onCreate(db) }

    private val memory by lazy {
        val m = ConcurrentHashMap<String, Map<String, Confirmations.Saved>>()
        runCatching {
            readableDatabase.rawQuery("SELECT file, dispositivo, nome, versione, quando FROM conferme", null).use { c ->
                while (c.moveToNext()) put(m, c.getString(0), Confirmations.Saved(c.getString(1), c.getString(2), Confirmation(c.getString(3), c.getLong(4))))
            }
        }
        m
    }
    private val written = ConcurrentHashMap<String, Long>()

    private fun put(m: ConcurrentHashMap<String, Map<String, Confirmations.Saved>>, path: String, s: Confirmations.Saved) =
        m.merge(path, mapOf(s.device to s)) { a, b -> a + b }

    override fun of(path: String) = memory[path]?.values?.toList().orEmpty()

    override fun save(path: String, device: String, name: String, version: String, at: Long) {
        val old = memory[path]?.get(device)
        put(memory, path, Confirmations.Saved(device, name, Confirmation(version, at)))
        // Su disco l'ora può restare indietro di qualche minuto: riscrivere migliaia di righe a ogni controllo non serve.
        val last = written["$path|$device"] ?: old?.confirmation?.at ?: 0
        if (old?.confirmation?.version == version && at - last < 10 * 60_000) return
        written["$path|$device"] = at
        runCatching { writableDatabase.execSQL("INSERT OR REPLACE INTO conferme VALUES (?, ?, ?, ?, ?)", arrayOf<Any>(path, device, name, version, at)) }
    }

    override fun forget(path: String, device: String) {
        memory.computeIfPresent(path) { _, m -> (m - device).ifEmpty { null } }
        runCatching { writableDatabase.delete("conferme", "file = ? AND dispositivo = ?", arrayOf(path, device)) }
    }

    override fun clear() {
        memory.clear(); written.clear()
        runCatching { writableDatabase.delete("conferme", null, null) }
    }
}
