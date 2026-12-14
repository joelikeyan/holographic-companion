package dev.offlineagent.core.speech

// IDs in the pinned Kokoro v1.0 speaker table.
enum class ZoeySpeaker(val id: Int, val label: String) {
    HEART(3, "Heart"), BELLA(2, "Bella"), SARAH(9, "Sarah");

    companion object {
        fun restore(id: Int) = entries.firstOrNull { it.id == id } ?: HEART
    }
}

/** Bound each synthesis call, including long replies without punctuation. */
fun speechSegments(message: String): Sequence<String> = sequence {
    val text = message.trim().replace(Regex("\\s+"), " ")
    var start = 0
    while (start < text.length) {
        var end = minOf(start + 180, text.length)
        if (end < text.length) {
            val sentence = text.lastIndexOfAny(listOf(". ", "! ", "? "), end - 1)
            val space = text.lastIndexOf(' ', end)
            end = when {
                sentence >= start -> sentence + 1
                space > start -> space
                text[end - 1].isHighSurrogate() -> end - 1
                else -> end
            }
        }
        yield(text.substring(start, end))
        start = end
        while (start < text.length && text[start] == ' ') start++
    }
}
