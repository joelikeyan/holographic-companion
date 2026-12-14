package dev.offlineagent

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.offlineagent.automation.AndroidAdapters
import dev.offlineagent.memory.AuditDatabase
import dev.offlineagent.memory.Evidence
import dev.offlineagent.memory.Vault
import dev.offlineagent.ui.MainActivity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun evidenceExplorerIsReachable() {
        compose.onNodeWithText("Evidence").performClick()
        compose.onNodeWithText("Evidence Explorer").assertIsDisplayed()
        compose.onNodeWithText("Export redacted evidence").assertIsDisplayed()
    }

    @Test fun privateFeaturesAreInOneLauncherPackage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.packageManager
        val pkg = context.packageName
        val launchers = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), 0)
        assertEquals(listOf("com.cortana.hologram.MainActivity"), launchers.map { it.activityInfo.name })
        for (className in listOf("dev.offlineagent.fixture.FixtureActivity",
            "dev.offlineagent.ui.LocalChatActivity", "com.cortana.hologram.WorkspaceActivity")) {
            assertFalse(manager.getActivityInfo(ComponentName(pkg, className), 0).exported)
        }
    }

    @Test fun reopeningLabFromConsolePreservesUnsavedDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val labClass = "dev.offlineagent.fixture.FixtureActivity"
        val draft = "Unsaved draft before pause"
        val console = compose.activity

        AndroidAdapters.openLab(context)
        val lab = awaitResumed(labClass)
        try {
            instrumentation.runOnMainSync {
                descendants(lab.window.decorView).filterIsInstance<Button>().first { it.text.toString() == "Open notes" }.performClick()
                descendants(lab.window.decorView).filterIsInstance<EditText>().single().setText(draft)
                lab.startActivity(Intent(lab, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            assertSame(console, awaitResumed(MainActivity::class.java.name))

            // Exercise the same launch path as Controller.resume from application context.
            AndroidAdapters.launch(context, context.packageName)
            val reopened = awaitResumed(labClass)
            try {
                assertSame(lab, reopened)
                instrumentation.runOnMainSync {
                    assertEquals(draft, descendants(reopened.window.decorView).filterIsInstance<EditText>().single().text.toString())
                }
            } finally {
                if (reopened !== lab) instrumentation.runOnMainSync { reopened.finish() }
            }
        } finally {
            instrumentation.runOnMainSync { lab.finish() }
        }
    }

    private fun awaitResumed(className: String): Activity {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var resumed: Activity? = null
        compose.waitUntil(timeoutMillis = 5_000) {
            instrumentation.runOnMainSync {
                resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .singleOrNull { it.javaClass.name == className }
            }
            resumed != null
        }
        return checkNotNull(resumed)
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) repeat(view.childCount) { yieldAll(descendants(view.getChildAt(it))) }
    }

    @Test fun auditRoundTripAndKeystore() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AuditDatabase::class.java).build()
        try {
            db.audit().addEvidence(Evidence(sessionId = "test", action = "Tap", target = "fixture",
                expected = "Visible label", observed = "Matched", state = "verified"))
            assertEquals("verified", db.audit().exportEvidence().single().state)
        } finally { db.close() }
        val cipher = Vault().encrypt("fixture objective")
        assertEquals("fixture objective", Vault().decrypt(cipher))
    }
}
