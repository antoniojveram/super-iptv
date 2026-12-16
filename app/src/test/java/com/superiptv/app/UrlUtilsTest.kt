package com.superiptv.app

import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {
    private val xtream = Provider(
        id = 1, name = "Demo", type = ProviderType.XTREAM, url = "http://demo.example:8080",
        username = "user name", password = "p@ss/1", streamFormat = "m3u8", allowedFormats = "m3u8,ts",
    )

    @Test
    fun normalizesUserEnteredServerUrls() {
        assertEquals("http://host:8080", UrlUtils.normalizeServerUrl("host:8080/"))
        assertEquals("https://host:8443", UrlUtils.normalizeServerUrl("https://host:8443/player_api.php?username=a&password=b"))
        assertEquals("http://host", UrlUtils.normalizeServerUrl("http://host/get.php?username=a&type=m3u_plus"))
        assertEquals("http://host/panel", UrlUtils.normalizeServerUrl("http://host/panel/player_api.php/"))
        assertTrue(UrlUtils.isValidHttpUrl("host:8080"))
        assertFalse(UrlUtils.isValidHttpUrl(""))
    }

    @Test
    fun buildsXtreamApiAndStreamUrlsWithEncoding() {
        val api = UrlUtils.buildApiUrl(xtream.url, xtream.username, xtream.password, "get_live_streams")!!
        assertTrue(api.startsWith("http://demo.example:8080/player_api.php?"))
        assertTrue(api.contains("username=user%20name"))
        assertTrue(api.contains("action=get_live_streams"))
        assertTrue(api.contains("password=p%40ss%2F1"))

        val stream = UrlUtils.buildStreamUrl(xtream.url, xtream.username, xtream.password, "live", "123", "m3u8")!!
        assertEquals("http://demo.example:8080/live/user%20name/p@ss%2F1/123.m3u8", stream)
        val prefixed = UrlUtils.buildStreamUrl("http://host/panel", "u", "p", "movie", "9", "mp4")!!
        assertEquals("http://host/panel/movie/u/p/9.mp4", prefixed)
        assertEquals("http://demo.example:8080/xmltv.php?username=user%20name&password=p%40ss%2F1", UrlUtils.buildXmltvUrl(xtream))
    }

    @Test
    fun liveSourcesPreferM3u8AndFallBackToTs() {
        val media = MediaItem(id = 1, providerId = 1, kind = MediaKind.LIVE, remoteId = "123", categoryId = 1, name = "Canal", streamId = "123")
        val sources = UrlUtils.buildLiveSources(xtream, media)
        assertEquals(2, sources.size)
        assertTrue(sources[0].url.endsWith("/live/user%20name/p@ss%2F1/123.m3u8"))
        assertTrue(sources[1].url.endsWith("/live/user%20name/p@ss%2F1/123.ts"))

        val tsOnly = xtream.copy(streamFormat = "ts", allowedFormats = "ts")
        assertEquals(1, UrlUtils.buildLiveSources(tsOnly, media).size)
        assertTrue(UrlUtils.buildLiveSources(tsOnly, media)[0].url.endsWith(".ts"))

        val direct = media.copy(streamUrl = "http://direct.example/live.m3u8")
        assertEquals(listOf("http://direct.example/live.m3u8"), UrlUtils.buildLiveSources(xtream, direct).map { it.url })
    }

    @Test
    fun buildsVodAndEpisodeUrls() {
        val movie = MediaItem(id = 2, providerId = 1, kind = MediaKind.MOVIE, remoteId = "55", categoryId = 1, name = "M", streamId = "55", streamExt = "mkv")
        assertEquals("http://demo.example:8080/movie/user%20name/p@ss%2F1/55.mkv", UrlUtils.buildVodSource(xtream, movie)!!.url)
        val ep = movie.copy(kind = MediaKind.EPISODE, streamId = "901", streamExt = "mp4")
        assertEquals("http://demo.example:8080/series/user%20name/p@ss%2F1/901.mp4", UrlUtils.buildVodSource(xtream, ep)!!.url)
    }

    @Test
    fun choosesBestXtreamFormat() {
        assertEquals("m3u8", UrlUtils.chooseXtreamFormat(listOf("ts", "m3u8")))
        assertEquals("ts", UrlUtils.chooseXtreamFormat(listOf("ts")))
        assertEquals("ts", UrlUtils.chooseXtreamFormat(emptyList()))
    }
}
