package com.vincitikus.emulationstore.data.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** One sitting: when the game was started and for how long it was played. */
@Serializable
data class PlaySession(val startedAt: Long, val durationMs: Long)

@Serializable
data class Played(val totalMs: Long = 0, val lastPlayedAt: Long = 0, val sessions: List<PlaySession> = emptyList())

@Serializable
private data class PlayLog(val games: Map<String, Played> = emptyMap(), val openKey: String? = null, val openSince: Long = 0)

/**
 * How long each game was played and when. A sitting begins when the app starts a game in an
 * emulator and ends when the app is looked at again, since an emulator does not say when it is
 * closed. It is kept in a file of its own and survives the app being stopped while a game runs.
 */
class PlayTimes(private val store: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private var log = runCatching { json.decodeFromString(PlayLog.serializer(), store.readText()) }.getOrDefault(PlayLog())
    private val _played = MutableStateFlow(log.games)
    val played: StateFlow<Map<String, Played>> = _played.asStateFlow()

    /** A game was started in an emulator. */
    @Synchronized
    fun started(gameKey: String, now: Long = System.currentTimeMillis()) {
        closeOpen(now)
        save(log.copy(openKey = gameKey, openSince = now))
    }

    /** The app is in front again: whatever was being played has ended. */
    @Synchronized
    fun returned(now: Long = System.currentTimeMillis()) {
        if (log.openKey != null) closeOpen(now)
    }

    private fun closeOpen(now: Long) {
        val key = log.openKey ?: return
        val duration = (now - log.openSince).coerceIn(0, LongestSitting)
        val before = log.games[key] ?: Played()
        // A few seconds is an emulator that did not start, not a sitting.
        val after = if (duration < ShortestSitting) before.copy(lastPlayedAt = maxOf(before.lastPlayedAt, log.openSince))
        else Played(before.totalMs + duration, log.openSince, (before.sessions + PlaySession(log.openSince, duration)).takeLast(KeptSittings))
        save(PlayLog(log.games + (key to after)))
    }

    private fun save(next: PlayLog) {
        log = next
        _played.value = next.games
        runCatching {
            store.parentFile?.mkdirs()
            val fresh = File(store.path + ".new")
            fresh.writeText(json.encodeToString(PlayLog.serializer(), next))
            fresh.renameTo(store)
        }
    }

    private companion object {
        const val ShortestSitting = 20_000L
        const val LongestSitting = 12 * 60 * 60 * 1000L
        const val KeptSittings = 400
    }
}
