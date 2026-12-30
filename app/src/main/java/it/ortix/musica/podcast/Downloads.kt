// Ortix Musica, GPL-3.0-or-later.
package it.ortix.musica.podcast

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import de.danoeh.antennapod.model.feed.FeedItem
import de.danoeh.antennapod.model.feed.FeedMedia
import de.danoeh.antennapod.net.common.AntennapodHttpClient
import de.danoeh.antennapod.net.download.serviceinterface.DownloadServiceInterface
import de.danoeh.antennapod.storage.database.DBReader
import de.danoeh.antennapod.storage.database.PodDBAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

/** Scaricamento degli episodi nello spazio dell'app: riprende da dove si era fermato. */
object Downloads : DownloadServiceInterface() {
    private const val TAG = "ortix-podcast-download"

    /** Percentuale per numero del file, o -1 in attesa. */
    val progress = MutableStateFlow<Map<Long, Int>>(emptyMap())

    /** Un solo scaricamento alla volta per file: chi riprende aspetta che l'interrotto abbia chiuso il suo. */
    private val locks = ConcurrentHashMap<Long, Mutex>()

    fun networkType(metered: Boolean): NetworkType = if (metered) NetworkType.CONNECTED else NetworkType.UNMETERED

    fun root(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "podcast")

    fun extension(media: FeedMedia): String {
        val fromUrl = media.downloadUrl.orEmpty().substringBefore('?').substringAfterLast('/').substringAfterLast('.', "")
        return fromUrl.lowercase().takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }
            ?: if (media.mimeType?.contains("mpeg") == true) "mp3" else "audio"
    }

    private fun target(media: FeedMedia): File {
        val dir = File(root(Podcasts.context), media.item?.feedId.toString()).apply { mkdirs() }
        return File(dir, "${media.id}.${extension(media)}")
    }

    private fun finished(media: FeedMedia, file: File) {
        media.localFileUrl = file.path
        media.setDownloaded(true, System.currentTimeMillis())
        media.size = file.length()
        val adapter = PodDBAdapter.getInstance()
        adapter.open()
        adapter.setMediaDownloadInformation(media)
        adapter.close()
        Podcasts.changed()
    }

    /** Un file arrivato dalla cartella sincronizzata. */
    fun adopt(media: FeedMedia, input: InputStream) {
        val file = target(media)
        val part = File("${file.path}.part")
        part.outputStream().use { input.copyTo(it) }
        if (part.renameTo(file)) finished(media, file)
    }

    override fun downloadNow(context: Context, item: FeedItem, ignoreConstraints: Boolean) = download(context, item)

    override fun download(context: Context, item: FeedItem) {
        val media = item.media ?: return
        if (!Podcasts.network || media.isDownloaded) return
        progress.update { it + (media.id to -1) }
        enqueue(context, media.id, ExistingWorkPolicy.KEEP)
    }

    private fun enqueue(context: Context, id: Long, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf("media" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType(Podcasts.downloadMetered)).build())
            .addTag(TAG)
            .addTag("$TAG-$id")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("$TAG-$id", policy, request)
    }

    /** La scelta della rete vale anche per gli scaricamenti già in attesa o a metà, che riprendono da dove erano. */
    fun networkChanged(context: Context) {
        Podcasts.scope.launch {
            pending(context).forEach { id ->
                enqueue(context, id, ExistingWorkPolicy.REPLACE)
                progress.update { it + (id to -1) }
            }
        }
    }

    private fun pending(context: Context): List<Long> =
        WorkManager.getInstance(context).getWorkInfosByTag(TAG).get()
            .filterNot { it.state.isFinished }
            .mapNotNull { info -> info.tags.firstNotNullOfOrNull { it.removePrefix("$TAG-").toLongOrNull() } }

    /** Dopo una chiusura dell'app gli episodi in attesa della rete giusta tornano a vedersi come tali. */
    fun restore(context: Context) {
        Podcasts.scope.launch {
            val waiting = runCatching { pending(context) }.getOrDefault(emptyList())
            progress.update { now -> waiting.associateWith { -1 } + now }
        }
    }

    override fun cancel(context: Context, media: FeedMedia) {
        WorkManager.getInstance(context).cancelUniqueWork("$TAG-${media.id}")
        progress.update { it - media.id }
    }

    override fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        progress.value = emptyMap()
    }

    override fun getNumberOfActiveDownloads(context: Context): Int = progress.value.size

    internal suspend fun fetch(id: Long) = locks.getOrPut(id) { Mutex() }.withLock { fetchAlone(id) }

    private suspend fun fetchAlone(id: Long) = withContext(Dispatchers.IO) {
        val media = DBReader.getFeedMedia(id) ?: return@withContext
        if (media.isDownloaded) return@withContext
        val preferences = media.item?.feed?.preferences
        val file = target(media)
        val part = File("${file.path}.part")
        val builder = Feeds.request(media.downloadUrl, preferences?.username, preferences?.password).newBuilder()
        if (part.length() > 0) builder.header("Range", "bytes=${part.length()}-")
        val call = AntennapodHttpClient.getHttpClient().newBuilder().cache(null).build().newCall(builder.build())
        // Una lettura ferma sulla rete non sente l'annullamento: si chiude la connessione, e la lettura finisce.
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
        call.execute().use { response ->
            if (response.code == 416) part.delete()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            // Una pagina di accesso o di errore non è un episodio.
            if (response.header("Content-Type").orEmpty().startsWith("text/html")) throw IOException("non è audio")
            val append = response.code == 206
            val start = if (append) part.length() else 0
            val total = response.body.contentLength().let { if (it > 0) it + start else media.size }
            FileOutputStream(part, append).use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var done = start
                var shown = -1
                while (true) {
                    // Tolta la rete giusta, o annullato: ci si ferma qui e il pezzo scaricato resta.
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    val percent = if (total > 0) (done * 100 / total).toInt().coerceAtMost(100) else -1
                    if (percent != shown) {
                        shown = percent
                        progress.update { if (id in it) it + (id to percent) else it } // annullato: non torna in elenco
                    }
                }
            }
        }
        } finally {
            watcher.cancel()
        }
        ensureActive()
        if (part.length() == 0L || !part.renameTo(file)) throw IOException("file incompleto")
        finished(media, file)
    }
}

class DownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        Podcasts.init(applicationContext)
        val id = inputData.getLong("media", 0)
        if (!Podcasts.network) return Result.failure().also { Downloads.progress.update { it - id } }
        return try {
            Downloads.progress.update { it + (id to -1) }
            Downloads.fetch(id)
            Downloads.progress.update { it - id }
            Result.success()
        } catch (e: CancellationException) {
            Downloads.progress.update { if (id in it) it + (id to -1) else it }
            throw e
        } catch (e: IOException) {
            if (isStopped) {
                // Fermato perché la rete non va più bene: resta in attesa, non è un errore.
                Downloads.progress.update { if (id in it) it + (id to -1) else it }
                Result.retry()
            } else if (runAttemptCount < 5) Result.retry()
            else Result.failure().also { Downloads.progress.update { it - id } }
        } catch (e: IllegalArgumentException) {
            Downloads.progress.update { it - id }
            Result.failure()
        }
    }
}
