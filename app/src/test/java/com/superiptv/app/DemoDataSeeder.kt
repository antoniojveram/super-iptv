package com.superiptv.app

import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.ParsedPlaylist
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.XtreamParser
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Seeds the Robolectric database with a complete demo catalog + EPG. */
object DemoDataSeeder {
    private fun waitUntil(timeoutMs: Long = 6000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(25)
    }

    private suspend fun clearSuspend() {
        val repo = AppGraph.repo
        repo.getProviders().forEach { repo.deleteProvider(it.id) }
        AppGraph.setActiveProvider(0L)
        AppGraph.notifyLibraryChanged()
    }

    /** Removes every provider (clean state for onboarding screenshots and deterministic tests). */
    fun clearAll() {
        runBlocking { clearSuspend() }
        waitUntil { AppGraph.providers.value.isEmpty() }
    }

    fun seed(): Long = runBlocking {
        clearSuspend()
        waitUntil { AppGraph.providers.value.isEmpty() }
        val repo = AppGraph.repo
        val artBase = "http://127.0.0.1:8765"
        val pid = repo.insertProvider(
            Provider(
                name = "Demo Xtream", type = ProviderType.XTREAM, url = "http://127.0.0.1:8765",
                username = "demo", password = "demo123"
            )
        )
        val cats = listOf(
            ParsedCategory(CategoryKind.LIVE, "1", "General", 0),
            ParsedCategory(CategoryKind.LIVE, "2", "Deportes", 1),
            ParsedCategory(CategoryKind.LIVE, "3", "Cine", 2),
            ParsedCategory(CategoryKind.LIVE, "4", "Noticias", 3),
            ParsedCategory(CategoryKind.LIVE, "5", "Música", 4),
            ParsedCategory(CategoryKind.VOD, "10", "Cine", 0),
            ParsedCategory(CategoryKind.VOD, "11", "Acción y aventuras", 1),
            ParsedCategory(CategoryKind.VOD, "12", "Ciencia ficción", 2),
            ParsedCategory(CategoryKind.SERIES, "20", "Drama", 0),
            ParsedCategory(CategoryKind.SERIES, "21", "Misterio", 1),
            ParsedCategory(CategoryKind.SERIES, "22", "Thriller", 2),
        )
        val media = ArrayList<ParsedMedia>()
        val channels = listOf(
            Triple(101, "La 1", "la1.es") to Pair("1", "ch101"),
            Triple(102, "La 2", "la2.es") to Pair("1", "ch102"),
            Triple(103, "Deportes 1", "dep1.es") to Pair("2", "ch103"),
            Triple(104, "Cine 24h", "cine.es") to Pair("3", "ch104"),
            Triple(105, "Noticias 24", "news.es") to Pair("4", "ch105"),
            Triple(106, "Música TV", "music.es") to Pair("5", "ch106"),
        )
        channels.forEachIndexed { i, (a, b) ->
            media.add(
                ParsedMedia(
                    kind = MediaKind.LIVE, remoteId = a.first.toString(), streamId = a.first.toString(),
                    categoryKind = CategoryKind.LIVE, categoryRemoteId = b.first, name = a.second,
                    logo = "$artBase/logos/${b.second}.png", epgId = a.third, sortOrder = i, channelNumber = i + 1,
                )
            )
        }
        val movies = listOf(
            Triple(55, "Matrix", "m55") to Triple("10", "1999", "8.7"),
            Triple(56, "Dune", "m56") to Triple("12", "2021", "8.0"),
            Triple(57, "Interstellar", "m57") to Triple("12", "2014", "8.7"),
            Triple(58, "Origen", "m58") to Triple("11", "2010", "8.8"),
            Triple(59, "Gladiator", "m59") to Triple("11", "2000", "8.5"),
            Triple(60, "Blade Runner", "m60") to Triple("12", "1982", "8.1"),
        )
        val genres = listOf("Ciencia ficción", "Ciencia ficción", "Ciencia ficción", "Acción", "Acción", "Ciencia ficción")
        movies.forEachIndexed { i, (a, b) ->
            media.add(
                ParsedMedia(
                    kind = MediaKind.MOVIE, remoteId = a.first.toString(), streamId = a.first.toString(),
                    categoryKind = CategoryKind.VOD, categoryRemoteId = b.first, name = a.second,
                    logo = "$artBase/posters/${a.third}.jpg", streamExt = "mp4", rating = b.third, year = b.second,
                    plot = "Sinopsis de demostración para ${a.second}. Una historia apasionante con imagen y sonido de prueba.",
                    genre = genres[i], durationSec = 5400 + i * 600, sortOrder = i,
                )
            )
        }
        val series = listOf(
            Triple(77, "The Bear", "s77") to Triple("20", "2022", "8.6"),
            Triple(78, "Severance", "s78") to Triple("21", "2022", "8.7"),
            Triple(79, "La Casa de Papel", "s79") to Triple("22", "2017", "8.2"),
            Triple(80, "Dark", "s80") to Triple("21", "2017", "8.7"),
        )
        series.forEachIndexed { i, (a, b) ->
            media.add(
                ParsedMedia(
                    kind = MediaKind.SERIES, remoteId = a.first.toString(), categoryKind = CategoryKind.SERIES,
                    categoryRemoteId = b.first, name = a.second, logo = "$artBase/posters/${a.third}.jpg",
                    rating = b.third, year = b.second,
                    genre = if (i == 3 || i == 1) "Misterio" else if (i == 2) "Thriller" else "Drama",
                    plot = "Sinopsis de demostración de ${a.second}. Una serie imprescindible con varios episodios por temporada.",
                    sortOrder = i,
                )
            )
        }
        repo.replacePlaylist(pid, ParsedPlaylist(cats, media))

        val show = repo.getCatalogItems(pid, MediaKind.SERIES, null).first { it.remoteId == "77" }
        val info = XtreamParser.parseSeriesInfo(
            JSONObject(
                """{"seasons":[{"season_number":1,"name":"Temporada 1"},{"season_number":2,"name":"Temporada 2"}],
                   "episodes":{
                     "1":[{"id":"901","episode_num":1,"title":"Piloto","season":1,"container_extension":"mp4","info":{"duration_secs":600,"plot":"Carmy hereda la sandwichería de su hermano."}},
                          {"id":"902","episode_num":2,"title":"Hands","season":1,"container_extension":"mp4","info":{"duration_secs":600,"plot":"El equipo intenta mantener el ritmo en una mañana complicada."}}],
                     "2":[{"id":"903","episode_num":1,"title":"Beef","season":2,"container_extension":"mp4","info":{"duration_secs":600,"plot":"La tensión crece en la cocina."}},
                          {"id":"904","episode_num":2,"title":"Pop","season":2,"container_extension":"mp4","info":{"duration_secs":600,"plot":"Una noche especial pone a prueba al restaurante."}}]
                   }}"""
            ),
            show.remoteId, show.logo
        )
        repo.upsertEpisodes(pid, show.remoteId, info.episodes)

        val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        val base = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2).withMinute(0).withSecond(0).withNano(0)
        val epgIds = listOf(
            "la1.es" to "La 1", "la2.es" to "La 2", "dep1.es" to "Deportes 1",
            "cine.es" to "Cine 24h", "news.es" to "Noticias 24", "music.es" to "Música TV"
        )
        val titles = mapOf(
            "la1.es" to listOf("Telediario", "España directo", "La hora de la verdad", "Cine de tarde", "Aquí la Tierra"),
            "la2.es" to listOf("Saber y ganar", "Documental: Grandes viajes", "La 2 Noticias", "Cultura viva", "Cine clásico"),
            "dep1.es" to listOf("Fútbol en directo", "Previa Champions", "Baloncesto: Liga", "Análisis deportivo", "Tenis: Grand Slam"),
            "cine.es" to listOf("Matrix", "Dune", "Interstellar", "Origen", "Gladiator"),
            "news.es" to listOf("Noticias 24h", "Economía al día", "Mesa de análisis", "Última hora", "El tiempo"),
            "music.es" to listOf("Éxitos del momento", "Top 40", "Clásicos del rock", "Acústico en directo", "Latin hits"),
        )
        val xml = StringBuilder("<tv>")
        epgIds.forEach { (id, name) -> xml.append("""<channel id="$id"><display-name>$name</display-name></channel>""") }
        epgIds.forEachIndexed { ci, (id, _) ->
            val list = titles[id]!!
            for (i in 0 until 12) {
                val st = base.plusHours(i.toLong())
                val en = base.plusHours((i + 1).toLong())
                val title = list[(i + ci * 2) % list.size]
                xml.append(
                    """<programme start="${st.format(fmt)}" stop="${en.format(fmt)}" channel="$id"><title>$title</title>""" +
                        """<desc>$title en ${epgIds[ci].second}. Programa de demostración con información completa de la guía EPG.</desc><category>General</category></programme>"""
                )
            }
        }
        xml.append("</tv>")
        val epgCount = repo.importEpg(pid, ByteArrayInputStream(xml.toString().toByteArray()))

        repo.finishRefresh(
            pid, System.currentTimeMillis(),
            "6 canales · 6 películas · 4 series · Guía EPG: $epgCount programas"
        )
        AppGraph.setActiveProvider(pid)
        AppGraph.notifyLibraryChanged()
        waitUntil { AppGraph.providers.value.any { it.id == pid } }
        pid
    }
}
