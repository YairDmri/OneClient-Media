package org.polyfrost.polyspotify

import org.polyfrost.oneconfig.api.config.v1.Config
import org.polyfrost.oneconfig.api.config.v1.annotations.Button
import org.polyfrost.oneconfig.api.config.v1.annotations.Dropdown
import org.polyfrost.oneconfig.api.config.v1.annotations.Keybind
import org.polyfrost.oneconfig.api.config.v1.annotations.Switch
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.ui.v1.ExperimentalOneConfigUiApi
import org.polyfrost.oneconfig.api.ui.v1.keybind.BindNotInScreen
import org.polyfrost.oneconfig.api.ui.v1.keybind.KeybindHelper
import org.polyfrost.oneconfig.api.ui.v1.keybind.KeybindManager
import org.polyfrost.oneconfig.api.ui.v1.keybind.OneConfigKeybind
import org.polyfrost.oneconfig.internal.legacy.InputConstants
import org.polyfrost.oneconfig.internal.legacy.KeyCodes

object SpotifyConfig : Config(
    "minecraftmusic.json",
    "/assets/polyspotify/spotify_icon.svg",
    "Minecraft Music",
    Category.QOL
) {
    @Switch(
        title = "Enabled",
        description = "Enable the Minecraft Music controller, HUD, and keybinds."
    )
    var isEnabled = true

    @Dropdown(
        title = "UI Layout Style",
        description = "Choose between the compact modern floating card or the full desktop application layout.",
        options = ["Modern Card", "Desktop App"]
    )
    var uiLayout = 0

    @Keybind(
        title = "Open Music UI",
        description = "Keybind to open the custom Minecraft Music Controller screen."
    )
    var openUiKey = KeybindHelper.builder().key(InputConstants.KEY_M).build()

    @Keybind(
        title = "Next Song",
        description = "Skip to the next song."
    )
    var nextSongKey = KeybindHelper.builder().build()

    @Keybind(
        title = "Previous Song",
        description = "Go back to the previous song."
    )
    var prevSongKey = KeybindHelper.builder().build()

    @Keybind(
        title = "Play / Pause",
        description = "Toggle music playback."
    )
    var togglePlayKey = KeybindHelper.builder().build()

    @Switch(
        title = "Auto-Start Player in Background",
        description = "Launch music player minimized in the background automatically if it isn't open yet."
    )
    var autoStartBackground = true

    @Switch(
        title = "Spotify Only",
        description = "Only control Spotify; if off, falls back to any active Windows media session."
    )
    var spotifyOnly = false

    @Switch(
        title = "Show Album Art",
        description = "Display album cover art inside the music controller UI."
    )
    var showAlbumArt = true

    @Switch(
        title = "Show Progress Bar",
        description = "Show the interactive playback progress bar in the music UI."
    )
    var showProgressBar = true

    @Switch(
        title = "Chat Feedback on Skip",
        description = "Show the new song name in chat when skipping tracks."
    )
    var chatFeedback = false

    @Button(
        title = "Minecraft Music Controller",
        description = "Open the custom Minecraft Music controller UI.",
        text = "Open UI"
    )
    fun openControllerUi() {
        SpotifyController.openUi()
    }

    @Button(
        title = "Music HUD Position",
        description = "Open OneConfig's HUD editor to move, resize, or toggle the Now Playing HUD.",
        text = "Edit HUD"
    )
    fun openHudEditor() {
        HudManager.openEditor()
    }

    @Volatile
    private var lastOpenTime = 0L
    @Volatile
    private var lastNextTime = 0L
    @Volatile
    private var lastPrevTime = 0L
    @Volatile
    private var lastToggleTime = 0L

    private fun triggerOpenUi() {
        val now = System.currentTimeMillis()
        if (now - lastOpenTime > 250L) {
            lastOpenTime = now
            SpotifyController.openUi()
        }
    }

    private fun triggerToggle() {
        val now = System.currentTimeMillis()
        if (now - lastToggleTime > 250L) {
            lastToggleTime = now
            SpotifyController.togglePlayPause()
        }
    }

    private fun triggerNext() {
        val now = System.currentTimeMillis()
        if (now - lastNextTime > 250L) {
            lastNextTime = now
            SpotifyController.next()
        }
    }

    private fun triggerPrev() {
        val now = System.currentTimeMillis()
        if (now - lastPrevTime > 250L) {
            lastPrevTime = now
            SpotifyController.previous()
        }
    }

    private var regOpenUi: OneConfigKeybind? = null
    private var regNext: OneConfigKeybind? = null
    private var regPrev: OneConfigKeybind? = null
    private var regToggle: OneConfigKeybind? = null

    init {
        addCallback("openUiKey") { refreshKeybinds() }
        addCallback("nextSongKey") { refreshKeybinds() }
        addCallback("prevSongKey") { refreshKeybinds() }
        addCallback("togglePlayKey") { refreshKeybinds() }
    }

    override fun initialize(byConfigManager: Boolean) {
        super.initialize(byConfigManager)
        refreshKeybinds()
    }

    private fun refreshKeybinds() {
        regOpenUi = replaceBind(regOpenUi, openUiKey) { pressed ->
            if (pressed && isEnabled) triggerOpenUi()
            true
        }
        regNext = replaceBind(regNext, nextSongKey) { pressed ->
            if (pressed && isEnabled) triggerNext()
            true
        }
        regPrev = replaceBind(regPrev, prevSongKey) { pressed ->
            if (pressed && isEnabled) triggerPrev()
            true
        }
        regToggle = replaceBind(regToggle, togglePlayKey) { pressed ->
            if (pressed && isEnabled) triggerToggle()
            true
        }
    }

    private fun replaceBind(
        old: OneConfigKeybind?,
        src: OneConfigKeybind,
        action: (Boolean) -> Boolean
    ): OneConfigKeybind? {
        old?.let { KeybindManager.unregister(it) }
        if (!src.isBound) return null
        return BindNotInScreen(src.keyCodes, src.mouseBtns, src.mods, src.durationNanos, action)
            .also { KeybindManager.register(it) }
    }
}
