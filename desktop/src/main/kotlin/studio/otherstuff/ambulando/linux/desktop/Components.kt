package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Ambulando controls, drawn from the Mac app's shared styles (`native-ip` `Ambulando/Theme/AmbulandoTheme.swift`
 * and the Mac sidebar rows in `Views/SidebarViews.swift`). Each keeps a visible keyboard focus ring and a text label
 * or content description.
 */

private val controlShape = RoundedCornerShape(AmbMetrics.radiusControl)

/** The focus outline used across the app: 2 dp in the focus colour, only while the control has keyboard focus. */
@Composable
internal fun Modifier.focusOutline(focused: Boolean, shape: androidx.compose.ui.graphics.Shape = controlShape): Modifier {
    val colors = LocalAmbColors.current
    val visible = focused && LocalFocusVisible.current
    return border(2.dp, if (visible) colors.focusRing else Color.Transparent, shape)
}

/**
 * Whether keyboard focus should be drawn: true after keyboard navigation, false after a pointer press (the app
 * root provides it from [FocusRegions.keyboardModality]). Defaults to true so a control used on its own still
 * shows its focus.
 */
val LocalFocusVisible = androidx.compose.runtime.compositionLocalOf { true }

enum class AmbButtonKind { Primary, Secondary, Destructive, Ghost }

/**
 * Mac `PrimaryButtonStyle` (filled accent, white label), `SecondaryButtonStyle` (muted fill, ink label, hairline),
 * `.ambDestructive` (secondary with a red label) and `GhostButtonStyle` (accent text, no fill).
 */
@Composable
fun AmbButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: AmbButtonKind = AmbButtonKind.Secondary,
    enabled: Boolean = true,
    fill: Boolean = false,
    compact: Boolean = false,
    description: String? = null,
    icon: ImageVector? = null,
    /** The Mac's 44 pt form button (identity, lock and connect screens). */
    large: Boolean = false,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val (background, foreground) = when (kind) {
        AmbButtonKind.Primary ->
            if (enabled) colors.primaryButton.copy(alpha = if (pressed) 0.85f else 1f) to colors.primaryForeground
            else DisabledPrimary.fill to DisabledPrimary.ink
        AmbButtonKind.Secondary, AmbButtonKind.Destructive ->
            (if (pressed) colors.selectedFill else if (hovered && enabled) colors.hoverFill else colors.muted) to
                (if (kind == AmbButtonKind.Destructive) colors.destructive else colors.foreground)
        AmbButtonKind.Ghost -> (if (pressed || (hovered && enabled)) colors.hoverFill else Color.Transparent) to colors.primaryText
    }
    val alpha = if (enabled || kind == AmbButtonKind.Primary) 1f else 0.45f
    Row(
        modifier
            .let { if (fill) it.fillMaxWidth() else it }
            .heightIn(min = if (compact) 26.dp else if (large) 44.dp else AmbMetrics.controlHeight)
            .background(background, controlShape)
            .let {
                when {
                    kind == AmbButtonKind.Secondary || kind == AmbButtonKind.Destructive -> it.border(1.dp, colors.borderStrong.copy(alpha = alpha), controlShape)
                    kind == AmbButtonKind.Primary && !enabled -> it.border(1.dp, DisabledPrimary.border, controlShape)
                    else -> it
                }
            }
            .focusOutline(focused)
            .hoverable(interaction, enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description ?: text }
            .padding(horizontal = if (compact) 8.dp else 14.dp, vertical = if (compact) 3.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(if (compact) 13.dp else 15.dp), tint = foreground.copy(alpha = foreground.alpha * alpha))
        Text(
            text,
            color = foreground.copy(alpha = foreground.alpha * alpha),
            fontSize = if (compact) AmbType.callout else AmbType.body,
            fontWeight = if (large) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** Mac `IconButtonStyle`: a muted glyph with a hover and press fill. [size] is the hit target. */
@Composable
fun AmbIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 28.dp,
    iconSize: Dp = 16.dp,
    tint: Color? = null,
    selected: Boolean = false,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .size(size)
            .background(if (selected) colors.selectedFill else if (pressed || (hovered && enabled)) colors.hoverFill else Color.Transparent, controlShape)
            .focusOutline(focused)
            .hoverable(interaction, enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize), tint = (tint ?: colors.mutedForeground).copy(alpha = if (enabled) 1f else 0.45f))
    }
}

/**
 * The Mac's form field: a muted, rounded fill with 10 dp padding and a faint placeholder (no floating label).
 * [secret] hides the text; the placeholder is also the field's accessible name.
 */
@Composable
fun AmbTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    centered: Boolean = false,
    fontSize: TextUnit = AmbType.body,
    numeric: Boolean = false,
    focusRequester: FocusRequester? = null,
    shape: androidx.compose.ui.graphics.Shape = controlShape,
    minHeight: Dp = AmbMetrics.controlHeight,
    leading: (@Composable () -> Unit)? = null,
    /** Enter (without Shift) in a single-line field. */
    onSubmit: (() -> Unit)? = null,
    /** A resting hairline (Mac channel search); none by default. */
    outline: Color? = null,
    /**
     * The Mac identity and connect form field: a muted 10 dp well holding a slim bordered input (AppKit's text field
     * inside the `muted` pad), about 42 dp tall.
     */
    well: Boolean = false,
    /** Horizontal padding inside the field. */
    horizontalPadding: Dp = 10.dp,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val style = TextStyle(
        color = colors.foreground,
        fontSize = fontSize,
        fontFamily = if (monospace) AmbFonts.mono else AmbFonts.sans,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        lineHeight = fontSize * 1.35f,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = singleLine,
        textStyle = style,
        cursorBrush = SolidColor(colors.primary),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.NumberPassword) else KeyboardOptions.Default,
        interactionSource = interaction,
        modifier = modifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .let { m ->
                if (onSubmit == null) m else m.onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed) { onSubmit(); true } else false
                }
            }
            .semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            val ring = focused && LocalFocusVisible.current
            if (well) {
                Box(Modifier.heightIn(min = minHeight).background(colors.muted, shape).padding(10.dp), contentAlignment = Alignment.CenterStart) {
                    val innerShape = RoundedCornerShape(3.dp)
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 22.dp)
                            .background(colors.background, innerShape)
                            .border(1.dp, if (ring) colors.focusRing else colors.borderStrong, innerShape)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(placeholder, style = style.copy(color = colors.faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                }
                return@BasicTextField
            }
            Row(
                Modifier
                    .heightIn(min = minHeight)
                    .background(colors.muted, shape)
                    .border(1.dp, if (ring) colors.focusRing else outline ?: Color.Transparent, shape)
                    .padding(horizontal = horizontalPadding, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                leading?.invoke()
                Box(Modifier.weight(1f), contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = style.copy(color = colors.faint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            }
        },
    )
}

/**
 * A Mac sidebar row (`SidebarShortcut`): a 24 dp icon column, 8 dp gap, a semibold label, 36 dp minimum height,
 * a fill when selected, a muted fill on hover and a focus outline. Enter and Space activate it.
 */
@Composable
fun SidebarRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    description: String = label,
    unread: Boolean = false,
    focusRequester: FocusRequester? = null,
    leadingText: String? = null,
    indent: Dp = 0.dp,
    weight: FontWeight? = null,
    /** Body-size label (Mac "Manage scopes" and "Directory"), larger than the shortcut rows. */
    large: Boolean = false,
    /** A small muted glyph (Mac disclosure chevrons) instead of the 16 dp ink icon. */
    smallIcon: Boolean = false,
    /** Overrides the label size and colour (Mac scope headings: footnote, muted). */
    labelSize: TextUnit? = null,
    labelColor: Color? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .fillMaxWidth()
            .heightIn(min = AmbMetrics.stripHeight)
            .background(if (selected) colors.selectedFill else if (hovered) colors.muted else Color.Transparent, controlShape)
            .focusOutline(focused, controlShape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(start = 10.dp + indent, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(if (smallIcon) 14.dp else 16.dp), tint = if (smallIcon) colors.mutedForeground else colors.foreground)
            }
        } else if (leadingText != null) {
            Text(leadingText, Modifier.width(14.dp), color = colors.mutedForeground, fontSize = AmbType.subheadline)
        }
        Text(
            label,
            Modifier.weight(1f),
            color = labelColor ?: if (selected) colors.foreground else if (leadingText != null && !unread) colors.mutedForeground else colors.foreground,
            fontSize = labelSize ?: if (large) AmbType.body else AmbType.subheadline,
            fontWeight = weight ?: if (selected || unread) FontWeight.Bold else if (leadingText != null) FontWeight.Normal else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (unread) Box(Modifier.size(7.dp).background(colors.primary, CircleShape))
        trailing?.invoke(this)
    }
}

/** Mac `SidebarHeading`: footnote, heavy, muted. */
@Composable
fun SidebarHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.semantics { heading() }.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
        fontSize = AmbType.footnote,
        fontWeight = FontWeight.ExtraBold,
        color = LocalAmbColors.current.mutedForeground,
    )
}

/**
 * A keyboard- and pointer-operable navigation item with a visible focus ring, used where a text tab fits
 * (the Mac's underlined section tabs: semibold ink and a 2 dp bar when selected, secondary otherwise).
 */
@Composable
fun NavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = label,
    role: Role = Role.Tab,
    fill: Boolean = false,
    focusRequester: FocusRequester? = null,
    icon: ImageVector? = null,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val ink = if (selected || hovered) colors.foreground else colors.mutedForeground
    Box(
        modifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .heightIn(min = AmbMetrics.stripHeight)
            .let { if (fill) it.fillMaxWidth() else it }
            .focusOutline(focused)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = role, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(Modifier.width(IntrinsicSize.Max)) {
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = ink)
                Text(label, color = ink, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = AmbType.body, maxLines = 1)
            }
            Spacer(Modifier.height(6.dp))
            // The selected tab's underline sits under its title (Mac `MacNavigationStrip` underline mode).
            Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) colors.foreground else Color.Transparent))
        }
    }
}

/** A screen heading. It takes focus when F6 moves into the content area. */
@Composable
fun ScreenTitle(text: String, focusRequester: FocusRequester, modifier: Modifier = Modifier, size: TextUnit = AmbType.title2, weight: FontWeight = FontWeight.SemiBold) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text(
        text,
        modifier = modifier
            .focusRequester(focusRequester)
            .focusable(interactionSource = interaction)
            .focusOutline(focused)
            .semantics { heading() }
            .padding(2.dp),
        fontSize = size,
        fontWeight = weight,
        color = colors.foreground,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A page header as on the Mac's section pages (Agents, Settings panes): the title at `title2`, optional trailing
 * controls, and a hairline under it.
 */
@Composable
fun PageHeader(title: String, focusRequester: FocusRequester, modifier: Modifier = Modifier, actions: (@Composable RowScope.() -> Unit)? = null) {
    val colors = LocalAmbColors.current
    // Mac pages put their title in the content ("Good morning, …"), with no second band or hairline under the
    // header's single divider.
    Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenTitle(title, focusRequester, Modifier.weight(1f, fill = false).testTag("screen-title"))
        Spacer(Modifier.weight(1f))
        actions?.invoke(this)
    }
}

/** A bordered card (Mac `ambCard`): card fill, hairline, 10 dp corners, 16 dp padding. */
@Composable
fun Panel(modifier: Modifier = Modifier, background: Color? = null, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalAmbColors.current
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    Column(
        modifier
            .fillMaxWidth()
            .background(background ?: colors.card, shape)
            .border(1.dp, colors.border, shape)
            .padding(padding),
    ) { content() }
}

/** A form section title above a card, as in the Mac's settings panes ("Theme", "Text size"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.semantics { heading() },
        fontSize = AmbType.body,
        fontWeight = FontWeight.SemiBold,
        color = LocalAmbColors.current.foreground,
    )
}

/** A settings row: name on the left, value on the right (Mac grouped form rows). */
@Composable
fun KeyValueRow(key: String, value: String) {
    val colors = LocalAmbColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(key, Modifier.weight(0.4f), color = colors.foreground, fontSize = AmbType.body)
        Text(value, Modifier.weight(0.6f), color = colors.mutedForeground, fontSize = AmbType.body, textAlign = TextAlign.End)
    }
}

/** Mac `Notice`: an inline message in a semantic status palette, with its glyph. */
enum class NoticeTone { Info, Warning, Error, Success }

@Composable
fun NoticeBox(text: String, tone: NoticeTone, modifier: Modifier = Modifier, textTag: String? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val colors = LocalAmbColors.current
    val (fg, bg, icon) = when (tone) {
        NoticeTone.Info -> Triple(colors.info, colors.infoBackground, Icons.Outlined.Info)
        NoticeTone.Warning -> Triple(colors.warning, colors.warningBackground, Icons.Outlined.WarningAmber)
        NoticeTone.Error -> Triple(colors.destructive, colors.destructiveBackground, Icons.Outlined.ErrorOutline)
        NoticeTone.Success -> Triple(colors.success, colors.successBackground, Icons.Outlined.CheckCircle)
    }
    Row(
        modifier.fillMaxWidth().background(bg, controlShape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = fg)
        Text(text, Modifier.weight(1f).let { if (textTag != null) it.testTag(textTag) else it }, color = fg, fontSize = AmbType.callout)
        trailing?.invoke(this)
    }
}

/** The approved passage artwork on its white backing, never recoloured (Mac `PassageMark`). */
@Composable
fun PassageMark(size: Dp = 32.dp) {
    Image(
        painterResource("brand/passage-mark.png"),
        contentDescription = "Ambulando",
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.18f)),
    )
}

/** Mac `BrandHeader`: the mark, the product name and a muted subtitle, centred. */
@Composable
fun BrandHeader(subtitle: String?, modifier: Modifier = Modifier, markSize: Dp = 64.dp) {
    val colors = LocalAmbColors.current
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PassageMark(markSize)
        Text("Ambulando", color = colors.foreground, fontSize = AmbType.largeTitle, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) {
            Text(subtitle, color = colors.mutedForeground, fontSize = AmbType.subheadline, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Mac `WorkspaceAvatar` without an image: initials on the filled accent, rounded like a control.
 */
@Composable
fun WorkspaceAvatar(label: String, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Box(
        modifier.size(size).background(colors.primaryButton, RoundedCornerShape(AmbMetrics.radiusControl)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials(label), color = colors.primaryForeground, fontSize = glyphSize(size, 0.42f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A person's neutral fallback avatar (Mac `PersonAvatar` monogram): initials on the monogram fill, round. */
@Composable
fun PersonMonogram(name: String, size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Box(modifier.size(size).background(colors.monogram, CircleShape), contentAlignment = Alignment.Center) {
        Text(initials(name), color = colors.monogramForeground, fontSize = glyphSize(size, 0.38f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Up to two initials from the words of a label ("Studio (sample)" → "SS"); "?" when there are none. */
internal fun initials(label: String): String {
    val words = label.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

/** The Mac's `ContentUnavailableView`: a large muted glyph, a title and a description, centred. */
@Composable
fun EmptyState(icon: ImageVector, title: String, description: String, modifier: Modifier = Modifier, titleTag: String? = null, focusRequester: FocusRequester? = null, content: (@Composable ColumnScope.() -> Unit)? = null) {
    val colors = LocalAmbColors.current
    Column(
        modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(40.dp), tint = colors.mutedForeground)
        if (focusRequester != null) {
            // The page's heading: F6 into the content lands here.
            ScreenTitle(title, focusRequester, Modifier.let { if (titleTag != null) it.testTag(titleTag) else it }, size = AmbType.title2)
        } else {
            Text(title, Modifier.let { if (titleTag != null) it.testTag(titleTag) else it }, color = colors.foreground, fontSize = AmbType.title2, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        Text(description, Modifier.widthIn(max = 420.dp), color = colors.mutedForeground, fontSize = AmbType.body, textAlign = TextAlign.Center)
        content?.invoke(this)
    }
}

/** Monospaced text (Mac `Amb.code`). */
@Composable
fun MonoText(text: String, color: Color, size: TextUnit = AmbType.footnote, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = size, fontFamily = AmbFonts.mono)
}
