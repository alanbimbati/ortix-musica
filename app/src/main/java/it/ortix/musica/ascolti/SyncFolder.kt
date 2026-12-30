// Da Ortix Scrobbler, GPL-3.0-or-later: ortix/SyncFolder.kt e OrtixPlatform.android.kt, commit a3d2e972.
// Modificato: senza il riconoscimento di .stfolder, con una sottocartella facoltativa.
package it.ortix.musica.ascolti

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

data class FolderFile(val name: String, val size: Long, val modified: Long)

/** La cartella che Syncthing (o altro) tiene uguale. Le chiamate bloccano e possono lanciare [IOException]. */
interface SyncFolder {
    /** Lancia se la cartella non c'è più o il permesso è revocato: non torna mai una lista vuota per questo. */
    fun list(): List<FolderFile>
    fun read(name: String): ByteArray
    fun lastByte(name: String): Byte?

    /** Crea il file se manca. */
    fun append(name: String, bytes: ByteArray)
}

/** Con [create] la cartella si crea dentro la sua superiore, che deve esistere. */
class FileSyncFolder(private val dir: File, private val create: Boolean = false) : SyncFolder {
    override fun list(): List<FolderFile> {
        if (create && dir.parentFile?.isDirectory == true) dir.mkdir()
        val files = dir.listFiles() ?: throw IOException("Non leggo ${dir.path}")
        return files.filter { it.isFile }.map { FolderFile(it.name, it.length(), it.lastModified()) }
    }

    override fun read(name: String) = File(dir, name).readBytes()

    override fun lastByte(name: String): Byte? = RandomAccessFile(File(dir, name), "r").use {
        if (it.length() == 0L) return null
        it.seek(it.length() - 1)
        it.readByte()
    }

    override fun append(name: String, bytes: ByteArray) {
        if (!dir.isDirectory) throw IOException("${dir.path} non è una cartella")
        FileOutputStream(File(dir, name), true).use {
            it.write(bytes)
            it.fd.sync()
        }
    }
}
