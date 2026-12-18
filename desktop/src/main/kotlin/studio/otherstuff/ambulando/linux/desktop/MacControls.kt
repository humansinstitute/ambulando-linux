package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/*
 * Controls of the Mac's list and Deck toolbars (`native-ip` `Theme/AmbTable.swift`: `MacChannelToolbar`,
 * `ChannelSearch`, `ChannelSegments`, `ChannelActionLabel`, `channelControl`) and its shared desktop modal
 * (`Views/ThreadFocus.swift` `ModalCard`).
 */

private val controlShape = RoundedCornerShape(AmbMetrics.radiusControl)

/** Mac `ChannelSearch`: a muted, 32 dp field with a magnifier and a hairline in the Deck divider colour. */
@Composable
fun ChannelSearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, tag: String, focusRequester: FocusRequester? = null) {
    val colors = LocalAmbColors.current
    AmbTextField(
        value, onValueChange, placeholder,
        modifier = modifier.testTag(tag),
        fontSize = AmbType.callout,
        minHeight = 32.dp,
        leading = { Icon(Icons.Outlined.Search, null, Modifier.size(14.dp), tint = colors.mutedForeground) },
        outline = colors.deckDivider,
        focusRequester = focusRequester,
    )
}

/** Mac `ChannelSegments`: text segments on a muted track; the chosen one on the selected fill. */
@Composable
fun <T> Segments(options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit, tagPrefix: String, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Row(
        modifier.background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl + 2.dp)).padding(2.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(
                Modifier.widthIn(min = 44.dp).heightIn(min = 28.dp)
                    .background(if (chosen) colors.selectedFill else Color.Transparent, controlShape)
                    .focusOutline(focused)
                    .selectable(selected = chosen, interactionSource = interaction, indication = null, role = Role.Tab) { onSelect(option) }
                    .semantics { contentDescription = title(option) }
                    .testTag(tagPrefix + title(option).lowercase())
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    title(option), color = if (chosen) colors.foreground else colors.mutedForeground,
                    fontSize = AmbType.caption, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                )
            }
        }
    }
}

/** Mac `ChannelActionLabel`: the filled accent action at the end of a list toolbar ("+ New thread"). */
@Composable
fun ActionLabelButton(title: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Outlined.Add, enabled: Boolean = true) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.heightIn(min = 32.dp)
            .background(if (enabled) colors.primaryButton else DisabledPrimary.fill, controlShape)
            .let { if (enabled) it else it.border(1.dp, DisabledPrimary.border, controlShape) }
            .focusOutline(focused)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = title }
            .testTag(tag)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val ink = if (enabled) colors.primaryForeground else DisabledPrimary.ink
        Icon(icon, null, Modifier.size(13.dp), tint = ink)
        Text(title, color = ink, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Mac `channelControl()`: a muted chip-shaped control (a filter menu's button) with a hairline. */
@Composable
fun ChannelControl(description: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier.heightIn(min = 32.dp)
            .background(if (hovered) colors.selectedFill else colors.muted, controlShape)
            .border(1.dp, colors.deckDivider, controlShape)
            .focusOutline(focused)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) { content() }
}

/** A text button in the accent colour (Mac plain buttons such as "Start a new thread" and "Show all activity"). */
@Composable
fun AccentTextButton(text: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier, filled: Boolean = false) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text(
        text,
        modifier
            .background(if (filled) colors.muted else Color.Transparent, controlShape)
            .focusOutline(focused)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = text }
            .testTag(tag)
            .padding(horizontal = if (filled) 10.dp else 2.dp, vertical = 6.dp),
        color = colors.primaryText, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/** A person's monogram on a rounded square (Mac `ChatProfileAvatar` without a photo), as on conversation cards. */
@Composable
fun SquareMonogram(name: String, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Box(modifier.size(size).background(colors.monogram, RoundedCornerShape(size * 0.2f)), contentAlignment = Alignment.Center) {
        Text(initials(name), color = colors.monogramForeground, fontSize = glyphSize(size, 0.45f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Mac `ModalCard` with its backdrop: black at 22 % over the whole window; a card min(window − 96, 1120) wide and
 * window − 40 tall, 14 dp corners, a hairline and a soft shadow. [expanded] fills the window edge to edge. A click on
 * the backdrop or Escape calls [onDismiss]. Narrow windows always get the full window.
 *
 * Keyboard focus stays in the card while it is open: Tab past the last control wraps to [first] (a focusable control
 * inside the card), and Shift+Tab before the first wraps to the last control.
 */
@Composable
fun ModalCard(
    expanded: Boolean,
    onDismiss: () -> Unit,
    tag: String,
    title: String,
    first: FocusRequester,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 1120.dp,
    maxHeight: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalAmbColors.current
    val focusManager = LocalFocusManager.current
    var inside by remember { mutableStateOf(false) }
    // A zero-size stop after the content: Shift+Tab wrapping lands here and steps back to the last control.
    val end = remember { FocusRequester() }
    var atEnd by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.22f))
            // A tap on the backdrop dismisses. A gesture, not `clickable`, so the card's semantics are not merged into it.
            .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
            .testTag("$tag-backdrop"),
        contentAlignment = Alignment.Center,
    ) {
        val full = expanded || this.maxWidth < 600.dp
        val width = if (full) this.maxWidth else minOf(this.maxWidth - 96.dp, maxWidth)
        val height = if (full) this.maxHeight else (maxHeight?.let { minOf(it, this.maxHeight - 40.dp) } ?: (this.maxHeight - 40.dp)).coerceAtLeast(320.dp.coerceAtMost(this.maxHeight))
        val radius = if (full) 0.dp else 14.dp
        val shape = RoundedCornerShape(radius)
        Column(
            Modifier.width(width).height(height)
                .shadow(if (full) 0.dp else 28.dp, shape, ambientColor = Color.Black.copy(alpha = 0.28f), spotColor = Color.Black.copy(alpha = 0.28f))
                .clip(shape)
                .background(colors.card, shape)
                .border(if (full) 0.dp else 1.dp, if (full) Color.Transparent else colors.border, shape)
                // Presses inside the card stay in the card (without making the card itself a tab stop).
                .pointerInput(Unit) { detectTapGestures { } }
                .onFocusChanged { inside = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> { onDismiss(); true }
                        Key.Tab -> {
                            val back = event.isShiftPressed
                            focusManager.moveFocus(if (back) FocusDirection.Previous else FocusDirection.Next)
                            if (!back && (atEnd || !inside)) runCatching { first.requestFocus() }
                            else if (back && !inside) runCatching {
                                end.requestFocus()
                                focusManager.moveFocus(FocusDirection.Previous)
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusGroup()
                .semantics { paneTitle = title }
                .testTag(tag),
        ) {
            content()
            Box(Modifier.size(0.dp).focusRequester(end).onFocusChanged { atEnd = it.isFocused }.focusable())
        }
    }
}

/** The small green dot the Mac shows beside a delivered message (stored by NStack). */
@Composable
fun DeliveredDot(modifier: Modifier = Modifier) {
    Box(modifier.size(7.dp).background(LocalAmbColors.current.success, CircleShape))
}

/**
 * Why a Mac control is shown but cannot be used on Linux yet. One place for the wording, so every disabled control
 * says plainly what is missing instead of failing silently or pretending to work.
 */
internal object NotOnLinux {
    const val ROUTINES = "Routine proposals are not available on Linux yet."
    const val PHOTOS = "Attaching photos is not available on Linux yet."
    const val VOICE = "Voice messages are not available on Linux yet."
    const val FILES = "Attaching files is not available on Linux yet."
    const val MENTION = "Mentions that notify someone are not available on Linux yet. A typed @name is sent as plain text."
    const val REACTIONS = "Reactions are not available on Linux yet."
    const val PIN = "Pinning is not available on Linux yet."
    const val THREAD_ARTEFACTS = "The thread's artefacts panel is not available on Linux yet. Channel artefacts are in the Artefacts tab."
    const val NEW_CHANNEL = "Creating channels is not available on Linux yet."
    const val BRIEFING_DAYS = "Earlier briefings are not available on Linux yet."
    const val BRIEFING = "Daily briefings are not available on Linux yet."
    const val BULK = "Selecting several items for bulk changes is not available on Linux yet."
    const val NEW_TASK = "Creating tasks is not available on Linux yet."
    const val TASK_DETAIL = "Task details and changes are not available on Linux yet."
    const val TASK_BOARD = "The task board is not available on Linux yet."
    const val NEW_ARTEFACT = "Creating artefacts is not available on Linux yet."
    const val ARTEFACT_OPEN = "Only HTML artefacts open on Linux so far. Documents, whiteboards and System Flows open on the Mac and Android apps."
    const val UPLOAD = "Uploading files is not available on Linux yet."
    const val FILE_OPEN = "Opening and downloading channel files is not available on Linux yet."
    const val GOALS = "Goals are not available on Linux yet. Set and follow them in the Mac or Android app."
    const val NEW_GOAL = "Creating goals is not available on Linux yet."
    const val INBOX = "The personal Inbox is not available on Linux yet. Capture and review it in the Mac or Android app."
    const val CAPTURE = "Capturing to the Inbox is not available on Linux yet."
    const val ROUTINES_PAGE = "Routines are not available on Linux yet. Build, run and review them in the Mac app."
    const val APPS = "Apps are not available on Linux yet. Open WApps and napplets in the Mac or Android app."
    const val NEW_AGENT = "Creating agents is not available on Linux yet."
    const val AGENT_SETTINGS = "Agent execution settings are not available on Linux yet."
    const val AGENT_ACTIVITY = "Agent activity is not available on Linux yet."
    const val PINS = "Pinned items are not available on Linux yet."
}

/**
 * A Mac control Linux does not support yet, kept in its Mac place so the layout matches, and visibly disabled: faint,
 * with no hover fill or action. It is announced as a disabled button whose name includes the reason, and hovering shows
 * the reason. It is not a Tab stop, because nothing can be done with it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun UnavailableControl(
    label: String,
    reason: String,
    tag: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalAmbColors.current
    androidx.compose.foundation.TooltipArea(
        tooltip = {
            Box(
                Modifier.widthIn(max = 280.dp).shadow(4.dp, RoundedCornerShape(6.dp))
                    .background(colors.card, RoundedCornerShape(6.dp))
                    .border(0.5.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) { Text(reason, color = colors.foreground, fontSize = AmbType.caption) }
        },
        delayMillis = 400,
        modifier = modifier,
    ) {
        Box(
            Modifier.testTag(tag).semantics {
                role = Role.Button
                contentDescription = "$label. $reason"
                disabled()
            },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** [UnavailableControl] as a Mac toolbar or composer glyph button: [size] square with a faint [icon]. */
@Composable
internal fun UnavailableIconButton(
    icon: ImageVector,
    label: String,
    reason: String,
    tag: String,
    modifier: Modifier = Modifier,
    width: Dp = 34.dp,
    height: Dp = 32.dp,
    iconSize: Dp = 17.dp,
) {
    val colors = LocalAmbColors.current
    UnavailableControl(label, reason, tag, modifier) {
        Box(Modifier.size(width, height), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(iconSize), tint = colors.mutedForeground.copy(alpha = DISABLED_ALPHA))
        }
    }
}

/** How strongly a disabled control's glyph shows: clearly dimmer than any working control. */
internal const val DISABLED_ALPHA = 0.4f

/**
 * Mac `.radioGroup` button: a 14 pt circle, the chosen one filled with the accent and a white centre dot, the others
 * on the control fill with a hairline. Grows with larger text (capped at 150 %) so it stays level with its label.
 */
@Composable
internal fun MacRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    val size = 14.dp * minOf(textScale(), 1.5f)
    Box(
        modifier.size(size)
            .background(if (selected) colors.primaryButton else colors.card, CircleShape)
            .let { if (selected) it else it.border(1.dp, colors.mutedForeground.copy(alpha = 0.55f), CircleShape) },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(size * 0.4f).background(colors.primaryForeground, CircleShape))
    }
}

/**
 * Mac disabled prominent button: the grey control fill, a hairline and dimmed ink, so it never reads as the enabled
 * accent in either theme.
 */
internal object DisabledPrimary {
    val fill @Composable get() = LocalAmbColors.current.muted
    val border @Composable get() = LocalAmbColors.current.borderStrong
    val ink @Composable get() = LocalAmbColors.current.mutedForeground
}
