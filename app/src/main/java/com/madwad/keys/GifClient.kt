package com.madwad.keys

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/** One GIF result: a small animated preview and the full-size file to send. */
data class Gif(val id: String, val title: String, val previewUrl: String, val fullUrl: String)

class GifResult(val gifs: List<Gif>, val hasMore: Boolean, val error: String?)

/**
 * Talks to the GIF library (KLIPY by default, or GIPHY) using your own free key.
 * Only your GIF search words are sent; nothing you type in other apps is.
 */
object GifClient {
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    private val previews = object : LruCache<String, ByteArray>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "MaderKeys/1.0 (Android keyboard)")
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Search (or trending when [query] is blank). Calls back on the main thread. */
    fun search(prefs: Prefs, query: String, page: Int, done: (GifResult) -> Unit) {
        val key = prefs.gifKey.trim()
        if (key.isEmpty()) {
            done(GifResult(emptyList(), false, "nokey"))
            return
        }
        val provider = prefs.gifProvider
        pool.execute {
            val result = try {
                if (provider == "giphy") giphy(key, query, page) else klipy(key, query, page, prefs.customerId())
            } catch (e: Exception) {
                GifResult(emptyList(), false, e.message ?: "Network error")
            }
            main.post { done(result) }
        }
    }

    private fun klipy(key: String, query: String, page: Int, customer: String): GifResult {
        val base = "https://api.klipy.com/api/v1/${enc(key)}/gifs/"
        val common = "page=$page&per_page=24&customer_id=${enc(customer)}&locale=en_US"
        val url = if (query.isBlank()) "${base}trending?$common" else "${base}search?q=${enc(query)}&$common"
        val root = JSONObject(String(get(url)))
        val wrap = root.optJSONObject("data")
        val arr = wrap?.optJSONArray("data") ?: root.optJSONArray("data") ?: JSONArray()
        val out = ArrayList<Gif>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("type") == "ad") continue
            val urls = ArrayList<Pair<String, String>>()
            collectUrls(o, "", urls)
            val gifs = urls.filter { (path, u) -> path.contains("gif") || u.substringBefore('?').endsWith(".gif") }
            if (gifs.isEmpty()) continue
            fun pick(vararg sizes: String): String? {
                for (s in sizes) gifs.firstOrNull { (path, _) -> path.split('.').contains(s) }?.let { return it.second }
                return null
            }
            val preview = pick("xs", "sm", "md") ?: gifs.first().second
            val full = pick("md", "sm", "hd") ?: gifs.last().second
            out.add(Gif(o.optString("slug", o.optString("id", "$i")), o.optString("title"), preview, full))
        }
        return GifResult(out, wrap?.optBoolean("has_next", false) ?: false, null)
    }

    /** Walks a JSON item and collects every "url" with the path of keys leading to it. */
    private fun collectUrls(o: Any?, path: String, out: MutableList<Pair<String, String>>) {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.opt(k)
                if (k == "url" && v is String && v.startsWith("http")) out.add(path to v)
                else collectUrls(v, if (path.isEmpty()) k else "$path.$k", out)
            }
            is JSONArray -> for (i in 0 until o.length()) collectUrls(o.opt(i), path, out)
        }
    }

    private fun giphy(key: String, query: String, page: Int): GifResult {
        val common = "api_key=${enc(key)}&limit=24&offset=${(page - 1) * 24}&rating=pg-13"
        val url = if (query.isBlank()) "https://api.giphy.com/v1/gifs/trending?$common"
        else "https://api.giphy.com/v1/gifs/search?q=${enc(query)}&$common"
        val root = JSONObject(String(get(url)))
        val arr = root.optJSONArray("data") ?: JSONArray()
        val out = ArrayList<Gif>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val images = o.optJSONObject("images") ?: continue
            fun u(name: String) = images.optJSONObject(name)?.optString("url")?.takeIf { it.startsWith("http") }
            val preview = u("fixed_width_small") ?: u("fixed_width") ?: continue
            val full = u("downsized_medium") ?: u("fixed_width") ?: u("original") ?: continue
            out.add(Gif(o.optString("id", "$i"), o.optString("title"), preview, full))
        }
        val pag = root.optJSONObject("pagination")
        val more = pag != null && pag.optInt("offset") + pag.optInt("count") < pag.optInt("total_count")
        return GifResult(out, more, null)
    }

    /** Loads an (animated) preview. Calls back on the main thread; null if it failed. */
    fun loadPreview(url: String, done: (Drawable?) -> Unit) {
        val cached = previews.get(url)
        if (cached != null) {
            done(decode(cached))
            return
        }
        pool.execute {
            val bytes = try { get(url) } catch (e: Exception) { null }
            if (bytes != null) previews.put(url, bytes)
            main.post { done(bytes?.let { decode(it) }) }
        }
    }

    private fun decode(bytes: ByteArray): Drawable? = try {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
        } else {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { BitmapDrawable(null, it) }
        }
    } catch (e: Exception) {
        null
    }

    /** Downloads the full GIF into [file]. Calls back on the main thread; null if it failed. */
    fun download(url: String, file: File, done: (File?) -> Unit) {
        pool.execute {
            val ok = try {
                file.parentFile?.mkdirs()
                file.writeBytes(get(url))
                true
            } catch (e: Exception) {
                false
            }
            main.post { done(if (ok) file else null) }
        }
    }
}
