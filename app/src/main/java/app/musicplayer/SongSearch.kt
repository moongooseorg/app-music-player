package app.musicplayer

import java.util.regex.PatternSyntaxException

private val whitespace = Regex("\\s+")

/**
 * Case-insensitive regex search over title, artist and file name. A space matches any text, so
 * "some belong" finds "Somewhere I Belong". A query that is not a valid regex, such as a
 * half-typed "(live", has its words matched as plain text instead.
 */
fun searchSongs(songs: List<Song>, query: String): List<Song> {
    val words = query.trim().split(whitespace)
    if (words == listOf("")) return songs

    val regex = try {
        Regex(words.joinToString(".*"), RegexOption.IGNORE_CASE)
    } catch (_: PatternSyntaxException) {
        Regex(words.joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    }
    return songs.filter { song ->
        regex.containsMatchIn(song.title) ||
            song.artist?.let(regex::containsMatchIn) == true ||
            regex.containsMatchIn(song.fileName)
    }
}
