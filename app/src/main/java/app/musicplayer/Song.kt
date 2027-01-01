package app.musicplayer

data class Song(
    val id: Long,
    val title: String,
    val artist: String?,
    val fileName: String,
    val folder: FolderPath = emptyList(),
    /** In bytes. */
    val size: Long = 0,
    /** When the file last changed, in seconds since 1970. */
    val modified: Long = 0,
) {
    /** Where the file is, such as Music/Normal/Linkin Park/Numb.mp3. */
    val path: String get() = (folder + fileName).joinToString("/")
}
