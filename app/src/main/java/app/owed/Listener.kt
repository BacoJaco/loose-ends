package app.owed

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.ComponentName
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Receives every notification Android shows; anything outside [Source] is dropped immediately. */
class Listener : NotificationListenerService() {

    override fun onListenerConnected() {
        runCatching { activeNotifications }.getOrNull()?.sortedBy { it.postTime }?.forEach(::take)
    }

    override fun onListenerDisconnected() {
        requestRebind(ComponentName(this, Listener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = take(sbn)

    private fun take(sbn: StatusBarNotification) {
        val source = Source.of(sbn.packageName) ?: return
        val n = sbn.notification
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        if (n.category in notMessages) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 && !isOnlyCopy(sbn)) return
        // One badly formed notification must not take the listener down.
        val note = runCatching { NoteParser.parse(sbn, source) }.getOrNull() ?: return
        n.contentIntent?.let { ChatLinks.put(note.key, it) }
        (application as OwedApp).store.receive(note)
    }

    /** Summaries repeat their children, so they only count when they carry messages and have no children. */
    private fun isOnlyCopy(sbn: StatusBarNotification): Boolean {
        if (!sbn.notification.extras.containsKey(Notification.EXTRA_MESSAGES)) return false
        val active = runCatching { activeNotifications }.getOrNull() ?: return true
        return active.none { it.groupKey == sbn.groupKey && it.key != sbn.key }
    }

    private companion object {
        val notMessages = setOf(
            Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE, Notification.CATEGORY_ALARM,
        )
    }
}

/** Links that open the exact chat. Android does not let these be saved, so they last only while the app is running. */
object ChatLinks {
    private val links = object : LinkedHashMap<String, PendingIntent>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, PendingIntent>) = size > 300
    }
    @Synchronized fun put(key: String, link: PendingIntent) { links[key] = link }
    @Synchronized fun get(key: String): PendingIntent? = links[key]
}

object NoteParser {
    private val senderPrefix = Regex("""^([^:\n]{1,40}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)
    private val messageChannel = Regex("""direct|message|messaging|chat|(^|[_\-. ])dms?($|[_\-. ])""", RegexOption.IGNORE_CASE)

    fun parse(sbn: StatusBarNotification, source: Source): Note? {
        val n = sbn.notification
        val x = n.extras
        val styled = styledMessages(x)
        val isGroup = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        val plainText = x.text(Notification.EXTRA_TEXT)
            ?: x.text(Notification.EXTRA_BIG_TEXT)
            ?: x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString()

        var title = Rules.cleanTitle(
            x.text(Notification.EXTRA_CONVERSATION_TITLE)
                ?: styled.lastOrNull { !it.mine }?.sender?.takeIf { !isGroup }
                ?: x.text(Notification.EXTRA_TITLE)
                ?: ""
        )
        var messages = styled
        if (messages.isEmpty()) {
            if (title.isEmpty() && plainText == null) return null
            var text = plainText ?: "Photo or attachment"
            var sender: String? = null
            // Some apps title the notification with their own name and put "Maya: hi" in the text.
            if (title.isEmpty() || title.equals(source.label, ignoreCase = true)) {
                senderPrefix.find(text)?.let {
                    title = it.groupValues[1].trim()
                    sender = title
                    text = it.groupValues[2]
                }
            }
            messages = listOf(Msg(sender, text, n.`when`.takeIf { it > 0 } ?: sbn.postTime))
        }
        if (title.isEmpty()) title = source.label

        val chatId = n.shortcutId?.let { "id:$it" } ?: "title:$title"
        return Note(
            key = "${sbn.packageName}|${sbn.user.hashCode()}|$chatId",
            pkg = sbn.packageName,
            channel = n.channelId.orEmpty(),
            title = title,
            isGroup = isGroup,
            messages = messages,
            looksLikeMessage = styled.isNotEmpty() || n.category == Notification.CATEGORY_MESSAGE ||
                messageChannel.containsMatchIn(n.channelId.orEmpty()),
        )
    }

    @Suppress("DEPRECATION")
    private fun styledMessages(x: Bundle): List<Msg> {
        val bundles = x.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        val me = x.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
        return Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles).map { m ->
            val who = m.senderPerson
            Msg(
                sender = who?.name?.toString(),
                text = m.text?.toString()?.trim()?.ifEmpty { null } ?: "Photo or attachment",
                time = m.timestamp,
                // Android's convention: a message without a sender was written by the phone's owner.
                mine = who == null || (who.key != null && who.key == me?.key),
            )
        }
    }

    private fun Bundle.text(key: String) = getCharSequence(key)?.toString()?.trim()?.ifEmpty { null }
}
