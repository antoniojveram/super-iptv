package com.superiptv.app

import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.M3uParser
import com.superiptv.app.core.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

class M3uParserTest {
    private fun parse(text: String) = M3uParser().parse(BufferedReader(StringReader(text)))

    @Test
    fun parsesHeaderEpgAttributesChannelsAndCategories() {
        val m3u = """
            #EXTM3U x-tvg-url="http://epg.example/guide.xml.gz,http://backup/guide.xml"
            #EXTINF:-1 tvg-id="la1.es" tvg-name="La 1" tvg-logo="http://logo/la1.png" group-title="General, Nacional" tvg-chno="1",La 1 HD
            http://stream/la1.m3u8
            #EXTINF:-1 tvg-id="la2.es" group-title="General, Nacional",La 2
            #EXTVLCOPT:http-user-agent=CustomUA/1.0
            #EXTVLCOPT:http-referrer=http://ref.example/
            http://stream/la2.ts
            #EXTGRP:Deportes
            #EXTINF:-1 tvg-logo="http://logo/dazn.png",DAZN 1
            http://stream/dazn.m3u8|User-Agent=PipeUA&Referer=http://pipe.ref/
        """.trimIndent()
        val result = parse(m3u)
        assertEquals("http://epg.example/guide.xml.gz", result.epgUrl)
        assertEquals(2, result.categories.size)
        assertEquals(listOf("General, Nacional", "Deportes"), result.categories.map { it.name })
        assertEquals(CategoryKind.LIVE, result.categories[0].kind)
        assertEquals(3, result.media.size)

        val la1 = result.media[0]
        assertEquals("La 1 HD", la1.name)
        assertEquals("LA1.ES", la1.epgId)
        assertEquals("http://logo/la1.png", la1.logo)
        assertEquals("General, Nacional", la1.categoryRemoteId)
        assertEquals(1, la1.channelNumber)
        assertEquals("http://stream/la1.m3u8", la1.streamUrl)

        val la2 = result.media[1]
        assertEquals("CustomUA/1.0", la2.userAgent)
        assertEquals("http://ref.example/", la2.referrer)
        assertEquals(2, la2.channelNumber)

        val dazn = result.media[2]
        assertEquals("Deportes", dazn.categoryRemoteId)
        assertEquals("http://stream/dazn.m3u8", dazn.streamUrl)
        assertEquals("PipeUA", dazn.userAgent)
        assertEquals("http://pipe.ref/", dazn.referrer)
    }

    @Test
    fun detectsVodEntriesAndSeparatesCategories() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="c1" group-title="Cine",Matrix
            http://server/movie/user/pass/123.mp4
            #EXTINF:-1 group-title="Cine",Dune
            http://server/movie/user/pass/124.mkv
            #EXTINF:-1 group-title="Cine",Canal Cine 24h
            http://server/live/user/pass/55.m3u8
        """.trimIndent()
        val result = parse(m3u)
        assertEquals(3, result.media.size)
        assertEquals(MediaKind.MOVIE, result.media[0].kind)
        assertEquals(CategoryKind.VOD, result.media[0].categoryKind)
        assertEquals(MediaKind.MOVIE, result.media[1].kind)
        assertEquals(MediaKind.LIVE, result.media[2].kind)
        assertEquals(2, result.categories.count { it.name == "Cine" })
        assertEquals(0, result.media[0].channelNumber)
        assertEquals(1, result.media[2].channelNumber)
    }

    @Test
    fun stableIdsSurviveReorderAndDisambiguateDuplicates() {
        val a = """
            #EXTM3U
            #EXTINF:-1 group-title="G",Canal A
            http://old/a.m3u8
            #EXTINF:-1 group-title="G",Canal B
            http://old/b.m3u8
            #EXTINF:-1 group-title="G",Canal B
            http://old/b2.m3u8
        """.trimIndent()
        val b = """
            #EXTM3U
            #EXTINF:-1 group-title="G",Canal B
            http://new/b.m3u8
            #EXTINF:-1 group-title="G",Canal A
            http://new/a.m3u8?token=2
            #EXTINF:-1 group-title="G",Canal B
            http://new/b2.m3u8
        """.trimIndent()
        val pa = parse(a)
        val pb = parse(b)
        assertEquals(3, pa.media.map { it.remoteId }.distinct().size)
        assertEquals(pa.media.first { it.name == "Canal A" }.remoteId, pb.media.first { it.name == "Canal A" }.remoteId)
        assertEquals(pa.media.first { it.name == "Canal B" }.remoteId, pb.media.first { it.name == "Canal B" }.remoteId)
        assertEquals(pa.media.last().remoteId, pb.media.last().remoteId)
    }

    @Test
    fun classifiesSeriesEpisodesMoviesAndLiveByPath() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="la1" group-title="General",La 1
            http://panel.example/user/pass/1474191
            #EXTINF:-1 group-title="Cine",Matrix
            http://panel.example/movie/user/pass/55.mkv
            #EXTINF:-1 group-title="Cine",Pelicula sin extension
            http://panel.example/movie/user/pass/56
            #EXTINF:-1 group-title="Series",The Bear S01 E01
            http://panel.example/series/user/pass/901.mp4
        """.trimIndent()
        val result = parse(m3u)
        assertEquals(MediaKind.LIVE, result.media[0].kind)
        assertEquals(CategoryKind.LIVE, result.media[0].categoryKind)
        assertEquals(MediaKind.MOVIE, result.media[1].kind)
        assertEquals(MediaKind.MOVIE, result.media[2].kind)
        assertEquals(MediaKind.EPISODE, result.media[3].kind)
        assertEquals(CategoryKind.SERIES, result.media[3].categoryKind)
        assertEquals(1, result.media[0].channelNumber)
        assertEquals(0, result.media[1].channelNumber)
    }

    @Test
    fun streamingParserEmitsEntriesIncrementallyWithoutRetainingThem() {
        val m3u = buildString {
            append("#EXTM3U url-tvg=\"http://epg.example/guide.xml\"\n")
            for (i in 1..1200) {
                append("#EXTINF:-1 tvg-id=\"c$i\" group-title=\"G${i % 3}\",Canal $i\n")
                append("http://stream.example/live/$i.m3u8\n")
            }
        }
        val emitted = ArrayList<String>()
        var epg = ""
        val count = M3uParser().parseStreaming(
            java.io.BufferedReader(java.io.StringReader(m3u)),
            onEntry = { emitted.add(it.name) },
            onEpgUrl = { epg = it },
        )
        assertEquals(1200, count)
        assertEquals(1200, emitted.size)
        assertEquals("http://epg.example/guide.xml", epg)
        assertEquals("Canal 1", emitted.first())
        assertEquals("Canal 1200", emitted.last())
    }

    @Test
    fun handlesMalformedAndEmptyLinesGracefully() {
        val m3u = "\uFEFF#EXTM3U\n\n#EXTINF:0,No URL\n#EXTINF:-1,Solo nombre\n#comentario\n"
        val result = parse(m3u)
        assertEquals(0, result.media.size)
    }

    @Test
    fun parsesLargePlaylistQuickly() {
        val sb = StringBuilder(2_000_000)
        sb.append("#EXTM3U\n")
        for (i in 1..8000) {
            sb.append("#EXTINF:-1 tvg-id=\"ch$i\" tvg-logo=\"http://logo/$i.png\" group-title=\"Grupo ${i % 25}\",Canal $i\n")
            sb.append("http://example.com/live/$i.m3u8\n")
        }
        val t0 = System.nanoTime()
        val result = parse(sb.toString())
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(8000, result.media.size)
        assertEquals(25, result.categories.size)
        println("BENCH m3u_8000_channels_ms=$ms")
        assertTrue("Parsing 8000 channels took ${ms}ms", ms < 3000)
    }
}
