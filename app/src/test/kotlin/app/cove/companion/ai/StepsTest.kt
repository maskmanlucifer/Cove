package app.cove.companion.ai

import app.cove.companion.ai.model.AiError
import app.cove.companion.ai.model.AiResult
import app.cove.companion.ai.model.StepsItem
import app.cove.companion.ai.model.StepsRequest
import app.cove.companion.ai.prompt.PromptLimits
import app.cove.companion.ai.prompt.StepsPrompt
import app.cove.companion.ai.provider.cloud.CloudGateway
import app.cove.companion.ai.provider.cloud.CloudProvider
import app.cove.companion.ai.schema.StepsSchema
import app.cove.companion.feature.today.ActionGroup
import app.cove.companion.feature.today.ActionItem
import app.cove.companion.feature.today.CardSteps
import app.cove.companion.feature.today.mergeSteps
import app.cove.companion.feature.today.stepsKey
import app.cove.companion.data.local.entity.EventEntity
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsTest {
    @Test fun `prompt holds titles and times only, and fits the on-device model`() {
        assertEquals(
            """{"items":[{"title":"File \"tax\""},{"title":"Dentist","time":"4:00 pm"}]}""",
            StepsPrompt.user(StepsRequest(listOf(StepsItem(" File \"tax\" "), StepsItem("Dentist", "4:00 pm")))),
        )
        val full = StepsRequest(List(StepsRequest.MAX_BATCH) { StepsItem("x".repeat(500), "10:00 am") })
        assertTrue(StepsPrompt.nano(full)!!.length <= PromptLimits.NANO_MAX_PROMPT_CHARS)
    }

    @Test fun `reply is cleaned and capped`() {
        val raw = "```json\n{\"steps\":[[\" Find  form \",\"Fill it\",\"\",\"Fill it\",\"Send it\",\"Celebrate\"],[],[\"Buy milk\"]]}\n```"
        assertEquals(listOf(listOf("Find form", "Fill it", "Send it"), emptyList(), emptyList()), StepsSchema.parse(raw, 3))
    }

    @Test fun `reply that breaks the contract is refused`() {
        listOf("nonsense", "{}", """{"steps":[["a","b"]]}""", """{"steps":["a","b"]}""", """{"steps":[[1,2],[]]}""", """{"steps":[[{"x":1}],[]]}""")
            .forEach { assertNull(it, StepsSchema.parse(it, 2)) }
    }

    @Test fun `cloud answer is validated`() = runBlocking {
        fun provider(reply: String?) = CloudProvider("gemini", "API key") {
            object : CloudGateway {
                override val enabled = true
                override suspend fun parseIntent(transcript: String, now: String, zone: String, todoCategories: List<String>): String? = null
                override suspend fun makeSteps(system: String, user: String) = reply
            }
        }
        val one = StepsRequest(listOf(StepsItem("Plan trip")))
        assertEquals(listOf(listOf("Pick dates", "Book train")), provider("""{"steps":[["Pick dates","Book train"]]}""").steps(one).valueOrNull())
        assertEquals(AiError.InvalidOutput, (provider("""{"steps":[]}""").steps(one) as AiResult.Failed).error)
        assertTrue(provider(null).steps(one) is AiResult.Failed)
    }

    @Test fun `event steps start again each day, to-do steps stay, and old ones are dropped`() {
        val day = LocalDate.of(2026, 10, 6)
        val event = ActionItem("event:1", "Gym", ActionGroup.Soon, "Now", event = EventEntity("1", "Gym", 0, null))
        val todo = ActionItem("todo:1", "Tax", ActionGroup.Anytime, "Any time today", todoId = "1")
        assertTrue(stepsKey(event, day) != stepsKey(event, day.plusDays(1)))
        assertEquals(stepsKey(todo, day), stepsKey(todo, day.plusDays(1)))
        fun card(age: Long) = CardSteps("t", day.minusDays(age).toEpochDay(), emptyList())
        assertEquals(setOf("fresh", "new"), mergeSteps(mapOf("fresh" to card(30), "old" to card(31)), mapOf("new" to card(0)), day).keys)
    }
}
