package com.irvingguerra.litedash.feature.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeAxisTest {
    @Test
    fun classifiesDownwardSwipeOnlyWhenClear() {
        assertEquals(SwipeAxis.DOWN, classifySwipeAxis(totalX = 8f, totalY = 40f, slop = 16f, allowHorizontal = true, allowDown = true))
        assertEquals(SwipeAxis.NONE, classifySwipeAxis(totalX = 0f, totalY = -40f, slop = 16f, allowHorizontal = true, allowDown = true))
        assertEquals(SwipeAxis.NONE, classifySwipeAxis(totalX = 4f, totalY = 10f, slop = 16f, allowHorizontal = true, allowDown = true))
    }

    @Test
    fun classifiesHorizontalSwipeWithoutConflict() {
        assertEquals(SwipeAxis.HORIZONTAL, classifySwipeAxis(totalX = 40f, totalY = 10f, slop = 16f, allowHorizontal = true, allowDown = true))
        assertEquals(SwipeAxis.HORIZONTAL, classifySwipeAxis(totalX = -40f, totalY = 5f, slop = 16f, allowHorizontal = true, allowDown = true))
        assertEquals(SwipeAxis.HORIZONTAL, classifySwipeAxis(totalX = 35f, totalY = 32f, slop = 16f, allowHorizontal = true, allowDown = true))
    }

    @Test
    fun respectsDisabledDirections() {
        assertEquals(SwipeAxis.NONE, classifySwipeAxis(totalX = 0f, totalY = 50f, slop = 16f, allowHorizontal = true, allowDown = false))
        assertEquals(SwipeAxis.NONE, classifySwipeAxis(totalX = 50f, totalY = 0f, slop = 16f, allowHorizontal = false, allowDown = true))
    }
}
