package dev.oneclient.media

import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import org.apache.logging.log4j.LogManager
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

object SmtcBridge {
    private val logger = LogManager.getLogger(SpotifyConstants.NAME)
    private val lock = Any()

    private val dataDir: Path by lazy {
        FabricLoader.getInstance().configDir.resolve(SpotifyConstants.ID).also {
            Files.createDirectories(it)
        }
    }

    val artFile: Path by lazy { dataDir.resolve("album_art.png") }
    private val exeFile: Path by lazy { dataDir.resolve("smtc-bridge.exe") }

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var lastSpotifyOnly: Boolean? = null
    private var lastArtTrackKey: String = ""
    private var artRevision: Int = 0
    private var lastExtractedColor: Int = 0xFF1DB954.toInt()
    private var exeExtracted = false

    fun launchBackground(spotifyOnly: Boolean): SpotifyTrack = send("launch-bg", spotifyOnly)

    fun send(command: String, spotifyOnly: Boolean): SpotifyTrack = synchronized(lock) {
        if (!isWindows()) {
            return SpotifyTrack(error = "Windows SMTC is only available on Windows")
        }

        ensureExeExtracted()

        if (lastSpotifyOnly != spotifyOnly) {
            stopProcess()
            lastSpotifyOnly = spotifyOnly
        }

        for (attempt in 0..1) {
            try {
                val proc = ensureProcess(spotifyOnly)
                val w = writer ?: throw IllegalStateException("Bridge stdin unavailable")
                val r = reader ?: throw IllegalStateException("Bridge stdout unavailable")

                w.write(command)
                w.newLine()
                w.flush()

                val line = r.readLine()
                if (line != null && line.isNotBlank()) {
                    val track = parseResponse(line)
                    if (!track.active && track.spotifyRunning && SpotifyCli.isAvailable()) {
                        val cliTrack = SpotifyCli.fetchNowPlayingTrack(artFile)
                        if (cliTrack != null && cliTrack.active) {
                            return cliTrack
                        }
                    }
                    return track
                }
                if (!proc.isAlive) {
                    stopProcess()
                }
            } catch (e: Exception) {
                logger.debug("SMTC bridge command '{}' failed (attempt {}): {}", command, attempt, e.message)
                stopProcess()
            }
        }

        if (SpotifyCli.isAvailable()) {
            val cliTrack = SpotifyCli.fetchNowPlayingTrack(artFile)
            if (cliTrack != null) return cliTrack
        }

        return SpotifyTrack(error = "Could not connect to Windows media session")
    }

    private fun ensureExeExtracted() {
        if (exeExtracted && Files.isRegularFile(exeFile)) return
        val resource = SmtcBridge::class.java.getResourceAsStream("/assets/oneclientmedia/bin/smtc-bridge.exe")
            ?: throw IllegalStateException("Missing bundled smtc-bridge.exe resource")
        resource.use { input ->
            val bytes = input.readBytes()
            val expectedHash = sha256(bytes)
            val existingMatches = Files.isRegularFile(exeFile) &&
                MessageDigest.isEqual(sha256(Files.readAllBytes(exeFile)), expectedHash)
            if (!existingMatches) {
                val tmp = dataDir.resolve("smtc-bridge.exe.tmp")
                Files.write(tmp, bytes)
                Files.move(tmp, exeFile, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        exeExtracted = true
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun ensureProcess(spotifyOnly: Boolean): Process {
        val current = process
        if (current != null && current.isAlive) return current

        stopProcess()
        val args = mutableListOf(
            exeFile.toAbsolutePath().toString(),
            "daemon",
            artFile.toAbsolutePath().toString()
        )
        if (spotifyOnly) args.add("spotifyOnly")

        val pb = ProcessBuilder(args)
        pb.redirectError(ProcessBuilder.Redirect.DISCARD)
        val proc = pb.start()
        val w = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
        val r = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))

        val readyLine = r.readLine()
        if (readyLine == null) {
            proc.destroyForcibly()
            throw IllegalStateException("SMTC bridge terminated during startup")
        }

        process = proc
        writer = w
        reader = r
        return proc
    }

    private fun parseResponse(jsonLine: String): SpotifyTrack {
        val obj = JsonParser.parseString(jsonLine).asJsonObject
        val active = obj.get("active")?.asBoolean ?: false
        val spotifyRunning = obj.get("spotifyRunning")?.asBoolean ?: false
        if (!active) {
            val err = obj.get("error")?.asString
            return SpotifyTrack(active = false, spotifyRunning = spotifyRunning, error = err)
        }

        val isSpotify = obj.get("isSpotify")?.asBoolean ?: false
        val app = obj.get("app")?.asString ?: ""
        val title = obj.get("title")?.asString ?: ""
        val artist = obj.get("artist")?.asString ?: ""
        val album = obj.get("album")?.asString ?: ""
        val status = obj.get("status")?.asString ?: "Paused"
        val posMs = obj.get("posMs")?.asLong ?: 0L
        val durMs = obj.get("durMs")?.asLong ?: 0L
        val thumb = obj.get("thumb")?.asBoolean ?: false

        val trackKey = "$title|$artist|$album"
        if (trackKey != lastArtTrackKey) {
            lastArtTrackKey = trackKey
            artRevision++
            lastExtractedColor = if (thumb) {
                SpotifyTrack.extractDominantColor(artFile)
            } else {
                0xFF1DB954.toInt()
            }
        }

        return SpotifyTrack(
            active = true,
            spotifyRunning = spotifyRunning,
            isSpotify = isSpotify,
            app = app,
            title = title,
            artist = artist,
            album = album,
            status = status,
            positionMs = posMs,
            durationMs = durMs,
            hasArt = thumb,
            artRevision = artRevision,
            dominantColorInt = lastExtractedColor,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun stopProcess() {
        val w = writer
        val p = process
        writer = null
        reader = null
        process = null

        if (w != null) {
            try {
                w.write("exit")
                w.newLine()
                w.flush()
            } catch (_: Exception) {
            }
        }
        if (p != null && p.isAlive) {
            try {
                p.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name", "").lowercase().contains("win")
}
