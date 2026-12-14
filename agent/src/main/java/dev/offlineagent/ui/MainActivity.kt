package dev.offlineagent.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.offlineagent.AgentApp
import dev.offlineagent.core.speech.ZoeySpeaker
import dev.offlineagent.automation.AndroidAdapters
import dev.offlineagent.automation.Capture
import dev.offlineagent.automation.Phase
import dev.offlineagent.automation.TaskConfig
import dev.offlineagent.core.policy.Scope
import dev.offlineagent.core.planner.AppNames
import dev.offlineagent.core.planner.InstalledApp
import dev.offlineagent.memory.Evidence
import dev.offlineagent.memory.Workflow
import dev.offlineagent.preferences
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val agent get() = application as AgentApp
    private val incomingObjective = MutableStateFlow<String?>(null)
    private val incomingTab = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readObjective(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFA5F2D1), onPrimary = Color(0xFF063628),
                background = Color(0xFF101915), surface = Color(0xFF17231D),
                onSurface = Color(0xFFEDF5EE), error = Color(0xFFFFB4A8)
            )) { AgentScreen() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readObjective(intent)
    }

    private fun readObjective(intent: Intent?) {
        incomingObjective.value = intent?.getStringExtra(EXTRA_DRAFT_OBJECTIVE)?.trim()?.take(1_000)
            ?.takeIf { it.isNotBlank() }
        incomingTab.value = intent?.getStringExtra(EXTRA_OPEN_TAB)?.takeIf { it in setOf("Task", "Evidence", "Models", "Settings") }
        intent?.removeExtra(EXTRA_DRAFT_OBJECTIVE)
        intent?.removeExtra(EXTRA_OPEN_TAB)
    }

    override fun onDestroy() {
        agent.voice.stop(this)
        super.onDestroy()
    }

    @Composable
    private fun AgentScreen() {
        val session by agent.controller.state.collectAsStateWithLifecycle()
        val connected by agent.controller.connected.collectAsStateWithLifecycle()
        val checkpoint by agent.audit.checkpoint().collectAsStateWithLifecycle(initialValue = null)
        var clarification by remember { mutableStateOf("") }
        var editingWorkflow by remember { mutableStateOf<String?>(null) }
        val settings by agent.preferences.data.collectAsStateWithLifecycle(initialValue = null)
        val probes by agent.audit.probes().collectAsStateWithLifecycle(initialValue = emptyList())
        val records by agent.audit.evidence().collectAsStateWithLifecycle(initialValue = emptyList())
        val workflows by agent.audit.workflows().collectAsStateWithLifecycle(initialValue = emptyList())
        val rollbacks by agent.audit.rollbacks().collectAsStateWithLifecycle(initialValue = emptyList())
        var tab by rememberSaveable { mutableStateOf("Task") }
        var objective by remember { mutableStateOf("") }
        var target by rememberSaveable { mutableStateOf("") }
        var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
        var pickingApp by rememberSaveable { mutableStateOf(false) }
        var appSearch by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(Unit) {
            installedApps = withContext(Dispatchers.IO) { AndroidAdapters.installedApps(this@MainActivity) }
        }
        val namedApp = remember(objective, installedApps) { AppNames.match(objective, installedApps) }
        val selectedApp = installedApps.firstOrNull { it.packageName == target } ?: namedApp
        var budget by rememberSaveable { mutableStateOf("30") }
        var search by rememberSaveable { mutableStateOf("") }
        var filter by rememberSaveable { mutableStateOf("All") }
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var probeVision by rememberSaveable { mutableStateOf(false) }
        val worker = rememberCoroutineScope()
        val active = session.phase == Phase.RUNNING || session.phase == Phase.PAUSED
        val draft by incomingObjective.collectAsStateWithLifecycle()
        val requestedTab by incomingTab.collectAsStateWithLifecycle()
        LaunchedEffect(requestedTab) {
            requestedTab?.let { tab = it; incomingTab.value = null }
        }
        LaunchedEffect(draft, active) {
            if (!active && draft != null) {
                objective = draft.orEmpty()
                target = ""
                tab = "Task"
                message = "Review the voice draft before starting."
                incomingObjective.value = null
            }
        }
        val digest = settings?.get(SELECTED)
        val model = probes.firstOrNull { it.digest == digest && it.status == "probe passed" }
        val ocr = settings?.get(OCR) ?: false
        val projectTree = settings?.get(TREE)?.let(Uri::parse)

        fun work(block: suspend () -> Unit) {
            if (busy) return
            busy = true
            worker.launch {
                try { block() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "The local operation failed. Verify storage, permissions, and inputs." }
                finally { busy = false }
            }
        }

        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            message = if (it) "Notifications enabled" else "Enable notifications to use the session Stop control."
        }
        val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val spoken = result.data?.getStringExtra(EXTRA_DRAFT_OBJECTIVE)
            if (result.resultCode == RESULT_OK && !spoken.isNullOrBlank()) {
                incomingObjective.value = spoken.take(1_000)
            } else {
                message = "Offline speech was unavailable or canceled. You can type the request."
            }
        }
        val import = rememberLauncherForActivityResult(remember { object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        } }) { uri ->
            if (uri != null) work {
                message = "Copying model locally and running the inference probe"
                val (id, name) = agent.models.import(uri)
                val probe = agent.models.probe(id, name, if (probeVision) Capture.probeImage() else null)
                message = "${probe.status} · ${probe.targetHits}/${probe.plansAttempted} target checks"
            }
        }
        val tree = rememberLauncherForActivityResult(remember { object : ActivityResultContracts.OpenDocumentTree() {
            override fun createIntent(context: Context, input: Uri?): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        } }) { uri ->
            if (uri != null) work {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                agent.preferences.edit { it[TREE] = uri.toString() }
                message = "Project folder granted"
            }
        }
        val export = rememberLauncherForActivityResult(remember { object : ActivityResultContracts.CreateDocument("text/tab-separated-values") {
            override fun createIntent(context: Context, input: String): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        } }) { uri ->
            if (uri != null) work {
                val rows = agent.audit.exportEvidence()
                withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { writer ->
                        writer.appendLine("session\ttimestamp_ms\taction\tpackage\texpected\tobserved\tstatus\tretry")
                        rows.forEach { item ->
                            writer.appendLine(listOf(item.sessionId, item.timestamp, item.action, item.target, item.expected,
                                item.observed, item.state, item.retry).joinToString("\t"))
                        }
                    }
                }
                message = "Exported ${rows.size} redacted evidence rows"
            }
        }

        if (pickingApp) {
            AlertDialog(onDismissRequest = { pickingApp = false }, title = { Text("Choose an app for this request") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(appSearch, { appSearch = it }, label = { Text("Find installed apps") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        LazyColumn(Modifier.heightIn(max = 300.dp)) {
                            items(installedApps.filter { it.label.contains(appSearch, ignoreCase = true) },
                                key = { it.packageName }) { option ->
                                TextButton({
                                    target = option.packageName
                                    pickingApp = false
                                }, modifier = Modifier.fillMaxWidth()) { Text(option.label) }
                            }
                        }
                    }
                }, confirmButton = { TextButton({ pickingApp = false }) { Text("Cancel") } })
        }
        BackHandler(tab != "Task") { tab = "Task" }
        Scaffold(
            bottomBar = {
                NavigationBar {
                    listOf("Task", "Evidence", "Models", "Settings").forEach { screen ->
                        NavigationBarItem(selected = tab == screen, onClick = { tab = screen },
                            icon = { Text(screen.take(1), style = MaterialTheme.typography.titleMedium) },
                            label = { Text(screen) })
                    }
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(if (tab == "Evidence") "Evidence Explorer" else if (tab == "Task") "Holographic Companion" else tab,
                        style = MaterialTheme.typography.headlineMedium)
                    Text("Offline · ${if (connected) "Accessibility connected" else "Accessibility disconnected"}",
                        color = MaterialTheme.colorScheme.primary)
                    if (active) {
                        OutlinedButton(agent.controller::stop, Modifier.fillMaxWidth().heightIn(min = 54.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text("Stop automation")
                        }
                    }
                    if (message.isNotBlank()) Text(message)
                }
                when (tab) {
                    "Task" -> {
                        item {
                            Panel("Companion") {
                                OutlinedButton({
                                    startActivity(Intent("com.cortana.hologram.ENABLE_OVERLAY").setClassName(packageName, "com.cortana.hologram.MainActivity"))
                                }, enabled = !active) { Text("Enable hologram overlay") }
                                OutlinedButton({ startActivity(Intent(this@MainActivity, LocalChatActivity::class.java)) }, enabled = !active) {
                                    Text("Local chat")
                                }
                                OutlinedButton({ AndroidAdapters.openLab(this@MainActivity) }, enabled = !active) {
                                    Text("Open companion lab")
                                }
                                OutlinedButton({
                                    startActivity(Intent().setClassName(packageName, "com.cortana.hologram.CompanionRoomActivity"))
                                }, enabled = !active) { Text("Open companion room") }
                            }
                        }
                        item {
                            Panel("Session") {
                                Text("${session.phase.name.lowercase().replaceFirstChar(Char::uppercase)} · ${session.step} actions")
                                Text(session.message)
                                if (session.action.isNotBlank()) Text("${session.action} · ${session.packageName}")
                                if (session.rationale.isNotBlank()) Text(session.rationale)
                                OutlinedButton({
                                    agent.voice.speak(this@MainActivity, session.message)
                                }) { Text("Read status aloud") }
                                if (session.archiveRequest != null) {
                                    Text("Move ${session.archiveRequest} to the recoverable app archive?")
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button({ agent.controller.approveArchive(true) }) { Text("Approve once") }
                                        OutlinedButton({ agent.controller.approveArchive(false) }) { Text("Decline") }
                                    }
                                }
                            }
                        }
                        item {
                            Panel("Objective") {
                                OutlinedTextField(objective, { if (it.length <= 1_000) objective = it },
                                    label = { Text("What should the agent do?") }, modifier = Modifier.fillMaxWidth(), enabled = !active)
                                OutlinedButton({
                                    voice.launch(Intent("com.cortana.hologram.DICTATE_OBJECTIVE").setClassName(packageName, "com.cortana.hologram.VoiceActivity"))
                                }, enabled = !active && !busy && Build.VERSION.SDK_INT >= 31) { Text("Speak request") }
                                Text(selectedApp?.let { "App for this request: ${it.label}" }
                                    ?: "Name the app in your request, or choose it below.")
                                OutlinedButton({ appSearch = ""; pickingApp = true }, enabled = !active) {
                                    Text(if (selectedApp == null) "Choose app" else "Change app")
                                }
                                val displayedModel = model?.label ?: "Select a model that passed its local probe"
                                Text(displayedModel)
                                when (session.phase) {
                                    Phase.RUNNING -> Button(agent.controller::pause) { Text("Pause") }
                                    Phase.PAUSED -> {
                                        if (session.asksOwner) OutlinedTextField(clarification, { clarification = it.take(220) },
                                            label = { Text("Answer the agent") }, modifier = Modifier.fillMaxWidth())
                                        Button({ agent.controller.resume(clarification); clarification = "" },
                                            enabled = session.archiveRequest == null && (!session.asksOwner || clarification.isNotBlank())) {
                                            Text("Resume")
                                        }
                                    }
                                    else -> Button({
                                        try {
                                            require(model != null)
                                            val appChoice = selectedApp
                                            if (appChoice == null) {
                                                appSearch = ""
                                                pickingApp = true
                                                return@Button
                                            }
                                            agent.controller.start(TaskConfig(objective.trim(),
                                                Scope(appChoice.packageName, appChoice.packageName == packageName, appChoice.label),
                                                model.digest, model.vision, ocr, budget.toIntOrNull()?.coerceIn(1, 500) ?: 30,
                                                projectTree))
                                            message = ""
                                        } catch (e: Exception) { message = e.message.orEmpty().ifBlank { "Session could not start" } }
                                    }, enabled = !busy && connected && objective.isNotBlank() && model != null) { Text("Start") }
                                }
                                val saved = checkpoint
                                if (!active && saved != null && model != null && model.digest == saved.modelDigest) {
                                    OutlinedButton({
                                        work {
                                            val restored = withContext(Dispatchers.IO) { agent.vault.decrypt(saved.encryptedObjective) }
                                            agent.controller.start(TaskConfig(restored, Scope(saved.scope, saved.scope == packageName),
                                                model.digest, model.vision, ocr, budget.toIntOrNull()?.coerceIn(1, 500) ?: 30,
                                                projectTree), saved, agent.audit.attempts(saved.id))
                                        }
                                    }, enabled = connected && !busy) { Text("Resume interrupted checkpoint") }
                                }
                                OutlinedButton({
                                    work {
                                        val encrypted = withContext(Dispatchers.IO) { agent.vault.encrypt(objective) }
                                        agent.audit.saveWorkflow(Workflow(editingWorkflow ?: UUID.randomUUID().toString(), encrypted))
                                        editingWorkflow = null
                                        message = "Saved encrypted workflow"
                                    }
                                }, enabled = objective.isNotBlank() && !active && !busy) { Text("Save workflow") }
                            }
                        }
                        if (workflows.isNotEmpty()) item { Text("Saved workflows", style = MaterialTheme.typography.titleLarge) }
                        items(workflows, key = { it.id }) { workflow ->
                            Panel("Workflow ${workflow.id.take(8)}") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton({
                                        work {
                                            objective = withContext(Dispatchers.IO) { agent.vault.decrypt(workflow.encryptedObjective) }
                                            target = ""
                                            editingWorkflow = workflow.id
                                            message = "Review the objective and scope before starting."
                                        }
                                    }, enabled = !active && !busy) { Text("Review or edit") }
                                    OutlinedButton({ work { agent.audit.deleteWorkflow(workflow.id) } }, enabled = !active && !busy) { Text("Delete") }
                                }
                            }
                        }
                    }
                    "Evidence" -> {
                        item {
                            OutlinedTextField(search, { search = it }, label = { Text("Search actions, packages, or evidence") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("All", "Verified", "Failed").forEach {
                                    FilterChip(selected = filter == it, onClick = { filter = it }, label = { Text(it) })
                                }
                            }
                            OutlinedButton({ export.launch("offline-agent-evidence.tsv") }, enabled = !busy) { Text("Export redacted evidence") }
                        }
                        val visible = records.filter {
                            (filter == "All" || it.state.equals(filter, true)) &&
                                listOf(it.action, it.target, it.expected, it.observed, it.sessionId, it.state).any { value -> value.contains(search, true) }
                        }
                        if (visible.isEmpty()) item { Text("No matching action evidence.") }
                        items(visible, key = { it.id }) { record -> EvidenceRow(record) }
                        if (rollbacks.isNotEmpty()) item { Text("Recoverable archives", style = MaterialTheme.typography.titleLarge) }
                        items(rollbacks, key = { it.id }) { record ->
                            Panel("Archive ${record.id.take(8)}") {
                                Text(record.state)
                                OutlinedButton({ work { agent.files.restore(record); message = "Restored to its project path" } },
                                    enabled = !active && !busy) { Text("Restore") }
                            }
                        }
                    }
                    "Models" -> {
                        item {
                            Panel("Local model manager") {
                                Text("LiteRT-LM 0.10.2 · CPU · ${Build.SUPPORTED_ABIS.joinToString()} · Android API ${Build.VERSION.SDK_INT}")
                                Text("Import a compatible .litertlm package with the system picker. Review the model license before import.")
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Switch(checked = probeVision, onCheckedChange = { probeVision = it }, enabled = !busy && !active)
                                    Text("Probe image input")
                                }
                                Button({ import.launch(arrayOf("application/octet-stream", "*/*")) }, enabled = !active && !busy) {
                                    Text("Import and probe")
                                }
                            }
                        }
                        items(probes, key = { it.digest }) { probe ->
                            Panel(probe.label) {
                                Text("${probe.status} · ${probe.validPlans}/${probe.plansAttempted} valid plans · ${probe.targetHits} target hits")
                                Text("${probe.elapsedMs} ms · peak process PSS ${probe.peakPssKb / 1024} MiB · thermal status ${probe.thermalStatus}")
                                Text("Battery capacity ${probe.capacityBefore}% → ${probe.capacityAfter}%")
                                SelectionContainer { Text(probe.digest, style = MaterialTheme.typography.bodySmall) }
                                if (probe.digest == digest) Text("Selected")
                                else OutlinedButton({
                                    work { agent.preferences.edit { data ->
                                        data[SELECTED]?.let { data[PREVIOUS] = it }
                                        data[SELECTED] = probe.digest
                                    } }
                                }, enabled = !active && !busy && probe.status == "probe passed") { Text("Select model") }
                            }
                        }
                        item {
                            OutlinedButton({
                                work {
                                    agent.preferences.edit { data ->
                                        val last = data[PREVIOUS]
                                        data[SELECTED]?.let { data[PREVIOUS] = it }
                                        if (last != null) data[SELECTED] = last
                                    }
                                }
                            }, enabled = !active && !busy && settings?.get(PREVIOUS) != null) { Text("Restore previous model") }
                        }
                    }
                    else -> {
                        item {
                            Panel("Permissions and capture") {
                                Text("Manually enable the accessibility service in Android settings. Use fixture data for screenshots and OCR.")
                                OutlinedButton({ startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                    Text("Open accessibility settings")
                                }
                                if (Build.VERSION.SDK_INT >= 33) {
                                    OutlinedButton({ notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                        Text("Enable Stop notification")
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Switch(checked = ocr, onCheckedChange = { value -> work { agent.preferences.edit { it[OCR] = value } } },
                                        enabled = !active && !busy && Build.VERSION.SDK_INT >= 34)
                                    Text("Bundled offline OCR on fixture windows")
                                }
                            }
                        }
                        item {
                            Panel("Zoey’s voice") {
                                Text("US English · On device")
                                Text("Choose a voice for the hologram, task updates and chat. Tap a name to save it and hear a sample.")
                                ZoeySpeaker.entries.forEach { choice ->
                                    FilterChip(
                                        selected = choice == agent.voice.speaker,
                                        onClick = {
                                            agent.voice.select(choice)
                                            agent.voice.speak(this@MainActivity,
                                                "Hi, I'm Zoey. I'm here, and I'm listening. What would you like to do today?")
                                        },
                                        label = { Text(choice.label) }
                                    )
                                }
                                OutlinedButton({ agent.voice.stop(this@MainActivity) }) { Text("Stop playback") }
                            }
                        }
                        item {
                            Panel("Project and retention") {
                                OutlinedTextField(budget, { budget = it.filter(Char::isDigit).take(3) }, label = { Text("Maximum actions (1–500)") },
                                    enabled = !active, singleLine = true)
                                OutlinedButton({ tree.launch(projectTree) }, enabled = !active && !busy) {
                                    Text(if (projectTree == null) "Grant project folder" else "Change project folder")
                                }
                                if (projectTree != null) {
                                    OutlinedButton({
                                        work {
                                            contentResolver.releasePersistableUriPermission(projectTree,
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                                            agent.preferences.edit { it.remove(TREE) }
                                        }
                                    }, enabled = !active && !busy) { Text("Revoke project folder") }
                                }
                                val retention = settings?.get(RETENTION) ?: 30
                                Text("Evidence retention: $retention days")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(7, 30, 90).forEach { days ->
                                        FilterChip(retention == days, { work { agent.preferences.edit { it[RETENTION] = days } } },
                                            label = { Text("$days days") }, enabled = !active && !busy)
                                    }
                                }
                                OutlinedButton({
                                    work {
                                        agent.purge(retention)
                                        message = "Expired activity records were deleted"
                                    }
                                }, enabled = !active && !busy) { Text("Delete expired records") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun EvidenceRow(record: Evidence) {
        var expanded by rememberSaveable(record.id) { mutableStateOf(false) }
        Panel("${record.action} · ${record.state}") {
            Text("${record.target} · ${DateFormat.getDateTimeInstance().format(Date(record.timestamp))}")
            OutlinedButton({ expanded = !expanded }) { Text(if (expanded) "Hide details" else "Show details") }
            if (expanded) {
                HorizontalDivider()
                Text("Expected: ${record.expected}")
                Text("Observed: ${record.observed}")
                Text("Session ${record.sessionId.take(8)} · ${if (record.retry) "Recovery attempt" else "Initial attempt"}")
            }
        }
    }

    @Composable
    private fun Panel(title: String, content: @Composable () -> Unit) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                content()
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "dev.offlineagent.OPEN_TAB"
        const val EXTRA_DRAFT_OBJECTIVE = "dev.offlineagent.DRAFT_OBJECTIVE"
        val SELECTED = stringPreferencesKey("selected_model")
        val PREVIOUS = stringPreferencesKey("previous_model")
        val OCR = booleanPreferencesKey("fixture_ocr")
        val TREE = stringPreferencesKey("project_tree")
        val RETENTION = intPreferencesKey("retention_days")
    }
}
