package app.musicplayer.telemetry

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.ParcelFileDescriptor.AutoCloseInputStream
import android.provider.MediaStore.Audio.Media
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import app.musicplayer.Song
import app.musicplayer.effects.decibelsToGain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the metrics of each song, and what the user overrides, and shares them between the settings and the playback service.
 * Songs are told apart by a fingerprint of their content, so moving or renaming files is harmless.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MetricsStore internal constructor(private val context: Context) {

    /** The fingerprint of a file, which holds for as long as its size and date stay the same. */
    private data class KnownFile(val size: Long, val modified: Long, val fingerprint: String)

    /** [metrics] is null when the song could not be read. */
    private data class Measurement(val metrics: SongMetrics?, val processing: Int)

    private val preferences = context.getSharedPreferences("loudness", Context.MODE_PRIVATE)
    private val database = Database(context) {
        // Everything has to be processed again, so there are no songs yet that count as new.
        scannedBefore = false
    }
    private val queue = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + queue)

    private val files = ConcurrentHashMap<Long, KnownFile>()
    private val measurements = ConcurrentHashMap<String, Measurement>()
    private val overrides = ConcurrentHashMap<String, Overrides>()

    private val _revision = MutableStateFlow(0)

    /** Goes up whenever the metrics or overrides of any song change. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _normalize = MutableStateFlow(preferences.getBoolean(NORMALIZE, false))
    val normalize: StateFlow<Boolean> = _normalize.asStateFlow()

    private val _throttle = MutableStateFlow(preferences.getBoolean(THROTTLE, false))

    /** Whether to scan only one song at a time, which keeps the phone cooler. */
    val throttle: StateFlow<Boolean> = _throttle.asStateFlow()

    private val _average = MutableStateFlow<Float?>(null)

    /** The average loudness of all measured songs, which each song is brought to. */
    val average: StateFlow<Float?> = _average.asStateFlow()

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
        scope.launch { load() }
    }

    fun setNormalize(on: Boolean) {
        _normalize.value = on
        preferences.edit { putBoolean(NORMALIZE, on) }
    }

    fun setThrottle(on: Boolean) {
        _throttle.value = on
        preferences.edit { putBoolean(THROTTLE, on) }
    }

    /** What to multiply the song by, which is 1 while nothing is known about its volume. */
    fun gain(songId: Long?): Float {
        val change = if (_normalize.value && songId != null) {
            overridesOf(songId)?.change ?: changeOf(songId) ?: 0f
        } else {
            0f
        }
        applied = Applied(songId, change)
        return decibelsToGain(change)
    }

    /** The latest answer of [gain], which is what the player really did, in decibels. */
    data class Applied(val songId: Long?, val change: Float)

    @Volatile var applied: Applied? = null
        private set

    fun metricsOf(songId: Long): SongMetrics? = measurementOf(songId)?.metrics

    /** The calculated change of the volume in decibels, which is null while it is unknown. */
    fun changeOf(songId: Long): Float? =
        average.value?.let { metricsOf(songId)?.loudness?.change(it) }

    /**
     * To be called once songs have been measured, rather than after each one, as that would keep
     * changing the volume of the song that is playing.
     */
    fun updateAverage() {
        val levels = measurements.values.mapNotNull { it.metrics?.loudness }
            .filter { it != Loudness.SILENT }
            .map { it.level.toDouble() }
        _average.value = if (levels.isEmpty()) null else levels.average().toFloat()
        _revision.update { it + 1 }
    }

    /** Null when the song cannot be overridden, as its file was not identified. */
    fun overridesOf(songId: Long): Overrides? =
        files[songId]?.let { overrides[it.fingerprint] ?: Overrides() }

    /** What the user says it is, or else what was calculated. */
    fun bpmOf(songId: Long): Float? = overridesOf(songId)?.bpm ?: metricsOf(songId)?.bpm

    /** Never touches the metrics, so that the user can always return to those. */
    fun override(songId: Long, change: (Overrides) -> Overrides) {
        val fingerprint = files[songId]?.fingerprint ?: return
        val changed = change(overrides[fingerprint] ?: Overrides())
        if (changed == Overrides()) overrides.remove(fingerprint) else overrides[fingerprint] = changed
        _revision.update { it + 1 }
        scope.launch {
            database.write {
                delete("overrides", "fingerprint = ?", arrayOf(fingerprint))
                if (changed != Overrides()) {
                    val row = ContentValues().apply {
                        put("fingerprint", fingerprint)
                        put("change", changed.change)
                        put("bpm", changed.bpm)
                    }
                    insertOrThrow("overrides", null, row)
                }
            }
        }
    }

    private fun measurementOf(songId: Long) = files[songId]?.let { measurements[it.fingerprint] }

    /** Whether everything the app can find out about the song is known. */
    fun isProcessed(song: Song) = measurementOf(song.id)?.let { it.processing >= PROCESSING } == true

    /** Whether the song was tried, or could not even be opened. */
    fun isUnreadable(song: Song) =
        files[song.id] == null || measurementOf(song.id)?.let { it.metrics == null } == true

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
            _revision.update { it + 1 }
        }
    }

    /** [metrics] is null when the song cannot be read, so that it is not tried again. */
    suspend fun save(song: Song, metrics: SongMetrics?) = withContext(queue) {
        val fingerprint = files[song.id]?.fingerprint ?: return@withContext
        val row = ContentValues().apply {
            put("fingerprint", fingerprint)
            put("level", metrics?.loudness?.level)
            put("peak", metrics?.loudness?.peak)
            put("bpm", metrics?.bpm)
            put("processing", PROCESSING)
        }
        database.write { insertWithOnConflict("songs", null, row, SQLiteDatabase.CONFLICT_REPLACE) }
        measurements[fingerprint] = Measurement(metrics, PROCESSING)
        _revision.update { it + 1 }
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
            rawQuery("SELECT fingerprint, change, bpm FROM overrides", null).use {
                while (it.moveToNext()) {
                    overrides[it.getString(0)] = Overrides(it.floatOrNull(1), it.floatOrNull(2))
                }
            }
            rawQuery("SELECT id, size, modified, fingerprint FROM files", null).use {
                while (it.moveToNext()) {
                    files[it.getLong(0)] = KnownFile(it.getLong(1), it.getLong(2), it.getString(3))
                }
            }
            rawQuery("SELECT fingerprint, level, peak, bpm, processing FROM songs", null).use {
                while (it.moveToNext()) {
                    val metrics = if (it.isNull(1)) {
                        null
                    } else {
                        SongMetrics(Loudness(it.getFloat(1), it.getFloat(2)), it.floatOrNull(3))
                    }
                    measurements[it.getString(0)] = Measurement(metrics, it.getInt(4))
                }
            }
        }
        updateAverage()
    }

    private fun Cursor.floatOrNull(column: Int) = if (isNull(column)) null else getFloat(column)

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
                delete("overrides", null, null)
            }
            files.clear()
            measurements.clear()
            overrides.clear()
            updateAverage()
        }
    }

    /** The name is from when there was only the loudness. */
    private class Database(context: Context, private val onNewProcessing: () -> Unit) :
        SQLiteOpenHelper(context, "loudness.db", null, 2) {

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE files (id INTEGER PRIMARY KEY, size INTEGER NOT NULL, " +
                    "modified INTEGER NOT NULL, fingerprint TEXT NOT NULL)",
            )
            db.execSQL("CREATE TABLE songs (fingerprint TEXT PRIMARY KEY, level REAL, peak REAL)")
            addBpmAndOverrides(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            addBpmAndOverrides(db)
            onNewProcessing()
        }

        private fun addBpmAndOverrides(db: SQLiteDatabase) {
            db.execSQL("ALTER TABLE songs ADD COLUMN bpm REAL")
            db.execSQL("ALTER TABLE songs ADD COLUMN processing INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE TABLE overrides (fingerprint TEXT PRIMARY KEY, change REAL, bpm REAL)")
        }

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
        /** What songs are processed for: 1 was the loudness only, and 2 added the BPM. */
        private const val PROCESSING = 2

        private const val NORMALIZE = "normalize"
        private const val THROTTLE = "throttle"
        private const val SCANNING = "scanning"
        private const val SCANNED_BEFORE = "scanned_before"
        private const val PART_SIZE = 64 * 1024
        private var shared: MetricsStore? = null

        @Synchronized
        fun get(context: Context): MetricsStore =
            shared ?: MetricsStore(context.applicationContext).also { shared = it }
    }
}
