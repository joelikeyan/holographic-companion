package dev.offlineagent.automation

import android.net.Uri
import dev.offlineagent.AgentApp
import dev.offlineagent.core.actions.Action
import dev.offlineagent.core.actions.Expectation
import dev.offlineagent.core.actions.FileOperation
import dev.offlineagent.core.actions.Proof
import dev.offlineagent.core.model.ModelAdapter
import dev.offlineagent.core.perception.Snapshot
import dev.offlineagent.core.perception.ScreenData
import dev.offlineagent.core.planner.Planner
import dev.offlineagent.core.planner.PlanningBudget
import dev.offlineagent.core.planner.PlanningPass
import dev.offlineagent.core.policy.Decision
import dev.offlineagent.core.policy.Policy
import dev.offlineagent.core.policy.Scope
import dev.offlineagent.memory.Approval
import dev.offlineagent.memory.Evidence
import dev.offlineagent.memory.Session
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

enum class Phase { IDLE, RUNNING, PAUSED, STOPPED, FINISHED, FAILED }

data class SessionView(
    val id: String? = null,
    val phase: Phase = Phase.IDLE,
    val message: String = "Ready for an owner-started session",
    val objective: String = "",
    val packageName: String = "",
    val action: String = "",
    val rationale: String = "",
    val step: Int = 0,
    val archiveRequest: String? = null,
    val asksOwner: Boolean = false
)

data class TaskConfig(val objective: String, val target: Scope, val digest: String, val vision: Boolean,
    val ocr: Boolean, val maximumActions: Int, val projectTree: Uri?)

class Controller(private val app: AgentApp) {
    private val view = MutableStateFlow(SessionView())
    val state = view.asStateFlow()
    private val connection = MutableStateFlow(false)
    val connected = connection.asStateFlow()
    private val notification = SessionNotification(app)
    private var service: AgentAccessibilityService? = null
    private var job: Job? = null
    private var adapter: ModelAdapter? = null
    private var config: TaskConfig? = null
    private var generation = 0L
    private var step = 0
    private var approvedArchive: String? = null
    private var archived: String? = null
    private var archivePending: String? = null
    private var recorded = false
    private var previous = "No action dispatched"
    private var finalProof: Expectation? = null

    fun attach(accessibility: AgentAccessibilityService) {
        service = accessibility
        connection.value = true
    }

    fun detach(accessibility: AgentAccessibilityService) {
        if (service === accessibility) {
            service = null
            connection.value = false
            interrupt("Accessibility permission or service was lost")
        }
    }

    fun start(task: TaskConfig, checkpoint: Session? = null, priorAttempts: Int = 0) {
        if (view.value.phase in setOf(Phase.RUNNING, Phase.PAUSED)) return
        require(task.objective.isNotBlank() && task.objective.length <= 1_000)
        require(checkpoint == null || (checkpoint.scope == task.target.packageName && checkpoint.modelDigest == task.digest))
        require(priorAttempts in 0 until task.maximumActions) { "The checkpoint already reached the action limit" }
        require(task.maximumActions in 1..500 && Policy.validPackage(task.target.packageName))
        require(!Policy.protectedPackage(task.target.packageName))
        require(task.target.fixture == (task.target.packageName == app.packageName))
        require(service?.locked() == false) { "Unlock the device and enable accessibility first" }
        require(notification.available()) { "Enable the session notification before starting" }
        config = task
        step = priorAttempts
        previous = if (checkpoint == null) "No action dispatched"
            else "Resumed checkpoint. A prior action may have completed. Observe current state before taking another action."
        approvedArchive = null
        archived = null
        archivePending = null
        finalProof = null
        recorded = checkpoint != null
        view.value = SessionView(checkpoint?.id ?: UUID.randomUUID().toString(), Phase.RUNNING, "Starting local runtime",
            task.objective, task.target.label, step = priorAttempts)
        launch(task, openTarget = true)
    }

    fun resume(clarification: String = "") {
        if (view.value.phase != Phase.PAUSED || service?.locked() != false || !notification.available()) return
        if (archivePending != null) return
        val current = config ?: return
        if (view.value.asksOwner && clarification.isBlank()) return
        val task = if (view.value.asksOwner) current.copy(objective = current.objective.take(750) +
            "\nOwner clarification: " + clarification.take(220)) else current
        config = task
        view.value = view.value.copy(phase = Phase.RUNNING, message = "Refreshing current screen",
            objective = task.objective, asksOwner = false)
        launch(task, openTarget = true)
    }

    fun pause() = interrupt("Paused by owner")

    fun interrupt(reason: String) {
        if (view.value.phase == Phase.RUNNING) transition(Phase.PAUSED, reason, cancel = true)
    }

    fun stop() {
        if (view.value.phase in setOf(Phase.RUNNING, Phase.PAUSED)) {
            config = null
            approvedArchive = null
            archivePending = null
            transition(Phase.STOPPED, "Stopped by owner", cancel = true)
        }
    }

    fun approveArchive(approve: Boolean) {
        val pending = archivePending ?: return
        val id = view.value.id ?: return
        if (view.value.phase != Phase.PAUSED) return
        archivePending = null
        approvedArchive = pending.takeIf { approve }
        view.value = view.value.copy(archiveRequest = null, message = if (approve) "Archive approved once. Resume to revalidate." else "Archive declined")
        app.scope.launch { app.audit.addApproval(Approval(UUID.randomUUID().toString(), id, System.currentTimeMillis(), "archive", approve)) }
        if (!approve) transition(Phase.STOPPED, "Archive declined", cancel = true)
    }

    private fun launch(task: TaskConfig, openTarget: Boolean) {
        val id = checkNotNull(view.value.id)
        val ticket = ++generation
        notification.show(id, "Running • ${task.target.packageName}")
        job = app.scope.launch {
            try {
                app.initialization?.join()
                if (!recorded) {
                    val cipher = withContext(Dispatchers.IO) { app.vault.encrypt(task.objective) }
                    app.audit.addSession(Session(id, System.currentTimeMillis(), task.target.packageName, cipher, task.digest, "running"))
                    recorded = true
                } else {
                    val cipher = withContext(Dispatchers.IO) { app.vault.encrypt(task.objective) }
                    app.audit.reviseObjective(id, cipher)
                    app.audit.sessionState(id, "running")
                }
                val access = checkNotNull(service)
                active(ticket, access)
                if (openTarget && !matches(access.capture(task.target.packageName).snapshot, task)) {
                    check(AndroidAdapters.launch(app, task.target.packageName)) { "The selected app has no accessible launch activity" }
                    waitForUpdate(access, access.revision.value, 1_800)
                }
                app.models.withAdapter(task.digest, task.vision) { local ->
                    adapter = local
                    try {
                        runLoop(ticket, id, task, access, local)
                    } finally {
                        if (adapter === local) adapter = null
                    }
                }
            } catch (_: TimeoutCancellationException) {
                if (ticket == generation) transition(Phase.FAILED, "Local inference timed out")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LinkageError) {
                if (ticket == generation) transition(Phase.FAILED, "Native runtime is unavailable")
            } catch (_: Exception) {
                if (ticket == generation) {
                    app.audit.addEvidence(Evidence(sessionId = id, action = "session", target = task.target.packageName,
                        expected = "Live authorized session", observed = "Runtime, permission, or storage failure", state = "failed"))
                    transition(Phase.FAILED, "Runtime, permission, or storage failure")
                }
            }
        }
    }

    private suspend fun runLoop(ticket: Long, id: String, task: TaskConfig,
        access: AgentAccessibilityService, local: ModelAdapter
    ) {
        val planner = Planner(local)
        var identicalFailures = 0
        var duplicateKey = ""
        var fallback = false
        var retries = 0
        var injectionLogged = false
        val budget = PlanningBudget(task.maximumActions)
        while (true) {
            val pass = budget.next(step, finalProof != null) ?: break
            val completionProof = if (pass == PlanningPass.VERIFY_COMPLETION) finalProof else null
            active(ticket, access)
            val issued = access.capture(task.target.packageName)
            val screen = issued.snapshot
            if (!matches(screen, task) || screen.sensitive || screen.obscured) {
                transition(Phase.PAUSED, "Open the authorized, unlocked app and resume", cancel = false)
                return
            }
            val shouldCapture = task.target.fixture && (retries > 0 || screen.controls.none { it.clickable || it.editable }) &&
                (task.ocr || local.acceptsImages)
            val image = if (shouldCapture) Capture.read(access, screen, task.ocr) else null
            val injectionDetected = screen.controls.any { ScreenData.looksLikeInstruction(it.label) } ||
                image?.text?.let(ScreenData::looksLikeInstruction) == true
            if (!injectionLogged && injectionDetected) {
                log(id, "screen text", screen.packageName, "Untrusted UI input",
                    "Instruction-like text omitted from model labels", "unavailable", false)
                injectionLogged = true
            }
            val plan = try {
                withTimeout(90_000) {
                    planner.plan(task.objective, screen, task.target.packageName, previous,
                        image?.jpeg?.takeIf { local.acceptsImages && !injectionDetected }, image?.text.orEmpty(),
                        image?.let { "Image pixels map to screen X=${it.originX}+x*${it.scaleX}, Y=${it.originY}+y*${it.scaleY}." }.orEmpty(),
                        task.target.fixture, completionProof)
                }
            } catch (timeout: TimeoutCancellationException) {
                local.cancel()
                throw timeout
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                previous = "Model response was malformed or unavailable"
                log(id, "plan", task.target.packageName, "Schema v1", previous, "failed", retries > 0)
                if (++retries >= 3) break
                continue
            }
            active(ticket, access)
            val live = access.capture(task.target.packageName)
            val action = plan.actions.single()
            val actionName = action.javaClass.simpleName
            val proof = plan.expectedResult
            if (!pass.allows(action)) {
                log(id, actionName, screen.packageName, proof.proof.name,
                    "Action limit reached; only completion verification remains", "failed", false)
                break
            }
            val risk = if (matches(live.snapshot, task)) Policy.authorize(plan, screen, live.snapshot, task.target)
                else Decision.Block("The authorized window is no longer active")
            if (risk is Decision.Block) {
                previous = risk.reason
                log(id, actionName, screen.packageName, proof.proof.name, previous, "failed", retries > 0)
                if (++retries >= 3) break
                continue
            }
            if (risk == Decision.ConfirmArchive && action is Action.Operation) {
                if (approvedArchive != action.name) {
                    archivePending = action.name
                    transition(Phase.PAUSED, "Review the recoverable archive request", cancel = false)
                    view.value = view.value.copy(archiveRequest = action.name)
                    return
                }
                approvedArchive = null
            }
            when (action) {
                Action.Stop -> {
                    transition(Phase.STOPPED, "Local planner stopped")
                    return
                }
                is Action.AskUser -> {
                    val question = AgentAccessibilityService.redact(action.question.take(160))
                    log(id, actionName, screen.packageName, "Owner clarification", "Model requested clarification", "unavailable", false)
                    transition(Phase.PAUSED, question.ifBlank { "Clarification required" })
                    view.value = view.value.copy(asksOwner = true)
                    return
                }
                Action.Finish -> {
                    val admissible = proof == finalProof && proof.proof in setOf(Proof.VISIBLE_LABEL, Proof.FOLDER_EXISTS, Proof.ARCHIVE_EXISTS)
                    if (admissible && verify(proof, live.snapshot, live.snapshot, task, false)) {
                        log(id, actionName, screen.packageName, proof.proof.name, "Prior verified result is still observable", "verified", false)
                        transition(Phase.FINISHED, "Verified completion")
                        return
                    }
                    previous = "Finish requires an independently verified result from a previous action"
                    log(id, actionName, screen.packageName, proof.proof.name, previous, "failed", retries > 0)
                    if (++retries >= 3) break
                    continue
                }
                else -> Unit
            }

            val sameFailed = duplicateKey == "${screen.controls.hashCode()}:${action.hashCode()}"
            val useFallback = task.target.fixture && sameFailed && fallback && action is Action.SelectControl
            log(id, actionName, screen.packageName, proof.proof.name, "Awaiting dispatch and verification", "attempted", sameFailed)
            // Persistence can suspend. Revalidate the window and cancellation immediately before execution.
            active(ticket, access)
            val dispatchFrame = access.capture(task.target.packageName)
            val dispatchRisk = Policy.authorize(plan, screen, dispatchFrame.snapshot, task.target)
            if (!matches(dispatchFrame.snapshot, task) || dispatchRisk != risk) {
                previous = "The window changed before dispatch"
                log(id, actionName, screen.packageName, proof.proof.name, previous, "unavailable", sameFailed)
                continue
            }
            step++
            view.value = view.value.copy(step = step, action = actionName, packageName = task.target.label,
                rationale = AgentAccessibilityService.redact(plan.rationale), message = "Checking observable result")
            val accepted = dispatch(ticket, action, access, dispatchFrame, task, useFallback)
            if (accepted && action !is Action.Wait && action != Action.Screenshot && action !is Action.Operation) {
                waitForUpdate(access, dispatchFrame.snapshot.screenRevision, 1_400)
            }
            active(ticket, access)
            val after = access.capture(task.target.packageName).snapshot
            val verified = accepted && verify(proof, screen, after, task, action == Action.Screenshot)
            previous = if (verified) "Verified ${proof.proof.name}" else "Expected ${proof.proof.name}; evidence unavailable or different"
            log(id, actionName, screen.packageName, proof.proof.name, previous, if (verified) "verified" else "failed", sameFailed)
            if (verified) {
                finalProof = proof.takeIf {
                    (it.proof == Proof.VISIBLE_LABEL && !screen.hasLabel(it.value) && action !is Action.Wait) ||
                        (it.proof == Proof.FOLDER_EXISTS && action is Action.Operation &&
                            action.operation == FileOperation.CREATE_FOLDER && action.name == it.value) ||
                        (it.proof == Proof.ARCHIVE_EXISTS && action is Action.Operation &&
                            action.operation == FileOperation.ARCHIVE && action.name == it.value)
                }
                retries = 0
                identicalFailures = 0
                fallback = false
            } else {
                retries++
                identicalFailures = if (sameFailed) identicalFailures + 1 else 1
                duplicateKey = "${screen.controls.hashCode()}:${action.hashCode()}"
                // Do not blindly repeat a gesture accepted by Android, or an archive with unknown outcome.
                fallback = !accepted && action is Action.SelectControl && access.revision.value == screen.screenRevision &&
                    !screen.keyboardVisible
                if ((sameFailed && identicalFailures >= 3) || retries >= 5 || action is Action.Operation) break
                if (accepted && screen.sameSurface(after) && action !is Action.Wait && action != Action.Screenshot) {
                    transition(Phase.PAUSED, "Check the last action's outcome before resuming")
                    return
                }
            }
        }
        transition(Phase.FAILED, "Stopped at the configured action or recovery limit")
    }

    private suspend fun dispatch(ticket: Long, action: Action, access: AgentAccessibilityService,
        frame: AgentAccessibilityService.Frame, task: TaskConfig, fallback: Boolean
    ): Boolean {
        active(ticket, access)
        return when (action) {
            is Action.Wait -> { delay(action.milliseconds.toLong()); true }
            is Action.OpenApplication -> AndroidAdapters.launch(app, action.packageName)
            is Action.BrowserNavigate, Action.BrowserBack, Action.BrowserForward, Action.BrowserRefresh ->
                AndroidAdapters.browser(action)
            is Action.Operation -> {
                val success = app.files.execute(action.operation, action.name, task.projectTree)
                if (success && action.operation == FileOperation.ARCHIVE) archived = action.name
                success
            }
            Action.Screenshot -> Capture.read(access, frame.snapshot, false) != null
            is Action.SelectControl -> if (fallback) access.clickFallback(frame, action.control) else access.execute(action, frame)
            else -> access.execute(action, frame)
        }
    }

    private fun matches(snapshot: Snapshot, task: TaskConfig) =
        snapshot.packageName == task.target.packageName && (!task.target.fixture || AndroidAdapters.inLab(app, snapshot))

    private suspend fun verify(proof: Expectation, before: Snapshot, after: Snapshot, task: TaskConfig, screenshot: Boolean): Boolean {
        if (after.sensitive || after.obscured || !matches(after, task)) return false
        return when (proof.proof) {
            Proof.VISIBLE_LABEL -> after.hasLabel(proof.value)
            Proof.PACKAGE_VISIBLE -> proof.value == task.target.packageName
            Proof.SCREEN_CHANGED -> !before.sameSurface(after)
            Proof.FOLDER_EXISTS, Proof.ARCHIVE_EXISTS -> app.files.verify(proof.proof, proof.value, task.projectTree, archived)
            Proof.SNAPSHOT_AVAILABLE -> screenshot
        }
    }

    private suspend fun waitForUpdate(access: AgentAccessibilityService, revision: Long, timeout: Long) {
        withTimeoutOrNull(timeout) { access.revision.first { it != revision } }
        delay(220)
    }

    private suspend fun active(ticket: Long, access: AgentAccessibilityService) {
        coroutineContext.ensureActive()
        if (ticket != generation || access !== service || view.value.phase != Phase.RUNNING) throw CancellationException()
        if (access.locked() || !notification.available()) {
            interrupt("Screen locked or session notification disabled")
            throw CancellationException()
        }
    }

    private fun transition(phase: Phase, message: String, cancel: Boolean = false) {
        val id = view.value.id ?: return
        val persist = recorded
        generation++
        view.value = view.value.copy(phase = phase, message = message, archiveRequest = null)
        if (cancel) {
            val current = adapter
            job?.cancel()
            if (current != null) app.scope.launch(Dispatchers.IO) { current.cancel() }
        }
        if (phase == Phase.PAUSED) notification.show(id, message) else notification.clear()
        if (persist) app.scope.launch { app.audit.sessionState(id, phase.name.lowercase()) }
    }

    private suspend fun log(id: String, action: String, target: String, expected: String, observed: String,
        result: String, retry: Boolean
    ) = app.audit.addEvidence(Evidence(sessionId = id, action = action, target = target,
        expected = expected, observed = observed, state = result, retry = retry))
}
