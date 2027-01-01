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
import app.musicplayer.effects.EffectSettings
import app.musicplayer.effects.EffectStore
import app.musicplayer.effects.SpeedAndPitch
import app.musicplayer.telemetry.SongScanner
import app.musicplayer.telemetry.MetricsStore
import app.musicplayer.telemetry.Overrides
import app.musicplayer.telemetry.ScanState
import app.musicplayer.telemetry.SongDecoder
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PlayerState(
    val songId: Long? = null,
    val title: String? = null,
    val artist: String? = null,
    val showPause: Boolean = false,
    val shuffle: Boolean = true,
    val repeatOne: Boolean = false,
)

/** [durationMs] is 0 while it is unknown. */
data class Progress(val positionMs: Long = 0, val durationMs: Long = 0)

/** The folder being looked at, or a playlist opened from it. */
private data class Location(val folder: FolderPath, val playlistId: String? = null)

@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SongRepository(application)
    private val playlistStore = PlaylistStore(application)
    private val effectStore = EffectStore.get(application)
    private val history = ListeningHistory.get(application)

    val effects: StateFlow<EffectSettings> = effectStore.settings

    private val metricsStore = MetricsStore.get(application)
    private val scanner = SongScanner(metricsStore, viewModelScope) { songId, checkActive ->
        SongDecoder(application).measure(songId, checkActive)
    }
    val normalize: StateFlow<Boolean> = metricsStore.normalize
    val throttleScan: StateFlow<Boolean> = metricsStore.throttle
    val scan: StateFlow<ScanState> = scanner.state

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

    /** Sorted by name. Null until they have been read. */
    private val _playlists = MutableStateFlow<List<Playlist>?>(null)
    val playlists: StateFlow<List<Playlist>?> = _playlists.asStateFlow()

    /** Null until the library has been read. */
    private val location = MutableStateFlow<Location?>(null)

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    val openFolder: StateFlow<FolderContents?> = combine(_songs, location, _playlists, ::Triple)
        .mapLatest { (songs, location, playlists) ->
            if (songs == null || location == null || playlists == null) {
                null
            } else {
                contentsOf(location, songs, playlists)
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The song the open folder should scroll to, until it has done so. */
    private val _songToReveal = MutableStateFlow<Long?>(null)
    val songToReveal: StateFlow<Long?> = _songToReveal.asStateFlow()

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
        viewModelScope.launch { _playlists.value = playlistStore.load() }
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
        viewModelScope.launch {
            val songs = repository.loadSongs()
            _songs.value = songs
            scanner.check(songs)
            location.update {
                it?.copy(folder = nearestFolderWithSongs(songs, it.folder))
                    ?: Location(homeFolder(songs), playlistStore.openId)
            }
        }
    }

    fun search(query: String) {
        _query.value = query
    }

    fun openFolder(path: FolderPath) {
        _songToReveal.value = null
        location.value = Location(path)
        playlistStore.openId = null
    }

    /** Leaves any search or playlist for the folder that the current song is in. */
    fun revealCurrentSong() {
        val song = _songs.value?.find { it.id == _player.value.songId } ?: return
        search("")
        openFolder(song.folder)
        _songToReveal.value = song.id
    }

    fun songRevealed() {
        _songToReveal.value = null
    }

    fun openPlaylist(id: String) {
        _songToReveal.value = null
        location.update { it?.copy(playlistId = id) }
        playlistStore.openId = id
    }

    /** Returns the new playlist's id, or null when the playlists are still being read. */
    fun createPlaylist(name: String): String? {
        if (_playlists.value == null) return null
        val id = UUID.randomUUID().toString()
        changePlaylists { it + Playlist(id, name) }
        return id
    }

    fun changePlaylist(id: String, change: (Playlist) -> Playlist) =
        changePlaylists { all -> all.map { if (it.id == id) change(it) else it } }

    fun deletePlaylist(id: String) = changePlaylists { all -> all.filterNot { it.id == id } }

    private fun changePlaylists(change: (List<Playlist>) -> List<Playlist>) {
        val changed = change(_playlists.value ?: return).sortedByName()
        _playlists.value = changed
        playlistStore.save(changed)
    }

    /** Playlists are listed only in the folder the app opens in. */
    private fun contentsOf(
        location: Location,
        songs: List<Song>,
        playlists: List<Playlist>,
    ): FolderContents {
        val open = playlists.find { it.id == location.playlistId }
        if (open != null) {
            return FolderContents(location.folder, emptyList(), songsIn(songs, open), playlist = open)
        }
        val contents = folderContents(songs, location.folder)
        if (location.folder != homeFolder(songs)) return contents
        return contents.copy(
            playlists = playlists.map { PlaylistSummary(it.id, it.name, songsIn(songs, it).size) },
        )
    }

    /** Every song in the open playlist, or in the open folder and its subfolders. */
    private fun openSongs(): List<Song> {
        val library = _songs.value.orEmpty()
        val playlist = playlistWithId(location.value?.playlistId)
        return if (playlist != null) {
            songsIn(library, playlist)
        } else {
            songsUnder(library, location.value?.folder.orEmpty())
        }
    }

    private fun playlistWithId(id: String?) = _playlists.value?.find { it.id == id }

    /** Plays everything in the folder and its subfolders, and nothing else. */
    fun playFolder(path: FolderPath) = playAll(songsUnder(_songs.value.orEmpty(), path))

    /** Plays everything in the open folder or playlist. */
    fun playOpen() = playAll(openSongs())

    fun playPlaylist(id: String) {
        playlistWithId(id)?.let { playAll(songsIn(_songs.value.orEmpty(), it)) }
    }

    private fun playAll(queue: List<Song>) {
        val controller = controller ?: return
        if (queue.isEmpty()) return
        start(queue, if (controller.shuffleModeEnabled) shuffledStart(queue) else 0)
    }

    /** The playback service shuffles what follows in the same way. */
    private fun shuffledStart(queue: List<Song>): Int =
        queue.indices.shuffled().recentlyHeardLast(history.current.sessions) { queue[it].id }.first()

    /**
     * Moves to the song when it is in the queue, which then continues from there. Any other song
     * becomes a queue of its own.
     */
    fun play(song: Song) {
        val controller = controller ?: return
        if (song !in _songs.value.orEmpty()) return
        val id = song.id.toString()
        val index = (0 until controller.mediaItemCount)
            .firstOrNull { controller.getMediaItemAt(it).mediaId == id }
        if (index == null) {
            start(listOf(song), 0)
        } else {
            controller.seekTo(index, 0)
            controller.prepare()
            controller.play()
        }
    }

    private fun start(queue: List<Song>, index: Int) {
        val controller = controller ?: return
        controller.setMediaItems(queue.map(Song::toMediaItem), index, 0)
        controller.prepare()
        controller.play()
    }

    fun togglePlay() {
        val controller = controller ?: return
        if (controller.mediaItemCount > 0) {
            Util.handlePlayPauseButtonAction(controller)
        } else {
            playOpen()
        }
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        refreshProgress()
    }

    fun toggleShuffle() {
        controller?.run { shuffleModeEnabled = !shuffleModeEnabled }
    }

    /** Next and previous still change songs while this is on. */
    fun toggleRepeatOne() {
        controller?.run {
            repeatMode = if (repeatMode == Player.REPEAT_MODE_ONE) {
                Player.REPEAT_MODE_OFF
            } else {
                Player.REPEAT_MODE_ONE
            }
        }
    }

    /** Heard right away, as the playback service follows the same settings. */
    fun changeEffects(change: (EffectSettings) -> EffectSettings) = effectStore.change(change)

    private val currentSong = combine(_songs, _player.map { it.songId }.distinctUntilChanged()) { songs, id ->
        songs?.find { it.id == id }
    }

    /** What is known about the current song. Null when nothing is playing. */
    val currentMetrics: StateFlow<CurrentMetrics?> = combine(
        currentSong,
        metricsStore.revision,
        scan.map { it.checking }.distinctUntilChanged(),
        scanner.single,
    ) { song, _, _, _ ->
        song?.let(::readMetrics)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The BPM of each song that has one, by the song's id. Null until they have been read. */
    val bpms: StateFlow<Map<Long, Float>?> = combine(_songs, metricsStore.revision) { songs, _ ->
        songs?.mapNotNull { song -> metricsStore.bpmOf(song.id)?.let { song.id to it } }?.toMap()
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private fun readMetrics(song: Song) = CurrentMetrics(
        song = song,
        state = when {
            scan.value.checking && metricsStore.overridesOf(song.id) == null -> ScanResult.CHECKING
            metricsStore.isUnreadable(song) -> ScanResult.UNREADABLE
            metricsStore.isProcessed(song) -> ScanResult.SCANNED
            else -> ScanResult.NOT_SCANNED
        },
        calculated = metricsStore.metricsOf(song.id),
        calculatedChange = metricsStore.changeOf(song.id),
        overrides = metricsStore.overridesOf(song.id),
        processing = scanner.single.value == song.id,
    )

    fun override(song: Song, change: (Overrides) -> Overrides) = metricsStore.override(song.id, change)

    /** How fast the current song is heard, compared to how fast it is. */
    fun playbackSpeed(): Float = SpeedAndPitch.playbackParameters(effects.value).speed

    /** Kept up to date only while it is on screen. Null when nothing is playing. */
    val debugInfo: StateFlow<SongDebugInfo?> = flow {
        while (true) {
            emit(readDebugInfo())
            delay(DEBUG_INTERVAL_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private fun readDebugInfo(): SongDebugInfo? {
        val song = _songs.value?.find { it.id == _player.value.songId } ?: return null
        return SongDebugInfo(
            metrics = readMetrics(song),
            average = metricsStore.average.value,
            normalize = normalize.value,
            applied = metricsStore.applied?.takeIf { it.songId == song.id }?.change,
            effects = effects.value.enabled,
        )
    }

    fun setNormalize(on: Boolean) = metricsStore.setNormalize(on)

    fun setThrottleScan(on: Boolean) = metricsStore.setThrottle(on)

    fun startScan() = scanner.start()

    fun processOnly(song: Song) = scanner.processOnly(song)

    fun stopScan() = scanner.stop()

    private fun publish(player: Player) {
        _player.value = PlayerState(
            songId = player.currentMediaItem?.mediaId?.toLongOrNull(),
            title = player.mediaMetadata.title?.toString(),
            artist = player.mediaMetadata.artist?.toString(),
            showPause = !Util.shouldShowPlayButton(player),
            shuffle = player.shuffleModeEnabled,
            repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE,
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
        const val DEBUG_INTERVAL_MS = 500L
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
