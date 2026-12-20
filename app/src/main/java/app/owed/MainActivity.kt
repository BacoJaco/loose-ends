package app.owed

import android.Manifest
import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Red = Color(0xFFF7362A)
val Bright = Color(0xFFF4F4F6)
val Quiet = Color(0xFFA9A9B1)
val Outline = Color(0xFF85858E)
val LineGray = Color(0xFF6B6B74)
val Raised = Color(0xFF1C1C20)

private val Saira = FontFamily(Font(R.font.saira_regular, FontWeight.Normal), Font(R.font.saira_medium, FontWeight.Medium))
private val Colors = darkColorScheme(
    primary = Bright, onPrimary = Color.Black, error = Red, background = Color.Black, onBackground = Bright,
    surface = Color.Black, onSurface = Bright, surfaceVariant = Raised, onSurfaceVariant = Quiet, outline = Outline,
    surfaceContainer = Raised, surfaceContainerHighest = Raised,
)
private val Type = Typography().run {
    copy(
        bodyLarge = bodyLarge.copy(fontFamily = Saira, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontFamily = Saira, fontSize = 15.sp, letterSpacing = 0.sp),
        titleMedium = titleMedium.copy(fontFamily = Saira, fontSize = 18.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontFamily = Saira, fontSize = 15.sp, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontFamily = Saira, fontSize = 14.sp, letterSpacing = 0.sp),
    )
}

private enum class Screen(val title: String) {
    INBOX(""), SETTINGS("Settings"), SKIPPED("Skipped notifications"), IGNORED("Ignored chats"), DONE("Recently done")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val store = (application as OwedApp).store
        setContent {
            MaterialTheme(Colors, typography = Type) {
                // Sets the typeface and color that plain Text uses.
                Surface(color = Color.Black, contentColor = Bright) {
                    ProvideTextStyle(Type.bodyLarge) { LooseEnds(store) }
                }
            }
        }
    }
}

@Composable
private fun LooseEnds(store: Store) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.INBOX) }
    var canRead by remember { mutableStateOf(context.canReadNotifications()) }
    var canRemind by remember { mutableStateOf(context.canRemind()) }
    // The chat opened last, and the one to ask about now that the user is back.
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        canRead = context.canReadNotifications()
        canRemind = context.canRemind()
        if (opened != null) { asking = opened; opened = null }
        // Reconnects if the phone had stopped the listener to save battery.
        if (canRead) NotificationListenerService.requestRebind(ComponentName(context, Listener::class.java))
        onPauseOrDispose {}
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(15_000); value = System.currentTimeMillis() }
    }
    val all by store.chats.collectAsStateWithLifecycle()
    val stop by store.lineStop.collectAsStateWithLifecycle()
    val doneOn by store.doneOn.collectAsStateWithLifecycle()
    val chats = all ?: return
    val pending = chats.filter { it.state == ChatState.PENDING }

    BackHandler(screen != Screen.INBOX) {
        screen = if (screen == Screen.SETTINGS) Screen.INBOX else Screen.SETTINGS
    }
    if (screen == Screen.INBOX) {
        val setup: (@Composable () -> Unit)? = when {
            !canRead -> { { ReadAccessStep() } }
            !canRemind -> { { ReminderStep { canRemind = context.canRemind() } } }
            else -> null
        }
        Inbox(
            pending, now, stop, if (doneOn.first == today()) doneOn.second else 0, asking, setup,
            showLine = canRead || pending.isNotEmpty(), onStop = store::setLineStop,
            onOpen = { if (context.openChat(it)) { asking = null; opened = it.key } },
            onState = { chat, state -> if (asking == chat.key) asking = null; store.setState(chat, state) },
            onNotYet = { asking = null }, onSettings = { screen = Screen.SETTINGS },
        )
        return
    }
    LazyColumn(
        contentPadding = WindowInsets.systemBars.add(WindowInsets(top = 24.dp, bottom = 40.dp)).asPaddingValues(),
        modifier = Modifier.fillMaxSize(),
    ) {
        when (screen) {
            Screen.INBOX -> Unit
            Screen.SETTINGS -> settings(store, chats, onOpen = { screen = it }, onBack = { screen = Screen.INBOX })
            Screen.SKIPPED -> skipped(store, now) { screen = Screen.SETTINGS }
            Screen.IGNORED -> simpleList(
                Screen.IGNORED, "Press and hold a chat in the list to ignore it.",
                chats.filter { it.state == ChatState.IGNORED }, "Stop ignoring", store::stopIgnoring,
            ) { screen = Screen.SETTINGS }
            Screen.DONE -> simpleList(
                Screen.DONE, "Chats you mark done stay here for 7 days, then they are deleted.",
                chats.filter { it.state == ChatState.DONE }.sortedByDescending { it.changedAt }, "Put back",
                { store.setState(it, ChatState.PENDING) },
            ) { screen = Screen.SETTINGS }
        }
    }
}

@Composable
private fun ReadAccessStep() {
    val context = LocalContext.current
    Step(
        "Loose Ends reads notifications from your five messaging apps and keeps them on this phone. It has no internet access.",
        "Allow notification access",
    ) {
        val direct = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, Listener::class.java).flattenToString(),
        )
        runCatching { context.startActivity(direct) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }
    Body("If the switch is greyed out, open App info, tap the three dots, and choose Allow restricted settings.")
    TextButton(
        onClick = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        },
        modifier = Modifier.padding(horizontal = 12.dp),
    ) { Text("Open App info") }
}

@Composable
private fun ReminderStep(onAnswer: () -> Unit) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onAnswer()
        // Android stops showing the question after two refusals, so go to the setting itself.
        if (!granted) context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    }
    Step("Loose Ends can remind you once an hour while someone is waiting.", "Allow reminders") {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    }
}

@Composable
private fun Step(text: String, button: String, onClick: () -> Unit) {
    Body(text)
    Button(onClick, Modifier.padding(start = 26.dp, end = 26.dp, bottom = 20.dp)) { Text(button) }
}

@Composable
private fun Body(text: String) {
    Text(
        text, Modifier.padding(start = 26.dp, end = 26.dp, bottom = 16.dp),
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Header(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        TextButton(onBack, Modifier.padding(start = 14.dp)) { Text("Back", color = Quiet) }
        Text(
            title, Modifier.padding(horizontal = 26.dp).semantics { heading() },
            fontSize = 25.5.sp, lineHeight = 33.sp, fontWeight = FontWeight.Medium,
        )
    }
}

private fun LazyListScope.settings(store: Store, chats: List<Chat>, onOpen: (Screen) -> Unit, onBack: () -> Unit) {
    item { Header(Screen.SETTINGS.title, onBack) }
    item {
        val on by store.remindersOn.collectAsStateWithLifecycle()
        Row(
            Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = store::setReminders)
                .padding(horizontal = 26.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text("Hourly reminder", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Only while someone is waiting. Do Not Disturb keeps it quiet.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(on, null)
        }
    }
    item {
        val skipped by store.skipped.collectAsStateWithLifecycle()
        LinkRow(Screen.SKIPPED.title, "${skipped.size} left out of your list. Check here if a message is missing.") { onOpen(Screen.SKIPPED) }
    }
    item { LinkRow(Screen.DONE.title, "${chats.count { it.state == ChatState.DONE }} in the last 7 days") { onOpen(Screen.DONE) } }
    item { LinkRow(Screen.IGNORED.title, "${chats.count { it.state == ChatState.IGNORED }} ignored") { onOpen(Screen.IGNORED) } }
}

@Composable
private fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(horizontal = 26.dp, vertical = 14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun LazyListScope.skipped(store: Store, now: Long, onBack: () -> Unit) {
    item { Header(Screen.SKIPPED.title, onBack) }
    item { Body("These didn't look like messages from a person. They are deleted after 3 days.") }
    item {
        val list by store.skipped.collectAsStateWithLifecycle()
        Column {
            list.forEach { s ->
                val why = when (s.reason) {
                    SkipReason.NOT_A_MESSAGE -> "Not marked as a message"
                    SkipReason.AUTOMATED -> "Looks automated"
                    SkipReason.HIDDEN_BY_ANDROID -> "Text hidden by Android"
                }
                val button = if (s.reason == SkipReason.NOT_A_MESSAGE) "Always include this type" else "Add to list"
                ActionRow(s.pkg, s.title, s.text, "$why, ${Rules.wait(s.time, now)}", button) { store.addToInbox(s) }
            }
        }
    }
}

private fun LazyListScope.simpleList(
    screen: Screen, intro: String, chats: List<Chat>, button: String, onAction: (Chat) -> Unit, onBack: () -> Unit,
) {
    item { Header(screen.title, onBack) }
    item { Body(intro) }
    items(chats, key = { it.key }) { ActionRow(it.pkg, it.title, it.preview, null, button) { onAction(it) } }
}

@Composable
private fun ActionRow(pkg: String, title: String, text: String, note: String?, button: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp, top = 10.dp)) {
        AppIcon(pkg, Modifier.padding(end = 10.dp, top = 5.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (text.isNotEmpty()) Text(
                text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (note != null) Text(
                note, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick, contentPadding = PaddingValues(0.dp)) { Text(button) }
        }
    }
}

private fun Context.canReadNotifications() = getSystemService(NotificationManager::class.java)
    .isNotificationListenerAccessGranted(ComponentName(this, Listener::class.java))

private fun Context.canRemind() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** Opens the exact chat when its link is still usable, otherwise the app it came from. */
private fun Context.openChat(chat: Chat): Boolean {
    val link = ChatLinks.get(chat.key)
    if (link != null) {
        try {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) {
                @Suppress("DEPRECATION")
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
            link.send(this, 0, null, null, null, null, options.toBundle())
            return true
        } catch (_: PendingIntent.CanceledException) {
            // The app withdrew the link; fall through to opening the app itself.
        }
    }
    val app = packageManager.getLaunchIntentForPackage(chat.pkg)
    if (app != null) startActivity(app)
    else Toast.makeText(this, "${Source.of(chat.pkg)?.label} isn't installed", Toast.LENGTH_SHORT).show()
    return app != null
}
