package com.dayword.app

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DictionarySwipeWebViewTest {
    @Test fun nativeDragReportsMovementBeforeReleaseAndCancellation() {
        val view = SwipeDictionaryWebView(RuntimeEnvironment.getApplication())
        val events = mutableListOf<String>()
        var distance = 0f
        view.pageDrag = PageDrag({ events += "start" }, { distance += it; events += "move" }, { events += "end" }, { events += "cancel" })
        fun touch(action: Int, x: Float) {
            val event = MotionEvent.obtain(0, 10, action, x, 100f, 0)
            view.onTouchEvent(event); event.recycle()
        }
        try {
            touch(MotionEvent.ACTION_DOWN, 300f)
            touch(MotionEvent.ACTION_MOVE, 150f)
            assertEquals(listOf("start", "move"), events)
            assertEquals(-150f, distance, 0.01f)
            touch(MotionEvent.ACTION_MOVE, 120f)
            assertEquals(-180f, distance, 0.01f)
            touch(MotionEvent.ACTION_UP, 120f)
            assertEquals("end", events.last())
            touch(MotionEvent.ACTION_DOWN, 300f)
            touch(MotionEvent.ACTION_MOVE, 150f)
            touch(MotionEvent.ACTION_CANCEL, 150f)
            assertEquals("cancel", events.last())
        } finally { view.destroy() }
    }

    @Test fun nativeTouchDispatchSwitchesOnlyHorizontalSwipes() {
        val view = SwipeDictionaryWebView(RuntimeEnvironment.getApplication())
        val changes = mutableListOf<Int>()
        view.onSourceSwipe = { changes += it }
        val scale = view.resources.displayMetrics.density
        var time = 0L
        fun touch(action: Int, x: Float, y: Float) {
            time += 16
            val event = MotionEvent.obtain(0, time, action, x * scale, y * scale, 0)
            view.onTouchEvent(event)
            event.recycle()
        }
        try {
            touch(MotionEvent.ACTION_DOWN, 200f, 100f)
            touch(MotionEvent.ACTION_MOVE, 100f, 102f)
            touch(MotionEvent.ACTION_UP, 100f, 102f)
            assertEquals(listOf(1), changes)
            touch(MotionEvent.ACTION_DOWN, 100f, 100f)
            touch(MotionEvent.ACTION_MOVE, 200f, 100f)
            touch(MotionEvent.ACTION_UP, 200f, 100f)
            assertEquals(listOf(1, -1), changes)
            touch(MotionEvent.ACTION_DOWN, 200f, 100f)
            touch(MotionEvent.ACTION_MOVE, 200f, 150f)
            touch(MotionEvent.ACTION_MOVE, 50f, 160f)
            touch(MotionEvent.ACTION_UP, 50f, 160f)
            touch(MotionEvent.ACTION_DOWN, 200f, 100f)
            touch(MotionEvent.ACTION_UP, 200f, 100f)
            assertEquals(listOf(1, -1), changes)
        } finally { view.destroy() }
    }
}
