package app.owed

/** The apps whose notifications are pooled. To track another, add it here and in the manifest's <queries>. */
enum class Source(val pkg: String, val label: String) {
    MESSAGES("com.google.android.apps.messaging", "Messages"),
    INSTAGRAM("com.instagram.android", "Instagram"),
    DISCORD("com.discord", "Discord"),
    SLACK("com.Slack", "Slack"),
    LINKEDIN("com.linkedin.android", "LinkedIn");

    companion object {
        fun of(pkg: String) = entries.firstOrNull { it.pkg == pkg }
    }
}

enum class ChatState { PENDING, DONE, IGNORED }

/** One conversation. [waitingSince] is the oldest message not yet marked done. */
data class Chat(
    val key: String,
    val pkg: String,
    val title: String,
    val sender: String?,
    val preview: String,
    val isGroup: Boolean,
    val waitingSince: Long,
    val lastTime: Long,
    val count: Int,
    val state: ChatState,
    val changedAt: Long,
)

data class Msg(val sender: String?, val text: String, val time: Long, val mine: Boolean = false)

/** A notification reduced to what we need, with no Android types so the rules can be unit tested. */
data class Note(
    val key: String,
    val pkg: String,
    val channel: String,
    val title: String,
    val isGroup: Boolean,
    val messages: List<Msg>,
    /** True when Android or the app itself labels this notification as a message. */
    val looksLikeMessage: Boolean,
)

enum class SkipReason { NOT_A_MESSAGE, AUTOMATED, HIDDEN_BY_ANDROID }

/** A notification from a tracked app that was left out, kept briefly so mistakes can be corrected. */
data class Skipped(
    val key: String,
    val pkg: String,
    val channel: String,
    val title: String,
    val text: String,
    val time: Long,
    val reason: SkipReason,
)
