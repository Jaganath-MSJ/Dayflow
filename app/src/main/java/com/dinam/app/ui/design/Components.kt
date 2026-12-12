package com.dinam.app.ui.design

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.dinam.app.R
import kotlinx.coroutines.delay
import java.time.LocalTime

// ───────────────────────────── surfaces ─────────────────────────────

/** A card: surface, 1 dp line border, 20 dp corners. Clickable when [onClick] is set. */
@Composable
fun DfCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = Space.l, vertical = 14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Df.colors.surf).border(1.dp, Df.colors.line, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Section header above a card or list: title on the left, optional text action on the right. */
@Composable
fun DfSectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Space.l, bottom = Space.s).semantics { heading() },
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Df.type.titleSmall, color = Df.colors.ink, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) DfTextButton(action, onClick = onAction)
    }
}

// ───────────────────────────── list rows ─────────────────────────────

/**
 * A list row (min 56 dp): optional leading slot, title + optional subtitle, optional trailing slot, divider
 * below. The whole row is one touch target when [onClick] is set.
 */
@Composable
fun DfListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Size.rowMin)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { leading(); Spacer(Modifier.width(Space.m)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = Df.type.bodyStrong, color = Df.colors.ink)
                if (subtitle != null) Text(subtitle, style = Df.type.caption, color = Df.colors.mut)
            }
            if (trailing != null) { Spacer(Modifier.width(Space.m)); trailing() }
        }
        if (divider) HorizontalDivider(thickness = 1.dp, color = Df.colors.line)
    }
}

/** A tinted square tile holding an icon, as used in Settings (RELEASE_1.1.0 §15). Decorative: the row has the label. */
@Composable
fun DfIconTile(icon: ImageVector, hue: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(Size.tile).clip(RoundedCornerShape(Radius.tile)).background(Df.colors.tileOf(hue)),
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Df.colors.iconOf(hue), modifier = Modifier.size(22.dp))
    }
}

// ───────────────────────────── pills ─────────────────────────────

/** A small rounded label. [selected] fills it with the accent; with [onClick] it becomes a 48 dp-tall chip. */
@Composable
fun DfPill(text: String, modifier: Modifier = Modifier, selected: Boolean = false, icon: ImageVector? = null, check: Boolean = true,
    onClick: (() -> Unit)? = null) {
    val bg = if (selected) Df.colors.acc else Df.colors.surf2
    val fg = if (selected) Df.colors.accInk else Df.colors.mut
    val pill = Modifier.clip(RoundedCornerShape(Radius.pill)).background(bg)
    val content: @Composable () -> Unit = {
        Row(pill.padding(horizontal = if (onClick != null) 14.dp else 9.dp, vertical = if (onClick != null) 8.dp else 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selected && onClick != null && check) { Icon(Icons.Filled.Check, null, tint = fg,
                modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Space.xs)) }
            else if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Space.xs)) }
            Text(text, style = Df.type.label, color = fg, maxLines = 1)
        }
    }
    if (onClick == null) Box(modifier) { content() }
    else Box(modifier.heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill))
        .clickable(role = Role.Checkbox, onClick = onClick)
        .semantics { this.selected = selected }, contentAlignment = Alignment.Center) { content() }
}

// ───────────────────────────── buttons ─────────────────────────────

enum class DfButtonKind { Primary, Secondary, Danger }

/** A pill button, at least 48 dp tall. Primary = accent fill; Secondary = surface fill; Danger = alert text. */
@Composable
fun DfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: DfButtonKind = DfButtonKind.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val c = Df.colors
    val (bg, fg) = when (kind) {
        DfButtonKind.Primary -> c.acc to c.accInk
        DfButtonKind.Secondary -> c.surf2 to c.ink
        DfButtonKind.Danger -> c.surf2 to c.alert
    }
    Row(
        modifier.heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill))
            .background(if (enabled) bg else c.surf2)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (enabled) fg else c.mut, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
        // up to two lines: with large text "Finish later" was cut to "Finish" (one line drops whole words silently)
        Text(text, style = Df.type.label.copy(fontSize = Df.type.body.fontSize), color = if (enabled) fg else c.mut, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A text-only action (accent text), 48 dp touch target. */
@Composable
fun DfTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Df.colors.accText) {
    Box(modifier.heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.m),
        contentAlignment = Alignment.Center) {
        Text(text, style = Df.type.label, color = color)
    }
}

/** A 48 dp icon button. [label] is read by TalkBack (ISS-27) — never null for a button. */
@Composable
fun DfIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Df.colors.ink, filled: Boolean = false) {
    Box(modifier.size(Size.touch).clip(CircleShape)
        .then(if (filled) Modifier.background(Df.colors.surf2) else Modifier)
        .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint)
    }
}

// ───────────────────────────── switch ─────────────────────────────

/** The prototype's switch (52 × 32). Use inside [DfSwitchRow] so the whole row toggles. */
@Composable
fun DfSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val c = Df.colors
    // the knob keeps the same gap to the track's edge on every side: off 16 dp with 8 dp all round,
    // on 24 dp with 4 dp all round (32 dp tall, 52 dp wide)
    val knob by animateDpAsState(if (checked) 24.dp else 16.dp, label = "knob")
    val x by animateDpAsState(if (checked) 24.dp else 8.dp, label = "x")   // read in the offset lambda: moves without recomposing
    Box(modifier.size(52.dp, 32.dp).clip(RoundedCornerShape(Radius.pill))
        .background(if (checked) c.acc else c.surf2)
        .border(2.dp, if (checked) c.acc else c.mut, RoundedCornerShape(Radius.pill))) {
        Box(Modifier.align(Alignment.CenterStart).offset { androidx.compose.ui.unit.IntOffset(x.roundToPx(), 0) }.size(knob).clip(CircleShape)
            .background(if (checked) c.accInk else c.mut)) {
            if (checked) Icon(Icons.Filled.Check, null, tint = c.acc, modifier = Modifier.align(Alignment.Center).size(16.dp))
        }
    }
}

/** A settings row with a switch; the whole row is one toggle for touch and TalkBack. */
@Composable
fun DfSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    divider: Boolean = true,
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = Size.rowMin)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Df.type.bodyStrong, color = Df.colors.ink)
                if (subtitle != null) Text(subtitle, style = Df.type.caption, color = Df.colors.mut)
            }
            Spacer(Modifier.width(Space.m))
            DfSwitch(checked)
        }
        if (divider) HorizontalDivider(thickness = 1.dp, color = Df.colors.line)
    }
}

// ───────────────────────────── check ─────────────────────────────

/** A 30 dp checkbox drawn in a 48 dp target; done = green with a tick. [label] names the thing for TalkBack. */
@Composable
fun DfCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    val c = Df.colors
    Box(modifier.size(Size.touch).toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(Radius.check))
            .background(if (checked) c.done else Color.Transparent)
            .border(2.dp, if (checked) c.done else c.mut, RoundedCornerShape(Radius.check)),
            contentAlignment = Alignment.Center) {
            if (checked) Icon(Icons.Filled.Check, null, tint = if (c.isDark) c.bg else Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

// ───────────────────────────── time field ─────────────────────────────

/** "7:30 AM" or "07:30", following the phone's 12/24-hour setting (ISS-31). */
@Composable
fun formatTime(hhmm: String?): String {
    val t = hhmm?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return ""
    return com.dinam.app.fmtClock(LocalContext.current, t.hour * 60 + t.minute)
}

/**
 * A labelled time field ("HH:mm" in and out). Tapping it opens a time picker in a dialog; the picker and the
 * shown text follow the phone's 12/24-hour setting.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DfTimeField(label: String, value: String?, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val shown = formatTime(value)
    val c = Df.colors
    Column(modifier.fillMaxWidth().heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.field)).background(c.surf)
        .border(1.dp, c.line, RoundedCornerShape(Radius.field))
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ds_change_time)) { open = true }
        .padding(horizontal = 14.dp, vertical = Space.s)) {
        if (label.isNotEmpty()) Text(label, style = Df.type.caption, color = c.mut)
        Text(shown.ifEmpty { stringResource(R.string.ds_set_time) }, style = Df.type.bodyStrong.copy(fontSize = Df.type.title.fontSize),
            color = if (shown.isEmpty()) c.mut else c.ink)
    }
    if (open) {
        val start = value?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(8, 0)
        val state = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(LocalContext.current))
        DfDialog(
            title = label,
            confirm = stringResource(R.string.ds_ok) to { onChange(com.dinam.app.hhmm(state.hour * 60 + state.minute)); open = false },
            dismiss = stringResource(R.string.ds_cancel) to { open = false },
            onDismissRequest = { open = false },
        ) {
            TimePicker(state, colors = TimePickerDefaults.colors(
                clockDialColor = c.surf2, selectorColor = c.acc, containerColor = c.surf,
                periodSelectorSelectedContainerColor = c.acc, periodSelectorSelectedContentColor = c.accInk,
                periodSelectorContentColor = c.mut, periodSelectorBorderColor = c.line,
                timeSelectorSelectedContainerColor = c.acc, timeSelectorSelectedContentColor = c.accInk,
                timeSelectorContainerColor = c.surf2, timeSelectorContentColor = c.ink,
                clockDialSelectedContentColor = c.accInk, clockDialContentColor = c.ink))
        }
    }
}

// ───────────────────────────── sheet and dialog ─────────────────────────────

/**
 * Closes the sheet it was provided for with its slide-down animation, then [done] removes it. Without it, a sheet
 * that closed itself (Save, Cancel, picking an amount) vanished in one frame, scrim and all.
 */
class SheetCloser(private val done: () -> Unit) {
    var requested by mutableStateOf(false); private set
    fun request() { requested = true }
    internal fun finish() = done()
}
val LocalSheetCloser = staticCompositionLocalOf<SheetCloser?> { null }
/** The app's messages, so a bottom sheet can show them too: the sheet is its own window, above the app's toast (TC-HAB-012). */
val LocalToasts = staticCompositionLocalOf<DfToastState?> { null }

/** A bottom sheet: 28 dp top corners, grab handle, optional title. Opens fully (no half state). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DfBottomSheet(onDismissRequest: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val closer = LocalSheetCloser.current
    // a close asked for from inside the sheet slides it down first, like Back or a swipe
    if (closer != null) LaunchedEffect(closer.requested) { if (closer.requested) { state.hide(); closer.finish() } }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest, sheetState = state,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        containerColor = Df.colors.surf, contentColor = Df.colors.ink, scrimColor = Df.colors.scrim,
        // M3 makes the handle area tappable (collapse/close), so it needs a name and a 48 dp target (ISS-27/28)
        dragHandle = { val label = stringResource(R.string.sheet_handle)
            Box(Modifier.size(64.dp, Size.touch).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(44.dp, 5.dp).clip(CircleShape).background(Df.colors.line)) } },
    ) {
        // scrolls when it's taller than the screen (a small phone, large text): Save must always be reachable.
        // Lists inside a sheet need a height cap (heightIn(max)) rather than their own unbounded scroll
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = Space.xl)) {
                if (title != null) Text(title, style = Df.type.title, color = Df.colors.ink,
                    modifier = Modifier.padding(bottom = Space.m).semantics { heading() })
                content()
            }
            LocalToasts.current?.let { DfToastHost(it, Modifier.align(Alignment.BottomCenter).padding(bottom = Space.s)) }
        }
    }
}

/**
 * A dialog: 28 dp corners, title, body ([text] or [content]), and up to two actions as (label, action).
 * The confirm action sits on the right as the primary button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DfDialog(
    title: String,
    confirm: Pair<String, () -> Unit>,
    onDismissRequest: () -> Unit,
    text: String? = null,
    dismiss: Pair<String, () -> Unit>? = null,
    destructive: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = content == null)) {
        Column(Modifier.padding(horizontal = if (content == null) 0.dp else Space.l)
            .clip(RoundedCornerShape(Radius.dialog)).background(Df.colors.surf).padding(22.dp)) {
            Text(title, style = Df.type.title, color = Df.colors.ink, modifier = Modifier.semantics { heading() })
            if (text != null) { Spacer(Modifier.height(Space.s)); Text(text, style = Df.type.body, color = Df.colors.mut) }
            if (content != null) { Spacer(Modifier.height(Space.m)); content() }
            Spacer(Modifier.height(Space.l))
            // the buttons go onto two lines when they don't fit (200 % text), instead of cutting a label (TC-A11Y-008)
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.End), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                if (dismiss != null) DfTextButton(dismiss.first, dismiss.second, color = Df.colors.ink)
                DfButton(confirm.first, confirm.second, kind = if (destructive) DfButtonKind.Danger else DfButtonKind.Primary)
            }
        }
    }
}

// ───────────────────────────── toast with Undo ─────────────────────────────

/** One message at a time; a new one replaces the old. [undo] adds an Undo button and keeps it up longer. */
@Stable
class DfToastState {
    data class Msg(val text: String, val undo: (() -> Unit)?, val id: Long = System.nanoTime())
    var current by mutableStateOf<Msg?>(null); private set
    fun show(text: String, undo: (() -> Unit)? = null) { current = Msg(text, undo) }
    fun dismiss() { current = null }
}

/** Shows [state]'s message at the bottom: 4 s, or 8 s when it has Undo (time to read and reach it). */
@Composable
fun DfToastHost(state: DfToastState, modifier: Modifier = Modifier) {
    val msg = state.current
    LaunchedEffect(msg?.id) { if (msg != null) { delay(if (msg.undo != null) 8_000 else 4_000); state.dismiss() } }
    var last by remember { mutableStateOf(msg) }
    if (msg != null) last = msg
    AnimatedVisibility(msg != null, modifier, enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
        val m = last ?: return@AnimatedVisibility
        val c = Df.colors
        // inverted surface so it stands out on both themes
        Row(Modifier.padding(horizontal = Space.l, vertical = Space.s).fillMaxWidth().clip(RoundedCornerShape(Radius.field))
            .background(c.ink).padding(start = Space.l, end = Space.xs).heightIn(min = 52.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) {
            Text(m.text, style = Df.type.bodyStrong, color = c.bg, modifier = Modifier.weight(1f).padding(vertical = Space.s),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            m.undo?.let { undo -> DfTextButton(stringResource(R.string.ds_undo), { undo(); state.dismiss() },
                color = if (c.isDark) LightColors.accText else DarkColors.acc) }
        }
    }
}

// ───────────────────────────── progress dots ─────────────────────────────

/** Step dots (welcome steps, routine steps): done = accent, current = a wider accent pill, later = line. */
@Composable
fun DfProgressDots(count: Int, current: Int, modifier: Modifier = Modifier, dot: Dp = 8.dp) {
    val desc = stringResource(R.string.ds_step_of, current + 1, count)
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = desc },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) dot * 3 else dot, label = "dot")
            Box(Modifier.size(w, dot).clip(CircleShape).background(if (i <= current) Df.colors.acc else Df.colors.line))
        }
    }
}

// ───────────────────────────── top bar ─────────────────────────────

/** A screen's title row: optional back arrow, title, and trailing actions. */
@Composable
fun DfTopBar(title: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = if (onBack != null) Space.xs else Space.gutter),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) DfIconButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ds_back), onBack)
        // two lines before it's shortened: at large text sizes "Backup and data" was cut to "Backup and d…" (TC-A11Y-008)
        Text(title, style = Df.type.headline, color = Df.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = if (onBack != null) Space.xs else 0.dp).semantics { heading() })
        actions()
    }
}

// ───────────────────────────── segmented control and text field ─────────────────────────────

/** The prototype's segmented control: one choice of a few, each at least 48 dp tall. */
@Composable
fun <T> DfSegmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Df.colors
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.pill)).background(c.surf)
        .border(1.dp, c.line, RoundedCornerShape(Radius.pill)).padding(4.dp).selectableGroupCompat(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (v, label) ->
            val on = v == selected
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(Radius.pill))
                .background(if (on) c.surf2 else Color.Transparent)
                // not by colour alone: the chosen one also gets an outline and bold text
                .then(if (on) Modifier.border(1.5.dp, c.ink.copy(alpha = .55f), RoundedCornerShape(Radius.pill)) else Modifier)
                .clickable(role = Role.RadioButton) { onSelect(v) }
                .semantics { this.selected = on }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = if (on) Df.type.label.copy(fontWeight = FontWeight.Bold) else Df.type.label, color = if (on) c.ink else c.mut, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
private fun Modifier.selectableGroupCompat() = this.then(Modifier.semantics { })

/**
 * When the caller keeps less than was typed (a name cut to 40 characters, digits only, a 4-digit goal), its value
 * doesn't change, so the field would go on showing the rejected text (Dec 2026 tests TC-TOD-003, TC-HAB-014). Once
 * typing pauses, the field shows the caller's value again. The pause leaves callers that save asynchronously time
 * to catch up, so nothing typed is lost.
 */
@Composable
fun ShowWhatWasKept(state: androidx.compose.foundation.text.input.TextFieldState, value: String, reset: (String) -> Unit) {
    val text = state.text.toString()
    LaunchedEffect(value, text) {
        if (text == value) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        if (state.text.toString() != value) reset(value)
    }
}

/** A labelled field (label above the text, in a bordered box), like the prototype's `.field`. */
@Composable
fun DfTextField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
                placeholder: String = "", number: Boolean = false, singleLine: Boolean = true) {
    val c = Df.colors
    val state = androidx.compose.foundation.text.input.rememberTextFieldState(value)
    val change by rememberUpdatedState(onChange)
    // keep the field and the caller's value in step both ways
    LaunchedEffect(value) { if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect { change(it) } }
    ShowWhatWasKept(state, value) { state.setTextAndPlaceCursorAtEnd(it) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).background(c.surf)
        .border(1.dp, c.line, RoundedCornerShape(Radius.field)).padding(horizontal = 14.dp, vertical = Space.s)) {
        Text(label, style = Df.type.caption, color = c.mut)
        androidx.compose.foundation.text.BasicTextField(
            state,
            lineLimits = if (singleLine) androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine
                else androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(),
            textStyle = Df.type.bodyStrong.copy(color = c.ink, fontSize = Df.type.body.fontSize * 1.07f),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(c.acc),
            keyboardOptions = if (number) androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                else androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).semantics { contentDescription = label },
            decorator = { inner ->
                Box { if (state.text.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = Df.type.body, color = c.mut); inner() }
            })
    }
}

/** A row of weekday pills (Sunday first in [days]; shown Monday first, as the week starts Monday). */
@Composable
fun DfDayPills(days: Set<Int>, onToggle: (Int) -> Unit, short: List<String>, long: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(1, 2, 3, 4, 5, 6, 0).forEach { d ->
            val on = d in days
            Box(Modifier.weight(1f).heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill))
                .background(if (on) Df.colors.acc else Df.colors.surf2)
                .toggleable(on, role = Role.Checkbox) { onToggle(d) }
                .semantics { contentDescription = long[d] }, contentAlignment = Alignment.Center) {
                Text(short[d], style = if (on) Df.type.label.copy(fontWeight = FontWeight.Bold) else Df.type.label,
                    color = if (on) Df.colors.accInk else Df.colors.mut)
            }
        }
    }
}
