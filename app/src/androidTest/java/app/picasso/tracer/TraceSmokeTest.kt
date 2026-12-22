package app.picasso.tracer

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The main path on a device: open a sample, step through it, lock and unlock. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TraceSmokeTest {

    @get:Rule(order = 0)
    val camera: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, 20_000)

    @Test
    fun sampleOpensAndTracingControlsWork() {
        waitFor(hasText("Rose") and hasClickAction())
        compose.onAllNodesWithText("Rose").onFirst().performClick()

        waitFor(hasContentDescription("Tools"))
        if (compose.onAllNodesWithText("Skip").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Skip").performClick()
        }

        compose.onNodeWithContentDescription("Tools").performClick()
        waitFor(hasText("Guides"))
        compose.onNodeWithText("Guides").performClick()
        waitFor(hasText("Steps"))
        compose.onNodeWithText("Steps").performClick()
        waitFor(hasText("Step 1 of 5"))
        compose.onNodeWithContentDescription("Next step").performClick()
        waitFor(hasText("Step 2 of 5"))
        compose.onNodeWithContentDescription("Close steps").performClick()

        compose.onNodeWithContentDescription("Lock overlay").performClick()
        waitFor(hasContentDescription("Unlock overlay"))
    }
}
