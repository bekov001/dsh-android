package app.dsh.mobile.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/** The composer's mic: shown in place of send while the message field is empty. */
@Composable
fun MicButton(onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Ink.Raised).clickable(onClickLabel = "Dictate", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Mic, "Dictate", tint = Ink.Text, modifier = Modifier.size(22.dp)) }
}

/**
 * The composer while a take is recorded or transcribed: cancel, a pulsing
 * dot with the time, the equalizer, and done. While [transcribing], the
 * meter and clock hold still and done turns into a spinner.
 */
@Composable
fun RecordingRow(levels: List<Float>, seconds: Long, transcribing: Boolean, onCancel: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Cancel dictation", onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Cancel dictation", tint = Ink.Muted, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(4.dp))
        val pulse by rememberInfiniteTransition(label = "rec").animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
            label = "rec-dot",
        )
        Box(Modifier.size(8.dp).alpha(if (transcribing) 0.3f else pulse).clip(CircleShape).background(Ink.Danger))
        Spacer(Modifier.width(8.dp))
        Text(
            "%d:%02d".format(seconds / 60, seconds % 60),
            color = Ink.Muted,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.width(12.dp))
        VoiceMeter(
            levels,
            color = if (transcribing) Ink.Faint else Ink.Text,
            modifier = Modifier.weight(1f).height(32.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Ink.Action)
                .clickable(enabled = !transcribing, onClickLabel = "Turn into text", onClick = onDone),
            contentAlignment = Alignment.Center,
        ) {
            if (transcribing) CircularProgressIndicator(color = Ink.OnAction, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else Icon(Icons.Rounded.Check, "Turn into text", tint = Ink.OnAction, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * The equalizer: one rounded bar per level sample, newest on the right, so
 * the take scrolls left as it is spoken. Slots not yet filled show as dots.
 */
@Composable
fun VoiceMeter(levels: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val bar = 3.dp.toPx()
        val step = bar + 2.5.dp.toPx()
        val count = (size.width / step).toInt()
        if (count <= 0) return@Canvas
        val mid = size.height / 2
        val reach = size.height - bar
        // Right-align the bars so the newest sample always sits by the done button.
        val left = size.width - count * step + (step - bar) / 2
        for (slot in 0 until count) {
            val index = levels.size - count + slot
            val level = if (index >= 0) levels[index] else 0f
            val half = level * reach / 2
            val x = left + slot * step + bar / 2
            drawLine(
                color = if (index >= 0) color else color.copy(alpha = color.alpha * 0.3f),
                start = Offset(x, mid - half),
                end = Offset(x, mid + half),
                strokeWidth = bar,
                cap = StrokeCap.Round,
            )
        }
    }
}
