@file:OptIn(ExperimentalOneConfigUiApi::class)

package dev.oneclient.media

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.minecraft.client.gui.screen.Screen
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.platform.v1.Platform
import org.polyfrost.oneconfig.api.ui.v1.ExperimentalOneConfigUiApi
import org.polyfrost.oneconfig.api.ui.v1.components.ControlSize
import org.polyfrost.oneconfig.api.ui.v1.components.ControlStyle
import org.polyfrost.oneconfig.api.ui.v1.components.Icon
import org.polyfrost.oneconfig.api.ui.v1.components.IconButton
import org.polyfrost.oneconfig.api.ui.v1.components.IconButtonStyle
import org.polyfrost.oneconfig.api.ui.v1.components.SearchField
import org.polyfrost.oneconfig.api.ui.v1.components.SurfaceKind
import org.polyfrost.oneconfig.api.ui.v1.components.Text
import org.polyfrost.oneconfig.api.ui.v1.components.TextButton
import org.polyfrost.oneconfig.api.ui.v1.components.rememberImageBitmap
import org.polyfrost.oneconfig.api.ui.v1.components.themedSurface
import org.polyfrost.oneconfig.api.ui.v1.platform.OneConfigComposeScreen
import org.polyfrost.oneconfig.api.ui.v1.theme.OneConfigTheme
import org.polyfrost.oneconfig.internal.legacy.InputConstants
import org.polyfrost.oneconfig.internal.legacy.chat.Component
import org.polyfrost.oneconfig.utils.v1.dsl.createScreen
import java.nio.file.Path

private val SpotifyGreen = Color(0xFF1DB954)

class SpotifyControllerScreen(previous: Any? = null) : OneConfigComposeScreen(
    Component.literal("Minecraft Music"),
    previous as? Screen,
    RenderMode.Continuous
) {
    private var showPlaylists by mutableStateOf(false)
    private var previewPlaylist by mutableStateOf<SpotifyPlaylist?>(null)
    private var selectedArtist by mutableStateOf<SpotifyArtistItem?>(null)
    private var desktopSearchQuery by mutableStateOf("")

    init {
        SpotifyController.onUiOpened()
    }

    override val blurBackground: Boolean = true
    override val pausesGame: Boolean = false
    override val closeOnEscape: Boolean = true

    override fun onClosed() {
        SpotifyController.onUiClosed()
        super.onClosed()
    }

    override fun handleKeyPressed(key: Int, modifiers: Int): Boolean {
        if (!showPlaylists && previewPlaylist == null && selectedArtist == null && desktopSearchQuery.isBlank()) {
            when (key) {
                InputConstants.KEY_LEFT -> {
                    SpotifyController.previous()
                    return true
                }
                InputConstants.KEY_RIGHT -> {
                    SpotifyController.next()
                    return true
                }
                InputConstants.KEY_SPACE -> {
                    SpotifyController.togglePlayPause()
                    return true
                }
            }
        } else if (selectedArtist != null && key == InputConstants.KEY_ESCAPE) {
            selectedArtist = null
            return true
        } else if (previewPlaylist != null && key == InputConstants.KEY_ESCAPE) {
            previewPlaylist = null
            return true
        } else if (desktopSearchQuery.isNotBlank() && key == InputConstants.KEY_ESCAPE) {
            desktopSearchQuery = ""
            return true
        }
        return super.handleKeyPressed(key, modifiers)
    }

    @Composable
    override fun Content() {
        val theme = OneConfigTheme.current
        val typography = OneConfigTheme.typography
        val track = SpotifyController.track
        val isLaunching = SpotifyController.isLaunchingSpotify
        val contextName = SpotifyController.currentContext
        val isDesktopLayout = SpotifyConfig.uiLayout == 1

        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            visible = true
        }

        val animScale by animateFloatAsState(
            targetValue = if (visible) 1f else 0.88f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f)
        )
        val animAlpha by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
        )

        val colorInt = track.dominantColorInt
        val dynamicAccent = remember(colorInt) {
            val r = (colorInt shr 16) and 0xFF
            val g = (colorInt shr 8) and 0xFF
            val b = colorInt and 0xFF
            Color(r, g, b, 255)
        }

        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(track.isPlaying, track.positionMs, track.updatedAtMs) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(if (track.isPlaying) 150L else 500L)
            }
        }

        val backdropInteraction = remember { MutableInteractionSource() }
        val cardInteraction = remember { MutableInteractionSource() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = backdropInteraction, indication = null) { dismiss() },
            contentAlignment = Alignment.Center
        ) {
            if (isDesktopLayout) {
                // Spotify Desktop App Layout: Sidebar for Playlists & Main Area for Player / Preview / Search
                Column(
                    modifier = Modifier
                        .width(720.dp)
                        .height(450.dp)
                        .scale(animScale)
                        .alpha(animAlpha)
                        .themedSurface(kind = SurfaceKind.Panel, shape = RoundedCornerShape(20.dp))
                        .border(1.dp, theme.borderColor.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                        .clickable(interactionSource = cardInteraction, indication = null) {}
                        .padding(20.dp)
                ) {
                    // Desktop Header with Search Bar
                    DesktopHeader(
                        track = track,
                        isLaunching = isLaunching,
                        searchQuery = desktopSearchQuery,
                        onSearchQueryChange = {
                            desktopSearchQuery = it
                            if (it.isNotBlank()) {
                                previewPlaylist = null
                                selectedArtist = null
                            }
                        },
                        onClose = { dismiss() }
                    )

                    Spacer(Modifier.height(14.dp))

                    // Desktop Body: Left (Playlists) + Right (Search Results / Track Preview / Player)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        // Left Column: Playlists Sidebar
                        Column(
                            modifier = Modifier
                                .width(230.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .background(theme.chipBackground.copy(alpha = 0.5f))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "Your Library",
                                style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                                color = theme.textColorSecondary
                            )
                            Spacer(Modifier.height(8.dp))

                            val playlists = SpotifyController.playlists
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(playlists, key = { it.uri }) { pl ->
                                    val matchesContext = contextName.isNotBlank() &&
                                        (contextName.equals(pl.name, ignoreCase = true) ||
                                            (pl.isLikedSongs && (contextName.contains("Liked", ignoreCase = true) || contextName.contains("אהב", ignoreCase = true))))
                                    val isCur = previewPlaylist?.uri == pl.uri || (previewPlaylist == null && selectedArtist == null && desktopSearchQuery.isBlank() && matchesContext)
                                    DesktopPlaylistSidebarRow(
                                        playlist = pl,
                                        isSelected = isCur,
                                        onClick = {
                                            desktopSearchQuery = ""
                                            selectedArtist = null
                                            previewPlaylist = pl
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        // Right Column: Search Results, Artist Profile, Active Preview or Player
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            val activeQuery = desktopSearchQuery.trim()
                            val curArtist = selectedArtist
                            val cur = previewPlaylist
                            if (activeQuery.isNotEmpty()) {
                                DesktopSearchResultsView(
                                    query = activeQuery,
                                    onPlayTrack = { song ->
                                        SpotifyController.playPlaylist(song.uri, song.name)
                                    },
                                    onSelectArtist = { artist ->
                                        selectedArtist = artist
                                        previewPlaylist = null
                                        desktopSearchQuery = ""
                                    }
                                )
                            } else if (curArtist != null) {
                                ArtistProfileView(
                                    artist = curArtist,
                                    fillHeight = true,
                                    onBack = { selectedArtist = null },
                                    onPlayTrack = { song ->
                                        SpotifyController.playPlaylist(song.uri, song.name)
                                    },
                                    onPlayArtist = {
                                        SpotifyController.playPlaylist(curArtist.uri, curArtist.name)
                                    },
                                    onPlayAlbum = { album ->
                                        SpotifyController.playPlaylist(album.uri, album.name)
                                    }
                                )
                            } else if (cur != null) {
                                PlaylistPreviewView(
                                    playlist = cur,
                                    fillHeight = true,
                                    onBack = { previewPlaylist = null },
                                    onPlayTrack = { song ->
                                        SpotifyController.playPlaylist(song.uri, song.name)
                                    },
                                    onPlayAll = {
                                        SpotifyController.playPlaylist(cur.uri, cur.name)
                                    }
                                )
                            } else {
                                DesktopPlayerMainView(
                                    track = track,
                                    nowMs = nowMs,
                                    contextName = contextName,
                                    dynamicAccent = dynamicAccent,
                                    isLaunching = isLaunching
                                )
                            }
                        }
                    }

                    // Bottom Player Bar in Desktop layout if preview, artist, or search is active
                    if ((previewPlaylist != null || selectedArtist != null || desktopSearchQuery.isNotBlank()) && track.active) {
                        Spacer(Modifier.height(10.dp))
                        DesktopBottomBar(
                            track = track,
                            nowMs = nowMs,
                            accentColor = dynamicAccent
                        )
                    }
                }
            } else {
                // Modern Card Layout
                Column(
                    modifier = Modifier
                        .width(550.dp)
                        .scale(animScale)
                        .alpha(animAlpha)
                        .themedSurface(
                            kind = SurfaceKind.Panel,
                            shape = RoundedCornerShape(20.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = theme.borderColor.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .clickable(interactionSource = cardInteraction, indication = null) {}
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            name = "/assets/oneclientmedia/spotify_icon.svg",
                            contentDescription = "Minecraft Music",
                            modifier = Modifier.size(22.dp),
                            tint = SpotifyGreen
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Minecraft Music",
                            style = typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = theme.textColor
                        )
                        Spacer(Modifier.width(12.dp))
                        StatusPill(track = track, isLaunching = isLaunching)

                        Spacer(Modifier.weight(1f))

                        IconButton(
                            icon = "/assets/oneclientmedia/playlists.svg",
                            contentDescription = "Playlists",
                            tooltip = if (showPlaylists || previewPlaylist != null) "Back to Player" else "Your Playlists",
                            selected = showPlaylists || previewPlaylist != null,
                            onClick = {
                                if (previewPlaylist != null || selectedArtist != null) {
                                    previewPlaylist = null
                                    selectedArtist = null
                                    showPlaylists = true
                                } else {
                                    showPlaylists = !showPlaylists
                                    if (showPlaylists) SpotifyController.loadPlaylists(force = SpotifyController.playlists.isEmpty())
                                }
                            },
                            style = if (showPlaylists || previewPlaylist != null || selectedArtist != null) IconButtonStyle.Framed else IconButtonStyle.Ghost,
                            size = ControlSize.Regular
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            icon = "/assets/oneconfig/ico/hud.svg",
                            contentDescription = "Edit HUD",
                            tooltip = "Move / Edit HUD",
                            onClick = { HudManager.openEditor() },
                            style = IconButtonStyle.Ghost,
                            size = ControlSize.Regular
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            icon = "/assets/oneconfig/ico/refresh.svg",
                            contentDescription = "Refresh",
                            tooltip = if (showPlaylists) "Reload Playlists" else "Refresh",
                            onClick = {
                                if (showPlaylists) SpotifyController.loadPlaylists(force = true)
                                else SpotifyController.refreshNow()
                            },
                            style = IconButtonStyle.Ghost,
                            size = ControlSize.Regular
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            icon = "/assets/oneconfig/ico/settings.svg",
                            contentDescription = "Settings",
                            onClick = { Platform.screen().display(SpotifyConfig.createScreen()) },
                            style = IconButtonStyle.Ghost,
                            size = ControlSize.Regular
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            icon = "/assets/oneconfig/ico/close.svg",
                            contentDescription = "Close",
                            onClick = { dismiss() },
                            style = IconButtonStyle.Ghost,
                            size = ControlSize.Regular
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    val curPreview = previewPlaylist
                    val curArtist = selectedArtist
                    if (curArtist != null) {
                        ArtistProfileView(
                            artist = curArtist,
                            onBack = { selectedArtist = null },
                            onPlayTrack = { song ->
                                SpotifyController.playPlaylist(song.uri, song.name)
                                selectedArtist = null
                                showPlaylists = false
                            },
                            onPlayArtist = {
                                SpotifyController.playPlaylist(curArtist.uri, curArtist.name)
                                selectedArtist = null
                                showPlaylists = false
                            },
                            onPlayAlbum = { album ->
                                SpotifyController.playPlaylist(album.uri, album.name)
                                selectedArtist = null
                                showPlaylists = false
                            }
                        )
                    } else if (curPreview != null) {
                        PlaylistPreviewView(
                            playlist = curPreview,
                            onBack = { previewPlaylist = null },
                            onPlayTrack = { song ->
                                SpotifyController.playPlaylist(song.uri, song.name)
                                previewPlaylist = null
                                showPlaylists = false
                            },
                            onPlayAll = {
                                SpotifyController.playPlaylist(curPreview.uri, curPreview.name)
                                previewPlaylist = null
                                showPlaylists = false
                            }
                        )
                    } else if (showPlaylists) {
                        PlaylistsView(
                            currentContext = contextName,
                            onSelectPlaylist = { pl ->
                                SpotifyController.playPlaylist(pl.uri, pl.name)
                                showPlaylists = false
                            },
                            onPreviewPlaylist = { pl ->
                                previewPlaylist = pl
                            },
                            onSelectArtist = { artist ->
                                selectedArtist = artist
                            }
                        )
                    } else if (track.active) {
                        // Active playlist badge
                        if (contextName.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(theme.chipBackground.copy(alpha = 0.7f))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable {
                                        showPlaylists = true
                                        SpotifyController.loadPlaylists(force = SpotifyController.playlists.isEmpty())
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    name = "/assets/oneclientmedia/playlists.svg",
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = dynamicAccent
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = contextName,
                                    style = typography.captionMedium,
                                    color = theme.textColorSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }

                        // Now Playing Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AlbumArtwork(
                                hasArt = track.hasArt && SpotifyConfig.showAlbumArt,
                                artRevision = track.artRevision
                            )
                            Spacer(Modifier.width(18.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = track.title.ifBlank { "Unknown Track" },
                                    style = typography.heading.copy(fontWeight = FontWeight.Bold),
                                    color = theme.textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist.ifBlank { "Unknown Artist" },
                                    style = typography.bodyMedium,
                                    color = theme.textColorSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (track.album.isNotBlank()) {
                                    Text(
                                        text = track.album,
                                        style = typography.caption,
                                        color = theme.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (SpotifyConfig.showProgressBar && track.durationMs > 0L) {
                            Spacer(Modifier.height(18.dp))
                            SeekProgressBar(
                                positionMs = track.currentPositionMs(nowMs),
                                durationMs = track.durationMs,
                                progress = track.progressFraction(nowMs),
                                accentColor = dynamicAccent,
                                onSeek = { targetMs -> SpotifyController.seekTo(targetMs) }
                            )
                        }

                        Spacer(Modifier.height(20.dp))

                        // Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArrowControlButton(
                                iconPath = "/assets/oneclientmedia/arrow_left.svg",
                                label = "Previous",
                                onClick = { SpotifyController.previous() }
                            )
                            Spacer(Modifier.width(22.dp))
                            PlayPauseButton(
                                isPlaying = track.isPlaying,
                                accentColor = dynamicAccent,
                                onClick = { SpotifyController.togglePlayPause() }
                            )
                            Spacer(Modifier.width(22.dp))
                            ArrowControlButton(
                                iconPath = "/assets/oneclientmedia/arrow_right.svg",
                                label = "Next",
                                onClick = { SpotifyController.next() }
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "← Previous   •   Space Play/Pause   •   → Next",
                                style = typography.caption,
                                color = theme.mutedText
                            )
                        }
                    } else {
                        // Empty / Background-Starting State
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(theme.chipBackground),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    name = "/assets/oneclientmedia/spotify_icon.svg",
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp),
                                    tint = if (isLaunching) SpotifyGreen else theme.textColorSecondary
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = when {
                                    isLaunching -> "Starting Spotify in background..."
                                    track.spotifyRunning -> "Spotify is open — pick a playlist or press Play"
                                    else -> track.error ?: "Spotify isn't running"
                                },
                                style = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = theme.textColor
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = if (isLaunching) {
                                    "Keeping Spotify minimized so it won't interrupt your game."
                                } else {
                                    "Launch Spotify silently in the background or select your favorites."
                                },
                                style = typography.caption,
                                color = theme.mutedText
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (!track.spotifyRunning && !isLaunching) {
                                    TextButton(
                                        text = "Start in Background",
                                        onClick = { SpotifyController.launchSpotifyBackground(playAfterStart = true) },
                                        style = ControlStyle.Primary
                                    )
                                } else {
                                    TextButton(
                                        text = "Choose Playlist",
                                        onClick = {
                                            showPlaylists = true
                                            SpotifyController.loadPlaylists(force = SpotifyController.playlists.isEmpty())
                                        },
                                        style = ControlStyle.Primary
                                    )
                                }
                                TextButton(
                                    text = "Open Window",
                                    onClick = { SpotifyController.openSpotifyWindow() },
                                    style = ControlStyle.Secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopHeader(
    track: SpotifyTrack,
    isLaunching: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClose: () -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            name = "/assets/oneclientmedia/spotify_icon.svg",
            contentDescription = "Minecraft Music",
            modifier = Modifier.size(24.dp),
            tint = SpotifyGreen
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "Minecraft Music",
            style = typography.heading.copy(fontWeight = FontWeight.Bold),
            color = theme.textColor
        )
        Spacer(Modifier.width(10.dp))
        StatusPill(track = track, isLaunching = isLaunching)

        Spacer(Modifier.width(14.dp))

        // Search Bar in Desktop Header
        SearchField(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = "Search songs, artists...",
            size = ControlSize.Regular,
            modifier = Modifier.weight(1f)
        )

        Spacer(Modifier.width(12.dp))

        IconButton(
            icon = "/assets/oneconfig/ico/hud.svg",
            contentDescription = "Edit HUD",
            tooltip = "Move / Edit HUD",
            onClick = { HudManager.openEditor() },
            style = IconButtonStyle.Ghost,
            size = ControlSize.Regular
        )
        Spacer(Modifier.width(4.dp))
        IconButton(
            icon = "/assets/oneconfig/ico/refresh.svg",
            contentDescription = "Refresh",
            tooltip = "Refresh Playlists",
            onClick = { SpotifyController.loadPlaylists(force = true) },
            style = IconButtonStyle.Ghost,
            size = ControlSize.Regular
        )
        Spacer(Modifier.width(4.dp))
        IconButton(
            icon = "/assets/oneconfig/ico/settings.svg",
            contentDescription = "Settings",
            onClick = { Platform.screen().display(SpotifyConfig.createScreen()) },
            style = IconButtonStyle.Ghost,
            size = ControlSize.Regular
        )
        Spacer(Modifier.width(4.dp))
        IconButton(
            icon = "/assets/oneconfig/ico/close.svg",
            contentDescription = "Close",
            onClick = onClose,
            style = IconButtonStyle.Ghost,
            size = ControlSize.Regular
        )
    }
}

@Composable
private fun DesktopSearchResultsView(
    query: String,
    onPlayTrack: (SpotifySongItem) -> Unit,
    onSelectArtist: (SpotifyArtistItem) -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    var searchResult by remember { mutableStateOf(SpotifySearchResult()) }
    var isSearching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length >= 2) {
            isSearching = true
            val res = withContext(Dispatchers.IO) {
                SpotifyCli.searchAll(trimmed)
            }
            searchResult = res
            SpotifyController.checkTracksLikedBatch(res.tracks.map { it.uri })
            isSearching = false
        } else {
            searchResult = SpotifySearchResult()
            isSearching = false
        }
    }

    val totalCount = searchResult.artists.size + searchResult.tracks.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(theme.componentBackground.copy(alpha = 0.5f))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Search Results",
                style = typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = theme.textColor
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isSearching) "Searching..." else "$totalCount results",
                style = typography.caption,
                color = theme.mutedText
            )
        }

        Spacer(Modifier.height(10.dp))

        if (isSearching) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Searching for \"$query\"...",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else if (totalCount == 0) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (query.trim().length < 2) "Type at least 2 characters to search" else "No artists or songs found for \"$query\"",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (searchResult.artists.isNotEmpty()) {
                    item {
                        Text(
                            text = "Artists",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = SpotifyGreen,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                    itemsIndexed(searchResult.artists, key = { idx, it -> "artist_${idx}_${it.uri}" }) { _, artist ->
                        ArtistRow(
                            artist = artist,
                            onClick = { onSelectArtist(artist) }
                        )
                    }
                }
                if (searchResult.tracks.isNotEmpty()) {
                    item {
                        Text(
                            text = "Songs",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = theme.textColorSecondary,
                            modifier = Modifier.padding(top = if (searchResult.artists.isNotEmpty()) 6.dp else 0.dp, bottom = 2.dp)
                        )
                    }
                    itemsIndexed(searchResult.tracks, key = { idx, it -> "song_${idx}_${it.uri}" }) { _, song ->
                        SongRowWithArt(
                            song = song,
                            onClick = { onPlayTrack(song) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopPlaylistSidebarRow(
    playlist: SpotifyPlaylist,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val isHeart = playlist.isLikedSongs

    val accent = if (isHeart) Color(0xFFE91E63) else SpotifyGreen
    val bg by animateColorAsState(
        targetValue = when {
            isSelected -> accent.copy(alpha = 0.2f)
            hovered -> theme.chipBackground
            else -> Color.Transparent
        },
        animationSpec = tween(100)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (hovered && !isSelected) theme.borderColor.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isHeart) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFE91E63).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    name = "/assets/oneclientmedia/heart.svg",
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = Color(0xFFE91E63)
                )
            }
        } else {
            CachedCoverArt(
                uri = playlist.uri,
                fallbackIcon = "/assets/oneclientmedia/playlists.svg",
                fallbackTint = if (isSelected) SpotifyGreen else theme.textColorSecondary,
                size = 26.dp,
                cornerRadius = 6.dp,
                iconSize = 14.dp,
                lookup = { SpotifyCli.lookupPlaylistImage(it) }
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(
            text = playlist.name,
            style = typography.body.copy(fontWeight = if (isSelected || isHeart) FontWeight.SemiBold else FontWeight.Normal),
            color = if (isSelected) accent else theme.textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DesktopPlayerMainView(
    track: SpotifyTrack,
    nowMs: Long,
    contextName: String,
    dynamicAccent: Color,
    isLaunching: Boolean
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography

    if (track.active) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(theme.componentBackground.copy(alpha = 0.6f))
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AlbumArtwork(hasArt = track.hasArt && SpotifyConfig.showAlbumArt, artRevision = track.artRevision)
            Spacer(Modifier.height(14.dp))
            Text(
                text = track.title.ifBlank { "Unknown Track" },
                style = typography.heading.copy(fontWeight = FontWeight.Bold),
                color = theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = track.artist.ifBlank { "Unknown Artist" },
                style = typography.bodyMedium,
                color = theme.textColorSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (contextName.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Playing from: $contextName",
                    style = typography.caption,
                    color = dynamicAccent
                )
            }

            if (SpotifyConfig.showProgressBar && track.durationMs > 0L) {
                Spacer(Modifier.height(14.dp))
                SeekProgressBar(
                    positionMs = track.currentPositionMs(nowMs),
                    durationMs = track.durationMs,
                    progress = track.progressFraction(nowMs),
                    accentColor = dynamicAccent,
                    onSeek = { SpotifyController.seekTo(it) }
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArrowControlButton(
                    iconPath = "/assets/oneclientmedia/arrow_left.svg",
                    label = "Previous",
                    onClick = { SpotifyController.previous() }
                )
                Spacer(Modifier.width(18.dp))
                PlayPauseButton(
                    isPlaying = track.isPlaying,
                    accentColor = dynamicAccent,
                    onClick = { SpotifyController.togglePlayPause() }
                )
                Spacer(Modifier.width(18.dp))
                ArrowControlButton(
                    iconPath = "/assets/oneclientmedia/arrow_right.svg",
                    label = "Next",
                    onClick = { SpotifyController.next() }
                )
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(theme.componentBackground.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isLaunching) "Starting Spotify..." else "Select a playlist on the left or press play",
                    style = typography.bodyMedium,
                    color = theme.textColorSecondary
                )
                Spacer(Modifier.height(12.dp))
                TextButton(
                    text = "Start in Background",
                    onClick = { SpotifyController.launchSpotifyBackground(playAfterStart = true) },
                    style = ControlStyle.Primary
                )
            }
        }
    }
}

@Composable
private fun DesktopBottomBar(
    track: SpotifyTrack,
    nowMs: Long,
    accentColor: Color
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val bitmap = if (track.hasArt && SpotifyConfig.showAlbumArt) {
        key(track.artRevision) {
            rememberImageBitmap(SmtcBridge.artFile, 96)
        }
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(theme.chipBackground)
            .border(1.dp, theme.borderColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(theme.componentBackground),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Album Art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    name = "/assets/oneclientmedia/music_note.svg",
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = SpotifyGreen
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Unknown Track" },
                style = typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.ifBlank { "Unknown Artist" },
                style = typography.caption,
                color = theme.textColorSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            ArrowControlButton(
                iconPath = "/assets/oneclientmedia/arrow_left.svg",
                label = "Previous",
                compact = true,
                onClick = { SpotifyController.previous() }
            )
            Spacer(Modifier.width(8.dp))
            PlayPauseButton(
                isPlaying = track.isPlaying,
                accentColor = accentColor,
                compact = true,
                onClick = { SpotifyController.togglePlayPause() }
            )
            Spacer(Modifier.width(8.dp))
            ArrowControlButton(
                iconPath = "/assets/oneclientmedia/arrow_right.svg",
                label = "Next",
                compact = true,
                onClick = { SpotifyController.next() }
            )
        }
    }
}

@Composable
private fun PlaylistPreviewView(
    playlist: SpotifyPlaylist,
    onBack: () -> Unit,
    onPlayTrack: (SpotifySongItem) -> Unit,
    onPlayAll: () -> Unit,
    fillHeight: Boolean = false
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    var tracks by remember(playlist.uri) { mutableStateOf<List<SpotifySongItem>>(emptyList()) }
    var loading by remember(playlist.uri) { mutableStateOf(true) }

    LaunchedEffect(playlist.uri) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            SpotifyCli.fetchPlaylistTracks(playlist.uri)
        }
        tracks = res
        if (playlist.isLikedSongs) {
            SpotifyController.markTracksLiked(res.map { it.uri }, true)
        } else {
            SpotifyController.checkTracksLikedBatch(res.map { it.uri })
        }
        loading = false
    }

    Column(modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                text = "← Back",
                onClick = onBack,
                style = ControlStyle.Secondary,
                size = ControlSize.Compact
            )
            Spacer(Modifier.width(10.dp))
            if (playlist.isLikedSongs) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFE91E63).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        name = "/assets/oneclientmedia/heart.svg",
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = Color(0xFFE91E63)
                    )
                }
            } else {
                CachedCoverArt(
                    uri = playlist.uri,
                    fallbackIcon = "/assets/oneclientmedia/playlists.svg",
                    fallbackTint = SpotifyGreen,
                    size = 40.dp,
                    cornerRadius = 8.dp,
                    iconSize = 20.dp,
                    lookup = { SpotifyCli.lookupPlaylistImage(it) }
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = theme.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (loading) "Loading preview..." else "${tracks.size} tracks",
                    style = typography.caption,
                    color = theme.mutedText
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                text = "Play All",
                onClick = onPlayAll,
                style = ControlStyle.Primary,
                size = ControlSize.Compact
            )
        }

        Spacer(Modifier.height(12.dp))

        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Loading playlist songs...",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No songs available in preview",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = if (fillHeight) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().heightIn(max = 280.dp)
                },
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                itemsIndexed(tracks, key = { idx, it -> "${idx}_${it.uri}" }) { _, song ->
                    SongRowWithArt(song = song, onClick = { onPlayTrack(song) })
                }
            }
        }
    }
}

@Composable
private fun SongRowWithArt(
    song: SpotifySongItem,
    onClick: () -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    var trackArtPath by remember(song.uri) { mutableStateOf<Path?>(null) }
    LaunchedEffect(song.uri) {
        val path = withContext(Dispatchers.IO) {
            SpotifyCli.lookupTrackImage(song.uri)
        }
        trackArtPath = path
    }

    val isLiked = SpotifyController.isTrackLiked(song.uri)
    val heartInteraction = remember { MutableInteractionSource() }
    val heartHovered by heartInteraction.collectIsHoveredAsState()
    val heartScale by animateFloatAsState(
        targetValue = if (heartHovered) 1.15f else 1.0f,
        animationSpec = spring(stiffness = 550f)
    )

    val bg by animateColorAsState(
        targetValue = if (hovered) theme.chipBackground else theme.componentBackground.copy(alpha = 0.7f),
        animationSpec = tween(120)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (hovered) SpotifyGreen.copy(alpha = 0.45f) else theme.borderColor.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail Artwork
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(theme.chipBackground),
            contentAlignment = Alignment.Center
        ) {
            val art = trackArtPath
            val bmp = if (art != null) rememberImageBitmap(art, 96) else null
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    name = "/assets/oneclientmedia/music_note.svg",
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = SpotifyGreen
                )
            }
        }

        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.name,
                style = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (song.artist.isNotBlank()) {
                Text(
                    text = song.artist,
                    style = typography.caption,
                    color = theme.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // Like / Favorite Heart Button
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (heartHovered) Color(0xFFE91E63).copy(alpha = 0.14f) else Color.Transparent)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = heartInteraction, indication = null) {
                    SpotifyController.toggleTrackLiked(song.uri)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                name = if (isLiked) "/assets/oneclientmedia/heart.svg" else "/assets/oneclientmedia/heart_outline.svg",
                contentDescription = if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
                modifier = Modifier.size(15.dp).scale(heartScale),
                tint = when {
                    isLiked -> Color(0xFFE91E63)
                    heartHovered -> Color(0xFFE91E63).copy(alpha = 0.65f)
                    else -> theme.mutedText
                }
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            name = "/assets/oneclientmedia/play.svg",
            contentDescription = "Play",
            modifier = Modifier.size(13.dp),
            tint = if (hovered) SpotifyGreen else theme.mutedText
        )
    }
}

@Composable
private fun PlaylistsView(
    currentContext: String,
    onSelectPlaylist: (SpotifyPlaylist) -> Unit,
    onPreviewPlaylist: (SpotifyPlaylist) -> Unit,
    onSelectArtist: (SpotifyArtistItem) -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    var query by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var createFeedback by remember { mutableStateOf<String?>(null) }

    val playlists = SpotifyController.playlists
    val loading = SpotifyController.playlistsLoading
    val error = SpotifyController.playlistError
    val pastedUri = remember(query) { SpotifyPlaylist.normalizeUri(query) }

    var searchResult by remember { mutableStateOf(SpotifySearchResult()) }
    var isSearchingSongs by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length >= 2 && !trimmed.startsWith("http") && !trimmed.startsWith("spotify:")) {
            isSearchingSongs = true
            val results = withContext(Dispatchers.IO) {
                SpotifyCli.searchAll(trimmed)
            }
            searchResult = results
            SpotifyController.checkTracksLikedBatch(results.tracks.map { it.uri })
            isSearchingSongs = false
        } else {
            searchResult = SpotifySearchResult()
            isSearchingSongs = false
        }
    }

    val searchedArtists = searchResult.artists
    val searchedSongs = searchResult.tracks

    val filteredPlaylists = remember(playlists, query) {
        if (query.isBlank()) playlists
        else playlists.filter { it.name.contains(query, ignoreCase = true) }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = "Search playlists, artists, songs...",
                size = ControlSize.Regular,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                text = "+ New",
                onClick = {
                    showCreateDialog = !showCreateDialog
                    createFeedback = null
                },
                style = if (showCreateDialog) ControlStyle.Primary else ControlStyle.Secondary,
                size = ControlSize.Regular
            )
        }

        if (showCreateDialog) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.chipBackground)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SearchField(
                    query = newPlaylistName,
                    onQueryChange = { newPlaylistName = it },
                    placeholder = "Enter new playlist name...",
                    size = ControlSize.Compact,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    text = "Create",
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            SpotifyController.createPlaylist(newPlaylistName) { success ->
                                createFeedback = if (success) "Created!" else "Failed"
                                if (success) {
                                    newPlaylistName = ""
                                    showCreateDialog = false
                                }
                            }
                        }
                    },
                    style = ControlStyle.Primary,
                    size = ControlSize.Compact
                )
            }
            if (createFeedback != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = createFeedback.orEmpty(),
                    style = typography.caption,
                    color = if (createFeedback == "Created!") SpotifyGreen else Color(0xFFE53935)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (pastedUri != null) {
            PlaylistRow(
                playlist = SpotifyPlaylist(name = "Play pasted Spotify link", uri = pastedUri, subtitle = pastedUri),
                isActive = false,
                onClick = { onSelectPlaylist(SpotifyPlaylist("Custom Playlist", pastedUri)) },
                onPreview = null
            )
            Spacer(Modifier.height(8.dp))
        }

        if (loading && playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Loading your playlists...",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (searchedArtists.isNotEmpty()) {
                    item {
                        Text(
                            text = "Artists",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = SpotifyGreen,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                    itemsIndexed(searchedArtists, key = { idx, it -> "artist_${idx}_${it.uri}" }) { _, artist ->
                        ArtistRow(
                            artist = artist,
                            onClick = { onSelectArtist(artist) }
                        )
                    }
                }
                if (searchedSongs.isNotEmpty()) {
                    item {
                        Text(
                            text = "Matching Songs",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = SpotifyGreen,
                            modifier = Modifier.padding(top = if (searchedArtists.isNotEmpty()) 6.dp else 0.dp, bottom = 2.dp)
                        )
                    }
                    itemsIndexed(searchedSongs, key = { idx, it -> "song_${idx}_${it.uri}" }) { _, song ->
                        SongRowWithArt(
                            song = song,
                            onClick = {
                                SpotifyController.playPlaylist(song.uri, song.name)
                            }
                        )
                    }
                }
                if (searchedArtists.isNotEmpty() || searchedSongs.isNotEmpty()) {
                    item {
                        Text(
                            text = "Playlists",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = theme.textColorSecondary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                }

                if (filteredPlaylists.isEmpty() && searchedSongs.isEmpty() && searchedArtists.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = error ?: if (query.isNotBlank()) "No matching playlists or songs found" else "No playlists found",
                                    style = typography.body,
                                    color = theme.textColorSecondary
                                )
                                Spacer(Modifier.height(8.dp))
                                TextButton(
                                    text = "Reload",
                                    onClick = { SpotifyController.loadPlaylists(force = true) },
                                    style = ControlStyle.Secondary
                                )
                            }
                        }
                    }
                } else {
                    items(filteredPlaylists, key = { it.uri }) { pl ->
                        val isActive = currentContext.isNotBlank() &&
                            (pl.name.equals(currentContext, ignoreCase = true) ||
                                (pl.isLikedSongs && (currentContext.contains("Liked", ignoreCase = true) || currentContext.contains("אהב", ignoreCase = true))))
                        PlaylistRow(
                            playlist = pl,
                            isActive = isActive,
                            onClick = { onSelectPlaylist(pl) },
                            onPreview = { onPreviewPlaylist(pl) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: SpotifyPlaylist,
    isActive: Boolean,
    onClick: () -> Unit,
    onPreview: (() -> Unit)? = null
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val isHeart = playlist.isLikedSongs

    val accentColor = if (isHeart) Color(0xFFE91E63) else SpotifyGreen
    val bg by animateColorAsState(
        targetValue = when {
            isActive -> accentColor.copy(alpha = 0.16f)
            hovered -> theme.chipBackground
            else -> theme.componentBackground.copy(alpha = 0.7f)
        },
        animationSpec = tween(120)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = when {
                    isActive -> accentColor.copy(alpha = 0.5f)
                    hovered -> accentColor.copy(alpha = 0.35f)
                    else -> theme.borderColor.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(12.dp)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isHeart) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFE91E63).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    name = "/assets/oneclientmedia/heart.svg",
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = Color(0xFFE91E63)
                )
            }
        } else {
            CachedCoverArt(
                uri = playlist.uri,
                fallbackIcon = "/assets/oneclientmedia/playlists.svg",
                fallbackTint = if (isActive) SpotifyGreen else theme.textColorSecondary,
                size = 34.dp,
                cornerRadius = 8.dp,
                iconSize = 17.dp,
                lookup = { SpotifyCli.lookupPlaylistImage(it) }
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = typography.bodyMedium.copy(fontWeight = if (isHeart || isActive) FontWeight.SemiBold else FontWeight.Normal),
                color = if (isActive) accentColor else theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playlist.subtitle.isNotBlank()) {
                Text(
                    text = playlist.subtitle,
                    style = typography.caption,
                    color = if (isHeart) Color(0xFFE91E63).copy(alpha = 0.85f) else theme.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))

        if (onPreview != null) {
            TextButton(
                text = "Preview",
                onClick = onPreview,
                style = ControlStyle.Secondary,
                size = ControlSize.Compact
            )
            Spacer(Modifier.width(6.dp))
        }

        Icon(
            name = "/assets/oneclientmedia/play.svg",
            contentDescription = "Play",
            modifier = Modifier.size(14.dp),
            tint = if (hovered || isActive) accentColor else theme.mutedText
        )
    }
}

@Composable
private fun StatusPill(track: SpotifyTrack, isLaunching: Boolean) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val label = when {
        isLaunching -> "Starting"
        !track.active -> "Idle"
        track.isPlaying -> "Playing"
        else -> "Paused"
    }
    val pillBg = when {
        isLaunching -> SpotifyGreen.copy(alpha = 0.14f)
        track.isPlaying -> SpotifyGreen.copy(alpha = 0.18f)
        track.active -> theme.chipBackground
        else -> theme.chipBackground.copy(alpha = 0.6f)
    }
    val pillFg = when {
        isLaunching -> SpotifyGreen
        track.isPlaying -> SpotifyGreen
        track.active -> theme.textColorSecondary
        else -> theme.mutedText
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(pillBg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(pillFg)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = typography.captionMedium,
            color = pillFg
        )
    }
}

@Composable
private fun AlbumArtwork(hasArt: Boolean, artRevision: Int) {
    val theme = OneConfigTheme.current
    val bitmap = if (hasArt) {
        key(artRevision) {
            rememberImageBitmap(SmtcBridge.artFile, 256)
        }
    } else {
        null
    }

    Box(
        modifier = Modifier
            .size(90.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(theme.chipBackground)
            .border(1.dp, theme.borderColor.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Album Art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                name = "/assets/oneclientmedia/music_note.svg",
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = theme.textColorSecondary
            )
        }
    }
}

@Composable
private fun SeekProgressBar(
    positionMs: Long,
    durationMs: Long,
    progress: Float,
    accentColor: Color,
    onSeek: (Long) -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    var barWidthPx by remember { mutableLongStateOf(1L) }
    val barInteraction = remember { MutableInteractionSource() }
    val barHovered by barInteraction.collectIsHoveredAsState()

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(120, easing = FastOutSlowInEasing)
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = barInteraction, indication = null) {}
                .onSizeChanged { barWidthPx = it.width.toLong().coerceAtLeast(1L) }
                .pointerInput(durationMs) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press) {
                                val x = event.changes.firstOrNull()?.position?.x ?: continue
                                val frac = (x / barWidthPx.toFloat()).coerceIn(0f, 1f)
                                onSeek((durationMs * frac).toLong())
                            }
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (barHovered) 8.dp else 6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(theme.controlTrackColor)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentColor)
                )
            }
        }

        Spacer(Modifier.height(3.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = SpotifyTrack.formatTime(positionMs),
                style = typography.caption,
                color = theme.mutedText
            )
            Text(
                text = SpotifyTrack.formatTime(durationMs),
                style = typography.caption,
                color = theme.mutedText
            )
        }
    }
}

@Composable
private fun ArrowControlButton(
    iconPath: String,
    label: String,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val theme = OneConfigTheme.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (hovered) theme.chipBackground else theme.componentBackground,
        animationSpec = tween(120)
    )

    val scale by animateFloatAsState(
        targetValue = if (hovered) 1.05f else 1.0f,
        animationSpec = spring(stiffness = 600f)
    )

    val corner = if (compact) 9.dp else 12.dp
    Box(
        modifier = Modifier
            .size(width = if (compact) 34.dp else 54.dp, height = if (compact) 32.dp else 44.dp)
            .scale(scale)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (hovered) theme.textColorSecondary.copy(alpha = 0.6f) else theme.borderColor.copy(alpha = 0.55f),
                shape = RoundedCornerShape(corner)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            name = iconPath,
            contentDescription = label,
            modifier = Modifier.size(if (compact) 15.dp else 20.dp),
            tint = theme.textColor
        )
    }
}

@Composable
private fun PlayPauseButton(
    isPlaying: Boolean,
    accentColor: Color,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val targetBg = if (hovered) accentColor.copy(alpha = 0.85f) else accentColor
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(120)
    )

    val scale by animateFloatAsState(
        targetValue = if (hovered) 1.08f else 1.0f,
        animationSpec = spring(stiffness = 500f)
    )

    Box(
        modifier = Modifier
            .size(if (compact) 36.dp else 52.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(bg)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            name = if (isPlaying) "/assets/oneclientmedia/pause.svg" else "/assets/oneclientmedia/play.svg",
            contentDescription = if (isPlaying) "Pause" else "Play",
            modifier = Modifier.size(if (compact) 16.dp else 22.dp),
            tint = Color(0xFF0F1110)
        )
    }
}

@Composable
private fun CachedCoverArt(
    uri: String,
    fallbackIcon: String,
    fallbackTint: Color,
    size: Dp,
    cornerRadius: Dp,
    iconSize: Dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    lookup: suspend (String) -> Path?
) {
    val theme = OneConfigTheme.current
    var artPath by remember(uri) { mutableStateOf<Path?>(null) }

    LaunchedEffect(uri) {
        artPath = withContext(Dispatchers.IO) {
            lookup(uri)
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(theme.chipBackground),
        contentAlignment = Alignment.Center
    ) {
        val art = artPath
        val bmp = if (art != null) rememberImageBitmap(art, 128) else null
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                name = fallbackIcon,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = fallbackTint
            )
        }
    }
}

@Composable
private fun ArtistRow(
    artist: SpotifyArtistItem,
    onClick: () -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val bg by animateColorAsState(
        targetValue = if (hovered) theme.chipBackground else theme.componentBackground.copy(alpha = 0.7f),
        animationSpec = tween(120)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (hovered) SpotifyGreen.copy(alpha = 0.45f) else theme.borderColor.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CachedCoverArt(
            uri = artist.uri,
            fallbackIcon = "/assets/oneclientmedia/music_note.svg",
            fallbackTint = SpotifyGreen,
            size = 36.dp,
            cornerRadius = 18.dp,
            iconSize = 16.dp,
            shape = CircleShape,
            lookup = { SpotifyCli.lookupArtistImage(it) }
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Artist • View Profile",
                style = typography.caption,
                color = if (hovered) SpotifyGreen else theme.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            name = "/assets/oneclientmedia/arrow_right.svg",
            contentDescription = "Open Artist Profile",
            modifier = Modifier.size(14.dp),
            tint = if (hovered) SpotifyGreen else theme.mutedText
        )
    }
}

@Composable
private fun AlbumRow(
    album: SpotifyAlbumItem,
    onClick: () -> Unit
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    val bg by animateColorAsState(
        targetValue = if (hovered) theme.chipBackground else theme.componentBackground.copy(alpha = 0.7f),
        animationSpec = tween(120)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (hovered) SpotifyGreen.copy(alpha = 0.45f) else theme.borderColor.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp)
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CachedCoverArt(
            uri = album.uri,
            fallbackIcon = "/assets/oneclientmedia/playlists.svg",
            fallbackTint = SpotifyGreen,
            size = 34.dp,
            cornerRadius = 6.dp,
            iconSize = 16.dp,
            lookup = { SpotifyCli.lookupAlbumImage(it) }
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.name,
                style = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = theme.textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (album.artist.isNotBlank()) "Album • ${album.artist}" else "Album",
                style = typography.caption,
                color = theme.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            name = "/assets/oneclientmedia/play.svg",
            contentDescription = "Play Album",
            modifier = Modifier.size(13.dp),
            tint = if (hovered) SpotifyGreen else theme.mutedText
        )
    }
}

@Composable
private fun ArtistProfileView(
    artist: SpotifyArtistItem,
    onBack: () -> Unit,
    onPlayTrack: (SpotifySongItem) -> Unit,
    onPlayArtist: () -> Unit,
    onPlayAlbum: (SpotifyAlbumItem) -> Unit,
    fillHeight: Boolean = false
) {
    val theme = OneConfigTheme.current
    val typography = OneConfigTheme.typography
    var profile by remember(artist.uri) {
        mutableStateOf(
            SpotifyArtistProfile(
                name = artist.name,
                uri = artist.uri,
                imageUrl = artist.imageUrl
            )
        )
    }
    var loading by remember(artist.uri) { mutableStateOf(true) }

    LaunchedEffect(artist.uri) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            SpotifyCli.fetchArtistProfile(artist)
        }
        profile = res
        SpotifyController.checkTracksLikedBatch(res.topTracks.map { it.uri })
        loading = false
    }

    Column(modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                text = "← Back",
                onClick = onBack,
                style = ControlStyle.Secondary,
                size = ControlSize.Compact
            )
            Spacer(Modifier.width(10.dp))
            CachedCoverArt(
                uri = artist.uri,
                fallbackIcon = "/assets/oneclientmedia/music_note.svg",
                fallbackTint = SpotifyGreen,
                size = 46.dp,
                cornerRadius = 23.dp,
                iconSize = 20.dp,
                shape = CircleShape,
                lookup = { SpotifyCli.lookupArtistImage(it) }
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = theme.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (loading) "Loading artist profile..." else "Artist • ${profile.topTracks.size} tracks",
                    style = typography.caption,
                    color = SpotifyGreen
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                text = "Play Artist",
                onClick = onPlayArtist,
                style = ControlStyle.Primary,
                size = ControlSize.Compact
            )
        }

        if (profile.description.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = profile.description,
                style = typography.caption,
                color = theme.textColorSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(10.dp))

        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Loading ${artist.name}'s songs & albums...",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else if (profile.topTracks.isEmpty() && profile.albums.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No songs or albums found for ${artist.name}",
                    style = typography.body,
                    color = theme.textColorSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = if (fillHeight) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().heightIn(max = 260.dp)
                },
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (profile.topTracks.isNotEmpty()) {
                    item {
                        Text(
                            text = "Popular Tracks",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = SpotifyGreen,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                    itemsIndexed(profile.topTracks, key = { idx, it -> "pt_${idx}_${it.uri}" }) { _, song ->
                        SongRowWithArt(song = song, onClick = { onPlayTrack(song) })
                    }
                }
                if (profile.albums.isNotEmpty()) {
                    item {
                        Text(
                            text = "Albums",
                            style = typography.captionMedium.copy(fontWeight = FontWeight.Bold),
                            color = theme.textColorSecondary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    itemsIndexed(profile.albums, key = { idx, it -> "al_${idx}_${it.uri}" }) { _, album ->
                        AlbumRow(album = album, onClick = { onPlayAlbum(album) })
                    }
                }
            }
        }
    }
}
