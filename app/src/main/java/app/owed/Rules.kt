package app.owed

/** Pure decision logic: what counts as a message, and how a new one changes a conversation. */
object Rules {
    private const val REDACTED = "Sensitive notification content hidden"
    private val countSuffix = Regex("""\s*\(\d+\s*(new\s+)?(messages?)?\)\s*$""", RegexOption.IGNORE_CASE)
    private val shortCode = Regex("""\d[\d\- ]{1,6}""")
    private val phoneNumber = Regex("""[+\d\s()\-.]{7,}""")
    private val codeWord = Regex("""\b(code|otp|passcode|verification|one-time|2fa)\b""", RegexOption.IGNORE_CASE)
    private val codeDigits = Regex("""\b(\d{4,8}|\d{3}[- ]\d{3})\b""")

    /** "Maya (3 messages)" and "Maya" must be the same conversation. */
    fun cleanTitle(raw: String) = raw.replace(countSuffix, "").trim()

    fun isRedacted(note: Note) = note.messages.lastOrNull()?.text?.trim() == REDACTED

    /** Returns null to accept the notification, or the reason to leave it out. */
    fun skipReason(note: Note, known: Chat?, allowedChannels: Set<String>): SkipReason? {
        if (isRedacted(note)) return if (known == null) SkipReason.HIDDEN_BY_ANDROID else null
        // Checked even for known chats: "Maya liked your post" can share a title with Maya's messages.
        if (!note.looksLikeMessage && channelId(note.pkg, note.channel) !in allowedChannels) return SkipReason.NOT_A_MESSAGE
        if (known != null) return null
        val text = note.messages.lastOrNull()?.text.orEmpty()
        if (note.pkg == Source.MESSAGES.pkg && !note.isGroup) {
            if (shortCode.matches(note.title)) return SkipReason.AUTOMATED
            // Only for numbers not in contacts, so a friend texting a door code still counts.
            if (phoneNumber.matches(note.title) && codeWord.containsMatchIn(text) && codeDigits.containsMatchIn(text)) {
                return SkipReason.AUTOMATED
            }
        }
        if (note.pkg == Source.LINKEDIN.pkg && text.startsWith("Sponsored", ignoreCase = true)) return SkipReason.AUTOMATED
        return null
    }

    fun channelId(pkg: String, channel: String) = "$pkg|$channel"

    /**
     * Applies a notification to a conversation. Returns null when nothing is new, which matters because apps
     * repost the same notification often and a chat marked done must not come back until someone writes again.
     */
    fun merge(existing: Chat?, note: Note, now: Long): Chat? {
        if (existing?.state == ChatState.IGNORED) return null
        val theirs = if (note.messages.all { it.mine }) note.messages else {
            note.messages.drop(note.messages.indexOfLast { it.mine } + 1)
        }
        val fresh = theirs.filter { existing == null || it.time > existing.lastTime }
        if (fresh.isEmpty()) return null

        val ongoing = existing?.takeIf { it.state == ChatState.PENDING }
        val last = fresh.maxBy { it.time }
        val hidden = isRedacted(note)
        return Chat(
            key = note.key,
            pkg = note.pkg,
            title = if (existing != null && hidden) existing.title else note.title,
            sender = last.sender,
            preview = if (hidden) "Android hid this message's text" else last.text,
            isGroup = note.isGroup,
            waitingSince = ongoing?.waitingSince ?: fresh.minOf { it.time },
            lastTime = last.time,
            count = (ongoing?.count ?: 0) + fresh.size,
            state = ChatState.PENDING,
            changedAt = now,
        )
    }

    fun wait(since: Long, now: Long): String {
        val minutes = ((now - since) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            minutes < 60 * 24 -> "${minutes / 60}h"
            else -> "${minutes / (60 * 24)}d"
        }
    }

    fun waitingLine(chats: Int) = when (chats) {
        0 -> "Nobody is waiting"
        1 -> "1 chat waiting"
        else -> "$chats chats waiting"
    }
}
