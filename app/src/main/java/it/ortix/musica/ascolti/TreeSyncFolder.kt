// Da Ortix Scrobbler, GPL-3.0-or-later: ortix/OrtixPlatform.android.kt, commit a3d2e972.
// Modificato: senza il riconoscimento di .stfolder, con una sottocartella facoltativa.
package it.ortix.musica.ascolti

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/** Una cartella data dal selettore di Android o da Ortix. [sub] è una sottocartella, creata se manca, salvo con [readOnly]. */
class TreeSyncFolder(private val resolver: ContentResolver, private val tree: Uri, private val sub: String? = null, private val readOnly: Boolean = false) : SyncFolder {
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    private var dirId: String? = null
    private val ids = mutableMapOf<String, String>()

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private data class Child(val id: String, val name: String, val size: Long, val modified: Long, val dir: Boolean)

    private fun children(parentId: String): List<Child> {
        val cursor = try {
            // Certi provider rispondono con una lista vuota quando la cartella non c'è più.
            resolver.query(uri(parentId), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { if (!it.moveToFirst()) throw IOException("La cartella non c'è più") } ?: throw IOException("La cartella non c'è più")
            resolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId),
                arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_MIME_TYPE),
                null, null, null
            ) ?: throw IOException("La cartella non si può elencare")
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            // SecurityException se revocata, IllegalArgumentException se eliminata
            throw IOException("La cartella non è accessibile", e)
        }
        return cursor.use {
            buildList {
                while (it.moveToNext()) add(Child(it.getString(0), it.getString(1) ?: continue, it.getLong(2), it.getLong(3), it.getString(4) == Document.MIME_TYPE_DIR))
            }
        }
    }

    private fun dir(): String {
        dirId?.let { return it }
        val name = sub ?: return rootId
        val found = children(rootId).firstOrNull { it.dir && it.name == name }?.id
            ?: (if (readOnly) throw IOException("La cartella $name non c'è") else null)
            ?: DocumentsContract.createDocument(resolver, uri(rootId), Document.MIME_TYPE_DIR, name)
                ?.let { DocumentsContract.getDocumentId(it) }
            ?: throw IOException("Non riesco a creare la cartella $name")
        return found.also { dirId = it }
    }

    override fun list(): List<FolderFile> {
        val children = try {
            children(dir())
        } catch (e: Exception) {
            dirId = null
            throw if (e is IOException) e else IOException("La cartella non è accessibile", e)
        }
        ids.clear()
        return children.filterNot { it.dir }.map {
            ids[it.name] = it.id
            FolderFile(it.name, it.size, it.modified)
        }
    }

    private fun find(name: String): Uri? {
        if (ids.isEmpty()) list()
        return ids[name]?.let(::uri)
    }

    private fun require(name: String) = find(name) ?: throw IOException("$name non c'è")

    override fun read(name: String): ByteArray =
        resolver.openInputStream(require(name))?.use { it.readBytes() } ?: throw IOException("Non apro $name")

    override fun lastByte(name: String): Byte? =
        resolver.openFileDescriptor(require(name), "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use {
                if (pfd.statSize <= 0) return null
                it.channel.position(pfd.statSize - 1)
                it.read().toByte()
            }
        } ?: throw IOException("Non apro $name")

    override fun append(name: String, bytes: ByteArray) {
        val target = find(name) ?: create(name)
        resolver.openFileDescriptor(target, "wa")?.use { pfd ->
            FileOutputStream(pfd.fileDescriptor).use {
                it.write(bytes)
                it.fd.sync()
            }
        } ?: throw IOException("Non riesco a scrivere $name")
    }

    private fun create(name: String): Uri {
        // con un tipo noto il provider potrebbe cambiare l'estensione
        val created = DocumentsContract.createDocument(resolver, uri(dir()), "application/octet-stream", name)
            ?: throw IOException("Non riesco a creare $name")
        val actual = resolver.query(created, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (actual != null && actual != name) {
            // comparso nel frattempo, o il provider fa di testa sua: era vuoto e nostro
            DocumentsContract.deleteDocument(resolver, created)
            throw IOException("Non riesco a creare $name")
        }
        ids[name] = DocumentsContract.getDocumentId(created)
        return created
    }
}
