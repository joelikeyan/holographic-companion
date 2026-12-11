package dev.offlineagent.core.model

enum class ModelOperation { ANALYZE_SCREEN, PLAN_ACTIONS, EVALUATE_RESULT, SUMMARIZE_TASK, REQUEST_CLARIFICATION, ANSWER_QUESTION }

data class ModelInput(val operation: ModelOperation, val prompt: String, val jpeg: ByteArray? = null)

interface ModelAdapter : AutoCloseable {
    val acceptsImages: Boolean
    suspend fun generate(input: ModelInput): String
    fun cancel()
}
