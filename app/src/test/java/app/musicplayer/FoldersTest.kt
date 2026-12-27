package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class FoldersTest {

    private fun song(id: Long, vararg folder: String) =
        Song(id, "Song $id", null, "$id.mp3", folder.toList())

    private val songs = listOf(
        song(1, "Music", "normal", "Linkin Park"),
        song(2, "Music", "normal", "Linkin Park"),
        song(3, "Music", "Game"),
        song(4, "Music"),
        song(5, "Music 2"),
        song(6),
    )

    @Test
    fun listsFoldersByNameThenSongsDirectlyInside() {
        val contents = folderContents(songs, listOf("Music"))
        assertEquals(
            listOf(Folder(listOf("Music", "Game"), 1), Folder(listOf("Music", "normal"), 2)),
            contents.folders,
        )
        assertEquals(listOf(4L), contents.songs.map(Song::id))
    }

    @Test
    fun topOfStorageListsEveryTopFolder() {
        val contents = folderContents(songs, emptyList())
        assertEquals(listOf("Music", "Music 2"), contents.folders.map(Folder::name))
        assertEquals(listOf(6L), contents.songs.map(Song::id))
    }

    @Test
    fun songsUnderAFolderIncludeSubfoldersButNotSimilarNames() {
        assertEquals(listOf(1L, 2L, 3L, 4L), songsUnder(songs, listOf("Music")).map(Song::id))
        assertEquals(songs, songsUnder(songs, emptyList()))
    }

    @Test
    fun homeIsMusicUnlessItHasNoSongs() {
        assertEquals(listOf("Music"), homeFolder(songs))
        assertEquals(emptyList<String>(), homeFolder(listOf(song(1, "Download"))))
    }

    @Test
    fun aFolderThatLostItsSongsGivesWayToItsParent() {
        val path = listOf("Music", "normal", "Linkin Park")
        assertEquals(path, nearestFolderWithSongs(songs, path))
        assertEquals(listOf("Music"), nearestFolderWithSongs(songs.drop(2), path))
        assertEquals(emptyList<String>(), nearestFolderWithSongs(emptyList(), path))
    }
}
