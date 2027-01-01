package app.musicplayer

/**
 * Songs are kept by [Song.path], because the phone may renumber songs when it rescans storage.
 * Folders are kept as links, so songs copied into them later belong to the playlist too.
 */
data class Playlist(
    val id: String,
    val name: String,
    val songs: Set<String> = emptySet(),
    val folders: Set<FolderPath> = emptySet(),
) {
    /** Whether the folder, or one it is inside, is linked. */
    fun includesFolder(path: FolderPath): Boolean = folders.any { path.isWithin(it) }

    fun includes(song: Song): Boolean = song.path in songs || includesFolder(song.folder)

    fun withSong(path: String): Playlist = copy(songs = songs + path)

    fun withoutSong(path: String): Playlist = copy(songs = songs - path)

    fun withSongs(added: List<Song>): Playlist =
        copy(songs = songs + added.filterNot(::includes).map(Song::path))

    fun withoutSongs(removed: List<Song>): Playlist = copy(songs = songs - removed.map(Song::path).toSet())

    /** Links the folder, which replaces anything already added from inside it. */
    fun withFolder(path: FolderPath): Playlist = copy(
        songs = songs.filterNot { it.split('/').dropLast(1).isWithin(path) }.toSet(),
        folders = folders.filterNot { it.isWithin(path) }.toSet() + setOf(path),
    )

    fun withoutFolder(path: FolderPath): Playlist = copy(folders = folders - setOf(path))
}

/** A playlist as listed among the folders. */
data class PlaylistSummary(val id: String, val name: String, val songCount: Int)

fun songsIn(songs: List<Song>, playlist: Playlist): List<Song> = songs.filter(playlist::includes)

fun List<Playlist>.sortedByName(): List<Playlist> =
    sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Playlist::name))
