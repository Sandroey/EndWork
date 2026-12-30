package com.example.mpfor200.screens.ai

import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.mpfor200.MainActivity
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 通过实际应用入口初始化地图 SDK。自动演示不调用用户定位。 */
class MapGuideDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun mapGuideStaysOnTheMapUntilTheUserReturns() {
        val guide = GuideSession()
        compose.runOnUiThread {
            compose.activity.setContent {
                NegativeSpaceTheme { GuideHost(guide) { guide.stop() } }
            }
            guide.open(AppShortcut.Map)
        }
        compose.waitUntil(18000) { guide.visit?.navigationSettled == true }
        assertTrue(guide.visit?.command == AppShortcut.Map)
        compose.onNodeWithText("返回").performClick()
        compose.waitForIdle()
        assertNull(guide.visit)
    }
}
