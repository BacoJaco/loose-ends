package app.owed

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val DAY = 24 * 60 * 60 * 1000L

/** On-device storage. Every change runs on one background lane, so notifications are applied in order. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class Store(private val context: Context) {
    private val lane = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val prefs = context.getSharedPreferences("owed", Context.MODE_PRIVATE)
    private val helper = object : SQLiteOpenHelper(context, "owed.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            // Overwrite deleted message text instead of leaving it in free pages.
            db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE chats(key TEXT PRIMARY KEY, pkg TEXT NOT NULL, title TEXT NOT NULL, sender TEXT,
                   preview TEXT NOT NULL, isGroup INTEGER NOT NULL, waitingSince INTEGER NOT NULL, lastTime INTEGER NOT NULL,
                   count INTEGER NOT NULL, state TEXT NOT NULL, changedAt INTEGER NOT NULL)"""
            )
            db.execSQL(
                """CREATE TABLE skipped(key TEXT NOT NULL, channel TEXT NOT NULL, pkg TEXT NOT NULL, title TEXT NOT NULL,
                   text TEXT NOT NULL, time INTEGER NOT NULL, reason TEXT NOT NULL, PRIMARY KEY(key, channel))"""
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
    }

    /** Null until the first read finishes. */
    private val _chats = MutableStateFlow<List<Chat>?>(null)
    val chats = _chats.asStateFlow()
    private val _skipped = MutableStateFlow<List<Skipped>>(emptyList())
    val skipped = _skipped.asStateFlow()
    private val _remindersOn = MutableStateFlow(prefs.getBoolean("reminders", true))
    val remindersOn = _remindersOn.asStateFlow()

    /** Which of [Line.stops] the line rests at. */
    private val _lineStop = MutableStateFlow(prefs.getInt("lineStop", Line.DEFAULT).coerceIn(Line.stops.indices))
    val lineStop = _lineStop.asStateFlow()

    /** The day being counted and how many chats were marked done on it. */
    private val _doneOn = MutableStateFlow(prefs.getLong("doneDay", 0) to prefs.getInt("doneCount", 0))
    val doneOn = _doneOn.asStateFlow()

    var nextReminder: Long
        get() = prefs.getLong("nextReminder", 0)
        set(value) = prefs.edit().putLong("nextReminder", value).apply()

    init { edit {} }

    /** Runs [block], cleans up, publishes the result and keeps the hourly alarm in step with it. */
    private fun edit(after: () -> Unit = {}, block: (SQLiteDatabase) -> Unit) {
        lane.launch {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                block(db)
                val now = System.currentTimeMillis()
                db.delete("chats", "state = 'DONE' AND changedAt < ?", arrayOf("${now - 7 * DAY}"))
                db.delete("skipped", "time < ?", arrayOf("${now - 3 * DAY}"))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            _chats.value = db.rawQuery("SELECT * FROM chats ORDER BY waitingSince", null).use { c ->
                buildList { while (c.moveToNext()) add(c.chat()) }
            }
            _skipped.value = db.rawQuery("SELECT * FROM skipped ORDER BY time DESC LIMIT 100", null).use { c ->
                buildList { while (c.moveToNext()) add(c.skipped()) }
            }
            Reminders.sync(context, this@Store)
            after()
        }
    }

    /** Waits for queued changes, then runs [block]. */
    fun whenSettled(block: () -> Unit) = edit(after = block) {}

    fun receive(note: Note) = edit { db ->
        val known = find(db, note.key)
        val reason = Rules.skipReason(note, known, allowedChannels())
        if (reason == null) {
            Rules.merge(known, note, System.currentTimeMillis())?.let { save(db, it) }
        } else {
            val last = note.messages.last()
            db.insertWithOnConflict("skipped", null, ContentValues().apply {
                put("key", note.key); put("channel", note.channel); put("pkg", note.pkg); put("title", note.title)
                put("text", last.text); put("time", last.time); put("reason", reason.name)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** [chat] is the version on screen, so undoing also restores the text it showed. */
    fun setState(chat: Chat, state: ChatState) = edit { db ->
        val current = find(db, chat.key) ?: return@edit
        // A newer message arrived since the screen was drawn, so the chat is still waiting.
        if (state == ChatState.DONE && current.lastTime > chat.lastTime) return@edit
        if (state == ChatState.DONE && current.state == ChatState.PENDING) countDone(1)
        if (state == ChatState.PENDING && current.state == ChatState.DONE && dayOf(current.changedAt) == today()) countDone(-1)
        save(db, current.copy(
            state = state,
            changedAt = System.currentTimeMillis(),
            preview = if (state == ChatState.IGNORED) "" else current.preview.ifEmpty { chat.preview },
        ))
    }

    /** Forgets an ignored chat so its next message is treated as new. */
    fun stopIgnoring(chat: Chat) = edit { db -> db.delete("chats", "key = ?", arrayOf(chat.key)) }

    /** Corrects a wrong skip, and remembers the notification type when that was the cause. */
    fun addToInbox(item: Skipped) = edit { db ->
        if (item.reason == SkipReason.NOT_A_MESSAGE) {
            prefs.edit().putStringSet("channels", allowedChannels() + Rules.channelId(item.pkg, item.channel)).apply()
        }
        val note = Note(item.key, item.pkg, item.channel, item.title, false, listOf(Msg(null, item.text, item.time)), true)
        Rules.merge(find(db, item.key), note, System.currentTimeMillis())?.let { save(db, it) }
        db.delete("skipped", "key = ? AND channel = ?", arrayOf(item.key, item.channel))
    }

    fun setLineStop(stop: Int) {
        prefs.edit().putInt("lineStop", stop).apply()
        _lineStop.value = stop
    }

    private fun countDone(change: Int) {
        val (day, count) = _doneOn.value
        val next = today() to ((if (day == today()) count else 0) + change).coerceAtLeast(0)
        prefs.edit().putLong("doneDay", next.first).putInt("doneCount", next.second).apply()
        _doneOn.value = next
    }

    fun setReminders(on: Boolean) {
        prefs.edit().putBoolean("reminders", on).apply()
        _remindersOn.value = on
        edit {}
    }

    private fun allowedChannels(): Set<String> = prefs.getStringSet("channels", null)?.toSet().orEmpty()

    private fun find(db: SQLiteDatabase, key: String) =
        db.rawQuery("SELECT * FROM chats WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.chat() else null }

    private fun save(db: SQLiteDatabase, c: Chat) {
        db.insertWithOnConflict("chats", null, ContentValues().apply {
            put("key", c.key); put("pkg", c.pkg); put("title", c.title); put("sender", c.sender); put("preview", c.preview)
            put("isGroup", if (c.isGroup) 1 else 0); put("waitingSince", c.waitingSince); put("lastTime", c.lastTime)
            put("count", c.count); put("state", c.state.name); put("changedAt", c.changedAt)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun Cursor.str(name: String) = getString(getColumnIndexOrThrow(name)).orEmpty()
    private fun Cursor.num(name: String) = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.chat() = Chat(
        str("key"), str("pkg"), str("title"), str("sender").ifEmpty { null }, str("preview"), num("isGroup") == 1L,
        num("waitingSince"), num("lastTime"), num("count").toInt(), ChatState.valueOf(str("state")), num("changedAt"),
    )
    private fun Cursor.skipped() = Skipped(
        str("key"), str("pkg"), str("channel"), str("title"), str("text"), num("time"), SkipReason.valueOf(str("reason")),
    )
}

fun today(): Long = LocalDate.now().toEpochDay()
private fun dayOf(time: Long): Long = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
