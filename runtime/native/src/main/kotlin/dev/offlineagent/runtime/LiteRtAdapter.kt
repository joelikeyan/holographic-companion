package dev.offlineagent.runtime

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import dev.offlineagent.core.model.ModelAdapter
import dev.offlineagent.core.model.ModelInput
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class LiteRtAdapter(
    model: File,
    cache: File,
    override val acceptsImages: Boolean
) : ModelAdapter {
    private val engine = Engine(
        EngineConfig(
            modelPath = model.absolutePath,
            backend = Backend.CPU(),
            visionBackend = if (acceptsImages) Backend.CPU() else null,
            maxNumTokens = 4096,
            cacheDir = cache.absolutePath
        )
    )
    @Volatile private var conversation: Conversation? = null

    suspend fun initialize() = withContext(Dispatchers.IO) { engine.initialize() }

    override suspend fun generate(input: ModelInput): String = withContext(Dispatchers.IO) {
        check(input.jpeg == null || acceptsImages)
        val contents = Contents.of(buildList {
            add(Content.Text(input.prompt))
            input.jpeg?.let { add(Content.ImageBytes(it)) }
        })
        engine.createConversation(ConversationConfig(automaticToolCalling = false)).use { current ->
            conversation = current
            try {
                val output = StringBuilder()
                current.sendMessageAsync(contents).collect { message ->
                    ensureActive()
                    message.contents.contents.filterIsInstance<Content.Text>().forEach { output.append(it.text) }
                    check(output.length <= 12_000) { "Model output exceeded limit" }
                }
                output.toString()
            } finally {
                conversation = null
            }
        }
    }

    override fun cancel() {
        runCatching { conversation?.cancelProcess() }
    }

    override fun close() = engine.close()
}
