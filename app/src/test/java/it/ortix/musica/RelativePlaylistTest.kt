// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import it.ortix.musica.playlist.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RelativePlaylistTest {
    private val v = "/storage/emulated/0"
    private fun entry(p: String, ms: Long = 61_400) = PlaylistEntry(p, "Artista", "Titolo", ms)

    @Test fun `va dentro la cartella di Syncthing che contiene tutti i brani`() {
        val songs = listOf("$v/Music/Sync/Rock/a.mp3", "$v/Music/Sync/b.mp3")
        assertEquals(PlaylistPlace(v, "$v/Music/Sync/Playlists", true), RelativePlaylist.place(songs, listOf("$v/Music/Sync"), v))
        assertEquals("$v/Music/Playlists", RelativePlaylist.place(songs + "$v/Music/c.mp3", listOf("$v/Music/Sync"), v).folder)
        assertFalse(RelativePlaylist.place(songs + "$v/Music/c.mp3", listOf("$v/Music/Sync"), v).synced)
        assertTrue("memoria intera sincronizzata", RelativePlaylist.place(songs, listOf(v), v).synced)
        assertEquals("nome simile", "$v/Music/Playlists", RelativePlaylist.place(listOf("$v/Music/Sync2/a.mp3"), listOf("$v/Music/Sync"), v).folder)
        assertEquals("Music/Playlists", RelativePlaylist.place(emptyList(), emptyList(), v).relativeFolder)
    }

    @Test fun `percorsi relativi`() {
        assertEquals("../Rock/a.mp3", RelativePlaylist.relative("$v/Music/Playlists", "$v/Music/Rock/a.mp3", v))
        assertEquals("../../Download/a.mp3", RelativePlaylist.relative("$v/Music/Playlists", "$v/Download/a.mp3", v))
        assertEquals("a.mp3", RelativePlaylist.relative("$v/Music/Playlists", "$v/Music/Playlists/a.mp3", v))
        assertEquals("/storage/1A2B-3C4D/a.mp3", RelativePlaylist.relative("$v/Music/Playlists", "/storage/1A2B-3C4D/a.mp3", v))
    }

    @Test fun `la playlist funziona ancora dopo aver spostato tutta la cartella`() {
        val one = Files.createTempDirectory("uno").toFile(); val root = File(one, "Music/Sync")
        val songs = listOf("Rock/però è così.mp3", "#1 hit.mp3", "a & b/c.mp3").map { File(root, it).apply { parentFile!!.mkdirs(); writeText(name) } }
        val place = RelativePlaylist.place(songs.map { it.path }, listOf(root.path), one.path)
        val name = RelativePlaylist.fileName("Mix: estate/2026")
        File(place.folder).mkdirs(); File(place.folder, name).writeText(RelativePlaylist.text(place, songs.map { entry(it.path) }))
        val two = File(Files.createTempDirectory("due").toFile(), "Altrove"); assertTrue(root.renameTo(two))
        val list = File(two, "Playlists/$name")
        val read = list.readLines().filterNot { it.startsWith("#") }.map { File(list.parentFile, it) }
        assertEquals(songs.map { it.name }, read.map { it.readText() })
        one.deleteRecursively(); two.parentFile!!.deleteRecursively()
    }

    @Test fun `testo e nomi`() {
        val place = PlaylistPlace(v, "$v/Music/Playlists", false)
        assertEquals("#EXTM3U\n#EXTINF:61,Artista - Titolo\n../a.mp3\n", RelativePlaylist.text(place, listOf(entry("$v/Music/a.mp3"))))
        assertTrue(RelativePlaylist.text(place, listOf(PlaylistEntry("$v/Music/a.mp3", "", "riga\nspezzata", 0))).contains("#EXTINF:-1,riga spezzata\n"))
        assertEquals("a_b_.m3u", RelativePlaylist.fileName("a/b?")); assertEquals("playlist.m3u", RelativePlaylist.fileName("..."))
    }
}
