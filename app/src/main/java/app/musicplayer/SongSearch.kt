package app.musicplayer

import java.util.regex.PatternSyntaxException

/**
 * Case-insensitive regex search over title, artist and file name. A query that is not a valid
 * regex, such as a half-typed "(live", is matched as plain text instead.
 */
fun searchSongs(songs: List<Song>, query: String): List<Song> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return songs

    val regex = try {
        Regex(trimmed, RegexOption.IGNORE_CASE)
    } catch (_: PatternSyntaxException) {
        Regex(Regex.escape(trimmed), RegexOption.IGNORE_CASE)
    }
    return songs.filter { song ->
        regex.containsMatchIn(song.title) ||
            song.artist?.let(regex::containsMatchIn) == true ||
            regex.containsMatchIn(song.fileName)
    }
}
