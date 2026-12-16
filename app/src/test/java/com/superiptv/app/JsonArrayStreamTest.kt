package com.superiptv.app

import com.superiptv.app.core.JsonArrayStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringReader

class JsonArrayStreamTest {

    @Test
    fun streamsObjectsWithoutBuildingADom() {
        val json = """[
            {"id":1,"name":"Uno","plot":"texto con } llaves y \"comillas\" y \\ escapes"},
            {"id":2,"name":"Dos","info":{"nested":[1,2,{"x":"]"}]}},
            {"id":3,"name":"Tres"}
        ]"""
        val ids = ArrayList<Int>()
        val names = ArrayList<String>()
        val count = JsonArrayStream.forEachObject(StringReader(json)) { obj: JSONObject ->
            ids.add(obj.getInt("id"))
            names.add(obj.getString("name"))
        }
        assertEquals(3, count)
        assertEquals(listOf(1, 2, 3), ids)
        assertEquals(listOf("Uno", "Dos", "Tres"), names)
    }

    @Test
    fun handlesEmptyArrayWhitespaceAndBom() {
        var count = 0
        assertEquals(0, JsonArrayStream.forEachObject(StringReader("  [ \n ] ")) { count++ })
        assertEquals(0, count)
        assertEquals(1, JsonArrayStream.forEachObject(StringReader("\uFEFF[{\"a\":1}]")) { count++ })
    }

    @Test
    fun reportsServerJsonErrorMessage() {
        val error = runCatching {
            JsonArrayStream.forEachObject(StringReader("""{"message":"Invalid username or password"}""")) { }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals("Invalid username or password", error!!.message)
    }

    @Test
    fun rejectsTruncatedOrMalformedArrays() {
        assertTrue(runCatching { JsonArrayStream.forEachObject(StringReader("[{\"a\":1}")) { } }.isFailure)
        assertTrue(runCatching { JsonArrayStream.forEachObject(StringReader("")) { } }.isFailure)
        assertTrue(runCatching { JsonArrayStream.forEachObject(StringReader("[{\"a\":1}, 5]")) { } }.exceptionOrNull() is IOException)
    }

    @Test
    fun streamsTwentyThousandObjectsAndPrintsBenchmark() {
        val sb = StringBuilder(1_500_000)
        sb.append('[')
        for (i in 0 until 20_000) {
            if (i > 0) sb.append(',')
            sb.append("""{"num":$i,"name":"Canal $i","stream_id":${100000 + i},"stream_icon":"http://example/logo$i.png","epg_channel_id":"ch$i","category_id":"${i % 20}"}""")
        }
        sb.append(']')
        var count = 0
        val t0 = System.nanoTime()
        JsonArrayStream.forEachObject(StringReader(sb.toString())) { count++ }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(20_000, count)
        println("BENCH json_array_stream_20000_objects_ms=$ms")
        assertTrue("Streaming 20k objects took ${ms}ms", ms < 5000)
    }
}
