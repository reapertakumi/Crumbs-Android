package io.github.reapertakumi.crumbs

import android.content.Context
import android.net.Uri
import android.text.Html
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

/**
 * Title, description and pictures of a page, for the editor and the share sheet.
 *
 * Asks your Pi first (like the web app does). When the Pi can't be reached,
 * the phone reads the page itself, so saving works away from home too.
 */
object PageMeta {
    data class Meta(
        val title: String = "",
        val description: String = "",
        val images: List<String> = emptyList(),
        val icons: List<String> = emptyList(),
    )

    fun fetch(c: Context, url: String): Meta {
        val viaPi = try {
            Net.server(c, false)?.let { base -> Sync.pageMeta(c, base, url) }
        } catch (_: Exception) {
            null
        }
        var m = viaPi?.let {
            Meta(it.optString("title"), it.optString("description"), it.optJSONArray("images").strings(), it.optJSONArray("icons").strings())
        }
        if (m == null || (m.title.isEmpty() && m.images.isEmpty())) m = direct(url) ?: m ?: Meta()
        val yt = youtubeId(url)
        if (yt != null) {
            m = m.copy(images = (listOf("https://i.ytimg.com/vi/$yt/maxresdefault.jpg", "https://i.ytimg.com/vi/$yt/hqdefault.jpg") + m.images).distinct())
        }
        return m
    }

    /** Downloads a picture: straight from the web, or through the Pi when that fails. */
    fun image(c: Context, url: String): ByteArray? {
        try {
            val con = URL(url).openConnection() as HttpURLConnection
            con.connectTimeout = 6000
            con.readTimeout = 10000
            con.setRequestProperty("User-Agent", UA)
            con.instanceFollowRedirects = true
            try {
                if (con.responseCode == 200) return Net.readAll(con.inputStream, 8 shl 20)
            } finally {
                con.disconnect()
            }
        } catch (_: Exception) {
        }
        return try {
            val base = Net.server(c, false) ?: return null
            val r = Net.call(c, base, "GET", "/api/fetch?url=" + Net.enc(url), null, null, 20_000)
            if (r.ok()) r.body else null
        } catch (_: Exception) {
            null
        }
    }

    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    private fun direct(url: String): Meta? { try {
        var target = URL(url)
        var html = ""
        for (hop in 0 until 5) {
            val con = target.openConnection() as HttpURLConnection
            con.connectTimeout = 6000
            con.readTimeout = 10000
            con.instanceFollowRedirects = false
            con.setRequestProperty("User-Agent", UA)
            con.setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            con.setRequestProperty("Accept-Language", "en,*;q=0.5")
            try {
                val code = con.responseCode
                if (code in 300..399 && con.getHeaderField("Location") != null) {
                    target = URL(target, con.getHeaderField("Location"))
                    continue
                }
                if (code != 200) return null
                val bytes = readSome(con.inputStream, 1_500_000)
                val cs = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(con.contentType ?: "")?.groupValues?.get(1)
                    ?: Regex("<meta[^>]+charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
                html = String(bytes, try { Charset.forName(cs ?: "UTF-8") } catch (_: Exception) { Charsets.UTF_8 })
            } finally {
                con.disconnect()
            }
            break
        }
        return if (html.isEmpty()) null else parse(html, target)
    } catch (_: Exception) {
        return null
    } }

    private fun readSome(input: java.io.InputStream, max: Int): ByteArray = input.use { s ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = s.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
            // everything we need is in <head>
            if (out.size() > 64 * 1024 && String(buf, 0, n, Charsets.ISO_8859_1).contains("</head>", true)) break
        }
        out.toByteArray()
    }

    private val tagRe = Regex("<(meta|link)\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val attrRe = Regex("([a-zA-Z:-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")

    private fun parse(html: String, base: URL): Meta {
        val metas = HashMap<String, MutableList<String>>()
        val icons = ArrayList<Pair<String, Int>>()
        for (m in tagRe.findAll(html)) {
            val attrs = HashMap<String, String>()
            for (a in attrRe.findAll(m.groupValues[2])) {
                attrs[a.groupValues[1].lowercase()] = a.groupValues[3].ifEmpty { a.groupValues[4].ifEmpty { a.groupValues[5] } }
            }
            if (m.groupValues[1].equals("meta", true)) {
                val name = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"] ?: continue).lowercase()
                val content = decode(attrs["content"] ?: continue).trim()
                if (content.isNotEmpty()) metas.getOrPut(name) { ArrayList() }.add(content)
            } else {
                val rel = attrs["rel"]?.lowercase() ?: continue
                val href = attrs["href"] ?: continue
                if (!rel.contains("icon") || rel.contains("mask")) continue
                val size = Regex("(\\d+)").find(attrs["sizes"].orEmpty())?.value?.toIntOrNull() ?: if (rel.contains("apple")) 180 else 16
                // best: the smallest icon that is at least 48px, then the biggest smaller one
                icons.add(abs(base, decode(href)) to if (size >= 48) 10000 - size else size)
            }
        }
        fun first(vararg names: String) = names.firstNotNullOfOrNull { metas[it]?.firstOrNull() }.orEmpty()
        val title = first("og:title", "twitter:title").ifEmpty {
            Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let { decode(it) }.orEmpty()
        }
        val images = listOf("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src", "thumbnailurl", "image")
            .flatMap { metas[it].orEmpty() }.map { abs(base, it) }.filter { Links.isHttp(it) }.distinct()
        val iconList = icons.sortedByDescending { it.second }.map { it.first }.filter { Links.isHttp(it) } +
            (base.protocol + "://" + base.host + "/favicon.ico")
        return Meta(
            title = title.replace(Regex("\\s+"), " ").trim().take(300),
            description = first("og:description", "twitter:description", "description").replace(Regex("\\s+"), " ").trim().take(2000),
            images = images.take(12),
            icons = iconList.distinct().take(6),
        )
    }

    @Suppress("DEPRECATION")
    private fun decode(s: String): String = if (s.contains('&')) Html.fromHtml(s).toString() else s

    private fun abs(base: URL, ref: String): String = try { URL(base, ref.trim()).toString() } catch (_: Exception) { "" }

    fun youtubeId(url: String): String? = try {
        val u = Uri.parse(url)
        val h = u.host.orEmpty().removePrefix("www.").removePrefix("m.").removePrefix("music.")
        when {
            h == "youtu.be" -> u.pathSegments.firstOrNull()
            h == "youtube.com" || h == "youtube-nocookie.com" -> when {
                u.path == "/watch" -> u.getQueryParameter("v")
                else -> Regex("^/(shorts|embed|live|v)/([\\w-]{6,})").find(u.path.orEmpty())?.groupValues?.get(2)
            }
            else -> null
        }?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }
}
