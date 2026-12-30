// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.sync

import com.mardous.booming.R
import kotlinx.serialization.Serializable

/** Che cosa dice l'indicatore della schermata principale. Forma e testo cambiano sempre insieme al colore. */
enum class HeadKind(val icon: Int, val color: Int, val title: Int) {
    CHECKING(R.drawable.ortix_in_corso, R.color.sync_grey, R.string.st_checking),
    PROBLEM(R.drawable.ortix_errore, R.color.sync_red, R.string.hd_problem),
    OFF(R.drawable.ortix_spento, R.color.sync_orange, R.string.hd_off),
    KEY(R.drawable.ortix_errore, R.color.sync_red, R.string.hd_key),
    SYNCING(R.drawable.ortix_in_corso, R.color.sync_orange, R.string.hd_syncing),
    OFFLINE(R.drawable.ortix_ultimo_noto, R.color.sync_blue, R.string.hd_offline),
    CONFLICT(R.drawable.ortix_conflitto, R.color.sync_red, R.string.hd_conflict),
    PAUSED(R.drawable.ortix_ignorato, R.color.sync_grey, R.string.hd_paused),
    UNVERIFIED(R.drawable.ortix_collegata, R.color.sync_blue, R.string.hd_unverified),
    HERE(R.drawable.ortix_da_controllare, R.color.sync_blue, R.string.hd_here),
    UPDATED(R.drawable.ortix_copiato, R.color.sync_green, R.string.hd_updated),
    NONE(R.drawable.ortix_fuori, R.color.sync_grey, R.string.hd_none),
}

/** Si salva anche per il widget, quindi non contiene testi già tradotti. [songs] e [bytes]: brani in arrivo. [items]: tutto ciò che manca qui. [toSend]: qualcosa manca agli altri. */
@Serializable
data class Headline(
    val kind: HeadKind,
    val folders: Int = 0,
    val outside: Int = 0,
    val songs: Int = 0,
    val items: Int = 0,
    val bytes: Long = 0,
    val conflicts: Int = 0,
    val errors: Int = 0,
    val names: List<String> = emptyList(),
    val at: Long? = null,
    /** Ultima risposta di Syncthing, se quella di adesso manca. */
    val good: Long? = null,
    val noKey: Boolean = false,
) {
    companion object {
        fun of(o: Overview): Headline {
            val folders = o.folders ?: return Headline(HeadKind.CHECKING)
            val linked = folders.filter { it.linked }
            val base = Headline(
                HeadKind.NONE, linked.size, folders.size - linked.size, linked.sumOf { it.incoming.size }, linked.sumOf { it.missingHere }, linked.sumOf { it.incomingBytes },
                linked.sumOf { it.conflicts }, linked.sumOf { it.errors.size }, at = o.at, good = o.good, noKey = o.link == LinkState.NO_KEY,
            )
            val states = linked.map { it.view.state }
            return base.copy(
                kind = when {
                    o.link == LinkState.OFF -> HeadKind.OFF
                    o.link == LinkState.WRONG_KEY || o.link == LinkState.NEW_CERTIFICATE -> HeadKind.KEY
                    linked.isEmpty() -> if (o.checking) HeadKind.CHECKING else HeadKind.NONE
                    o.link == LinkState.NO_KEY -> HeadKind.UNVERIFIED
                    // Finché non sono state lette tutte le cartelle non si dà una buona notizia.
                    o.checking && states.all { it == StState.UPDATED } -> HeadKind.CHECKING
                    linked.any { it.errors.isNotEmpty() || it.view.details.any { d -> d.id == R.string.st_error } } -> HeadKind.PROBLEM
                    StState.SYNCING in states -> HeadKind.SYNCING
                    linked.any { it.view.state != StState.UPDATED && it.peers.isNotEmpty() && it.peers.none(Peer::connected) && !it.paused } -> HeadKind.OFFLINE
                    base.conflicts > 0 -> HeadKind.CONFLICT
                    linked.any { it.paused } -> HeadKind.PAUSED
                    states.all { it == StState.UPDATED } -> HeadKind.UPDATED
                    base.items == 0 -> HeadKind.HERE
                    else -> HeadKind.UNVERIFIED
                },
                names = if (states.isNotEmpty() && states.all { it == StState.UPDATED }) linked.map { it.view.devices }.reduce { a, b -> a.filter(b::contains) } else emptyList(),
            )
        }
    }
}
