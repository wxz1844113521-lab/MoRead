package com.mozhi.reader.feature.reader.stage

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "mdpi")
class StageGesturesTest {
    @get:Rule val compose = createComposeRule()
    private val events = mutableListOf<String>()
    private val position = mutableIntStateOf(3)

    private fun mount() {
        compose.setContent {
            // 故意捕获本次重组的位置，验证手势不会一直调用首次挂载的回调。
            val current = position.intValue
            Box(
                Modifier.size(300.dp, 400.dp).testTag("stage").stageGestures(
                    onAdvance = { events += "next"; position.intValue = current + 1 },
                    onPrevious = { events += "previous"; position.intValue = current - 1 },
                    onSwipeUp = { events += "up" },
                    onExit = { events += "exit" },
                    onSkipping = { events += "skip:$it" }
                )
            ) {
                Box(Modifier.align(Alignment.TopEnd).size(60.dp).testTag("button").clickable { events += "button" })
            }
        }
    }

    @Test fun rightSwipeReturnsExactlyOnceAndDoesNotAlsoAdvance() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(50f, 200f), Offset(260f, 215f), durationMillis = 180)
        }
        compose.runOnIdle {
            assertEquals(listOf("previous"), events)
            assertEquals(2, position.intValue)
        }
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(50f, 200f), Offset(260f, 200f), durationMillis = 180)
        }
        compose.runOnIdle { assertEquals(1, position.intValue) }
    }

    @Test fun tapStillAdvancesAndUsesTheLatestCallbackAfterReturning() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(50f, 200f), Offset(260f, 200f), durationMillis = 180)
        }
        compose.onNodeWithTag("stage").performTouchInput { click(Offset(150f, 200f)) }
        compose.runOnIdle {
            assertEquals(listOf("previous", "next"), events)
            assertEquals(3, position.intValue)
        }
    }

    @Test fun shortDragAndLeftSwipeDoNotTurnIntoTapsOrBackNavigation() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(200f, 200f), Offset(170f, 200f), durationMillis = 100)
            swipe(Offset(260f, 200f), Offset(50f, 200f), durationMillis = 180)
        }
        compose.runOnIdle { assertEquals(emptyList<String>(), events) }
    }

    @Test fun verticalGesturesKeepTheirActionsEvenWithSomeHorizontalMovement() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(220f, 300f), Offset(140f, 100f), durationMillis = 180)
            swipe(Offset(150f, 100f), Offset(145f, 300f), durationMillis = 180)
        }
        compose.runOnIdle { assertEquals(listOf("up", "exit"), events) }
    }

    @Test fun childButtonHandlesItsOwnTapAndDrag() {
        mount()
        compose.onNodeWithTag("button").performTouchInput { click() }
        compose.onNodeWithTag("stage").performTouchInput {
            swipe(Offset(270f, 30f), Offset(50f, 30f), durationMillis = 180)
        }
        compose.runOnIdle { assertEquals(listOf("button"), events) }
    }

    @Test fun slowSwipeDoesNotStartFastForward() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            down(Offset(50f, 200f))
            moveTo(Offset(120f, 200f), delayMillis = 80)
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithTag("stage").performTouchInput {
            moveTo(Offset(260f, 200f))
            up()
        }
        compose.runOnIdle { assertEquals(listOf("previous"), events) }
    }

    @Test fun longPressStopsFastForwardOnReleaseWithoutNavigating() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput { down(Offset(150f, 200f)) }
        compose.mainClock.advanceTimeBy(800)
        compose.runOnIdle { assertEquals(listOf("skip:true"), events) }
        compose.onNodeWithTag("stage").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("skip:true", "skip:false"), events) }
    }

    @Test fun multiTouchDoesNotAccidentallyReturnOrAdvance() {
        mount()
        compose.onNodeWithTag("stage").performTouchInput {
            down(0, Offset(50f, 150f))
            down(1, Offset(50f, 250f))
            moveTo(0, Offset(260f, 150f))
            up(1)
            up(0)
        }
        compose.runOnIdle { assertEquals(emptyList<String>(), events) }
    }
}
