package app.musicplayer

import android.Manifest
import android.content.ContentUris
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaFormat
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import app.musicplayer.effects.Reverb
import app.musicplayer.telemetry.Loudness
import app.musicplayer.telemetry.Overrides
import app.musicplayer.telemetry.SongMetrics
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.util.DataSource

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class MainActivityTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var phone: FakePhone
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        phone = FakePhone()
    }

    @After
    fun tearDown() {
        scenario.close()
        phone.service.destroy()
        idleMain()
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun launchWithSongs() {
        phone.grantAudioPermission()
        phone.mediaStore.add(1, "Breathe", "Pink Floyd")
        phone.mediaStore.add(2, "Hidden Track")
        phone.mediaStore.add(3, "The Chain", "Fleetwood Mac")
        launch()
        waitForText("The Chain")
        waitUntil("the service is connected") { phone.service.get().sessions.isNotEmpty() }
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun waitForText(text: String) = waitUntil("\"$text\" is shown") { count(text) > 0 }

    private fun waitForButton(label: String) = waitUntil("the $label button is shown") {
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
    }

    private fun press(label: String) = compose.onNodeWithContentDescription(label).performClick()

    private fun openSettings() {
        press("Menu")
        compose.onNodeWithText("Settings").performClick()
    }

    private fun answerPermissionRequest(result: Int) = scenario.onActivity { activity ->
        // The system prompt is itself an activity, so it is set aside before checking for others.
        shadowOf(activity).clearNextStartedActivities()
        val request = shadowOf(activity).lastRequestedPermission
        activity.onRequestPermissionsResult(
            request.requestCode,
            request.requestedPermissions,
            intArrayOf(result),
        )
    }

    private fun startedSettings(): String? {
        var action: String? = null
        scenario.onActivity { action = shadowOf(it).nextStartedActivity?.action }
        return action
    }

    @Test
    fun tiltingThePhoneKeepsTheAppUpright() {
        launch()
        scenario.onActivity {
            val info = it.packageManager.getActivityInfo(it.componentName, 0)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, info.screenOrientation)
        }
    }

    @Test
    fun askingForAccessShowsTheLibraryOnceGranted() {
        phone.mediaStore.add(1, "Breathe")
        launch()
        compose.onNodeWithText("Grant access").performClick()
        scenario.onActivity {
            assertEquals(
                listOf(Manifest.permission.READ_MEDIA_AUDIO),
                shadowOf(it).lastRequestedPermission.requestedPermissions.toList(),
            )
        }
        phone.grantAudioPermission()
        answerPermissionRequest(PackageManager.PERMISSION_GRANTED)
        waitForText("Breathe")
    }

    @Test
    fun refusingOnceKeepsThePromptOnScreen() {
        launch()
        shadowOf(phone.app.packageManager)
            .setShouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_AUDIO, true)
        compose.onNodeWithText("Grant access").performClick()
        answerPermissionRequest(PackageManager.PERMISSION_DENIED)
        compose.onNodeWithText("Grant access").assertIsDisplayed()
        assertNull(startedSettings())
    }

    @Test
    fun refusingForGoodOpensAppSettings() {
        launch()
        compose.onNodeWithText("Grant access").performClick()
        answerPermissionRequest(PackageManager.PERMISSION_DENIED)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedSettings())
    }

    @Test
    fun emptyPhoneSaysSo() {
        phone.grantAudioPermission()
        launch()
        waitForText("No songs were found on this phone.")
        compose.onNodeWithText("Nothing playing").assertIsDisplayed()
    }

    @Test
    fun songsCopiedWhileAwayAppearOnReturn() {
        launchWithSongs()
        scenario.moveToState(Lifecycle.State.CREATED)
        phone.mediaStore.add(4, "New Song")
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitForText("New Song")
    }

    @Test
    @Config(qualifiers = "+night")
    fun listShowsArtistsInDarkMode() {
        launchWithSongs()
        compose.onNodeWithText("Pink Floyd").assertIsDisplayed()
        compose.onNodeWithText("Unknown artist").assertIsDisplayed()
    }

    @Test
    fun searchNarrowsTheListAndCanBeCleared() {
        launchWithSongs()
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("floyd|fleet")
        waitUntil("the list narrows") { count("Hidden Track") == 0 }
        assertEquals(1, count("Breathe"))
        assertEquals(1, count("The Chain"))

        field.performImeAction()
        press("Clear search")
        waitForText("Hidden Track")
    }

    @Test
    fun searchWithoutMatchesSaysSo() {
        launchWithSongs()
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        waitForText("No songs match your search.")
    }

    @Test
    fun controlsDriveThePlayer() {
        launchWithSongs()
        compose.onNodeWithContentDescription("Shuffle").assertIsOn()
        press("Shuffle")
        waitUntil("shuffle is off") { !phone.player.shuffleModeEnabled }
        compose.onNodeWithContentDescription("Shuffle").assertIsOff()

        compose.onNodeWithText("Play 3").performClick()
        waitForButton("Pause")
        waitUntil("the song is playing") { phone.player.isPlaying }
        // Once in the list and once in the controls.
        assertEquals(2, count("Breathe"))

        press("Next song")
        waitUntil("the second song is current") { phone.player.currentMediaItemIndex == 1 }

        press("Previous song")
        waitUntil("the first song is current") { phone.player.currentMediaItemIndex == 0 }

        phone.player.seekTo(30_000)
        press("Previous song")
        waitUntil("the song restarts") { phone.player.currentPosition < 1_000 }
        assertEquals(0, phone.player.currentMediaItemIndex)

        press("Pause")
        waitForButton("Play")
        waitUntil("playback pauses") { !phone.player.playWhenReady }
    }

    @Test
    fun seekBarAdvancesAndMovesTheSong() {
        launchWithSongs()
        compose.onNodeWithText("Breathe").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying }
        waitForText("1:00")
        waitForText("0:01")

        compose.onNodeWithContentDescription("Song position").performTouchInput { click(center) }
        waitUntil("the song moves") { phone.player.currentPosition in 29_000..35_000 }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun effectsButtonSitsAboveTheRepeatButton() {
        launchWithSongs()
        val effects = compose.onNodeWithContentDescription("Equalizer and effects")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val repeat = compose.onNodeWithContentDescription("Repeat song").fetchSemanticsNode().boundsInRoot
        assertEquals(repeat.center.x, effects.center.x, 1f)
        assertTrue(effects.bottom <= repeat.top)
    }

    private fun slide(label: String, value: Float) =
        compose.onNodeWithContentDescription(label).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }

    @Test
    fun effectsAreOffUntilSwitchedOnAndReachThePlayer() {
        launchWithSongs()
        press("Equalizer and effects")
        waitForText("Changing the EQ can use more battery.")
        compose.onNodeWithText("Bass boost").assertIsNotEnabled()

        compose.onNodeWithText("Use equalizer and effects").performClick()
        compose.onNodeWithText("Bass boost").performClick()
        waitForText("+8 dB")
        assertEquals(0, count("Custom"))
        slide("Equalizer, 1 kHz, mids", 3.2f)
        waitForText("+3 dB")
        assertEquals(1, count("Custom"))

        slide("Speed and pitch, Speed", 0.8f)
        waitUntil("the song slows down") { phone.player.playbackParameters.speed == 0.8f }

        compose.onNodeWithText("Reset").performClick()
        waitUntil("the speed is normal") { phone.player.playbackParameters.speed == 1f }
        assertEquals(0, count("+8 dB"))
        assertTrue(phone.effects.settings.value.enabled)

        goBack()
        waitForText("Breathe")
    }

    @Test
    fun reverbRoomCanBeChosen() {
        launchWithSongs()
        press("Equalizer and effects")
        compose.onNodeWithText("Use equalizer and effects").performClick()
        compose.onNodeWithText("Hall").performScrollTo().assertIsSelected()

        compose.onNodeWithText("Cathedral").performScrollTo().performClick()
        compose.onNodeWithText("Cathedral").assertIsSelected()
        compose.onNodeWithText("Hall").assertIsNotSelected()
        val room = Reverb.controls.single { it.id == "reverb_room" }
        assertEquals(2f, phone.effects.settings.value[room])
    }

    private fun launchWithFolders() {
        phone.grantAudioPermission()
        phone.mediaStore.add(1, "Halo Theme", folder = "Music/Game/")
        phone.mediaStore.add(2, "Numb", folder = "Music/Normal/Linkin Park/")
        phone.mediaStore.add(3, "The Chain", folder = "Music/Normal/Fleetwood Mac/")
        phone.mediaStore.add(4, "Voice Memo", folder = "Download/")
        launch()
        waitForText("Normal")
        waitUntil("the service is connected") { phone.service.get().sessions.isNotEmpty() }
    }

    private fun goBack() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun drillsDownIntoFoldersAndBackOut() {
        launchWithFolders()
        compose.onNodeWithText("Game").assertIsDisplayed()
        compose.onNodeWithText("2 songs").assertIsDisplayed()
        compose.onNodeWithText("1 song").assertIsDisplayed()

        compose.onNodeWithText("Normal").performClick()
        waitForText("Linkin Park")
        compose.onNodeWithText("Linkin Park").performClick()
        waitForText("Numb")
        assertEquals(0, count("The Chain"))

        goBack()
        waitForText("Fleetwood Mac")
        goBack()
        waitForText("Game")
        goBack()
        scenario.onActivity { assertTrue(it.isFinishing) }
    }

    @Test
    fun tappingTheFolderPathJumpsBack() {
        launchWithFolders()
        compose.onNodeWithText("Normal").performClick()
        waitForText("Linkin Park")
        compose.onNodeWithText("Phone").performClick()
        waitForText("Download")
        compose.onNodeWithText("Music", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun playsAFolderFromItsRowAndFromInside() {
        launchWithFolders()
        press("Play Normal")
        waitUntil("the folder is playing") { phone.player.isPlaying }
        assertEquals(2, phone.player.mediaItemCount)

        compose.onNodeWithText("Game").performClick()
        waitForText("Halo Theme")
        compose.onNodeWithText("Play 1").performClick()
        waitUntil("the open folder is playing") { phone.player.currentMediaItem?.mediaId == "1" }
        assertEquals(1, phone.player.mediaItemCount)
    }

    @Test
    fun tappingTheCurrentSongCentersItInItsFolder() {
        repeat(40) {
            phone.mediaStore.add(10L + it, "Track ${10 + it}", "Artist", folder = "Music/Long/")
        }
        launchWithFolders()
        compose.onNode(hasSetTextAction()).performTextInput("track 30")
        waitForText("Track 30")
        // The search field reads "track 30", so only the result matches.
        compose.onNodeWithText("Track 30").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying && count("Track 30") == 2 }

        compose.onAllNodesWithText("Track 30")[1].performClick()
        waitUntil("the song's folder is open") { count("Track 29") == 1 && count("Track 31") == 1 }
        compose.waitForIdle()
        val (row, nowPlaying) = compose.onAllNodesWithText("Track 30").fetchSemanticsNodes()
            .map { it.boundsInRoot }.sortedBy { it.top }
        val pathBar = compose.onNodeWithText("Play 40").fetchSemanticsNode().boundsInRoot
        assertEquals((pathBar.bottom + nowPlaying.top) / 2, row.center.y, 20f)
    }

    private fun screenshot(): Bitmap {
        lateinit var picture: Bitmap
        compose.waitForIdle()
        scenario.onActivity {
            val view = it.window.decorView
            picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
        }
        return picture
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun songsNeverCoverThePathBar() {
        repeat(40) {
            phone.mediaStore.add(10L + it, "Track ${10 + it}", "Artist", folder = "Music/Long/")
        }
        launchWithFolders()
        compose.onNode(hasSetTextAction()).performTextInput("track 30")
        waitForText("Track 30")
        compose.onNodeWithText("Track 30").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying && count("Track 30") == 2 }
        press("Clear search")
        waitForText("Game")
        val button = compose.onNodeWithText("Play 43").fetchSemanticsNode().boundsInRoot
        // Just inside the bottom edge of the bar, clear of any text.
        val x = button.left.toInt() - 20
        val y = button.bottom.toInt() + 2
        val barColor = screenshot().getPixel(x, y)

        compose.onNodeWithText("Track 30").performClick()
        waitForText("Track 29")
        repeat(4) {
            assertEquals(barColor, screenshot().getPixel(x, y))
            compose.onAllNodes(isRoot())[0].performTouchInput {
                down(center)
                repeat(5) { moveBy(Offset(0f, -10f)) }
                up()
            }
        }
    }

    @Test
    fun searchCoversEveryFolderAndBackLeavesIt() {
        launchWithFolders()
        compose.onNodeWithText("Game").performClick()
        waitForText("Halo Theme")
        compose.onNode(hasSetTextAction()).performTextInput("numb")
        waitUntil("the match from another folder is listed") {
            count("Halo Theme") == 0 && count("Unknown artist") == 1
        }
        goBack()
        waitForText("Halo Theme")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun repeatButtonTogglesAndFitsOnASmallScreen() {
        launchWithSongs()
        val button = compose.onNodeWithContentDescription("Repeat song")
        button.assertIsDisplayed().assertIsOff().assertWidthIsAtLeast(40.dp)
        button.performClick()
        waitUntil("repeat is on") { phone.player.repeatMode == Player.REPEAT_MODE_ONE }
        button.assertIsOn()
        button.performClick()
        waitUntil("repeat is off") { phone.player.repeatMode == Player.REPEAT_MODE_OFF }
        button.assertIsOff()
    }

    @Test
    fun settingsGuideThroughScanningAndNormalizing() {
        // The fake phone can only decode these two songs.
        for (id in 1L..2L) addDecodableSong(id)
        launchWithSongs()
        waitForButton("Menu")
        openSettings()
        compose.onNodeWithText("Your songs can be scanned", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Enable Normalized Volume").assertIsOff().assertIsEnabled()

        compose.onNodeWithText("Throttle Scan Speed").assertIsOff().performClick().assertIsOn()

        waitForText("Process 3 songs")
        compose.onNodeWithText("Process 3 songs").performClick()
        waitForText("No new songs to process")
        assertEquals(0, compose.onAllNodesWithText("remaining", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("1 song could not be read. Debug info shows which one.").assertIsDisplayed()
        compose.onNodeWithText("Show debug info").performClick()
        waitForText("Music/3.mp3")
        compose.onNodeWithText("Hide debug info").performScrollTo().performClick()
        assertEquals(0, count("Music/3.mp3"))
        compose.onNodeWithText("No new songs to process").assertIsNotEnabled()
        compose.onNodeWithText("Enable Normalized Volume").performClick().assertIsOn()

        scenario.moveToState(Lifecycle.State.CREATED)
        addDecodableSong(4)
        phone.mediaStore.add(4, "New Song")
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitForText("Process 1 new song")
        compose.onNodeWithText("1 new song was added since songs were last processed. It has no metrics yet.")
            .assertIsDisplayed()
        press("Back")
        openSettings()
        waitForText("Process 1 new song")
        compose.onNodeWithText("Process 1 new song").performClick()
        waitForText("No new songs to process")
        press("Back")
        waitForButton("Menu")
    }

    private fun addDecodableSong(id: Long) {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        ShadowMediaExtractor.addTrack(
            DataSource.toDataSource(phone.app, uri, null),
            MediaFormat.createAudioFormat("audio/raw", 48_000, 2),
            ByteArray(48_000 * 4),
        )
    }

    @Test
    fun debugInfoShowsWhatHappensToTheCurrentSong() {
        launchWithSongs()
        waitForButton("Menu")
        openSettings()
        compose.onNodeWithText("Show debug info").performClick()
        waitForText("Nothing playing")
        press("Back")
        compose.onNodeWithText("Breathe").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying && count("Breathe") == 2 }
        openSettings()
        compose.onNodeWithText("Show debug info").performClick()
        waitUntil("the song is unprocessed") { count("Not processed yet") == 2 }
        compose.onNodeWithText("Music/1.mp3").assertIsDisplayed()

        val song = Song(1, "Breathe", null, "1.mp3")
        runBlocking { phone.metrics.save(song, SongMetrics(Loudness(level = -26f, peak = -1f), bpm = 128f)) }
        val other = Song(2, "Other", null, "2.mp3")
        runBlocking { phone.metrics.save(other, SongMetrics(Loudness(level = -6f, peak = 0f), bpm = null)) }
        phone.metrics.updateAverage()
        phone.metrics.setNormalize(true)
        phone.metrics.gain(1)
        waitForText("Processed")
        compose.onNodeWithText("-26.0 LUFS").assertIsDisplayed()
        compose.onNodeWithText("+10.0 dB").assertIsDisplayed()
        // Allowed, and applied.
        waitUntil("the change is applied") { count("+7.0 dB") == 2 }
        compose.onNodeWithText("Hide debug info").performScrollTo().performClick()
        assertEquals(0, count("Song loudness"))
    }

    @Test
    fun onlyThePlayingSongCanBeProcessed() {
        addDecodableSong(1)
        launchWithSongs()
        waitForButton("Menu")
        compose.onNodeWithText("Breathe").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying && count("Breathe") == 2 }
        openSettings()
        compose.onNodeWithText("Manually adjust playing song metrics").performScrollTo().performClick()
        waitForText("Process only this song")
        compose.onNodeWithText("Process only this song").performClick()
        waitForText("Process this song again")
        // The song is silent.
        assertEquals(1, count("Calculated: No clear BPM"))
        press("Back")
        waitForText("Process 2 songs")
    }

    @Test
    fun metricsOfThePlayingSongCanBeAdjustedWithoutProcessing() {
        launchWithSongs()
        waitForButton("Menu")
        openSettings()
        compose.onNodeWithText("Manually adjust playing song metrics").performScrollTo().assertIsNotEnabled()
        press("Back")
        compose.onNodeWithText("Breathe").performClick()
        waitUntil("the song is playing") { phone.player.isPlaying && count("Breathe") == 2 }
        openSettings()
        compose.onNodeWithText("Manually adjust playing song metrics").performScrollTo().performClick()
        waitForText("Breathe")
        assertEquals(2, count("Calculated: Not processed yet"))
        val reset = compose.onNodeWithText("Reset all to calculated values")
        reset.performScrollTo().assertIsNotEnabled()

        val warning = "Boosting the volume too high may cause distortion."
        val slider = compose.onNodeWithContentDescription("Volume adjustment")
        slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(-4f) }
        waitForText("-4.0 dB")
        assertEquals(0, count(warning))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        waitForText("+5.0 dB")
        compose.onNodeWithText(warning).assertExists()

        val bpm = compose.onNode(hasSetTextAction())
        bpm.performScrollTo().performTextInput("9")
        waitForText("Enter a BPM from 20 to 300")
        assertEquals(Overrides(change = 5f), phone.metrics.overridesOf(1))
        bpm.performTextReplacement("92,5")
        waitForText("92.5 BPM")
        assertEquals(Overrides(change = 5f, bpm = 92.5f), phone.metrics.overridesOf(1))

        compose.onNodeWithText("Reset BPM").performScrollTo().performClick()
        assertEquals(Overrides(change = 5f), phone.metrics.overridesOf(1))
        repeat(5) {
            SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 500)
            compose.onNodeWithText("Tap to the beat").performScrollTo().performClick()
        }
        waitUntil("the taps count") { phone.metrics.overridesOf(1)?.bpm != null }

        reset.performScrollTo().performClick()
        assertEquals(Overrides(), phone.metrics.overridesOf(1))
        reset.assertIsNotEnabled()
        press("Back")
        waitForText("Song Telemetry")
    }
}
