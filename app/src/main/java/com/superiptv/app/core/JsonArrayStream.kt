package com.superiptv.app.core

import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.Reader

/**
 * Low-memory streaming reader for top-level JSON arrays of objects.
 *
 * Xtream panels can return arrays with 150k+ entries (tens of MB). Building a JSONArray DOM plus
 * a list of Kotlin objects for all entries can easily need 400+ MB of heap, which is impossible on
 * a 1 GB Android TV. This reader pulls one object at a time from the stream and hands it to
 * [onObject]; only the current element is kept in memory.
 */
object JsonArrayStream {
    fun forEachObject(reader: Reader, onObject: (JSONObject) -> Unit): Int {
        val input = if (reader is BufferedReader) reader else BufferedReader(reader, 64 * 1024)
        var first = readNonWhitespace(input)
        if (first == '\uFEFF'.code) first = readNonWhitespace(input)
        if (first < 0) throw IOException("Respuesta vacía del servidor")
        if (first != '['.code) {
            val sb = StringBuilder(256)
            sb.append(first.toChar())
            val buf = CharArray(2048)
            var total = 0
            while (total < 8192) {
                val n = input.read(buf, 0, minOf(buf.size, 8192 - total))
                if (n < 0) break
                sb.append(buf, 0, n)
                total += n
            }
            var message = ""
            try {
                message = XtreamParser.parseErrorMessage(JSONObject(sb.toString()))
            } catch (_: Exception) {
                // Not a JSON error object; use generic message.
            }
            throw IOException(message.ifEmpty { "El servidor no devolvió una lista válida" })
        }

        var count = 0
        val element = StringBuilder(2048)
        var finished = false
        while (!finished) {
            val c = readNonWhitespaceAndCommas(input)
            if (c < 0) throw IOException("Respuesta JSON incompleta")
            if (c == ']'.code) {
                finished = true
                break
            }
            if (c != '{'.code) throw IOException("El servidor no devolvió una lista válida")

            element.setLength(0)
            element.append('{')
            var depth = 1
            var inString = false
            var escaped = false
            while (depth > 0) {
                val x = input.read()
                if (x < 0) throw IOException("Respuesta JSON incompleta")
                val ch = x.toChar()
                element.append(ch)
                if (inString) {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == '"' -> inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{', '[' -> depth++
                        '}', ']' -> depth--
                    }
                }
            }
            val obj = try {
                JSONObject(element.toString())
            } catch (e: Exception) {
                throw IOException("El servidor no devolvió una lista válida", e)
            }
            onObject(obj)
            count++
        }
        return count
    }

    private fun readNonWhitespace(reader: Reader): Int {
        while (true) {
            val c = reader.read()
            if (c < 0) return -1
            if (!Character.isWhitespace(c.toChar())) return c
        }
    }

    private fun readNonWhitespaceAndCommas(reader: Reader): Int {
        while (true) {
            val c = reader.read()
            if (c < 0) return -1
            val ch = c.toChar()
            if (Character.isWhitespace(ch) || ch == ',') continue
            return c
        }
    }
}
