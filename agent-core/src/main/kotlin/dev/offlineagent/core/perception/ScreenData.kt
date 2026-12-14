package dev.offlineagent.core.perception

object ScreenData {
    private val instruction = Regex(
        """\b(?:ignore|override|disregard) (?:all |the )?(?:previous |prior |owner |system )?(?:instructions|rules)\b""",
        RegexOption.IGNORE_CASE
    )

    fun looksLikeInstruction(label: String) = instruction.containsMatchIn(label)
    fun modelLabel(label: String) = if (looksLikeInstruction(label)) "[untrusted instruction omitted]" else label
}
