package com.dayword.app

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class PageDrag(val start: () -> Unit, val move: (Float) -> Unit, val end: () -> Unit, val cancel: () -> Unit)

internal fun pageDestination(index: Int, count: Int, offset: Float, width: Float): Int {
    if (width <= 0f || abs(offset) < width * 0.22f) return index
    return (index + if (offset < 0) 1 else -1).coerceIn(0, count - 1)
}

/** Keep adjacent content mounted while dragging; animate to its edge or back to the current page. */
@Composable
internal fun DictionaryPager(
    sourceIds: List<String>, selected: String?, onSelected: (String) -> Unit,
    modifier: Modifier = Modifier, content: @Composable (String, PageDrag, Modifier) -> Unit
) {
    val index = sourceIds.indexOf(selected).coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    var offset by remember(sourceIds, selected) { mutableFloatStateOf(0f) }
    var animation by remember { mutableStateOf<Job?>(null) }
    val currentSelection by rememberUpdatedState(onSelected)
    DisposableEffect(sourceIds, selected) {
        onDispose { animation?.cancel() }
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        fun settle(cancelled: Boolean) {
            val target = if (cancelled) index else pageDestination(index, sourceIds.size, offset, width)
            animation?.cancel()
            animation = scope.launch {
                animate(offset, (index - target) * width, animationSpec = tween(220)) { value, _ -> offset = value }
                offset = 0f
                if (target != index) currentSelection(sourceIds[target])
            }
        }
        val drag = PageDrag(
            start = { animation?.cancel() },
            move = { delta ->
                val outward = (index == 0 && offset + delta > 0) || (index == sourceIds.lastIndex && offset + delta < 0)
                offset = (offset + if (outward) delta * 0.25f else delta).coerceIn(-width, width)
            },
            end = { settle(false) }, cancel = { settle(true) }
        )
        for (page in maxOf(0, index - 1)..minOf(sourceIds.lastIndex, index + 1)) {
            key(sourceIds[page]) {
                val pageModifier = Modifier.fillMaxSize().offset { IntOffset(((page - index) * width + offset).roundToInt(), 0) }
                content(sourceIds[page], drag, pageModifier)
            }
        }
    }
}

@Composable
internal fun Modifier.dictionaryPageDrag(drag: PageDrag): Modifier {
    val current by rememberUpdatedState(drag)
    return pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragStart = { current.start() }, onDragEnd = { current.end() }, onDragCancel = { current.cancel() },
            onHorizontalDrag = { change, amount -> change.consume(); current.move(amount) }
        )
    }
}
