package org.polyfrost.polyspotify

import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs

data class SpotifyTrack(
    val active: Boolean = false,
    val spotifyRunning: Boolean = false,
    val isSpotify: Boolean = false,
    val app: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val status: String = "Closed",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasArt: Boolean = false,
    val artRevision: Int = 0,
    val dominantColorInt: Int = 0xFF1DB954.toInt(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val error: String? = null
) {
    val isPlaying: Boolean
        get() = active && status.equals("Playing", ignoreCase = true)

    fun currentPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!active) return 0L
        if (!isPlaying) return positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val elapsed = (nowMs - updatedAtMs).coerceAtLeast(0L)
        val raw = positionMs + elapsed
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw
    }

    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float {
        if (!active || durationMs <= 0L) return 0f
        return (currentPositionMs(nowMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    companion object {
        val EMPTY = SpotifyTrack()

        fun formatTime(ms: Long): String {
            val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return "%d:%02d".format(minutes, seconds)
        }

        fun extractDominantColor(file: Path): Int {
            return try {
                val f = file.toFile()
                if (!f.isFile || f.length() == 0L) return 0xFF1DB954.toInt()
                val img: BufferedImage = ImageIO.read(f) ?: return 0xFF1DB954.toInt()
                extractDominantColor(img)
            } catch (_: Exception) {
                0xFF1DB954.toInt()
            }
        }

        fun extractDominantColor(img: BufferedImage): Int {
            return try {
                val w = img.width
                val h = img.height
                if (w <= 0 || h <= 0) return 0xFF1DB954.toInt()

                val stepX = (w / 32).coerceAtLeast(1)
                val stepY = (h / 32).coerceAtLeast(1)

                var bestRgb: Int = 0xFF1DB954.toInt()
                var maxScore = -1f

                val hsv = FloatArray(3)
                for (y in 0 until h step stepY) {
                    for (x in 0 until w step stepX) {
                        val rgb = img.getRGB(x, y)
                        val r = (rgb shr 16) and 0xFF
                        val g = (rgb shr 8) and 0xFF
                        val b = rgb and 0xFF

                        java.awt.Color.RGBtoHSB(r, g, b, hsv)
                        val sat = hsv[1]
                        val bri = hsv[2]

                        // Ignore very dark or washed out light shades
                        if (bri < 0.18f || (bri > 0.92f && sat < 0.12f)) continue

                        val score = sat * 2.2f + (1f - abs(bri - 0.7f)) * 1.5f
                        if (score > maxScore) {
                            maxScore = score
                            // Ensure 0xFF alpha in ARGB int
                            bestRgb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                }
                bestRgb
            } catch (_: Exception) {
                0xFF1DB954.toInt()
            }
        }
    }
}
