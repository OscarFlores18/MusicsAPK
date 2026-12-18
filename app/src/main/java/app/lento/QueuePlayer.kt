package app.lento

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Hasta acá, "Anterior" va a la canción anterior; después, reinicia la que suena. */
const val RESTART_AFTER_MS = 6_000L

private val SKIP_COMMANDS = intArrayOf(
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
)

/**
 * "Anterior" y "Siguiente" funcionan siempre, dando la vuelta en las puntas de la lista: en la última
 * canción, con "repetir esta canción" o cuando ya terminó todo. ExoPlayer solo los deshabilita, y
 * entonces la app, la notificación y los auriculares quedaban sin responder.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State {
        val state = super.getState()
        if (player.mediaItemCount == 0) return state
        return state.buildUpon()
            .setAvailableCommands(state.availableCommands.buildUpon().addAll(*SKIP_COMMANDS).build())
            .build()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (seekCommand !in SKIP_COMMANDS) return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        // Pasados unos segundos, "Anterior" vuelve al principio de la misma canción, como en Spotify.
        if (seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS && player.currentPosition > RESTART_AFTER_MS) {
            player.seekTo(player.currentMediaItemIndex, 0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            return Futures.immediateVoidFuture()
        }
        val timeline = player.currentTimeline
        if (!timeline.isEmpty) {
            val from = player.currentMediaItemIndex
            val forward = seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            val to = if (forward) timeline.getNextWindowIndex(from, Player.REPEAT_MODE_ALL, player.shuffleModeEnabled)
            else timeline.getPreviousWindowIndex(from, Player.REPEAT_MODE_ALL, player.shuffleModeEnabled)
            if (to != C.INDEX_UNSET) {
                player.seekTo(to, 0)
                // Si la canción anterior dio error, el reproductor quedó detenido.
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
            }
        }
        return Futures.immediateVoidFuture()
    }
}
