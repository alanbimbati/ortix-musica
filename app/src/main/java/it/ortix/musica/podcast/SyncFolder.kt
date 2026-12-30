// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** La cartella Ortix vista dai podcast: percorsi brevi sotto `Podcast/`, scritture atomiche. */
interface SyncFolder {
    fun list(dir: String): List<String>
    /** Nullo se il file non c'è. */
    fun open(path: String): InputStream?
    fun write(path: String, content: (OutputStream) -> Unit)
    fun delete(path: String)

    fun read(path: String): String? = open(path)?.use { it.readBytes().decodeToString() }
    fun write(path: String, text: String) = write(path) { it.write(text.toByteArray()) }

    companion object {
        const val ROOT = "Podcast"
    }
}

/** Con accesso diretto ai file: si scrive accanto e si rinomina. */
class FileFolder(private val base: File) : SyncFolder {
    private fun file(path: String) = File(File(base, SyncFolder.ROOT), path)

    override fun list(dir: String): List<String> = file(dir).list()?.filterNot { it.startsWith(".") }.orEmpty()

    override fun open(path: String): InputStream? = file(path).takeIf { it.isFile }?.inputStream()

    override fun write(path: String, content: (OutputStream) -> Unit) {
        val target = file(path)
        target.parentFile?.mkdirs()
        // Il nome comincia per punto: non entra nella libreria e non si legge come stato.
        val temp = File(target.parentFile, ".${target.name}.tmp")
        try {
            temp.outputStream().use { out ->
                content(out)
                out.fd.sync()
            }
            if (!temp.renameTo(target)) throw IOException("rinomina non riuscita")
        } finally {
            temp.delete()
        }
    }

    override fun delete(path: String) {
        file(path).delete()
    }
}

/** Con una cartella scelta dal selettore di Android. */
class TreeFolder(private val context: Context, private val tree: Uri) : SyncFolder {
    private val resolver get() = context.contentResolver

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun children(id: String): Map<String, String> {
        val result = HashMap<String, String>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID), null, null, null
        )?.use { while (it.moveToNext()) result[it.getString(0)] = it.getString(1) }
            ?: throw IOException("cartella non leggibile")
        return result
    }

    private fun create(parent: String, name: String, mime: String): String =
        DocumentsContract.createDocument(resolver, uri(parent), mime, name)?.let { DocumentsContract.getDocumentId(it) }
            ?: throw IOException("cartella non scrivibile")

    /** La cartella `Podcast/...` indicata, creata se [make]. */
    private fun directory(dir: String, make: Boolean): String? {
        var id = DocumentsContract.getTreeDocumentId(tree)
        for (part in listOf(SyncFolder.ROOT) + dir.split('/').filter { it.isNotEmpty() }) {
            id = children(id)[part] ?: if (make) create(id, part, Document.MIME_TYPE_DIR) else return null
        }
        return id
    }

    private fun find(path: String): String? =
        directory(path.substringBeforeLast('/', ""), false)?.let { children(it)[path.substringAfterLast('/')] }

    override fun list(dir: String): List<String> =
        directory(dir, false)?.let { id -> children(id).keys.filterNot { it.startsWith(".") } }.orEmpty()

    override fun open(path: String): InputStream? = find(path)?.let { resolver.openInputStream(uri(it)) }

    override fun write(path: String, content: (OutputStream) -> Unit) {
        val parent = directory(path.substringBeforeLast('/', ""), true)!!
        val name = path.substringAfterLast('/')
        val temp = create(parent, ".$name.tmp", "application/octet-stream")
        try {
            resolver.openOutputStream(uri(temp), "w")?.use(content) ?: throw IOException("file non scrivibile")
            // Il selettore non sovrascrive rinominando: si toglie il vecchio e subito si rinomina il nuovo.
            // Nel mezzo manca il file, mai a metà; lo stato intero resta comunque anche nell'app.
            children(parent)[name]?.let { DocumentsContract.deleteDocument(resolver, uri(it)) }
            DocumentsContract.renameDocument(resolver, uri(temp), name) ?: throw IOException("rinomina non riuscita")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri(temp)) }
            throw e
        }
    }

    override fun delete(path: String) {
        find(path)?.let { DocumentsContract.deleteDocument(resolver, uri(it)) }
    }
}
