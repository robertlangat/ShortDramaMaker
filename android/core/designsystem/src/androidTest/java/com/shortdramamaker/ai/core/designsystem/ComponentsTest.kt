package com.shortdramamaker.ai.core.designsystem

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ComponentsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun gradientButtonClicks() {
        var clicks = 0
        rule.setContent { SdmTheme { GradientButton("Generate", onClick = { clicks++ }) } }
        rule.onNodeWithText("Generate").performClick()
        assertEquals(1, clicks)
    }

    @Test fun disabledGradientButtonIgnoresClicks() {
        var clicks = 0
        rule.setContent { SdmTheme { GradientButton("Generate", onClick = { clicks++ }, enabled = false) } }
        rule.onNodeWithText("Generate").assertIsNotEnabled()
        assertEquals(0, clicks)
    }

    @Test fun jobPanelShowsRealStages() {
        rule.setContent {
            SdmTheme {
                JobProgressPanel("Creating your drama", listOf(
                    StageView("Writing your story", "done", 1.0),
                    StageView("Generating video scenes", "running", 0.5),
                ), progress = 0.75, demo = true)
            }
        }
        rule.onNodeWithText("75%").assertExists()
        rule.onNodeWithText("DEMO OUTPUT").assertExists()
        rule.onNodeWithText("Generating video scenes").assertExists()
    }
}
