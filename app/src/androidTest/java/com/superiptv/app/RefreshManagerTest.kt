package com.superiptv.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.UrlUtils
import com.superiptv.app.data.AppDatabase
import com.superiptv.app.data.IptvRepository
import com.superiptv.app.data.Prefs
import com.superiptv.app.data.RefreshManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@RunWith(AndroidJUnit4::class)
class RefreshManagerTest {
    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var repo: IptvRepository
    private lateinit var prefs: Prefs
    private lateinit var scope: CoroutineScope
    private lateinit var server: MockWebServer
    private lateinit var manager: RefreshManager
    private var epgXml: String = ""
    @Volatile
    private var dataNotifications: Int = 0

    @Before
    fun setUp(): Unit {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_refresh_${System.nanoTime()}.db"
        db = AppDatabase(context, dbName)
        repo = IptvRepository(db)
        prefs = Prefs(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        server = MockWebServer()
        epgXml = buildEpgXml()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                val path = url.encodedPath
                val action = url.queryParameter("action")
                val pass = url.queryParameter("password")
                return when {
                    path == "/player_api.php" && action == null -> {
                        if (pass == "s3cr3t") json(AUTH_JSON) else json("""{"user_info":{"auth":0,"message":"Invalid username or password"}}""")
                    }
                    path == "/player_api.php" && action == "get_live_categories" -> json("""[{"category_id":"1","category_name":"General"},{"category_id":"2","category_name":"Deportes"}]""")
                    path == "/player_api.php" && action == "get_live_streams" -> json(
                        """[{"num":1,"name":"La 1","stream_id":101,"stream_icon":"http://img/la1.png","epg_channel_id":"la1.es","category_id":"1"},
                            {"num":2,"name":"La 2","stream_id":102,"stream_icon":"http://img/la2.png","epg_channel_id":"la2.es","category_id":"2"}]"""
                    )
                    path == "/player_api.php" && action == "get_vod_categories" -> json("""[{"category_id":"5","category_name":"Cine"}]""")
                    path == "/player_api.php" && action == "get_vod_streams" -> json(
                        """[{"num":1,"name":"Matrix","stream_id":55,"stream_icon":"http://img/matrix.jpg","rating":"8.7","category_id":"5","container_extension":"mkv","added":"1700000000"}]"""
                    )
                    path == "/player_api.php" && action == "get_series_categories" -> json("""[{"category_id":"9","category_name":"Drama"}]""")
                    path == "/player_api.php" && action == "get_series" -> json(
                        """[{"num":1,"name":"The Bear","series_id":77,"cover":"http://img/bear.jpg","plot":"Cocina","genre":"Drama","releaseDate":"2022-06-23","rating":"8.6","category_id":"9"}]"""
                    )
                    path == "/player_api.php" && action == "get_series_info" -> json(
                        """{"seasons":[{"season_number":1,"name":"Temporada 1"}],"episodes":{"1":[
                            {"id":"901","episode_num":1,"title":"Piloto","season":1,"container_extension":"mkv","info":{"duration_secs":1800,"plot":"Empieza"}},
                            {"id":"902","episode_num":2,"title":"Segundo","season":1,"container_extension":"mp4","info":{"duration_secs":1700}}]}}"""
                    )
                    path == "/player_api.php" && action == "get_vod_info" -> json(
                        """{"info":{"plot":"Sinopsis completa","genre":"Ciencia ficción","duration_secs":8160,"releaseDate":"1999-03-31","rating":"8.7","movie_image":"http://img/matrix.jpg"}}"""
                    )
                    path == "/player_api.php" && action == "get_live_categories_broken" -> MockResponse().setResponseCode(500)
                    path == "/xmltv.php" || path == "/epg.xml" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/xml; charset=utf-8").setBody(epgXml)
                    path == "/list.m3u" -> MockResponse().setResponseCode(200).setHeader("Content-Type", "audio/x-mpegurl").setBody(
                        """
                        #EXTM3U url-tvg="${server.url("/epg.xml")}"
                        #EXTINF:-1 tvg-id="la1.es" group-title="General",La 1
                        http://stream.example/la1.m3u8
                        #EXTINF:-1 tvg-id="la2.es" group-title="General",La 2
                        http://stream.example/la2.m3u8
                        #EXTINF:-1 group-title="Cine",Matrix
                        http://stream.example/movie.mp4
                        """.trimIndent()
                    )
                    path == "/list-no-epg.m3u" -> MockResponse().setResponseCode(200).setBody(
                        "#EXTM3U\n#EXTINF:-1 group-title=\"General\",Solo Un Canal\nhttp://stream.example/uno.m3u8\n"
                    )
                    path == "/big.m3u" -> {
                        val sb = StringBuilder(200_000)
                        sb.append("#EXTM3U\n")
                        for (i in 1..1200) {
                            sb.append("#EXTINF:-1 group-title=\"G${i % 3}\",Live $i\nhttp://stream.example/live/$i.m3u8\n")
                        }
                        for (i in 1..5) {
                            sb.append("#EXTINF:-1 group-title=\"Cine\",Movie $i\nhttp://stream.example/movie/$i.mp4\n")
                        }
                        for (i in 1..700) {
                            sb.append("#EXTINF:-1 group-title=\"Series\",Show S01E$i\nhttp://stream.example/series/$i.mp4\n")
                        }
                        MockResponse().setResponseCode(200).setBody(sb.toString())
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        manager = RefreshManager(
            context = context, repo = repo, prefs = prefs, scope = scope,
            client = RefreshManager.defaultClient(), onDataChanged = { dataNotifications++ }
        )
    }

    @After
    fun tearDown(): Unit {
        scope.cancel()
        runCatching { server.shutdown() }
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun json(body: String): MockResponse =
        MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json; charset=utf-8").setBody(body)

    private fun baseUrl(): String = UrlUtils.normalizeServerUrl(server.url("/").toString())

    private fun buildEpgXml(): String {
        val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="la1.es"><display-name>La 1 HD</display-name></channel>
              <channel id="la2.es"><display-name>La 2</display-name></channel>
              <programme start="${now.minusMinutes(15).format(fmt)}" stop="${now.plusMinutes(45).format(fmt)}" channel="la1.es">
                <title>Directo</title><desc>Programa en curso</desc><category>Informativo</category>
              </programme>
              <programme start="${now.plusMinutes(45).format(fmt)}" stop="${now.plusMinutes(105).format(fmt)}" channel="la1.es">
                <title>Siguiente</title>
              </programme>
              <programme start="${now.minusMinutes(15).format(fmt)}" stop="${now.plusMinutes(45).format(fmt)}" channel="la2.es">
                <title>Documental</title>
              </programme>
            </tv>
        """.trimIndent()
    }

    private suspend fun awaitFinished(providerId: Long): com.superiptv.app.core.RefreshState = withTimeout(180_000L) {
        manager.states.map { it[providerId] }.filterNotNull()
            .first { !it.active && (it.stage == "Listo" || it.error.isNotBlank()) }
    }

    private suspend fun insertXtream(password: String = "s3cr3t"): Long = repo.insertProvider(
        Provider(name = "Demo Xtream", type = ProviderType.XTREAM, url = baseUrl(), username = "user", password = password)
    )

    @Test
    fun xtreamRefreshLoadsLiveVodSeriesAndEpg(): Unit = runBlocking {
        val id = insertXtream()
        manager.refresh(id, includeEpg = true)
        val state = awaitFinished(id)
        assertTrue("Unexpected error: ${state.error}", state.error.isEmpty())
        assertEquals("Listo", state.stage)
        assertTrue(state.note.contains("Guía EPG"))

        val provider = repo.getProvider(id)!!
        assertEquals("ok", provider.status)
        assertEquals(2, provider.liveCount)
        assertEquals(1, provider.movieCount)
        assertEquals(1, provider.seriesCount)
        assertEquals("m3u8", provider.streamFormat)
        assertEquals("m3u8,ts", provider.allowedFormats)
        assertEquals(1893456000_000L, provider.expiresAt)
        assertEquals(2, provider.maxConnections)
        assertTrue(provider.lastRefresh > 0)
        assertTrue(provider.statusMessage.contains("2 canales"))

        val liveCats = repo.getCategoriesWithCounts(id, CategoryKind.LIVE)
        assertEquals(listOf("General", "Deportes"), liveCats.map { it.name })
        assertEquals(1, liveCats.first { it.name == "General" }.count)
        assertEquals(1, liveCats.first { it.name == "Deportes" }.count)
        val vodCats = repo.getCategoriesWithCounts(id, CategoryKind.VOD)
        assertEquals(listOf("Cine" to 1), vodCats.map { it.name to it.count })
        val live = repo.getLiveChannels(id)
        assertEquals(listOf("La 1", "La 2"), live.map { it.name })
        assertEquals("LA1.ES", live[0].epgId)
        assertEquals(101L, live[0].streamId.toLong())

        val nowNext = repo.getNowNext(id, "LA1.ES", System.currentTimeMillis())
        assertEquals("Directo", nowNext.now?.title)
        assertEquals("Siguiente", nowNext.next?.title)

        // Lazy movie enrichment
        val movie = repo.getCatalogItems(id, MediaKind.MOVIE, null).first()
        val prov = repo.getProvider(id)!!
        assertTrue(manager.fetchVodDetails(prov, movie))
        val enriched = repo.getMediaById(movie.id)!!
        assertEquals("Sinopsis completa", enriched.plot)
        assertEquals("Ciencia ficción", enriched.genre)
        assertEquals(8160, enriched.durationSec)
        assertEquals("1999", enriched.year)

        // Lazy series episodes
        val series = repo.getCatalogItems(id, MediaKind.SERIES, null).first()
        assertEquals(2, manager.fetchSeriesEpisodes(prov, series))
        val eps = repo.getSeriesEpisodes(id, series.remoteId)
        assertEquals(listOf("Piloto", "Segundo"), eps.map { it.name })
        assertEquals("mkv", eps[0].streamExt)
        assertEquals(1800, eps[0].durationSec)
        assertEquals("901", eps[0].streamId)
        assertEquals("series", "series")
    }

    @Test
    fun wrongCredentialsSurfaceClearErrorAndKeepProvider(): Unit = runBlocking {
        val id = insertXtream(password = "incorrecta")
        manager.refresh(id, includeEpg = false)
        val state = awaitFinished(id)
        assertTrue(state.error.contains("Invalid username or password") || state.error.contains("Usuario o contraseña incorrectos"))
        val provider = repo.getProvider(id)!!
        assertEquals("error", provider.status)
        assertEquals(state.error, provider.statusMessage)
        assertEquals(0, provider.liveCount)
    }

    @Test
    fun m3uUrlDiscoversHeaderEpgAndImportsIt(): Unit = runBlocking {
        val id = repo.insertProvider(
            Provider(name = "M3U", type = ProviderType.M3U_URL, url = server.url("/list.m3u").toString())
        )
        manager.refresh(id, includeEpg = true)
        val state = awaitFinished(id)
        assertTrue("Unexpected error: ${state.error}", state.error.isEmpty())
        val provider = repo.getProvider(id)!!
        assertEquals(server.url("/epg.xml").toString(), provider.epgUrl)
        assertEquals(2, provider.liveCount)
        assertEquals(1, provider.movieCount)
        assertEquals("ok", provider.status)
        assertTrue(state.note.contains("Guía EPG"))

        val channels = repo.getLiveChannels(id)
        assertEquals(listOf("La 1", "La 2"), channels.map { it.name })
        val la2 = channels.first { it.name == "La 1" }
        assertEquals("Directo", repo.getNowNext(id, la2.epgId, System.currentTimeMillis()).now?.title)
        val movies = repo.getCatalogItems(id, MediaKind.MOVIE, null)
        assertEquals(listOf("Matrix"), movies.map { it.name })
        assertEquals("mp4", movies[0].streamExt)
        assertEquals(listOf("Cine"), repo.getCategoriesWithCounts(id, CategoryKind.VOD).map { it.name })
    }

    @Test
    fun localM3uFileRefreshesWithoutEpg(): Unit = runBlocking {
        val file = File(context.cacheDir, "test_local_${System.nanoTime()}.m3u")
        file.writeText(
            "#EXTM3U\n#EXTINF:-1 tvg-id=\"x\" group-title=\"General\",Canal Local A\nhttp://local/a.m3u8\n" +
                "#EXTINF:-1 group-title=\"General\",Canal Local B\nhttp://local/b.ts\n"
        )
        val id = repo.insertProvider(Provider(name = "Archivo", type = ProviderType.M3U_FILE, url = file.absolutePath))
        manager.refresh(id, includeEpg = false)
        val state = awaitFinished(id)
        assertTrue("Unexpected error: ${state.error}", state.error.isEmpty())
        val provider = repo.getProvider(id)!!
        assertEquals(2, provider.liveCount)
        assertEquals("ok", provider.status)
        assertTrue(provider.lastRefresh > 0)
        assertEquals(listOf("Canal Local A", "Canal Local B"), repo.getLiveChannels(id).map { it.name })
        file.delete()
    }

    @Test
    fun missingHttpResourceReturnsHttp404Error(): Unit = runBlocking {
        val id = repo.insertProvider(
            Provider(name = "Mala URL", type = ProviderType.M3U_URL, url = server.url("/does-not-exist.m3u").toString())
        )
        manager.refresh(id, includeEpg = false)
        val state = awaitFinished(id)
        assertTrue(state.error.contains("404"))
        assertEquals("error", repo.getProvider(id)!!.status)
    }

    @Test
    fun m3uWithoutEpgCompletesWithoutNote(): Unit = runBlocking {
        val id = repo.insertProvider(
            Provider(name = "Sin EPG", type = ProviderType.M3U_URL, url = server.url("/list-no-epg.m3u").toString())
        )
        manager.refresh(id, includeEpg = true)
        val state = awaitFinished(id)
        assertTrue(state.error.isEmpty())
        assertEquals("", state.note)
        assertEquals(1, repo.getProvider(id)!!.liveCount)
    }

    @Test
    fun bigM3uStreamsSkipsSeriesEpisodesAndPublishesProgressively(): Unit = runBlocking {
        val id = repo.insertProvider(
            Provider(name = "Big M3U", type = ProviderType.M3U_URL, url = server.url("/big.m3u").toString())
        )
        manager.refresh(id, includeEpg = false)
        val state = awaitFinished(id)
        assertTrue("Unexpected error: ${state.error}", state.error.isEmpty())
        val provider = repo.getProvider(id)!!
        assertEquals(1200, provider.liveCount)
        assertEquals(5, provider.movieCount)
        assertEquals(0, provider.seriesCount)
        assertTrue(provider.statusMessage.contains("700 episodios de series omitidos"))
        assertTrue("Expected progressive notifications, got $dataNotifications", dataNotifications >= 2)

        // Paged reads only materialise the requested window.
        val livePage = repo.getLiveChannels(id, IptvRepository.SCOPE_ALL, limit = 120, offset = 0)
        assertEquals(120, livePage.size)
        assertEquals(120, repo.getLiveChannels(id, IptvRepository.SCOPE_ALL, limit = 120, offset = 1080).size)
        assertEquals(5, repo.getCatalogItems(id, MediaKind.MOVIE, null, limit = 50, offset = 0).size)
        assertEquals(3, repo.getCategoriesWithCounts(id, CategoryKind.LIVE).size)
    }

    companion object {
        private const val AUTH_JSON =
            """{"user_info":{"username":"user","password":"s3cr3t","auth":1,"status":"Active","exp_date":"1893456000","max_connections":"2","active_cons":"0","allowed_output_formats":["m3u8","ts"]},"server_info":{"url":"localhost","port":"8080"}}"""
    }
}
