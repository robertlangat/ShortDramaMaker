package com.shortdramamaker.ai.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun formatsSecondsAndMinutes() {
        assertEquals("15s", formatDuration(15.4))
        assertEquals("2:05", formatDuration(125.0))
    }

    @Test fun titleCase() {
        assertEquals("African Village", "african_village".titleCaseFromSnake())
    }

    @Test fun resultMap() {
        val r: AppResult<Int> = AppResult.Success(2)
        assertEquals(4, r.map { it * 2 }.getOrNull())
    }
}
