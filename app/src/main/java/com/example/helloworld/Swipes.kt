package com.example.helloworld

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.time.YearMonth

/** How far a finger has to travel sideways to count as a swipe. */
private val SWIPE_DISTANCE = 48.dp

/**
 * Swipe sideways on this to step back or forward: right to left for [onNext], left to right for
 * [onPrevious]. It keeps the swipe for itself, so the tabs underneath don't slide. Up-and-down
 * scrolling and taps still pass through.
 */
@Composable
fun Modifier.swipeSideways(enabled: Boolean = true, onPrevious: () -> Unit, onNext: () -> Unit): Modifier {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    if (!enabled) return this
    return pointerInput(Unit) {
        val threshold = SWIPE_DISTANCE.toPx()
        var travelled = 0f
        detectHorizontalDragGestures(
            onDragStart = { travelled = 0f },
            onDragEnd = {
                when {
                    travelled <= -threshold -> next()
                    travelled >= threshold -> previous()
                }
            },
            onDragCancel = { travelled = 0f },
        ) { change, amount ->
            change.consume()
            travelled += amount
        }
    }
}

/** Swipe to the month before or after [month], within 2026. */
@Composable
fun Modifier.swipeMonths(month: YearMonth, onMonthSelected: (YearMonth) -> Unit, enabled: Boolean = true): Modifier =
    swipeSideways(
        enabled = enabled,
        onPrevious = { month.minusMonths(1).takeIf { it.year == SheetConfig.FIRST_DAY.year }?.let(onMonthSelected) },
        onNext = { month.plusMonths(1).takeIf { it.year == SheetConfig.FIRST_DAY.year }?.let(onMonthSelected) },
    )
