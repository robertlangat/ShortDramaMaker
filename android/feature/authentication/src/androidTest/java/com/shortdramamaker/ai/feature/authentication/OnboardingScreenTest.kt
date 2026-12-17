package com.shortdramamaker.ai.feature.authentication

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.shortdramamaker.ai.core.designsystem.SdmTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OnboardingScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun walksThroughThreeSlides() {
        var finished = false
        rule.setContent { SdmTheme { OnboardingScreen(onFinished = { finished = true }) } }
        rule.onNodeWithText("Turn Your Ideas Into Movies").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Create Characters and Bring Them to Life").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Generate, Edit and Share Your Drama").assertExists()
        rule.onNodeWithText("Get started").performClick()
        assertTrue(finished)
    }
}
