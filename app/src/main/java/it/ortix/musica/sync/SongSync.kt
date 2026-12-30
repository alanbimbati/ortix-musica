// Ortix Musica, GPL-3.0-or-later. Regole e significati di Ortix File (Valutatore), con in più «solo su alcuni».
package it.ortix.musica.sync

import com.mardous.booming.R
import org.json.JSONObject
import kotlin.math.abs

/** Una voce dell'indice di Syncthing. [modified] in millisecondi, 0 se manca. */
data class IndexEntry(
    val size: Long = 0,
    val modified: Long = 0,
    val deleted: Boolean = false,
    val ignored: Boolean = false,
    val invalid: Boolean = false,
    val version: String = "",
)

/** Che cosa sa Syncthing di un file. [available]: dispositivi collegati adesso che hanno la versione attuale, tutta. */
class IndexInfo(val local: IndexEntry, val global: IndexEntry, val available: Set<String>) {
    companion object {
        fun of(o: JSONObject): IndexInfo {
            fun entry(e: JSONObject?) = if (e == null) IndexEntry(deleted = true) else IndexEntry(
                e.optLong("size"), StClient.time(e.optString("modified")), e.optBoolean("deleted"), e.optBoolean("ignored"), e.optBoolean("invalid"),
                e.optJSONArray("version")?.let { v -> List(v.length()) { v.optString(it) }.joinToString(",") }.orEmpty(),
            )
            val local = entry(o.optJSONObject("local"))
            return IndexInfo(local, o.optJSONObject("global")?.let(::entry) ?: local,
                o.optJSONArray("availability").objects().filter { !it.optBoolean("fromTemporary") }.map { it.optString("id") }.toSet())
        }
    }
}

/**
 * Lo stato di un brano, dal più grave al più tranquillo: l'ordine serve ai riepiloghi di album, artisti, playlist e cartelle.
 * Le forme sono diverse, quindi il colore non è mai l'unica differenza. Solo [COPIED] ha la spunta.
 */
enum class SongState(val icon: Int, val color: Int, val label: Int) {
    ERROR(R.drawable.ortix_errore, R.color.sync_red, R.string.sy_error),
    CONFLICT(R.drawable.ortix_conflitto, R.color.sync_red, R.string.sy_conflict),
    ONLY_HERE(R.drawable.ortix_solo_qui, R.color.sync_orange, R.string.sy_only_here),
    MOVING(R.drawable.ortix_in_corso, R.color.sync_orange, R.string.sy_moving),
    OUTSIDE(R.drawable.ortix_fuori, R.color.sync_grey, R.string.sy_outside),
    IGNORED(R.drawable.ortix_ignorato, R.color.sync_grey, R.string.sy_ignored),
    UNKNOWN(R.drawable.ortix_sconosciuto, R.color.sync_grey, R.string.sy_unknown),
    PARTIAL(R.drawable.ortix_in_parte, R.color.sync_blue, R.string.sy_partial),
    LAST_KNOWN(R.drawable.ortix_ultimo_noto, R.color.sync_blue, R.string.sy_last_known),
    /** Syncthing prima della 2.2 può sbagliarsi: niente spunta. */
    DOUBTFUL(R.drawable.ortix_da_controllare, R.color.sync_blue, R.string.sy_doubtful),
    COPIED(R.drawable.ortix_copiato, R.color.sync_green, R.string.sy_copied),
}

enum class Has(val label: Int) {
    NOW(R.string.sy_has_now),
    /** Lo aveva l'ultima volta che è stato collegato. */
    LAST_TIME(R.string.sy_has_last_time),
    /** Spento: per l'indice non gli manca, ma l'app non ne ha mai avuto conferma. */
    PROBABLY(R.string.sy_has_probably),
    RECEIVING(R.string.sy_has_receiving),
    MISSING(R.string.sy_has_missing),
    /** Collegato, non lo chiede e non dice di averlo: di solito lo esclude. */
    NOT_WANTED(R.string.sy_has_not_wanted),
    NOT_SHARING(R.string.sy_has_not_sharing),
    PAUSED(R.string.sy_has_paused),
    UNKNOWN(R.string.sy_has_unknown),
}

/** Un altro dispositivo e questo brano. [at]: quando è stato confermato, in millisecondi. */
data class DeviceHas(val name: String, val has: Has, val at: Long? = null)

/** [at]: quando è stato letto. [folder]: nome della cartella in Syncthing. */
data class SongSync(val state: SongState, val why: Msg? = null, val devices: List<DeviceHas> = emptyList(), val folder: String? = null, val at: Long = 0) {
    /** Il momento da mostrare accanto a uno stato che non è di adesso. */
    val knownAt: Long? get() = devices.mapNotNull { d -> d.at.takeIf { d.has == Has.LAST_TIME } }.maxOrNull()
}

/** Quando un dispositivo ha confermato una certa versione di un file. */
class Confirmation(val version: String, val at: Long)

/** Che cosa si sa di un dispositivo, oltre a `availability`. */
class DeviceFacts(
    val id: String,
    val name: String,
    val connected: Boolean,
    val paused: Boolean = false,
    /** valid, paused, notSharing o unknown. */
    val remoteState: String? = null,
    /** Ha mandato almeno una volta il suo indice. */
    val indexed: Boolean = true,
)

/** Codice puro, senza rete né Android: ogni regola è provabile. */
object SongJudge {
    /** Le schede SD in FAT arrotondano la data a due secondi. */
    private const val TOLERANCE = 2_000L
    private val CONFLICT = Regex("""^(.*)\.sync-conflict-\d{8}-\d{6}-[A-Z2-7]{7}(\..*)?$""")

    /** Il nome del file originale, se [name] è una copia in conflitto. */
    fun original(name: String): String? = if (".sync-conflict-" !in name) null else CONFLICT.matchEntire(name)?.let { it.groupValues[1] + it.groupValues[2] }

    fun judge(
        file: MusicFile,
        /** Percorso dentro la cartella di Syncthing. */
        path: String,
        index: IndexInfo?,
        folder: String,
        receiveOnly: Boolean,
        others: List<DeviceFacts>,
        reliable: Boolean,
        excluded: Boolean,
        error: String?,
        hasConflictCopy: Boolean,
        now: Long,
        /** Null se non si sa. */
        needed: (DeviceFacts) -> Boolean?,
        confirmation: (DeviceFacts) -> Confirmation?,
    ): SongSync {
        fun all(state: SongState, why: Int, has: Has = Has.MISSING, arg: String? = null) =
            SongSync(state, Msg(why, listOfNotNull(arg)), others.map { DeviceHas(it.name, has) }, folder, now)

        val local = index?.local
        if (IgnoreRules.isInternal(path) || local?.ignored == true || index == null && excluded) return all(SongState.IGNORED, R.string.sy_why_ignored)
        if (error != null) return all(SongState.ERROR, R.string.sy_why_error, Has.UNKNOWN, error)
        if (local == null || local.deleted || local.version.isEmpty()) return all(SongState.ONLY_HERE, R.string.sy_why_not_seen)
        if (local.size != file.size) return all(SongState.ONLY_HERE, R.string.sy_why_changed)
        // Android dà la data in secondi interi.
        if (abs(Math.floorDiv(local.modified, 1000L) - file.modified) * 1000 > TOLERANCE) return all(SongState.UNKNOWN, R.string.sy_why_date, Has.UNKNOWN)
        if (local.invalid) return all(SongState.ONLY_HERE, if (receiveOnly) R.string.sy_why_receive_only else R.string.sy_why_recheck)
        val isConflict = original(path.substringAfterLast('/')) != null
        if (local.version != index.global.version) return all(
            if (hasConflictCopy || isConflict) SongState.CONFLICT else SongState.MOVING,
            if (index.global.deleted) R.string.sy_why_deleted_elsewhere else R.string.sy_why_other_version, Has.UNKNOWN,
        )

        val devices = others.map { d ->
            if (d.id in index.available) return@map DeviceHas(d.name, Has.NOW, now)
            val old = confirmation(d)?.takeIf { it.version == local.version }
            when {
                d.connected && d.remoteState == "valid" -> DeviceHas(d.name, when (needed(d)) { true -> Has.RECEIVING; false -> Has.NOT_WANTED; null -> Has.UNKNOWN })
                old != null -> DeviceHas(d.name, Has.LAST_TIME, old.at)
                d.paused -> DeviceHas(d.name, Has.PAUSED)
                d.connected -> DeviceHas(d.name, if (d.remoteState == "notSharing" || d.remoteState == "paused") Has.NOT_SHARING else Has.UNKNOWN)
                !d.indexed || needed(d) == true -> DeviceHas(d.name, Has.MISSING)
                needed(d) == false -> DeviceHas(d.name, Has.PROBABLY)
                else -> DeviceHas(d.name, Has.UNKNOWN)
            }
        }
        val has = devices.map { it.has }
        val (state, why) = when {
            isConflict -> SongState.CONFLICT to R.string.sy_why_conflict_copy
            hasConflictCopy -> SongState.CONFLICT to R.string.sy_why_conflict
            others.isEmpty() -> SongState.ONLY_HERE to R.string.sy_why_alone
            Has.NOW in has -> when {
                !reliable -> SongState.DOUBTFUL to R.string.sy_why_doubtful
                has.all { it == Has.NOW } -> SongState.COPIED to null
                else -> SongState.PARTIAL to R.string.sy_why_partial
            }
            Has.LAST_TIME in has -> SongState.LAST_KNOWN to R.string.sy_why_last_known
            Has.RECEIVING in has -> SongState.MOVING to R.string.sy_why_sending
            Has.PROBABLY in has || Has.UNKNOWN in has -> SongState.UNKNOWN to R.string.sy_why_probably
            else -> SongState.ONLY_HERE to R.string.sy_why_nobody
        }
        // Una conferma che può essere sbagliata non deve sembrare certa nemmeno nei dettagli.
        val shown = if (reliable) devices else devices.map { if (it.has == Has.NOW) it.copy(has = Has.PROBABLY, at = null) else it }
        return SongSync(state, why?.let { Msg(it) }, shown, folder, now)
    }
}

/** Il riepilogo di più brani: lo stato peggiore, e quanti brani hanno ciascuno stato. */
class GroupSync(val counts: Map<SongState, Int>) {
    val worst: SongState? = counts.keys.minByOrNull { it.ordinal }
    val total = counts.values.sum()
    companion object {
        fun of(songs: List<SongSync>) = GroupSync(songs.groupingBy { it.state }.eachCount().toSortedMap())
    }
}
