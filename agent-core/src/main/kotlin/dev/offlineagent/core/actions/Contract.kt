package dev.offlineagent.core.actions

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
sealed interface Action {
    @Serializable @SerialName("screenshot") data object Screenshot : Action
    @Serializable @SerialName("tap") data class Tap(val x: Int, val y: Int) : Action
    @Serializable @SerialName("double_tap") data class DoubleTap(val x: Int, val y: Int) : Action
    @Serializable @SerialName("long_press") data class LongPress(val x: Int, val y: Int) : Action
    @Serializable @SerialName("swipe") data class Swipe(val x: Int, val y: Int, val endX: Int, val endY: Int) : Action
    @Serializable @SerialName("drag") data class Drag(val x: Int, val y: Int, val endX: Int, val endY: Int) : Action
    @Serializable @SerialName("type_text") data class TypeText(val control: Int, val text: String) : Action
    @Serializable @SerialName("scroll") data class Scroll(val control: Int, val forward: Boolean) : Action
    @Serializable @SerialName("select_control") data class SelectControl(val control: Int) : Action
    @Serializable @SerialName("open_application") data class OpenApplication(val packageName: String) : Action
    @Serializable @SerialName("focus_accessible_window") data class FocusWindow(val control: Int) : Action
    @Serializable @SerialName("back") data object Back : Action
    @Serializable @SerialName("home") data object Home : Action
    @Serializable @SerialName("recents") data object Recents : Action
    @Serializable @SerialName("wait") data class Wait(val milliseconds: Int) : Action
    @Serializable @SerialName("browser_navigate") data class BrowserNavigate(val page: Page) : Action
    @Serializable @SerialName("browser_back") data object BrowserBack : Action
    @Serializable @SerialName("browser_forward") data object BrowserForward : Action
    @Serializable @SerialName("browser_refresh") data object BrowserRefresh : Action
    @Serializable @SerialName("run_approved_operation") data class Operation(val operation: FileOperation, val name: String) : Action
    @Serializable @SerialName("ask_user") data class AskUser(val question: String) : Action
    @Serializable @SerialName("finish") data object Finish : Action
    @Serializable @SerialName("stop") data object Stop : Action
}

@Serializable enum class Page { INDEX, FORM }
@Serializable enum class FileOperation { CREATE_FOLDER, ARCHIVE }

@Serializable enum class Proof { SCREEN_CHANGED, VISIBLE_LABEL, PACKAGE_VISIBLE, FOLDER_EXISTS, ARCHIVE_EXISTS, SNAPSHOT_AVAILABLE }

@Serializable
data class Expectation(val proof: Proof, val value: String = "")

@Serializable
data class Plan(
    val version: Int,
    @SerialName("snapshot_id") val snapshotId: String,
    @SerialName("action_rationale") val rationale: String,
    val actions: List<Action>,
    @SerialName("expected_result") val expectedResult: Expectation
)

object Contract {
    val json = Json { classDiscriminator = "type" }

    fun parse(input: String): Plan {
        require(input.length in 2..12_000) { "Plan size out of bounds" }
        JsonReader(StringReader(input)).use {
            it.strictness = Strictness.STRICT
            inspect(it, 0)
            require(it.peek() == JsonToken.END_DOCUMENT) { "Extra JSON data" }
        }
        val objectValue = json.parseToJsonElement(input).jsonObject
        val action = objectValue.getValue("actions").jsonArray.single().jsonObject
        val version = objectValue.getValue("version").jsonPrimitive
        require(!version.isString && version.intOrNull == 1)
        for (field in listOf("x", "y", "endX", "endY", "control", "milliseconds")) {
            action[field]?.jsonPrimitive?.let { require(!it.isString && it.intOrNull != null) }
        }
        action["forward"]?.jsonPrimitive?.let { require(!it.isString && it.booleanOrNull != null) }
        val plan = json.decodeFromString<Plan>(input)
        require(plan.version == 1)
        require(plan.snapshotId.length in 1..80 && plan.rationale.length in 1..180)
        require(plan.actions.size == 1) { "Each snapshot authorizes one dispatch" }
        require(plan.expectedResult.value.length <= 160)
        val dispatched = plan.actions.single()
        if (dispatched is Action.AskUser) require(dispatched.question.length in 1..160)
        return plan
    }

    private fun inspect(reader: JsonReader, depth: Int) {
        require(depth <= 10) { "JSON nesting out of bounds" }
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val names = mutableSetOf<String>()
                while (reader.hasNext()) {
                    require(names.add(reader.nextName())) { "Duplicate JSON field" }
                    inspect(reader, depth + 1)
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) inspect(reader, depth + 1)
                reader.endArray()
            }
            JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> reader.nextNull()
            else -> error("Invalid JSON token")
        }
    }
}
