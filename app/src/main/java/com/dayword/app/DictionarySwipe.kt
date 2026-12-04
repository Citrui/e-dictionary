package com.dayword.app

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs

/** Lock direction once a drag leaves touch slop; vertical reading never becomes page switching. */
internal class DictionarySwipe(private val slop: Float, private val threshold: Float) {
    private var x = 0f
    private var y = 0f
    private var axis = 0 // 0 undecided, 1 horizontal, 2 vertical or cancelled
    var horizontal = false
        private set

    fun start(x: Float, y: Float) {
        this.x = x; this.y = y; axis = 0; horizontal = false
    }

    fun move(x: Float, y: Float): Boolean {
        val dx = abs(x - this.x); val dy = abs(y - this.y)
        if (axis == 0 && maxOf(dx, dy) > slop) {
            axis = if (dx > dy * 1.5f) 1 else 2
            horizontal = axis == 1
        }
        return horizontal
    }

    fun finish(x: Float): Int {
        val dx = x - this.x
        val direction = if (horizontal && abs(dx) >= threshold) { if (dx < 0) 1 else -1 } else 0
        cancel()
        return direction
    }

    fun cancel() { axis = 2; horizontal = false }
}

/** WebView consumes pointer events, so source switching must cooperate with its native scrolling. */
internal class SwipeDictionaryWebView(context: Context) : WebView(context) {
    var onSourceSwipe: ((Int) -> Unit)? = null
    var pageDrag: PageDrag? = null
    private var lastX = 0f
    private val swipe = DictionarySwipe(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), 56f * resources.displayMetrics.density)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val switch = onSourceSwipe
        val drag = pageDrag
        if (switch == null && drag == null) return super.onTouchEvent(event)
        if (event.pointerCount > 1) {
            if (swipe.horizontal) drag?.cancel?.invoke()
            swipe.cancel()
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { swipe.start(event.rawX, event.rawY); lastX = event.rawX }
            MotionEvent.ACTION_MOVE -> {
                val wasHorizontal = swipe.horizontal
                if (swipe.move(event.rawX, event.rawY)) {
                    if (!wasHorizontal) {
                        drag?.start?.invoke()
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                    drag?.move?.invoke(event.rawX - lastX)
                    lastX = event.rawX
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                val consumed = swipe.horizontal
                val direction = swipe.finish(event.rawX)
                if (consumed && drag != null) drag.end()
                else if (direction != 0) switch?.invoke(direction)
                if (consumed) return true
            }
            MotionEvent.ACTION_CANCEL -> { if (swipe.horizontal) drag?.cancel?.invoke(); swipe.cancel() }
        }
        return super.onTouchEvent(event)
    }
}
