package com.superiptv.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.superiptv.app.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Two-level image cache for channel logos and posters:
 *  - in-memory LruCache capped by bytes (not by image count)
 *  - on-disk raw response cache keyed by SHA-1
 *  - max 6 concurrent network fetches so images never starve video playback
 */
object ImageLoader {
    private const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
    private const val DISK_BUDGET_BYTES = 100L * 1024 * 1024

    private val maxMemoryBytes: Int = (Runtime.getRuntime().maxMemory() / 8L)
        .coerceAtMost(20L * 1024 * 1024).coerceAtLeast(6L * 1024 * 1024).toInt()

    private val memory = object : LruCache<String, Bitmap>(maxMemoryBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(6)
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val diskDir: File by lazy {
        File(AppGraph.appContext.cacheDir, "images").apply { mkdirs() }
    }

    private fun bucket(reqW: Int): Int = ((reqW.coerceIn(48, 1200) + 63) / 64) * 64
    private fun cacheKey(url: String, reqW: Int, allowAlpha: Boolean): String = "$url|$reqW|$allowAlpha"

    fun peek(url: String, reqW: Int, allowAlpha: Boolean): Bitmap? =
        memory.get(cacheKey(url, bucket(reqW), allowAlpha))

    fun load(url: String, reqW: Int, allowAlpha: Boolean, onLoaded: (Bitmap?) -> Unit): Job? {
        if (url.isBlank()) {
            onLoaded(null)
            return null
        }
        val w = bucket(reqW)
        val key = cacheKey(url, w, allowAlpha)
        val hit = memory.get(key)
        if (hit != null) {
            onLoaded(hit)
            return null
        }
        return scope.launch {
            val bmp = try {
                loadFromCacheOrNetwork(url, w, allowAlpha)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) memory.put(key, bmp)
            withContext(Dispatchers.Main) { onLoaded(bmp) }
        }
    }

    private suspend fun loadFromCacheOrNetwork(url: String, targetW: Int, allowAlpha: Boolean): Bitmap? {
        val file = File(diskDir, sha1(url))
        val bytes: ByteArray? = if (file.exists() && file.length() in 1..MAX_IMAGE_BYTES.toLong()) {
            try {
                file.readBytes()
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val fromDisk = bytes?.let { decode(it, targetW, allowAlpha) }
        if (fromDisk != null) return fromDisk
        if (file.exists() && bytes != null) file.delete()

        val networkBytes = semaphore.withPermit { fetch(url) } ?: return null
        val decoded = decode(networkBytes, targetW, allowAlpha)
        if (decoded != null) {
            try {
                diskDir.mkdirs()
                val tmp = File(diskDir, sha1(url) + ".tmp")
                tmp.writeBytes(networkBytes)
                if (!tmp.renameTo(file)) {
                    file.writeBytes(networkBytes)
                    tmp.delete()
                }
                maybePruneDisk()
            } catch (_: Exception) {
                // Cache write failures must never break image display.
            }
        }
        return decoded
    }

    private suspend fun fetch(url: String): ByteArray? {
        val parsed = url.trim().toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        val ua = try {
            AppGraph.prefs.userAgent
        } catch (_: Throwable) {
            Prefs.DEFAULT_UA
        }
        val request = Request.Builder().url(parsed).header("User-Agent", ua).build()
        val call = client.newCall(request)
        val response = try {
            call.await()
        } catch (_: IOException) {
            return null
        }
        response.use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val len = body.contentLength()
            if (len > MAX_IMAGE_BYTES) return null
            val out = java.io.ByteArrayOutputStream(if (len in 1..1_000_000) len.toInt() else 8192)
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_IMAGE_BYTES) return null
                }
            }
            return if (out.size() == 0) null else out.toByteArray()
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        val pending = AtomicReference<Response?>(null)
        cont.invokeOnCancellation {
            runCatching { cancel() }
            pending.getAndSet(null)?.let { runCatching { it.close() } }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    try {
                        cont.resumeWithException(e)
                    } catch (_: Throwable) {
                    }
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!cont.isActive) {
                    response.close()
                    return
                }
                pending.set(response)
                try {
                    cont.resume(response)
                } catch (_: Throwable) {
                    pending.getAndSet(null)?.let { runCatching { it.close() } }
                }
            }
        })
    }

    private fun decode(bytes: ByteArray, targetW: Int, allowAlpha: Boolean): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val ow = bounds.outWidth
            val oh = bounds.outHeight
            if (ow <= 0 || oh <= 0) return null
            var sample = 1
            while (ow / (sample * 2) >= targetW && sample < 16) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = if (allowAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
                inScaled = false
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun sha1(text: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val digest = md.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    @Volatile
    private var lastPrune = 0L

    private fun maybePruneDisk() {
        val now = System.currentTimeMillis()
        if (now - lastPrune < 6 * 3600_000L) return
        lastPrune = now
        try {
            val files = diskDir.listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= DISK_BUDGET_BYTES) return
            files.sortedBy { it.lastModified() }.forEach { f ->
                if (total > DISK_BUDGET_BYTES * 80 / 100) {
                    total -= f.length()
                    f.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    fun memoryCacheBytes(): Int = memory.size()

    fun diskCacheBytes(): Long {
        val files = try {
            diskDir.listFiles()
        } catch (_: Exception) {
            null
        } ?: return 0L
        return files.sumOf { it.length() }
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        memory.evictAll()
        try {
            diskDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
}
