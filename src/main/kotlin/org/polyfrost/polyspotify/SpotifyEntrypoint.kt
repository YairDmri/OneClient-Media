package org.polyfrost.polyspotify

import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.api.ClientModInitializer
import org.polyfrost.oneconfig.api.commands.v1.CommandManager
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.platform.v1.Platform
import org.polyfrost.oneconfig.utils.v1.dsl.createScreen

class SpotifyEntrypoint : ClientModInitializer {
    override fun onInitializeClient() {
        SpotifyConfig.preload()
        SpotifyController.initialize()

        HudManager.register(
            SpotifyHud(),
            SpotifyConstants.ID,
            "assets/polyspotify/spotify_icon.svg"
        )

        CommandManager.register(
            CommandManager.literal("music")
                .executes {
                    SpotifyController.openUi()
                    1
                }
                .then(CommandManager.literal("next").executes {
                    SpotifyController.next()
                    1
                })
                .then(CommandManager.literal("prev").executes {
                    SpotifyController.previous()
                    1
                })
                .then(CommandManager.literal("toggle").executes {
                    SpotifyController.togglePlayPause()
                    1
                })
                .then(CommandManager.literal("hud").executes {
                    Platform.screen().runOnUiThread {
                        HudManager.openEditor()
                    }
                    1
                })
                .then(
                    CommandManager.literal("playlist").then(
                        CommandManager.argument("uri", StringArgumentType.greedyString()).executes { ctx ->
                            val raw = StringArgumentType.getString(ctx, "uri")
                            SpotifyController.playPlaylist(raw)
                            1
                        }
                    )
                )
                .then(CommandManager.literal("config").executes {
                    Platform.screen().runOnUiThread {
                        Platform.screen().display(SpotifyConfig.createScreen())
                    }
                    1
                })
        )

        // Legacy / alias command support
        CommandManager.register(
            CommandManager.literal("spotify")
                .executes {
                    SpotifyController.openUi()
                    1
                }
        )
    }
}
