package dev.offlineagent

import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.offlineagent.memory.AuditDatabase
import dev.offlineagent.memory.Evidence
import dev.offlineagent.memory.Vault
import dev.offlineagent.ui.MainActivity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
