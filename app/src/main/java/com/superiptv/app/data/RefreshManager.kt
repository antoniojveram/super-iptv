package com.superiptv.app.data

import android.content.Context
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.M3uParser
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.MediaMetaPatch
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.ParsedPlaylist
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Downloads / refreshes playlists and EPG. Playlist refresh and EPG refresh are atomic per
 * provider, never block the UI and are exposed as [RefreshState]s.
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
                repo.finishRefresh(providerId, System.currentTimeMillis(), listOf(outcome.message, outcome.note).filter { it.isNotBlank() }.joinToString(" · "))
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

        setStage(provider.id, "Cargando canales…")
        val (cats, media) = coroutineScope {
            val liveCatsD = async { getJsonArray(apiBase("get_live_categories"), provider) }
            val liveD = async { getJsonArray(apiBase("get_live_streams"), provider) }
            val vodCatsD = async { bestEffort({ getJsonArray(apiBase("get_vod_categories"), provider) }, JSONArray()) }
            val vodD = async { bestEffort({ getJsonArray(apiBase("get_vod_streams"), provider) }, JSONArray()) }
            val serCatsD = async { bestEffort({ getJsonArray(apiBase("get_series_categories"), provider) }, JSONArray()) }
            val serD = async { bestEffort({ getJsonArray(apiBase("get_series"), provider) }, JSONArray()) }

            val liveCats = liveCatsD.await()
            val live = liveD.await()
            val vodCats = vodCatsD.await()
            val vod = vodD.await()
            val serCats = serCatsD.await()
            val series = serD.await()

            val parsedCats = ArrayList<ParsedCategory>()
            parsedCats += XtreamParser.parseCategories(liveCats, CategoryKind.LIVE)
            parsedCats += XtreamParser.parseCategories(vodCats, CategoryKind.VOD)
            parsedCats += XtreamParser.parseCategories(serCats, CategoryKind.SERIES)

            val parsedMedia = ArrayList<ParsedMedia>(live.length() + vod.length() + series.length())
            parsedMedia += XtreamParser.parseLiveStreams(live)
            parsedMedia += XtreamParser.parseVodStreams(vod)
            parsedMedia += XtreamParser.parseSeries(series)
            parsedCats to parsedMedia
        }

        setStage(provider.id, "Guardando lista…")
        repo.replacePlaylist(provider.id, ParsedPlaylist(cats, media))

        val liveCount = media.count { it.kind == MediaKind.LIVE }
        val movieCount = media.count { it.kind == MediaKind.MOVIE }
        val seriesCount = media.count { it.kind == MediaKind.SERIES }
        val summary = buildString {
            append(Fmt.plural(liveCount, "canal", "canales"))
            if (movieCount > 0) append(" · ${Fmt.plural(movieCount, "película", "películas")}")
            if (seriesCount > 0) append(" · ${Fmt.plural(seriesCount, "serie", "series")}")
        }

        var note = ""
        if (includeEpg) {
            setStage(provider.id, "Descargando guía EPG…")
            note = try {
                val count = fetchEpg(provider, overrideUrl = provider.epgUrl.ifBlank { null })
                if (count > 0) "Guía EPG: ${Fmt.formatCount(count)} programas" else "La guía EPG no contiene programas"
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                "Guía EPG no disponible (${friendlyError(t)})"
            }
        }
        return Outcome(summary, note)
    }

    // ---------------------------------------------------------------- M3U

    private suspend fun refreshM3u(provider: Provider, includeEpg: Boolean): Outcome {
        setStage(provider.id, if (provider.type == ProviderType.M3U_FILE) "Leyendo archivo…" else "Descargando lista…")
        val parsed: ParsedPlaylist = when (provider.type) {
            ProviderType.M3U_FILE -> {
                val file = File(provider.url)
                if (!file.exists() || !file.isFile) throw IOException("No se encuentra el archivo de la lista")
                file.inputStream().use { input ->
                    BufferedReader(InputStreamReader(openMaybeGzip(input), Charsets.UTF_8), 64 * 1024).use { reader ->
                        M3uParser().parse(reader)
                    }
                }
            }
            else -> {
                val url = provider.url
                val request = requestBuilder(url, provider).build()
                client.newCall(request).execute().use { resp ->
                    ensureSuccessful(resp)
                    val body = resp.body ?: throw IOException("Respuesta vacía del servidor")
                    BufferedReader(InputStreamReader(openMaybeGzip(body.byteStream()), Charsets.UTF_8), 64 * 1024).use { reader ->
                        M3uParser().parse(reader)
                    }
                }
            }
        }
        if (parsed.media.isEmpty()) throw IOException("La lista M3U está vacía o no es válida")

        var effective = provider
        if (parsed.epgUrl.isNotBlank() && provider.epgUrl.isBlank()) {
            effective = provider.copy(epgUrl = parsed.epgUrl)
            repo.setDiscoveredEpgUrl(provider.id, parsed.epgUrl)
        }

        setStage(provider.id, "Guardando lista…")
        repo.replacePlaylist(provider.id, parsed)

        val liveCount = parsed.media.count { it.kind == MediaKind.LIVE }
        val movieCount = parsed.media.count { it.kind == MediaKind.MOVIE }
        val summary = buildString {
            append(Fmt.plural(liveCount, "canal", "canales"))
            if (movieCount > 0) append(" · ${Fmt.plural(movieCount, "película", "películas")}")
        }

        var note = ""
        if (includeEpg) {
            val epgUrl = UrlUtils.buildXmltvUrl(effective)
            if (!epgUrl.isNullOrBlank()) {
                setStage(provider.id, "Descargando guía EPG…")
                note = try {
                    val count = fetchEpg(effective, overrideUrl = epgUrl)
                    if (count > 0) "Guía EPG: ${Fmt.formatCount(count)} programas" else "La guía EPG no contiene programas"
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    "Guía EPG no disponible (${friendlyError(t)})"
                }
            }
        }
        return Outcome(summary, note)
    }

    // ---------------------------------------------------------------- EPG / on-demand details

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
            is IOException -> t.message?.takeIf { it.isNotBlank() } ?: "Error de red"
            else -> t.message?.takeIf { it.isNotBlank() } ?: "Error inesperado"
        }
    }
}
