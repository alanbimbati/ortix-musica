/*
 * Copyright (c) 2024 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.util.m3u

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.mardous.booming.R
import com.mardous.booming.data.local.room.PlaylistWithSongs
import com.mardous.booming.data.mapper.toSongs
import com.mardous.booming.extensions.hasQ
import com.mardous.booming.extensions.showToast
import it.ortix.musica.playlist.PlaylistEntry
import it.ortix.musica.playlist.PlaylistPlace
import it.ortix.musica.playlist.RelativePlaylist
import it.ortix.musica.sync.MusicFolders
import it.ortix.musica.sync.Syncthing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Ortix Musica: percorsi relativi, dentro la cartella di Syncthing dei brani quando si può. */
object M3UWriter {

    suspend fun export(context: Context, playlist: PlaylistWithSongs) {
        val place = withContext(Dispatchers.IO) { runCatching { write(context, playlist) }.getOrNull() }
        val message = if (place == null) context.getString(R.string.failed_to_save_playlist) else {
            val outside = playlist.songs.any { MusicFolders.volume(it.data) != place.volume }
            val text = when {
                outside -> R.string.playlist_saved_other_volume
                place.synced -> R.string.playlist_saved_synced
                else -> R.string.playlist_saved_in
            }
            context.getString(text, place.relativeFolder)
        }
        context.showToast(message, android.widget.Toast.LENGTH_LONG)
    }

    suspend fun export(context: Context, playlists: List<PlaylistWithSongs>) {
        var exported = 0
        var failed = 0

        withContext(Dispatchers.IO) {
            for (playlist in playlists) {
                if (runCatching { write(context, playlist) }.getOrNull() != null) exported++ else failed++
            }
        }

        val message = if (failed == 0) {
            context.getString(R.string.saved_x_playlists, exported)
        } else {
            context.getString(R.string.saved_x_playlists_failed_to_save_x, exported, failed)
        }
        context.showToast(message)
    }

    private fun entries(playlist: PlaylistWithSongs) = playlist.songs.sortedBy { it.songPrimaryKey }.toSongs()
        .map { PlaylistEntry(Syncthing.normal(it.data), it.artistName, it.title, it.duration) }

    /** Dove è stata scritta, oppure null se la playlist è vuota o Android ha rifiutato. */
    private fun write(context: Context, playlist: PlaylistWithSongs): PlaylistPlace? {
        val entries = entries(playlist).ifEmpty { return null }
        val volume = Syncthing.normal(Environment.getExternalStorageDirectory().path)
        val roots = entries.mapNotNull { MusicFolders.syncRoot(it.path.substringBeforeLast('/')) }.distinct()
        val place = RelativePlaylist.place(entries.map { it.path }, roots, volume)
        val name = RelativePlaylist.fileName(playlist.playlistEntity.playlistName)
        val text = RelativePlaylist.text(place, entries).toByteArray()
        if (!hasQ()) {
            val dir = File(place.folder)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cartella non creata")
            // Qui non si sa chi ha creato un file: se il nome è già usato se ne sceglie un altro, senza sovrascrivere.
            val base = name.removeSuffix(".m3u")
            val file = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) name else "$base ($it).m3u") }.first { it.createNewFile() }
            file.writeBytes(text)
            return place
        }
        val table = MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val resolver = context.contentResolver
        // Si riscrive solo un file fatto da questa app; con uno altrui Android ne crea un altro con il numero.
        val mine = resolver.query(
            table, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?",
            arrayOf(name, place.relativeFolder + "/", context.packageName), null
        )?.use { if (it.moveToFirst()) ContentUris.withAppendedId(table, it.getLong(0)) else null }
        val uri = mine ?: resolver.insert(table, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, place.relativeFolder)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-mpegurl")
        }) ?: return null
        try {
            (resolver.openOutputStream(uri, "wt") ?: throw IOException("File non aperto")).use { it.write(text) }
        } catch (e: Exception) {
            if (mine == null) resolver.delete(uri, null, null)
            throw e
        }
        return place
    }

    /** Per il backup: percorsi assoluti, perché il file non sta accanto alla musica. */
    @Throws(IOException::class)
    fun writeToDirectory(dir: File, playlist: PlaylistWithSongs): File {
        val file = File(dir, RelativePlaylist.fileName(playlist.playlistEntity.playlistName))
        val entries = entries(playlist)
        if (entries.isNotEmpty() && file.createNewFile()) {
            file.writeText(RelativePlaylist.text(PlaylistPlace("/-", "/-", false), entries))
        }
        return file
    }
}
