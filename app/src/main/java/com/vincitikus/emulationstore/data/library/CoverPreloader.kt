package com.vincitikus.emulationstore.data.library

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class CoverProgress(val running: Boolean = false, val done: Int = 0, val failed: Int = 0, val total: Int = 0)

/** Downloads every game's cover into the image cache, so browsing offline still shows art. */
class CoverPreloader(private val context: Context, private val library: LibraryRepository, private val scope: CoroutineScope) {
    private val _progress = MutableStateFlow(CoverProgress())
    val progress: StateFlow<CoverProgress> = _progress.asStateFlow()
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        val urls = library.library.value?.games?.mapNotNull { it.coverUrl }?.distinct().orEmpty()
        _progress.value = CoverProgress(running = true, total = urls.size)
        val loader = SingletonImageLoader.get(context)
        job = scope.launch {
            val gate = Semaphore(6)
            urls.map { url ->
                launch {
                    gate.withPermit {
                        // Fetch into the disk cache only; decoding thousands of covers would waste memory.
                        val request = ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).size(1, 1).build()
                        val ok = loader.execute(request) is SuccessResult
                        _progress.update { if (ok) it.copy(done = it.done + 1) else it.copy(failed = it.failed + 1) }
                    }
                }
            }.forEach { it.join() }
            _progress.update { it.copy(running = false) }
        }
    }

    fun cancel() {
        job?.cancel()
        _progress.update { it.copy(running = false) }
    }
}
