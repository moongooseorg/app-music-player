package app.musicplayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class SeekBarTest {

    @get:Rule
    val compose = createComposeRule()

    private var progress by mutableStateOf(Progress(65_000, 200_000))
    private val seeks = mutableListOf<Long>()

    private fun show() = compose.setContent { SeekBar(progress, seeks::add) }

    private val bar get() = compose.onNodeWithContentDescription("Song position")

    @Test
    fun showsElapsedAndTotalTime() {
        show()
        compose.onNodeWithText("1:05").assertIsDisplayed()
        compose.onNodeWithText("3:20").assertIsDisplayed()
    }

    @Test
    fun followsPlayback() {
        show()
        progress = Progress(66_000, 200_000)
        compose.onNodeWithText("1:06").assertIsDisplayed()
    }

    @Test
    fun tappingSeeksToThatPoint() {
        show()
        bar.performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1, seeks.size)
            assertTrue("Sought to ${seeks[0]}", seeks[0] in 98_000..102_000)
        }
    }

    @Test
    fun draggingPreviewsTheTimeAndSeeksOnRelease() {
        show()
        bar.performTouchInput {
            down(center)
            moveTo(centerRight)
        }
        // Playback carries on meanwhile, and must not pull the handle back.
        progress = Progress(67_000, 200_000)
        compose.onNodeWithText("1:07").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Long>(), seeks) }

        bar.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(200_000L), seeks) }
        compose.onNodeWithText("1:07").assertIsDisplayed()
    }

    @Test
    fun cannotSeekWhenNothingIsLoaded() {
        progress = Progress()
        show()
        bar.assertIsNotEnabled()
        bar.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(emptyList<Long>(), seeks) }
    }

    @Test
    fun formatsTimes() {
        assertEquals("0:00", formatTime(0))
        assertEquals("0:09", formatTime(9_999))
        assertEquals("59:59", formatTime(3_599_000))
        assertEquals("1:02:07", formatTime(3_727_000))
    }
}
