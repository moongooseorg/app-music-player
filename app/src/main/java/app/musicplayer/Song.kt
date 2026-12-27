package app.musicplayer

data class Song(
    val id: Long,
    val title: String,
    val artist: String?,
    val fileName: String,
    val folder: FolderPath = emptyList(),
)
