package app.cove.companion.ai.schema

import app.cove.companion.ai.model.StepsRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The contract for steps: `{"steps":[[...],[...]]}`, one list of short strings per item. */
object StepsSchema {
    private const val MAX_CHARS = 80

    /** The steps in [raw] for [count] items, or null when the reply breaks the contract. A lone step only repeats the item, so it counts as none. */
    fun parse(raw: String, count: Int): List<List<String>>? {
        val obj = runCatching { Json.parseToJsonElement(Unfence.of(raw)) as? JsonObject }.getOrNull() ?: return null
        val lists = obj["steps"] as? JsonArray ?: return null
        if (lists.size != count) return null
        return lists.map { e ->
            val steps = (e as? JsonArray ?: return null).map { s ->
                val p = s as? JsonPrimitive ?: return null
                if (!p.isString) return null
                p.content.replace(Regex("\\s+"), " ").trim()
            }
            steps.filter { it.isNotEmpty() && it.length <= MAX_CHARS }.distinct().take(StepsRequest.MAX_STEPS).takeIf { it.size > 1 }.orEmpty()
        }
    }
}
