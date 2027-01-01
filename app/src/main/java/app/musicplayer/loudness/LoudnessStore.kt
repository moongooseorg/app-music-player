package app.musicplayer.loudness

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import android.provider.MediaStore.Audio.Media
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import app.musicplayer.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers how loud each song is, and shares it between the settings and the playback service.
 * Songs are told apart by a fingerprint of their content, so moving or renaming files is harmless.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoudnessStore internal constructor(private val context: Context) {

    /** The fingerprint of a file, which holds for as long as its size and date stay the same. */
    private data class KnownFile(val size: Long, val modified: Long, val fingerprint: String)

    /** [loudness] is null when the song could not be read. */
    private data class Measurement(val loudness: Loudness?)

    private val preferences = context.getSharedPreferences("loudness", Context.MODE_PRIVATE)
    private val database = Database(context)
    private val queue = Dispatchers.IO.limitedParallelism(1)

    private val files = ConcurrentHashMap<Long, KnownFile>()
    private val measurements = ConcurrentHashMap<String, Measurement>()

    private val _normalize = MutableStateFlow(preferences.getBoolean(NORMALIZE, false))
    val normalize: StateFlow<Boolean> = _normalize.asStateFlow()

    private val _throttle = MutableStateFlow(preferences.getBoolean(THROTTLE, false))

    /** Whether to scan only one song at a time, which keeps the phone cooler. */
    val throttle: StateFlow<Boolean> = _throttle.asStateFlow()

    /** Whether a scan was started and has not finished yet, even if the app was closed since. */
    var scanning: Boolean
        get() = preferences.getBoolean(SCANNING, false)
        set(value) = preferences.edit { putBoolean(SCANNING, value) }

    /** Whether there was ever a time when no songs were left to scan. */
    var scannedBefore: Boolean
        get() = preferences.getBoolean(SCANNED_BEFORE, false)
        set(value) = preferences.edit { putBoolean(SCANNED_BEFORE, value) }

    init {
        // Everything else in the queue waits for this.
        CoroutineScope(SupervisorJob() + queue).launch { load() }
    }

    fun setNormalize(on: Boolean) {
        _normalize.value = on
        preferences.edit { putBoolean(NORMALIZE, on) }
    }

    fun setThrottle(on: Boolean) {
        _throttle.value = on
        preferences.edit { putBoolean(THROTTLE, on) }
    }

    /** What to multiply the song by, which is 1 while its loudness is unknown. */
    fun gain(songId: Long?): Float {
        val loudness = if (_normalize.value) songId?.let(::loudnessOf) else null
        return (loudness?.gain ?: 1f).also { applied = Applied(songId, loudness?.change ?: 0f) }
    }

    /** The latest answer of [gain], which is what the player really did, in decibels. */
    data class Applied(val songId: Long?, val change: Float)

    @Volatile var applied: Applied? = null
        private set

    fun loudnessOf(songId: Long): Loudness? = measurementOf(songId)?.loudness

    private fun measurementOf(songId: Long) = files[songId]?.let { measurements[it.fingerprint] }

    fun isProcessed(song: Song) = measurementOf(song.id) != null

    fun isMeasured(song: Song) = loudnessOf(song.id) != null

    /** Whether the song was tried, or could not even be opened. */
    fun isUnreadable(song: Song) =
        files[song.id] == null || measurementOf(song.id)?.let { it.loudness == null } == true

    /** Takes the fingerprints of files that are new or have changed. */
    suspend fun identify(songs: List<Song>) = withContext(queue) {
        val unknown = songs.filter { song ->
            files[song.id]?.let { it.size == song.size && it.modified == song.modified } != true
        }
        unknown.chunked(100).forEach { part ->
            val found = part.mapNotNull { song ->
                ensureActive()
                val fingerprint = fingerprint(song)
                if (fingerprint == null) files.remove(song.id)
                fingerprint?.let { song.id to KnownFile(song.size, song.modified, it) }
            }
            database.write {
                found.forEach { (id, file) ->
                    val row = ContentValues().apply {
                        put("id", id)
                        put("size", file.size)
                        put("modified", file.modified)
                        put("fingerprint", file.fingerprint)
                    }
                    insertWithOnConflict("files", null, row, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            files += found
        }
    }

    /** [loudness] is null when the song cannot be read, so that it is not tried again. */
    suspend fun save(song: Song, loudness: Loudness?) = withContext(queue) {
        val fingerprint = files[song.id]?.fingerprint ?: return@withContext
        val row = ContentValues().apply {
            put("fingerprint", fingerprint)
            put("level", loudness?.level)
            put("peak", loudness?.peak)
        }
        database.write { insertWithOnConflict("songs", null, row, SQLiteDatabase.CONFLICT_REPLACE) }
        measurements[fingerprint] = Measurement(loudness)
    }

    /**
     * The size of the file, its start, which holds the title, and a part of the sound from the
     * middle. That is enough to tell songs apart, without reading whole files.
     */
    private fun fingerprint(song: Song): String? = try {
        val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, song.id)
        context.contentResolver.openFileDescriptor(uri, "r")?.let(::AutoCloseInputStream)?.use {
            val channel = it.channel
            val size = channel.size()
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(size).array())
            digest.update(channel.part(0))
            digest.update(channel.part(size / 2))
            digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun FileChannel.part(start: Long): ByteBuffer {
        val buffer = ByteBuffer.allocate(PART_SIZE)
        while (buffer.hasRemaining()) {
            if (read(buffer, start + buffer.position()) < 0) break
        }
        return buffer.flip() as ByteBuffer
    }

    private fun load() {
        database.readableDatabase.run {
            rawQuery("SELECT id, size, modified, fingerprint FROM files", null).use {
                while (it.moveToNext()) {
                    files[it.getLong(0)] = KnownFile(it.getLong(1), it.getLong(2), it.getString(3))
                }
            }
            rawQuery("SELECT fingerprint, level, peak FROM songs", null).use {
                while (it.moveToNext()) {
                    val loudness = if (it.isNull(1)) null else Loudness(it.getFloat(1), it.getFloat(2))
                    measurements[it.getString(0)] = Measurement(loudness)
                }
            }
        }
    }

    @VisibleForTesting
    suspend fun forgetEverything() {
        setNormalize(false)
        setThrottle(false)
        scanning = false
        scannedBefore = false
        withContext(queue) {
            database.write {
                delete("files", null, null)
                delete("songs", null, null)
            }
            files.clear()
            measurements.clear()
        }
    }

    private class Database(context: Context) : SQLiteOpenHelper(context, "loudness.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE files (id INTEGER PRIMARY KEY, size INTEGER NOT NULL, " +
                    "modified INTEGER NOT NULL, fingerprint TEXT NOT NULL)",
            )
            db.execSQL("CREATE TABLE songs (fingerprint TEXT PRIMARY KEY, level REAL, peak REAL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

        fun write(change: SQLiteDatabase.() -> Unit) = writableDatabase.run {
            beginTransaction()
            try {
                change()
                setTransactionSuccessful()
            } finally {
                endTransaction()
            }
        }
    }

    companion object {
        private const val NORMALIZE = "normalize"
        private const val THROTTLE = "throttle"
        private const val SCANNING = "scanning"
        private const val SCANNED_BEFORE = "scanned_before"
        private const val PART_SIZE = 64 * 1024
        private var shared: LoudnessStore? = null

        @Synchronized
        fun get(context: Context): LoudnessStore =
            shared ?: LoudnessStore(context.applicationContext).also { shared = it }
    }
}
