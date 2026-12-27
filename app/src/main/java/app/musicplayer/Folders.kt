package app.musicplayer

/** A folder on the phone, as its names from the top of storage: Music, Normal, Linkin Park. */
typealias FolderPath = List<String>

/** [songCount] includes the songs in subfolders. */
data class Folder(val path: FolderPath, val songCount: Int) {
    val name: String get() = path.last()
}

/**
 * What is directly inside the folder at [path]. When [playlist] is set, that is open instead, and
 * [songs] are all the songs in it.
 */
data class FolderContents(
    val path: FolderPath,
    val folders: List<Folder>,
    val songs: List<Song>,
    val playlists: List<PlaylistSummary> = emptyList(),
    val playlist: Playlist? = null,
) {
    /** Includes the songs in subfolders. */
    val songCount: Int get() = songs.size + folders.sumOf(Folder::songCount)
}

private val musicFolder: FolderPath = listOf("Music")

/** Reads a path such as Music/Normal/. */
fun folderPath(text: String): FolderPath = text.split('/').filter(String::isNotEmpty)

/** Whether this is [folder] itself or somewhere inside it. */
fun FolderPath.isWithin(folder: FolderPath): Boolean = take(folder.size) == folder

/** The folder the app opens in: Music, or the top of storage when Music has no songs. */
fun homeFolder(songs: List<Song>): FolderPath =
    if (songsUnder(songs, musicFolder).isEmpty()) emptyList() else musicFolder

/** Every song in the folder and its subfolders. */
fun songsUnder(songs: List<Song>, path: FolderPath): List<Song> =
    songs.filter { it.folder.isWithin(path) }

fun folderContents(songs: List<Song>, path: FolderPath): FolderContents {
    val (direct, nested) = songsUnder(songs, path).partition { it.folder.size == path.size }
    val folders = nested
        .groupingBy { it.folder[path.size] }
        .eachCount()
        .map { (name, count) -> Folder(path + name, count) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Folder::name))
    return FolderContents(path, folders, direct)
}

/** The folder itself, or its nearest parent that still has songs. */
fun nearestFolderWithSongs(songs: List<Song>, path: FolderPath): FolderPath {
    var folder = path
    while (folder.isNotEmpty() && songsUnder(songs, folder).isEmpty()) folder = folder.dropLast(1)
    return folder
}
