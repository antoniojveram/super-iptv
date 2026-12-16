package com.superiptv.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.M3uParser
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.ParsedPlaylist
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.UrlUtils
import com.superiptv.app.core.XtreamParser
import com.superiptv.app.data.AppDatabase
import com.superiptv.app.data.Crypto
import com.superiptv.app.data.IptvRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var repo: IptvRepository

    @Before
    fun setUp(): Unit {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_repo_${System.nanoTime()}.db"
        db = AppDatabase(context, dbName)
        repo = IptvRepository(db)
    }

    @After
    fun tearDown(): Unit {
        db.close()
        context.deleteDatabase(dbName)
    }

    private suspend fun addProvider(type: ProviderType = ProviderType.XTREAM, password: String = "s3cr3t/1"): Long =
        repo.insertProvider(
            Provider(
                name = "Prueba", type = type, url = "http://demo.example:8080",
                username = "user", password = password, epgUrl = "", userAgent = "UA/1.0"
            )
        )

    private fun parseM3u(text: String) = M3uParser().parse(BufferedReader(StringReader(text)))

    @Test
    fun providerCrudEncryptsPasswordAndPreservesItWhenEditing(): Unit = runBlocking {
        val id = addProvider()
        val loaded = repo.getProvider(id)!!
        assertEquals("s3cr3t/1", loaded.password)
        assertEquals("UA/1.0", loaded.userAgent)

        // Raw database value must not contain the plain password
        db.readableDatabase.rawQuery("SELECT password FROM providers WHERE id = ?", arrayOf(id.toString())).use { c ->
            c.moveToFirst()
            val stored = c.getString(0)
            assertFalse(stored.contains("s3cr3t"))
            assertTrue(stored.startsWith("v1:"))
        }
        assertEquals("s3cr3t/1", Crypto.decrypt(db.readableDatabase.rawQuery("SELECT password FROM providers WHERE id = ?", arrayOf(id.toString())).use { it.moveToFirst(); it.getString(0) }))

        repo.updateProviderConfig(id, "Nuevo nombre", ProviderType.XTREAM, "http://otro:8080", "user2", null, "http://epg/x.xml", "")
        val edited = repo.getProvider(id)!!
        assertEquals("Nuevo nombre", edited.name)
        assertEquals("s3cr3t/1", edited.password)
        assertEquals("http://otro:8080", edited.url)
        assertEquals("http://epg/x.xml", edited.epgUrl)

        repo.updateProviderConfig(id, "Nuevo nombre", ProviderType.XTREAM, "http://otro:8080", "user2", "nueva", "", "")
        assertEquals("nueva", repo.getProvider(id)!!.password)
    }

    @Test
    fun m3uPlaylistRefreshPreservesFavoritesAndIds(): Unit = runBlocking {
        val pid = addProvider(ProviderType.M3U_URL)
        val first = parseM3u(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="c1" group-title="General",Canal Uno
            http://s/1.m3u8
            #EXTINF:-1 tvg-id="c2" group-title="General",Canal Dos
            http://s/2.m3u8
            #EXTINF:-1 group-title="Deportes",Deporte 1
            http://s/3.m3u8
            #EXTINF:-1 group-title="Cine",Película Test
            http://s/movie/10.mp4
            """.trimIndent()
        )
        repo.replacePlaylist(pid, first)
        var live = repo.getLiveChannels(pid)
        assertEquals(3, live.size)
        assertEquals(1, repo.getCatalogItems(pid, MediaKind.MOVIE, null).size)
        val cats = repo.getCategoriesWithCounts(pid, CategoryKind.LIVE)
        assertEquals(listOf("General" to 2, "Deportes" to 1), cats.map { it.name to it.count })
        val vodCats = repo.getCategoriesWithCounts(pid, CategoryKind.VOD)
        assertEquals(listOf("Cine" to 1), vodCats.map { it.name to it.count })
        val canalDos = live.first { it.name == "Canal Dos" }
        assertTrue(repo.toggleFavorite(canalDos.id))
        assertEquals(1, repo.getLiveChannels(pid, IptvRepository.SCOPE_FAVORITES).size)

        // Refresh: Canal Dos changes URL/name slightly but keeps identity; Deporte 1 removed; Canal Tres added
        val second = parseM3u(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="c1" group-title="General",Canal Uno
            http://s/1b.m3u8
            #EXTINF:-1 tvg-id="c2" group-title="General",Canal Dos HD
            http://s/2b.m3u8?token=xyz
            #EXTINF:-1 tvg-id="c3" group-title="General",Canal Tres
            http://s/4.m3u8
            """.trimIndent()
        )
        repo.replacePlaylist(pid, second)
        live = repo.getLiveChannels(pid)
        assertEquals(3, live.size)
        assertEquals(setOf("Canal Uno", "Canal Dos HD", "Canal Tres"), live.map { it.name }.toSet())
        val refreshedDos = live.first { it.name == "Canal Dos HD" }
        assertEquals(canalDos.id, refreshedDos.id)
        assertTrue("Favorite must survive refresh", refreshedDos.favorite)
        // Movie category/items are removed because they were not in the new playlist
        assertTrue(repo.getCatalogItems(pid, MediaKind.MOVIE, null).isEmpty())
        assertTrue(repo.getCategoriesWithCounts(pid, CategoryKind.VOD).isEmpty())
        assertEquals(listOf("General"), repo.getCategoriesWithCounts(pid, CategoryKind.LIVE).map { it.name })
        // Category id of "General" is preserved across refresh
        assertEquals(cats.first { it.name == "General" }.id, repo.getCategoriesWithCounts(pid, CategoryKind.LIVE).first().id)
    }

    @Test
    fun xtreamParsingAndEpisodesSearchAndHistory(): Unit = runBlocking {
        val pid = addProvider()
        val live = XtreamParser.parseLiveStreams(
            JSONArray("""[{"num":1,"name":"La 1","stream_id":101,"stream_icon":"http://i/1.png","epg_channel_id":"la1.es","category_id":"1"},
                          {"num":2,"name":"La 2","stream_id":102,"stream_icon":"http://i/2.png","epg_channel_id":"la2.es","category_id":"1"}]""")
        )
        val vod = XtreamParser.parseVodStreams(JSONArray("""[{"name":"Matrix 100%","stream_id":55,"category_id":"5","container_extension":"mkv","rating":"8.7","year":"1999"}]"""))
        val series = XtreamParser.parseSeries(JSONArray("""[{"name":"The Bear","series_id":77,"cover":"http://c.jpg","category_id":"9","plot":"Cocina"}]"""))
        val cats = XtreamParser.parseCategories(JSONArray("""[{"category_id":"1","category_name":"General"},{"category_id":"5","category_name":"Cine"}]"""), CategoryKind.LIVE) +
            XtreamParser.parseCategories(JSONArray("""[{"category_id":"5","category_name":"Cine"}]"""), CategoryKind.VOD) +
            XtreamParser.parseCategories(JSONArray("""[{"category_id":"9","category_name":"Drama"}]"""), CategoryKind.SERIES)
        val orphan = series[0].copy(remoteId = "88", name = "Serie Huérfana", categoryRemoteId = "99999")
        repo.replacePlaylist(pid, com.superiptv.app.core.ParsedPlaylist(cats, live + vod + series + orphan))

        assertEquals(2, repo.getLiveChannels(pid).size)
        val movies = repo.getCatalogItems(pid, MediaKind.MOVIE, null)
        assertEquals(1, movies.size)
        assertEquals("Matrix 100%", movies[0].name)
        assertEquals("mkv", movies[0].streamExt)
        // A media item whose category was not returned by the server goes to a synthetic fallback
        assertTrue(repo.getCategoriesWithCounts(pid, CategoryKind.SERIES).any { it.name == "Otras series" })

        // Series episodes: lazy upsert and refresh keeps IDs and resume positions
        val seriesList = repo.getCatalogItems(pid, MediaKind.SERIES, null)
        val show = seriesList.first { it.remoteId == "77" }
        val info = XtreamParser.parseSeriesInfo(
            JSONObject("""{"episodes":{"1":[{"id":"901","episode_num":1,"title":"Piloto","season":1,"container_extension":"mkv","info":{"duration_secs":1800,"plot":"Inicio"}},
                                                 {"id":"902","episode_num":2,"title":"Segundo","season":1,"container_extension":"mp4","info":{"duration_secs":1700}}]}}"""),
            show.remoteId, show.logo
        )
        repo.upsertEpisodes(pid, show.remoteId, info.episodes)
        var eps = repo.getSeriesEpisodes(pid, show.remoteId)
        assertEquals(2, eps.size)
        assertEquals("Piloto", eps[0].name)
        assertEquals(300_000L, repo.recordProgress(eps[0].id, pid, 300_000, 1_800_000))
        assertEquals(300_000, repo.getHistory(eps[0].id)!!.positionMs)

        val info2 = XtreamParser.parseSeriesInfo(
            JSONObject("""{"episodes":{"1":[{"id":"901","episode_num":1,"title":"Piloto (remaster)","season":1,"container_extension":"mkv","info":{"duration_secs":1800}}],
                                         "2":[{"id":"903","episode_num":1,"title":"T2E1","season":2,"container_extension":"mp4"}]}}"""),
            show.remoteId, show.logo
        )
        repo.upsertEpisodes(pid, show.remoteId, info2.episodes)
        eps = repo.getSeriesEpisodes(pid, show.remoteId)
        assertEquals(2, eps.size)
        val ep1 = eps.first { it.season == 1 }
        assertEquals("Piloto (remaster)", ep1.name)
        assertEquals(300_000, repo.getHistory(ep1.id)!!.positionMs)
        assertEquals(2, eps.map { it.season }.distinct().size)

        // Search with LIKE wildcard characters escaped
        val search = repo.search(pid, "100%")
        assertEquals(1, search.size)
        assertEquals("Matrix 100%", search[0].name)
        assertTrue(repo.search(pid, "inexistente").isEmpty())

        // History: recent live channels ordered by last watched
        val ch1 = repo.getLiveChannels(pid).first { it.name == "La 1" }
        val ch2 = repo.getLiveChannels(pid).first { it.name == "La 2" }
        repo.recordLiveWatch(ch1.id, pid, 1_000)
        repo.recordLiveWatch(ch2.id, pid, 2_000)
        assertEquals(listOf("La 2", "La 1"), repo.getLiveChannels(pid, IptvRepository.SCOPE_RECENT).map { it.name })
        assertEquals(2, repo.getLiveCounts(pid).recent)
    }

    @Test
    fun epgImportMatchesAliasesComputesNowNextAndRollsBackOnError(): Unit = runBlocking {
        val pid = addProvider(ProviderType.M3U_URL)
        repo.replacePlaylist(pid, parseM3u("""
            #EXTM3U
            #EXTINF:-1 tvg-id="la1.es" group-title="General",La 1
            http://s/1.m3u8
            #EXTINF:-1 group-title="General",La 2 HD
            http://s/2.m3u8
            #EXTINF:-1 group-title="General",Sin EPG
            http://s/3.m3u8
        """.trimIndent()))

        val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val currentStart = now.minusMinutes(20).format(fmt)
        val currentEnd = now.plusMinutes(40).format(fmt)
        val nextStart = now.plusMinutes(40).format(fmt)
        val nextEnd = now.plusMinutes(100).format(fmt)
        val xml = """
            <tv>
              <channel id="la1.es"><display-name>La 1 HD</display-name></channel>
              <channel id="la2.es"><display-name>La 2</display-name></channel>
              <programme start="$currentStart" stop="$currentEnd" channel="la1.es"><title>Telediario</title><desc>Noticias</desc><category>Informativo</category></programme>
              <programme start="$nextStart" stop="$nextEnd" channel="la1.es"><title>El tiempo</title></programme>
              <programme start="$currentStart" stop="$currentEnd" channel="la2.es"><title>Cultura</title></programme>
            </tv>
        """.trimIndent()
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(xml.toByteArray()) }
        val count = repo.importEpg(pid, ByteArrayInputStream(bos.toByteArray()))
        assertEquals(3, count)

        val channels = repo.getLiveChannels(pid)
        val la1 = channels.first { it.name == "La 1" }
        val la2 = channels.first { it.name == "La 2 HD" }
        assertEquals("LA2.ES", la2.epgId) // matched by normalized display name + stripped "HD"

        val nowMs = System.currentTimeMillis()
        val nn1 = repo.getNowNext(pid, la1.epgId, nowMs)
        assertEquals("Telediario", nn1.now?.title)
        assertEquals("El tiempo", nn1.next?.title)
        assertEquals("Noticias", nn1.now?.desc)
        val nn2 = repo.getNowNext(pid, la2.epgId, nowMs)
        assertEquals("Cultura", nn2.now?.title)
        assertNull(nn2.next)

        val map = repo.getNowNextMap(pid, nowMs)
        assertEquals("Telediario", map[la1.epgId]?.now?.title)
        assertEquals("Cultura", map[la2.epgId]?.now?.title)
        assertNull(map[channels.first { it.name == "Sin EPG" }.epgId])

        val window = repo.getProgramsInWindow(pid, now.minusHours(1).toInstant().toEpochMilli(), now.plusHours(3).toInstant().toEpochMilli())
        assertEquals(2, window[la1.epgId]?.size)
        assertEquals(1, window[la2.epgId]?.size)

        // Invalid XML must roll back and keep the previous EPG intact
        var failed = false
        try {
            repo.importEpg(pid, ByteArrayInputStream("<tv><programme start=\"bad\"".toByteArray()))
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(3, repo.getEpgCount(pid))
        assertNotNull(repo.getNowNext(pid, la1.epgId, nowMs).now)
    }

    @Test
    fun deletingProviderCascadesEverything(): Unit = runBlocking {
        val pid = addProvider(ProviderType.M3U_URL)
        repo.replacePlaylist(pid, parseM3u("#EXTM3U\n#EXTINF:-1 group-title=\"G\",Canal\nhttp://s/1.m3u8\n"))
        val ch = repo.getLiveChannels(pid).first()
        repo.toggleFavorite(ch.id)
        repo.recordLiveWatch(ch.id, pid)
        repo.importEpg(pid, ByteArrayInputStream("<tv></tv>".toByteArray()))
        repo.deleteProvider(pid)
        assertNull(repo.getProvider(pid))
        assertTrue(repo.getLiveChannels(pid).isEmpty())
        assertNull(repo.getMediaById(ch.id))
        assertEquals(0, repo.getEpgCount(pid))
    }

    @Test
    fun progressiveWriterPublishesBatchesAndPreservesFavoritesAcrossSyncs(): Unit = runBlocking {
        val pid = addProvider(ProviderType.M3U_URL)
        fun live(id: String, name: String) = ParsedMedia(
            kind = MediaKind.LIVE, remoteId = id, streamId = id, categoryKind = CategoryKind.LIVE,
            categoryRemoteId = "General", name = name, sortOrder = id.hashCode(),
        )
        // First sync
        val w1 = repo.openPlaylistWriter(pid, 1001L)
        w1.addCategories(listOf(ParsedCategory(CategoryKind.LIVE, "General", "General", 0)))
        w1.writeBatch(listOf(live("a", "Canal A"), live("b", "Canal B")))
        w1.finish()
        w1.close()
        val a = repo.getLiveChannels(pid).first { it.remoteId == "a" }
        assertTrue(repo.toggleFavorite(a.id))

        // Second sync is interrupted after writing a batch: previous rows must still be visible.
        val w2 = repo.openPlaylistWriter(pid, 2002L)
        w2.writeBatch(listOf(live("a", "Canal A renovado"), live("c", "Canal C")))
        w2.close() // no finish(): simulates an interrupted progressive import
        val mid = repo.getLiveChannels(pid)
        assertEquals(setOf("Canal A renovado", "Canal B", "Canal C"), mid.map { it.name }.toSet())
        val aMid = mid.first { it.remoteId == "a" }
        assertEquals(a.id, aMid.id)
        assertTrue("Favorite must survive update-in-place", aMid.favorite)

        // Third sync completes and removes stale "b".
        val w3 = repo.openPlaylistWriter(pid, 3003L)
        w3.writeBatch(listOf(live("a", "Canal A"), live("c", "Canal C")))
        w3.finish()
        w3.close()
        val final = repo.getLiveChannels(pid)
        assertEquals(setOf("Canal A", "Canal C"), final.map { it.name }.toSet())
        assertEquals(a.id, final.first { it.remoteId == "a" }.id)
        assertTrue(final.first { it.remoteId == "a" }.favorite)
    }

    @Test
    fun pagedQueriesAndBoundedEpgLookupsOnlyTouchRequestedWindow(): Unit = runBlocking {
        val pid = addProvider(ProviderType.M3U_URL)
        val media = ArrayList<ParsedMedia>()
        for (i in 0 until 350) {
            media.add(
                ParsedMedia(
                    kind = MediaKind.LIVE, remoteId = "live$i", streamId = "live$i", categoryKind = CategoryKind.LIVE,
                    categoryRemoteId = "General", name = "Canal ${i.toString().padStart(3, '0')}",
                    epgId = if (i < 6) "EPG$i" else "", sortOrder = i, channelNumber = i + 1,
                )
            )
        }
        for (i in 0 until 250) {
            media.add(
                ParsedMedia(
                    kind = MediaKind.MOVIE, remoteId = "movie$i", streamId = "movie$i", categoryKind = CategoryKind.VOD,
                    categoryRemoteId = "Cine", name = "Película ${i.toString().padStart(3, '0')}",
                    streamExt = "mp4", sortOrder = i,
                )
            )
        }
        repo.replacePlaylist(pid, ParsedPlaylist(listOf(ParsedCategory(CategoryKind.LIVE, "General", "General", 0), ParsedCategory(CategoryKind.VOD, "Cine", "Cine", 0)), media))

        val p1 = repo.getLiveChannels(pid, IptvRepository.SCOPE_ALL, limit = 120, offset = 0)
        val p2 = repo.getLiveChannels(pid, IptvRepository.SCOPE_ALL, limit = 120, offset = 120)
        val p3 = repo.getLiveChannels(pid, IptvRepository.SCOPE_ALL, limit = 120, offset = 240)
        val p4 = repo.getLiveChannels(pid, IptvRepository.SCOPE_ALL, limit = 120, offset = 360)
        assertEquals(120, p1.size)
        assertEquals(120, p2.size)
        assertEquals(110, p3.size)
        assertTrue(p4.isEmpty())
        assertEquals("Canal 000", p1.first().name)
        assertEquals("Canal 120", p2.first().name)
        assertEquals("Canal 240", p3.first().name)
        assertEquals(350, (p1 + p2 + p3).map { it.id }.distinct().size)
        assertEquals(100, repo.getCatalogItems(pid, MediaKind.MOVIE, null, limit = 100, offset = 0).size)
        assertEquals(50, repo.getCatalogItems(pid, MediaKind.MOVIE, null, limit = 100, offset = 200).size)
        assertEquals("Película 200", repo.getCatalogItems(pid, MediaKind.MOVIE, null, limit = 100, offset = 200).first().name)

        // EPG for six channels; bounded lookup asks for all 350 channel epg ids at once.
        val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        val xml = buildString {
            append("<tv>")
            for (i in 0 until 6) {
                append("""<channel id="epg$i"><display-name>EPG $i</display-name></channel>""")
                append("""<programme start="${now.minusMinutes(10).format(fmt)}" stop="${now.plusMinutes(50).format(fmt)}" channel="epg$i"><title>Ahora $i</title></programme>""")
                append("""<programme start="${now.plusMinutes(50).format(fmt)}" stop="${now.plusMinutes(110).format(fmt)}" channel="epg$i"><title>Después $i</title></programme>""")
            }
            append("</tv>")
        }
        repo.importEpg(pid, ByteArrayInputStream(xml.toByteArray()))
        val allEpgIds = repo.getLiveChannels(pid, IptvRepository.SCOPE_ALL, limit = 350, offset = 0).map { it.epgId }
        val nowMs = System.currentTimeMillis()
        val nowNext = repo.getNowNextForEpgIds(pid, allEpgIds, nowMs)
        assertEquals(6, nowNext.size)
        assertEquals("Ahora 0", nowNext["EPG0"]?.now?.title)
        assertEquals("Después 0", nowNext["EPG0"]?.next?.title)
        assertTrue(repo.getNowNextForEpgIds(pid, listOf("EPG2"), nowMs).keys == setOf("EPG2"))
        val window = repo.getProgramsForEpgIds(pid, allEpgIds, nowMs - 3600_000, nowMs + 7200_000)
        assertEquals(6, window.size)
        assertEquals(2, window["EPG5"]?.size)
        assertTrue(repo.getProgramsForEpgIds(pid, emptyList(), nowMs, nowMs + 1000).isEmpty())
    }
}

private suspend fun IptvRepository.recordProgress(mediaId: Long, providerId: Long, positionMs: Long, durationMs: Long): Long {
    saveVodProgress(mediaId, providerId, positionMs, durationMs, System.currentTimeMillis())
    return positionMs
}
