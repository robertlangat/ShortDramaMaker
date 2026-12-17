package com.shortdramamaker.ai

import com.shortdramamaker.ai.core.model.CreateMode
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationRoutesTest {
    @Test fun tenCreationModes() = assertEquals(10, CreateMode.entries.size)
}
