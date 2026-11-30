package app.dsh.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Room around the menu card inside its popup, so the shadow is not cut off. */
private val ShadowRoom = 8.dp

/**
 * The chat's ⋮ menu. Unlike a stock dropdown, it always opens just below its
 * anchor with its end edge on the 16 dp margin the messages use.
 */
@Composable
fun ChatMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    modelLabel: String?,
    onModel: () -> Unit,
    agentMode: Boolean,
    onAgentMode: (Boolean) -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = expanded
    if (!shown.currentState && !shown.targetState) return
    val density = LocalDensity.current
    val position = remember(density) {
        with(density) { BelowEnd(margin = 16.dp.roundToPx(), room = ShadowRoom.roundToPx(), gap = 2.dp.roundToPx()) }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(tween(120)) + scaleIn(tween(120), initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)),
            exit = fadeOut(tween(90)),
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Ink.Raised,
                contentColor = Ink.Text,
                border = BorderStroke(1.dp, Ink.Line),
                shadowElevation = 6.dp,
                modifier = Modifier.padding(ShadowRoom).width(300.dp),
            ) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    MenuRow(
                        icon = Icons.Rounded.Psychology,
                        title = "Model",
                        detail = modelLabel ?: "Loading…",
                        onClick = { onDismiss(); onModel() },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.Muted)
                    }
                    MenuRow(
                        icon = Icons.Rounded.SmartToy,
                        title = "Agent mode",
                        detail = "Notifies you only on pings and questions.",
                        onClick = { onDismiss(); onAgentMode(!agentMode) },
                    ) {
                        Switch(
                            checked = agentMode,
                            onCheckedChange = { onDismiss(); onAgentMode(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Ink.Action, checkedThumbColor = Ink.OnAction),
                        )
                    }
                }
            }
        }
    }
}

/**
 * One menu entry: icon, title over a muted detail, and a trailing control.
 * Every trailing control is centred in a slot as wide as a switch, so a
 * chevron and a switch share one vertical axis.
 */
@Composable
private fun MenuRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier.clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Ink.Muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) { trailing() }
    }
}

/** Below the anchor, [margin] from the window's end edge; [room] is the transparent margin around the card. */
private class BelowEnd(private val margin: Int, private val room: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) windowSize.width - margin + room - popupContentSize.width else margin - room
        return IntOffset(x.coerceAtLeast(0), anchorBounds.bottom + gap - room)
    }
}
