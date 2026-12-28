package app.cove.companion.ai

import app.cove.companion.ai.model.AdviceRequest
import app.cove.companion.ai.model.AiResult
import app.cove.companion.ai.model.BriefInput
import app.cove.companion.ai.model.BriefLines
import app.cove.companion.ai.model.CategoryRequest
import app.cove.companion.ai.model.CategorySuggestion
import app.cove.companion.ai.model.CloudCheck
import app.cove.companion.ai.model.IntentContext
import app.cove.companion.ai.model.ParsedIntents
import app.cove.companion.ai.model.SamePair
import app.cove.companion.ai.model.SpeechEngineInfo
import app.cove.companion.ai.model.SpeechSession
import app.cove.companion.ai.model.StepsItem
import app.cove.companion.ai.model.Summary
import app.cove.companion.ai.model.TypedSession
import app.cove.companion.ai.model.VoiceIntent
import java.io.File

/**
 * The only AI type feature code depends on (`AppContainer.ai`). Capability-oriented: callers say what they need
 * and get a typed answer with provenance; which model, phone or cloud, produced it is the router's business.
 *
 * Privacy is built in. Journal-grade capabilities ([captionImage], [summarize], [embed]) only run on the phone
 * and are never sent to a cloud provider. See `docs/AI.md`.
 */
interface AiService {
    /** Understands a voice [transcript]: rules first, then Gemini Nano, then the cloud. */
    suspend fun parseIntent(transcript: String, context: IntentContext = IntentContext()): AiResult<ParsedIntents>

    /** Likely readings of a half-heard [text], from rules only (frame 19). */
    fun guessIntents(text: String): List<VoiceIntent>

    /** The optional generated intro and thought of the morning brief; [BriefInput] must hold non-journal facts only. */
    suspend fun composeBriefLines(facts: BriefInput): AiResult<BriefLines>

    /**
     * A microphone session that fails over between recognizers by itself. Never null: when no recognizer can work, the
     * session ends with a [app.cove.companion.ai.model.SpeechEvent.Failure] saying why (offer typing).
     */
    suspend fun openSpeech(): SpeechSession

    /** Every microphone engine with its availability and details, for the Voice check sheet. */
    suspend fun speechEngines(): List<SpeechEngineInfo>

    /** A session on exactly one engine ([id] as in [speechEngines]), without failover, for the Voice check sheet; null if unknown. */
    fun openSpeechEngine(id: String): SpeechSession?

    /** A session fed by the keyboard instead of the microphone. */
    fun openTyped(): TypedSession

    /** One sentence describing the photo in [file]. On-device only. */
    suspend fun captionImage(file: File): AiResult<String>

    /** Sentence, tags and mood for a journal [text]. On-device only. */
    suspend fun summarize(text: String): AiResult<Summary>

    /** A vector for [text], for semantic search. On-device only. */
    suspend fun embed(text: String): AiResult<FloatArray>

    /**
     * Files up to [CategoryRequest.MAX_BATCH] expense [notes] under the user's [categories] (names). Everyday data:
     * only scrubbed note text and category names are sent. Manual use only: never call from a worker or automatically.
     * Suggestions refer to notes by position; nothing is changed by this call.
     */
    suspend fun suggestCategories(notes: List<String>, categories: List<String>): AiResult<List<CategorySuggestion>>

    /**
     * One-sentence second opinion on today's weight for a lift. Everyday data (lift name and recent sessions), manual use
     * only (the "Ask Cove" link); rules always answer first in the app, this never changes a weight by itself.
     */
    suspend fun adviseWorkout(request: AdviceRequest): AiResult<String>

    /**
     * Drafts for text no rule understood, built from the dates, amounts, phone numbers and the like a small model on this
     * phone finds in it. Empty when the setting is off, the model is not ready yet, or nothing clear was found. On-device only.
     */
    suspend fun readDetails(text: String): List<VoiceIntent> = emptyList()

    /**
     * For each of [pairs] (at most [app.cove.companion.ai.model.SameRequest.MAX_BATCH]), whether the payment found in a
     * message repeats the expense it is paired with. Everyday data: only names and local times are sent, never amounts or
     * message text. Fails with [app.cove.companion.ai.model.AiError.NeedsConfig] when no cloud model is set up.
     */
    suspend fun samePayments(pairs: List<SamePair>): AiResult<List<Boolean>>

    /**
     * Small steps for each of [items] (at most [app.cove.companion.ai.model.StepsRequest.MAX_BATCH]), in order; an empty
     * list means the item is already one action. Everyday data, manual use only (the "Break into steps" button): only
     * titles and times are sent, never notes or places.
     */
    suspend fun makeSteps(items: List<StepsItem>): AiResult<List<List<String>>>

    /** What each capability can use right now and why not, for settings screens. */
    suspend fun status(): AiStatus

    /** "Test connection" for the cloud language model with [apiKey] on [model]; never contains the key. */
    suspend fun testCloud(apiKey: String, model: String): CloudCheck
}
