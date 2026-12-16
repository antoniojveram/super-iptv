package com.superiptv.app

import com.superiptv.app.core.Fmt
import com.superiptv.app.core.XmltvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream

class XmltvParserTest {
    private data class Prog(val id: String, val start: Long, val end: Long, val title: String, val desc: String, val cat: String)

    private val sample = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="La1.es"><display-name lang="es">La 1 HD</display-name></channel>
          <channel id="La2.es"><display-name>La 2 &amp; Cultura</display-name></channel>
          <programme start="20261216120000 +0100" stop="20261216130000 +0100" channel="La1.es">
            <title lang="es">Telediario</title>
            <desc lang="es">Noticias &amp; actualidad</desc>
            <category>Informativo</category>
          </programme>
          <programme start="20261216130000 +0100" stop="20261216140000 +0100" channel="LA1.ES">
            <title>El tiempo</title>
          </programme>
          <programme start="20261216120000" stop="20261216123000" channel="La2.es">
            <title>Documental</title>
            <desc>Sin zona horaria</desc>
          </programme>
          <programme start="bad" stop="20261216130000 +0100" channel="La1.es"><title>Ignorado</title></programme>
        </tv>
    """.trimIndent()

    @Test
    fun parsesProgrammesAliasesAndTimezones() {
        val progs = ArrayList<Prog>()
        val aliases = HashMap<String, String>()
        val parser = XmltvParser(
            defaultZone = ZoneOffset.UTC,
            onAlias = { id, name -> aliases[name] = id },
            onProgramme = { id, start, end, title, desc, category -> progs.add(Prog(id, start, end, title, desc, category)) },
        )
        val count = parser.parse(ByteArrayInputStream(sample.toByteArray()))
        assertEquals(3, count)
        assertEquals(3, progs.size)

        // 12:00 +0100 == 11:00 UTC
        val expectedStart = java.time.LocalDateTime.of(2026, 12, 16, 11, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val p = progs[0]
        assertEquals("LA1.ES", p.id)
        assertEquals(expectedStart, p.start)
        assertEquals(expectedStart + 3600_000, p.end)
        assertEquals("Telediario", p.title)
        assertEquals("Noticias & actualidad", p.desc)
        assertEquals("Informativo", p.cat)

        assertEquals("El tiempo", progs[1].title)
        assertEquals("", progs[1].desc)

        // No timezone in XML -> interpreted in default zone (UTC here)
        val localStart = java.time.LocalDateTime.of(2026, 12, 16, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(localStart, progs[2].start)
        assertEquals("LA1.ES", aliases["la1hd"])
        assertEquals("LA2.ES", aliases["la2cultura"])
    }

    @Test
    fun parsesGzipXmltv() {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(sample.toByteArray(Charsets.UTF_8)) }
        var count = 0
        XmltvParser(ZoneOffset.UTC, onProgramme = { _, _, _, _, _, _ -> count++ }).parse(ByteArrayInputStream(bos.toByteArray()))
        assertEquals(3, count)
    }

    @Test
    fun parsesLargeGuideEfficiently() {
        val sb = StringBuilder(4_000_000)
        sb.append("<tv>")
        for (i in 0 until 6000) {
            sb.append("""<programme start="20261216120000 +0000" stop="20261216123000 +0000" channel="c${i % 500}"><title>Programa $i</title><desc>Descripción $i</desc></programme>""")
        }
        sb.append("</tv>")
        var count = 0
        val t0 = System.nanoTime()
        XmltvParser(ZoneOffset.UTC, onProgramme = { _, _, _, _, _, _ -> count++ }).parse(ByteArrayInputStream(sb.toString().toByteArray()))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(6000, count)
        println("BENCH xmltv_6000_programmes_ms=$ms")
        assertTrue("Parsing 6000 programmes took ${ms}ms", ms < 3000)
    }

    @Test
    fun formattingHelpersWork() {
        assertEquals("01:30:00", listOf(1, 30, 0).joinToString(":") { it.toString().padStart(2, '0') })
        assertEquals(5400, Fmt.parseDurationSeconds("01:30:00"))
        assertEquals(125, Fmt.parseDurationSeconds("02:05"))
        assertEquals("1 h 30 min", Fmt.formatDuration(5400))
        assertEquals("1:02:03", Fmt.formatPosition(3723_000))
        assertEquals("02:03", Fmt.formatPosition(123_000))
        assertEquals("la1", Fmt.stripQualitySuffix(Fmt.normalizeEpgName("La 1 FHD")))
        assertEquals("TV", Fmt.initials("   "))
        assertEquals("L1", Fmt.initials("La 1"))
        assertEquals("2001", Fmt.parseYear("2001-05-01"))
    }
}
