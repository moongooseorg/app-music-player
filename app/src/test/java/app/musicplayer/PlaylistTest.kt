package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistTest {

    private val numb = Song(1, "Numb", null, "numb.mp3", listOf("Music", "Normal", "Linkin Park"))
    private val chain = Song(2, "The Chain", null, "chain.mp3", listOf("Music", "Normal"))
    private val halo = Song(3, "Halo", null, "halo.mp3", listOf("Music", "Game"))
    private val library = listOf(halo, numb, chain)
    private val normal = listOf("Music", "Normal")
    private val empty = Playlist("id", "Mix")

    @Test
    fun startsEmpty() = assertEquals(emptyList<Song>(), songsIn(library, empty))

    @Test
    fun singleSongsCanBeAddedAndRemoved() {
        val playlist = empty.withSong(numb.path).withSong(halo.path)
        assertEquals(listOf(halo, numb), songsIn(library, playlist))
        assertEquals(listOf(numb), songsIn(library, playlist.withoutSong(halo.path)))
    }

    @Test
    fun linkedFoldersIncludeSubfoldersAndSongsCopiedInLater() {
        val playlist = empty.withFolder(normal)
        assertEquals(listOf(numb, chain), songsIn(library, playlist))

        val added = Song(4, "Faint", null, "faint.mp3", numb.folder)
        assertTrue(playlist.includes(added))
        assertFalse(playlist.includes(halo))
        assertEquals(empty, playlist.withoutFolder(normal))
    }

    @Test
    fun linkingAFolderReplacesWhatWasAddedFromInsideIt() {
        val playlist = empty.withSong(numb.path).withSong(halo.path)
            .withFolder(numb.folder)
            .withFolder(normal)
        assertEquals(setOf(normal), playlist.folders)
        assertEquals(setOf(halo.path), playlist.songs)
    }

    @Test
    fun theWholePhoneCanBeLinked() =
        assertEquals(library, songsIn(library, empty.withFolder(emptyList())))

    @Test
    fun aRenumberedSongStaysInThePlaylist() {
        val playlist = empty.withSong(numb.path)
        assertTrue(playlist.includes(numb.copy(id = 99)))
    }

    @Test
    fun sortsByNameIgnoringCase() {
        val names = listOf("rock", "Chill", "ambient").map { Playlist(it, it) }.sortedByName()
        assertEquals(listOf("ambient", "Chill", "rock"), names.map(Playlist::name))
    }
}
