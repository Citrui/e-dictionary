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
