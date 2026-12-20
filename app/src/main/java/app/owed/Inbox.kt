package app.owed

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val Edge = 26.dp
private val Leave = CubicBezierEasing(0.5f, 0f, 0.8f, 0.5f)

private data class Placed(val chat: Chat, val y: Float, val top: Boolean, val overdue: Boolean)
private data class Notice(val chat: Chat, val text: String)

@Composable
fun Inbox(
    pending: List<Chat>, now: Long, stop: Int, doneToday: Int, asking: String?, setup: (@Composable () -> Unit)?,
    showLine: Boolean, onStop: (Int) -> Unit, onOpen: (Chat) -> Unit, onState: (Chat, ChatState) -> Unit,
    onNotYet: () -> Unit, onSettings: () -> Unit,
) {
    // Finished chats that are still rolling away. They keep their place until gone, then the gap closes.
    val leaving = remember { mutableStateMapOf<String, Chat>() }
    var notice by remember { mutableStateOf<Notice?>(null) }
    LaunchedEffect(notice) { if (notice != null) { delay(5_000); notice = null } }

    // Everything is laid out in dp and scaled together, so large system text still fits its rows.
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val px = LocalDensity.current.density * scale
    val waiting = pending.count { it.key !in leaving }
    val chats = (pending.filter { it.key !in leaving } + leaving.values).sortedBy { it.waitingSince }
    var dragging by remember { mutableStateOf(false) }
    var pull by remember { mutableFloatStateOf(0f) }
    val above = chats.count { Line.isOverdue(it.waitingSince, now, stop) }
    val rest = Line.restAt(above)
    val gap = if (dragging) Line.OPEN_GAP else Line.GAP
    val tops = buildMap {
        var y = 0f
        chats.forEachIndexed { i, chat ->
            if (i == above) y += gap
            put(chat.key, y)
            y += if (i == 0) Line.TOP_ROW else Line.ROW
        }
    }
    val height = gap + if (chats.isEmpty()) 0f else Line.restAt(chats.size)

    fun finish(chat: Chat, state: ChatState) {
        if (chat.key in leaving) return
        leaving[chat.key] = chat
        notice = Notice(chat, if (state == ChatState.DONE) "${chat.title} done" else "Ignoring ${chat.title}")
        onState(chat, state)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(bottom = 96.dp),
        ) {
            Text(
                if (waiting == 0) "Nobody is waiting" else "$waiting waiting",
                Modifier.padding(start = Edge, end = Edge, top = 24.dp, bottom = 30.dp).semantics { heading() },
                fontSize = 15.sp, color = Quiet,
            )
            setup?.invoke()
            Box(Modifier.fillMaxWidth().height((height * scale).dp)) {
                chats.forEachIndexed { i, chat ->
                    val row = Placed(chat, tops.getValue(chat.key), i == 0, Line.isOverdue(chat.waitingSince, now, stop))
                    val gone = chat.key in leaving
                    key(row.chat.key) {
                        ChatRow(
                            row, now, gone, dragging, scale, px, asking = asking == row.chat.key && !gone,
                            onOpen = { onOpen(row.chat) }, onState = { finish(row.chat, it) }, onNotYet = onNotYet,
                            onGone = { leaving.remove(row.chat.key) },
                        )
                    }
                }
                if (showLine) LimitLine(
                    stop, if (dragging) pull else rest, dragging, scale, px,
                    onGrab = { dragging = true; pull = rest },
                    pulls = { Line.pulls(chats.map { it.waitingSince }, System.currentTimeMillis()) },
                    onPull = { at, next -> pull = at.coerceAtLeast(0f); if (next != stop) onStop(next) },
                    onRelease = { dragging = false }, onStop = onStop,
                )
            }
            if (showLine && chats.isEmpty()) Text(
                "New chats show up under the line.", Modifier.padding(horizontal = Edge), fontSize = 15.sp, color = Quiet,
            )
        }
        BottomBar(
            Modifier.align(Alignment.BottomCenter), doneToday, notice?.text,
            onUndo = { notice?.let { leaving.remove(it.chat.key); onState(it.chat, ChatState.PENDING) }; notice = null }, onSettings = onSettings,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(
    row: Placed, now: Long, gone: Boolean, dragging: Boolean, scale: Float, px: Float, asking: Boolean,
    onOpen: () -> Unit, onState: (ChatState) -> Unit, onNotYet: () -> Unit, onGone: () -> Unit,
) {
    val chat = row.chat
    val y by animateFloatAsState(
        row.y, if (dragging) tween(240) else spring(0.82f, Spring.StiffnessMediumLow), label = "position",
    )
    val roll by animateFloatAsState(if (gone) 1f else 0f, if (gone) tween(340, 90, Leave) else snap(), label = "roll") { if (it == 1f) onGone() }
    val grow by animateFloatAsState(if (row.top) 1f else 0f, tween(400), label = "size")
    var menu by remember { mutableStateOf(false) }
    val nameSize = (18 + 7.5f * grow).sp
    Row(
        Modifier
            .offset { IntOffset(0, (y * px).roundToInt()) }
            .graphicsLayer {
                rotationX = 88f * roll
                translationY = -34.dp.toPx() * roll
                alpha = 1f - ((roll - 0.45f) / 0.55f).coerceIn(0f, 1f)
                cameraDistance = 14f
                transformOrigin = TransformOrigin.Center
            }
            .fillMaxWidth()
            .height(((if (row.top) Line.TOP_ROW else Line.ROW) * scale).dp)
            .padding(start = Edge, end = 14.dp, top = 10.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .combinedClickable(
                    enabled = !gone, onClickLabel = "Open chat", onClick = onOpen,
                    onLongClickLabel = "More options", onLongClick = { menu = true },
                )
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Ignore this chat") { onState(ChatState.IGNORED); true })
                },
        ) {
            Row {
                Text(
                    chat.title, Modifier.weight(1f).alignByBaseline(), fontSize = nameSize, lineHeight = nameSize * 1.3f,
                    fontWeight = FontWeight.Medium, color = Bright, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    Rules.wait(chat.waitingSince, now), Modifier.padding(start = 12.dp).alignByBaseline(),
                    fontSize = (16 + 9.5f * grow).sp, lineHeight = nameSize * 1.3f, maxLines = 1,
                    fontWeight = if (row.overdue) FontWeight.Medium else FontWeight.Normal, color = if (row.overdue) Red else Quiet,
                )
            }
            Row(Modifier.padding(top = (3 + 3 * grow).dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(chat.pkg, Modifier.padding(end = 8.dp))
                val text = if (chat.isGroup && chat.sender != null) "${chat.sender}: ${chat.preview}" else chat.preview
                Text(
                    if (asking) "Replied?" else text, fontSize = (15 + grow).sp, lineHeight = 20.sp,
                    color = if (asking) Bright else Quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                DropdownMenuItem({ Text("Mark done") }, { menu = false; onState(ChatState.DONE) })
                DropdownMenuItem({ Text("Ignore this chat") }, { menu = false; onState(ChatState.IGNORED) })
            }
        }
        if (asking) {
            Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onNotYet).padding(horizontal = 12.dp), Alignment.Center) {
                Text("Not yet", fontSize = 15.sp, color = Quiet)
            }
            Box(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).border(1.5.dp, Outline, CircleShape)
                    .clickable(role = Role.Button) { onState(ChatState.DONE) }.padding(horizontal = 16.dp), Alignment.Center,
            ) { Text("Yes", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Bright) }
        } else Box(
            Modifier.padding(start = 8.dp).offset(y = (-6).dp).size(48.dp).clip(CircleShape)
                .clickable(enabled = !gone, role = Role.Button) { onState(ChatState.DONE) }
                .semantics { contentDescription = "Mark ${chat.title} done" },
            Alignment.Center,
        ) {
            Box(
                Modifier.size(26.dp).then(if (gone) Modifier.background(Bright, CircleShape) else Modifier.border(1.5.dp, Outline, CircleShape)),
                Alignment.Center,
            ) { if (gone) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), Color.Black) }
        }
    }
}

/** The real icon of the app the message came from. */
@Composable
fun AppIcon(pkg: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val size = 17.dp
    val px = with(LocalDensity.current) { size.roundToPx() }
    val label = Source.of(pkg)?.label.orEmpty()
    val icon = remember(pkg, px) {
        runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap() }.getOrNull()
    }
    if (icon != null) Image(icon, label, modifier.size(size))
    else Box(modifier.size(size).clip(CircleShape).background(Raised).semantics { contentDescription = label })
}

/** A thin line with a small label. Holding either end opens it up: the label grows and rolls through the limits. */
@Composable
private fun LimitLine(
    stop: Int, y: Float, dragging: Boolean, scale: Float, px: Float, pulls: () -> List<Float>,
    onGrab: () -> Unit, onPull: (Float, Int) -> Unit, onRelease: () -> Unit, onStop: (Int) -> Unit,
) {
    val at by animateFloatAsState(y, if (dragging) snap() else spring(0.82f, Spring.StiffnessMediumLow), label = "line")
    val size by animateFloatAsState(if (dragging) 3f else 1f, spring(0.7f, Spring.StiffnessMedium), label = "number size")
    val roll by animateFloatAsState(stop.toFloat(), spring(0.65f, Spring.StiffnessMediumLow), label = "number roll")
    val currentStop by rememberUpdatedState(stop)
    val grab by rememberUpdatedState(onGrab)
    val move by rememberUpdatedState(onPull)
    val release by rememberUpdatedState(onRelease)
    val positions by rememberUpdatedState(pulls)
    // Only the two ends react at once; the middle is left free so scrolling never moves the line by accident.
    val handle = Modifier.pointerInput(px) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val fixed = positions()
            val from = fixed[currentStop]
            grab()
            var travelled = 0f
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUp() || !change.pressed) break
                    travelled += (change.position.y - change.previousPosition.y) / px
                    change.consume()
                    move(from + travelled, Line.nearest(fixed, from + travelled))
                }
            } finally {
                release()
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height((Line.OPEN_GAP * scale).dp)
            .offset { IntOffset(0, (at * px).roundToInt()) }
            .clearAndSetSemantics {
                contentDescription = "Overdue after ${Line.stops[stop].label}"
                customActions = listOf(
                    CustomAccessibilityAction("Longer") { onStop((stop - 1).coerceAtLeast(0)); true },
                    CustomAccessibilityAction("Shorter") { onStop((stop + 1).coerceAtMost(Line.stops.lastIndex)); true },
                )
            },
    ) {
        Box(Modifier.padding(start = Edge, end = Edge, top = 8.dp).fillMaxWidth().height(1.5.dp).background(LineGray))
        val step = 24f * scale
        Box(
            Modifier.padding(start = Edge, top = 18.dp)
                .graphicsLayer { scaleX = size; scaleY = size; transformOrigin = TransformOrigin(0f, 0f) }
                .height(step.dp).clipToBounds(),
        ) {
            Line.stops.forEachIndexed { i, s ->
                Box(Modifier.height(step.dp).graphicsLayer { translationY = (i - roll) * step.dp.toPx() }, Alignment.CenterStart) {
                    Text(s.label, fontSize = 15.sp, lineHeight = 20.sp, color = if (dragging) Bright else Quiet, maxLines = 1, softWrap = false)
                }
            }
        }
        Icon(painterResource(R.drawable.ic_grip), null, Modifier.align(Alignment.TopEnd).padding(end = 27.dp, top = 19.dp).size(22.dp), Quiet)
        Box(Modifier.align(Alignment.TopStart).size(116.dp, 52.dp).then(handle))
        Box(Modifier.align(Alignment.TopEnd).size(84.dp, 52.dp).then(handle))
    }
}

@Composable
private fun BottomBar(modifier: Modifier, doneToday: Int, notice: String?, onUndo: () -> Unit, onSettings: () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(40.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))))
        Row(
            Modifier.fillMaxWidth().background(Color.Black).navigationBarsPadding().heightIn(min = 56.dp).padding(start = Edge, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (notice == null) Text("$doneToday done today", Modifier.weight(1f), fontSize = 15.sp, color = Quiet)
            else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(notice, Modifier.weight(1f, fill = false), fontSize = 15.sp, color = Bright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 14.dp), Alignment.Center) {
                    Text("Undo", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Bright, textDecoration = TextDecoration.Underline)
                }
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onSettings), Alignment.Center) {
                Icon(painterResource(R.drawable.ic_settings), "Settings", Modifier.size(22.dp), Quiet)
            }
        }
    }
}
