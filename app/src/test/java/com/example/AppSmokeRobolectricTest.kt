package com.example

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ime.ZhiJianInputMethodService
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppSmokeRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityRendersAndNavigatesAllTabs() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_j").performClick()
        composeRule.onNodeWithTag("key_i").performClick()
        composeRule.onNodeWithTag("key_n").performClick()
        composeRule.onNodeWithTag("key_space").performClick()

        composeRule.onNodeWithTag("nav_novel").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_chat").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_dict").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("open_setup_card").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("setup_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_lab").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun inputMethodServiceCreatesView() {
        val controller = Robolectric.buildService(ZhiJianInputMethodService::class.java).create()
        val view = controller.get().onCreateInputView()
        assertNotNull(view)
    }
}
