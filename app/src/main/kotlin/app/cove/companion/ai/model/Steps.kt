package app.cove.companion.ai.model

/** One of today's items to break into steps: its [title] and, for something with a time, that [time] ("4:00 pm"). Nothing else is sent. */
data class StepsItem(val title: String, val time: String? = null)

/** One batch of [items]; answers refer to items by position. */
data class StepsRequest(val items: List<StepsItem>) {
    companion object {
        /** Most items in one request, so the reply fits Gemini Nano's output cap; callers split bigger lists. */
        const val MAX_BATCH = 4

        /** Most steps kept for one item. */
        const val MAX_STEPS = 3
    }
}
