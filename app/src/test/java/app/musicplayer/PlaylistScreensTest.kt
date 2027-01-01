package app.musicplayer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import app.musicplayer.telemetry.Loudness
import app.musicplayer.telemetry.SongMetrics
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp")
class PlaylistScreensTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var phone: FakePhone
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        phone = FakePhone()
        phone.grantAudioPermission()
        phone.mediaStore.add(1, "Halo Theme", folder = "Music/Game/")
        phone.mediaStore.add(2, "Numb", "Linkin Park", folder = "Music/Normal/Linkin Park/")
        phone.mediaStore.add(3, "Faint", "Linkin Park", folder = "Music/Normal/Linkin Park/")
        phone.mediaStore.add(4, "The Chain", folder = "Music/Normal/")
        scenario = ActivityScenario.launch(MainActivity::class.java)
        see("Normal")
        waitUntil("the service is connected") { phone.service.get().sessions.isNotEmpty() }
    }

    @After
    fun tearDown() {
        scenario.close()
        phone.service.destroy()
        idleMain()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun see(text: String) = waitUntil("\"$text\" is shown") { count(text) > 0 }
    private fun gone(text: String) = waitUntil("\"$text\" is gone") { count(text) == 0 }
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun button(label: String) = compose.onNodeWithContentDescription(label)
    private fun press(label: String) = button(label).performClick()

    private fun openPlaylists() {
        press("Menu")
        tap("Manage playlists")
    }

    private fun goBack() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    private fun queuedIds() = (0 until phone.player.mediaItemCount)
        .map { phone.player.getMediaItemAt(it).mediaId.toLong() }.toSet()

    /** Leaves the new playlist open for editing. */
    private fun create(name: String) {
        tap("New playlist")
        compose.onNode(hasSetTextAction()).performTextInput(name)
        tap("Save")
        see("This playlist has no songs.")
    }

    @Test
    fun menuButtonIsAtTheTopLeft() {
        val bounds = button("Menu").getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue(bounds.right < screen.right / 4)
        assertTrue(bounds.bottom < screen.bottom / 4)
    }

    @Test
    fun playlistsAreListedAlphabeticallyAboveFoldersOnTheOpeningScreenOnly() {
        openPlaylists()
        see("You have no playlists yet.")
        create("rock")
        press("Back")
        create("Chill")
        press("Back")
        press("Back")

        see("rock")
        // The list must not stay scrolled to the folders, with the new playlists hidden above.
        val pathBarBottom = compose.onNodeWithText("Music").getUnclippedBoundsInRoot().bottom
        assertTrue(top("Chill") >= pathBarBottom)
        assertTrue(top("Chill") < top("rock"))
        assertTrue(top("rock") < top("Game"))

        tap("Normal")
        see("Linkin Park")
        assertEquals(0, count("Chill"))
    }

    @Test
    fun fillsAPlaylistWithAFolderAndASearchedSongThenPlaysIt() {
        openPlaylists()
        create("Mix")
        tap("Add music")
        see("Normal")
        tap("Normal")
        see("Linkin Park")
        press("Include Linkin Park")
        button("Include Linkin Park").assertIsOn()

        // Songs inside a linked folder are ticked, and cannot be unticked one by one.
        tap("Linkin Park")
        see("Numb")
        compose.onNodeWithText("Numb").assertIsOn().assertIsNotEnabled()

        compose.onNode(hasSetTextAction()).performTextInput("halo")
        see("Halo Theme")
        compose.onNodeWithText("Halo Theme").assertIsOff().performClick()
        compose.onNodeWithText("Halo Theme").assertIsOn()
        tap("Done")

        see("2 songs")
        compose.onNodeWithText("Linkin Park").assertIsDisplayed()
        compose.onNodeWithText("Halo Theme").assertIsDisplayed()
        press("Back")
        see("3 songs")
        press("Back")

        see("Game")
        press("Play Mix")
        waitUntil("the playlist plays") { phone.player.isPlaying }
        assertEquals(setOf(1L, 2L, 3L), queuedIds())

        tap("Mix")
        see("Numb")
        assertEquals(0, count("The Chain"))
        phone.player.clearMediaItems()
        tap("Play 3")
        waitUntil("the open playlist plays") { queuedIds() == setOf(1L, 2L, 3L) }
        goBack()
        see("Game")
    }

    @Test
    fun itemsCanBeRemovedFromAPlaylist() {
        openPlaylists()
        create("Mix")
        tap("Add music")
        press("Include Game")
        tap("Normal")
        see("The Chain")
        tap("The Chain")
        tap("Done")

        press("Remove Game")
        gone("Game")
        press("Remove The Chain")
        see("This playlist has no songs.")
    }

    @Test
    fun tickedItemsCanBeUntickedAgain() {
        openPlaylists()
        create("Mix")
        tap("Add music")
        press("Include Game")
        press("Include Game")
        button("Include Game").assertIsOff()
        // Linking everything greys out the folders below.
        tap("Add 4")
        compose.onNodeWithText("Added 4").assertIsEnabled()
        button("Include Game").assertIsOn().assertIsNotEnabled()
        tap("Normal")
        see("The Chain")
        compose.onNodeWithText("Added 3").assertIsNotEnabled()
        goBack()
        see("Game")
        tap("Added 4")
        compose.onNodeWithText("Add 4").assertIsEnabled()
        tap("Normal")
        see("The Chain")
        tap("The Chain")
        tap("The Chain")
        compose.onNodeWithText("The Chain").assertIsOff()
        tap("Done")
        see("This playlist has no songs.")
    }

    @Test
    fun backStepsOutOfThePickerOneLevelAtATime() {
        openPlaylists()
        create("Mix")
        tap("Add music")
        tap("Normal")
        see("Linkin Park")
        compose.onNode(hasSetTextAction()).performTextInput("zzz")
        see("No songs match your search.")
        goBack()
        see("Linkin Park")
        goBack()
        see("Game")
        goBack()
        see("Add music")
        goBack()
        see("New playlist")
        goBack()
        see("Nothing playing")
    }

    @Test
    fun namesMustBeFilledInAndUnique() {
        openPlaylists()
        create("Mix")
        press("Back")
        tap("New playlist")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput(" mix ")
        see("Another playlist already has this name.")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field.performImeAction()
        compose.onNodeWithText("Save").assertIsDisplayed()

        field.performTextReplacement("Other")
        compose.onNodeWithText("Save").assertIsEnabled()
        press("Back")
        gone("Save")
        assertEquals(0, count("Other"))
    }

    @Test
    fun aPlaylistCanBeRenamed() {
        openPlaylists()
        create("Mix")
        press("Back")
        press("Rename Mix")
        compose.onNode(hasSetTextAction()).performTextReplacement("Road trip")
        compose.onNode(hasSetTextAction()).performImeAction()
        see("Road trip")
        assertEquals(0, count("Mix"))

        press("Rename Road trip")
        goBack()
        gone("Rename playlist")
        compose.onNodeWithText("Road trip").assertIsDisplayed()
    }

    @Test
    fun deletingAsksFirst() {
        openPlaylists()
        create("Mix")
        press("Back")
        press("Delete Mix")
        tap("Cancel")
        gone("Delete Mix?")
        compose.onNodeWithText("Mix").assertIsDisplayed()

        press("Delete Mix")
        tap("Delete")
        see("You have no playlists yet.")
        press("Back")
        see("Game")
        assertEquals(0, count("Mix"))
    }

    @Test
    fun aSongWhoseFileIsGoneIsMarkedAndCanBeRemoved() {
        scenario.onActivity { activity ->
            val viewModel = ViewModelProvider(activity)[PlayerViewModel::class.java]
            val id = viewModel.createPlaylist("Mix")!!
            viewModel.changePlaylist(id) { it.withSong("Music/deleted.mp3") }
        }
        openPlaylists()
        see("New playlist")
        tap("Mix")
        see("deleted.mp3")
        compose.onNodeWithText("File not found").assertIsDisplayed()
        press("Remove deleted.mp3")
        see("This playlist has no songs.")
    }

    @Test
    fun musicCanBeFilteredByBpmAndFolderWhileAddingIt() {
        waitUntil("the songs are identified") { (1L..4L).all { phone.metrics.overridesOf(it) != null } }
        val numb = Song(2, "Numb", "Linkin Park", "2.mp3")
        runBlocking { phone.metrics.save(numb, SongMetrics(Loudness(-10f, 0f), bpm = 110.4f)) }
        phone.metrics.override(1) { it.copy(bpm = 110f) }
        phone.metrics.override(4) { it.copy(bpm = 150f) }
        openPlaylists()
        create("Running")
        tap("Add music")
        see("Add 4")
        tap("Filter by BPM")
        compose.onNodeWithText("Lowest BPM").performTextInput("120")
        compose.onNodeWithText("Highest BPM").performTextInput("110")
        see("The lowest BPM must not be above the highest.")
        see("Add 4")

        compose.onNodeWithText("Lowest BPM").performTextReplacement("100")
        see("1 of 3 songs match")
        see("1 song here has no BPM yet.")
        see("Add 2")
        // Ticks only the matching song, and links nothing.
        press("Include Game")
        see("Add 1")
        press("Include Game")
        see("Add 2")

        tap("Normal")
        see("1 of 2 songs match")
        tap("Linkin Park")
        // The value the app calculated is rounded.
        see("110.4 BPM")
        assertEquals(0, count("Faint"))
        tap("Add 1")
        see("Added 1")

        // The search looks everywhere, but follows the filter as well.
        compose.onNodeWithText("Search song, artist or file name").performTextInput("a")
        see("Halo Theme")
        assertEquals(0, count("Faint"))
        press("Clear search")

        // Without the filter, everything is listed again.
        tap("Filter by BPM")
        see("Faint")
        tap("Done")
        see("Numb")
        assertEquals(0, count("Halo Theme"))
        press("Back")
        see("1 song")
    }

    @Test
    fun anEmptyPlaylistSaysSoWhenOpened() {
        openPlaylists()
        create("Mix")
        press("Back")
        press("Back")
        see("Mix")
        tap("Mix")
        see("This playlist has no songs.")
        compose.onNodeWithText("Play 0").assertIsNotEnabled()
    }
}
