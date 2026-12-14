package dev.offlineagent

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dev.offlineagent.core.speech.ZoeySpeaker
import dev.offlineagent.core.speech.speechSegments
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One model and playback channel for the overlay, task console and chat. */
class ZoeyVoice(private val app: AgentApp) {
    private val preferences = app.getSharedPreferences("zoey-voice", Context.MODE_PRIVATE)
    var speaker by mutableStateOf(ZoeySpeaker.restore(preferences.getInt("speaker", 3)))
        private set
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private var model: OfflineTts? = null // Only access on worker.
    private var playback: Job? = null
    private var release: Job? = null
    private var owner by mutableStateOf<Any?>(null)

    fun isSpeakingFor(caller: Any) = owner === caller

    @MainThread fun select(value: ZoeySpeaker) {
        speaker = value
        preferences.edit().putInt("speaker", value.id).apply()
    }

    @MainThread fun stop(caller: Any) {
        if (owner !== caller) return
        playback?.cancel()
        playback = null
        owner = null
        releaseAfterIdle()
    }

    @MainThread fun speak(caller: Any, text: String, onFinished: () -> Unit = {}) {
        playback?.cancel()
        release?.cancel()
        owner = caller
        val speakerId = speaker.id
        playback = app.scope.launch {
            try {
                withContext(worker) {
                    val engine = model ?: loadModel().also { model = it }
                    for (part in speechSegments(text)) {
                        ensureActive()
                        val audio = engine.generate(part, sid = speakerId, speed = 1f)
                        ensureActive()
                        if (audio.samples.isNotEmpty()) play(audio)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled // A cancelled prompt must never open the microphone.
            } catch (_: Exception) {
                unavailable()
            } catch (_: LinkageError) {
                unavailable()
            }
            ensureActive()
            owner = null
            playback = null
            releaseAfterIdle()
            onFinished()
        }
    }

    private fun unavailable() {
        Toast.makeText(app, "Zoey’s voice is unavailable. You can still use text.", Toast.LENGTH_LONG).show()
    }

    private fun releaseAfterIdle() {
        release?.cancel()
        release = app.scope.launch {
            delay(120_000)
            withContext(worker) {
                model?.release()
                model = null
            }
        }
    }

    private fun loadModel(): OfflineTts {
        // eSpeak needs a filesystem path. Stage atomically so a killed first launch
        // cannot leave half an installation. The weights remain in the APK.
        val root = app.noBackupFilesDir.resolve("phonemes-kokoro-72c34723")
        if (!root.isDirectory) {
            val stage = app.noBackupFilesDir.resolve("phonemes-staging")
            stage.deleteRecursively()
            check(stage.mkdirs())
            ZipInputStream(app.assets.open("zoey/phonemes.zip")).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val file = stage.resolve(entry.name).canonicalFile
                    check(file.toPath().startsWith(stage.canonicalFile.toPath()))
                    file.parentFile?.mkdirs()
                    file.outputStream().use { zip.copyTo(it) }
                }
            }
            check(stage.resolve("en_dict").isFile && stage.resolve("phondata").isFile)
            check(stage.renameTo(root))
        }
        val kokoro = OfflineTtsKokoroModelConfig(
            model = "zoey/model.int8.onnx", voices = "zoey/voices.bin",
            tokens = "zoey/tokens.txt", lexicon = "zoey/lexicon-us-en.txt",
            dataDir = root.absolutePath
        )
        val config = OfflineTtsConfig(model = OfflineTtsModelConfig(kokoro = kokoro, numThreads = 2))
        return OfflineTts(app.assets, config)
    }

    private suspend fun play(audio: GeneratedAudio) {
        val samples = audio.samples
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(audio.sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Float.SIZE_BYTES)
            .build()
        try {
            check(track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) == samples.size)
            track.play()
            // Do not start speech recognition before the prompt has drained.
            val duration = samples.size * 1000L / audio.sampleRate
            check(withTimeoutOrNull(duration + 2_000) {
                while (track.playbackHeadPosition < samples.size) delay(25)
                true
            } == true)
        } finally {
            track.release()
        }
    }
}
