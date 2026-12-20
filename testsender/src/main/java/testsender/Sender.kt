package testsender

import android.app.*
import android.content.*
import android.os.Bundle
import android.widget.TextView

class Screen : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(TextView(this).apply {
            textSize = 28f
            setPadding(60, 300, 60, 60)
            text = "Opened chat: ${intent.getStringExtra("chat") ?: "none (app home)"}"
        })
    }
}

/** Extras: who, text, group (optional), ago (minutes), plain (bool: not a message). */
class Send : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val who = i.getStringExtra("who")!!
        val text = i.getStringExtra("text")!!
        val group = i.getStringExtra("group")
        val plain = i.getBooleanExtra("plain", false)
        val time = System.currentTimeMillis() - i.getIntExtra("ago", 0) * 60_000L
        val channel = if (plain) "activity" else "x1"
        nm.createNotificationChannel(NotificationChannel(channel, channel, NotificationManager.IMPORTANCE_DEFAULT))
        val chat = group ?: who
        val open = PendingIntent.getActivity(
            c, chat.hashCode(), Intent(c, Screen::class.java).putExtra("chat", chat),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(c, channel).setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentIntent(open).setAutoCancel(true).setWhen(time)
        if (plain) b.setContentTitle(who).setContentText(text)
        else b.setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).also {
            if (group != null) it.setConversationTitle(group).setGroupConversation(true)
            it.addMessage(text, time, Person.Builder().setName(who).build())
        })
        nm.notify(chat.hashCode(), b.build())
    }
}
