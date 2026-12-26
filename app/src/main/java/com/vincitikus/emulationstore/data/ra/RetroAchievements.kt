package com.vincitikus.emulationstore.data.ra

import com.vincitikus.emulationstore.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** One achievement of a game, with whether the signed-in player has it. */
data class Achievement(
    val id: Int,
    val title: String,
    val description: String,
    val points: Int,
    /** The badge picture in colour, and the greyed one shown until the achievement is earned. */
    val badgeUrl: String,
    val lockedBadgeUrl: String,
    val earned: Boolean,
)

/** A game's achievements, the earned ones first, each group in the game's own order. */
data class GameAchievements(val achievements: List<Achievement>) {
    val earned: Int get() = achievements.count { it.earned }
    val total: Int get() = achievements.size
}

/** The account could not be used: wrong user name or key. */
class RetroAccountException : IOException("RetroAchievements did not accept the user name and key")

/**
 * Reads achievements from RetroAchievements with the player's own user name and web API key
 * (shown on their RetroAchievements settings page). Nothing is ever written there.
 */
class RetroAchievements(
    private val client: OkHttpClient,
    private val settings: SettingsRepository,
    private val site: HttpUrl = Site.toHttpUrl(),
    /** Where badge pictures are, ending in a slash. */
    private val media: String = Media,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val at: Long, val value: GameAchievements)

    private val kept = ConcurrentHashMap<Int, Kept>()

    val signedIn: Boolean get() = settings.current.prefs.raUser.isNotBlank() && settings.retroKey != null

    /** Checks [user] and [key] with the site and saves them. Throws [RetroAccountException] when they are refused. */
    suspend fun signIn(user: String, key: String) {
        val profile = call("API_GetUserProfile.php", user.trim(), key.trim()) { addQueryParameter("u", user.trim()) }
        if (profile.text("User") == null) throw RetroAccountException()
        settings.setRetroAccount(profile.text("User") ?: user.trim(), key.trim())
        kept.clear()
    }

    suspend fun signOut() {
        settings.setRetroAccount("", "")
        kept.clear()
    }

    /**
     * The achievements of the game RetroAchievements knows as [gameId], or null when nobody is
     * signed in. An answer is reused for a few minutes; [fresh] asks again.
     */
    suspend fun achievements(gameId: Int, fresh: Boolean = false): GameAchievements? {
        val user = settings.current.prefs.raUser.takeIf { it.isNotBlank() } ?: return null
        val key = settings.retroKey ?: return null
        kept[gameId]?.takeIf { !fresh && now() - it.at < KeepMs }?.let { return it.value }
        val game = call("API_GetGameInfoAndUserProgress.php", user, key) {
            addQueryParameter("u", user).addQueryParameter("g", gameId.toString())
        }
        return parse(game, media).also { kept[gameId] = Kept(now(), it) }
    }

    private suspend fun call(page: String, user: String, key: String, query: HttpUrl.Builder.() -> HttpUrl.Builder): JsonObject =
        withContext(Dispatchers.IO) {
            if (user.isBlank() || key.isBlank()) throw RetroAccountException()
            val url = site.newBuilder().addPathSegments("API/$page").addQueryParameter("y", key).query().build()
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) throw RetroAccountException()
                if (!response.isSuccessful) throw IOException("RetroAchievements answered ${response.code}")
                runCatching { Json.parseToJsonElement(response.body.string()).jsonObject }
                    .getOrElse { throw IOException("RetroAchievements sent an answer that cannot be read", it) }
            }
        }

    companion object {
        private const val KeepMs = 5 * 60_000L
        const val Site = "https://retroachievements.org/"
        const val Media = "https://media.retroachievements.org/Badge/"

        private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        private fun JsonObject.number(name: String): Int? = (this[name] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

        /** Reads the site's answer. A game without achievements sends an empty list where the others send a map by id. */
        fun parse(game: JsonObject, media: String = Media): GameAchievements {
            val all = (game["Achievements"] as? JsonObject)?.values.orEmpty().mapNotNull { it as? JsonObject }
            val list = all.sortedWith(compareBy<JsonObject>({ it.number("DisplayOrder") ?: 0 }, { it.number("ID") ?: 0 })).mapNotNull { one ->
                val badge = one.text("BadgeName") ?: return@mapNotNull null
                Achievement(
                    id = one.number("ID") ?: return@mapNotNull null,
                    title = one.text("Title").orEmpty(),
                    description = one.text("Description").orEmpty(),
                    points = one.number("Points") ?: 0,
                    badgeUrl = "$media$badge.png",
                    lockedBadgeUrl = "$media${badge}_lock.png",
                    earned = one.text("DateEarned") != null || one.text("DateEarnedHardcore") != null,
                )
            }
            return GameAchievements(list.sortedByDescending { it.earned })
        }
    }
}
