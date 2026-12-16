package com.superiptv.app

import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.XtreamParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class XtreamParserTest {
    @Test
    fun parsesAuthAndRejectsInvalidLogin() {
        val ok = JSONObject(
            """{"user_info":{"username":"demo","password":"x","auth":1,"status":"Active","exp_date":"1893456000","max_connections":"2","active_cons":"1","allowed_output_formats":["m3u8","ts"]},"server_info":{"url":"host","port":"8080"}}"""
        )
        val auth = XtreamParser.parseAuth(ok)
        assertNotNull(auth)
        assertEquals("Active", auth!!.status)
        assertEquals(1893456000_000L, auth.expiresAt)
        assertEquals(2, auth.maxConnections)
        assertEquals(listOf("m3u8", "ts"), auth.allowedFormats)

        val bad = JSONObject("""{"user_info":{"auth":0,"status":"Disabled","message":"Invalid username or password"}}""")
        assertNull(XtreamParser.parseAuth(bad))
        assertEquals("Invalid username or password", XtreamParser.parseErrorMessage(bad))
    }

    @Test
    fun parsesCategoriesAndStreamsIncludingNullFields() {
        val cats = XtreamParser.parseCategories(
            org.json.JSONArray("""[{"category_id":"1","category_name":"Noticias"},{"category_id":"2","category_name":null},{"category_id":"1","category_name":"Duplicada"}]"""),
            CategoryKind.LIVE
        )
        assertEquals(2, cats.size)
        assertEquals("Noticias", cats[0].name)
        assertEquals("Categoría 2", cats[1].name)

        val live = XtreamParser.parseLiveStreams(
            org.json.JSONArray(
                """[{"num":5,"name":"La 1","stream_id":101,"stream_icon":"http://i/1.png","epg_channel_id":"La1.es","category_id":"1","added":"1700000000","direct_source":null},
                   {"num":0,"name":"","stream_id":"102","stream_icon":null,"epg_channel_id":"","category_id":"1"}]"""
            )
        )
        assertEquals(2, live.size)
        assertEquals("101", live[0].streamId)
        assertEquals("LA1.ES", live[0].epgId)
        assertEquals(5, live[0].channelNumber)
        assertEquals(1700000000_000L, live[0].addedAt)
        assertEquals("Canal 102", live[1].name)
        assertEquals(2, live[1].channelNumber)
        assertEquals(MediaKind.LIVE, live[1].kind)

        val vod = XtreamParser.parseVodStreams(
            org.json.JSONArray(
                """[{"num":1,"name":"Matrix","stream_id":55,"stream_icon":"http://p.jpg","rating":"8.7","rating_5based":4.4,"added":"1700000100","category_id":"3","container_extension":"mkv","custom_sid":"","direct_source":"","year":"1999","plot":"Neo"}]"""
            )
        )
        assertEquals(1, vod.size)
        val m = vod[0]
        assertEquals(MediaKind.MOVIE, m.kind)
        assertEquals("mkv", m.streamExt)
        assertEquals("8.7", m.rating)
        assertEquals("1999", m.year)
        assertEquals("Neo", m.plot)
        assertEquals(CategoryKind.VOD, m.categoryKind)
    }

    @Test
    fun parsesSeriesAndEpisodes() {
        val series = XtreamParser.parseSeries(
            org.json.JSONArray(
                """[{"num":1,"name":"The Bear","series_id":77,"cover":"http://c.jpg","plot":"Cocina","cast":"X","genre":"Drama","releaseDate":"2022-06-23","rating":"8.6","category_id":"9"}]"""
            )
        )
        assertEquals(1, series.size)
        assertEquals("2022", series[0].year)
        assertEquals(MediaKind.SERIES, series[0].kind)

        val info = JSONObject(
            """{
              "seasons":[{"season_number":2,"name":"Temporada 2","cover":"http://s2.jpg"},{"season_number":1,"name":"Temporada 1"}],
              "info":{"plot":"Serie","genre":"Drama"},
              "episodes":{
                "2":[{"id":"912","episode_num":2,"title":"Pastramis","container_extension":"mkv","season":2,"info":{"duration_secs":1800,"plot":"ep2","movie_image":"http://e2.jpg"}},
                     {"id":911,"episode_num":1,"title":"Beef","container_extension":"mp4","info":{"duration":"00:31:00"}}],
                "1":[{"id":"901","episode_num":1,"title":"System","container_extension":"mp4","season":1}]
              }
            }"""
        )
        val parsed = XtreamParser.parseSeriesInfo(info, "77", "http://c.jpg")
        assertEquals(listOf(1, 2), parsed.seasons.map { it.number })
        assertEquals(3, parsed.episodes.size)
        val first = parsed.episodes[0]
        assertEquals(1, first.season)
        assertEquals(1, first.episode)
        assertEquals("901", first.streamId)
        assertEquals("77:s1:e1:901", first.remoteId)
        assertEquals(MediaKind.EPISODE, first.kind)
        assertEquals("http://c.jpg", first.logo)

        val ep2 = parsed.episodes[1]
        assertEquals(2, ep2.season)
        assertEquals(1, ep2.episode)
        assertEquals(31 * 60, ep2.durationSec)
        val ep3 = parsed.episodes[2]
        assertEquals(1800, ep3.durationSec)
        assertEquals("ep2", ep3.plot)
        assertEquals("mkv", ep3.streamExt)
    }

    @Test
    fun singleObjectParsersMatchArrayParsers() {
        val liveArr = JSONArray("""[{"num":1,"name":"La 1","stream_id":101,"epg_channel_id":"la1.es","category_id":"1"}]""")
        val live = XtreamParser.parseLiveStream(liveArr.getJSONObject(0), 0)!!
        assertEquals(XtreamParser.parseLiveStreams(liveArr)[0], live)

        val vodArr = JSONArray("""[{"name":"Matrix","stream_id":55,"category_id":"5","container_extension":"mkv","rating":"8.7"}]""")
        val vod = XtreamParser.parseVodStream(vodArr.getJSONObject(0), 0)!!
        assertEquals(XtreamParser.parseVodStreams(vodArr)[0], vod)

        val serArr = JSONArray("""[{"name":"The Bear","series_id":77,"cover":"http://c.jpg","category_id":"9","plot":"Cocina"}]""")
        val ser = XtreamParser.parseSeriesItem(serArr.getJSONObject(0), 0)!!
        assertEquals(XtreamParser.parseSeries(serArr)[0], ser)
        assertEquals(null, XtreamParser.parseLiveStream(JSONObject("""{"name":"sin id"}"""), 0))
    }

    @Test
    fun parsesVodInfoPatch() {
        val patch = XtreamParser.parseVodInfo(
            JSONObject("""{"info":{"plot":"Sinopsis","genre":"Acción","duration_secs":7200,"releaseDate":"2021-01-01","rating":"7.1","movie_image":"http://x.jpg"},"movie_data":{"stream_id":1}}""")
        )!!
        assertEquals("Sinopsis", patch.plot)
        assertEquals("Acción", patch.genre)
        assertEquals(7200, patch.durationSec)
        assertEquals("2021", patch.year)
        assertEquals("http://x.jpg", patch.logo)
    }
}
