package dev.offlineagent.automation

import android.content.Context
import android.content.Intent
import dev.offlineagent.fixture.FixtureActivity
import dev.offlineagent.core.planner.InstalledApp
import dev.offlineagent.core.policy.Policy
import dev.offlineagent.core.actions.Action

object AndroidAdapters {
    fun inLab(context: Context, snapshot: dev.offlineagent.core.perception.Snapshot) =
        snapshot.packageName == context.packageName && snapshot.isLabWindow && FixtureActivity.focused()

    fun openLab(context: Context) {
        context.startActivity(Intent(context, FixtureActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    fun installedApps(context: Context): List<InstalledApp> {
        val packages = context.packageManager
        return packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName || Policy.protectedPackage(pkg)) return@mapNotNull null
                InstalledApp(pkg, info.loadLabel(packages).toString())
            }.distinctBy(InstalledApp::packageName).plus(InstalledApp(context.packageName, "Companion Lab"))
            .sortedBy { it.label.lowercase() }
    }

    fun launch(context: Context, packageName: String): Boolean {
        if (packageName == context.packageName) {
            openLab(context)
            return true
        }
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        if (intent.component?.packageName != packageName) return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun browser(action: Action): Boolean {
        val command = when (action) {
            is Action.BrowserNavigate -> action.page.name
            Action.BrowserBack -> "BACK"
            Action.BrowserForward -> "FORWARD"
            Action.BrowserRefresh -> "REFRESH"
            else -> return false
        }
        return FixtureActivity.dispatchBrowser(command)
    }
}
