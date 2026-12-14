package dev.offlineagent

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import dev.offlineagent.ui.MainActivity
import dev.offlineagent.automation.Controller
import dev.offlineagent.memory.AuditDatabase
import dev.offlineagent.memory.ProjectFiles
import dev.offlineagent.memory.Vault
import dev.offlineagent.model.Models
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

val Context.preferences by preferencesDataStore(name = "agent")

class AgentApp : Application() {
    val voice by lazy { ZoeyVoice(this) }
    val db by lazy { AuditDatabase.open(this) }
    val audit get() = db.audit()
    val vault by lazy { Vault() }
    val models by lazy { Models(this, audit) }
    val files by lazy { ProjectFiles(this, audit) }
    val controller by lazy { Controller(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var initialization: kotlinx.coroutines.Job? = null
        private set

    suspend fun purge(days: Int) {
        val cutoff = System.currentTimeMillis() - days.toLong() * 86_400_000L
        audit.purgeEvidence(cutoff)
        audit.purgeApprovals(cutoff)
        audit.purgeSessions(cutoff)
    }

    override fun onCreate() {
        super.onCreate()
        initialization = scope.launch(Dispatchers.IO) {
            audit.markInterrupted()
            purge(preferences.data.first()[MainActivity.RETENTION] ?: 30)
        }
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                controller.interrupt("Screen turned off")
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }
}
