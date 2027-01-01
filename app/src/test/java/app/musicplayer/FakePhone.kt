package app.musicplayer

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.media3.common.Player
import androidx.media3.session.MediaSessionService
import app.musicplayer.effects.EffectSettings
import app.musicplayer.effects.EffectStore
import app.musicplayer.loudness.LoudnessStore
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Stands in for the phone's media store, running queries on a real SQLite database. */
class FakeMediaStore : ContentProvider() {

    private val database = SQLiteDatabase.create(null).apply {
        execSQL(
            "CREATE TABLE audio (${Media._ID} INTEGER, ${Media.TITLE} TEXT, " +
                "${Media.ARTIST} TEXT, ${Media.DISPLAY_NAME} TEXT, ${Media.IS_MUSIC} INTEGER, " +
                "${Media.RELATIVE_PATH} TEXT, ${Media.SIZE} INTEGER, ${Media.DATE_MODIFIED} INTEGER)",
        )
    }
    private val unplayable = mutableSetOf<Long>()
    private val audio = mutableMapOf<Long, File>()

    /** Makes queries return no cursor, as Android does when the media store is unavailable. */
    var unavailable = false

    fun add(
        id: Long,
        title: String?,
        artist: String? = null,
        fileName: String? = "$id.mp3",
        isMusic: Boolean = true,
        playable: Boolean = true,
        folder: String? = "Music/",
        modified: Long = 0,
    ) {
        database.insertOrThrow(
            "audio",
            null,
            ContentValues().apply {
                put(Media._ID, id)
                put(Media.TITLE, title)
                put(Media.ARTIST, artist)
                put(Media.DISPLAY_NAME, fileName)
                put(Media.IS_MUSIC, if (isMusic) 1 else 0)
                put(Media.RELATIVE_PATH, folder)
                put(Media.DATE_MODIFIED, modified)
            },
        )
        if (!playable) unplayable += id
    }

    /** Android may give a file another id when it is moved. */
    fun move(id: Long, newId: Long, folder: String) {
        val changes = ContentValues().apply {
            put(Media._ID, newId)
            put(Media.RELATIVE_PATH, folder)
        }
        database.update("audio", changes, "${Media._ID} = $id", null)
        audio.remove(id)?.let { audio[newId] = it }
    }

    /** Every song has its own content, which starts with its id. */
    private fun audioOf(id: Long) = audio.getOrPut(id) {
        File.createTempFile("silence", ".wav").apply {
            deleteOnExit()
            writeBytes(silence().also { ByteBuffer.wrap(it).putLong(44, id) })
        }
    }

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = if (unavailable) {
        null
    } else {
        database.query("audio", projection, selection, selectionArgs, null, null, sortOrder)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = ContentUris.parseId(uri)
        if (id in unplayable) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(audioOf(id), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "audio/x-wav"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, args: Array<out String>?) = 0

    /**
     * One minute of 8 kHz mono silence. It is A-law because Robolectric cannot decode that, which
     * makes playback follow the clock. Its fake speaker would take in a whole PCM song at once.
     */
    private fun silence(): ByteArray {
        val size = 8_000 * 60
        return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(WAVE_FORMAT_ALAW).putShort(1).putInt(8_000).putInt(8_000).putShort(1).putShort(8)
            put("data".toByteArray()).putInt(size)
            while (hasRemaining()) put(0xD5.toByte())
        }.array()
    }

    private companion object {
        const val WAVE_FORMAT_ALAW: Short = 6
    }
}

/** The app's surroundings: a media store, and the playback service ready to be bound. */
class FakePhone {
    val app: Application = RuntimeEnvironment.getApplication()
    val mediaStore: FakeMediaStore =
        Robolectric.buildContentProvider(FakeMediaStore::class.java).create(MediaStore.AUTHORITY).get()

    /** Outlives each test, as it lasts for as long as the process does. */
    val effects: EffectStore = EffectStore.get(app).apply { change { EffectSettings() } }
    val history: ListeningHistory =
        ListeningHistory.get(app).apply { change { ListeningSessions() } }
    val loudness: LoudnessStore =
        LoudnessStore.get(app).apply { runBlocking { forgetEverything() } }
    val service: ServiceController<PlaybackService> =
        Robolectric.buildService(PlaybackService::class.java).create()

    /** The player inside the service, available once something has connected to it. */
    val player: Player get() = service.get().sessions.single().player

    /** What the player was doing, for the message of a wait that timed out. */
    private fun describe(): String = service.get().sessions.firstOrNull()?.player?.run {
        "Player: item $currentMediaItemIndex of $mediaItemCount (id ${currentMediaItem?.mediaId}), " +
            "position $currentPosition, state $playbackState, playWhenReady $playWhenReady, " +
            "suppression $playbackSuppressionReason, shuffle $shuffleModeEnabled, error $playerError"
    } ?: "No player."

    init {
        describePlayer = ::describe
        forgetPlaylists(app)
        val component = ComponentName(app, PlaybackService::class.java)
        val bind = Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component)
        shadowOf(app).setComponentNameAndServiceForBindService(component, service.get().onBind(bind))
    }

    fun grantAudioPermission() =
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
}

private var describePlayer: () -> String = { "" }

private val usedFolders = mutableSetOf<File>()

/**
 * Android keeps the first application object it sees for as long as the process runs, so activities
 * in later tests still use the files of the first one. Clearing every folder used so far gives each
 * test a clean start.
 */
private fun forgetPlaylists(app: Application) {
    // Loading waits for any save still under way.
    runBlocking { PlaylistStore(app).load() }
    usedFolders += app.filesDir
    usedFolders.forEach { folder -> folder.listFiles()?.forEach(File::delete) }
}

fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

/**
 * Waits for work that hops between the main thread and background threads. Robolectric's clock
 * stands still by itself, so it is moved along here for ExoPlayer, which runs on timers.
 */
fun waitUntil(what: String, condition: () -> Boolean) {
    val deadline = System.nanoTime() + 10_000_000_000
    while (true) {
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 20)
        idleMain()
        if (condition()) return
        if (System.nanoTime() > deadline) {
            throw AssertionError("Timed out waiting until $what. ${describePlayer()}")
        }
        Thread.sleep(5)
    }
}
