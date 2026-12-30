// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica

import it.ortix.musica.sync.Catalogue
import org.junit.Assert.*
import org.junit.Test

class CatalogueTest {
    private val music = "/storage/emulated/0/Music"

    @Test fun `aggiungere una cartella non nasconde le altre`() {
        assertFalse(Catalogue.plan("/storage/emulated/0/Altro", emptyList(), emptyList()).include)
        assertTrue(Catalogue.plan("/storage/emulated/0/Altro", listOf(music), emptyList()).include)
        assertFalse(Catalogue.plan("$music/Rock", listOf(music), emptyList()).include)
        assertTrue(Catalogue.plan("${music}2", listOf(music), emptyList()).include)
    }

    @Test fun `una cartella nascosta torna visibile, quella superiore si segnala e basta`() {
        val own = Catalogue.plan(music, emptyList(), listOf(music))
        assertTrue(own.unhide)
        assertNull(own.hiddenBy)
        val parent = Catalogue.plan("$music/Rock", emptyList(), listOf(music))
        assertFalse(parent.unhide)
        assertEquals(music, parent.hiddenBy)
    }

    @Test fun `dalla scelta di Android al percorso`() {
        val primary = "/storage/emulated/0"
        assertEquals("$primary/Altra musica/Live", Catalogue.path("primary:Altra musica/Live", primary))
        assertEquals("/storage/12AB-34CD/Musica", Catalogue.path("12AB-34CD:Musica", primary))
        assertEquals("$primary/Documents/Brani", Catalogue.path("home:Brani", primary))
        assertNull(Catalogue.path("msf123", primary))
    }
}
