package org.polyfrost.polyspotify

data class SpotifyPlaylist(
    val name: String,
    val uri: String,
    val subtitle: String = "",
    val isLikedSongs: Boolean = false,
    val trackCount: Int = 0
) {
    companion object {
        fun normalizeUri(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("spotify:")) return trimmed
            val match = Regex("""open\.spotify\.com/(playlist|album|artist|track|collection)/([A-Za-z0-9]+)""")
                .find(trimmed)
            if (match != null) {
                val kind = match.groupValues[1]
                val id = match.groupValues[2]
                return "spotify:$kind:$id"
            }
            return null
        }
    }
}

data class SpotifySongItem(
    val name: String,
    val artist: String,
    val uri: String,
    val album: String = "",
    val imageUrl: String = ""
)

data class SpotifyArtistItem(
    val name: String,
    val uri: String,
    val imageUrl: String = ""
)

data class SpotifyAlbumItem(
    val name: String,
    val artist: String,
    val uri: String,
    val imageUrl: String = ""
)

data class SpotifySearchResult(
    val artists: List<SpotifyArtistItem> = emptyList(),
    val tracks: List<SpotifySongItem> = emptyList()
)

data class SpotifyArtistProfile(
    val name: String,
    val uri: String,
    val description: String = "",
    val imageUrl: String = "",
    val topTracks: List<SpotifySongItem> = emptyList(),
    val albums: List<SpotifyAlbumItem> = emptyList()
)
