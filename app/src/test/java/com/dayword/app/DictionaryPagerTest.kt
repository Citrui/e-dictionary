package com.dayword.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DictionaryPagerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dragMovesAdjacentPagesBeforeReleaseThenSettlesOrReturns() {
        lateinit var drag: PageDrag
        var selected by mutableStateOf("first")
        compose.setContent {
            DictionaryPager(listOf("first", "second"), selected, { selected = it }, Modifier.size(300.dp)) { id, callbacks, modifier ->
                if (id == selected) SideEffect { drag = callbacks }
                Box(modifier.testTag(id)) { Text(id) }
            }
        }
        compose.mainClock.autoAdvance = false
        fun left(id: String) = compose.onNodeWithTag(id).fetchSemanticsNode().positionInRoot.x
        val start = left("first")
        val width = compose.onNodeWithTag("first").fetchSemanticsNode().size.width.toFloat()
        compose.runOnIdle { drag.start(); drag.move(-width * 0.1f) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(start - width * 0.1f, left("first"), 2f)
        assertEquals(start + width * 0.9f, left("second"), 2f)
        assertEquals("first", selected)
        compose.runOnIdle { drag.end() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("first", selected)
        assertEquals(start, left("first"), 2f)
        compose.runOnIdle { drag.start(); drag.move(-width * 0.4f) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(start - width * 0.4f, left("first"), 2f)
        compose.runOnIdle { drag.end() }
        compose.mainClock.advanceTimeBy(80)
        assertTrue(left("first") < start - width * 0.4f)
        assertEquals("first", selected)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("second", selected)
        assertEquals(start, left("second"), 2f)
        compose.runOnIdle { drag.start(); drag.move(width * 0.4f); drag.cancel() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("second", selected)
        assertEquals(start, left("second"), 2f)
    }

    @Test fun destinationsStayWithinFirstAndLastPage() {
        assertEquals(0, pageDestination(0, 3, 200f, 300f))
        assertEquals(2, pageDestination(2, 3, -200f, 300f))
        assertEquals(1, pageDestination(1, 3, -20f, 300f))
        assertEquals(2, pageDestination(1, 3, -150f, 300f))
        assertEquals(0, pageDestination(1, 3, 150f, 300f))
    }
}
