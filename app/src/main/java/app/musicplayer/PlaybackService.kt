package app.musicplayer

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.musicplayer.effects.EffectStore
import app.musicplayer.effects.EffectsProcessorChain
import app.musicplayer.effects.SpeedAndPitch
import app.musicplayer.loudness.LoudnessStore
import app.musicplayer.loudness.SongAudioRenderer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Owns playback. The media session is what receives the car's Bluetooth button presses. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        val history = ListeningHistory.get(this)
        val player = QueuePlayer(createExoPlayer(this, LoudnessStore.get(this)::gain)) { history.current.sessions }
        player.addListener(SkipUnplayableSongs(player))
        player.addListener(ListeningRecorder(player, history, scope))
        scope.launch {
            EffectStore.get(this@PlaybackService).settings
                .map(SpeedAndPitch::playbackParameters)
                .distinctUntilChanged()
                .collect { player.playbackParameters = it }
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(ResolveSongUris)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Controllers only send media ids across processes, so the file URI is restored here. */
    private object ResolveSongUris : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(
            mediaItems.mapNotNull { item ->
                item.mediaId.toLongOrNull()?.let { id ->
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id,
                    )
                    item.buildUpon().setUri(uri).build()
                }
            },
        )
    }

    private class SkipUnplayableSongs(private val player: Player) : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }
}

@OptIn(UnstableApi::class)
fun createExoPlayer(context: Context, songGain: (songId: Long?) -> Float = { 1f }): ExoPlayer =
    ExoPlayer.Builder(context, EffectsRenderersFactory(context, songGain))
        // Makes formats without a seek table, such as raw AAC, seekable too.
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                context,
                DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
            ),
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        // Previous restarts the song, unless it is pressed within the first seconds.
        .setMaxSeekToPreviousPositionMs(3_000)
        .build()
        .apply { shuffleModeEnabled = true }

/** Puts the effects between the decoder and the speaker. */
@OptIn(UnstableApi::class)
private class EffectsRenderersFactory(
    context: Context,
    private val songGain: (songId: Long?) -> Float,
) : DefaultRenderersFactory(context) {

    /** The song whose sound is being processed, which only the playback thread uses. */
    private var songId: Long? = null

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out += SongAudioRenderer(
            context,
            codecAdapterFactory,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            audioSink,
            onSong = { songId = it },
        )
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val effects = EffectStore.get(context)
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(EffectsProcessorChain({ songGain(songId) }) { effects.settings.value })
            .build()
    }
}
