package app.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class SongSearchTest {

    private val songs = listOf(
        Song(1, "The Chain", "Fleetwood Mac", "01 - chain.mp3"),
        Song(2, "Breathe (Live)", "Pink Floyd", "breathe_live.flac"),
        Song(3, "Untitled", null, "road-trip.mp3"),
        Song(4, "Somewhere I Belong", "Linkin Park", "04.mp3"),
    )

    private fun ids(query: String) = searchSongs(songs, query).map(Song::id)

    @Test fun blankQueryReturnsEverything() = assertEquals(listOf(1L, 2L, 3L, 4L), ids("  "))

    @Test fun matchesTitleIgnoringCase() = assertEquals(listOf(1L), ids("the ch"))

    @Test fun matchesArtist() = assertEquals(listOf(2L), ids("floyd"))

    @Test fun matchesFileName() = assertEquals(listOf(3L), ids("road-trip"))

    @Test fun supportsAlternation() = assertEquals(listOf(1L, 2L), ids("fleetwood|pink"))

    @Test fun supportsAnchorsAndWildcards() = assertEquals(listOf(2L), ids("^b.*live"))

    @Test fun invalidRegexIsMatchedLiterally() = assertEquals(listOf(2L), ids("(live"))

    @Test fun partialWordsMatchAcrossTheTextBetweenThem() = assertEquals(listOf(4L), ids("some belong"))

    @Test fun repeatedSpacesActAsOne() = assertEquals(listOf(4L), ids(" some   belong "))

    @Test fun everyWordMustMatch() = assertEquals(emptyList<Long>(), ids("some chain"))

    @Test fun alternativesMayContainSpaces() = assertEquals(listOf(1L, 4L), ids("the ch|some bel"))

    @Test fun invalidRegexStillMatchesPartialWords() = assertEquals(listOf(2L), ids("brea (li"))
}
