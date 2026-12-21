package com.vincitikus.emulationstore.data.source

import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.ServerAuth
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder

/** A web server that shows folders as pages of links (Apache/nginx style directory listings). */
class WebSource(private val http: OkHttpClient, base: HttpUrl, private val auth: ServerAuth = ServerAuth.None) : FileSource {
    private val root: HttpUrl = if (base.encodedPath.endsWith("/")) base else base.newBuilder().addPathSegment("").build()

    override fun list(path: String): List<RemoteEntry> {
        val dir = urlFor(path, directory = true)
        val html = http.newCall(Request.Builder().url(dir).tag(ServerAuth::class.java, auth).build()).execute().use { response ->
            if (!response.isSuccessful) throw RommException("HTTP ${response.code}", response.code)
            response.body.string()
        }
        return parseListing(html, dir, path)
    }

    override fun open(path: String, offset: Long): RemoteStream {
        val request = Request.Builder().url(urlFor(path, directory = false)).tag(ServerAuth::class.java, auth).apply {
            if (offset > 0) header("Range", "bytes=$offset-")
        }.build()
        val response = http.newCall(request).execute()
        if (response.code == 416 && offset > 0) {
            // Nothing left after the offset, or the server lost track: start again from zero.
            response.close()
            return open(path, 0).let { fresh -> RemoteStream(fresh.input, fresh.totalBytes, resumed = false) { fresh.close() } }
        }
        if (!response.isSuccessful) {
            response.close()
            throw RommException("HTTP ${response.code}", response.code)
        }
        val resumed = response.code == 206
        val length = response.body.contentLength()
        val total = if (length < 0) -1 else length + if (resumed) offset else 0
        return RemoteStream(response.body.byteStream(), total, resumed || offset == 0L) { response.close() }
    }

    override fun close() = Unit

    private fun urlFor(path: String, directory: Boolean): HttpUrl {
        val builder = root.newBuilder()
        // The root ends with an empty segment; replace it with the path's segments.
        builder.removePathSegment(root.pathSize - 1)
        path.split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        if (directory) builder.addPathSegment("")
        return builder.build()
    }

    companion object {
        private val Anchor = Regex("""<a\s[^>]*?href\s*=\s*(["'])(.*?)\1[^>]*>(.*?)</a>([^<\n]*)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val Size = Regex("""(\d+(?:\.\d+)?)\s*([KMGT])?(?:i?B)?\s*$""", RegexOption.IGNORE_CASE)

        private val DispositionUtf8 = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""")
        private val DispositionPlain = Regex("""filename\s*=\s*("([^"]*)"|[^;]+)""", RegexOption.IGNORE_CASE)

        /** The file name in a Content-Disposition header, without any folders in front of it. */
        fun dispositionName(header: String?): String? {
            if (header.isNullOrBlank()) return null
            val raw = DispositionUtf8.find(header)?.let { runCatching { URLDecoder.decode(it.groupValues[1].replace("+", "%2B"), "UTF-8") }.getOrNull() }
                ?: DispositionPlain.find(header)?.let { it.groupValues[2].ifEmpty { it.groupValues[1].trim().trim('"') } }
            return raw?.replace('\\', '/')?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
        }

        /** Picks the links of [html] that point one level below [dir]. */
        fun parseListing(html: String, dir: HttpUrl, path: String): List<RemoteEntry> {
            val seen = linkedMapOf<String, RemoteEntry>()
            for (match in Anchor.findAll(html)) {
                val href = htmlText(match.groupValues[2]).substringBefore('#').trim()
                if (href.length > MaxHref) continue
                if (href.isEmpty() || href.startsWith("?") || href.startsWith("javascript:", true) || href.startsWith("mailto:", true)) continue
                val target = dir.resolve(href) ?: continue
                if (target.host != dir.host || target.port != dir.port) continue
                val dirPath = dir.encodedPath
                val rest = target.encodedPath.removePrefix(dirPath)
                if (rest == target.encodedPath || rest.isEmpty()) continue // not below this folder
                val isDirectory = rest.endsWith("/")
                val leaf = rest.trimEnd('/')
                if (leaf.isEmpty() || '/' in leaf) continue
                val name = runCatching { URLDecoder.decode(leaf.replace("+", "%2B"), "UTF-8") }.getOrDefault(leaf)
                if (name == "." || name == ".." || name.length > 255 || name.any { it.code < 0x20 }) continue
                seen.putIfAbsent(name, RemoteEntry(name, FileSource.join(path, name), isDirectory, if (isDirectory) 0 else parseSize(match.groupValues[4])))
            }
            return seen.values.toList()
        }

        private const val MaxHref = 1024

        /** Undoes the few HTML escapes that show up inside link addresses. */
        private fun htmlText(text: String): String =
            text.replace("&amp;", "&").replace("&#38;", "&").replace("&#39;", "'").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")

        /** Reads the size column that follows a link in most listings ("1.2G", "34567"). */
        fun parseSize(trailing: String): Long {
            val match = Size.find(trailing.trim()) ?: return 0
            val number = match.groupValues[1].toDoubleOrNull() ?: return 0
            val factor = when (match.groupValues[2].uppercase()) {
                "K" -> 1024.0
                "M" -> 1024.0 * 1024
                "G" -> 1024.0 * 1024 * 1024
                "T" -> 1024.0 * 1024 * 1024 * 1024
                else -> 1.0
            }
            return (number * factor).toLong()
        }
    }
}
