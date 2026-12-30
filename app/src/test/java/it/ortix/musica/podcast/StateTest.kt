// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class StateTest {
    private val feed = "https://esempio.test/feed.xml"
    private fun e(vararg k: String, v: String?, t: Long, d: String = "a") = Entry(k.toList(), v, t, d)

    @Test
    fun `l'unione non dipende dall'ordine e non raddoppia`() {
        val a = listOf(e("sub", feed, v = "1", t = 10), e("pos", feed, "g1", v = "5000", t = 20))
        val b = listOf(e("pos", feed, "g1", v = "9000", t = 30, d = "b"), e("fav", feed, "g1", v = "1", t = 5, d = "b"))
        val c = listOf(e("pos", feed, "g1", v = "7000", t = 30, d = "c"), e("fav", feed, "g1", v = null, t = 5, d = "a"))
        val orders = listOf(listOf(a, b, c), listOf(c, b, a), listOf(b, a, c, b, a))
        val results = orders.map { State.merge(*it.toTypedArray()) }
        results.forEach { assertEquals(results[0], it) }
        assertEquals(3, results[0].size)
        // A pari ora vince il dispositivo maggiore.
        assertEquals("7000", results[0][listOf("pos", feed, "g1")]!!.v)
        assertEquals("1", results[0][listOf("fav", feed, "g1")]!!.v)
    }

    @Test
    fun `una cancellazione vince su cio che e piu vecchio e non torna`() {
        val old = listOf(e("sub", feed, v = "1", t = 10))
        val tombstone = listOf(e("sub", feed, v = null, t = 20, d = "b"))
        val merged = State.merge(tombstone, old)
        assertNull(merged.values.single().v)
        assertEquals(emptyMap<List<String>, String>(), State.values(merged))
    }

    @Test
    fun `solo cio che cambia prende un'ora nuova, mai all'indietro`() {
        val known = State.merge(listOf(e("sub", feed, v = "1", t = 5000)))
        val base = mapOf(listOf("sub", feed) to "1", listOf("fav", feed, "g1") to "1", listOf("queue", feed, "g1") to "1.0")
        val current = mapOf(listOf("sub", feed) to "1", listOf("played", feed, "g1") to "1")
        val changes = State.changes(base, current, known, setOf(feed to "g1"), 100, "a").associateBy { it.k[0] }
        assertEquals(setOf("fav", "queue", "played"), changes.keys)
        assertNull(changes["fav"]!!.v)
        assertEquals(5001, changes["played"]!!.t)
    }

    @Test
    fun `un episodio sparito dal feed non cancella cio che se ne sapeva`() {
        val base = mapOf(listOf("played", feed, "g1") to "1", listOf("queue", feed, "g1") to "1.0")
        val changes = State.changes(base, emptyMap(), emptyMap(), emptySet(), 100, "a")
        assertEquals(listOf("queue"), changes.map { it.k[0] })
    }

    @Test
    fun `al primo collegamento non si scavalca lo stato comune`() {
        val known = State.merge(listOf(e("pos", feed, "g1", v = "9000", t = 1), e("sub", feed, v = null, t = 1)))
        val current = mapOf(listOf("pos", feed, "g1") to "10", listOf("sub", feed) to "1", listOf("fav", feed, "g1") to "1")
        val changes = State.changes(null, current, known, emptySet(), 100, "b")
        assertEquals(listOf("fav"), changes.map { it.k[0] })
    }

    @Test
    fun `i posti in coda si conservano quando l'ordine non cambia`() {
        val keys = (1..3).map { listOf("queue", feed, "g$it") }
        val first = State.ranks(keys, emptyMap())
        assertEquals(first, State.ranks(keys, first))
        val moved = State.ranks(listOf(keys[2], keys[0], keys[1]), first)
        // Spostare in cima tocca una sola voce.
        assertEquals(1, keys.count { moved[it] != first[it] })
        assertEquals(listOf(keys[2], keys[0], keys[1]), moved.entries.sortedBy { it.value.toDouble() }.map { it.key })
    }

    @Test
    fun `lo stesso indirizzo scritto in due modi e uno solo`() {
        assertEquals("https://esempio.test/Feed.xml?k=A", State.feedKey(" HTTPS://Esempio.TEST:443/Feed.xml?k=A "))
        assertEquals("http://esempio.test", State.feedKey("feed://esempio.test/"))
        assertEquals("https://esempio.test/f", State.withoutCredentials("https://nome:segreta@esempio.test/f"))
        assertEquals("https://esempio.test/a@b", State.withoutCredentials("https://esempio.test/a@b"))
    }

    @Test
    fun `il file si rilegge, e quello di una versione successiva si riconosce`() {
        val entries = listOf(e("sub", feed, v = "1", t = 1), e("fav", feed, "g1", v = null, t = 2))
        assertEquals(entries.toSet(), State.decode(State.encode(entries, "a")).toSet())
        val newer = State.encode(entries, "a").replace("\"v\":1,\"dispositivo\"", "\"v\":2,\"dispositivo\"")
        if (newer != State.encode(entries, "a")) assertThrows(State.TooNew::class.java) { State.decode(newer) }
        assertThrows(State.TooNew::class.java) { State.decode("""{"formato":"ortix-podcast","v":2,"voci":[]}""") }
        assertThrows(IllegalArgumentException::class.java) { State.decode("""{"altro":1}""") }
        assertThrows(IllegalArgumentException::class.java) { State.decode("{\"formato\":\"ortix-pod") }
    }
}
