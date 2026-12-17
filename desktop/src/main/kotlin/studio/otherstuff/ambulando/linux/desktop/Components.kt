package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A keyboard- and pointer-operable navigation item with a visible focus ring.
 * Enter and Space activate it (through `selectable`), and it is reachable with Tab.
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
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    val background = when {
        selected -> colors.selectedFill
        hovered -> colors.hoverFill
        else -> Color.Transparent
    }
    Box(
        modifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .heightIn(min = AmbMetrics.stripHeight)
            .let { if (fill) it.fillMaxWidth() else it }
            .background(background, shape)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, shape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = role, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            label,
            color = if (selected) colors.foreground else colors.secondaryForeground,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 14.sp,
        )
    }
}

/** A screen heading. It takes focus when F6 moves into the content area. */
@Composable
fun ScreenTitle(text: String, focusRequester: FocusRequester, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text(
        text,
        modifier = modifier
            .focusRequester(focusRequester)
            .focusable(interactionSource = interaction)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
            .semantics { heading() }
            .padding(2.dp),
        fontSize = 24.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.foreground,
    )
}

/** A bordered panel, like the Mac's raised cards. */
@Composable
fun Panel(modifier: Modifier = Modifier, background: Color? = null, content: @Composable () -> Unit) {
    val colors = LocalAmbColors.current
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    Column(
        modifier
            .fillMaxWidth()
            .background(background ?: colors.card, shape)
            .border(1.dp, colors.border, shape)
            .padding(16.dp),
    ) { content() }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.semantics { heading() },
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = LocalAmbColors.current.mutedForeground,
    )
}

@Composable
fun KeyValueRow(key: String, value: String) {
    val colors = LocalAmbColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(key, Modifier.weight(0.35f), color = colors.mutedForeground, fontSize = 13.sp)
        Text(value, Modifier.weight(0.65f), color = colors.foreground, fontSize = 13.sp)
    }
}
