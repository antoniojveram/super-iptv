package com.superiptv.app.data

import android.content.Context
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.JsonArrayStream
import com.superiptv.app.core.M3uParser
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.MediaMetaPatch
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.RefreshState
import com.superiptv.app.core.UrlUtils
import com.superiptv.app.core.XtreamParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Downloads / refreshes playlists and EPG.
 *
 * Large panels (the MEGAOTT test account alone has ~260k Xtream items and a 372 MiB M3U with 1.48M
 * entries) are imported progressively:
 *  - Xtream JSON arrays are read one object at a time via [JsonArrayStream] (no JSONArray DOM).
 *  - M3U playlists are parsed in streaming mode with [M3uParser.parseStreaming].
 *  - Entries are persisted in small batches through [PlaylistWriter]; live channels become usable
 *    while movies/series keep importing in the background.
 *  - Automatic EPG is skipped for huge catalogues to keep the device responsive.
 */
class RefreshManager(
    @Suppress("unused") private val context: Context,
    private val repo: IptvRepository,
    private val prefs: Prefs,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val client: OkHttpClient = defaultClient(),
    private val onDataChanged: () -> Unit = {},
) {
    private val _states = MutableStateFlow<Map<Long, RefreshState>>(emptyMap())
    val states: StateFlow<Map<Long, RefreshState>> = _states.asStateFlow()
    private val jobs = ConcurrentHashMap<Long, kotlinx.coroutines.Job>()
    private val syncSequence = AtomicInteger(0)

    private data class Outcome(val message: String, val note: String = "")

    private fun updateState(providerId: Long, transform: (RefreshState) -> RefreshState) {
        _states.update { map ->
            val current = map[providerId] ?: RefreshState(providerId)
            val next = transform(current)
            map + (providerId to next)
        }
    }

    private fun setStage(providerId: Long, stage: String) {
        updateState(providerId) { it.copy(active = true, stage = stage, error = "") }
    }

    private fun newSyncId(): Long = System.currentTimeMillis() * 1000L + (syncSequence.getAndIncrement() % 1000)

    fun refresh(providerId: Long, includeEpg: Boolean = prefs.autoEpg) {
        if (jobs[providerId]?.isActive == true) return
        val job = scope.launch {
            setStage(providerId, "Conectando…")
            try {
                val provider = repo.getProvider(providerId) ?: throw IOException("La lista ya no existe")
                val outcome = when (provider.type) {
                    ProviderType.XTREAM -> refreshXtream(provider, includeEpg)
                    ProviderType.M3U_URL, ProviderType.M3U_FILE -> refreshM3u(provider, includeEpg)
                }
                repo.finishRefresh(
                    providerId,
                    System.currentTimeMillis(),
                    listOf(outcome.message, outcome.note).filter { it.isNotBlank() }.joinToString(" · ")
                )
                updateState(providerId) { it.copy(active = false, stage = "Listo", note = outcome.note, error = "") }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = friendlyError(t)
                runCatching { repo.markRefreshFailed(providerId, msg) }
                updateState(providerId) { it.copy(active = false, stage = "", error = msg, note = "") }
            } finally {
                jobs.remove(providerId)
                onDataChanged()
            }
        }
        jobs[providerId] = job
    }

    // ---------------------------------------------------------------- Xtream

    private suspend fun refreshXtream(provider: Provider, includeEpg: Boolean): Outcome {
        val base = provider.url
        val apiBase = { action: String? ->
            UrlUtils.buildApiUrl(base, provider.username, provider.password, action)
                ?: throw IOException("La URL del servidor no es válida")
        }
        val authRoot = getJsonObject(apiBase(null), provider)
        val auth = XtreamParser.parseAuth(authRoot)
            ?: throw IOException(XtreamParser.parseErrorMessage(authRoot).ifEmpty { "Usuario o contraseña incorrectos" })
        val authMessage = XtreamParser.parseErrorMessage(authRoot)
        val statusLower = auth.status.lowercase()
        if (statusLower in setOf("expired", "disabled", "banned", "suspended")) {
            val label = when (statusLower) {
                "expired" -> "La cuenta ha caducado"
                "disabled" -> "La cuenta está deshabilitada"
                "banned" -> "La cuenta está bloqueada"
                else -> "La cuenta está suspendida"
            }
            throw IOException(if (authMessage.isNotBlank()) "$label: $authMessage" else label)
        }
        val allowed = auth.allowedFormats.ifEmpty { listOf("ts") }
        val format = UrlUtils.chooseXtreamFormat(allowed)
        repo.updateProviderAuth(provider.id, auth, format, allowed.joinToString(","))

        val warnings = ArrayList<String>()
        var liveCount = 0
        var movieCount = 0
        var seriesCount = 0
        var lastStageAt = 0L
        fun stage(text: String, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (force || now - lastStageAt >= 500L) {
                lastStageAt = now
                setStage(provider.id, text)
            }
        }

        val writer = repo.openPlaylistWriter(provider.id, newSyncId())
        try {
            // Categories are small (a few KB even on huge panels) and fetched in parallel.
            stage("Cargando categorías…", true)
            val categories: List<ParsedCategory> = coroutineScope {
                val liveD = async { getJsonArray(apiBase("get_live_categories"), provider) }
                val vodD = async { bestEffort({ getJsonArray(apiBase("get_vod_categories"), provider) }, JSONArray()) }
                val serD = async { bestEffort({ getJsonArray(apiBase("get_series_categories"), provider) }, JSONArray()) }
                val list = ArrayList<ParsedCategory>()
                list += XtreamParser.parseCategories(liveD.await(), CategoryKind.LIVE)
                list += XtreamParser.parseCategories(vodD.await(), CategoryKind.VOD)
                list += XtreamParser.parseCategories(serD.await(), CategoryKind.SERIES)
                list
            }
            writer.addCategories(categories)

            // 1) Live channels (strict; failure keeps the previous playlist).
            stage("Cargando canales en directo…", true)
            liveCount = importJsonStream(apiBase("get_live_streams"), provider, writer, { o, i -> XtreamParser.parseLiveStream(o, i) }) { c ->
                stage("Cargando canales en directo… ${Fmt.formatCount(c)}")
            }
            if (liveCount > 0) onDataChanged()

            // 2) Movies (best effort, streamed in batches so memory stays flat).
            stage("Cargando películas…", true)
            try {
                importJsonStream(apiBase("get_vod_streams"), provider, writer, { o, i -> XtreamParser.parseVodStream(o, i) }) { c ->
                    movieCount = c
                    stage("Cargando películas… ${Fmt.formatCount(c)}")
                }
                if (movieCount > 0) onDataChanged()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                warnings.add("Películas: ${friendlyError(t)}")
            }

            // 3) Series (best effort, streamed in batches).
            stage("Cargando series…", true)
            try {
                importJsonStream(apiBase("get_series"), provider, writer, { o, i -> XtreamParser.parseSeriesItem(o, i) }) { c ->
                    seriesCount = c
                    stage("Cargando series… ${Fmt.formatCount(c)}")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                warnings.add("Series: ${friendlyError(t)}")
            }

            writer.finish()
        } finally {
            writer.close()
        }

        val totalImported = liveCount + movieCount + seriesCount
        val summary = buildString {
            append(Fmt.plural(liveCount, "canal", "canales"))
            if (movieCount > 0) append(" · ${Fmt.plural(movieCount, "película", "películas")}")
            if (seriesCount > 0) append(" · ${Fmt.plural(seriesCount, "serie", "series")}")
        }
        val epgNote = autoEpgNote(provider, includeEpg, totalImported)
        val note = buildNote(epgNote, warnings)
        return Outcome(summary, note)
    }

    /**
     * Streams a top-level JSON array endpoint and writes parsed entries in batches of [BATCH_SIZE].
     * Peak memory stays bounded by a single element plus the current batch.
     */
    private fun importJsonStream(
        url: String,
        provider: Provider,
        writer: PlaylistWriter,
        parse: (JSONObject, Int) -> ParsedMedia?,
        onProgress: (Int) -> Unit,
    ): Int {
        val batch = ArrayList<ParsedMedia>(BATCH_SIZE)
        var count = 0
        var index = 0
        fun flush() {
            if (batch.isEmpty()) return
            writer.writeBatch(batch)
            count += batch.size
            batch.clear()
            onProgress(count)
        }
        val request = requestBuilder(url, provider).build()
        client.newCall(request).execute().use { resp ->
            ensureSuccessful(resp)
            val body = resp.body ?: throw IOException("Respuesta vacía del servidor")
            val reader = BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8), 64 * 1024)
            reader.use {
                JsonArrayStream.forEachObject(it) { obj ->
                    val entry = parse(obj, index++)
                    if (entry != null) {
                        batch.add(entry)
                        if (batch.size >= BATCH_SIZE) flush()
                    }
                }
            }
        }
        flush()
        return count
    }

    // ---------------------------------------------------------------- M3U

    private suspend fun refreshM3u(provider: Provider, includeEpg: Boolean): Outcome {
        setStage(provider.id, if (provider.type == ProviderType.M3U_FILE) "Leyendo archivo…" else "Descargando lista…")
        val parser = M3uParser()
        val writer = repo.openPlaylistWriter(provider.id, newSyncId())
        val batch = ArrayList<ParsedMedia>(BATCH_SIZE)
        var totalEntries = 0
        var liveCount = 0
        var movieCount = 0
        var skippedEpisodes = 0
        var discoveredEpgUrl = ""
        var firstPublishDone = false
        var livePhaseDone = false
        var moviePhasePublished = false
        var lastStageAt = 0L

        fun stage(text: String) {
            val now = System.currentTimeMillis()
            if (now - lastStageAt >= 500L) {
                lastStageAt = now
                setStage(provider.id, text)
            }
        }

        fun flush() {
            if (batch.isEmpty()) return
            writer.writeBatch(batch)
            for (m in batch) {
                when (m.kind) {
                    MediaKind.LIVE -> liveCount++
                    MediaKind.MOVIE -> movieCount++
                    else -> Unit
                }
            }
            batch.clear()
            // As soon as the first movie batch is committed, publish it so the Catalog tab can
            // already be browsed while thousands of remaining movies keep streaming in.
            if (!moviePhasePublished && movieCount > 0) {
                moviePhasePublished = true
                firstPublishDone = true
                onDataChanged()
            }
        }

        fun publishFirstIfNeeded() {
            if (!firstPublishDone && (liveCount + movieCount) > 0) {
                firstPublishDone = true
                onDataChanged()
            }
        }

        val onEntry: (ParsedMedia) -> Unit = { m ->
            totalEntries++
            if (m.kind == MediaKind.EPISODE) {
                // M3U series episodes are not indexed individually (they would add 1M+ rows and
                // cannot be grouped reliably); Xtream mode exposes series properly and lazily.
                skippedEpisodes++
            } else {
                if (m.kind != MediaKind.LIVE && !livePhaseDone) {
                    // End of the live block: commit remaining live channels and make the whole
                    // live section visible while movies/series keep streaming in.
                    flush()
                    livePhaseDone = true
                    val alreadyPublished = firstPublishDone
                    publishFirstIfNeeded()
                    if (alreadyPublished && (liveCount + movieCount) > 0) onDataChanged()
                }
                batch.add(m)
                if (batch.size >= BATCH_SIZE) {
                    flush()
                    publishFirstIfNeeded()
                    stage("Importando lista… ${Fmt.formatCount(totalEntries)} entradas")
                }
            }
        }

        try {
            if (provider.type == ProviderType.M3U_FILE) {
                val file = File(provider.url)
                if (!file.exists() || !file.isFile) throw IOException("No se encuentra el archivo de la lista")
                file.inputStream().use { input ->
                    BufferedReader(InputStreamReader(openMaybeGzip(input), Charsets.UTF_8), 64 * 1024).use { reader ->
                        parser.parseStreaming(reader, onEntry) { discoveredEpgUrl = it }
                    }
                }
            } else {
                val request = requestBuilder(provider.url, provider).build()
                client.newCall(request).execute().use { resp ->
                    ensureSuccessful(resp)
                    val body = resp.body ?: throw IOException("Respuesta vacía del servidor")
                    BufferedReader(InputStreamReader(openMaybeGzip(body.byteStream()), Charsets.UTF_8), 64 * 1024).use { reader ->
                        parser.parseStreaming(reader, onEntry) { discoveredEpgUrl = it }
                    }
                }
            }
            flush()
            if (totalEntries == 0) throw IOException("La lista M3U está vacía o no es válida")
            if (discoveredEpgUrl.isNotBlank() && provider.epgUrl.isBlank()) {
                repo.setDiscoveredEpgUrl(provider.id, discoveredEpgUrl)
            }
            writer.finish()
        } finally {
            writer.close()
        }

        val imported = liveCount + movieCount
        val summary = buildString {
            append(Fmt.plural(liveCount, "canal", "canales"))
            if (movieCount > 0) append(" · ${Fmt.plural(movieCount, "película", "películas")}")
            if (skippedEpisodes > 0) {
                append(" · ${Fmt.formatCount(skippedEpisodes)} episodios de series omitidos en M3U (usa Xtream para series)")
            }
        }
        val effective = if (provider.epgUrl.isBlank() && discoveredEpgUrl.isNotBlank()) {
            provider.copy(epgUrl = discoveredEpgUrl)
        } else provider
        val epgNote = autoEpgNote(effective, includeEpg, imported)
        return Outcome(summary, epgNote)
    }

    // ---------------------------------------------------------------- EPG / on-demand details

    private suspend fun autoEpgNote(provider: Provider, includeEpg: Boolean, importedCount: Int): String {
        if (!includeEpg) return ""
        if (importedCount > MAX_AUTO_EPG_MEDIA) {
            // A mega panel can have 80+ MB of XMLTV and thousands of channels; importing it
            // automatically would keep the TV busy for minutes and bloat its storage.
            return "Guía EPG omitida automáticamente por el tamaño del catálogo"
        }
        val epgUrl = UrlUtils.buildXmltvUrl(provider) ?: return ""
        setStage(provider.id, "Descargando guía EPG…")
        return try {
            val count = fetchEpg(provider, epgUrl)
            if (count > 0) "Guía EPG: ${Fmt.formatCount(count)} programas" else "La guía EPG no contiene programas"
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            "Guía EPG no disponible (${friendlyError(t)})"
        }
    }

    private fun buildNote(first: String, warnings: List<String>): String =
        (listOf(first) + warnings).filter { it.isNotBlank() }.joinToString(" · ")

    /** Downloads and imports the XMLTV guide. Returns the programme count. */
    private suspend fun fetchEpg(provider: Provider, overrideUrl: String?): Int {
        val url = overrideUrl ?: UrlUtils.buildXmltvUrl(provider) ?: return 0
        val request = requestBuilder(url, provider).build()
        client.newCall(request).execute().use { resp ->
            ensureSuccessful(resp)
            val body = resp.body ?: throw IOException("Respuesta EPG vacía")
            return repo.importEpg(provider.id, body.byteStream())
        }
    }

    /** Re-downloads only the EPG of a provider. State is exposed with stage "Actualizando guía…". */
    fun refreshEpgOnly(providerId: Long) {
        if (jobs[providerId]?.isActive == true) return
        val job = scope.launch {
            setStage(providerId, "Actualizando guía EPG…")
            try {
                val provider = repo.getProvider(providerId) ?: throw IOException("La lista ya no existe")
                val count = fetchEpg(provider, overrideUrl = null)
                val msg = if (count > 0) "Guía EPG: ${Fmt.formatCount(count)} programas" else "La guía EPG no contiene programas"
                updateState(providerId) { it.copy(active = false, stage = "Listo", note = msg, error = "") }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updateState(providerId) { it.copy(active = false, stage = "", error = friendlyError(t)) }
            } finally {
                jobs.remove(providerId)
                onDataChanged()
            }
        }
        jobs[providerId] = job
    }

    /** Lazily loads episodes of a series from `get_series_info`. */
    suspend fun fetchSeriesEpisodes(provider: Provider, series: MediaItem): Int {
        if (provider.type != ProviderType.XTREAM) return 0
        val url = UrlUtils.buildSeriesInfoUrl(provider, series.remoteId)
            ?: throw IOException("La URL del servidor no es válida")
        val root = getJsonObject(url, provider)
        val result = XtreamParser.parseSeriesInfo(root, series.remoteId, series.logo)
        return repo.upsertEpisodes(provider.id, series.remoteId, result.episodes)
    }

    /** Lazily enriches movie metadata using `get_vod_info`. Returns true if something was updated. */
    suspend fun fetchVodDetails(provider: Provider, movie: MediaItem): Boolean {
        if (provider.type != ProviderType.XTREAM) return false
        val url = UrlUtils.buildVodInfoUrl(provider, movie.remoteId) ?: return false
        val root = getJsonObject(url, provider)
        val patch: MediaMetaPatch = XtreamParser.parseVodInfo(root) ?: return false
        repo.updateMediaMeta(movie.id, patch)
        return true
    }

    // ---------------------------------------------------------------- HTTP helpers

    private fun requestBuilder(url: String, provider: Provider): Request.Builder {
        val u = url.trim().let {
            if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it"
        }
        val ua = provider.userAgent.trim().ifEmpty { prefs.userAgent.trim().ifEmpty { Prefs.DEFAULT_UA } }
        return try {
            Request.Builder().url(u)
                .header("User-Agent", ua)
                .header("Accept", "*/*")
        } catch (e: IllegalArgumentException) {
            throw IOException("URL no válida: ${e.message}", e)
        }
    }

    private fun ensureSuccessful(resp: Response) {
        if (!resp.isSuccessful) throw HttpStatusException(resp.code)
    }

    private suspend fun getJsonObject(url: String, provider: Provider): JSONObject {
        val text = getText(url, provider)
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            throw IOException("El servidor no devolvió una respuesta JSON válida")
        }
    }

    private suspend fun getJsonArray(url: String, provider: Provider): JSONArray {
        val text = getText(url, provider)
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("[")) {
            var message = ""
            try {
                message = XtreamParser.parseErrorMessage(JSONObject(trimmed))
            } catch (_: Exception) {
                // Not a JSON error object
            }
            throw IOException(message.ifEmpty { "Respuesta inesperada del servidor" })
        }
        return try {
            JSONArray(trimmed)
        } catch (_: Exception) {
            throw IOException("El servidor no devolvió una lista válida")
        }
    }

    private suspend fun getText(url: String, provider: Provider): String {
        return try {
            val request = requestBuilder(url, provider).build()
            client.newCall(request).execute().use { resp ->
                ensureSuccessful(resp)
                val body = resp.body ?: throw IOException("Respuesta vacía del servidor")
                val length = body.contentLength()
                if (length > MAX_TEXT_BYTES) throw IOException("La respuesta del servidor es demasiado grande")
                val out = ByteArrayOutputStream(if (length in 1..1_000_000) length.toInt() else 16 * 1024)
                val buf = ByteArray(32 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_TEXT_BYTES) throw IOException("La respuesta del servidor es demasiado grande")
                    }
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message ?: "Error de red", e)
        }
    }

    private suspend fun <T> bestEffort(block: suspend () -> T, fallback: T): T = try {
        block()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        fallback
    }

    companion object {
        private const val MAX_TEXT_BYTES = 100 * 1024 * 1024
        private const val BATCH_SIZE = 500
        private const val MAX_AUTO_EPG_MEDIA = 12_000

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private fun openMaybeGzip(input: InputStream): InputStream {
            val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 64 * 1024)
            buffered.mark(2)
            val b0 = buffered.read()
            val b1 = buffered.read()
            buffered.reset()
            return if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered, 64 * 1024) else buffered
        }

        fun friendlyError(t: Throwable): String = when (t) {
            is HttpStatusException -> when (t.code) {
                401, 403 -> "Acceso denegado (HTTP ${t.code}). Revisa usuario y contraseña."
                404 -> "Servidor o recurso no encontrado (HTTP 404). Comprueba la URL."
                429 -> "Demasiadas peticiones (HTTP 429). Inténtalo de nuevo más tarde."
                in 500..599 -> "Error del servidor (HTTP ${t.code}). Inténtalo más tarde."
                else -> "Error HTTP ${t.code}."
            }
            is UnknownHostException -> "No se encontró el servidor. Comprueba la conexión o la URL."
            is SocketTimeoutException -> "Tiempo de conexión agotado. Comprueba tu conexión."
            is ConnectException -> "No se pudo conectar con el servidor."
            is SSLException -> "Error de certificado SSL del servidor."
            is OutOfMemoryError -> "Memoria insuficiente para procesar la lista."
            is IOException -> t.message?.takeIf { it.isNotBlank() } ?: "Error de red"
            else -> t.message?.takeIf { it.isNotBlank() } ?: "Error inesperado"
        }
    }
}
