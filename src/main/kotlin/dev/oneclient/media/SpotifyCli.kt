package dev.oneclient.media

import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import org.apache.logging.log4j.LogManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object SpotifyCli {
    private val logger = LogManager.getLogger(SpotifyConstants.NAME)

    private var cachedCliPath: String? = null
    private var checkedCli = false
    private var cachedUserUri: String? = null
    private var lastNowPlayingUri: String = ""
    private var lastNowPlayingColor: Int = 0xFF1DB954.toInt()
    private var nowPlayingArtRev: Int = 0

    private val trackImageCache = ConcurrentHashMap<String, String>()
    private val playlistImageCache = ConcurrentHashMap<String, String>()
    private val artistImageCache = ConcurrentHashMap<String, String>()
    private val albumImageCache = ConcurrentHashMap<String, String>()
    private val artFileCache = ConcurrentHashMap<String, Path>()

    private val cacheDir: Path by lazy {
        FabricLoader.getInstance().configDir.resolve(SpotifyConstants.ID).resolve("cache").also {
            Files.createDirectories(it)
        }
    }

    fun resolveCliPath(): String? {
        if (checkedCli) return cachedCliPath
        checkedCli = true

        val candidates = linkedSetOf<Path>()

        val localAppData = System.getenv("LOCALAPPDATA")
        if (!localAppData.isNullOrBlank()) {
            candidates.add(Paths.get(localAppData, "Microsoft", "WindowsApps", "spotify_cli.exe").toAbsolutePath())
        }
        val userProfile = System.getenv("USERPROFILE")
        if (!userProfile.isNullOrBlank()) {
            candidates.add(Paths.get(userProfile, "AppData", "Local", "Microsoft", "WindowsApps", "spotify_cli.exe").toAbsolutePath())
        }

        for (candidatePath in candidates) {
            if (!Files.exists(candidatePath, LinkOption.NOFOLLOW_LINKS)) continue
            val candidate = candidatePath.toString()
            try {
                val proc = ProcessBuilder(candidate, "--version").start()
                if (proc.waitFor(1500L, TimeUnit.MILLISECONDS) && proc.exitValue() == 0) {
                    cachedCliPath = candidate
                    logger.info("Found working Spotify CLI: {}", candidate)
                    return candidate
                }
                proc.destroyForcibly()
            } catch (_: Exception) {
            }
        }

        return null
    }

    fun isAvailable(): Boolean = resolveCliPath() != null

    fun getLikedSongsUri(): String {
        cachedUserUri?.let { return it }
        val cli = resolveCliPath() ?: return "spotify:user:collection"
        val out = runCli(cli, listOf("me", "--format", "json"), timeoutMs = 2500L)
        if (out != null) {
            try {
                val obj = JsonParser.parseString(out).asJsonObject
                val user = obj.get("username")?.asString
                if (!user.isNullOrBlank()) {
                    val uri = "spotify:user:$user:collection"
                    cachedUserUri = uri
                    return uri
                }
            } catch (_: Exception) {}
        }
        return "spotify:user:collection"
    }

    fun fetchPlaylists(): Pair<List<SpotifyPlaylist>, String?> {
        val cli = resolveCliPath()
            ?: return emptyList<SpotifyPlaylist>() to "spotify_cli not found; install spotify_cli or paste a Spotify link."

        val result = ArrayList<SpotifyPlaylist>()
        val seenUris = HashSet<String>()

        // 1. Liked Songs (Favorites) pinned first
        val likedUri = getLikedSongsUri()
        seenUris.add(likedUri)
        seenUris.add("spotify:user:collection")
        result.add(
            SpotifyPlaylist(
                name = "Liked Songs",
                uri = likedUri,
                subtitle = "Your Favorites Library",
                isLikedSongs = true
            )
        )

        // 2. Fetch playlists from folder hierarchy
        var folderFailed = false
        runCli(cli, listOf("folder", "list", "--recursive", "--format", "json"))?.let { json ->
            try {
                val obj = JsonParser.parseString(json).asJsonObject
                val items = obj.getAsJsonArray("items")
                if (items != null) {
                    for (el in items) {
                        val item = el.asJsonObject
                        val type = item.get("type")?.asString ?: continue
                        if (type != "playlist") continue
                        val name = item.get("name")?.asString ?: continue
                        val uri = item.get("uri")?.asString ?: continue
                        if (seenUris.add(uri)) {
                            result.add(SpotifyPlaylist(name = name, uri = uri, subtitle = "Playlist"))
                        }
                    }
                }
            } catch (e: Exception) {
                folderFailed = true
                logger.debug("Failed parsing folder list: {}", e.message)
            }
        } ?: run { folderFailed = true }

        // 3. Check library list for user's saved playlists & albums
        runCli(cli, listOf("library", "list", "--type", "playlist", "--limit", "50", "--format", "json"))?.let { json ->
            try {
                val obj = JsonParser.parseString(json).asJsonObject
                val items = obj.getAsJsonArray("items")
                if (items != null) {
                    for (el in items) {
                        val item = el.asJsonObject
                        val name = item.get("name")?.asString ?: continue
                        val uri = item.get("uri")?.asString ?: continue
                        val type = item.get("type")?.asString ?: "playlist"
                        if (seenUris.add(uri)) {
                            val sub = if (type == "album") "Album" else "Playlist"
                            result.add(SpotifyPlaylist(name = name, uri = uri, subtitle = sub))
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        val error = if (result.size <= 1 && folderFailed) {
            "Start Spotify to load your playlists."
        } else {
            null
        }
        return result to error
    }

    fun fetchPlaylistTracks(playlistUri: String): List<SpotifySongItem> {
        val cli = resolveCliPath() ?: return emptyList()
        val targetUri = if (playlistUri == "spotify:user:collection" || playlistUri.endsWith(":collection")) {
            getLikedSongsUri()
        } else {
            playlistUri
        }

        val out = runCli(cli, listOf("playlist", "get", targetUri, "--format", "json"), timeoutMs = 8000L)
            ?: return emptyList()

        val list = ArrayList<SpotifySongItem>()
        try {
            val obj = JsonParser.parseString(out).asJsonObject
            val tracks = obj.getAsJsonArray("tracks")
            if (tracks != null) {
                for (el in tracks) {
                    val t = el.asJsonObject
                    val name = t.get("name")?.asString ?: continue
                    val uri = t.get("uri")?.asString ?: continue
                    val album = t.get("album")?.asString ?: ""
                    val artistsArr = t.getAsJsonArray("artists")
                    val artist = if (artistsArr != null && artistsArr.size() > 0) {
                        artistsArr.joinToString(", ") { it.asString }
                    } else ""
                    val cachedImg = trackImageCache[uri].orEmpty()
                    list.add(SpotifySongItem(name = name, artist = artist, uri = uri, album = album, imageUrl = cachedImg))
                }
            }
        } catch (e: Exception) {
            logger.debug("fetchPlaylistTracks failed: {}", e.message)
        }
        return list
    }

    private fun normalizeImageUrl(raw: String): String {
        return when {
            raw.startsWith("spotify:image:") -> "https://i.scdn.co/image/" + raw.removePrefix("spotify:image:")
            else -> raw
        }
    }

    private fun lookupEntityImage(
        uri: String,
        prefix: String,
        urlCache: ConcurrentHashMap<String, String>
    ): Path? {
        if (uri.isBlank() || uri.endsWith(":collection")) return null

        val cachedPath = artFileCache[uri]
        if (cachedPath != null && Files.isRegularFile(cachedPath) && Files.size(cachedPath) > 0L) {
            return cachedPath
        }

        val id = uri.substringAfterLast(":").replace(Regex("[^A-Za-z0-9_-]"), "_")
        val target = cacheDir.resolve("${prefix}_$id.png")
        if (Files.isRegularFile(target) && Files.size(target) > 0L) {
            artFileCache[uri] = target
            return target
        }

        val knownUrl = urlCache[uri]
        if (!knownUrl.isNullOrBlank()) {
            if (downloadImage(knownUrl, target)) {
                artFileCache[uri] = target
                return target
            }
        }

        val cli = resolveCliPath() ?: return null
        val out = runCli(cli, listOf("lookup", uri, "--format", "json"), timeoutMs = 2500L) ?: return null
        return try {
            val obj = JsonParser.parseString(out).asJsonObject
            val entities = obj.getAsJsonArray("entities")
            if (entities != null && entities.size() > 0) {
                val ent = entities[0].asJsonObject
                val imgUrl = ent.get("image_url")?.asString?.let(::normalizeImageUrl)
                if (!imgUrl.isNullOrBlank()) {
                    urlCache[uri] = imgUrl
                    if (downloadImage(imgUrl, target)) {
                        artFileCache[uri] = target
                        target
                    } else null
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun lookupTrackImage(trackUri: String): Path? =
        lookupEntityImage(trackUri, "track", trackImageCache)

    fun lookupPlaylistImage(playlistUri: String): Path? =
        lookupEntityImage(playlistUri, "playlist", playlistImageCache)

    fun lookupArtistImage(artistUri: String): Path? =
        lookupEntityImage(artistUri, "artist", artistImageCache)

    fun lookupAlbumImage(albumUri: String): Path? =
        lookupEntityImage(albumUri, "album", albumImageCache)

    fun searchAll(query: String): SpotifySearchResult {
        val cli = resolveCliPath() ?: return SpotifySearchResult()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return SpotifySearchResult()

        val out = runCli(cli, listOf("search", trimmed, "--limit", "12", "--format", "json"), timeoutMs = 3500L)
            ?: return SpotifySearchResult()

        val artists = ArrayList<SpotifyArtistItem>()
        val tracks = ArrayList<SpotifySongItem>()
        try {
            val obj = JsonParser.parseString(out).asJsonObject

            obj.getAsJsonArray("artists")?.forEach { el ->
                val a = el.asJsonObject
                val name = a.get("name")?.asString ?: return@forEach
                val uri = a.get("uri")?.asString ?: return@forEach
                val cdnUrl = normalizeImageUrl(a.get("image")?.asString ?: "")
                if (cdnUrl.isNotBlank()) artistImageCache[uri] = cdnUrl
                artists.add(SpotifyArtistItem(name = name, uri = uri, imageUrl = cdnUrl))
            }

            obj.getAsJsonArray("tracks")?.forEach { el ->
                val t = el.asJsonObject
                val name = t.get("name")?.asString ?: return@forEach
                val uri = t.get("uri")?.asString ?: return@forEach
                val artistsArr = t.getAsJsonArray("artists")
                val artist = if (artistsArr != null && artistsArr.size() > 0) {
                    artistsArr.joinToString(", ") { it.asString }
                } else ""
                val cdnUrl = normalizeImageUrl(t.get("image")?.asString ?: "")
                if (cdnUrl.isNotBlank()) trackImageCache[uri] = cdnUrl
                tracks.add(SpotifySongItem(name = name, artist = artist, uri = uri, imageUrl = cdnUrl))
            }
        } catch (e: Exception) {
            logger.debug("searchAll failed: {}", e.message)
        }
        return SpotifySearchResult(artists = artists, tracks = tracks)
    }

    fun searchSongs(query: String): List<SpotifySongItem> = searchAll(query).tracks

    fun fetchArtistProfile(artist: SpotifyArtistItem): SpotifyArtistProfile {
        val cli = resolveCliPath() ?: return SpotifyArtistProfile(name = artist.name, uri = artist.uri, imageUrl = artist.imageUrl)
        var description = ""
        var imageUrl = artist.imageUrl

        runCli(cli, listOf("lookup", artist.uri, "--format", "json"), timeoutMs = 2500L)?.let { json ->
            try {
                val obj = JsonParser.parseString(json).asJsonObject
                val entities = obj.getAsJsonArray("entities")
                if (entities != null && entities.size() > 0) {
                    val ent = entities[0].asJsonObject
                    description = ent.get("description")?.asString ?: ""
                    val img = ent.get("image_url")?.asString?.let(::normalizeImageUrl) ?: ""
                    if (img.isNotBlank()) {
                        imageUrl = img
                        artistImageCache[artist.uri] = img
                    }
                }
            } catch (_: Exception) {}
        }

        val tracks = ArrayList<SpotifySongItem>()
        runCli(cli, listOf("search", artist.name, "--type", "track", "--limit", "12", "--format", "json"), timeoutMs = 3000L)?.let { json ->
            try {
                val obj = JsonParser.parseString(json).asJsonObject
                obj.getAsJsonArray("tracks")?.forEach { el ->
                    val t = el.asJsonObject
                    val name = t.get("name")?.asString ?: return@forEach
                    val uri = t.get("uri")?.asString ?: return@forEach
                    val artistsArr = t.getAsJsonArray("artists")
                    val artistText = if (artistsArr != null && artistsArr.size() > 0) {
                        artistsArr.joinToString(", ") { it.asString }
                    } else ""
                    val cdnUrl = normalizeImageUrl(t.get("image")?.asString ?: "")
                    if (cdnUrl.isNotBlank()) trackImageCache[uri] = cdnUrl
                    tracks.add(SpotifySongItem(name = name, artist = artistText, uri = uri, imageUrl = cdnUrl))
                }
            } catch (_: Exception) {}
        }

        val albums = ArrayList<SpotifyAlbumItem>()
        runCli(cli, listOf("search", artist.name, "--type", "album", "--limit", "6", "--format", "json"), timeoutMs = 3000L)?.let { json ->
            try {
                val obj = JsonParser.parseString(json).asJsonObject
                obj.getAsJsonArray("albums")?.forEach { el ->
                    val a = el.asJsonObject
                    val name = a.get("name")?.asString ?: return@forEach
                    val uri = a.get("uri")?.asString ?: return@forEach
                    val artistsArr = a.getAsJsonArray("artists")
                    val artistText = if (artistsArr != null && artistsArr.size() > 0) {
                        artistsArr.joinToString(", ") { it.asString }
                    } else ""
                    val cdnUrl = normalizeImageUrl(a.get("image")?.asString ?: "")
                    if (cdnUrl.isNotBlank()) albumImageCache[uri] = cdnUrl
                    albums.add(SpotifyAlbumItem(name = name, artist = artistText, uri = uri, imageUrl = cdnUrl))
                }
            } catch (_: Exception) {}
        }

        return SpotifyArtistProfile(
            name = artist.name,
            uri = artist.uri,
            description = description,
            imageUrl = imageUrl,
            topTracks = tracks,
            albums = albums
        )
    }

    fun createPlaylist(name: String, description: String = ""): Boolean {
        val cli = resolveCliPath() ?: return false
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val args = mutableListOf("playlist", "create", trimmed)
        if (description.isNotBlank()) {
            args.add("--description")
            args.add(description)
        }
        val out = runCli(cli, args, timeoutMs = 4000L)
        return out != null
    }

    fun addTrackToPlaylist(playlistUri: String, trackUri: String): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("playlist", "add", playlistUri, trackUri), timeoutMs = 4000L)
        return out != null
    }

    fun fetchNowPlayingTrack(artFile: Path): SpotifyTrack? {
        val cli = resolveCliPath() ?: return null
        val out = runCli(cli, listOf("now-playing", "--format", "json"), timeoutMs = 2000L) ?: return null
        return try {
            val obj = JsonParser.parseString(out).asJsonObject
            val cp = obj.getAsJsonObject("currently_playing") ?: return null
            val desc = cp.get("description")?.asString ?: ""
            val uri = cp.get("uri")?.asString ?: ""
            val isPlaying = cp.get("is_playing")?.asBoolean ?: false

            if (desc.isBlank() && uri.isBlank()) return null

            val parts = desc.split(" — ", limit = 2)
            val title = parts.getOrNull(0)?.trim() ?: desc
            val artist = parts.getOrNull(1)?.trim() ?: ""

            var hasArt = false
            if (uri != lastNowPlayingUri && uri.isNotBlank()) {
                lastNowPlayingUri = uri
                nowPlayingArtRev++
                val lookupOut = runCli(cli, listOf("lookup", uri, "--format", "json"), timeoutMs = 2000L)
                if (lookupOut != null) {
                    try {
                        val lookupObj = JsonParser.parseString(lookupOut).asJsonObject
                        val entities = lookupObj.getAsJsonArray("entities")
                        if (entities != null && entities.size() > 0) {
                            val ent = entities[0].asJsonObject
                            val imgUrl = ent.get("image_url")?.asString
                            if (!imgUrl.isNullOrBlank()) {
                                val downloaded = downloadImage(imgUrl, artFile)
                                if (downloaded) {
                                    hasArt = true
                                    lastNowPlayingColor = SpotifyTrack.extractDominantColor(artFile)
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            } else {
                hasArt = Files.isRegularFile(artFile) && Files.size(artFile) > 0L
            }

            SpotifyTrack(
                active = true,
                spotifyRunning = true,
                isSpotify = true,
                app = "Spotify",
                title = title,
                artist = artist,
                album = "",
                status = if (isPlaying) "Playing" else "Paused",
                positionMs = 0L,
                durationMs = 0L,
                hasArt = hasArt,
                artRevision = nowPlayingArtRev,
                dominantColorInt = lastNowPlayingColor,
                updatedAtMs = System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun isAllowedImageHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "i.scdn.co" || h.endsWith(".scdn.co") || h.endsWith(".spotifycdn.com")
    }

    private fun downloadImage(imageUrl: String, targetFile: Path): Boolean {
        return try {
            val uri = URI.create(imageUrl)
            if (!uri.scheme.equals("https", ignoreCase = true) ||
                !isAllowedImageHost(uri.host)
            ) {
                return false
            }
            val conn = uri.toURL().openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 3000
            conn.readTimeout = 4000
            conn.setRequestProperty("User-Agent", "OneClientMedia/1.0")
            if (conn.responseCode == 200) {
                conn.inputStream.use { input ->
                    val tmp = targetFile.resolveSibling(targetFile.fileName.toString() + ".tmp")
                    Files.copy(input, tmp, StandardCopyOption.REPLACE_EXISTING)
                    Files.move(tmp, targetFile, StandardCopyOption.REPLACE_EXISTING)
                }
                true
            } else {
                false
            }
        } catch (e: Exception) {
            logger.debug("Failed downloading album art: {}", e.message)
            false
        }
    }

    fun fetchCurrentContext(): String {
        val cli = resolveCliPath() ?: return ""
        val json = runCli(cli, listOf("now-playing", "--format", "json"), timeoutMs = 2000L) ?: return ""
        return try {
            val obj = JsonParser.parseString(json).asJsonObject
            val cp = obj.getAsJsonObject("currently_playing") ?: return ""
            cp.get("context_description")?.asString ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun open(uri: String? = null): Boolean {
        val cli = resolveCliPath() ?: return false
        val args = if (!uri.isNullOrBlank()) listOf("open", uri) else listOf("open")
        val out = runCli(cli, args, timeoutMs = 3000L)
        return out != null
    }

    fun playUri(uri: String): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("play", uri), timeoutMs = 4500L)
        return out != null
    }

    fun isTrackLiked(trackUri: String): Boolean {
        return checkTracksLiked(listOf(trackUri))[trackUri] ?: false
    }

    fun checkTracksLiked(trackUris: List<String>): Map<String, Boolean> {
        val valid = trackUris.filter { it.startsWith("spotify:track:") }.distinct()
        if (valid.isEmpty()) return emptyMap()
        val cli = resolveCliPath() ?: return emptyMap()
        val result = HashMap<String, Boolean>(valid.size)
        for (chunk in valid.chunked(25)) {
            val args = ArrayList<String>(chunk.size + 4)
            args.add("library")
            args.add("contains")
            args.addAll(chunk)
            args.add("--format")
            args.add("json")
            val out = runCli(cli, args, timeoutMs = 4000L) ?: continue
            try {
                val obj = JsonParser.parseString(out).asJsonObject
                val contains = obj.getAsJsonObject("contains") ?: continue
                for (uri in chunk) {
                    val el = contains.get(uri)
                    if (el != null && !el.isJsonNull) {
                        result[uri] = el.asBoolean
                    }
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    fun setTrackLiked(trackUri: String, liked: Boolean): Boolean {
        if (!trackUri.startsWith("spotify:track:")) return false
        val cli = resolveCliPath() ?: return false
        val cmd = if (liked) "add" else "remove"
        val out = runCli(cli, listOf("library", cmd, trackUri), timeoutMs = 3000L)
        return out != null
    }

    fun play(): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("play"), timeoutMs = 3000L)
        return out != null
    }

    fun pause(): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("pause"), timeoutMs = 3000L)
        return out != null
    }

    fun next(): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("next"), timeoutMs = 3000L)
        return out != null
    }

    fun previous(): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("previous"), timeoutMs = 3000L)
        return out != null
    }

    fun seek(positionMs: Long): Boolean {
        val cli = resolveCliPath() ?: return false
        val out = runCli(cli, listOf("seek", positionMs.toString()), timeoutMs = 3000L)
        return out != null
    }

    private fun runCli(cli: String, args: List<String>, timeoutMs: Long = 4000L): String? {
        return try {
            val cmd = ArrayList<String>(args.size + 1)
            cmd.add(cli)
            cmd.addAll(args)
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val sb = StringBuilder()
            val readerThread = Thread({
                try {
                    BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                        var line = reader.readLine()
                        while (line != null) {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(line)
                            line = reader.readLine()
                        }
                    }
                } catch (_: Exception) {
                }
            }, "OneClientMedia-CliReader").apply {
                isDaemon = true
                start()
            }

            if (!proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
                readerThread.join(300L)
                return null
            }
            readerThread.join(1000L)
            if (proc.exitValue() == 0) sb.toString() else null
        } catch (e: Exception) {
            logger.debug("spotify_cli failed: {}", e.message)
            null
        }
    }
}
