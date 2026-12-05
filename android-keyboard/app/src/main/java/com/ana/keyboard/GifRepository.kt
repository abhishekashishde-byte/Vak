package com.ana.keyboard

import org.json.JSONObject
import java.net.URLEncoder

data class GifItem(val previewUrl: String, val shareUrl: String, val title: String)

object GifRepository {
    // Existing public development fallback; the configured Ana proxy is tried first.
    private const val KLIPY_FALLBACK_KEY = "sandbox-mJokm7E2jH"
    fun fetch(query: String, baseUrl: String): List<GifItem> {
        val errors = mutableListOf<String>()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val base = baseUrl.trimEnd('/')
        if (base.startsWith("https://")) {
            val proxy = "$base/api/translate?mode=gifs&limit=18" + if (query.isBlank()) "" else "&q=$encoded"
            try { fetchNormalized(proxy).takeIf { it.isNotEmpty() }?.let { return it } }
            catch (e: Exception) { errors += "Ana proxy ${e.message.orEmpty()}" }
        }

        val v2 = if (query.isBlank()) {
            "https://api.klipy.com/v2/featured?key=$KLIPY_FALLBACK_KEY&searchfilter=gif&locale=en_US&contentfilter=medium&media_filter=gif,tinygif&limit=18"
        } else {
            "https://api.klipy.com/v2/search?key=$KLIPY_FALLBACK_KEY&q=$encoded&searchfilter=gif&locale=en_US&contentfilter=medium&media_filter=gif,tinygif&limit=18"
        }
        try { fetchKlipyV2(v2).takeIf { it.isNotEmpty() }?.let { return it } } catch (e: Exception) { errors += "KLIPY v2 ${e.message.orEmpty()}" }

        val action = if (query.isBlank()) "trending" else "search"
        val v1 = "https://api.klipy.com/api/v1/$KLIPY_FALLBACK_KEY/gifs/$action?page=1&per_page=18&customer_id=ana-keyboard&locale=en_US" +
            if (query.isBlank()) "" else "&q=$encoded"
        try { fetchKlipyV1(v1).takeIf { it.isNotEmpty() }?.let { return it } } catch (e: Exception) { errors += "KLIPY v1 ${e.message.orEmpty()}" }
        if (errors.isNotEmpty()) throw IllegalStateException("GIF provider unavailable")
        return emptyList()
    }

    private fun openJson(endpoint: String): JSONObject = JSONObject(String(GifNetwork.bytes(endpoint, 2 * 1024 * 1024), Charsets.UTF_8))

    private fun fetchNormalized(endpoint: String): List<GifItem> {
        val root = openJson(endpoint)
        val array = root.optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val preview = item.optString("preview").takeIf { it.startsWith("https://") } ?: continue
                val share = item.optString("share").takeIf { it.startsWith("https://") } ?: preview
                add(GifItem(preview, share, item.optString("title", "GIF")))
            }
        }.take(18)
    }

    private fun fetchKlipyV2(endpoint: String): List<GifItem> {
        val root = openJson(endpoint)
        root.optJSONObject("errors")?.let { throw IllegalStateException(it.toString().take(90)) }
        val array = root.optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val formats = item.optJSONObject("media_formats") ?: continue
                fun media(name: String): String? = formats.optJSONObject(name)?.optString("url")?.takeIf { it.startsWith("https://") }
                val preview = media("tinygif") ?: media("mediumgif") ?: media("gif") ?: continue
                val share = media("gif") ?: media("mediumgif") ?: preview
                add(GifItem(preview, share, item.optString("title", "GIF")))
            }
        }.take(18)
    }

    private fun fetchKlipyV1(endpoint: String): List<GifItem> {
        val root = openJson(endpoint)
        val array = root.optJSONObject("data")?.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (item.optString("type") == "ad") continue
                val file = item.optJSONObject("file") ?: continue
                fun media(size: String): String? = file.optJSONObject(size)?.optJSONObject("gif")?.optString("url")?.takeIf { it.startsWith("https://") }
                val preview = media("xs") ?: media("sm") ?: media("md") ?: media("hd") ?: continue
                val share = media("md") ?: media("sm") ?: media("hd") ?: preview
                add(GifItem(preview, share, item.optString("title", "GIF")))
            }
        }.take(18)
    }

}
