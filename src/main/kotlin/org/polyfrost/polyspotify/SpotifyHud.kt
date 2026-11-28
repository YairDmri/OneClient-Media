@file:OptIn(ExperimentalOneConfigUiApi::class)

package org.polyfrost.polyspotify

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import org.polyfrost.compose.composables.NodeBox
import org.polyfrost.compose.composables.NodeColumn
import org.polyfrost.compose.composables.NodeMcText
import org.polyfrost.compose.composables.NodeRect
import org.polyfrost.compose.composables.NodeRow
import org.polyfrost.compose.composables.NodeText
import org.polyfrost.compose.composables.PolyModifier
import org.polyfrost.compose.composables.align
import org.polyfrost.compose.composables.clip
import org.polyfrost.compose.composables.height
import org.polyfrost.compose.composables.padding
import org.polyfrost.compose.composables.width
import org.polyfrost.compose.layout.PolyAlign
import org.polyfrost.compose.render.PolyColor
import org.polyfrost.oneconfig.api.config.v1.annotations.Include
import org.polyfrost.oneconfig.api.config.v1.annotations.Slider
import org.polyfrost.oneconfig.api.config.v1.annotations.Switch
import org.polyfrost.oneconfig.api.hud.v1.Font
import org.polyfrost.oneconfig.api.hud.v1.Hud
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.ui.v1.ExperimentalOneConfigUiApi
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

private const val TITLE_SIZE = 9f
private const val ARTIST_SIZE = 7.5f

class SpotifyHud : Hud(
    id = "minecraft_music_hud.json",
    title = "Minecraft Music Now Playing",
    category = Category.INFO
) {
    @Switch(title = "Show Artist")
    var showArtist = true

    @Switch(title = "Show Progress Bar")
    var showProgress = true

    @Switch(title = "Show While Paused")
    var showWhilePaused = true

    @Switch(title = "Album Accent Color")
    var useAlbumAccent = true

    @Slider(
        title = "Max Width",
        min = 100f,
        max = 300f,
        step = 5f
    )
    var maxWidth = 180f

    @Include
    private var hiddenMigrated = false

    private var trackState = mutableStateOf(SpotifyTrack.EMPTY)
    private var hudProgressState = mutableFloatStateOf(0f)

    init {
        font = Font.Poppins
        padLeft = 7f
        padRight = 7f
        padTop = 5f
        padBottom = 5f
    }

    override fun showByDefault(): Boolean = true

    override fun setup() {
        super.setup()
        if (!hiddenMigrated) {
            hidden = false
            hiddenMigrated = true
        }
    }

    override fun updateFrequency(): Long = if (isReal) 200.milliseconds.inWholeNanoseconds else -1L

    override fun update(): Boolean {
        if (!isReal) return false
        SpotifyController.markHudActive()
        val current = SpotifyController.track
        val nextProg = current.progressFraction()
        val trackChanged = current.active != trackState.value.active ||
            current.title != trackState.value.title ||
            current.artist != trackState.value.artist ||
            current.status != trackState.value.status ||
            current.isPlaying != trackState.value.isPlaying ||
            current.durationMs != trackState.value.durationMs ||
            current.dominantColorInt != trackState.value.dominantColorInt
        val progChanged = showProgress && current.isPlaying && abs(nextProg - hudProgressState.floatValue) >= 0.005f

        if (trackChanged || progChanged) {
            trackState.value = current
            hudProgressState.floatValue = nextProg
            return true
        }
        return false
    }

    override fun shouldShow(): Boolean {
        if (!SpotifyConfig.isEnabled) return false
        if (HudManager.isEditing) return true
        val t = trackState.value
        if (!t.active) return false
        return t.isPlaying || showWhilePaused
    }

    override fun defaultPosition(): Pair<Float, Float> = 10f to 36f

    @Composable
    override fun Content() {
        val current = if (!isReal || (HudManager.isEditing && !trackState.value.active)) {
            SpotifyTrack(
                active = true,
                spotifyRunning = true,
                isSpotify = true,
                title = "Miss Americana & The Heartbreak Prince",
                artist = "Taylor Swift",
                status = "Playing",
                positionMs = 65_000L,
                durationMs = 234_000L,
                dominantColorInt = 0xFFAB5335.toInt()
            )
        } else {
            trackState.value
        }
        if (!current.active) return

        val progress = if (!isReal || (HudManager.isEditing && !trackState.value.active)) {
            0.35f
        } else {
            hudProgressState.floatValue.coerceIn(0f, 1f)
        }

        val scale = textScale.coerceAtLeast(0.01f)
        val primaryColor = PolyColor(textColor, textChroma, textChromaSpeed)
        val secondaryColor = PolyColor((textColor and 0x00FFFFFF) or (0xB5 shl 24))
        val accentRgb = if (useAlbumAccent && current.dominantColorInt != 0xFF1DB954.toInt()) {
            current.dominantColorInt
        } else {
            0xFF1DB954.toInt()
        }
        val accentColor = PolyColor(accentRgb)
        val trackBg = PolyColor(0x35FFFFFF)

        val modifier = hudBackground().padding(padLeft, padTop, padRight, padBottom)
        NodeBox(modifier = modifier) {
            NodeColumn(gap = 3f * scale) {
                NodeRow(gap = 5f * scale) {
                    val statusGlyph = if (current.isPlaying) "▶" else "❚❚"
                    HudLabel(statusGlyph, TITLE_SIZE * scale, accentColor, scale)
                    val titleLine = trimToWidth(current.title.ifBlank { "Spotify" }, maxWidth)
                    HudLabel(titleLine, TITLE_SIZE * scale, primaryColor, scale)
                }

                if (showArtist && current.artist.isNotBlank()) {
                    val artistLine = trimToWidth(current.artist, maxWidth)
                    HudLabel(artistLine, ARTIST_SIZE * scale, secondaryColor, scale)
                }

                if (showProgress && current.durationMs > 0L) {
                    val barW = maxWidth * 0.85f * scale
                    val barH = 2.4f * scale
                    val fillW = (barW * progress).coerceAtLeast(2f * scale)
                    NodeBox(modifier = PolyModifier.width(barW).height(barH).clip(barH / 2f)) {
                        NodeRect(color = trackBg, modifier = PolyModifier.width(barW).height(barH))
                        NodeRect(
                            color = accentColor,
                            modifier = PolyModifier.width(fillW).height(barH).align(PolyAlign.Left)
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun HudLabel(text: String, size: Float, color: PolyColor, scale: Float) {
        if (font == Font.Minecraft) {
            NodeMcText(text, color = color, shadow = showShadow, scale = scale)
        } else {
            NodeText(
                text = text,
                color = color,
                fontSize = size,
                shadow = showShadow,
                shadowColor = shadowPolyColor,
                shadowOffset = shadowOffsetX,
                font = getPoppinsFontName()
            )
        }
    }

    private fun trimToWidth(text: String, widthLimit: Float): String {
        val approxMaxChars = (widthLimit / 4.8f).toInt().coerceAtLeast(10)
        return if (text.length > approxMaxChars) text.take(approxMaxChars - 1) + "…" else text
    }

    override fun onCloned() {
        trackState = mutableStateOf(SpotifyTrack.EMPTY)
        hudProgressState = mutableFloatStateOf(0f)
    }
}
