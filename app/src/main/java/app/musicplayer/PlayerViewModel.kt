package app.musicplayer

import android.app.Application
import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlayerState(
    val songId: Long? = null,
    val title: String? = null,
    val artist: String? = null,
    val showPause: Boolean = false,
    val shuffle: Boolean = true,
)

/** [durationMs] is 0 while it is unknown. */
data class Progress(val positionMs: Long = 0, val durationMs: Long = 0)

@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SongRepository(application)

    /** Null until the library has been read. */
    private val _songs = MutableStateFlow<List<Song>?>(null)
    val songs: StateFlow<List<Song>?> = _songs.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    val results: StateFlow<List<Song>> = combine(_songs, _query, ::Pair)
        .mapLatest { (songs, query) -> searchSongs(songs.orEmpty(), query) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _player = MutableStateFlow(PlayerState())
    val player: StateFlow<PlayerState> = _player.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private var controller: MediaController? = null
    private val controllerFuture = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java)),
    ).buildAsync()

    init {
        controllerFuture.addListener(
            {
                if (!controllerFuture.isCancelled) {
                    controller = controllerFuture.get().also { connected ->
                        connected.addListener(object : Player.Listener {
                            override fun onEvents(player: Player, events: Player.Events) =
                                publish(player)
                        })
                        publish(connected)
                    }
                }
            },
            ContextCompat.getMainExecutor(application),
        )
        // The player does not announce its position, so it is read regularly while on screen.
        viewModelScope.launch {
            _progress.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                while (visible) {
                    refreshProgress()
                    delay(PROGRESS_INTERVAL_MS)
                }
            }
        }
    }

    fun loadSongs() {
        viewModelScope.launch { _songs.value = repository.loadSongs() }
    }

    fun search(query: String) {
        _query.value = query
    }

    /** Plays the song, with the rest of the library queued behind it. */
    fun play(song: Song) {
        val controller = controller ?: return
        val library = _songs.value.orEmpty()
        val index = library.indexOfFirst { it.id == song.id }
        if (index < 0) return
        controller.setMediaItems(library.map(Song::toMediaItem), index, 0)
        controller.prepare()
        controller.play()
    }

    fun togglePlay() {
        val controller = controller ?: return
        if (controller.mediaItemCount > 0) {
            Util.handlePlayPauseButtonAction(controller)
            return
        }
        val library = _songs.value.orEmpty()
        val first = if (controller.shuffleModeEnabled) library.randomOrNull() else library.firstOrNull()
        first?.let(::play)
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun restart() = seekTo(0)

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        refreshProgress()
    }

    fun toggleShuffle() {
        controller?.run { shuffleModeEnabled = !shuffleModeEnabled }
    }

    private fun publish(player: Player) {
        _player.value = PlayerState(
            songId = player.currentMediaItem?.mediaId?.toLongOrNull(),
            title = player.mediaMetadata.title?.toString(),
            artist = player.mediaMetadata.artist?.toString(),
            showPause = !Util.shouldShowPlayButton(player),
            shuffle = player.shuffleModeEnabled,
        )
        refreshProgress()
    }

    private fun refreshProgress() {
        val controller = controller ?: return
        val duration = controller.duration.coerceAtLeast(0)
        _progress.value = Progress(controller.currentPosition.coerceIn(0, duration), duration)
    }

    override fun onCleared() {
        MediaController.releaseFuture(controllerFuture)
    }

    private companion object {
        const val PROGRESS_INTERVAL_MS = 250L
    }
}

private fun Song.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build(),
        )
        .build()
