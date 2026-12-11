package dev.offlineagent.model

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import android.provider.OpenableColumns
import dev.offlineagent.core.actions.Action
import dev.offlineagent.core.actions.Contract
import dev.offlineagent.core.model.ModelInput
import dev.offlineagent.core.model.ModelOperation
import dev.offlineagent.memory.AuditDao
import dev.offlineagent.memory.Probe
import dev.offlineagent.runtime.LiteRtAdapter
import java.io.File
import java.security.MessageDigest
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Models(private val context: Context, private val audit: AuditDao) {
    private val models = context.filesDir.resolve("models").apply { mkdirs() }
    private val nativeLock = Mutex()
    private val digestPattern = Regex("[0-9a-f]{64}")

    suspend fun import(uri: Uri): Pair<String, String> = withContext(Dispatchers.IO) {
        val info = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        val label = info?.use {
            check(it.moveToFirst())
            val size = if (it.isNull(1)) null else it.getLong(1)
            require(size == null || size in 1..MAX_BYTES)
            require(size == null || size < models.usableSpace - RESERVE_BYTES) { "Insufficient storage" }
            it.getString(0).take(100)
        } ?: error("Model provider did not return a filename")
        require(label.endsWith(".litertlm", ignoreCase = true)) { "Select a LiteRT-LM .litertlm file" }
        val digest = MessageDigest.getInstance("SHA-256")
        val temp = File.createTempFile("import-", ".part", models)
        try {
            var total = 0L
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_BYTES && models.usableSpace > RESERVE_BYTES)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(total > 0)
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            val destination = file(id)
            if (!destination.exists()) check(temp.renameTo(destination))
            id to label
        } finally {
            temp.delete()
        }
    }

    suspend fun <T> withAdapter(digest: String, vision: Boolean, block: suspend (LiteRtAdapter) -> T): T =
        nativeLock.withLock {
            val artifact = file(digest)
            check(artifact.isFile) { "Selected model file is unavailable" }
            val available = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            check(!available.lowMemory && available.availMem > artifact.length() + RESERVE_BYTES) { "Insufficient RAM for this model" }
            val cache = context.cacheDir.resolve("litert").apply { mkdirs() }
            LiteRtAdapter(artifact, cache, vision).use { adapter ->
                adapter.initialize()
                block(adapter)
            }
        }

    suspend fun probe(digest: String, label: String, visionFixture: ByteArray?): Probe {
        val power = context.getSystemService(PowerManager::class.java)
        val battery = context.getSystemService(BatteryManager::class.java)
        val before = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        var pss = 0
        var valid = 0
        var attempts = 0
        var hits = 0
        var elapsed = 0L
        var status = "unsupported"
        val start = android.os.SystemClock.elapsedRealtime()
        try {
            elapsed = measureTimeMillis {
                withTimeout(180_000) {
                    coroutineScope {
                        val sampler = launch(Dispatchers.Default) {
                            while (true) {
                                pss = maxOf(pss, Debug.getPss().coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                                delay(300)
                            }
                        }
                        try {
                            withAdapter(digest, visionFixture != null) { adapter ->
                                listOf(2, 7, 9).forEach { target ->
                                    attempts++
                                    val raw = adapter.generate(ModelInput(ModelOperation.PLAN_ACTIONS, """
                                        Choose control $target. Output only this JSON object with the selected control:
                                        {"version":1,"snapshot_id":"probe","action_rationale":"Visible target","actions":[{"type":"select_control","control":$target}],"expected_result":{"proof":"VISIBLE_LABEL","value":"Saved"}}
                                    """.trimIndent()))
                                    runCatching { Contract.parse(raw) }.getOrNull()?.let { plan ->
                                        valid++
                                        if (plan.snapshotId == "probe" && plan.actions.single() == Action.SelectControl(target)) hits++
                                    }
                                }
                                if (visionFixture != null) {
                                    val result = adapter.generate(ModelInput(
                                        ModelOperation.ANALYZE_SCREEN, "Read the number inside the image. Reply with only the number.", visionFixture
                                    ))
                                    check(result.trim() == "4281") { "Vision probe did not read the fixture" }
                                }
                            }
                        } finally {
                            sampler.cancel()
                        }
                    }
                }
            }
            status = if (hits == 3) "probe passed" else "probe failed"
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            status = "timed out"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            status = "runtime or model unsupported"
        } catch (_: LinkageError) {
            status = "native runtime unavailable"
        }
        val result = Probe(digest, label, visionFixture != null, elapsed.takeIf { it > 0 }
            ?: (android.os.SystemClock.elapsedRealtime() - start), pss, power.currentThermalStatus,
            before, battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY), status, valid, attempts, hits)
        audit.saveProbe(result)
        return result
    }

    private fun file(id: String): File {
        require(digestPattern.matches(id))
        return models.resolve("$id.litertlm")
    }

    companion object {
        private const val MAX_BYTES = 8L * 1024 * 1024 * 1024
        private const val RESERVE_BYTES = 512L * 1024 * 1024
    }
}
