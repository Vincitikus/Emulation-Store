package com.vincitikus.emulationstore.data.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Where an app's releases are published: a project on GitHub, or on a Forgejo or Gitea site such
 * as the one Eden uses. Both answer in the same form.
 */
@Serializable
data class ReleaseSource(val owner: String, val project: String, val site: String = GitHub) {
    val address: String get() = if (site == GitHub) "https://api.github.com/repos/$owner/$project/releases?per_page=10"
    else "${site.trimEnd('/')}/api/v1/repos/$owner/$project/releases?limit=10"

    val label: String get() = "$owner/$project"

    companion object {
        const val GitHub = "github.com"

        /**
         * Reads what a person types or pastes: "owner/project", a GitHub address, or the address
         * of a project on another site. Null when it is none of these.
         */
        fun parse(text: String): ReleaseSource? {
            val trimmed = text.trim().removeSuffix("/").removeSuffix(".git")
            val parts = trimmed.substringAfter("://", trimmed).split('/').filter { it.isNotBlank() }
            return when {
                "://" !in trimmed && parts.size == 2 -> ReleaseSource(parts[0], parts[1])
                parts.size >= 3 && parts[0].removePrefix("www.") == GitHub -> ReleaseSource(parts[1], parts[2])
                "://" in trimmed && parts.size >= 3 -> ReleaseSource(parts[1], parts[2], trimmed.substringBefore("://") + "://" + parts[0])
                else -> null
            }?.takeIf { it.owner.matches(Name) && it.project.matches(Name) }
        }

        private val Name = Regex("[A-Za-z0-9._-]+")
    }
}

/** An installer file of a release. */
data class ReleaseFile(val name: String, val url: String, val size: Long)

data class Release(val tag: String, val beta: Boolean, val files: List<ReleaseFile>) {
    /**
     * The installer for this device, or null when the release has several and none stands out;
     * then the person picks. [remembered] is the kind picked before (see [kindOf]).
     */
    fun installer(remembered: String? = null): ReleaseFile? {
        if (files.size <= 1) return files.firstOrNull()
        remembered?.let { kind -> files.firstOrNull { kindOf(it.name) == kind } }?.let { return it }
        val scored = files.groupBy(::score).toSortedMap(compareByDescending { it })
        return scored.entries.first().value.singleOrNull()
    }

    companion object {
        /** A file name without its version, so the same kind of installer is found again in the next release. */
        fun kindOf(name: String): String = name.lowercase().replace(Regex("v?\\d+(\\.\\d+)*"), "").replace(Regex("[^a-z]+"), "-").trim('-')

        /** Higher is a better fit for a 64-bit ARM handheld or phone. */
        fun score(file: ReleaseFile): Int {
            val name = file.name.lowercase()
            var score = 0
            if (listOf("arm64", "aarch64", "armv8").any { it in name }) score += 3
            if ("universal" in name) score += 1
            if (listOf("x86", "x64", "armeabi", "armv7", "arm32", "chromeos").any { it in name }) score -= 5
            if (listOf("debug", "legacy").any { it in name }) score -= 2
            return score
        }
    }
}

/** Compares version names by their numbers: "v0.10.1" is newer than "0.9". */
object Versions {
    fun numbers(text: String): List<Int> =
        Regex("\\d+(\\.\\d+)*").find(text)?.value?.split('.')?.mapNotNull { it.toIntOrNull() }.orEmpty()

    /** True when [candidate] is a later version than [current]. Names without numbers are newer only when they differ. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        if (a.isEmpty() || b.isEmpty()) return candidate.trim() != current.trim()
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/** Asks a project's site for its releases. */
open class ReleaseFeed(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The newest release with an Android installer; test versions count only with [betas]. Null when there is none. */
    open suspend fun latest(source: ReleaseSource, betas: Boolean): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(source.address).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            parse(response.body.string(), betas)
        }
    }

    fun parse(answer: String, betas: Boolean): Release? =
        (json.parseToJsonElement(answer) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.flag("draft") != true && (betas || it.flag("prerelease") != true) }
            .firstNotNullOfOrNull { release ->
                val files = release["assets"]?.let { it as? JsonArray }.orEmpty().mapNotNull { asset ->
                    val file = asset as? JsonObject ?: return@mapNotNull null
                    val name = file.text("name")?.takeIf { it.endsWith(".apk", ignoreCase = true) } ?: return@mapNotNull null
                    ReleaseFile(name, file.text("browser_download_url") ?: return@mapNotNull null, file["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0)
                }
                val tag = release.text("tag_name") ?: return@firstNotNullOfOrNull null
                if (files.isEmpty()) null else Release(tag, release.flag("prerelease") == true, files)
            }

    private fun JsonObject.text(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
}
