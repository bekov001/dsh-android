package app.dsh.mobile.data

import kotlinx.serialization.Serializable

/** One choice an agent offers. */
@Serializable
data class QuestionOption(val label: String, val description: String? = null)

/** One question of an `ask_user_question` call, as the host's `userQuestions` projection lists it. */
@Serializable
data class Question(
    val id: String,
    val question: String,
    val detail: String? = null,
    val header: String? = null,
    val options: List<QuestionOption> = emptyList(),
    val multiSelect: Boolean = false,
)

/**
 * A question call the agent is still waiting on, or still accepts a late answer for.
 * `state` is `open` while the tool call itself returns the answer, `continued`
 * once the agent moved on and the answer arrives as a new turn.
 */
@Serializable
data class PendingQuestion(val callId: String, val questions: List<Question>, val state: String = "open")

/** The answer to one question: picked option labels and an optional free-text one. */
@Serializable
data class QuestionAnswer(val id: String, val selected: List<String>, val custom: String? = null)

/** The `userQuestions` projection value. */
@Serializable
internal class QuestionsProjection(val active: List<PendingQuestion> = emptyList())

/** Something on the host worth telling the user about while they are not looking at that chat. */
sealed interface HostEvent {
    val sessionId: String

    /** A turn ended with a reply; `preview` is its start as the host clips it. */
    data class TurnFinished(override val sessionId: String, val preview: String) : HostEvent

    /** The agent asked something and waits for an answer. */
    data class QuestionAsked(override val sessionId: String, val callId: String, val question: String) : HostEvent
}
