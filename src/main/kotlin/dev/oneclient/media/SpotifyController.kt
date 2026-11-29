package dev.oneclient.media

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.polyfrost.oneconfig.api.platform.v1.Platform
import java.awt.Desktop
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

object SpotifyController {
    var track by mutableStateOf(SpotifyTrack.EMPTY)
        private set

    var playlists by mutableStateOf<List<SpotifyPlaylist>>(emptyList())
        private set

    var playlistsLoading by mutableStateOf(false)
        private set

    var playlistError by mutableStateOf<String?>(null)
        private set

    var currentContext by mutableStateOf("")
        private set

    var isLaunchingSpotify by mutableStateOf(false)
        private set

    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "OneClientMedia-SMTC").apply { isDaemon = true }
    }
    private val cliExecutor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "OneClientMedia-CLI").apply { isDaemon = true }
    }

    private val likedTracksCache = ConcurrentHashMap<String, Boolean>()
    private val pendingLikedChecks = ConcurrentHashMap.newKeySet<String>()
    var likedTracksVersion by mutableStateOf(0)
        private set

    fun isTrackLiked(trackUri: String): Boolean {
        // Read snapshot state so Compose recomposes whenever liked status loads or changes
        @Suppress("UNUSED_VARIABLE")
        val version = likedTracksVersion
        return likedTracksCache[trackUri] ?: false
    }

    fun markTracksLiked(trackUris: List<String>, liked: Boolean) {
        var changed = false
        for (uri in trackUris) {
            if (!uri.startsWith("spotify:track:")) continue
            if (likedTracksCache.put(uri, liked) != liked) {
                changed = true
            }
        }
        if (changed) {
            Platform.screen().runOnUiThread {
                likedTracksVersion++
            }
        }
    }

    fun checkTracksLikedBatch(trackUris: List<String>) {
        val toCheck = trackUris
            .filter { it.startsWith("spotify:track:") && !likedTracksCache.containsKey(it) && pendingLikedChecks.add(it) }
            .distinct()
        if (toCheck.isEmpty()) return

        cliExecutor.execute {
            try {
                val results = SpotifyCli.checkTracksLiked(toCheck)
                if (results.isNotEmpty()) {
                    for ((uri, liked) in results) {
                        likedTracksCache[uri] = liked
                    }
                    Platform.screen().runOnUiThread {
                        likedTracksVersion++
                    }
                }
            } finally {
                pendingLikedChecks.removeAll(toCheck.toSet())
            }
        }
    }

    fun toggleTrackLiked(trackUri: String) {
        if (!trackUri.startsWith("spotify:track:")) return
        val current = likedTracksCache[trackUri] ?: false
        val newTarget = !current
        // Optimistic update on UI thread
        likedTracksCache[trackUri] = newTarget
        Platform.screen().runOnUiThread {
            likedTracksVersion++
        }

        cliExecutor.execute {
            val success = SpotifyCli.setTrackLiked(trackUri, newTarget)
            if (!success) {
                // Revert on failure
                likedTracksCache[trackUri] = current
                Platform.screen().runOnUiThread {
                    likedTracksVersion++
                }
            }
        }
    }

    private val initialized = AtomicBoolean(false)
    private var uiOpenCount = 0
    @Volatile
    private var hudActiveUntilMs = 0L
    private var pollTask: ScheduledFuture<*>? = null
    private var lastContextPollMs = 0L
    private var lastBgLaunchAttemptMs = 0L

    fun initialize() {
        if (!initialized.compareAndSet(false, true)) return
        Runtime.getRuntime().addShutdownHook(Thread({
            SmtcBridge.stopProcess()
            executor.shutdownNow()
            cliExecutor.shutdownNow()
        }, "OneClientMedia-Shutdown"))
        startPollingLoop()
    }

    fun onUiOpened() {
        synchronized(this) { uiOpenCount++ }
        executor.execute {
            val state = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
            updateTrack(state, forceSync = true)
            if (!state.active && !state.spotifyRunning && SpotifyConfig.autoStartBackground) {
                launchSpotifyInBackgroundInternal(playAfterStart = false)
            } else if (state.active) {
                refreshContextAsync()
            }
        }
        if (playlists.isEmpty()) {
            loadPlaylists(force = false)
        }
    }

    fun onUiClosed() {
        synchronized(this) {
            if (uiOpenCount > 0) uiOpenCount--
        }
    }

    fun markHudActive() {
        hudActiveUntilMs = System.currentTimeMillis() + 4000L
    }

    private fun shouldPoll(): Boolean {
        if (!SpotifyConfig.isEnabled) return false
        return uiOpenCount > 0 || System.currentTimeMillis() < hudActiveUntilMs
    }

    private fun startPollingLoop() {
        pollTask?.cancel(false)
        pollTask = executor.scheduleWithFixedDelay({
            try {
                if (shouldPoll()) {
                    val result = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
                    val trackChanged = result.title != track.title || result.artist != track.artist
                    updateTrack(result, forceSync = false)
                    val now = System.currentTimeMillis()
                    if (uiOpenCount > 0 && result.active && (trackChanged || now - lastContextPollMs > 8000L)) {
                        refreshContextAsync()
                    }
                }
            } catch (_: Throwable) {
            }
        }, 250L, 800L, TimeUnit.MILLISECONDS)
    }

    fun refreshNow() {
        executor.execute {
            val result = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
            updateTrack(result, forceSync = true)
            if (result.active) refreshContextAsync()
        }
    }

    fun next() {
        executor.execute {
            val result = runAction("next", announceSkip = true)
            if (!result.active && SpotifyCli.isAvailable()) {
                SpotifyCli.next()
                Thread.sleep(150L)
                updateTrack(SmtcBridge.send("state", SpotifyConfig.spotifyOnly), forceSync = true)
            }
        }
    }

    fun previous() {
        executor.execute {
            val result = runAction("prev", announceSkip = true)
            if (!result.active && SpotifyCli.isAvailable()) {
                SpotifyCli.previous()
                Thread.sleep(150L)
                updateTrack(SmtcBridge.send("state", SpotifyConfig.spotifyOnly), forceSync = true)
            }
        }
    }

    fun togglePlayPause() {
        executor.execute {
            val live = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
            if (live.active) {
                val actionCmd = if (live.isPlaying) "pause" else "play"
                runAction(actionCmd, announceSkip = false)
            } else {
                val result = runAction("play", announceSkip = false)
                if (!result.active && SpotifyCli.isAvailable()) {
                    SpotifyCli.play()
                    Thread.sleep(200L)
                    updateTrack(SmtcBridge.send("state", SpotifyConfig.spotifyOnly), forceSync = true)
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        executor.execute {
            val result = SmtcBridge.send("seek:$clamped", SpotifyConfig.spotifyOnly)
            if (!result.active && SpotifyCli.isAvailable()) {
                SpotifyCli.seek(clamped)
            }
            updateTrack(result, forceSync = true)
        }
    }

    fun loadPlaylists(force: Boolean = false) {
        if (playlistsLoading) return
        if (!force && playlists.isNotEmpty()) return
        cliExecutor.execute {
            loadPlaylistsInternal()
        }
    }

    private fun loadPlaylistsInternal() {
        Platform.screen().runOnUiThread {
            playlistsLoading = true
            playlistError = null
        }
        val (loaded, err) = SpotifyCli.fetchPlaylists()
        Platform.screen().runOnUiThread {
            if (loaded.isNotEmpty()) playlists = loaded
            playlistError = err
            playlistsLoading = false
        }
    }

    fun createPlaylist(name: String, onFinished: (Boolean) -> Unit) {
        cliExecutor.execute {
            val ok = SpotifyCli.createPlaylist(name)
            if (ok) {
                loadPlaylistsInternal()
            }
            Platform.screen().runOnUiThread {
                onFinished(ok)
            }
        }
    }

    fun playPlaylist(uriOrUrl: String, displayName: String? = null) {
        val uri = SpotifyPlaylist.normalizeUri(uriOrUrl) ?: return
        executor.execute {
            val current = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
            if (!current.spotifyRunning && SpotifyConfig.autoStartBackground) {
                launchSpotifyInBackgroundInternal(playAfterStart = false)
            }
            var played = SpotifyCli.playUri(uri)
            if (!played) {
                openUriQuietly(uri)
                Thread.sleep(600L)
                SmtcBridge.send("play", SpotifyConfig.spotifyOnly)
                played = true
            }
            if (played) {
                Thread.sleep(400L)
                val updated = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
                updateTrack(updated, forceSync = true)
                refreshContextInternal(fallbackName = displayName)
            }
        }
    }

    fun launchSpotifyBackground(playAfterStart: Boolean = false) {
        executor.execute {
            launchSpotifyInBackgroundInternal(playAfterStart)
        }
    }

    private fun launchSpotifyInBackgroundInternal(playAfterStart: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastBgLaunchAttemptMs < 2000L) return
        lastBgLaunchAttemptMs = now

        Platform.screen().runOnUiThread { isLaunchingSpotify = true }
        try {
            // First attempt: use spotify_cli open directly if available, else launch silently
            if (SpotifyCli.isAvailable()) {
                SpotifyCli.open()
            }
            var state = SmtcBridge.launchBackground(SpotifyConfig.spotifyOnly)
            updateTrack(state, forceSync = true)

            for (i in 0..12) {
                if (state.active) break
                Thread.sleep(350L)
                state = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
                updateTrack(state, forceSync = true)
            }

            if (playAfterStart) {
                if (state.active && !state.isPlaying) {
                    if (SpotifyCli.isAvailable()) {
                        SpotifyCli.play()
                    } else {
                        SmtcBridge.send("play", SpotifyConfig.spotifyOnly)
                    }
                    Thread.sleep(300L)
                    state = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
                    updateTrack(state, forceSync = true)
                } else if (!state.active) {
                    if (SpotifyCli.isAvailable()) {
                        SpotifyCli.play()
                        Thread.sleep(300L)
                        state = SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
                        updateTrack(state, forceSync = true)
                    } else {
                        SmtcBridge.send("play", SpotifyConfig.spotifyOnly)
                    }
                }
            }
            if (playlists.isEmpty()) {
                loadPlaylistsInternal()
            }
        } finally {
            Platform.screen().runOnUiThread { isLaunchingSpotify = false }
        }
    }

    private fun runAction(cmd: String, announceSkip: Boolean): SpotifyTrack {
        val prevTitle = track.title
        var result = SmtcBridge.send(cmd, SpotifyConfig.spotifyOnly)
        if (!result.active && !result.spotifyRunning && SpotifyConfig.autoStartBackground) {
            launchSpotifyInBackgroundInternal(playAfterStart = true)
            result = if (cmd == "toggle") {
                SmtcBridge.send("state", SpotifyConfig.spotifyOnly)
            } else {
                SmtcBridge.send(cmd, SpotifyConfig.spotifyOnly)
            }
        }
        updateTrack(result, forceSync = true)
        if (result.active) refreshContextAsync()
        if (announceSkip && SpotifyConfig.chatFeedback && result.active && result.title.isNotBlank() && result.title != prevTitle) {
            val artistPart = if (result.artist.isNotBlank()) " — ${result.artist}" else ""
            Platform.screen().runOnUiThread {
                Platform.screen().showMessage("§a[Music]§r Now playing: §f${result.title}$artistPart")
            }
        }
        return result
    }

    private fun refreshContextAsync(fallbackName: String? = null) {
        lastContextPollMs = System.currentTimeMillis()
        cliExecutor.execute {
            refreshContextInternal(fallbackName)
        }
    }

    private fun refreshContextInternal(fallbackName: String? = null) {
        lastContextPollMs = System.currentTimeMillis()
        val ctx = SpotifyCli.fetchCurrentContext().ifBlank { fallbackName.orEmpty() }
        if (ctx.isNotBlank() && ctx != currentContext) {
            Platform.screen().runOnUiThread {
                currentContext = ctx
            }
        }
    }

    fun openUi() {
        Platform.screen().runOnUiThread {
            val current = Platform.screen().current<Any?>()
            if (current is SpotifyControllerScreen) {
                current.dismiss()
            } else {
                Platform.screen().display(SpotifyControllerScreen(current))
            }
        }
    }

    private val SAFE_SPOTIFY_URI_REGEX = Regex("^spotify:(playlist|album|artist|track|user|collection)(:[A-Za-z0-9]+)+$")

    fun openSpotifyWindow() {
        executor.execute {
            openUriQuietly("spotify:")
        }
    }

    private fun openUriQuietly(uri: String) {
        if (uri != "spotify:" && !SAFE_SPOTIFY_URI_REGEX.matches(uri)) {
            return
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI(uri))
            }
        } catch (_: Exception) {
        }
    }

    private fun updateTrack(next: SpotifyTrack, forceSync: Boolean) {
        Platform.screen().runOnUiThread {
            val cur = track
            val sameTrack = next.active && cur.active &&
                next.title == cur.title && next.artist == cur.artist && next.album == cur.album

            if (sameTrack && cur.isPlaying && next.isPlaying && !forceSync) {
                val now = System.currentTimeMillis()
                val localPos = cur.currentPositionMs(now)
                val drift = abs(localPos - next.positionMs)
                if (drift < 1800L) {
                    track = next.copy(
                        positionMs = cur.positionMs,
                        updatedAtMs = cur.updatedAtMs
                    )
                    return@runOnUiThread
                }
            }
            track = next
        }
    }
}
