// Ortix Musica, GPL-3.0-or-later. Solo cartelle inventate.
package it.ortix.musica

import it.ortix.musica.sync.OrtixFolder
import it.ortix.musica.sync.OrtixFolder.Offer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OrtixFolderTest {
    private val root = Files.createTempDirectory("ortix-cartella").toFile()
    private val default = File(root, "Ortix/Musica").path
    private val other = File(root, "Ortix/Musica di Telefono finto").path

    @After fun clean() { root.deleteRecursively() }

    private fun offer(assigned: String? = null, decided: Boolean = false, refused: Set<String> = emptySet()) =
        OrtixFolder.offer(assigned, decided, refused, root)

    private fun arrive(path: String = other, inside: String = "Ascolti") { File(path, inside).mkdirs() }

    @Test fun `a chi non ha mai scelto si propone la cartella predefinita, anche se non esiste`() {
        assertEquals(Offer(default, other = false, given = false), offer())
    }

    @Test fun `chi ha già scelto, o ha rifiutato, non vede niente`() {
        assertNull(offer(decided = true))
        assertNull(offer(refused = setOf(default)))
        // Music data da Ortix con la 0.6.0, usata o no: resta com'è.
        val music = File(root, "Music").path
        assertNull(offer(assigned = music, decided = true))
        assertNull(offer(assigned = music))
        assertNull(offer(assigned = default, decided = true))
    }

    @Test fun `assegnata in Ortix ma non ancora usata qui, basta usarla`() {
        assertEquals(Offer(default, other = false, given = true), offer(assigned = default))
    }

    @Test fun `la cartella arrivata da un altro dispositivo viene prima di quella vuota`() {
        arrive()
        assertEquals(Offer(other, other = true, given = false), offer())
        // Anche se la predefinita è già in uso, ma non a chi ne usa una sua o ha detto di no.
        assertEquals(Offer(other, other = true, given = false), offer(assigned = default, decided = true))
        assertNull(offer(assigned = File(root, "Music").path, decided = true))
        assertNull(offer(assigned = default, decided = true, refused = setOf(other)))
        assertNull(offer(assigned = other, decided = true))
        assertNull(offer(refused = setOf(other)))
    }

    @Test fun `si riconosce dal nome e da ciò che contiene`() {
        arrive(File(root, "Ortix/Musica di Vuoto").path, "Altro")
        arrive(File(root, "Ortix/Musicale").path)
        arrive(File(root, "Ortix/Calendario di Telefono finto").path)
        arrive(default)
        assertEquals(emptyList<File>(), OrtixFolder.arrived(root))
        arrive(inside = "Podcast")
        assertEquals(listOf(File(other)), OrtixFolder.arrived(root))
    }

    @Test fun `tornare da Ortix senza confermare non cambia niente`() {
        assertFalse(OrtixFolder.confirmed(null, null))
        assertFalse(OrtixFolder.confirmed(default, default))
        assertTrue(OrtixFolder.confirmed(null, default))
        assertTrue(OrtixFolder.confirmed(default, other))
    }

    @Test fun `la cartella di un album è quella più interna che contiene tutti i brani`() {
        assertEquals("/m/Disco", OrtixFolder.common(listOf("/m/Disco/1.mp3", "/m/Disco/2.mp3")))
        assertEquals("/m/Disco", OrtixFolder.common(listOf("/m/Disco/CD1/1.mp3", "/m/Disco/CD2/1.mp3")))
        assertEquals("/m", OrtixFolder.common(listOf("/m/Disco/1.mp3", "/m/Disco bis/1.mp3")))
        assertNull(OrtixFolder.common(emptyList()))
    }
}
